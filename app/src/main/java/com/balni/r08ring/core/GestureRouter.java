package com.balni.r08ring.core;

/**
 * 반지 입력 하나를 "무엇을 할지"로 번역하는 순수 라우터.
 *
 * <p>안경 앱(Activity)과 접근성 서비스가 같은 규칙을 쓰도록 모든 판단을 여기에 모았다.
 * 절전 모드에서는 어떤 입력도 통과시키지 않고, 콤보(1탭+스와이프)가 켜져 있으면
 * 1탭을 곧바로 실행하지 않고 잠시 기다렸다가 스와이프와 짝지어 판단한다.</p>
 *
 * <p>1.6 에서 <b>스와이프 안정화 게이트</b>를 이 클래스 안에 넣었습니다. 사용자 보고
 * "링앱도 전보단 터치가 먹지만 아직도 와리가리해" 의 원인은 손가락을 떼는 순간 반지가
 * 같은 방향 스와이프를 한 번 더 보내거나, 튕긴 손가락이 반대 방향으로 한 번 더 잡히는
 * 것이었습니다. 게이트를 서비스·Activity 에 각각 두면 한쪽만 고쳐질 수 있으므로,
 * 두 곳이 함께 쓰는 이 라우터에서 막습니다.</p>
 * <ul>
 *   <li>같은 방향 스와이프가 {@link #SWIPE_REPEAT_MS} 안에 또 오면 중복으로 보고 버립니다.</li>
 *   <li>직전 스와이프와 <b>반대 방향</b>이 {@link #SWIPE_REBOUND_MS} 안에 오면 손가락이 떼며
 *       튄 반동으로 보고 버립니다(커서가 제자리에서 와리가리하지 않게).</li>
 * </ul>
 */
public final class GestureRouter {

    public enum Kind {
        /** 더 기다려야 함 */
        WAIT,
        /** 절전 모드 등으로 무시(입력은 소비) */
        BLOCKED,
        /** 아무 동작 없음 */
        NOTHING,
        /** 1~4터치 슬롯 동작 */
        SLOT,
        COMBO_UP,
        COMBO_DOWN,
        HOLD,
        MOVE_FORWARD,
        MOVE_BACKWARD
    }

    public static final class Result {
        public final Kind kind;
        public final int tapCount;

        Result(Kind kind, int tapCount) {
            this.kind = kind;
            this.tapCount = tapCount;
        }

        static Result of(Kind kind) {
            return new Result(kind, 0);
        }

        public boolean isNone() {
            return kind == Kind.NOTHING;
        }
    }

    /** 같은 방향 스와이프를 한 번의 쓸기로 보는 간격(ms). 이 안의 두 번째는 버린다. */
    public static final long SWIPE_REPEAT_MS = 340L;
    /** 직전 스와이프 뒤 이 시간(ms) 안에 반대 방향이 오면 손가락 반동으로 보고 버린다. */
    public static final long SWIPE_REBOUND_MS = 420L;

    private static final Result WAIT = Result.of(Kind.WAIT);
    private static final Result BLOCKED = Result.of(Kind.BLOCKED);
    private static final Result NOTHING = Result.of(Kind.NOTHING);

    private final TapCore taps;
    private final RingSettings settings;

    /** 스와이프 게이트 — 마지막으로 통과시킨 스와이프의 시각·방향. */
    private boolean hasSwipe;
    private long lastSwipeAt;
    private boolean lastSwipeUp;

    public GestureRouter(RingSettings settings) {
        this(settings, new TapCore());
    }

    public GestureRouter(RingSettings settings, TapCore taps) {
        this.settings = settings;
        this.taps = taps;
    }

    public boolean inputEnabled() {
        return settings.inputEnabled();
    }

    /** 반지를 한 번 눌렀다 뗐을 때. */
    public Result onTap(long now) {
        if (!settings.inputEnabled()) {
            taps.reset();
            return BLOCKED;
        }
        int resolved = taps.onTap(now);
        if (resolved == TapCore.IGNORED) {
            return NOTHING;
        }
        if (resolved == TapCore.WAITING) {
            return WAIT;
        }
        return new Result(Kind.SLOT, resolved);
    }

    /**
     * 스와이프. 탭 직후(창 안)에 오면 콤보로 보고, 아니면 이동으로 본다.
     *
     * <p>먼저 스와이프 안정화 게이트를 지납니다. 중복·반동으로 판정되면 {@link Kind#NOTHING}
     * 을 돌려주고 <b>게이트 시각을 밀지 않습니다</b> — 버려진 스와이프가 기준을 밀면
     * 사용자가 계속 쓸어도 커서가 멈추기 때문입니다.</p>
     *
     * @param up 위로 스와이프(반지는 MEDIA_PREVIOUS 를 보낸다)
     */
    public Result onSwipe(long now, boolean up) {
        if (!settings.inputEnabled()) {
            taps.reset();
            return BLOCKED;
        }
        if (isBounceSwipe(now, up)) {
            return NOTHING;
        }
        boolean comboCandidate = taps.isPending() && taps.pendingCount() == 1 && settings.isComboEnabled();
        if (comboCandidate) {
            taps.flushNow();
            acceptSwipe(now, up);
            return Result.of(up ? Kind.COMBO_UP : Kind.COMBO_DOWN);
        }
        taps.flushNow();
        acceptSwipe(now, up);
        return Result.of(up ? Kind.MOVE_BACKWARD : Kind.MOVE_FORWARD);
    }

    /** 길게 누르기. 홀드가 꺼져 있으면 탭으로 되돌린다. */
    public Result onHold(long now) {
        if (!settings.inputEnabled()) {
            taps.reset();
            return BLOCKED;
        }
        if (!settings.isHoldEnabled() || settings.holdAction() == HoldAction.NONE) {
            return onTap(now);
        }
        taps.reset();
        return Result.of(Kind.HOLD);
    }

    /** 탭 창이 끝났을 때. */
    public Result flush(long now) {
        if (!settings.inputEnabled()) {
            taps.reset();
            return BLOCKED;
        }
        int count = taps.flush(now);
        return count > 0 ? new Result(Kind.SLOT, count) : NOTHING;
    }

    public long deadline(long now) {
        return taps.deadline(now);
    }

    public int pendingTaps() {
        return taps.pendingCount();
    }

    /** 이번 스와이프가 중복·반동으로 버려져야 하는지. */
    private boolean isBounceSwipe(long now, boolean up) {
        if (!hasSwipe) {
            return false;
        }
        long delta = now - lastSwipeAt;
        if (delta < 0L) {
            // 시각이 뒤로 갔다(재부팅·시계 보정) — 새 입력으로 본다.
            return false;
        }
        if (up == lastSwipeUp) {
            return delta < SWIPE_REPEAT_MS;
        }
        return delta < SWIPE_REBOUND_MS;
    }

    private void acceptSwipe(long now, boolean up) {
        hasSwipe = true;
        lastSwipeAt = now;
        lastSwipeUp = up;
    }

    /** 화면이 바뀌는 등 흐름이 끊겼을 때 스와이프 게이트만 지운다. */
    public void resetSwipeGate() {
        hasSwipe = false;
        lastSwipeAt = 0L;
        lastSwipeUp = false;
    }

    /** 테스트·진단용 — 게이트에 통과한 스와이프가 있는지. */
    public boolean hasSwipe() {
        return hasSwipe;
    }

    /** 테스트·진단용 — 마지막으로 통과한 스와이프 시각. */
    public long lastSwipeAt() {
        return lastSwipeAt;
    }

    public void reset() {
        taps.reset();
        resetSwipeGate();
    }
}
