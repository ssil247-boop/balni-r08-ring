package com.balni.r08ring.core;

/**
 * 반지 배터리를 언제 다시 물어볼지 정하는 순수 규칙.
 *
 * <p>연결 직후(CCCD 알림을 켠 직후) 한 번 묻고, **2초 뒤에도 값이 없으면 한 번 더** 묻는다.
 * 반지가 첫 요청을 놓치는 경우가 있어 사용자가 `반지 --%` 를 오래 보게 되기 때문이다.
 * 값이 들어오면 대기 중인 재요청은 취소한다({@link #shouldRetry(int)} 가 거짓).</p>
 */
public final class BatteryPlan {

    /** 첫 요청 뒤 값이 없을 때 한 번 더 묻기까지 기다리는 시간. */
    public static final long RETRY_MS = 2_000L;
    /** 그 뒤로는 주기적으로만 확인한다(3분). */
    public static final long POLL_MS = 180_000L;

    private BatteryPlan() {
    }

    /** 이 값은 '아직 못 받았다'로 봐야 하는가. */
    public static boolean unknown(int percent) {
        return percent < 0 || percent > 100;
    }

    /** 2초 뒤 재요청을 걸어야 하는가. */
    public static boolean shouldRetry(int percent) {
        return unknown(percent);
    }

    /** 걸어야 하면 지연(ms), 아니면 -1. */
    public static long retryDelayMs(int percent) {
        return shouldRetry(percent) ? RETRY_MS : -1L;
    }
}
