package com.balni.r08ring.input;

import android.view.KeyEvent;

/**
 * 반지(R08) · 안경 다리 터치패드/버튼 · 미디어 리모컨이 보내는 키 코드를 한 곳에서 분류한다.
 *
 * <p>같은 키 코드를 화면(Activity)과 접근성 서비스가 서로 다르게 판단하면, 한쪽에서는
 * 커서가 움직이고 다른 쪽에서는 음악이 재생되는 식으로 어긋난다. 그래서 분류는 여기 한 곳만
 * 본다.</p>
 *
 * <p>방향 규칙은 반지 제스처와 같다 — <b>위로/왼쪽으로 = 이전(뒤로)</b>,
 * <b>아래로/오른쪽으로 = 다음(앞으로)</b>. 로키드 글래스 다리 터치패드의 '뒤로 쓸기'가
 * {@code DPAD_LEFT} 로 들어오므로 왼쪽도 위와 같은 방향으로 본다.</p>
 */
public final class KeyMap {

    /** 방향 이동 없음. */
    public static final int CMD_NONE = 0;
    /** 다음 항목으로(아래·오른쪽). */
    public static final int CMD_FORWARD = 1;
    /** 이전 항목으로(위·왼쪽). */
    public static final int CMD_BACKWARD = 2;
    /** 포커스된 항목 실행. */
    public static final int CMD_ACTIVATE = 3;
    /** 한 화면 뒤로. */
    public static final int CMD_BACK = 4;

    private KeyMap() {
    }

    /** 눌렀다 떼면 '한 번 누름'이 되는 키. */
    public static boolean isTapKey(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY:
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_SPACE:
                return true;
            default:
                return false;
        }
    }

    /** 위로 쓸기(이전 항목)로 보는 키. 다리 터치패드의 뒤로 쓸기는 DPAD_LEFT 로 온다. */
    public static boolean isSwipeUpKey(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_PAGE_UP:
            case KeyEvent.KEYCODE_VOLUME_UP:
                return true;
            default:
                return false;
        }
    }

    /** 아래로 쓸기(다음 항목)로 보는 키. */
    public static boolean isSwipeDownKey(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_MEDIA_NEXT:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_PAGE_DOWN:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
                return true;
            default:
                return false;
        }
    }

    public static boolean isBackKey(int code) {
        return code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE;
    }

    /** 반지 조작으로 쓰는 모든 키(탭·스와이프·뒤로). */
    public static boolean isMappedKey(int code) {
        return isTapKey(code) || isSwipeUpKey(code) || isSwipeDownKey(code) || isBackKey(code);
    }

    /**
     * 재생 중인 음악·영상으로 새어 나가면 곤란한 미디어 키.
     * 앱 화면 안에서는 기기와 상관없이 이 키를 우리가 소비한다.
     */
    public static boolean isMediaKey(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY:
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
            case KeyEvent.KEYCODE_MEDIA_NEXT:
                return true;
            default:
                return false;
        }
    }

    /** 폰의 소리 크기를 바꾸는 키 — 반지로 판별되지 않은 기기에서는 시스템에 그대로 넘긴다. */
    public static boolean isVolumeOrPageKey(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_VOLUME_UP:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
            case KeyEvent.KEYCODE_PAGE_UP:
            case KeyEvent.KEYCODE_PAGE_DOWN:
                return true;
            default:
                return false;
        }
    }

    /**
     * 방향/선택(DPAD) 키. 안경 다리 터치패드도 이 키를 보내므로, 앱 밖에서는 반지 이름이
     * 확인된 기기에서 온 것만 받아야 다른 앱의 커서를 가로채지 않는다.
     */
    public static boolean isDpadKey(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER:
                return true;
            default:
                return false;
        }
    }

    /**
     * 내비게이션/방향 키 — 출처(안경 다리 터치패드, USB 키보드, 반지)와 상관없이
     * 앱 화면 안에서 커서 이동·선택·뒤로가기로 처리해야 하는 키.
     */
    public static boolean isNavKey(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
                return true;
            default:
                return false;
        }
    }

    /** 내비게이션 키가 시킬 일. 내비게이션 키가 아니면 {@link #CMD_NONE}. */
    public static int navCommand(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return CMD_FORWARD;
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return CMD_BACKWARD;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                return CMD_ACTIVATE;
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
                return CMD_BACK;
            default:
                return CMD_NONE;
        }
    }
}
