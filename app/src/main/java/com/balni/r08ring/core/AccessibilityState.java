package com.balni.r08ring.core;

/**
 * {@code Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES} 문자열을 읽고 쓰는 규칙.
 *
 * <p>이 값은 {@code 패키지/클래스} 를 콜론({@code :})으로 이어 붙인 목록이다. 클래스는
 * 완전한 이름({@code com.balni.r08ring/com.balni.r08ring.service.RingA11yService})으로도,
 * 안드로이드가 흔히 쓰는 짧은 이름({@code com.balni.r08ring/.service.RingA11yService})으로도
 * 들어온다. 예전 {@code contains()} 검사는 다른 패키지 이름이 앞부분만 같아도 맞다고 봤고
 * ({@code com.balni.r08ring2/...}), 짧은 이름은 아예 못 찾았다.</p>
 *
 * <p>안드로이드에 기대지 않는 순수 클래스라 단위 테스트로 그대로 확인한다.</p>
 */
public final class AccessibilityState {

    private AccessibilityState() {
    }

    /** {@code 패키지/클래스} 전체 이름. */
    public static String component(String pkg, String cls) {
        return pkg + "/" + cls;
    }

    /** 목록에 우리 서비스가 들어 있는지 — 짧은 이름·공백·빈 항목을 모두 견딘다. */
    public static boolean isListed(String enabledServices, String pkg, String cls) {
        if (enabledServices == null || pkg == null || cls == null) {
            return false;
        }
        for (String entry : enabledServices.split(":")) {
            if (matches(entry, pkg, cls)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 목록 끝에 우리 서비스를 더한다. 이미 있으면 <b>원래 문자열을 그대로</b> 돌려준다
     * (중복 항목을 만들지 않는다). 빈 항목·끝 콜론은 정리한다.
     */
    public static String append(String enabledServices, String pkg, String cls) {
        String mine = component(pkg, cls);
        if (enabledServices == null || enabledServices.trim().isEmpty()) {
            return mine;
        }
        if (isListed(enabledServices, pkg, cls)) {
            return enabledServices;
        }
        StringBuilder builder = new StringBuilder();
        for (String entry : enabledServices.split(":")) {
            String trimmed = entry.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append(':');
            }
            builder.append(trimmed);
        }
        if (builder.length() > 0) {
            builder.append(':');
        }
        return builder.append(mine).toString();
    }

    /** 한 항목이 우리 서비스인지. */
    private static boolean matches(String entry, String pkg, String cls) {
        if (entry == null) {
            return false;
        }
        String trimmed = entry.trim();
        int slash = trimmed.indexOf('/');
        if (slash <= 0 || slash == trimmed.length() - 1) {
            return false;
        }
        String entryPackage = trimmed.substring(0, slash);
        String entryClass = trimmed.substring(slash + 1);
        if (entryClass.startsWith(".")) {
            entryClass = entryPackage + entryClass;
        }
        return entryPackage.equals(pkg) && entryClass.equals(cls);
    }
}
