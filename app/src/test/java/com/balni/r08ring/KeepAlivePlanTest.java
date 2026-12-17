package com.balni.r08ring;

import com.balni.r08ring.core.KeepAlivePlan;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 1.8 — "앱에서 나오면 접근성이 꺼져" 를 막는 규칙({@link KeepAlivePlan})을 그대로 검사한다.
 * 서비스 코드도 이 규칙만 보고 움직이므로, 여기서 통과하면 앱 밖 동작의 판단도 같다.
 */
public class KeepAlivePlanTest {

    @Test
    public void watchRunsEveryFiveSecondsInsteadOfSixty() {
        assertEquals("1.8 확인 주기 5초(1.7 은 60초)", 5_000L, KeepAlivePlan.WATCH_MS);
        assertTrue("1초보다 촘촘하면 배터리를 낭비한다", KeepAlivePlan.WATCH_MS >= 1_000L);
        assertTrue("10초보다 느리면 '꺼졌다'를 늦게 안다", KeepAlivePlan.WATCH_MS <= 10_000L);
    }

    @Test
    public void androidEightAndUpStartsAsForegroundService() {
        assertEquals(KeepAlivePlan.Start.FOREGROUND, KeepAlivePlan.startMode(26, true));
        assertEquals(KeepAlivePlan.Start.FOREGROUND, KeepAlivePlan.startMode(34, true));
        assertEquals(KeepAlivePlan.Start.PLAIN, KeepAlivePlan.startMode(25, true));
        assertEquals("사용자가 해제했으면 아무것도 시작하지 않는다",
                KeepAlivePlan.Start.NONE, KeepAlivePlan.startMode(34, false));
    }

    @Test
    public void taskRemovalReschedulesOnlyWhileTheRingIsWanted() {
        assertTrue("연결을 원하면 태스크가 닫혀도 감시를 다시 건다", KeepAlivePlan.restartOnTaskRemoved(true));
        assertFalse("해제를 눌렀으면 조용히 끝낸다", KeepAlivePlan.restartOnTaskRemoved(false));
        assertEquals("해제했으면 감시 고리도 멈춘다", false, KeepAlivePlan.keepWatching(false));
        assertTrue(KeepAlivePlan.keepWatching(true));
    }

    @Test
    public void reconnectIsRequestedOnlyWhenNothingIsHappening() {
        assertTrue(KeepAlivePlan.reconnectDue(false, false, false));
        assertFalse("이미 연결됨", KeepAlivePlan.reconnectDue(true, false, false));
        assertFalse("찾는 중에는 건드리지 않는다", KeepAlivePlan.reconnectDue(false, true, false));
        assertFalse("연결 중에는 건드리지 않는다", KeepAlivePlan.reconnectDue(false, false, true));
    }

    @Test
    public void accessibilityOffRaisesTheWarningAndRetriesTheFix() {
        assertTrue(KeepAlivePlan.warning(false));
        assertFalse(KeepAlivePlan.warning(true));
        assertTrue("꺼져 있으면 5초마다 다시 켜 본다", KeepAlivePlan.fixAttemptDue(false));
        assertFalse("켜져 있으면 보안 설정을 건드리지 않는다", KeepAlivePlan.fixAttemptDue(true));
    }

    @Test
    public void restartAlarmFiresRightAfterTheTaskIsRemoved() {
        long now = 1_000_000L;
        assertEquals(now + KeepAlivePlan.TASK_GONE_GRACE_MS, KeepAlivePlan.alarmAt(now));
        assertTrue("5초 감시보다 먼저 울려야 의미가 있다",
                KeepAlivePlan.TASK_GONE_GRACE_MS < KeepAlivePlan.WATCH_MS);
    }

    @Test
    public void notificationTextSwitchesBetweenWaitingAndWarning() {
        assertEquals("반지 입력 대기 중 · 반지 82%",
                KeepAlivePlan.notificationText(true, " · 반지 82%"));
        assertEquals("접근성을 켜면 반지 조작이 됩니다 · 반지 --%",
                KeepAlivePlan.notificationText(false, " · 반지 --%"));
        assertEquals("접근성을 켜면 반지 조작이 됩니다", KeepAlivePlan.notificationText(false, ""));
        assertEquals("반지 입력 대기 중", KeepAlivePlan.notificationText(true, null));
    }
}
