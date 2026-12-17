package com.balni.r08ring.core;

/**
 * 반지 입력 하나를 "무엇을 할지"로 번역하는 순수 라우터.
 *
 * <p>안경 앱(Activity)과 접근성 서비스가 같은 규칙을 쓰도록 모든 판단을 여기에 모았다.
 * 절전 모드에서는 어떤 입력도 통과시키지 않고, 콤보(1탭+스와이프)가 켜져 있으면
 * 1탭을 곧바로 실행하지 않고 잠시 기다렸다가 스와이프와 짝지어 판단한다.</p>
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

    private static final Result WAIT = Result.of(Kind.WAIT);
    private static final Result BLOCKED = Result.of(Kind.BLOCKED);
    private static final Result NOTHING = Result.of(Kind.NOTHING);

    private final TapCore taps;
    private final RingSettings settings;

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
     * @param up 위로 스와이프(반지는 MEDIA_PREVIOUS 를 보낸다)
     */
    public Result onSwipe(long now, boolean up) {
        if (!settings.inputEnabled()) {
            taps.reset();
            return BLOCKED;
        }
        boolean comboCandidate = taps.isPending() && taps.pendingCount() == 1 && settings.isComboEnabled();
        if (comboCandidate) {
            taps.flushNow();
            return Result.of(up ? Kind.COMBO_UP : Kind.COMBO_DOWN);
        }
        taps.flushNow();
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

    public void reset() {
        taps.reset();
    }
}
