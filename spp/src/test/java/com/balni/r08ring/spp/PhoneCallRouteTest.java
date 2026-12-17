package com.balni.r08ring.spp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** 폰에서 피클을 무엇으로 열지 고르는 규칙. */
public class PhoneCallRouteTest {

    @Test
    public void deeplinkWinsOverLauncher() {
        assertEquals(PhoneCallRoute.DEEPLINK, PhoneCallRoute.decide(true, true));
        assertEquals(PhoneCallRoute.DEEPLINK, PhoneCallRoute.decide(true, false));
    }

    @Test
    public void fallsBackToLauncherThenNone() {
        assertEquals(PhoneCallRoute.LAUNCHER, PhoneCallRoute.decide(false, true));
        assertEquals(PhoneCallRoute.NONE, PhoneCallRoute.decide(false, false));
    }

    @Test
    public void wireNamesAreStable() {
        assertEquals("deeplink", PhoneCallRoute.DEEPLINK.wire);
        assertEquals("launcher", PhoneCallRoute.LAUNCHER.wire);
        assertEquals("notification", PhoneCallRoute.NOTIFICATION.wire);
        assertEquals("none", PhoneCallRoute.NONE.wire);
        assertTrue(PhoneCallRoute.DEEPLINK.opened);
        assertTrue(PhoneCallRoute.LAUNCHER.opened);
        assertFalse(PhoneCallRoute.NOTIFICATION.opened);
        assertFalse(PhoneCallRoute.NONE.opened);
    }

    @Test
    public void unknownWireNameBecomesNone() {
        assertEquals(PhoneCallRoute.NONE, PhoneCallRoute.fromWire(""));
        assertEquals(PhoneCallRoute.NONE, PhoneCallRoute.fromWire(null));
        assertEquals(PhoneCallRoute.NONE, PhoneCallRoute.fromWire("나중에생긴값"));
        assertEquals(PhoneCallRoute.LAUNCHER, PhoneCallRoute.fromWire("launcher"));
    }
}
