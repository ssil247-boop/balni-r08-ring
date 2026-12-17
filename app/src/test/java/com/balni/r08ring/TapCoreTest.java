package com.balni.r08ring;

import com.balni.r08ring.core.TapCore;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TapCoreTest {

    @Test
    public void fourQuickTapsResolveAsFour() {
        TapCore core = new TapCore(320);
        assertEquals(TapCore.WAITING, core.onTap(0));
        assertEquals(TapCore.WAITING, core.onTap(120));
        assertEquals(TapCore.WAITING, core.onTap(240));
        assertEquals(4, core.onTap(360));
        assertFalse(core.isPending());
    }

    @Test
    public void singleTapResolvesAfterWindow() {
        TapCore core = new TapCore(320);
        assertEquals(TapCore.WAITING, core.onTap(1000));
        assertEquals(0, core.flush(1200));      // 아직 창 안
        assertEquals(1, core.flush(1330));      // 창 종료
        assertEquals(0, core.flush(1400));      // 이미 확정
    }

    @Test
    public void bounceWithinSamePressIsIgnored() {
        TapCore core = new TapCore(320);
        core.onTap(0);
        assertEquals(TapCore.IGNORED, core.onTap(30));
        assertEquals(1, core.pendingCount());
        assertEquals(TapCore.WAITING, core.onTap(200));
        assertEquals(2, core.pendingCount());
    }

    @Test
    public void gapLongerThanWindowStartsNewSequence() {
        TapCore core = new TapCore(320);
        core.onTap(0);
        core.onTap(100);
        assertEquals(TapCore.WAITING, core.onTap(900));   // 창을 넘긴 새 탭
        assertEquals(1, core.pendingCount());
    }

    @Test
    public void fifthTapStartsFreshSequence() {
        TapCore core = new TapCore(320);
        core.onTap(0);
        core.onTap(100);
        core.onTap(200);
        assertEquals(4, core.onTap(300));
        assertEquals(TapCore.WAITING, core.onTap(700));
        assertEquals(1, core.pendingCount());
    }

    @Test
    public void deadlineAndResetBehave() {
        TapCore core = new TapCore(300);
        core.onTap(500);
        assertEquals(800, core.deadline(600));
        core.reset();
        assertEquals(0, core.pendingCount());
        assertEquals(0, core.flushNow());
    }

    @Test
    public void flushNowIgnoresWindow() {
        TapCore core = new TapCore(320);
        core.onTap(0);
        core.onTap(100);
        assertEquals(2, core.flushNow());
        assertTrue(core.flush(200) == 0);
    }
}
