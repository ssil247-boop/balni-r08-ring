package com.balni.r08ring.core;

import com.balni.r08ring.input.KeyMap;

/**
 * 키 하나(누르고 뗀 시간 포함)를 '무엇을 했는지'로 바꾸는 순수 규칙.
 *
 * <p>접근성 서비스(앱 밖)와 Activity(앱 안)가 같은 판단을 하도록 한 곳에 모았다. 예전에는 두 곳에
 * 같은 코드가 따로 있었고, 한쪽만 고치면 앱 안과 밖에서 반지가 다르게 동작했다.</p>
 *
 * <p>{@code ACTION_DOWN} 없이 {@code ACTION_UP} 만 오는 HID/AVRCP 입력은 '누른 시간'을 알 수 없어
 * 길게 누르기로 볼 수 없다 — 짧은 탭/스와이프로 처리한다({@code sawDown == false}, 길이 0).</p>
 */
public final class KeyGesture {

    /** 이 시간 이상 누르고 있으면 '길게 누르기'. */
    public static final long HOLD_MS = 520L;

    public enum Kind {
        /** 반지 조작 키가 아님 */
        NONE,
        /** 뒤로가기 */
        BACK,
        /** 짧은 탭 */
        TAP,
        /** 위로 스와이프(반지는 MEDIA_PREVIOUS) */
        SWIPE_UP,
        /** 아래로 스와이프(반지는 MEDIA_NEXT) */
        SWIPE_DOWN,
        /** 길게 누르기 */
        HOLD
    }

    private KeyGesture() {
    }

    /**
     * @param keyCode    키 코드
     * @param sawDown    이 키의 ACTION_DOWN 을 실제로 봤는지
     * @param durationMs 누르고 있던 시간(DOWN 을 못 봤으면 0)
     */
    public static Kind of(int keyCode, boolean sawDown, long durationMs) {
        if (KeyMap.isBackKey(keyCode)) {
            return Kind.BACK;
        }
        boolean tap = KeyMap.isTapKey(keyCode);
        boolean up = KeyMap.isSwipeUpKey(keyCode);
        boolean down = KeyMap.isSwipeDownKey(keyCode);
        if (!tap && !up && !down) {
            return Kind.NONE;
        }
        if (tap && sawDown && durationMs >= HOLD_MS) {
            return Kind.HOLD;
        }
        if (up) {
            return Kind.SWIPE_UP;
        }
        if (down) {
            return Kind.SWIPE_DOWN;
        }
        return Kind.TAP;
    }
}
