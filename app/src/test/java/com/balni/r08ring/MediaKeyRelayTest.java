package com.balni.r08ring;

import android.view.KeyEvent;

import com.balni.r08ring.core.KeyGesture;
import com.balni.r08ring.core.MediaKeyRelay;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 1.7 — 앱 밖에서 반지가 안 먹던 원인({@code MediaGuard} 가 미디어 키를 삼킴)을 고친 뒤,
 * <b>두 길</b>(접근성 서비스 {@code onKeyEvent} · 미디어 세션 {@code onMediaButtonEvent})이
 * 같은 누름을 <b>한 번만</b> 실행하는지 확인한다.
 */
public class MediaKeyRelayTest {

    private static final int TAP = KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
    private static final int NEXT = KeyEvent.KEYCODE_MEDIA_NEXT;
    private static final int PREV = KeyEvent.KEYCODE_MEDIA_PREVIOUS;

    private static MediaKeyRelay.Press down(MediaKeyRelay relay, int keyCode, long at) {
        return relay.onKey(KeyEvent.ACTION_DOWN, 0, keyCode, at);
    }

    private static MediaKeyRelay.Press up(MediaKeyRelay relay, int keyCode, long at) {
        return relay.onKey(KeyEvent.ACTION_UP, 0, keyCode, at);
    }

    // ------------------------------------------------------------ 입력 받아들이기

    @Test
    public void mediaKeysAreTakenWhileTheRingIsWanted() {
        assertTrue("반지를 원하는 동안 반지 미디어 키는 받는다",
                MediaKeyRelay.acceptsWhileReconnecting(true, TAP));
        assertTrue(MediaKeyRelay.acceptsWhileReconnecting(true, NEXT));
        assertTrue(MediaKeyRelay.acceptsWhileReconnecting(true, PREV));
        assertFalse("방향 키는 이 길로 오지 않는다",
                MediaKeyRelay.acceptsWhileReconnecting(true, KeyEvent.KEYCODE_DPAD_UP));
        assertFalse("사용자가 '해제'를 누른 뒤에는 통과시킨다",
                MediaKeyRelay.acceptsWhileReconnecting(false, TAP));
    }

    @Test
    public void duplicateWindowIsSixtyMilliseconds() {
        MediaKeyRelay relay = new MediaKeyRelay();
        assertFalse(relay.recentlyConsumed(TAP, 1000));
        relay.markConsumed(TAP, 1000);
        assertTrue(relay.recentlyConsumed(TAP, 1000));
        assertTrue("59ms 안이면 같은 누름", relay.recentlyConsumed(TAP, 1059));
        assertFalse("60ms 부터는 새 누름", relay.recentlyConsumed(TAP, 1060));
        assertFalse("다른 키는 상관없다", relay.recentlyConsumed(NEXT, 1001));
        assertFalse("시각이 거꾸로 가도 중복으로 보지 않는다", relay.recentlyConsumed(TAP, 999));
        assertEquals(60L, MediaKeyRelay.SAME_KEY_MS);
    }

    // ------------------------------------------------------------ 미디어 세션 한 길만 왔을 때

    @Test
    public void downAndUpRunExactlyOneTap() {
        MediaKeyRelay relay = new MediaKeyRelay();
        MediaKeyRelay.Press pressed = down(relay, TAP, 1000);
        assertEquals(MediaKeyRelay.Step.WAIT, pressed.step);
        assertEquals("UP 을 기다리는 마감 = DOWN + 확정 시간", 1000 + MediaKeyRelay.SETTLE_MS, pressed.deadline);
        assertTrue(relay.waiting());

        MediaKeyRelay.Press released = up(relay, TAP, 1080);
        assertEquals(MediaKeyRelay.Step.RUN, released.step);
        assertEquals(KeyGesture.Kind.TAP, released.gesture);
        assertFalse("UP 을 받았으면 확정 타이머는 필요 없다", relay.waiting());
    }

    @Test
    public void swipeKeysKeepTheirDirection() {
        MediaKeyRelay relay = new MediaKeyRelay();
        down(relay, NEXT, 2000);
        assertEquals(KeyGesture.Kind.SWIPE_DOWN, up(relay, NEXT, 2080).gesture);

        down(relay, PREV, 4000);
        assertEquals(KeyGesture.Kind.SWIPE_UP, up(relay, PREV, 4080).gesture);
    }

    @Test
    public void longPressIsHold() {
        MediaKeyRelay relay = new MediaKeyRelay();
        down(relay, TAP, 3000);
        MediaKeyRelay.Press held = up(relay, TAP, 3000 + KeyGesture.HOLD_MS + 40);
        assertEquals(KeyGesture.Kind.HOLD, held.gesture);
    }

