package com.balni.r08ring;

import com.balni.r08ring.ble.RingMatcher;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 반지 이름·서비스 UUID 판별(오탐 방지 포함) 단위 테스트. */
public class RingMatcherTest {

    @Test
    public void r08AndCompatNamesAreRecognized() {
        String[] names = {
                "R08", "R08_1A2B", "R08-1234", "r08", "SR08", "SR08_ABCD",
                "QRing", "Q-Ring 2", "Colmi R02", "COLMI", "Smart Ring", "SMARTRING",
                "Ring_AB12", "MyRing",
        };
        for (String name : names) {
            assertTrue("반지로 잡아야 함: " + name, RingMatcher.looksLikeRingName(name));
        }
    }

    @Test
    public void strongNamesRankHigherThanGenericRingNames() {
        assertEquals(RingMatcher.RANK_STRONG, RingMatcher.rank("R08"));
        assertEquals(RingMatcher.RANK_STRONG, RingMatcher.rank("QRing"));
        assertEquals(RingMatcher.RANK_STRONG, RingMatcher.rank("Colmi R02"));
        assertEquals(RingMatcher.RANK_STRONG, RingMatcher.rank("SR08"));
        assertEquals(RingMatcher.RANK_WEAK, RingMatcher.rank("Ring_AB12"));
        assertEquals(RingMatcher.RANK_NONE, RingMatcher.rank("Rokid Glasses"));
    }

    @Test
    public void nonRingNamesAreRejected() {
        String[] names = {
                null, "", "   ", "Rokid Glasses", "Rokid", "Galaxy Buds2", "MI Smart Band 7",
                "SPRINGFIELD SPEAKER", "Earring", "Keyring", "HEARING AID", "String Lights",
                "Ceiling Lamp", "Pairing Station", "RINGKE case", "AirPods Pro",
        };
        for (String name : names) {
            assertFalse("반지가 아님: " + name, RingMatcher.looksLikeRingName(name));
        }
    }

    @Test
    public void controlServiceUuidAloneIsEnough() {
        List<UUID> uuids = Collections.singletonList(RingMatcher.CONTROL_SERVICE);
        assertTrue(RingMatcher.advertisesControlService(uuids));
        assertTrue(RingMatcher.isRing(true, null));
        assertTrue(RingMatcher.isRing(true, "Unknown Device"));
        assertFalse(RingMatcher.isRing(
                false, "Unknown Device"));
    }

    @Test
    public void otherServiceUuidsAreIgnored() {
        List<UUID> uuids = Arrays.asList(
                UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb"),
                UUID.fromString("0000fe59-0000-1000-8000-00805f9b34fb"));
        assertFalse(RingMatcher.advertisesControlService(uuids));
        assertFalse(RingMatcher.advertisesControlService(Collections.emptyList()));
        assertFalse(RingMatcher.advertisesControlService(null));
    }

    @Test
    public void uppercaseLowercaseAndSeparatorsDoNotMatter() {
        assertTrue(RingMatcher.looksLikeRingName("qr-ing"));
        assertTrue(RingMatcher.looksLikeRingName("colmi_r02"));
        assertTrue(RingMatcher.looksLikeRingName("R 0 8"));
        assertEquals(RingMatcher.rank("r08"), RingMatcher.RANK_STRONG);
    }

    @Test
    public void connectedRingNameMatchesItsKeyboardDevice() {
        // BLE 이름과 HID 입력 장치 이름이 조금 달라도 같은 반지로 본다.
        assertTrue(RingMatcher.sameName("R08-1234", "R08 Keyboard"));
        assertTrue(RingMatcher.sameName("R08_1A2B", "r08"));
        assertTrue(RingMatcher.sameName("QRing 2", "QRing Keyboard"));
        assertFalse(RingMatcher.sameName("R08", "Rokid Glasses Keyboard"));
        assertFalse(RingMatcher.sameName(null, "R08"));
        assertFalse(RingMatcher.sameName("", "R08"));
        // 쓸모없이 짧은 이름으로는 아무거나 맞추지 않는다.
        assertFalse(RingMatcher.sameName("R8", "R08 Keyboard"));
    }

    // ------------------------------------------------ 반지 입력 수락 규칙(1.5)

    @Test
    public void ringNameIsAlwaysAcceptedEvenWhenNotConnected() {
        assertTrue(RingMatcher.isAcceptableRingInput("R08", false, false, false));
        assertTrue(RingMatcher.isAcceptableRingInput("QRing Keyboard", false, true, false));
        assertTrue(RingMatcher.isAcceptableRingInput("Colmi R02", false, false, true));
    }

    @Test
    public void hidKeyboardThatCarriesTheRingNameIsAccepted() {
        assertTrue(RingMatcher.isAcceptableRingInput("R08 Keyboard", "R08-1234", false, true, true));
        assertTrue(RingMatcher.isAcceptableRingInput("SR08 Keyboard", "SR08_AB12", false, false, false));
        assertFalse(RingMatcher.isAcceptableRingInput("Rokid Glasses Keyboard", "R08-1234",
                false, false, true));
    }

    @Test
    public void externalOrVirtualDeviceKeysAreAcceptedWhileRingIsConnected() {
        // 반지가 BLE 로 붙어 있는 동안에는 이름을 몰라도(가상 HID·AVRCP) 반지 입력으로 본다.
        assertTrue(RingMatcher.isAcceptableRingInput("Virtual", true, false, true));
        assertTrue(RingMatcher.isAcceptableRingInput(null, true, false, true));
        assertTrue(RingMatcher.isAcceptableRingInput("AVRCP", true, true, true));
        // 미디어 키는 출처를 몰라도 반지가 붙어 있으면 반지 것이다.
        assertTrue(RingMatcher.isAcceptableRingInput("Unknown Device", false, true, true));
    }

    @Test
    public void unrelatedDevicesAreRejectedWhenRingIsNotConnected() {
        assertFalse(RingMatcher.isAcceptableRingInput("Rokid Glasses", false, true, false));
        assertFalse(RingMatcher.isAcceptableRingInput(null, true, false, false));
        assertFalse(RingMatcher.isAcceptableRingInput("Galaxy Buds2", true, true, false));
        // 반지가 붙어 있어도 외부 장치도 미디어 키도 아니면 받지 않는다.
        assertFalse(RingMatcher.isAcceptableRingInput("Rokid Glasses", false, false, true));
    }

    @Test
    public void oldBehaviourWouldHaveDroppedTheseKeys() {
        // 1.4 까지는 이름에 R08/SR08/QRING/COLMI 가 없으면 전부 버렸다.
        String[] names = {"Virtual", null, "AVRCP", "Bluetooth Keyboard"};
        for (String name : names) {
            assertTrue(String.valueOf(name) + " 는 1.5 에서 받아야 함",
                    RingMatcher.isAcceptableRingInput(name, true, true, true));
        }
    }
}
