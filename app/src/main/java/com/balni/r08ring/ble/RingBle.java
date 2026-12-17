package com.balni.r08ring.ble;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.balni.r08ring.core.HealthMetric;
import com.balni.r08ring.core.RingProtocol;

import java.util.ArrayDeque;
import java.util.Queue;
import java.util.UUID;

/**
 * R08 반지 BLE 연결 담당.
 *
 * <p>서비스/캐릭터리스틱 UUID 와 패킷 형식은 Anezium/R08-Access-Bridge(Apache-2.0)에서
 * 검증된 값을 그대로 사용한다. 배터리는 GATT 로, 터치 입력은 HID 키로 따로 들어오므로
 * 이 클래스는 "배터리·모드 설정·건강 측정"만 책임진다.</p>
 */
public final class RingBle {

    public enum State { DISCONNECTED, SCANNING, CONNECTING, CONNECTED, ERROR }

    public interface Listener {
        void onState(State state, String detail);

        void onBattery(int percent, boolean charging);

        void onHealth(HealthMetric metric, int raw, boolean valid);
    }

    private static final String TAG = "BalniR08Ble";

    private static final UUID CONTROL_SERVICE = UUID.fromString("6e40fff0-b5a3-f393-e0a9-e50e24dcca9e");
    private static final UUID CONTROL_WRITE = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e");
    private static final UUID CONTROL_NOTIFY = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e");
    private static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    private static final long SCAN_TIMEOUT_MS = 20_000L;
    private static final long BATTERY_POLL_MS = 180_000L;
    private static final long HEALTH_TIMEOUT_MS = 28_000L;
    private static final long HEALTH_STOP_DELAY_MS = 1_500L;
    private static final long[] RECONNECT_BACKOFF_MS = {1_000L, 2_000L, 5_000L, 10_000L, 30_000L};

    private final Context context;
    private Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Queue<byte[]> writes = new ArrayDeque<>();

    private BluetoothAdapter adapter;
    private BluetoothLeScanner scanner;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic writeChar;
    private BluetoothGattCharacteristic notifyChar;
    private BluetoothDevice target;
    private String targetAddress;
    private boolean started;
    private boolean wanted;
    private boolean scanning;
    private boolean writing;
    private boolean notificationsReady;
    private int reconnectAttempt;
    private int appType = RingProtocol.APP_TYPE_STABLE;
    private boolean inputEnabled = true;
    private String deviceName = "";

    private HealthMetric activeMetric;
    private int lastRaw;
    private long healthStartedAt;

    private final Runnable scanTimeout = () -> {
        if (!scanning) {
            return;
        }
        stopScan();
        listener.onState(State.ERROR, "반지를 찾지 못했습니다");
        scheduleReconnect();
    };

    private final Runnable batteryPoll = () -> {
        if (isReady()) {
            requestBattery();
            scheduleBatteryPoll();
        }
    };

    private void scheduleBatteryPoll() {
        handler.removeCallbacks(batteryPoll);
        handler.postDelayed(batteryPoll, BATTERY_POLL_MS);
    }

    private final Runnable healthTimeout = () -> {
        if (activeMetric != null) {
            HealthMetric metric = activeMetric;
            activeMetric = null;
            listener.onHealth(metric, 0, false);
        }
    };