    @Test
    public void longPressAlsoCommitsOnRepeatedDownEvents() {
        MediaKeyRelay relay = new MediaKeyRelay();
        down(relay, TAP, 5000);
        // 아직 HOLD_MS 전 — 반복 DOWN 은 버리기만 한다.
        assertEquals(MediaKeyRelay.Step.SWALLOW, relay.onKey(KeyEvent.ACTION_DOWN, 1, TAP, 5300).step);
        // HOLD_MS 를 넘긴 반복 DOWN — 길게 누르기로 확정.
        MediaKeyRelay.Press press = relay.onKey(KeyEvent.ACTION_DOWN, 5, TAP, 5600);
        assertEquals(MediaKeyRelay.Step.RUN, press.step);
        assertEquals(KeyGesture.Kind.HOLD, press.gesture);
        assertFalse("확정했으므로 기다리지 않는다", relay.waiting());
        // 확정 뒤 늦게 오는 UP 은 버린다(두 번 실행 금지).
        assertEquals(MediaKeyRelay.Step.SWALLOW, up(relay, TAP, 5700).step);
    }

    @Test
    public void downOnlyStillRunsOnceAfterSettling() {
        MediaKeyRelay relay = new MediaKeyRelay();
        MediaKeyRelay.Press pressed = down(relay, TAP, 6000);
        assertEquals(MediaKeyRelay.Step.WAIT, pressed.step);

        MediaKeyRelay.Press settled = relay.settle(pressed.deadline);
        assertEquals("UP 이 끝내 오지 않아도 탭은 실행된다", MediaKeyRelay.Step.RUN, settled.step);
        assertEquals(KeyGesture.Kind.TAP, settled.gesture);
        assertFalse(relay.waiting());

        // 진짜 UP 이 조금 늦게 도착 — 이미 실행했으므로 삼킨다.
        assertEquals(MediaKeyRelay.Step.SWALLOW, up(relay, TAP, pressed.deadline + 60).step);
    }

    @Test
    public void repeatedDownWithoutUpIsOnePress() {
        MediaKeyRelay relay = new MediaKeyRelay();
        assertEquals(MediaKeyRelay.Step.WAIT, down(relay, TAP, 7000).step);
        assertEquals("UP 없이 같은 DOWN 이 또 와도 한 번의 누름",
                MediaKeyRelay.Step.DUPLICATE, down(relay, TAP, 7080).step);
    }

    @Test
    public void settleWithoutAPendingDownDoesNothing() {
        MediaKeyRelay relay = new MediaKeyRelay();
        assertEquals(MediaKeyRelay.Step.NONE, relay.settle(8000).step);
    }

    // ------------------------------------------------------------ 두 길이 겹칠 때 — 한 번만

    @Test
    public void accessibilityFirstThenMediaSessionIsDropped() {
        MediaKeyRelay relay = new MediaKeyRelay();
        // 접근성 서비스가 먼저 처리했다(1.6 부터의 정상 길).
        relay.markConsumed(TAP, 9000);
        MediaKeyRelay.Press pressed = down(relay, TAP, 9004);
        assertEquals("같은 누름을 미디어 세션이 또 받아도 실행하지 않는다",
                MediaKeyRelay.Step.DUPLICATE, pressed.step);
        assertEquals("그 누름의 UP 도 늦게 실행되지 않는다",
                MediaKeyRelay.Step.SWALLOW, up(relay, TAP, 9080).step);
    }

    @Test
    public void mediaSessionFirstThenAccessibilityIsDropped() {
        MediaKeyRelay relay = new MediaKeyRelay();
        down(relay, TAP, 9500);
        assertEquals(MediaKeyRelay.Step.RUN, up(relay, TAP, 9580).step);
        // 접근성 서비스가 같은 누름을 조금 늦게 받았다 — 이쪽은 실행하지 않아야 한다.
        assertTrue(relay.recentlyConsumed(TAP, 9582));
        assertFalse("60ms 가 지나면 다시 실행된다", relay.recentlyConsumed(TAP, 9640));
    }

    @Test
    public void twoRealPressesFarApartBothRun() {
        MediaKeyRelay relay = new MediaKeyRelay();
        down(relay, TAP, 10000);
        assertEquals(MediaKeyRelay.Step.RUN, up(relay, TAP, 10080).step);
        down(relay, TAP, 10500);
        assertEquals(MediaKeyRelay.Step.RUN, up(relay, TAP, 10580).step);
    }

    @Test
    public void resetForgetsEverything() {
        MediaKeyRelay relay = new MediaKeyRelay();
        down(relay, TAP, 11000);
        relay.markConsumed(NEXT, 11000);
        relay.reset();
        assertFalse(relay.waiting());
        assertEquals(-1L, relay.deadline());
        assertFalse(relay.recentlyConsumed(NEXT, 11001));
        assertEquals("초기화 뒤에는 새 누름으로 처리", MediaKeyRelay.Step.WAIT, down(relay, TAP, 11002).step);
    }
}
