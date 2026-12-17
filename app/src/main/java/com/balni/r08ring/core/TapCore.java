package com.balni.r08ring.core;

/**
 * 반지의 탭 횟수(1~4)를 세는 순수 상태 기계. 안드로이드에 의존하지 않아 그대로 테스트한다.
 *
 * <p>같은 손가락이 두 번 눌린 것처럼 들어오는 짧은 중복({@link #BOUNCE_MS})은 무시하고,
 * 마지막 탭에서 {@link #windowMs(int)} 안에 다음 탭이 오면 횟수를 올린다. 창이 지나면
 * {@link #flush(long)} 로 확정한다.</p>
 */
public final class TapCore {

    /**
     * 연속 탭으로 인정하는 시간. 작은 반지에 손가락이 연달아 닿을 때 2·3·4터치가 하나로
     * 뭉개지지 않게 320ms 에서 넓혔다. 창이 길어진 만큼 1터치 확정은 늦어지지만, 확정음이
     * 따로 나므로 사용자는 기다리는 느낌을 받지 않는다.
     */
    public static final long DEFAULT_WINDOW_MS = 480L;
    /** 손가락 바운스/키 중복으로 들어오는 같은 탭 무시 구간. */
    public static final long BOUNCE_MS = 35L;
    public static final int MAX_TAPS = 4;

    /** 아무 일도 없이 대기 중 */
    public static final int IGNORED = -1;
    /** 더 기다려야 함(0) */
    public static final int WAITING = 0;

    private final long windowMs;
    private int count;
    private long lastTapAt;
    private boolean pending;

    public TapCore() {
        this(DEFAULT_WINDOW_MS);
    }

    public TapCore(long windowMs) {
        this.windowMs = windowMs;
    }

    public long windowMs() {
        return windowMs;
    }

    /**
     * 탭 하나를 받는다.
     *
     * @return {@link #IGNORED} 중복, {@link #WAITING} 계속 집계 중, 1~4 확정된 탭 수
     */
    public int onTap(long now) {
        if (pending) {
            long delta = now - lastTapAt;
            if (delta < BOUNCE_MS) {
                return IGNORED;
            }
            if (delta <= windowMs) {
                count = Math.min(count + 1, MAX_TAPS);
                lastTapAt = now;
                if (count >= MAX_TAPS) {
                    return resolve();
                }
                return WAITING;
            }
            // 창이 지난 뒤의 탭은 이전 시퀀스를 먼저 확정해야 하지만, 호출측이
            // flush() 를 놓쳤을 수 있으므로 새 시퀀스로 시작한다.
            pending = false;
            count = 0;
        }
        count = 1;
        lastTapAt = now;
        pending = true;
        return WAITING;
    }

    /** 창이 지났을 때 호출. 확정된 탭 수를 돌려주고 상태를 비운다. */
    public int flush(long now) {
        if (!pending) {
            return 0;
        }
        if (now - lastTapAt < windowMs) {
            // 아직 창이 남았으면 확정하지 않는다.
            return 0;
        }
        return resolve();
    }

    /** 창을 무시하고 지금까지의 탭을 확정한다. */
    public int flushNow() {
        return pending ? resolve() : 0;
    }

    public int pendingCount() {
        return pending ? count : 0;
    }

    public boolean isPending() {
        return pending;
    }

    public long deadline(long now) {
        return pending ? lastTapAt + windowMs : now;
    }

    public void reset() {
        pending = false;
        count = 0;
        lastTapAt = 0L;
    }

    private int resolve() {
        int resolved = count;
        pending = false;
        count = 0;
        lastTapAt = 0L;
        return resolved;
    }
}
