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
        // 콤보 뒤의 스와이프는 곧바로 이동
        assertEquals(GestureRouter.Kind.MOVE_FORWARD, router.onSwipe(400, false).kind);
        assertEquals(GestureRouter.Kind.MOVE_BACKWARD, router.onSwipe(600, true).kind);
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
}
