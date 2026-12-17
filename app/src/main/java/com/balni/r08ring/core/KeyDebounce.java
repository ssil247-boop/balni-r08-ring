package com.balni.r08ring.core;

/**
 * 반지 키 하나가 <b>같은 누름의 두 번째 전달</b>인지 걸러 내는 작은 상태 기계.
 *
 * <p>반지는 키를 누르고 뗄 때 이런 식으로 중복을 보낼 수 있습니다.</p>
 * <ul>
 *   <li>{@code ACTION_UP} 을 두 번 — 키를 떼는 순간 접점이 튀어 한 번 더.</li>
 *   <li>{@code ACTION_UP} 직후 {@code ACTION_DOWN} — 손가락이 떼지며 패드에 다시 닿아
 *       새 누름처럼 보임(사용자 보고 "아직도 와리가리해" 의 한 원인).</li>
 *   <li>{@code ACTION_UP} 없이 {@code ACTION_DOWN} 이 또 — 눌린 채 접점이 튐.</li>
 * </ul>
 *
 * <p>{@link #SAME_KEY_MS} 안의 같은 키 재입력은 한 번의 누름으로 보고 버립니다. 접근성 서비스
 * (앱 밖)와 Activity(앱 안)가 이 클래스를 하나씩 갖고 같은 규칙을 씁니다 — 판단이 안드로이드
 * 코드 안에 있으면 시뮬레이션으로 확인할 수 없어서 순수 클래스로 두었습니다.</p>
 */
public final class KeyDebounce {

    /** 같은 키의 두 번째 전달을 한 번의 누름으로 보는 구간(ms). */
    public static final long SAME_KEY_MS = 60L;

    /** 키 없음({@code KeyEvent.KEYCODE_UNKNOWN} 과 같은 값). */
    public static final int NONE = 0;

    /** 지금 눌려 있는 키(UP 을 아직 못 본 키). */
    private int downKey = NONE;
    /** 마지막으로 뗀 키와 시각. */
    private int lastUpKey = NONE;
    private long lastUpAt = Long.MIN_VALUE;

    /**
     * 이번 키 전달을 버려야 하는지.
     *
     * @param keyCode 키 코드
     * @param up      {@code ACTION_UP} 인지({@code false} 면 {@code ACTION_DOWN})
     * @param now     지금 시각(ms)
     */
    public boolean reject(int keyCode, boolean up, long now) {
        if (!up) {
            boolean repeatedDown = downKey == keyCode && keyCode != NONE;
            downKey = keyCode;
            return repeatedDown || justReleased(keyCode, now);
        }
        downKey = NONE;
        if (justReleased(keyCode, now)) {
            // 두 번째 UP — 기준 시각은 첫 UP 그대로 둔다(세 번째까지 같은 창에서 막는다).
            return true;
        }
        lastUpKey = keyCode;
        lastUpAt = now;
        return false;
    }

    /** 같은 키를 이 시간 안에 떼었는지. */
    private boolean justReleased(int keyCode, long now) {
        if (keyCode == NONE || lastUpKey != keyCode || lastUpAt == Long.MIN_VALUE) {
            return false;
        }
        long delta = now - lastUpAt;
        return delta >= 0L && delta < SAME_KEY_MS;
    }

    /** 흐름이 끊겼을 때(서비스 재시작·화면 전환) 기록을 지운다. */
    public void reset() {
        downKey = NONE;
        lastUpKey = NONE;
        lastUpAt = Long.MIN_VALUE;
    }
}
