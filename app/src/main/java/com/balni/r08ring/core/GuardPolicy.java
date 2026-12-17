package com.balni.r08ring.core;

/**
 * 작은 정책 함수들(화면 깨우기 보호·미디어 키 가드·빠른 모드 가속). 순수 함수라 그대로 테스트한다.
 */
public final class GuardPolicy {

    /** 같은 방향 이동이 이만큼 연속되면 빠른 모드에서 2칸씩 움직인다. */
    public static final int FAST_STREAK_TRIGGER = 3;
    /** 연속 이동으로 인정하는 간격 */
    public static final long FAST_STREAK_WINDOW_MS = 900L;

    private GuardPolicy() {
    }

    /** 화면이 꺼져 있고 보호가 켜져 있으면, 이번 입력은 화면만 켠다. */
    public static boolean swallowForWake(boolean screenOn, boolean wakeGuard) {
        return !screenOn && wakeGuard;
    }

    /** 미디어 키 가드가 켜져 있으면 반지 키를 미디어 세션으로 넘기지 않는다. */
    public static boolean shouldClaimMediaKeys(boolean mediaGuard) {
        return mediaGuard;
    }

    /**
     * 이동 한 번에 몇 칸 움직일지. 빠른 모드에서 같은 방향이 연속되면 2칸.
     *
     * @param streak      같은 방향 연속 횟수(이번 포함)
     * @param sinceLastMs 직전 이동과의 간격
     */
    public static int moveSteps(int streak, long sinceLastMs, boolean fastMode) {
        if (!fastMode) {
            return 1;
        }
        return streak >= FAST_STREAK_TRIGGER && sinceLastMs <= FAST_STREAK_WINDOW_MS ? 2 : 1;
    }
}
