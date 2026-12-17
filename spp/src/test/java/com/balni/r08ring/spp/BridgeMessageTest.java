package com.balni.r08ring.spp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** SPP 패킷 한 줄 — 종류별 필드, 버전 검사, 모르는 종류 처리. */
public class BridgeMessageTest {

    @Test
    public void pickleCallCarriesIdTimeAndSource() {
        BridgeMessage message = BridgeMessage.pickleCall("ab12cd34", 1_766_000_000_000L, SppProto.SRC_RING);
        assertEquals(SppProto.T_PICKLE_CALL, message.type());
        assertEquals("ab12cd34", message.id());
        assertEquals(1_766_000_000_000L, message.ts());
        assertEquals(SppProto.SRC_RING, message.source());
        assertTrue(message.toLine().startsWith("{\"v\":1,\"t\":\"pickle_call\""));
    }

    @Test
    public void pickleCallRoundTripsThroughOneLine() {
        String line = BridgeMessage.pickleCall("id1", 5L, SppProto.SRC_HOLD).toLine();
        BridgeMessage back = BridgeMessage.parse(line);
        assertNotNull(back);
        assertEquals(SppProto.T_PICKLE_CALL, back.type());
        assertEquals("id1", back.id());
        assertEquals(SppProto.SRC_HOLD, back.source());
        assertTrue(back.isKnown());
    }

    @Test
    public void helloDescribesGlasses() {
        BridgeMessage hello = BridgeMessage.hello("h1", 10L, "Balni 스마트링", 5, "1.4");
        assertEquals(SppProto.ROLE_GLASSES, hello.role());
        assertEquals("Balni 스마트링", hello.name());
        assertEquals(5, hello.appCode());
        assertEquals("1.4", hello.appVersion());
        BridgeMessage back = BridgeMessage.parse(hello.toLine());
        assertEquals("Balni 스마트링", back.name());
        assertEquals(5, back.appCode());
    }

    @Test
    public void welcomeDescribesPhone() {
        BridgeMessage welcome = BridgeMessage.welcome("h1", 11L, 1, "1.4");
        assertEquals(SppProto.T_WELCOME, welcome.type());
        assertEquals(SppProto.ROLE_PHONE, welcome.role());
        assertEquals("h1", welcome.id());
    }

    @Test
    public void callResultCarriesRouteAndFlag() {
        BridgeMessage ok = BridgeMessage.callResult("c1", 12L, PhoneCallRoute.DEEPLINK, "열림");
        assertTrue(ok.ok());
        assertEquals(PhoneCallRoute.DEEPLINK, ok.route());
        assertEquals("열림", ok.detail());

        BridgeMessage none = BridgeMessage.parse(
                BridgeMessage.callResult("c2", 13L, PhoneCallRoute.NONE, "없음").toLine());
        assertFalse(none.ok());
        assertEquals(PhoneCallRoute.NONE, none.route());
        assertEquals("c2", none.id());
    }

    @Test
    public void pongEchoesId() {
        BridgeMessage pong = BridgeMessage.parse(BridgeMessage.pong("ping7", 1L).toLine());
        assertEquals(SppProto.T_PONG, pong.type());
        assertEquals("ping7", pong.id());
    }

    @Test
    public void parseRejectsOtherProtocolVersion() {
        assertNull(BridgeMessage.parse("{\"v\":2,\"t\":\"pickle_call\",\"id\":\"a\",\"ts\":1}"));
        assertNull(BridgeMessage.parse("{\"t\":\"pickle_call\",\"id\":\"a\",\"ts\":1}"));
        assertNull(BridgeMessage.parse("{\"v\":\"1\",\"t\":\"pickle_call\",\"id\":\"a\",\"ts\":1}"));
    }

    @Test
    public void parseRejectsJunkAndMissingType() {
        assertNull(BridgeMessage.parse("hello"));
        assertNull(BridgeMessage.parse("{\"v\":1,\"id\":\"a\"}"));
        assertNull(BridgeMessage.parse(null));
        assertNull(BridgeMessage.parse("{\"v\":1,\"t\":\"\",\"id\":\"a\"}"));
    }

    @Test
    public void unknownTypeParsesButIsNotKnown() {
        BridgeMessage message = BridgeMessage.parse("{\"v\":1,\"t\":\"new_thing\",\"id\":\"a\",\"ts\":1}");
        assertNotNull(message);
        assertFalse(message.isKnown());
        assertTrue(BridgeMessage.parse("{\"v\":1,\"t\":\"ping\"}").isKnown());
    }

    @Test
    public void buildCannotOverwriteReservedKeys() {
        BridgeMessage message = BridgeMessage.build(SppProto.T_PING, "real", 9L,
                BridgeMessage.KEY_ID, "fake", BridgeMessage.KEY_TYPE, "pickle_call",
                BridgeMessage.KEY_VERSION, 99, BridgeMessage.KEY_TS, 123L);
        assertEquals(SppProto.T_PING, message.type());
        assertEquals("real", message.id());
        assertEquals(9L, message.ts());
        assertNotNull(BridgeMessage.parse(message.toLine()));
    }

    @Test
    public void newIdIsShortAndDifferent() {
        String first = BridgeMessage.newId();
        String second = BridgeMessage.newId();
        assertEquals(8, first.length());
        assertFalse(first.equals(second));
    }
}
