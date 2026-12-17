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
import android.bluetooth.le.ScanRecord;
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
import android.os.ParcelUuid;
import android.util.Log;

import com.balni.r08ring.core.BatteryPlan;
import com.balni.r08ring.core.HealthMetric;
import com.balni.r08ring.core.RingProtocol;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.Set;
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
    /** 기억한 주소로 바로 붙어 볼 때 기다리는 시간. 실패하면 페어링 기기 → 스캔 순으로 넘어간다. */
    private static final long DIRECT_CONNECT_TIMEOUT_MS = 12_000L;
    /** GATT 연결은 됐는데 서비스 탐색이 끝나지 않을 때. */
    private static final long SERVICE_TIMEOUT_MS = 10_000L;
    private static final long BATTERY_POLL_MS = BatteryPlan.POLL_MS;
    /** CCCD 알림을 켠 직후 배터리 응답이 없을 때 한 번 더 묻는 시각. */
    private static final long BATTERY_RETRY_MS = BatteryPlan.RETRY_MS;

    // 화면에 그대로 띄우는 오류 사유. 무엇을 고쳐야 하는지까지 한 줄에 담는다.
    static final String ERROR_SCAN_TIMEOUT = "반지 못 찾음 — 폰 QRing 연결 해제";
    static final String ERROR_NO_RESPONSE = "반지 응답 없음 — 폰 QRing 연결 해제";
    static final String ERROR_NO_SERVICE = "반지 서비스 미지원 — QRing 연결 해제";
    static final String ERROR_NO_CHANNEL = "반지 채널 없음 — QRing 연결 해제";
    static final String ERROR_PERMISSION = "블루투스 권한 필요";
    static final String ERROR_BLUETOOTH_OFF = "블루투스를 켜 주세요";
    static final String ERROR_NO_SCANNER = "블루투스 스캔을 쓸 수 없음";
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
    /** 이번 연결 시도에서 이미 해 본 단계(기억한 주소 / 페어링 기기). */
    private boolean triedRemembered;
    private boolean triedBonded;
    private boolean gattConnected;
    /** 반지 서비스가 없는 기기에 계속 붙는 무한 반복을 막는 카운터. */
    private int serviceFailures;
    private boolean writing;
    private boolean notificationsReady;
    private int reconnectAttempt;
    private int appType = RingProtocol.APP_TYPE_STABLE;
    private boolean inputEnabled = true;
    private String deviceName = "";
    /** 이번 연결에서 마지막으로 받은 배터리(%). 아직 못 받았으면 -1. */
    private int lastBattery = -1;

    private HealthMetric activeMetric;
    private int lastRaw;
    private long healthStartedAt;

    private final Runnable scanTimeout = () -> {
        if (!scanning) {
            return;
        }
        stopScan();
        listener.onState(State.ERROR, ERROR_SCAN_TIMEOUT);
        scheduleReconnect();
    };

    /** 연결이 안 끝난 채 시간이 지나면 다음 단계(페어링 기기 → 스캔)로 넘어간다. */
    private final Runnable connectGuard = () -> {
        if (!wanted || isReady() || gattConnected) {
            return;
        }
        disconnectGatt();
        connectPreferred();
    };

    /** GATT 는 붙었는데 반지 서비스가 응답하지 않을 때. */
    private final Runnable serviceGuard = () -> {
        if (!wanted || isReady()) {
            return;
        }
        listener.onState(State.ERROR, ERROR_NO_SERVICE);
        disconnectGatt();
        connectPreferred();
    };

    private final Runnable batteryPoll = () -> {
        if (isReady()) {
            requestBattery();
            scheduleBatteryPoll();
        }
    };

    /**
     * 알림(CCCD)을 켠 직후에 보낸 배터리 요청이 묻히는 경우가 있다. 2초 뒤에도 아직 값이
     * 없으면 한 번만 다시 물어본다(사용자 요청 "반지 배터리 표시해주고" — 화면에 --% 로 남지 않게).
     */
    private final Runnable batteryRetry = () -> {
        if (isReady() && BatteryPlan.shouldRetry(lastBattery)) {
            requestBattery();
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

    /** 마지막으로 붙은(또는 붙으려는) 반지 주소. RingHub 가 저장해 다음 실행에 바로 쓴다. */
    public String address() {
        if (targetAddress != null && !targetAddress.isEmpty()) {
            return targetAddress;
        }
        if (target == null) {
            return null;
        }
        try {
            return target.getAddress();
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /**
     * 연결 버튼. 스캔부터 하지 않고 ① 기억한 반지 주소 → ② 이미 페어링된 반지 → ③ 스캔
     * 순으로 시도한다. 반지가 폰/안경에 이미 페어링돼 있으면 광고를 기다리지 않고 붙는다.
     */
    public void connect() {
        start();
        wanted = true;
        reconnectAttempt = 0;
        if (isReady()) {
            listener.onState(State.CONNECTED, "연결됨");
            return;
        }
        if (!hasPermissions()) {
            listener.onState(State.ERROR, ERROR_PERMISSION);
            return;
        }
        if (adapter == null || !adapter.isEnabled()) {
            listener.onState(State.ERROR, ERROR_BLUETOOTH_OFF);
            return;
        }
        triedRemembered = false;
        triedBonded = false;
        connectPreferred();
    }

    /** 기억한 주소 → 페어링된 반지 → 스캔. 각 단계는 실패하면 다음 단계로 넘어간다. */
    private void connectPreferred() {
        if (!triedRemembered && targetAddress != null && !targetAddress.isEmpty()) {
            triedRemembered = true;
            BluetoothDevice remembered = remoteDevice(targetAddress);
            if (remembered != null) {
                target = remembered;
                if (deviceName == null || deviceName.isEmpty()) {
                    deviceName = safeName(remembered);
                }
                connectGatt(remembered);
                return;
            }
        }
        if (!triedBonded) {
            triedBonded = true;
            BluetoothDevice bonded = findBondedRing();
            if (bonded != null) {
                Log.i(TAG, "이미 페어링된 반지로 바로 연결: " + safeName(bonded));
                target = bonded;
                targetAddress = safeAddress(bonded);
                deviceName = safeName(bonded);
                connectGatt(bonded);
                return;
            }
        }
        startScan();
    }

    /** 이미 페어링(본딩)된 기기 중 반지로 보이는 것을 고른다. 확실한 이름을 우선한다. */
    private BluetoothDevice findBondedRing() {
        if (adapter == null) {
            return null;
        }
        Set<BluetoothDevice> bonded;
        try {
            bonded = adapter.getBondedDevices();
        } catch (SecurityException exception) {
            return null;
        }
        if (bonded == null || bonded.isEmpty()) {
            return null;
        }
        BluetoothDevice best = null;
        int bestRank = RingMatcher.RANK_NONE;
        for (BluetoothDevice device : bonded) {
            int rank = RingMatcher.rank(safeName(device));
            if (rank > bestRank) {
                bestRank = rank;
                best = device;
            }
            if (bestRank == RingMatcher.RANK_STRONG) {
                break;
            }
        }
        return best;
    }

    private BluetoothDevice remoteDevice(String address) {
        if (adapter == null || address == null || address.isEmpty()) {
            return null;
        }
        try {
            return adapter.getRemoteDevice(address);
        } catch (IllegalArgumentException | SecurityException exception) {
            return null;
        }
    }

    private static String safeName(BluetoothDevice device) {
        if (device == null) {
            return null;
        }
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                String alias = device.getAlias();
                if (alias != null && !alias.isEmpty()) {
                    return alias;
                }
            } catch (RuntimeException ignored) {
                // 별명을 못 읽으면 원래 이름으로 넘어간다.
            }
        }
        try {
            return device.getName();
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static String safeAddress(BluetoothDevice device) {
        try {
            return device == null ? null : device.getAddress();
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    public void disconnect() {
        wanted = false;
        reconnectAttempt = 0;
        handler.removeCallbacks(connectGuard);
        handler.removeCallbacks(serviceGuard);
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
            listener.onState(State.ERROR, ERROR_NO_SCANNER);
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
            listener.onState(State.ERROR, ERROR_PERMISSION);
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
            if (device == null) {
                return;
            }
            ScanRecord record = result.getScanRecord();
            String name = record != null ? record.getDeviceName() : null;
            if (name == null || name.isEmpty()) {
                name = safeName(device);
            }
            List<UUID> uuids = serviceUuids(record);
            if (!RingMatcher.isRing(RingMatcher.advertisesControlService(uuids), name)) {
                return;
            }
            stopScan();
            handler.removeCallbacks(connectGuard);
            handler.removeCallbacks(serviceGuard);
            deviceName = name == null ? "" : name;
            target = device;
            targetAddress = safeAddress(device);
            listener.onState(State.CONNECTING, "연결 중…");
            if (device.getBondState() != BluetoothDevice.BOND_BONDED) {
                try {
                    device.createBond();
                } catch (SecurityException ignored) {
                    // 권한이 풀리면 아래 연결 시도에서 다시 안내한다.
                }
                // 본딩이 끝나면 bondReceiver 가 connectGatt 를 부른다. 응답이 없으면 다시 찾는다.
                handler.postDelayed(connectGuard, DIRECT_CONNECT_TIMEOUT_MS);
            } else {
                connectGatt(device);
            }
        }

        @Override
        public void onScanFailed(int errorCode) {
            scanning = false;
            listener.onState(State.ERROR, "스캔 실패(" + errorCode + ") — 블루투스 껐다 켜기");
        }
    };

    /** 광고에 실린 서비스 UUID(목록·서비스 데이터 키)를 모은다. */
    private static List<UUID> serviceUuids(ScanRecord record) {
        List<UUID> result = new ArrayList<>();
        if (record == null) {
            return result;
        }
        List<ParcelUuid> advertised = record.getServiceUuids();
        if (advertised != null) {
            for (ParcelUuid parcel : advertised) {
                if (parcel != null) {
                    result.add(parcel.getUuid());
                }
            }
        }
        java.util.Map<ParcelUuid, byte[]> data = record.getServiceData();
        if (data != null) {
            for (ParcelUuid parcel : data.keySet()) {
                if (parcel != null) {
                    result.add(parcel.getUuid());
                }
            }
        }
        return result;
    }

    // ------------------------------------------------------------ GATT

    private void connectGatt(BluetoothDevice device) {
        if (!hasPermissions()) {
            listener.onState(State.ERROR, ERROR_PERMISSION);
            return;
        }
        if (device == null) {
            startScan();
            return;
        }
        disconnectGatt();
        listener.onState(State.CONNECTING, "연결 중…");
        handler.removeCallbacks(connectGuard);
        handler.postDelayed(connectGuard, DIRECT_CONNECT_TIMEOUT_MS);
        try {
            gatt = device.connectGatt(context, false, gattCallback, BluetoothDevice.TRANSPORT_LE);
        } catch (SecurityException exception) {
            listener.onState(State.ERROR, ERROR_PERMISSION);
        }
    }

    private void disconnectGatt() {
        notificationsReady = false;
        writing = false;
        gattConnected = false;
        writes.clear();
        lastBattery = -1;
        handler.removeCallbacks(batteryPoll);
        handler.removeCallbacks(batteryRetry);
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
                gattConnected = true;
                handler.removeCallbacks(connectGuard);
                handler.removeCallbacks(serviceGuard);
                handler.postDelayed(serviceGuard, SERVICE_TIMEOUT_MS);
                try {
                    g.discoverServices();
                } catch (RuntimeException ignored) {
                    // 서비스 탐색 실패는 아래 타임아웃/재시도로 처리
                }
            } else if (newState == BluetoothGatt.STATE_DISCONNECTED) {
                notificationsReady = false;
                gattConnected = false;
                handler.removeCallbacks(connectGuard);
                handler.removeCallbacks(serviceGuard);
                if (status != BluetoothGatt.GATT_SUCCESS && wanted) {
                    // 연결 시도 자체가 실패(133 등). 화면에 사유를 남기고 다음 단계로 넘어간다.
                    listener.onState(State.ERROR, ERROR_NO_RESPONSE);
                } else {
                    listener.onState(State.DISCONNECTED, "연결 끊김");
                }
                if (wanted) {
                    scheduleReconnect();
                }
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            BluetoothGattService service = g.getService(CONTROL_SERVICE);
            if (service == null) {
                // 반지가 아닌 기기에 붙었을 수 있다. 기억한 주소를 버리고 다시 찾는다.
                serviceFailures++;
                targetAddress = null;
                target = null;
                listener.onState(State.ERROR, ERROR_NO_SERVICE);
                disconnectGatt();
                if (serviceFailures < 3) {
                    triedRemembered = true;
                    triedBonded = true;
                    startScan();
                } else {
                    // 같은 기기에 몇 번 붙었다 떨어지기를 반복하지 않는다.
                    serviceFailures = 0;
                    scheduleReconnect();
                }
                return;
            }
            writeChar = service.getCharacteristic(CONTROL_WRITE);
            notifyChar = service.getCharacteristic(CONTROL_NOTIFY);
            if (writeChar == null || notifyChar == null) {
                listener.onState(State.ERROR, ERROR_NO_CHANNEL);
                disconnectGatt();
                scheduleReconnect();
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
                listener.onState(State.ERROR, ERROR_PERMISSION);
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
        serviceFailures = 0;
        handler.removeCallbacks(connectGuard);
        handler.removeCallbacks(serviceGuard);
        listener.onState(State.CONNECTED, "연결됨");
        if (inputEnabled) {
            applyAppType(appType);
        } else {
            touchOff();
        }
        requestBattery();
        scheduleBatteryPoll();
        handler.removeCallbacks(batteryRetry);
        handler.postDelayed(batteryRetry, BATTERY_RETRY_MS);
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
            triedRemembered = false;
            triedBonded = false;
            connectPreferred();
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
            listener.onState(State.ERROR, ERROR_PERMISSION);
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
                lastBattery = percent;
                handler.removeCallbacks(batteryRetry);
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
