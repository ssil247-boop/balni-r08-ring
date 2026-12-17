package com.balni.r08ring.service;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;

import com.balni.r08ring.core.SelfArmPlan;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 1.9 — <b>접근성 자동 유지 (Self-arm)</b> 실행기.
 *
 * <p>부가기능에서 {@code 접근성 자동 유지 (Self-arm)} 를 누르면, 로컬 ADB 루프백(127.0.0.1:5555)으로
 * 셸 워치독 스크립트를 {@code /data/local/tmp/balni-a11y-watchdog.sh} 에 밀어 넣고
 * {@code WRITE_SECURE_SETTINGS} 권한을 부여한 뒤 워치독을 시작한다. 이어서 하트비트를 확인해
 * 결과를 화면 한 줄·진단 로그({@link RingDiagLog})에 남긴다.</p>
 *
 * <p>한 번 무장(true)되면 재부팅({@link #onBoot}), 접근성 서비스 연결({@link #onServiceConnected}),
 * 앱 실행({@link #onLaunch}), 감시 서비스의 접근성 꺼짐 감지({@link #requestAutoRearm}) 때
 * 워치독이 살아 있는지 확인하고, 죽어 있으면 다시 설치한다.</p>
 *
 * <p>참고: {@code Anezium/R08-Access-Bridge} 의 {@code SelfArmController} (Apache-2.0) —
 * 부팅·서비스 연결 시 재무장과 "조용히 다시 시도" 구조를 참고했다.</p>
 */
public final class SelfArmController {

    private static final String PREFS = "balni_self_arm";
    private static final String KEY_ARMED = "armed";
    private static final String KEY_LAST_MESSAGE = "last_message";
    private static final String KEY_LAST_AT = "last_at";
    private static final String KEY_WATCHDOG_PID = "watchdog_pid";

    /** 앱 실행·서비스 연결 때 매번 두드리지 않게 — 감시 중 재무장 요청 간격. */
    private static final long AUTO_REARM_MIN_INTERVAL_MS = 30_000L;

    private static final long[] BOOT_DELAYS_MS = {4_000L, 30_000L, 90_000L};
    private static final long[] SERVICE_DELAYS_MS = {2_000L};
    private static final long[] LAUNCH_DELAYS_MS = {0L};
    private static final long[] MANUAL_DELAYS_MS = {0L};

    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
    private static volatile long lastAutoRearmAt;

    /** 버튼 실행 결과를 화면에 알리기 위한 콜백(메인 스레드로 돌려준다). */
    public interface Callback {
        void onFinished(SelfArmPlan.Result result);
    }

    private SelfArmController() {
    }

    /** 한 번이라도 자동 유지 설치에 성공했는지 — 이후 재부팅·연결 때 자동 복구의 기준. */
    public static boolean isArmed(Context context) {
        return prefs(context).getBoolean(KEY_ARMED, false);
    }

    public static String lastMessage(Context context) {
        return prefs(context).getString(KEY_LAST_MESSAGE, "");
    }

    public static long lastAt(Context context) {
        return prefs(context).getLong(KEY_LAST_AT, 0L);
    }

    public static int watchdogPid(Context context) {
        return prefs(context).getInt(KEY_WATCHDOG_PID, 0);
    }

    /** 부가기능 버튼 — 지금 바로 설치하고 결과를 콜백으로 알려 준다. */
    public static void arm(Context context, Callback callback) {
        start(context.getApplicationContext(), "manual", true, MANUAL_DELAYS_MS, callback);
    }

    /** 재부팅 뒤 — adbd 가 늦게 뜨는 경우를 위해 몇 번 나눠 다시 시도한다. */
    public static void onBoot(Context context) {
        Context app = context.getApplicationContext();
        if (!isArmed(app)) {
            return;
        }
        start(app, "boot", false, BOOT_DELAYS_MS, null);
    }

    /** 접근성 서비스가 (재)연결됐을 때 — 워치독이 죽어 있으면 다시 설치한다. */
    public static void onServiceConnected(Context context) {
        Context app = context.getApplicationContext();
        if (!isArmed(app)) {
            return;
        }
        start(app, "service", false, SERVICE_DELAYS_MS, null);
    }

    /** 앱을 열었을 때 — 워치독 생존을 확인하고 필요하면 다시 설치한다. */
    public static void onLaunch(Context context) {
        Context app = context.getApplicationContext();
        if (!isArmed(app)) {
            return;
        }
        start(app, "launch", false, LAUNCH_DELAYS_MS, null);
    }

    /** 감시 서비스가 접근성 꺼짐을 알아챘을 때 — 30초에 한 번만 조용히 재무장을 시도한다. */
    public static void requestAutoRearm(Context context, String reason) {
        Context app = context.getApplicationContext();
        if (!isArmed(app)) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        synchronized (SelfArmController.class) {
            if (now - lastAutoRearmAt < AUTO_REARM_MIN_INTERVAL_MS) {
                return;
            }
            lastAutoRearmAt = now;
        }
        start(app, "watch:" + (reason == null ? "" : reason), false, MANUAL_DELAYS_MS, null);
    }

    private static void start(Context app, String reason, boolean manual, long[] delaysMs,
                              Callback callback) {
        if (!RUNNING.compareAndSet(false, true)) {
            if (callback != null) {
                post(callback, new SelfArmPlan.Result(false, "자동 유지 확인 중…", ""));
            }
            return;
        }
        Thread thread = new Thread(() -> {
            SelfArmPlan.Result last = null;
            try {
                for (long delay : delaysMs) {
                    if (delay > 0L) {
                        Thread.sleep(delay);
                    }
                    last = attempt(app, !manual);
                    if (last.ok && last.diag.isEmpty()) {
                        // 이미 살아 있다 — 조용히 끝낸다.
                        return;
                    }
                    if (last.ok) {
                        break;
                    }
                    if (manual) {
                        break;
                    }
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (Throwable failure) {
                last = new SelfArmPlan.Result(false, "자동 유지 실패 — 진단 로그를 보세요",
                        "자동유지 실패 — " + failure.getClass().getSimpleName());
            } finally {
                RUNNING.set(false);
            }
            if (last != null) {
                record(app, last, manual);
                if (callback != null) {
                    post(callback, last);
                }
            }
        }, "balni-self-arm");
        thread.setDaemon(true);
        thread.start();
    }

    private static void post(Callback callback, SelfArmPlan.Result result) {
        new Handler(Looper.getMainLooper()).post(() -> callback.onFinished(result));
    }

    private static void record(Context app, SelfArmPlan.Result result, boolean manual) {
        SharedPreferences prefs = prefs(app);
        String previous = prefs.getString(KEY_LAST_MESSAGE, "");
        boolean changed = !result.message.equals(previous) || manual;
        if (result.diag != null && !result.diag.isEmpty() && changed) {
            RingDiagLog.event(app, result.diag);
        }
        SharedPreferences.Editor editor = prefs.edit()
                .putString(KEY_LAST_MESSAGE, result.message)
                .putLong(KEY_LAST_AT, System.currentTimeMillis());
        if (result.ok) {
            editor.putBoolean(KEY_ARMED, true);
            int pid = parsePid(result.diag);
            if (pid > 0) {
                editor.putInt(KEY_WATCHDOG_PID, pid);
            }
        }
        editor.apply();
        if (result.ok && !result.diag.isEmpty()) {
            keepAdbAliveFromApp(app);
        }
    }

    private static int parsePid(String text) {
        if (text == null) {
            return 0;
        }
        int at = text.indexOf("pid ");
        if (at < 0) {
            return 0;
        }
        int i = at + 4;
        int value = 0;
        while (i < text.length() && Character.isDigit(text.charAt(i))) {
            value = value * 10 + (text.charAt(i) - '0');
            i++;
        }
        return value;
    }

    /**
     * Self-arm 에 성공하면 앱에 {@code WRITE_SECURE_SETTINGS} 가 생긴다. 그 권한으로
     * USB 디버깅을 켜 두고(재부팅 때 adbd 가 5555 로 열리게) 무선 디버깅 키 만료를 끈다.
     * 이미 켜져 있으면 건드리지 않는다.
     */
    private static void keepAdbAliveFromApp(Context context) {
        try {
            ContentResolver resolver = context.getContentResolver();
            if (Settings.Global.getInt(resolver, Settings.Global.ADB_ENABLED, 0) != 1) {
                Settings.Global.putInt(resolver, Settings.Global.ADB_ENABLED, 1);
            }
            Settings.Global.putLong(resolver, SelfArmPlan.SETTING_ADB_ALLOWED_CONNECTION_TIME, 0L);
        } catch (SecurityException | IllegalArgumentException ignored) {
            // 권한이 아직 반영되지 않았으면 다음 재무장 때 다시 시도한다.
        }
    }

    /**
     * 한 번 시도한다.
     *
     * @param onlyIfUnhealthy true 면 먼저 워치독 상태를 물어 살아 있으면 아무것도 하지 않는다
     *                        (결과의 diag 가 빈 문자열).
     */
    private static SelfArmPlan.Result attempt(Context context, boolean onlyIfUnhealthy) {
        SelfArmKey.Material key;
        try {
            key = SelfArmKey.getOrCreate(context);
        } catch (RuntimeException failure) {
            return new SelfArmPlan.Result(false, "ADB 키를 만들지 못했습니다",
                    "자동유지 실패 — ADB 키 생성 오류");
        }

        if (onlyIfUnhealthy) {
            String check = SelfArmPlan.probeCommand() + "\n" + SelfArmPlan.statusCommand();
            AdbLoopbackClient.ShellResult probe = AdbLoopbackClient.shell(
                    key.privateKey, key.publicKeyText, check);
            if (!probe.ok()) {
                return SelfArmPlan.explainError(probe.error);
            }
            if (!probe.output.contains(SelfArmPlan.PROBE)) {
                return SelfArmPlan.explainError("probe");
            }
            SelfArmPlan.Status status = SelfArmPlan.parseStatus(probe.output);
            long now = System.currentTimeMillis() / 1000L;
            if (!SelfArmPlan.shouldRearm(true, status, now)) {
                return new SelfArmPlan.Result(true, "자동 유지 유지 중", "");
            }
            return install(context, key, onlyIfUnhealthy);
        }

        AdbLoopbackClient.ShellResult probe = AdbLoopbackClient.shell(
                key.privateKey, key.publicKeyText, SelfArmPlan.probeCommand());
        if (!probe.ok()) {
            return SelfArmPlan.explainError(probe.error);
        }
        if (!probe.output.contains(SelfArmPlan.PROBE)) {
            return SelfArmPlan.explainError("probe");
        }
        return install(context, key, onlyIfUnhealthy);
    }

    private static SelfArmPlan.Result install(Context context, SelfArmKey.Material key,
                                              boolean onlyIfUnhealthy) {
        AdbLoopbackClient.ShellResult boot = AdbLoopbackClient.shell(key.privateKey,
                key.publicKeyText, SelfArmPlan.bootstrapCommand(SelfArmPlan.scriptBase64()));
        if (!boot.ok()) {
            return SelfArmPlan.explainError(boot.error);
        }
        if (!SelfArmPlan.bootstrapFinished(boot.output)) {
            return new SelfArmPlan.Result(false, "자동 유지 실패 — 다시 시도해 주세요",
                    "자동유지 실패 — 부트스트랩이 끝까지 돌지 않음");
        }
        if (!SelfArmPlan.startSucceeded(boot.output)) {
            return new SelfArmPlan.Result(false, "워치독 시작 실패 — 진단 로그를 보세요",
                    "자동유지 실패 — 워치독 시작 줄 없음");
        }
        SelfArmPlan.Status status = SelfArmPlan.parseStatus(boot.output);
        long now = System.currentTimeMillis() / 1000L;
        if (!status.running || status.pid <= 0) {
            return new SelfArmPlan.Result(false, "워치독 확인 실패 — 다시 시도해 주세요",
                    "자동유지 실패 — 워치독 status running=no");
        }
        return SelfArmPlan.success(status, now);
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
