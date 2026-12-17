package com.balni.r08ring.core;

/**
 * 앱을 나갔을 때(태스크 종료·재부팅·프로세스 사망) 반지 입력을 계속 받기 위해
 * 감시 서비스를 어떻게 되살릴지 정하는 규칙. 안드로이드에 기대지 않는 <b>순수 클래스</b>라
 * 같은 규칙을 단위 테스트·시뮬레이션으로 그대로 돌려 볼 수 있다.
 *
 * <p>사용자 보고(1.8) — <b>"앱에서 나오면 접근성이 꺼져."</b> 원인은 두 가지였다.</p>
 * <ul>
 *   <li>접근성 서비스가 {@code exported="false"} 라, 로키드(YodaOS)가 앱 태스크를 정리한 뒤
 *       시스템이 서비스를 다시 붙이지 못했다.</li>
 *   <li>감시 서비스가 태스크와 함께 정리되고({@code stopWithTask} 기본값 {@code true}),
 *       되살아나도 확인 주기가 60초라 한참 뒤에야 경고가 떴다.</li>
 * </ul>
 *
 * <p>1.8 은 감시 주기를 {@link #WATCH_MS} 로 당기고, 태스크가 닫히는 순간
 * {@link #restartOnTaskRemoved(boolean)} 로 스스로를 다시 예약한다.</p>
 */
public final class KeepAlivePlan {

    /** 접근성·BLE 상태를 확인하는 주기 — 1.7 의 60초에서 <b>5초</b>로 당겼다. */
    public static final long WATCH_MS = 5_000L;

    /** 태스크가 닫힌 뒤 되살리기 알람을 울릴 때까지의 여유(프로세스가 죽는 경우의 대비책). */
    public static final long TASK_GONE_GRACE_MS = 500L;

    /** 되살리기 알람의 요청 번호 — 알림 번호(4108)와 겹치지 않게 둔다. */
    public static final int ALARM_REQUEST = 4109;

    /** 접근성이 켜져 있을 때 알림 줄. */
    public static final String TEXT_WAITING = "반지 입력 대기 중";
    /** 접근성이 꺼져 있을 때 알림 줄 — 누르면 앱이 열려 설정으로 안내한다. */
    public static final String TEXT_WARNING = "접근성을 켜면 반지 조작이 됩니다";

    /** 서비스를 어떤 방식으로 시작할지. */
    public enum Start {
        /** 사용자가 '해제'를 눌렀다 — 아무것도 시작하지 않는다. */
        NONE,
        /** 안드로이드 8 미만 — 평범한 서비스. */
        PLAIN,
        /** 안드로이드 8+ — {@code startForegroundService}. */
        FOREGROUND
    }

    private KeepAlivePlan() {
    }

    /**
     * 시작 방식. 안드로이드 8(API 26)부터는 백그라운드에서 시작한 서비스가 5초 안에
     * {@code startForeground} 를 부르지 않으면 시스템이 죽이므로, 처음부터 포그라운드 서비스로 시작한다.
     */
    public static Start startMode(int sdkInt, boolean wantConnected) {
        if (!wantConnected) {
            return Start.NONE;
        }
        return sdkInt >= 26 ? Start.FOREGROUND : Start.PLAIN;
    }

    /** 태스크가 닫히면 스스로를 다시 예약할지 — 사용자가 해제했으면 조용히 끝낸다. */
    public static boolean restartOnTaskRemoved(boolean wantConnected) {
        return wantConnected;
    }

    /** 감시 고리를 계속 돌릴지 — 해제했으면 서비스가 스스로 멈춘다. */
    public static boolean keepWatching(boolean wantConnected) {
        return wantConnected;
    }

    /** BLE 재연결을 걸어야 하는 순간 — 이미 연결/스캔/연결 중이면 건드리지 않는다. */
    public static boolean reconnectDue(boolean connected, boolean scanning, boolean connecting) {
        return !connected && !scanning && !connecting;
    }

    /** 접근성이 꺼졌을 때만 알림을 경고로 바꾼다(켜져 있으면 조용한 대기 알림). */
    public static boolean warning(boolean accessibilityAlive) {
        return !accessibilityAlive;
    }

    /**
     * 접근성이 꺼져 있으면 5초마다 다시 켜 볼지.
     * 켜져 있으면 셸 권한을 건드리지 않는다(불필요한 보안 설정 쓰기 금지).
     */
    public static boolean fixAttemptDue(boolean accessibilityAlive) {
        return !accessibilityAlive;
    }

    /** 되살리기 알람을 울릴 시각(경과 시간 기준). */
    public static long alarmAt(long elapsedRealtimeMs) {
        return elapsedRealtimeMs + TASK_GONE_GRACE_MS;
    }

    /** 알림 한 줄 — 배터리 꼬리표(예: {@code  · 반지 82%})를 붙인다. */
    public static String notificationText(boolean accessibilityOn, String batterySuffix) {
        String base = accessibilityOn ? TEXT_WAITING : TEXT_WARNING;
        return batterySuffix == null || batterySuffix.isEmpty() ? base : base + batterySuffix;
    }
}
