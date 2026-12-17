package com.balni.r08ring.phone;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import com.balni.r08ring.spp.BridgeMessage;
import com.balni.r08ring.spp.CallLog;
import com.balni.r08ring.spp.SppProto;

import java.util.Locale;
import java.util.TimeZone;

/**
 * 안경의 반지 터치를 받아 폰의 피클을 여는 초경량 포그라운드 서비스.
 *
 * <p>블루투스 SPP 서버를 열어 두고, 안경이 {@code PICKLE_CALL} 을 보내면 곧바로
 * {@code pickle://call}(없으면 피클 앱 런처)을 연다. 결과는 {@code call_result} 로 안경에 돌려주고,
 * 알림과 화면의 "마지막 안경 호출"에 남긴다.</p>
 */
public final class PickleBridgeService extends Service implements BridgeServer.Listener {

    private static final String TAG = "BalniPickleBridgeSvc";
    public static final String ACTION_STOP = "com.balni.r08ring.phone.STOP_BRIDGE";
    private static final String CHANNEL = "balni_pickle_bridge_status";
    private static final int NOTIFICATION_ID = 5104;

    /** 화면이 서비스에 묶이지 않고 읽는 상태값. */
    static volatile int clients;
    static volatile String clientName = "";
    static volatile boolean running;

    private final Handler main = new Handler(Looper.getMainLooper());
    private BridgeServer server;
    private BridgePrefs prefs;

    /**
     * 블루투스를 껐다 켜면 SPP 서버 소켓이 죽는다 — 다시 열어 준다(앱을 다시 열지 않아도 되게).
     */
    private final BroadcastReceiver bluetoothState = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) {
                return;
            }
            int state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR);
            if (state == BluetoothAdapter.STATE_ON) {
                openServer();
            } else if (state == BluetoothAdapter.STATE_TURNING_OFF || state == BluetoothAdapter.STATE_OFF) {
                if (server != null) {
                    server.stop();
                }
            }
        }
    };

    public static void start(Context context) {
        Intent intent = new Intent(context, PickleBridgeService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(intent);
            } else {
                context.startService(intent);
            }
        } catch (RuntimeException exception) {
            Log.w(TAG, "브릿지 서비스를 시작하지 못했습니다: " + exception.getMessage());
        }
    }

    public static void stop(Context context) {
        context.stopService(new Intent(context, PickleBridgeService.class));
    }

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = new BridgePrefs(this);
        createChannel();
        try {
            startForeground(NOTIFICATION_ID, buildNotification());
        } catch (RuntimeException exception) {
            // 안드로이드 14+: connectedDevice 형 포그라운드 서비스는 블루투스 권한이 있어야 열린다.
            Log.w(TAG, "포그라운드 서비스를 열지 못했습니다: " + exception.getMessage());
            running = false;
            stopSelf();
            return;
        }
        running = true;
        openServer();
        IntentFilter filter = new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(bluetoothState, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(bluetoothState, filter);
        }
    }

    /** 서버 소켓을 (다시) 연다. */
    private void openServer() {
        if (server != null) {
            server.stop();
            server = null;
        }
        server = new BridgeServer(this, this);
        server.start();
        if (!server.isRunning()) {
            Log.w(TAG, "SPP 서버가 아직 안 열렸습니다 — 블루투스가 켜지면 다시 시도합니다");
        }
        updateNotification();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            prefs.setEnabled(false);
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        try {
            unregisterReceiver(bluetoothState);
        } catch (RuntimeException ignored) {
            // 등록 전이거나 이미 해제
        }
        if (server != null) {
            server.stop();
            server = null;
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ---- BridgeServer.Listener ----

    @Override
    public void onClientsChanged(int count, String deviceName) {
        clients = count;
        clientName = deviceName == null ? "" : deviceName;
        updateNotification();
    }

    @Override
    public void onMessage(String line, BridgeServer.Sender reply) {
        BridgeMessage message = BridgeMessage.parse(line);
        if (message == null || !message.isKnown()) {
            Log.d(TAG, "무시: " + line);
            return;
        }
        switch (message.type()) {
            case SppProto.T_HELLO:
                prefs.saveGlasses(message.name(), message.appCode(), message.appVersion(),
                        System.currentTimeMillis());
                reply.send(BridgeMessage.welcome(message.id(), System.currentTimeMillis(),
                        appCode(), appVersion()).toLine());
                updateNotification();
                Log.i(TAG, "안경 hello: " + message.name() + " " + message.appVersion());
                break;
            case SppProto.T_PING:
                reply.send(BridgeMessage.pong(message.id(), System.currentTimeMillis()).toLine());
                break;
            case SppProto.T_PICKLE_CALL:
                handlePickleCall(message, reply);
                break;
            default:
                break;
        }
    }

    private void handlePickleCall(BridgeMessage call, BridgeServer.Sender reply) {
        long at = System.currentTimeMillis();
        PickleCall.Result result = PickleCall.open(this);
        prefs.saveCall(at, result.route, result.detail);
        reply.send(BridgeMessage.callResult(call.id(), System.currentTimeMillis(),
                result.route, result.detail).toLine());
        updateNotification();
        Log.i(TAG, "안경 피클 호출 → " + result.route.wire + " (" + result.detail + ")");
        main.post(() -> android.widget.Toast.makeText(this,
                "안경에서 피클 호출 — " + CallLog.label(result.route),
                android.widget.Toast.LENGTH_SHORT).show());
    }

    // ---- 알림 ----

    private void createChannel() {
        if (Build.VERSION.SDK_INT < 26) {
            return;
        }
        NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(CHANNEL,
                "피클 브릿지 상태", NotificationManager.IMPORTANCE_LOW);
        channel.setShowBadge(false);
        manager.createNotificationChannel(channel);
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pending = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        return builder
                .setSmallIcon(R.drawable.ic_pickle_bridge)
                .setContentTitle("Balni 피클 브릿지")
                .setContentText(statusText())
                .setOngoing(true)
                .setContentIntent(pending)
                .setPriority(Notification.PRIORITY_LOW)
                .build();
    }

    private String statusText() {
        String head = clients > 0 ? "안경 연결됨" : "안경 연결 대기 중";
        if (prefs.lastCallAt() <= 0L) {
            return head;
        }
        return head + " · 마지막 호출 " + CallLog.describe(prefs.lastCallAt(), prefs.lastCallRoute(),
                TimeZone.getDefault(), Locale.KOREAN);
    }

    private void updateNotification() {
        NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.notify(NOTIFICATION_ID, buildNotification());
        }
    }

    private int appCode() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
        } catch (PackageManager.NameNotFoundException | RuntimeException exception) {
            return 0;
        }
    }

    private String appVersion() {
        try {
            return String.valueOf(getPackageManager().getPackageInfo(getPackageName(), 0).versionName);
        } catch (PackageManager.NameNotFoundException | RuntimeException exception) {
            return "";
        }
    }
}