    private final BroadcastReceiver bondReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context ctx, Intent intent) {
            BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if (device == null || target == null || !device.getAddress().equals(target.getAddress())) {
                return;
            }
            int state = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR);
            if (state == BluetoothDevice.BOND_BONDED) {
                connectGatt(device);
            } else if (state == BluetoothDevice.BOND_NONE) {
                listener.onState(State.ERROR, "페어링이 취소되었습니다");
            }
        }
    };

    public RingBle(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        BluetoothManager manager =
                (BluetoothManager) this.context.getSystemService(Context.BLUETOOTH_SERVICE);
        adapter = manager == null ? null : manager.getAdapter();
    }

    public void start() {
        if (started) {
            return;
        }
        started = true;
        IntentFilter filter = new IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(bondReceiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            context.registerReceiver(bondReceiver, filter);
        }
    }

    public void stop() {
        wanted = false;
        if (started) {
            started = false;
            try {
                context.unregisterReceiver(bondReceiver);
            } catch (IllegalArgumentException ignored) {
                // 이미 해제됨
            }
        }
        stopScan();
        handler.removeCallbacksAndMessages(null);
        disconnectGatt();
        listener.onState(State.DISCONNECTED, "연결 해제");
    }

    public State state() {
        if (gatt != null && notificationsReady) {
            return State.CONNECTED;
        }
        if (scanning) {
            return State.SCANNING;
        }
        if (gatt != null) {
            return State.CONNECTING;
        }
        return State.DISCONNECTED;
    }

    public boolean isReady() {
        return gatt != null && notificationsReady && writeChar != null;
    }

    public String deviceName() {
        return deviceName;
    }

    /** 연결 버튼: 저장된 반지가 있으면 바로, 없으면 스캔. */
    public void connect() {
        start();
        wanted = true;
        reconnectAttempt = 0;
        if (!hasPermissions()) {
            listener.onState(State.ERROR, "블루투스 권한이 필요합니다");
            return;
        }
        if (adapter == null || !adapter.isEnabled()) {
            listener.onState(State.ERROR, "블루투스를 켜 주세요");
            return;
        }
        if (targetAddress != null) {
            BluetoothDevice saved = adapter.getRemoteDevice(targetAddress);
            if (saved != null) {
                target = saved;
                if (saved.getBondState() == BluetoothDevice.BOND_BONDED) {
                    connectGatt(saved);
                    return;
                }
            }
        }
        startScan();
    }

    public void disconnect() {
        wanted = false;
        reconnectAttempt = 0;
        stopScan();
        disconnectGatt();
        listener.onState(State.DISCONNECTED, "연결 해제");
    }

    public void setTarget(String address) {
        targetAddress = address;
    }

    /** 절전 모드 여부. 연결될 때 반지에 그대로 알린다. */
    public void setInputEnabled(boolean enabled) {
        inputEnabled = enabled;
    }

    /** 절전 모드에서 돌아올 때 모드를 다시 알린다. */
    public void applyAppType(int appType) {
        this.appType = appType;
        write(RingProtocol.touchConfig(appType, 0));
    }

    /** 절전 모드: 반지 터치를 잠시 끈다. */
    public void touchOff() {
        write(RingProtocol.touchOff());
    }

    public void requestBatteryNow() {
        requestBattery();
    }

    private void requestBattery() {
        write(RingProtocol.readBattery());
    }

    public boolean measure(HealthMetric metric) {
        if (!isReady()) {
            listener.onHealth(metric, 0, false);
            return false;
        }
        activeMetric = metric;
        lastRaw = 0;
        healthStartedAt = System.currentTimeMillis();
        handler.removeCallbacks(healthTimeout);
        handler.postDelayed(healthTimeout, HEALTH_TIMEOUT_MS);
        return write(RingProtocol.measureStart(metric.manualType, metric.manualSub));
    }

    // ------------------------------------------------------------ 스캔

    private void startScan() {
        if (scanning) {
            return;
        }
        scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) {
            listener.onState(State.ERROR, "블루투스 스캔을 쓸 수 없습니다");
            return;
        }
        scanning = true;
        listener.onState(State.SCANNING, "반지 찾는 중…");
        ScanSettings settings = new ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .build();
        try {
            scanner.startScan(null, settings, scanCallback);
        } catch (SecurityException exception) {
            scanning = false;
            listener.onState(State.ERROR, "블루투스 권한이 필요합니다");
            return;
        }
        handler.postDelayed(scanTimeout, SCAN_TIMEOUT_MS);
    }

    private void stopScan() {
        handler.removeCallbacks(scanTimeout);
        if (scanning && scanner != null && hasPermissions()) {
            try {
                scanner.stopScan(scanCallback);
            } catch (RuntimeException ignored) {
                // 스캔이 이미 끝남
            }
        }
        scanning = false;
    }

    private final ScanCallback scanCallback = new ScanCallback() {
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            BluetoothDevice device = result.getDevice();
            String name = result.getScanRecord() != null ? result.getScanRecord().getDeviceName() : null;
            if (name == null) {
                name = device.getName();
            }
            if (!looksLikeRing(name)) {
                return;
            }
            deviceName = name;
            stopScan();
            target = device;
            targetAddress = device.getAddress();
            listener.onState(State.CONNECTING, "연결 중…");
            if (device.getBondState() != BluetoothDevice.BOND_BONDED) {
                try {
                    device.createBond();
                } catch (SecurityException ignored) {
                    // 권한이 풀리면 아래 연결 시도에서 다시 안내한다.
                }
            } else {
                connectGatt(device);
            }
        }

        @Override
        public void onScanFailed(int errorCode) {
            scanning = false;
            listener.onState(State.ERROR, "스캔 실패(" + errorCode + ")");
        }
    };

    static boolean looksLikeRing(String name) {
        return name != null && name.toUpperCase(java.util.Locale.US).startsWith("R08");
    }

    // ------------------------------------------------------------ GATT

    private void connectGatt(BluetoothDevice device) {
        if (!hasPermissions()) {
            listener.onState(State.ERROR, "블루투스 권한이 필요합니다");
            return;
        }
        disconnectGatt();
        listener.onState(State.CONNECTING, "연결 중…");
        try {
            gatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE);
        } catch (SecurityException exception) {
            listener.onState(State.ERROR, "블루투스 권한이 필요합니다");
        }
    }

    private void disconnectGatt() {
        notificationsReady = false;
        writing = false;
        writes.clear();
        handler.removeCallbacks(batteryPoll);
        if (gatt != null) {
            try {
                gatt.disconnect();
                gatt.close();
            } catch (RuntimeException ignored) {
                // 이미 닫힘
            }
            gatt = null;
        }
        writeChar = null;
        notifyChar = null;
    }

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status, int newState) {
            if (newState == BluetoothGatt.STATE_CONNECTED) {
                reconnectAttempt = 0;
                try {
                    g.discoverServices();
                } catch (RuntimeException ignored) {
                    // 서비스 탐색 실패는 아래 타임아웃/재시도로 처리
                }
            } else if (newState == BluetoothGatt.STATE_DISCONNECTED) {
                notificationsReady = false;
                listener.onState(State.DISCONNECTED, "연결 끊김");
                if (wanted) {
                    scheduleReconnect();
                }
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            BluetoothGattService service = g.getService(CONTROL_SERVICE);
            if (service == null) {
                listener.onState(State.ERROR, "반지 서비스를 찾지 못했습니다");
                return;
            }
            writeChar = service.getCharacteristic(CONTROL_WRITE);
            notifyChar = service.getCharacteristic(CONTROL_NOTIFY);
            if (writeChar == null || notifyChar == null) {
                listener.onState(State.ERROR, "반지 채널을 찾지 못했습니다");
                return;
            }
            try {
                g.setCharacteristicNotification(notifyChar, true);
                BluetoothGattDescriptor descriptor = notifyChar.getDescriptor(CCCD);
                if (descriptor != null) {
                    descriptor.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                    g.writeDescriptor(descriptor);
                } else {
                    onNotificationsReady();
                }
            } catch (SecurityException exception) {
                listener.onState(State.ERROR, "블루투스 권한이 필요합니다");
            }
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor descriptor, int status) {
            onNotificationsReady();
        }

        @Override
        public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic ch, int status) {
            writing = false;
            drainWrites();
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic ch, byte[] value) {
            handleNotification(value);
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic ch) {
            handleNotification(ch.getValue());
        }
    };

    private void onNotificationsReady() {
        notificationsReady = true;
        listener.onState(State.CONNECTED, "연결됨");
        if (inputEnabled) {
            applyAppType(appType);
        } else {
            touchOff();
        }
        requestBattery();
        scheduleBatteryPoll();
    }

    private void scheduleReconnect() {
        if (!wanted || reconnectAttempt >= RECONNECT_BACKOFF_MS.length) {
            return;
        }
        long delay = RECONNECT_BACKOFF_MS[reconnectAttempt++];
        handler.postDelayed(() -> {
            if (!wanted) {
                return;
            }
            if (target != null) {
                connectGatt(target);
            } else {
                startScan();
            }
        }, delay);
    }

    // ------------------------------------------------------------ 쓰기/알림

    private boolean write(byte[] data) {
        if (writeChar == null) {
            return false;
        }
        writes.add(data);
        drainWrites();
        return true;
    }

    private void drainWrites() {
        if (writing || gatt == null || writeChar == null || writes.isEmpty()) {
            return;
        }
        byte[] next = writes.poll();
        if (next == null) {
            return;
        }
        writing = true;
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                gatt.writeCharacteristic(writeChar, next, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
            } else {
                writeChar.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
                writeChar.setValue(next);
                gatt.writeCharacteristic(writeChar);
            }
        } catch (SecurityException exception) {
            writing = false;
            listener.onState(State.ERROR, "블루투스 권한이 필요합니다");
        } catch (RuntimeException exception) {
            writing = false;
            Log.w(TAG, "write failed", exception);
        }
    }

    private void handleNotification(byte[] value) {
        if (value == null || value.length < RingProtocol.LENGTH) {
            return;
        }
        byte[] frame = new byte[RingProtocol.LENGTH];
        System.arraycopy(value, 0, frame, 0, RingProtocol.LENGTH);
        if (!RingProtocol.isValid(frame)) {
            return;
        }
        int opcode = RingProtocol.opcode(frame);
        if (opcode == RingProtocol.OP_BATTERY) {
            int percent = RingProtocol.batteryPercent(frame);
            if (percent >= 0) {
                listener.onBattery(percent, RingProtocol.batteryCharging(frame));
            }
            return;
        }
        if (opcode == RingProtocol.OP_MEASURE_START || opcode == RingProtocol.OP_MEASURE_STOP) {
            handleHealth(frame, opcode == RingProtocol.OP_MEASURE_STOP);
        }
    }

    private void handleHealth(byte[] frame, boolean finalFrame) {
        HealthMetric metric = activeMetric;
        if (metric == null) {
            return;
        }
        int type = frame[1] & 0xFF;
        if (type != metric.manualType) {
            return;
        }
        int error;
        int raw;
        if (finalFrame) {
            // 정지 응답은 [opcode, type, value, error]
            raw = frame[2] & 0xFF;
            error = frame[3] & 0xFF;
        } else {
            // 진행 응답은 [opcode, type, error, value]
            error = frame[2] & 0xFF;
            raw = frame[3] & 0xFF;
        }
        boolean valid = error == 0 && metric.isValidRaw(raw);
        if (valid) {
            lastRaw = raw;
        }
        if (finalFrame) {
            handler.removeCallbacks(healthTimeout);
            activeMetric = null;
            listener.onHealth(metric, valid ? raw : lastRaw, valid || lastRaw > 0);
            return;
        }
        if (valid && System.currentTimeMillis() - healthStartedAt > HEALTH_STOP_DELAY_MS) {
            activeMetric = null;
            handler.removeCallbacks(healthTimeout);
            listener.onHealth(metric, raw, true);
            write(RingProtocol.measureStop(metric.manualType, raw));
        }
    }

    // ------------------------------------------------------------ 권한

    private boolean hasPermissions() {
        if (Build.VERSION.SDK_INT >= 31) {
            return context.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
                    && context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
        }
        return context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }
}
