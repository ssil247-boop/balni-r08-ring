package com.balni.r08ring.service;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.balni.r08ring.ble.RingHub;
import com.balni.r08ring.core.PicklePlan;
import com.balni.r08ring.spp.BridgeMessage;
import com.balni.r08ring.spp.PhoneCallRoute;
import com.balni.r08ring.spp.SppProto;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.List;

/**
 * 안경 → 폰 피클 브릿지 SPP 클라이언트.
 *
 * <p>폰이 {@code BalniPickleBridge} 서비스 UUID 로 열어 둔 RFCOMM 소켓에 붙어
 * {@code PICKLE_CALL} 한 줄을 보낸다. 폰과 안경은 이미 블루투스 오디오(HFP)로 짝지어져 있어서,
 * 폰에서 피클 통화가 열리면 안경의 마이크·스피커로 바로 말할 수 있다.</p>
 *
 * <p>반지 터치 순간에 소켓을 새로 열면 1~2초가 걸리므로, 한 번 붙은 소켓은 계속 살려 두고
 * 필요할 때(앱 화면을 열 때) 미리 붙어 둔다. 붙지 않은 상태에서 부르면 짧게 붙어 보는 일을
 * 백그라운드로 넘기고 안경 화면에는 "폰 피클 부름"을 먼저 띄운다(입력이 멈추지 않게).</p>
 */
public final class PickleBridgeClient {

    private static final String TAG = "BalniPickleBridge";

    /** 부르는 요청의 결과. */
    public enum Result {
        /** 이미 붙어 있어 바로 보냈다. */
        SENT,
        /** 붙는 중 — 백그라운드에서 붙어 보내고, 실패하면 안내를 띄운다. */
        QUEUED,
        /** 블루투스가 꺼져 있거나 짝지은 폰이 없다 — 안내만. */
        UNAVAILABLE
    }

    private static PickleBridgeClient instance;

