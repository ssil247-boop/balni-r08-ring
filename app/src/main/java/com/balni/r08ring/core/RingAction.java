package com.balni.r08ring.core;

/** 1~4터치에 배정할 수 있는 동작. */
public enum RingAction {
    SELECT("select", "선택 (확인)"),
    BACK("back", "뒤로가기"),
    PHOTO("photo", "사진 찍기"),
    VIDEO("video", "동영상 찍기"),
    AUDIO("audio", "녹음하기"),
    PROMPT("prompt", "프롬프트 (Rokid AI)"),
    /** 로키드 안경의 기본 어시스턴트 '하이 로키드'를 연다. */
    HI_ROKID("hi_rokid", "하이로키드 (Hi Rokid)"),
    /** 하이 로키드 대신 피클을 불러 말로 묻는다(pickle://call). */
    PICKLE_AI("pickle_ai", "피클 (음성 질문)"),
    AI_PIN("ai_pin", "대화 요약 / 고정"),
    LAUNCH_APP("launch_app", "앱 실행"),
    NONE("none", "사용 안 함");

    public final String id;
    public final String label;

    RingAction(String id, String label) {
        this.id = id;
        this.label = label;
    }

    public static RingAction fromId(String id, RingAction fallback) {
        if (id != null) {
            for (RingAction action : values()) {
                if (action.id.equals(id)) {
                    return action;
                }
            }
        }
        return fallback;
    }

    public static String[] labels() {
        RingAction[] values = values();
        String[] out = new String[values.length];
        for (int i = 0; i < values.length; i++) {
            out[i] = values[i].label;
        }
        return out;
    }
}
