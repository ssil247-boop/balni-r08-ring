package com.balni.r08ring;

import com.balni.r08ring.input.SwipeInput;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 안경 다리 터치패드의 드래그를 탭/스와이프로 나누는 규칙. */
public class SwipeInputTest {

    @Test
    public void shortMovementEndsAsTap() {
        SwipeInput input = new SwipeInput();
        input.down(200f, 300f);
        assertEquals(SwipeInput.NONE, input.move(202f, 305f));
        assertEquals(SwipeInput.TAP, input.up(203f, 306f));
    }

    @Test
    public void draggingUpMovesForwardOnce() {
        SwipeInput input = new SwipeInput();
        input.down(200f, 300f);
        assertEquals(SwipeInput.NONE, input.move(200f, 290f));
        assertEquals(SwipeInput.FORWARD, input.move(200f, 300f - SwipeInput.THRESHOLD_PX));
        assertTrue(input.swiped());
        // 한 번의 드래그는 한 칸만 움직인다.
        assertEquals(SwipeInput.NONE, input.move(200f, 100f));
        assertEquals(SwipeInput.NONE, input.up(200f, 60f));
        assertFalse(input.swiped());
    }

    /** 사용자 보고 "스크롤이 예민해 두 칸씩 건너뛰어" — 작은 흔들림은 스와이프가 아니다. */
    @Test
    public void smallWobbleDoesNotCountAsSwipe() {
        SwipeInput input = new SwipeInput();
        input.down(200f, 300f);
        // 40px 정도의 떨림은 탭/무시로 남는다(예전 36px 기준에서는 스와이프로 넘어갔다).
        assertEquals(SwipeInput.NONE, input.move(200f, 260f));
        assertEquals(SwipeInput.TAP, input.up(200f, 262f));
        assertFalse(input.swiped());
        assertTrue(SwipeInput.THRESHOLD_PX == 72f);
    }

    /** 1.6 — 손가락을 얹었다 떼는 60~70px 움직임도 스와이프로 새지 않는다. */
    @Test
    public void restingFingerWobbleOf70pxStillCountsAsTap() {
        SwipeInput input = new SwipeInput();
        input.down(200f, 300f);
        assertEquals(SwipeInput.NONE, input.move(200f, 232f));   // 68px
        assertEquals(SwipeInput.TAP, input.up(200f, 230f));     // 70px
        assertFalse(input.swiped());
    }

    @Test
    public void draggingDownMovesBackward() {
        SwipeInput input = new SwipeInput();
        input.down(200f, 300f);
        assertEquals(SwipeInput.BACKWARD, input.move(200f, 300f + SwipeInput.THRESHOLD_PX));
        assertEquals(SwipeInput.NONE, input.up(200f, 400f));
    }

    @Test
    public void horizontalDragIsMeasuredOnItsOwnAxis() {
        SwipeInput input = new SwipeInput();
        input.down(200f, 300f);
        assertEquals(SwipeInput.FORWARD, input.move(100f, 300f));
        input.down(200f, 300f);
        assertEquals(SwipeInput.BACKWARD, input.move(340f, 296f));
    }

    @Test
    public void thresholdIsInclusive() {
        SwipeInput input = new SwipeInput();
        input.down(0f, 100f);
        assertEquals(SwipeInput.NONE, input.move(0f, 100f - SwipeInput.THRESHOLD_PX + 1f));
        assertEquals(SwipeInput.FORWARD, input.move(0f, 100f - SwipeInput.THRESHOLD_PX));
    }

    @Test
    public void releasingAfterAFastFlickStillMovesOnce() {
        SwipeInput input = new SwipeInput();
        input.down(200f, 320f);
        // MOVE 없이 UP 만 와도 움직임이 크면 스와이프다(1.6 임계 72px — 60px 은 탭).
        assertEquals(SwipeInput.TAP, input.up(200f, 380f));
        input.down(200f, 320f);
        assertEquals(SwipeInput.BACKWARD, input.up(200f, 420f));
        assertFalse(input.swiped());
    }

    @Test
    public void cancelDropsTheGesture() {
        SwipeInput input = new SwipeInput();
        input.down(200f, 300f);
        input.cancel();
        assertEquals(SwipeInput.NONE, input.up(200f, 100f));
        assertFalse(input.tracking());
    }

    @Test
    public void touchpadScrollAxesMoveTheCursor() {
        // 휠을 아래로 굴리면(양수) 다음 항목.
        assertEquals(SwipeInput.FORWARD, SwipeInput.directionForScroll(1f, 0f));
        assertEquals(SwipeInput.BACKWARD, SwipeInput.directionForScroll(-1f, 0f));
        // 세로 값이 0 이면 가로 값으로 판단한다.
        assertEquals(SwipeInput.FORWARD, SwipeInput.directionForScroll(0f, 0.8f));
        assertEquals(SwipeInput.BACKWARD, SwipeInput.directionForScroll(0f, -0.8f));
        assertEquals(SwipeInput.NONE, SwipeInput.directionForScroll(0f, 0f));
    }
}
