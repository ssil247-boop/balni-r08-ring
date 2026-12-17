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

    // ------------------------------------------------ 1.5 창·바운스 조정

    @Test
    public void defaultWindowIsWideEnoughForSmallRingTaps() {
        assertEquals(480L, TapCore.DEFAULT_WINDOW_MS);
        assertEquals(35L, TapCore.BOUNCE_MS);
        TapCore core = new TapCore();
        assertEquals(TapCore.WAITING, core.onTap(0));
        assertEquals(TapCore.WAITING, core.onTap(300));
        assertEquals(TapCore.WAITING, core.onTap(600));
        assertEquals(4, core.onTap(900));      // 300ms 간격의 4연타도 4터치
    }

    @Test
    public void slowTripleTapStillCountsAsThree() {
        TapCore core = new TapCore();
        core.onTap(0);
        core.onTap(380);                       // 예전 창(320ms)에서는 1터치로 끊겼던 간격
        assertEquals(TapCore.WAITING, core.onTap(760));
        assertEquals(3, core.flushNow());
    }

    @Test
    public void bounceShorterThanBounceIsIgnoredWithNewConstants() {
        TapCore core = new TapCore();
        core.onTap(1000);
        assertEquals(TapCore.IGNORED, core.onTap(1000 + TapCore.BOUNCE_MS - 1));
        assertEquals(TapCore.WAITING, core.onTap(1000 + TapCore.BOUNCE_MS + 1));
        assertEquals(2, core.pendingCount());
    }

    @Test
    public void deadlineMovesForwardWithEveryTapSoTheTimerCanBeReArmed() {
        TapCore core = new TapCore();
        core.onTap(0);
        long first = core.deadline(0);
        core.onTap(200);
        long second = core.deadline(200);
        assertTrue("두 번째 탭에서 마감이 뒤로 밀려야 함", second > first);
        assertEquals(680L, second);
        assertEquals(0, core.flush(second - 1));   // 아직 창 안이면 확정하지 않음
        assertEquals(2, core.flush(second));       // 새 마감에서 2터치 확정
    }
}
