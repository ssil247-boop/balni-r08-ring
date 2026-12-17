package com.balni.r08ring;

import com.balni.r08ring.core.AccessibilityState;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 켜짐 판정 문자열(ENABLED_ACCESSIBILITY_SERVICES) — 예전 {@code contains()} 검사가 놓치던
 * 짧은 이름과, 앞부분만 같은 다른 패키지를 구분하는지 확인한다.
 */
public class AccessibilityStateTest {

    private static final String PKG = "com.balni.r08ring";
    private static final String CLS = "com.balni.r08ring.service.RingA11yService";

    @Test
    public void fullComponentNameIsFound() {
        assertTrue(AccessibilityState.isListed(PKG + "/" + CLS, PKG, CLS));
        assertTrue(AccessibilityState.isListed("com.other/x.Y:" + PKG + "/" + CLS, PKG, CLS));
    }

    @Test
    public void shortComponentNameIsFoundToo() {
        // 안드로이드 설정이 흔히 저장하는 형태 — 1.7 의 contains() 검사는 이걸 못 찾았다.
        assertTrue(AccessibilityState.isListed(PKG + "/.service.RingA11yService", PKG, CLS));
        assertTrue(AccessibilityState.isListed("a.b/c.D:" + PKG + "/.service.RingA11yService:z.z/z.Z",
                PKG, CLS));
    }

    @Test
    public void similarPackageOrClassIsNotMistaken() {
        assertFalse("앞부분만 같은 다른 패키지",
                AccessibilityState.isListed("com.balni.r08ring2/" + CLS, PKG, CLS));
        assertFalse("같은 패키지의 다른 서비스",
                AccessibilityState.isListed(PKG + "/" + PKG + ".service.Other", PKG, CLS));
        assertFalse(AccessibilityState.isListed(PKG + "/.service.RingA11yService2", PKG, CLS));
    }

    @Test
    public void nullEmptyAndBrokenEntriesAreSafe() {
        assertFalse(AccessibilityState.isListed(null, PKG, CLS));
        assertFalse(AccessibilityState.isListed("", PKG, CLS));
        assertFalse(AccessibilityState.isListed(":", PKG, CLS));
        assertFalse(AccessibilityState.isListed("no-slash-here", PKG, CLS));
        assertFalse(AccessibilityState.isListed(PKG + "/", PKG, CLS));
        assertFalse(AccessibilityState.isListed(null, null, null));
    }

    @Test
    public void whitespaceAndEmptyItemsAreTolerated() {
        assertTrue(AccessibilityState.isListed(" a.b/c.D : " + PKG + "/" + CLS + " : ", PKG, CLS));
        assertEquals(" a.b/c.D : " + PKG + "/" + CLS + " : ",
                AccessibilityState.append(" a.b/c.D : " + PKG + "/" + CLS + " : ", PKG, CLS));
    }

    @Test
    public void appendAddsOurServiceWithoutDuplicates() {
        assertEquals(PKG + "/" + CLS, AccessibilityState.append(null, PKG, CLS));
        assertEquals(PKG + "/" + CLS, AccessibilityState.append("", PKG, CLS));
        assertEquals(PKG + "/" + CLS, AccessibilityState.append("   ", PKG, CLS));
        assertEquals("a.b/c.D:" + PKG + "/" + CLS,
                AccessibilityState.append("a.b/c.D", PKG, CLS));
        // 끝 콜론·빈 항목은 정리하고 하나만 붙인다.
        assertEquals("a.b/c.D:" + PKG + "/" + CLS,
                AccessibilityState.append("a.b/c.D:", PKG, CLS));
        assertEquals("a.b/c.D:" + PKG + "/" + CLS,
                AccessibilityState.append(":a.b/c.D::", PKG, CLS));
        // 이미 있으면 원래 문자열 그대로 — 중복 항목을 만들지 않는다.
        String already = "a.b/c.D:" + PKG + "/.service.RingA11yService";
        assertEquals(already, AccessibilityState.append(already, PKG, CLS));
    }

    @Test
    public void componentIsPackageSlashClass() {
        assertEquals(PKG + "/" + CLS, AccessibilityState.component(PKG, CLS));
    }
}
