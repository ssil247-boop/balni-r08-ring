package com.balni.r08ring.service;

import android.app.AlarmManager;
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
import android.os.SystemClock;

import com.balni.r08ring.R;
import com.balni.r08ring.ble.RingBle;
import com.balni.r08ring.ble.RingHub;
import com.balni.r08ring.core.BatteryText;
import com.balni.r08ring.core.KeepAlivePlan;
import com.balni.r08ring.ui.MainActivity;

/**
 * 반지 연결을 계속 살려 두고, 안드로이드가 앱을 잠재우거나 재부팅해도 스스로 되살린다.
 * 접근성 서비스가 꺼졌는지도 주기적으로 확인해 한 줄 안내를 띄운다.
 *
 * <p>1.8 — 사용자 보고 <b>"앱에서 나오면 접근성이 꺼져."</b> 에 대한 수정.</p>
 * <ul>
 *   <li>확인 주기 {@code 60초 → }{@link KeepAlivePlan#WATCH_MS 5초}. 접근성이 꺼지면 5초 안에
 *       경고가 뜨고, 셸 권한이 있는 기기라면 5초마다 조용히 다시 켜 본다.</li>
 *   <li>{@link #onTaskRemoved(Intent)} — 앱 태스크가 닫히면 감시 고리를 <b>즉시</b> 다시 돌리고,
 *       프로세스가 통째로 죽는 경우를 대비해 0.5초 뒤 알람으로 자기 자신을 다시 예약한다.</li>
 *   <li>안드로이드 8+ 표준인 {@code startForegroundService} 로 시작한다({@link #start(Context)}).</li>
 * </ul>
 */
public final class RingKeepAliveService extends Service {

    private static final String CHANNEL = "balni_ring_keep_alive";
    /** 접근성이 꺼졌을 때 쓰는 경고 채널 — 대기 채널(무음)과 달리 한 번은 눈에 띈다. */
    private static final String CHANNEL_WARNING = "balni_ring_keep_alive_warning";
    private static final int NOTIFICATION_ID = 4108;
    private static final long WATCH_MS = KeepAlivePlan.WATCH_MS;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean watching;
    /** 직전 확인에서 접근성이 살아 있었는지 — 꺼짐/켜짐이 <b>바뀔 때만</b> 진단 로그에 남긴다. */
    private boolean lastAlive;
    private boolean lastAliveKnown;

    /** 배터리·연결 상태가 바뀌면 알림 줄의 '반지 XX%' 를 바로 고친다. */
    private final RingHub.Observer hubObserver = () -> updateNotification(accessibilityAlive());

    private final Runnable watch = new Runnable() {
        @Override
        public void run() {
            RingHub hub = RingHub.get(RingKeepAliveService.this);
            if (!KeepAlivePlan.keepWatching(hub.prefs().wantConnected())) {
                watching = false;
                stopSelf();
                return;
            }
            RingBle.State state = hub.state();
            if (KeepAlivePlan.reconnectDue(hub.isConnected(),
                    state == RingBle.State.SCANNING, state == RingBle.State.CONNECTING)) {
                hub.connect();
            }
            boolean alive = accessibilityAlive();
            if (KeepAlivePlan.fixAttemptDue(alive)) {
                // 셸 권한이 있는 기기라면 조용히 다시 켜 본다(없으면 안내만 남는다).
                boolean fixed = AccessibilityFixer.tryEnable(RingKeepAliveService.this);
                if (fixed) {
                    RingDiagLog.event(RingKeepAliveService.this, "셸로 접근성 다시 켬");
                }
                alive = fixed;
            }
            if (!lastAliveKnown || lastAlive != alive) {
                // 1.8 진단 로그 — 5초마다 쓰지 않고, 상태가 바뀔 때 한 줄만 남긴다.
                RingDiagLog.event(RingKeepAliveService.this,
                        alive ? "접근성 다시 켜짐" : "접근성 꺼짐 감지");
                lastAlive = alive;
                lastAliveKnown = true;
            }
            if (!alive) {
                // 1.9 — 자동 유지(Self-arm)를 설치해 두었으면 셸 워치독이 살아 있는지 확인한다.
                // 보통은 워치독이 1초 안에 먼저 켜 준다. 여기서는 30초에 한 번만 백업으로 부른다.
                SelfArmController.requestAutoRearm(RingKeepAliveService.this, "접근성 꺼짐");
            }
            updateNotification(alive);
            handler.postDelayed(this, WATCH_MS);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        createChannels();
        startForeground(NOTIFICATION_ID, buildNotification(accessibilityAlive()));
        RingHub.get(this).addObserver(hubObserver);
        // 폰 피클 브릿지에 미리 붙어 둔다(안경에 피클이 없을 때 반지 터치가 바로 나가게).
        PickleBridgeClient.get(this).preconnect();
        RingDiagLog.event(this, "감시 서비스 시작");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        startWatch();
        return START_STICKY;
    }

    /**
     * 앱 태스크가 닫힐 때(최근 목록에서 지우기·홈으로 나가기) — 5초를 기다리지 않고 바로 확인하고,
     * 프로세스가 죽어도 돌아오도록 알람을 걸어 둔다.
     * {@code android:stopWithTask="false"} 라 서비스 자체는 살아 있고, 이 콜백은 그 위의 안전장치다.
     */
    @Override
    public void onTaskRemoved(Intent rootIntent) {
        RingHub hub = RingHub.get(this);
        if (KeepAlivePlan.restartOnTaskRemoved(hub.prefs().wantConnected())) {
            RingDiagLog.event(this, "앱 태스크 닫힘 — 감시 재예약");
            startWatch();
            scheduleRestart();
        }
        super.onTaskRemoved(rootIntent);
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

    /** 감시 고리를 (다시) 건다 — 이미 돌고 있으면 예약을 새로 잡아 중복 고리를 만들지 않는다. */
    private void startWatch() {
        watching = true;
        handler.removeCallbacks(watch);
        handler.post(watch);
    }

    /** 프로세스가 통째로 죽는 경우를 대비한 되살리기 알람. 알람이 앱을 백그라운드에서 깨운다. */
    private void scheduleRestart() {
        AlarmManager manager = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
        if (manager == null) {
            return;
        }
        Intent intent = new Intent(this, RingKeepAliveService.class);
        PendingIntent pending = PendingIntent.getForegroundService(this,
                KeepAlivePlan.ALARM_REQUEST, intent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        long at = KeepAlivePlan.alarmAt(SystemClock.elapsedRealtime());
        try {
            if (Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms()) {
                manager.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pending);
            } else {
                manager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pending);
            }
        } catch (SecurityException | IllegalArgumentException exactFailed) {
            try {
                // 정확한 알람 권한이 없는 기기 — 조금 늦게라도 되살아나게 둔다.
                manager.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pending);
            } catch (RuntimeException ignored) {
                // 알람조차 막히면 START_STICKY 와 포그라운드 서비스가 마지막 방어선이다.
            }
        }
    }

