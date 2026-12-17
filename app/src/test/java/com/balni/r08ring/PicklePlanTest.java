package com.balni.r08ring;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.balni.r08ring.core.PicklePlan;
import com.balni.r08ring.spp.BridgeMessage;
import com.balni.r08ring.spp.PhoneCallRoute;
import com.balni.r08ring.spp.SppProto;

import org.junit.Test;

/**
 * 반지 『피클 (음성 질문)』 한 번의 길 — 안경에 피클이 있으면 안경에서, 없으면 폰 브릿지로,
 * 폰도 응답이 없을 때만 안내. 폰이 돌려준 결과가 안경 화면에 어떻게 보이는지까지.
 */
public class PicklePlanTest {

    @Test
    public void glassesPickleOpensOnGlasses() {
        assertEquals(PicklePlan.Action.OPEN_DEEPLINK, PicklePlan.decide(true, true, false));
        assertEquals(PicklePlan.Action.OPEN_DEEPLINK, PicklePlan.decide(true, false, true));
        assertEquals(PicklePlan.Action.OPEN_LAUNCHER, PicklePlan.decide(false, true, true));
    }

    @Test
    public void withoutGlassesPickleGoesToPhoneBridge() {
        assertEquals(PicklePlan.Action.SEND_BRIDGE, PicklePlan.decide(false, false, true));
        assertEquals(PicklePlan.Action.TRY_BRIDGE, PicklePlan.decide(false, false, false));
    }

    @Test
    public void messagesAreShortAndKorean() {
        assertEquals("피클에게 말로 묻기", PicklePlan.message(PicklePlan.Action.OPEN_DEEPLINK));
        assertEquals("피클에게 말로 묻기", PicklePlan.message(PicklePlan.Action.OPEN_LAUNCHER));
        assertEquals("폰 피클 부름", PicklePlan.message(PicklePlan.Action.SEND_BRIDGE));
        assertEquals("폰 피클 부름", PicklePlan.message(PicklePlan.Action.TRY_BRIDGE));
    }

    @Test
    public void resultMessages() {
        assertEquals("피클 열림 — 말해 보세요", PicklePlan.resultMessage(true, PhoneCallRoute.DEEPLINK));
        assertEquals("폰에서 피클 열림", PicklePlan.resultMessage(true, PhoneCallRoute.LAUNCHER));
        assertEquals("폰 알림을 눌러 피클 열기", PicklePlan.resultMessage(false, PhoneCallRoute.NOTIFICATION));
        assertEquals("폰에 피클 앱이 없습니다", PicklePlan.resultMessage(false, PhoneCallRoute.NONE));
        assertEquals(SppProto.HINT_BRIDGE_OFF, PicklePlan.resultMessage(false, null));
    }

    @Test
    public void onlyBridgeOffShowsHint() {
        // 폰 브릿지가 켜져 있는 정상 경로에서는 안내 문구가 뜨지 않는다.
        assertNotEquals(SppProto.HINT_BRIDGE_OFF, PicklePlan.message(PicklePlan.Action.SEND_BRIDGE));
        assertNotEquals(SppProto.HINT_BRIDGE_OFF, PicklePlan.message(PicklePlan.Action.TRY_BRIDGE));
        assertEquals("폰에 Balni 피클 브릿지를 켜 주세요", SppProto.HINT_BRIDGE_OFF);
    }

    /** 반지 → 안경 SPP → 폰 라우팅 → 결과 회신까지 한 줄 패킷으로 이어지는지. */
    @Test
    public void endToEndPackets() {
        String callLine = BridgeMessage.pickleCall("r1", 100L, SppProto.SRC_RING).toLine();
        BridgeMessage atPhone = BridgeMessage.parse(callLine);
        assertEquals(SppProto.T_PICKLE_CALL, atPhone.type());

        PhoneCallRoute phoneChoice = PhoneCallRoute.decide(true, false);
        String resultLine = BridgeMessage.callResult(atPhone.id(), 200L, phoneChoice, "pickle://call 열림").toLine();
        BridgeMessage atGlasses = BridgeMessage.parse(resultLine);

        assertEquals("r1", atGlasses.id());
        assertTrue(atGlasses.ok());
        assertEquals("피클 열림 — 말해 보세요", PicklePlan.resultMessage(atGlasses.ok(), atGlasses.route()));
    }

    @Test
    public void bridgeDownResultFallsBackToHint() {
        // 폰이 연결됐지만 피클 앱이 없어 아무것도 못 열었을 때
        BridgeMessage result = BridgeMessage.parse(
                BridgeMessage.callResult("r2", 300L, PhoneCallRoute.NONE, "pickle 앱 없음").toLine());
        assertEquals("폰에 피클 앱이 없습니다", PicklePlan.resultMessage(result.ok(), result.route()));
    }
}
