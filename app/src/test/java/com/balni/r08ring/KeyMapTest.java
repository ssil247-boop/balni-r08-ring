package com.balni.r08ring;

import android.view.KeyEvent;

import com.balni.r08ring.input.KeyMap;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 반지·안경 다리 터치패드·미디어 리모컨의 키 코드 분류.
 * "접근성 켜기" 화면에서 커서가 안 움직이던 문제(다리 터치패드 키가 무시됨)와
 * "반지 누르니 음악 재생" 문제(미디어 키가 시스템으로 샘)가 다시 생기지 않게 잠근다.
 */
public class KeyMapTest {

    @Test
    public void templeBackSwipeIsTreatedAsSwipeUp() {
        // 로키드 글래스 다리 터치패드의 뒤로 쓸기는 DPAD_LEFT 로 들어온다.
        assertTrue(KeyMap.isSwipeUpKey(KeyEvent.KEYCODE_DPAD_LEFT));
        assertTrue(KeyMap.isMappedKey(KeyEvent.KEYCODE_DPAD_LEFT));
        assertEquals(KeyMap.CMD_BACKWARD, KeyMap.navCommand(KeyEvent.KEYCODE_DPAD_LEFT));
    }

    @Test
    public void directionKeysMoveTheCursorBothWays() {
        assertEquals(KeyMap.CMD_FORWARD, KeyMap.navCommand(KeyEvent.KEYCODE_DPAD_DOWN));
        assertEquals(KeyMap.CMD_FORWARD, KeyMap.navCommand(KeyEvent.KEYCODE_DPAD_RIGHT));
        assertEquals(KeyMap.CMD_BACKWARD, KeyMap.navCommand(KeyEvent.KEYCODE_DPAD_UP));
        assertEquals(KeyMap.CMD_BACKWARD, KeyMap.navCommand(KeyEvent.KEYCODE_DPAD_LEFT));
    }

    @Test
    public void selectAndBackKeysAreHandledWithoutADeviceName() {
        assertEquals(KeyMap.CMD_ACTIVATE, KeyMap.navCommand(KeyEvent.KEYCODE_DPAD_CENTER));
        assertEquals(KeyMap.CMD_ACTIVATE, KeyMap.navCommand(KeyEvent.KEYCODE_ENTER));
        assertEquals(KeyMap.CMD_BACK, KeyMap.navCommand(KeyEvent.KEYCODE_BACK));
        assertEquals(KeyMap.CMD_BACK, KeyMap.navCommand(KeyEvent.KEYCODE_ESCAPE));
        assertTrue(KeyMap.isNavKey(KeyEvent.KEYCODE_DPAD_CENTER));
        assertTrue(KeyMap.isNavKey(KeyEvent.KEYCODE_ENTER));
        assertTrue(KeyMap.isNavKey(KeyEvent.KEYCODE_BACK));
    }

    @Test
    public void mediaKeysCountAsGuardedInput() {
        int[] mediaKeys = {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                KeyEvent.KEYCODE_MEDIA_PLAY,
                KeyEvent.KEYCODE_MEDIA_PAUSE,
                KeyEvent.KEYCODE_MEDIA_NEXT,
                KeyEvent.KEYCODE_MEDIA_PREVIOUS,
        };
        for (int code : mediaKeys) {
            assertTrue("미디어 키가 처리 대상이 아님: " + code, KeyMap.isMediaKey(code));
            assertTrue("미디어 키가 반지 입력으로 분류되지 않음: " + code, KeyMap.isMappedKey(code));
        }
        assertTrue(KeyMap.isTapKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE));
        assertTrue(KeyMap.isSwipeDownKey(KeyEvent.KEYCODE_MEDIA_NEXT));
        assertTrue(KeyMap.isSwipeUpKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS));
    }

    @Test
    public void volumeKeysStayWithTheSystemUnlessTheyComeFromTheRing() {
        assertTrue(KeyMap.isVolumeOrPageKey(KeyEvent.KEYCODE_VOLUME_UP));
        assertTrue(KeyMap.isVolumeOrPageKey(KeyEvent.KEYCODE_VOLUME_DOWN));
        assertTrue(KeyMap.isVolumeOrPageKey(KeyEvent.KEYCODE_PAGE_UP));
        assertTrue(KeyMap.isVolumeOrPageKey(KeyEvent.KEYCODE_PAGE_DOWN));
        // 볼륨 키는 반지 분류(탭/스와이프)에는 들어 있지만, 내비게이션 키는 아니다.
        assertTrue(KeyMap.isSwipeDownKey(KeyEvent.KEYCODE_VOLUME_DOWN));
        assertFalse(KeyMap.isNavKey(KeyEvent.KEYCODE_VOLUME_DOWN));
    }

    @Test
    public void unrelatedKeysAreLeftAlone() {
        assertFalse(KeyMap.isMappedKey(KeyEvent.KEYCODE_A));
        assertFalse(KeyMap.isMappedKey(KeyEvent.KEYCODE_HOME));
        assertFalse(KeyMap.isMappedKey(KeyEvent.KEYCODE_CAMERA));
        assertEquals(KeyMap.CMD_NONE, KeyMap.navCommand(KeyEvent.KEYCODE_A));
        assertFalse(KeyMap.isMediaKey(KeyEvent.KEYCODE_VOLUME_UP));
    }

    @Test
    public void dpadKeysAreToldApartFromMediaKeys() {
        // 앱 밖에서 안경 다리 터치패드의 방향 키를 가로채지 않으려면 DPAD 를 따로 알아야 한다.
        assertTrue(KeyMap.isDpadKey(KeyEvent.KEYCODE_DPAD_UP));
        assertTrue(KeyMap.isDpadKey(KeyEvent.KEYCODE_DPAD_DOWN));
        assertTrue(KeyMap.isDpadKey(KeyEvent.KEYCODE_DPAD_LEFT));
        assertTrue(KeyMap.isDpadKey(KeyEvent.KEYCODE_DPAD_RIGHT));
        assertTrue(KeyMap.isDpadKey(KeyEvent.KEYCODE_DPAD_CENTER));
        assertFalse(KeyMap.isDpadKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE));
        assertFalse(KeyMap.isDpadKey(KeyEvent.KEYCODE_MEDIA_NEXT));
        assertFalse(KeyMap.isDpadKey(KeyEvent.KEYCODE_ENTER));
        assertFalse(KeyMap.isDpadKey(KeyEvent.KEYCODE_BACK));
    }
}
