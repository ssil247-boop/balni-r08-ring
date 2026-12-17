package com.balni.r08ring.core;

/** 길게 누르기(홀드)에 배정할 수 있는 동작. Even Realities R1 식 홀드 제스처를 참고했다. */
public enum HoldAction {
    PROMPT("prompt", "프롬프트 (Rokid AI)"),
    HIDE_SCREEN("hide", "화면 가리기 (방해금지)"),
    PHOTO("photo", "사진 찍기"),
    NONE("none", "사용 안 함");

    public final String id;
    public final String label;

    HoldAction(String id, String label) {
        this.id = id;
        this.label = label;
    }

    public static HoldAction fromId(String id, HoldAction fallback) {
        if (id != null) {
            for (HoldAction action : values()) {
                if (action.id.equals(id)) {
                    return action;
                }
            }
        }
        return fallback;
    }

    public static String[] labels() {
        HoldAction[] values = values();
        String[] out = new String[values.length];
        for (int i = 0; i < values.length; i++) {
            out[i] = values[i].label;
        }
        return out;
    }
}
