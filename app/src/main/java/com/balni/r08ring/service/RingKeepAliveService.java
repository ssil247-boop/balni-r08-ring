package com.balni.r08ring.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import com.balni.r08ring.R;
import com.balni.r08ring.ble.RingHub;
import com.balni.r08ring.core.BatteryText;
import com.balni.r08ring.ui.MainActivity;

/**
 * 반지 연결을 계속 살려 두고, 안드로이드가 앱을 잠재우거나 재부팅해도 스스로 되살린다.
 * 접근성 서비스가 꺼졌는지도 주기적으로 확인해 한 줄 안내를 띄운다.
 */
public final class RingKeepAliveService extends Service {

    private static final String CHANNEL = "balni_ring_keep_alive";
    private static final int NOTIFICATION_ID = 4108;
    private static final long WATCH_MS = 60_000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean watching;

    /** 배터리·연결 상태가 바뀌면 알림 줄의 '반지 XX%' 를 바로 고친다. */
    private final RingHub.Observer hubObserver = () -> updateNotification(accessibilityAlive());

    private final Runnable watch = new Runnable() {
        @Override
        public void run() {
            RingHub hub = RingHub.get(RingKeepAliveService.this);
            if (!hub.prefs().wantConnected()) {
                stopSelf();
                watching = false;
                return;
            }
            if (!hub.isConnected() && hub.state() != com.balni.r08ring.ble.RingBle.State.SCANNING
                    && hub.state() != com.balni.r08ring.ble.RingBle.State.CONNECTING) {
                hub.connect();
            }
            boolean alive = accessibilityAlive();
            if (!alive) {
                // 셸 권한이 있는 기기라면 조용히 다시 켜 본다(없으면 안내만 남는다).
                alive = AccessibilityFixer.tryEnable(RingKeepAliveService.this);
            }
            updateNotification(alive);
            handler.postDelayed(this, WATCH_MS);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
        startForeground(NOTIFICATION_ID, buildNotification(accessibilityAlive()));
        RingHub.get(this).addObserver(hubObserver);
        // 폰 피클 브릿지에 미리 붙어 둔다(안경에 피클이 없을 때 반지 터치가 바로 나가게).
        PickleBridgeClient.get(this).preconnect();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!watching) {
            watching = true;
            handler.post(watch);
        }
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        watching = false;
        handler.removeCallbacksAndMessages(null);
        RingHub.get(this).removeObserver(hubObserver);
        super.onDestroy();
    }

    private boolean accessibilityAlive() {
        return RingA11yService.get() != null || AccessibilityFixer.isEnabled(this);
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < 26) {
            return;
        }
        NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(CHANNEL,
                getString(R.string.keep_alive_channel), NotificationManager.IMPORTANCE_LOW);
        channel.setShowBadge(false);
        manager.createNotificationChannel(channel);
    }

    private Notification buildNotification(boolean accessibilityOn) {
        Intent open = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pending = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        RingHub hub = RingHub.get(this);
        String text = accessibilityOn ? "반지 입력 대기 중" : "접근성을 켜면 반지 조작이 됩니다";
        // 반지 배터리를 알림에서도 바로 본다(사용자 요청 "반지 배터리 표시해주고").
        // 값이 아직 없으면 '반지 --%' 로 자리를 지킨다.
        text = text + BatteryText.suffix(hub.battery(), hub.charging());
        return builder
                .setSmallIcon(R.drawable.ic_ring)
                .setContentTitle(getString(R.string.keep_alive_title))
                .setContentText(text)
                .setOngoing(true)
                .setContentIntent(pending)
                .setPriority(Notification.PRIORITY_LOW)
                .build();
    }

    private void updateNotification(boolean accessibilityOn) {
        NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.notify(NOTIFICATION_ID, buildNotification(accessibilityOn));
        }
    }

    /** 재부팅/업데이트 뒤 스스로 다시 시작한다. */
    public static void restartIfWanted(Context context) {
        RingHub hub = RingHub.get(context);
        if (hub.prefs().wantConnected()) {
            try {
                context.startService(new Intent(context, RingKeepAliveService.class));
            } catch (RuntimeException ignored) {
                // 백그라운드 시작 제한에 걸리면 앱을 열 때 다시 시작된다.
            }
        }
    }
}
