package com.balni.r08ring;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.balni.r08ring.core.AppPresence;

import org.junit.Test;

/**
 * 앱 밖에서도 반지가 작동하는지 — 화면이 앞에 있는지 판정.
 *
 * <p>예전에는 프로세스 importance 로 판단해서 포그라운드 서비스가 살아 있는 동안 앱을 나가도
 * '앱 안'으로 잘못 판정했고, 그 결과 앱 밖에서 반지 키가 전부 무시됐다.</p>
 */
public class AppPresenceTest {

    @Test
    public void startsInBackground() {
        AppPresence presence = new AppPresence();
        assertFalse(presence.isMainForeground());
        assertTrue("앱 화면이 없으면 서비스가 반지 키를 받아야 한다", presence.isInBackground());
    }

    @Test
    public void resumedMeansActivityHandlesKeys() {
        AppPresence presence = new AppPresence();
        presence.setMainForeground(true);
        assertTrue(presence.isMainForeground());
        assertFalse(presence.isInBackground());
    }

    @Test
    public void leavingTheAppTurnsBackgroundBackOn() {
        AppPresence presence = new AppPresence();
        presence.setMainForeground(true);   // onResume
        presence.setMainForeground(false);  // onPause (홈·다른 앱·화면 꺼짐)
        assertFalse(presence.isMainForeground());
        assertTrue("포그라운드 서비스가 살아 있어도 앱 화면이 없으면 백그라운드", presence.isInBackground());
    }

    @Test
    public void backgroundJudgementIsAlwaysTheOpposite() {
        AppPresence presence = new AppPresence();
        for (boolean value : new boolean[]{false, true, false, true, false}) {
            presence.setMainForeground(value);
            assertTrue(presence.isInBackground() != value);
        }
    }
}