    public static synchronized PickleBridgeClient get(Context context) {
        if (instance == null) {
            instance = new PickleBridgeClient(context.getApplicationContext());
        }
        return instance;
    }

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());

    private volatile BluetoothSocket socket;
    private volatile BufferedWriter writer;
    private volatile boolean connecting;
    private volatile boolean welcomed;
    private String lastAddress = "";

    private PickleBridgeClient(Context context) {
        this.context = context;
    }

    public boolean isConnected() {
        return writer != null;
    }

    /** 앱 화면을 열 때 미리 붙어 두면 다음 반지 터치가 곧바로 나간다. */
    public void preconnect() {
        if (writer != null || connecting) {
            return;
        }
        Thread thread = new Thread(() -> connect(null, 12_000L), "balni-pickle-preconnect");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * 폰 피클을 부른다. 안경 화면이 멈추지 않도록 오래 기다리지 않는다.
     *
     * @param source {@link SppProto#SRC_RING} 또는 {@link SppProto#SRC_HOLD}
     */
    public Result requestPickleCall(String source) {
        BridgeMessage call = BridgeMessage.pickleCall(BridgeMessage.newId(),
                System.currentTimeMillis(), source == null ? SppProto.SRC_RING : source);
        if (send(call.toLine())) {
            return Result.SENT;
        }
        BluetoothAdapter adapter = adapter();
        if (adapter == null || !adapter.isEnabled()) {
            return Result.UNAVAILABLE;
        }
        List<BluetoothDevice> candidates = candidates(adapter);
        if (candidates.isEmpty()) {
            return Result.UNAVAILABLE;
        }
        Thread thread = new Thread(() -> {
            if (connect(call.toLine(), 4_000L)) {
                announce("폰 피클 부름");
            } else {
                announce(SppProto.HINT_BRIDGE_OFF);
            }
        }, "balni-pickle-call");
        thread.setDaemon(true);
        thread.start();
        return Result.QUEUED;
    }

    /**
     * 붙어 있지 않으면 붙는다.
     *
     * @param firstLine 붙자마자 보낼 줄(없으면 hello 만)
     * @return 붙었고(그리고 보냈다면 보냈고) true
     */
    private boolean connect(String firstLine, long budgetMs) {
        if (writer != null) {
            return firstLine == null || send(firstLine);
        }
        synchronized (this) {
            if (writer != null) {
                return firstLine == null || send(firstLine);
            }
            if (connecting) {
                // 미리 붙는 중이면 끝날 때까지만 잠깐 기다린다(입력을 오래 막지 않는다).
                long until = android.os.SystemClock.uptimeMillis() + Math.min(budgetMs, 1_500L);
                while (connecting && android.os.SystemClock.uptimeMillis() < until) {
                    try {
                        Thread.sleep(80L);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
                return writer != null && (firstLine == null || send(firstLine));
            }
            connecting = true;
        }
        long deadline = android.os.SystemClock.uptimeMillis() + budgetMs;
        BluetoothSocket opened = null;
        BluetoothDevice used = null;
        try {
            BluetoothAdapter adapter = adapter();
            if (adapter == null || !adapter.isEnabled()) {
                return false;
            }
            try {
                adapter.cancelDiscovery();
            } catch (RuntimeException ignored) {
                // 검색 중이 아니면 그만
            }
            for (BluetoothDevice device : candidates(adapter)) {
                if (android.os.SystemClock.uptimeMillis() > deadline) {
                    break;
                }
                opened = tryOpen(device);
                if (opened != null) {
                    used = device;
                    break;
                }
            }
            if (opened == null) {
                return false;
            }
            BufferedWriter out = new BufferedWriter(new OutputStreamWriter(opened.getOutputStream(), "UTF-8"));
            socket = opened;
            writer = out;
            welcomed = false;
            lastAddress = safeAddress(used);
            startReader(opened);
            send(BridgeMessage.hello(BridgeMessage.newId(), System.currentTimeMillis(),
                    "Balni 스마트링", appCode(), appVersion()).toLine());
            Log.i(TAG, "폰 브릿지 연결됨: " + lastAddress);
            if (firstLine != null) {
                return send(firstLine);
            }
            return true;
        } catch (Exception exception) {
            Log.w(TAG, "폰 브릿지 연결 실패: " + exception.getMessage());
            closeQuietly(opened);
            return false;
        } finally {
            connecting = false;
        }
    }

    @SuppressLint("MissingPermission")
    private BluetoothAdapter adapter() {
        BluetoothManager manager = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
        return manager == null ? null : manager.getAdapter();
    }

    @SuppressLint("MissingPermission")
    private List<BluetoothDevice> candidates(BluetoothAdapter adapter) {
        List<BluetoothDevice> phones = new ArrayList<>();
        List<BluetoothDevice> others = new ArrayList<>();
        try {
            for (BluetoothDevice device : adapter.getBondedDevices()) {
                if (device.getBluetoothClass() != null
                        && device.getBluetoothClass().getMajorDeviceClass() == 0x200) {
                    phones.add(device);
                } else {
                    others.add(device);
                }
            }
        } catch (RuntimeException exception) {
            Log.w(TAG, "짝지은 기기를 읽지 못했습니다: " + exception.getMessage());
        }
        // 지난번에 붙었던 폰을 맨 앞으로.
        if (!lastAddress.isEmpty()) {
            for (BluetoothDevice device : phones) {
                if (lastAddress.equals(safeAddress(device))) {
                    phones.remove(device);
                    phones.add(0, device);
                    break;
                }
            }
        }
        List<BluetoothDevice> all = new ArrayList<>(phones);
        all.addAll(others);
        return all;
    }

    @SuppressLint("MissingPermission")
    private BluetoothSocket tryOpen(BluetoothDevice device) {
        BluetoothSocket insecure = null;
        BluetoothSocket secure = null;
        try {
            insecure = device.createInsecureRfcommSocketToServiceRecord(SppProto.SERVICE_UUID);
            insecure.connect();
            return insecure;
        } catch (Exception exception) {
            closeQuietly(insecure);
        }
        try {
            secure = device.createRfcommSocketToServiceRecord(SppProto.SERVICE_UUID);
            secure.connect();
            return secure;
        } catch (Exception exception) {
            closeQuietly(secure);
        }
        return null;
    }

    private void startReader(BluetoothSocket opened) {
        Thread thread = new Thread(() -> {
            try {
                BufferedReader reader = new BufferedReader(
                        new InputStreamReader(opened.getInputStream(), "UTF-8"));
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.length() > SppProto.MAX_LINE) {
                        continue;
                    }
                    handle(line);
                }
            } catch (Exception exception) {
                if (writer != null) {
                    Log.i(TAG, "폰 브릿지 연결 끊김: " + exception.getMessage());
                }
            } finally {
                drop(opened);
            }
        }, "balni-pickle-reader");
        thread.setDaemon(true);
        thread.start();
    }

    private void handle(String line) {
        BridgeMessage message = BridgeMessage.parse(line);
        if (message == null || !message.isKnown()) {
            return;
        }
        switch (message.type()) {
            case SppProto.T_WELCOME:
                welcomed = true;
                break;
            case SppProto.T_PING:
                send(BridgeMessage.pong(message.id(), System.currentTimeMillis()).toLine());
                break;
            case SppProto.T_CALL_RESULT:
                PhoneCallRoute route = message.route();
                announce(PicklePlan.resultMessage(message.ok(), route));
                break;
            default:
                break;
        }
    }

    private void drop(BluetoothSocket opened) {
        if (socket == opened) {
            socket = null;
            writer = null;
            welcomed = false;
        }
        closeQuietly(opened);
    }

    private boolean send(String line) {
        BufferedWriter out = writer;
        if (out == null) {
            return false;
        }
        try {
            synchronized (out) {
                out.write(line);
                out.newLine();
                out.flush();
            }
            return true;
        } catch (Exception exception) {
            Log.w(TAG, "전송 실패: " + exception.getMessage());
            BluetoothSocket current = socket;
            socket = null;
            writer = null;
            closeQuietly(current);
            return false;
        }
    }

    private void announce(String text) {
        main.post(() -> RingHub.get(context).setMessage(text));
    }

    private static void closeQuietly(BluetoothSocket target) {
        if (target == null) {
            return;
        }
        try {
            target.close();
        } catch (Exception ignored) {
            // 이미 닫힘
        }
    }

    @SuppressLint("MissingPermission")
    private static String safeAddress(BluetoothDevice device) {
        try {
            return device.getAddress();
        } catch (RuntimeException exception) {
            return "";
        }
    }

    private int appCode() {
        try {
            return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionCode;
        } catch (PackageManager.NameNotFoundException | RuntimeException exception) {
            return 0;
        }
    }

    private String appVersion() {
        try {
            return String.valueOf(context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0).versionName);
        } catch (PackageManager.NameNotFoundException | RuntimeException exception) {
            return "";
        }
    }
}
