package com.balni.r08ring;

import com.balni.r08ring.core.HealthMetric;
import com.balni.r08ring.core.RingProtocol;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RingProtocolTest {

    @Test
    public void stableModePacketMatchesReferenceLayout() {
        byte[] packet = RingProtocol.touchConfig(RingProtocol.APP_TYPE_STABLE, 0);
        assertEquals(16, packet.length);
        assertEquals(0x3B, packet[0] & 0xFF);
        assertEquals(0x02, packet[1] & 0xFF);
        assertEquals(0x00, packet[2] & 0xFF);
        assertEquals(0x01, packet[3] & 0xFF);
        assertEquals(0x00, packet[4] & 0xFF);
        assertTrue(RingProtocol.isValid(packet));
        assertEquals("3B 02 00 01 00 00 00 00 00 00 00 00 00 00 00 3E", RingProtocol.hex(packet));
    }

    @Test
    public void touchOffAndWakeAreDistinct() {
        byte[] off = RingProtocol.touchOff();
        byte[] wake = RingProtocol.touchWake(RingProtocol.APP_TYPE_STABLE);
        assertEquals(0x01, off[2] & 0xFF);
        assertEquals(0x02, wake[2] & 0xFF);
        assertEquals(0x01, wake[4] & 0xFF);
        assertTrue(RingProtocol.isValid(off));
        assertTrue(RingProtocol.isValid(wake));
    }

    @Test
    public void checksumRejectsCorruptedPacket() {
        byte[] packet = RingProtocol.readBattery();
        assertTrue(RingProtocol.isValid(packet));
        packet[1] = 0x55;
        assertFalse(RingProtocol.isValid(packet));
        assertEquals(-1, RingProtocol.batteryPercent(packet));
    }

    @Test
    public void batteryResponseParses() {
        byte[] response = RingProtocol.frame(RingProtocol.OP_BATTERY, 82, 1);
        assertEquals(82, RingProtocol.batteryPercent(response));
        assertTrue(RingProtocol.batteryCharging(response));

        byte[] full = RingProtocol.frame(RingProtocol.OP_BATTERY, 100, 0);
        assertEquals(100, RingProtocol.batteryPercent(full));
        assertFalse(RingProtocol.batteryCharging(full));

        byte[] invalid = RingProtocol.frame(RingProtocol.OP_BATTERY, 200, 0);
        assertEquals(-1, RingProtocol.batteryPercent(invalid));

        // 같은 opcode 라도 터치 설정 프레임은 배터리 응답이 아니다.
        assertEquals(-1, RingProtocol.batteryPercent(RingProtocol.touchConfig(1, 0)));
    }

    @Test
    public void healthFramesUseVerifiedTypeAndSub() {
        byte[] start = RingProtocol.measureStart(HealthMetric.HEART_RATE.manualType,
                HealthMetric.HEART_RATE.manualSub);
        assertEquals(0x69, start[0] & 0xFF);
        assertEquals(0x01, start[1] & 0xFF);
        assertEquals(0x00, start[2] & 0xFF);
        assertTrue(RingProtocol.isValid(start));

        byte[] spo2 = RingProtocol.measureStart(HealthMetric.SPO2.manualType, HealthMetric.SPO2.manualSub);
        assertEquals(0x03, spo2[1] & 0xFF);
        assertEquals(0x25, spo2[2] & 0xFF);

        byte[] stop = RingProtocol.measureStop(HealthMetric.TEMPERATURE.manualType, 12);
        assertEquals(0x6A, stop[0] & 0xFF);
        assertEquals(0x0B, stop[1] & 0xFF);
        assertEquals(12, stop[2] & 0xFF);
        assertTrue(RingProtocol.isValid(stop));
    }

    @Test
    public void temperatureRawIsTenthsOfDegreeAboveTwenty() {
        assertEquals("36.5°C", HealthMetric.TEMPERATURE.format(165));
        assertEquals("72회/분", HealthMetric.HEART_RATE.format(72));
        assertEquals("98%", HealthMetric.SPO2.format(98));
        assertTrue(HealthMetric.HEART_RATE.isValidRaw(72));
        assertFalse(HealthMetric.HEART_RATE.isValidRaw(0));
        assertFalse(HealthMetric.SPO2.isValidRaw(120));
    }
}
