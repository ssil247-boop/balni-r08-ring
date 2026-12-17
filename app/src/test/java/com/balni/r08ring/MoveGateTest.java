package com.balni.r08ring;

import com.balni.r08ring.input.MoveGate;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 한 번의 쓸기가 두 갈래로 들어와도 커서가 두 칸 가지 않게 하는 340ms 문지기(1.6).
 * 사용자 보고 "스마트링 작동(절전)칸을 건너뛰고 스크롤되네", "스크롤이 예민해 두 칸씩 건너뛰어",
 * "아직도 와리가리해".
 */
public class MoveGateTest {

    @Test
    public void firstMoveAlwaysPasses() {
        MoveGate gate = new MoveGate();
        assertTrue(gate.allow(1_000L));
    }

    @Test
    public void secondMoveWithin340msIsDropped() {
        MoveGate gate = new MoveGate();
        assertTrue(gate.allow(1_000L));
        assertFalse("같은 쓸기가 100ms 뒤에 또 들어오면 무시", gate.allow(1_100L));
        assertFalse("200ms 뒤에도 아직 한 쓸기", gate.allow(1_200L));
        assertFalse("330ms(1.5 의 260ms 문지기를 지나친 두 번째 이동)도 무시", gate.allow(1_330L));
        assertFalse("339ms 는 간격 안", gate.allow(1_339L));
        assertTrue("340ms 가 지나면 다시 이동", gate.allow(1_340L));
    }

    @Test
    public void oppositeDirectionJitterIsAlsoDropped() {
        MoveGate gate = new MoveGate();
        assertTrue(gate.allow(5_000L));
        // 손가락이 떨려 위·아래가 잇따라 들어와도 커서가 제자리에서 흔들리지 않는다.
        assertFalse(gate.allow(5_020L));
        assertFalse(gate.allow(5_200L));
        assertFalse("반대 방향도 340ms 안이면 버린다", gate.allow(5_300L));
        assertTrue(gate.allow(5_341L));
    }

    @Test
    public void droppedMoveDoesNotPushTheWindow() {
        MoveGate gate = new MoveGate();
        assertTrue(gate.allow(2_000L));
        assertFalse(gate.allow(2_060L));
        assertFalse(gate.allow(2_160L));
        // 버려진 이동은 기준 시각을 밀지 않는다 — 계속 버려지면 커서가 멈추기 때문.
        assertTrue(gate.allow(2_340L));
    }

    @Test
    public void resetLetsTheNextMoveThroughImmediately() {
        MoveGate gate = new MoveGate();
        assertTrue(gate.allow(3_000L));
        gate.reset();
        assertTrue("화면을 옮긴 뒤 첫 이동은 바로 적용", gate.allow(3_010L));
    }

    @Test
    public void intervalIs340ms() {
        assertTrue(MoveGate.INTERVAL_MS == 340L);
    }
}
