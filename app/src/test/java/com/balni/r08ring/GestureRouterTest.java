package com.balni.r08ring;

import com.balni.r08ring.core.ComboAction;
import com.balni.r08ring.core.GestureRouter;
import com.balni.r08ring.core.HoldAction;
import com.balni.r08ring.core.RingSettings;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class GestureRouterTest {

    private RingSettings settings() {
        return RingSettings.defaults();
    }

    @Test
    public void singleTapUsesFirstSlot() {
        RingSettings s = settings();
        GestureRouter router = new GestureRouter(s);
        assertEquals(GestureRouter.Kind.WAIT, router.onTap(0).kind);
        GestureRouter.Result result = router.flush(520);
        assertEquals(GestureRouter.Kind.SLOT, result.kind);
        assertEquals(1, result.tapCount);
        assertEquals(s.actionFor(result.tapCount), com.balni.r08ring.core.RingAction.SELECT);
    }

    @Test
    public void doubleTapResolvesBack() {
        RingSettings s = settings();
        GestureRouter router = new GestureRouter(s);
        router.onTap(0);
        router.onTap(150);
        GestureRouter.Result result = router.flush(700);
        assertEquals(GestureRouter.Kind.SLOT, result.kind);
        assertEquals(2, result.tapCount);
        assertEquals(com.balni.r08ring.core.RingAction.BACK, s.actionFor(2));
    }

    @Test
    public void quadrupleTapResolvesImmediately() {
        RingSettings s = settings();
        GestureRouter router = new GestureRouter(s);
        router.onTap(0);
        router.onTap(100);
        router.onTap(200);
        GestureRouter.Result result = router.onTap(300);
        assertEquals(GestureRouter.Kind.SLOT, result.kind);
        assertEquals(4, result.tapCount);
    }

    @Test
    public void sleepModeBlocksEveryInput() {
        RingSettings s = settings();
        s.setAlwaysActive(false);
        GestureRouter router = new GestureRouter(s);
        assertEquals(GestureRouter.Kind.BLOCKED, router.onTap(0).kind);
        assertEquals(GestureRouter.Kind.BLOCKED, router.onSwipe(100, true).kind);
        assertEquals(GestureRouter.Kind.BLOCKED, router.onSwipe(200, false).kind);
        assertEquals(GestureRouter.Kind.BLOCKED, router.onHold(300).kind);
        assertEquals(GestureRouter.Kind.BLOCKED, router.flush(400).kind);
        assertEquals(0, router.pendingTaps());
    }

    @Test
    public void wakingFromSleepRestoresNormalInput() {
        RingSettings s = settings();
        GestureRouter router = new GestureRouter(s);
        router.onTap(0);
        s.setAlwaysActive(false);
        assertEquals(GestureRouter.Kind.BLOCKED, router.flush(400).kind);
        s.setAlwaysActive(true);
        router.onTap(1000);
        assertEquals(1, router.flush(1520).tapCount);
    }

    @Test
    public void comboConsumesSingleTapBeforeItRuns() {
        RingSettings s = settings();
        s.toggleComboEnabled();
        GestureRouter router = new GestureRouter(s);
        router.onTap(0);
        GestureRouter.Result up = router.onSwipe(120, true);
        assertEquals(GestureRouter.Kind.COMBO_UP, up.kind);
        assertEquals(0, router.pendingTaps());
        s.setAction(1, com.balni.r08ring.core.RingAction.PHOTO);
        // 콤보 뒤의 스와이프는 곧바로 이동 — 다만 1.6 반동 게이트(반대 방향 420ms) 밖에서.
        assertEquals(GestureRouter.Kind.MOVE_FORWARD, router.onSwipe(700, false).kind);
        assertEquals(GestureRouter.Kind.MOVE_BACKWARD, router.onSwipe(1200, true).kind);
    }

    @Test
    public void comboOffLetsSingleTapRunImmediately() {
        RingSettings s = settings();
        GestureRouter router = new GestureRouter(s);
        router.onTap(0);
        GestureRouter.Result result = router.flush(520);
        assertEquals(GestureRouter.Kind.SLOT, result.kind);
        assertEquals(ComboAction.VOLUME_UP, s.comboUp());
    }

    @Test
    public void holdGesturesRespectSwitch() {
        RingSettings s = settings();
        GestureRouter router = new GestureRouter(s);
        assertEquals(GestureRouter.Kind.HOLD, router.onHold(0).kind);
        assertEquals(HoldAction.HIDE_SCREEN, s.holdAction());
        router.reset();
        s.toggleHoldEnabled();
        assertEquals(GestureRouter.Kind.WAIT, router.onHold(1000).kind);
    }

    @Test
    public void holdActionNoneFallsBackToTap() {
        RingSettings s = settings();
        while (s.holdAction() != HoldAction.NONE) {
            s.cycleHoldAction();
        }
        GestureRouter router = new GestureRouter(s);
        assertEquals(GestureRouter.Kind.WAIT, router.onHold(0).kind);
        assertTrue(router.pendingTaps() == 1);
    }

    // ------------------------------------------------ 1.6 스와이프 안정화 게이트

    @Test
    public void sameDirectionSwipeWithin340msIsIgnored() {
        GestureRouter router = new GestureRouter(settings());
        assertEquals(GestureRouter.Kind.MOVE_FORWARD, router.onSwipe(0, false).kind);
        assertEquals(GestureRouter.Kind.NOTHING, router.onSwipe(120, false).kind);
        assertEquals(GestureRouter.Kind.NOTHING, router.onSwipe(339, false).kind);
        assertEquals("340ms 가 지나면 새 쓸기", GestureRouter.Kind.MOVE_FORWARD,
                router.onSwipe(340, false).kind);
    }

    @Test
    public void oppositeDirectionReboundWithin420msIsIgnored() {
        GestureRouter router = new GestureRouter(settings());
        assertEquals(GestureRouter.Kind.MOVE_FORWARD, router.onSwipe(0, false).kind);
        assertEquals(GestureRouter.Kind.NOTHING, router.onSwipe(80, true).kind);
        assertEquals(GestureRouter.Kind.NOTHING, router.onSwipe(419, true).kind);
        assertEquals("420ms 가 지나면 진짜 반대 스와이프", GestureRouter.Kind.MOVE_BACKWARD,
                router.onSwipe(420, true).kind);
    }

    @Test
    public void droppedSwipeDoesNotMoveTheGate() {
        GestureRouter router = new GestureRouter(settings());
        router.onSwipe(0, false);
        router.onSwipe(100, false);          // 버려짐 — 기준 시각을 밀지 않는다
        router.onSwipe(200, false);          // 여전히 0 기준 340ms 안
        assertEquals(GestureRouter.Kind.MOVE_FORWARD, router.onSwipe(340, false).kind);
        assertEquals(340L, router.lastSwipeAt());
    }

    @Test
    public void resetClearsTheSwipeGate() {
        GestureRouter router = new GestureRouter(settings());
        router.onSwipe(0, false);
        assertEquals(GestureRouter.Kind.NOTHING, router.onSwipe(50, true).kind);
        router.reset();
        assertEquals(GestureRouter.Kind.MOVE_BACKWARD, router.onSwipe(60, true).kind);
        assertTrue(router.hasSwipe());
    }

    @Test
    public void reboundSwipeLeavesThePendingTapAlive() {
        RingSettings s = settings();
        s.toggleComboEnabled();
        GestureRouter router = new GestureRouter(s);
        router.onSwipe(0, false);
        router.onTap(100);
        assertEquals("아래 스와이프의 반동으로 위 스와이프가 와도 탭은 살아 있어야 함",
                GestureRouter.Kind.NOTHING, router.onSwipe(200, true).kind);
        assertEquals(1, router.pendingTaps());
        GestureRouter.Result flushed = router.flush(700);
        assertEquals(GestureRouter.Kind.SLOT, flushed.kind);
        assertEquals(1, flushed.tapCount);
    }
}
