package com.balni.r08ring.core;

/** 1탭 + 위/아래 스와이프(콤보)에 배정할 수 있는 동작. */
public enum ComboAction {
    VOLUME_UP("volume_up", "볼륨 올리기"),
    VOLUME_DOWN("volume_down", "볼륨 내리기"),
    BRIGHTNESS_UP("brightness_up", "밝기 올리기"),
    BRIGHTNESS_DOWN("brightness_down", "밝기 내리기"),
    NONE("none", "사용 안 함");

    public final String id;
    public final String label;

    ComboAction(String id, String label) {
        this.id = id;
        this.label = label;
    }

    public static ComboAction fromId(String id, ComboAction fallback) {
        if (id != null) {
            for (ComboAction action : values()) {
                if (action.id.equals(id)) {
                    return action;
                }
            }
        }
        return fallback;
    }

    public static String[] labels() {
        ComboAction[] values = values();
        String[] out = new String[values.length];
        for (int i = 0; i < values.length; i++) {
            out[i] = values[i].label;
        }
        return out;
    }
}