    private boolean accessibilityAlive() {
        return RingA11yService.get() != null || AccessibilityFixer.isEnabled(this);
    }

    private void createChannels() {
        if (Build.VERSION.SDK_INT < 26) {
            return;
        }
        NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager == null) {
            return;
        }
        NotificationChannel quiet = new NotificationChannel(CHANNEL,
                getString(R.string.keep_alive_channel), NotificationManager.IMPORTANCE_LOW);
        quiet.setShowBadge(false);
        manager.createNotificationChannel(quiet);

        NotificationChannel warning = new NotificationChannel(CHANNEL_WARNING,
                getString(R.string.keep_alive_warning_channel), NotificationManager.IMPORTANCE_DEFAULT);
        warning.setShowBadge(true);
        warning.setDescription(getString(R.string.keep_alive_warning_channel_desc));
        manager.createNotificationChannel(warning);
    }

    private Notification buildNotification(boolean accessibilityOn) {
        Intent open = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pending = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        boolean warn = KeepAlivePlan.warning(accessibilityOn);
        String channel = warn ? CHANNEL_WARNING : CHANNEL;
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, channel)
                : new Notification.Builder(this);
        RingHub hub = RingHub.get(this);
        // 반지 배터리를 알림에서도 바로 본다(사용자 요청 "반지 배터리 표시해주고").
        // 값이 아직 없으면 '반지 --%' 로 자리를 지킨다.
        String text = KeepAlivePlan.notificationText(accessibilityOn,
                BatteryText.suffix(hub.battery(), hub.charging()));
        return builder
                .setSmallIcon(R.drawable.ic_ring)
                .setContentTitle(getString(R.string.keep_alive_title))
                .setContentText(text)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(pending)
                .setPriority(warn ? Notification.PRIORITY_DEFAULT : Notification.PRIORITY_LOW)
                .build();
    }

    private void updateNotification(boolean accessibilityOn) {
        NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (manager != null) {
            manager.notify(NOTIFICATION_ID, buildNotification(accessibilityOn));
        }
    }

    /**
     * 감시 서비스를 시작한다 — 안드로이드 8+ 는 {@code startForegroundService} 를 써야
     * 백그라운드에서 시작해도 시스템이 5초 안에 죽이지 않는다.
     */
    public static void start(Context context) {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(new Intent(context, RingKeepAliveService.class));
            } else {
                context.startService(new Intent(context, RingKeepAliveService.class));
            }
        } catch (RuntimeException ignored) {
            // 백그라운드 시작 제한(안드로이드 12+)에 걸리면 앱을 열 때 다시 시작된다.
        }
    }

    /** 재부팅/업데이트 뒤 스스로 다시 시작한다. */
    public static void restartIfWanted(Context context) {
        boolean want = RingHub.get(context).prefs().wantConnected();
        if (KeepAlivePlan.startMode(Build.VERSION.SDK_INT, want) != KeepAlivePlan.Start.NONE) {
            start(context);
        }
    }
}
