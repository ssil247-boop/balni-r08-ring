package com.balni.r08ring;

import com.balni.r08ring.core.GuardPolicy;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class GuardPolicyTest {

    @Test
    public void wakeGuardSwallowsFirstInputOnlyWhenScreenOff() {
        assertTrue(GuardPolicy.swallowForWake(false, true));
        assertFalse(GuardPolicy.swallowForWake(true, true));
        assertFalse(GuardPolicy.swallowForWake(false, false));
    }

    @Test
    public void mediaGuardClaimsKeysOnlyWhenEnabled() {
        assertTrue(GuardPolicy.shouldClaimMediaKeys(true));
        assertFalse(GuardPolicy.shouldClaimMediaKeys(false));
    }

    @Test
    public void fastModeDoublesStepsAfterThreeQuickSlides() {
        assertEquals(1, GuardPolicy.moveSteps(1, 500, true));
        assertEquals(1, GuardPolicy.moveSteps(2, 500, true));
        assertEquals(2, GuardPolicy.moveSteps(3, 500, true));
        assertEquals(1, GuardPolicy.moveSteps(3, 2000, true));
        assertEquals(1, GuardPolicy.moveSteps(5, 500, false));
    }
}
