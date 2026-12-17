package com.balni.r08ring.core;

import com.balni.r08ring.spp.PhoneCallRoute;
import com.balni.r08ring.spp.SppProto;

/**
 * 안경에서 '피클 (음성 질문)'을 눌렀을 때 무엇을 할지 정한다.
 *
 * <ol>
 *   <li>안경에 피클 앱이 있으면 예전처럼 안경에서 바로 연다(딥링크 → 런처).</li>
 *   <li>없으면 블루투스 SPP 로 짝지어 둔 <b>폰의 피클 브릿지</b>에 {@code PICKLE_CALL} 을 보낸다.
 *       폰에서 피클 통화가 열리면 안경의 블루투스 마이크·스피커로 그대로 말할 수 있다.</li>
 *   <li>폰 브릿지도 응답이 없을 때만 "폰에 Balni 피클 브릿지를 켜 주세요" 안내를 띄운다.</li>
 * </ol>
 *
 * <p>블루투스를 직접 만지지 않는 순수 판단이라 그대로 단위 테스트한다.</p>
 */
public final class PicklePlan {

    /** 안경이 할 일. */
    public enum Action {
        /** 안경의 {@code pickle://call} 딥링크를 연다. */
        OPEN_DEEPLINK,
        /** 안경에 깔린 피클 앱의 런처를 연다. */
        OPEN_LAUNCHER,
        /** 폰 브릿지가 이미 붙어 있다 — 바로 보낸다. */
        SEND_BRIDGE,
        /** 붙어 있지 않다 — 짧게 붙어 보고, 안 되면 안내만. */
        TRY_BRIDGE
    }

    private PicklePlan() {
    }

    public static Action decide(boolean deeplinkResolvable, boolean pickleInstalled, boolean bridgeConnected) {
        if (deeplinkResolvable) {
            return Action.OPEN_DEEPLINK;
        }
        if (pickleInstalled) {
            return Action.OPEN_LAUNCHER;
        }
        return bridgeConnected ? Action.SEND_BRIDGE : Action.TRY_BRIDGE;
    }

    /** 안경 화면 아래 한 줄에 띄울 문구. */
    public static String message(Action action) {
        switch (action) {
            case OPEN_DEEPLINK:
            case OPEN_LAUNCHER:
                return "피클에게 말로 묻기";
            case SEND_BRIDGE:
            case TRY_BRIDGE:
            default:
                return "폰 피클 부름";
        }
    }

    /** 폰이 돌려준 결과(call_result)를 안경에 보여 줄 한 줄로. */
    public static String resultMessage(boolean ok, PhoneCallRoute route) {
        if (route == null) {
            return SppProto.HINT_BRIDGE_OFF;
        }
        switch (route) {
            case DEEPLINK:
                return ok ? "피클 열림 — 말해 보세요" : SppProto.HINT_BRIDGE_OFF;
            case LAUNCHER:
                return ok ? "폰에서 피클 열림" : SppProto.HINT_BRIDGE_OFF;
            case NOTIFICATION:
                return "폰 알림을 눌러 피클 열기";
            case NONE:
            default:
                return "폰에 피클 앱이 없습니다";
        }
    }
}
