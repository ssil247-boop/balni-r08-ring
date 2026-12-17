package com.balni.r08ring.core;

/** 화면 한 장에 필요한 값 묶음. Activity 가 채우고 HudLayout 이 읽기만 한다. */
public final class HudModel {

    public enum Screen { MAIN, OPTIONS, APPS, EXTRAS, DIAG, GUIDE }

    public enum Link { DISCONNECTED, SCANNING, CONNECTING, CONNECTED, ERROR }

    public Screen screen = Screen.MAIN;
    public Link link = Link.DISCONNECTED;
    public int battery = -1;
    public boolean charging;
    /** 상태줄 아래에 한 줄로 보여 줄 안내/진행 문구. 비어 있으면 기본 힌트. */
    public String message = "";
    /** 연결 오류 등 상태의 자세한 사유. ERROR 일 때 한 줄 안내 자리에 그대로 보여 준다. */
    public String linkDetail = "";
    /** 한 줄 안내를 누르면 실행할 동작(없으면 null). */
    public String messageAction;
    /** 접근성이 꺼져 있을 때 연결 버튼 아래에 '접근성 켜기' 버튼을 띄운다. */
    public boolean accessibilityPrompt;
    public RingSettings settings = RingSettings.defaults();
    public String[] slotLabels = {"선택 (확인)", "뒤로가기", "프롬프트 (Rokid AI)", "사진 찍기"};
    public String title = "";
    public String[] listLabels = new String[0];
    /** 목록 오른쪽에 붙일 값(없으면 null) */
    public String[] listValues;
    /** 흐리게 표시할 줄(조건이 꺼져 있는 선택 항목) */
    public boolean[] listDisabled;
    public int selectedIndex = -1;
    public int scrollTop = 0;
    public String focusAction = "connect";
    public String[] guideLines = new String[0];
    public String guideLabel = "설정 열기";

    public static String linkLabel(Link link) {
        switch (link) {
            case SCANNING:
                return "반지 찾는 중…";
            case CONNECTING:
                return "연결 중…";
            case CONNECTED:
                return "연결됨";
            case ERROR:
                return "연결 오류";
            case DISCONNECTED:
            default:
                return "연결 안 됨";
        }
    }
}
