package com.balni.r08ring;

import com.balni.r08ring.core.BatteryText;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** 반지 배터리 표기 — 안경 상단·폰 알림·부가기능이 같은 말을 하도록 한 곳에서 만든다. */
public class BatteryTextTest {

    @Test
    public void unknownBatteryKeepsItsPlace() {
        assertEquals("반지 --%", BatteryText.label(-1, false));
        assertEquals("반지 --%", BatteryText.label(-1, true));
    }

    @Test
    public void percentAndChargingAreReadable() {
        assertEquals("반지 82%", BatteryText.label(82, false));
        assertEquals("충전 82%", BatteryText.label(82, true));
        assertEquals("반지 0%", BatteryText.label(0, false));
        assertEquals("반지 100%", BatteryText.label(100, false));
        assertEquals("반지 --%", BatteryText.label(101, false));
    }

    @Test
    public void notificationSuffixNeverDisappears() {
        assertEquals(" · 반지 82%", BatteryText.suffix(82, false));
        assertEquals(" · 충전 82%", BatteryText.suffix(82, true));
        assertEquals(" · 반지 --%", BatteryText.suffix(-1, false));
        assertTrue(("반지 입력 대기 중" + BatteryText.suffix(-1, false)).contains("반지 --%"));
    }
}
