package com.balni.r08ring.core;

import com.balni.r08ring.ble.RingMatcher;
import com.balni.r08ring.input.KeyMap;

/**
 * 지금 들어온 키를 반지 입력으로 받아들일지 정하는 순수 규칙.
 *
 * <p>앱 안(Activity)과 앱 밖(접근성 서비스)이 같은 기준을 쓴다. 기준은 두 단계다.</p>
 * <ol>
 *   <li>이름이 반지이거나 BLE 로 붙은 반지와 같은 이름이면 <b>어떤 키든</b> 반지 것이다.</li>
 *   <li>이름을 알 수 없어도 반지가 BLE 로 연결돼 있으면 외부·가상 장치의 키를 반지로 본다.
 *       다만 안경 다리 터치패드의 방향 키({@code DPAD_*}), 뒤로, 볼륨·페이지 키는 반지 이름이
 *       확인된 경우에만 받는다 — 다른 앱의 커서·볼륨을 가로채지 않기 위해서다.</li>
 * </ol>
 */
public final class InputPolicy {

    private InputPolicy() {
    }

    /** 이름으로 반지가 확인된 입력 장치인지(BLE 로 붙은 반지 이름과의 대조 포함). */
    public static boolean isRingNamed(String deviceName, String ringName) {
        if (RingMatcher.looksLikeRingName(deviceName)) {
            return true;
        }
        return ringName != null && !ringName.isEmpty() && RingMatcher.sameName(deviceName, ringName);
    }

    /**
     * @param deviceName    키를 보낸 입력 장치 이름(null 가능)
     * @param ringName      BLE 로 붙은 반지 이름(RingHub.deviceName())
     * @param isExternal    장치를 알 수 없거나 외부·가상 장치인지
     * @param keyCode       키 코드
     * @param ringConnected 반지가 BLE 로 연결돼 있는지
     */
    public static boolean accepts(String deviceName, String ringName, boolean isExternal,
                                  int keyCode, boolean ringConnected) {
        boolean named = isRingNamed(deviceName, ringName);
        if (!named && !RingMatcher.isAcceptableRingInput(deviceName, ringName, isExternal,
                KeyMap.isMediaKey(keyCode), ringConnected)) {
            return false;
        }
        if (named) {
            return true;
        }
        return !(KeyMap.isDpadKey(keyCode) || KeyMap.isBackKey(keyCode)
                || KeyMap.isVolumeOrPageKey(keyCode));
    }
}
