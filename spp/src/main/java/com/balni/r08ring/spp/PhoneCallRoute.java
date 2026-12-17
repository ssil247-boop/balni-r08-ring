package com.balni.r08ring.spp;

/**
 * 폰 브릿지가 피클을 실제로 어떻게 열었는지.
 *
 * <p>{@code pickle://call} 딥링크를 받는 앱이 있으면 그걸로 바로 열고, 없으면 이름에
 * {@code pickle} 이 들어간 앱의 런처를 연다. 둘 다 없으면 null — 안경에는 "피클 앱 없음"으로
 * 알린다. 백그라운드에서 화면 열기가 막힌 기기에서는 알림으로 안내한다(사용자가 한 번 누르면 열림).</p>
 */
public enum PhoneCallRoute {

    /** 딥링크로 피클 통화(음성 질문) 화면이 열렸다. */
    DEEPLINK("deeplink", true),
    /** 딥링크가 없어 피클 앱의 첫 화면(런처)을 열었다. */
    LAUNCHER("launcher", true),
    /** 백그라운드 화면 열기가 막혀 알림으로 안내했다(누르면 열림). */
    NOTIFICATION("notification", false),
    /** 폰에 피클 앱이 없어 아무것도 열지 못했다. */
    NONE("none", false);

    public final String wire;
    public final boolean opened;

    PhoneCallRoute(String wire, boolean opened) {
        this.wire = wire;
        this.opened = opened;
    }

    /** 안경이 보내 준 이름 → 라우트. 모르는 값은 {@link #NONE}. */
    public static PhoneCallRoute fromWire(String wire) {
        if (wire != null) {
            for (PhoneCallRoute route : values()) {
                if (route.wire.equals(wire)) {
                    return route;
                }
            }
        }
        return NONE;
    }

    /**
     * 무엇으로 열지 고른다.
     *
     * @param deeplinkResolvable {@code pickle://call} 을 받는 앱이 있는지
     * @param pickleInstalled    이름에 pickle 이 들어간 앱(런처 있음)이 있는지
     */
    public static PhoneCallRoute decide(boolean deeplinkResolvable, boolean pickleInstalled) {
        if (deeplinkResolvable) {
            return DEEPLINK;
        }
        if (pickleInstalled) {
            return LAUNCHER;
        }
        return NONE;
    }
}
