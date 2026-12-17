package com.balni.r08ring.input;

/**
 * 안경 다리 터치패드의 손가락 움직임을 '탭'과 '스와이프'로 나누는 순수 계산기.
 *
 * <p>로키드 글래스 터치패드는 화면 위 손가락 대신 다리 쪽 패드에서
 * {@code ACTION_DOWN → ACTION_MOVE → ACTION_UP} 으로 들어오기도 하고,
 * {@code onGenericMotionEvent} 의 스크롤 축({@code AXIS_VSCROLL}·{@code AXIS_HSCROLL})으로
 * 들어오기도 한다. 두 경우 모두 같은 규칙으로 커서를 움직이도록 여기서 판정한다.</p>
 *
 * <p>방향: 손가락을 <b>위/왼쪽</b>으로 밀면 다음 항목, <b>아래/오른쪽</b>으로 밀면 이전 항목.
 * 스크롤 축은 값이 양수면 다음 항목이다(휠을 아래로 굴리는 것과 같다).</p>
 */
public final class SwipeInput {

    /**
     * 이만큼 움직이면 스와이프로 본다(px). 미세한 손가락 떨림에 반응하지 않도록 넉넉히 둔다.
     *
     * <p>1.6 에서 56 → 72px 로 높였습니다. 사용자 보고 "터치와 스크롤 더 개선해" — 안경 다리
     * 터치패드에 손가락을 살짝 얹었다 떼는 것만으로도 60px 안팎이 움직여, 누르려던 것이
     * 스와이프(와리가리)로 처리됐습니다. 72px 은 얹었다 떼는 움직임보다 크고 한 번 쓸기보다는
     * 작은 값입니다.</p>
     */
    public static final float THRESHOLD_PX = 72f;

    public static final int NONE = 0;
    /** 다음 항목으로. */
    public static final int FORWARD = 1;
    /** 이전 항목으로. */
    public static final int BACKWARD = 2;
    /** 움직이지 않고 눌렀다 뗌. */
    public static final int TAP = 3;

    private float downX;
    private float downY;
    private boolean tracking;
    private boolean swiped;

    /** 손가락이 닿았다. */
    public void down(float x, float y) {
        downX = x;
        downY = y;
        tracking = true;
        swiped = false;
    }

    /**
     * 손가락이 움직였다. 임계치를 처음 넘는 순간에만 방향을 돌려주고, 그 뒤에는
     * {@link #NONE} 을 돌려준다(한 번의 드래그로 한 칸만 움직이게).
     */
    public int move(float x, float y) {
        if (!tracking || swiped) {
            return NONE;
        }
        float dx = x - downX;
        float dy = y - downY;
        boolean vertical = Math.abs(dy) >= Math.abs(dx);
        float distance = vertical ? Math.abs(dy) : Math.abs(dx);
        if (distance < THRESHOLD_PX) {
            return NONE;
        }
        swiped = true;
        boolean forward = vertical ? dy < 0f : dx < 0f;
        return forward ? FORWARD : BACKWARD;
    }

    /**
     * 손가락을 뗐다. 드래그가 없었으면 {@link #TAP}, 이미 스와이프로 처리했으면 {@link #NONE}.
     */
    public int up(float x, float y) {
        if (!tracking) {
            return NONE;
        }
        boolean wasSwiped = swiped;
        tracking = false;
        swiped = false;
        if (wasSwiped) {
            return NONE;
        }
        float dx = x - downX;
        float dy = y - downY;
        boolean vertical = Math.abs(dy) >= Math.abs(dx);
        float distance = vertical ? Math.abs(dy) : Math.abs(dx);
        if (distance >= THRESHOLD_PX) {
            boolean forward = vertical ? dy < 0f : dx < 0f;
            return forward ? FORWARD : BACKWARD;
        }
        return TAP;
    }

    /** 이번 드래그가 이미 스와이프로 처리됐는지. */
    public boolean swiped() {
        return swiped;
    }

    /** 손가락이 떨어져 추적이 끝났는지. */
    public boolean tracking() {
        return tracking;
    }

    /** 취소된 터치(ACTION_CANCEL) — 아무 동작도 하지 않게 초기화한다. */
    public void cancel() {
        tracking = false;
        swiped = false;
    }

    /** 스크롤 축 값 → {@link #FORWARD} / {@link #BACKWARD} / {@link #NONE}. */
    public static int directionForScroll(float vScroll, float hScroll) {
        float value = Math.abs(vScroll) >= Math.abs(hScroll) ? vScroll : hScroll;
        if (value == 0f || Float.isNaN(value)) {
            return NONE;
        }
        return value > 0f ? FORWARD : BACKWARD;
    }
}
