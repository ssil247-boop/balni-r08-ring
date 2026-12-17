package com.balni.r08ring.core;

import java.util.ArrayList;
import java.util.List;

/**
 * 부가기능 화면의 줄 목록. 스위치/선택/실행 세 가지 종류이고, 안드로이드 없이 그대로 테스트한다.
 */
public final class ExtraList {

    public static final String ID_MODE = "mode";
    public static final String ID_COMBO = "combo";
    public static final String ID_COMBO_UP = "combo.up";
    public static final String ID_COMBO_DOWN = "combo.down";
    public static final String ID_HOLD = "hold";
    public static final String ID_HOLD_ACTION = "hold.action";
    public static final String ID_GUARD_WAKE = "guard.wake";
    public static final String ID_GUARD_MEDIA = "guard.media";
    public static final String ID_STATUS_BATTERY = "status.battery";
    public static final String ID_HIDE_SCREEN = "hide.screen";
    public static final String ID_SOUND_FEEDBACK = "sound.feedback";
    public static final String ID_HEALTH_HEART = "health.heart";
    public static final String ID_HEALTH_SPO2 = "health.spo2";
    public static final String ID_HEALTH_TEMP = "health.temp";
    /** 1.9 — 접근성 자동 유지(Self-arm). 누르면 로컬 ADB 로 셸 워치독을 설치한다. */
    public static final String ID_SELF_ARM = "self.arm";
    /** 1.8 — 앱이 남긴 진단 로그를 안경에서 바로 본다(부가기능 맨 아래). */
    public static final String ID_DIAG = "diag.log";

    public enum Kind { SWITCH, CHOICE, ACTION }

    public static final class Row {
        public final String id;
        public final String label;
        public final String value;
        public final Kind kind;
        public final boolean enabled;

        Row(String id, String label, String value, Kind kind, boolean enabled) {
            this.id = id;
            this.label = label;
            this.value = value;
            this.kind = kind;
            this.enabled = enabled;
        }

        public boolean isSwitch() {
            return kind == Kind.SWITCH;
        }
    }

    private ExtraList() {
    }

    public static List<Row> rows(RingSettings settings) {
        List<Row> rows = new ArrayList<>();
        rows.add(new Row(ID_MODE, "반응 모드", settings.isFastMode() ? "빠른" : "안정", Kind.CHOICE, true));
        rows.add(new Row(ID_COMBO, "콤보 제스처", onOff(settings.isComboEnabled()), Kind.SWITCH, true));
        rows.add(new Row(ID_COMBO_UP, "1탭+위", shortCombo(settings.comboUp()), Kind.CHOICE, settings.isComboEnabled()));
        rows.add(new Row(ID_COMBO_DOWN, "1탭+아래", shortCombo(settings.comboDown()), Kind.CHOICE, settings.isComboEnabled()));
        rows.add(new Row(ID_HOLD, "길게 누르기", onOff(settings.isHoldEnabled()), Kind.SWITCH, true));
        rows.add(new Row(ID_HOLD_ACTION, "길게 누르면", shortHold(settings.holdAction()), Kind.CHOICE, settings.isHoldEnabled()));
        rows.add(new Row(ID_GUARD_WAKE, "화면 깨우기 보호", onOff(settings.isWakeGuard()), Kind.SWITCH, true));
        rows.add(new Row(ID_GUARD_MEDIA, "미디어 키 충돌 방지", onOff(settings.isMediaGuard()), Kind.SWITCH, true));
        rows.add(new Row(ID_STATUS_BATTERY, "반지 배터리 표시", onOff(settings.isBatteryInStatus()), Kind.SWITCH, true));
        rows.add(new Row(ID_HIDE_SCREEN, "화면 가리기", onOff(settings.isHideScreen()), Kind.SWITCH, true));
        // 맨 아래 스위치 묶음에 '터치 확인음' — 사용자 요청 "터치가 먹었는지 안경에서 소리나게".
        rows.add(new Row(ID_SOUND_FEEDBACK, "터치 확인음", onOff(settings.isSoundFeedback()), Kind.SWITCH, true));
        rows.add(new Row(ID_HEALTH_HEART, "심박수 재기", "측정", Kind.ACTION, true));
        rows.add(new Row(ID_HEALTH_SPO2, "산소포화도 재기", "측정", Kind.ACTION, true));
        rows.add(new Row(ID_HEALTH_TEMP, "체온 재기", "측정", Kind.ACTION, true));
        // 1.9 — 접근성 자동 유지(Self-arm): 셸 워치독을 설치해 앱을 나가도 1초 안에 다시 켜지게 한다.
        rows.add(new Row(ID_SELF_ARM, "접근성 자동 유지", "Self-arm", Kind.ACTION, true));
        // 맨 아래 실행 줄 — 앱 로그(접근성 연결·해제, 감시 시작, 태스크 닫힘, 마지막 반지 키).
        rows.add(new Row(ID_DIAG, "진단 로그 보기", "보기", Kind.ACTION, true));
        return rows;
    }

    public static boolean isDiag(String id) {
        return ID_DIAG.equals(id);
    }

    public static boolean isSelfArm(String id) {
        return ID_SELF_ARM.equals(id);
    }

    public static boolean isHealth(String id) {
        return ID_HEALTH_HEART.equals(id) || ID_HEALTH_SPO2.equals(id) || ID_HEALTH_TEMP.equals(id);
    }

    public static HealthMetric healthMetric(String id) {
        switch (id) {
            case ID_HEALTH_HEART:
                return HealthMetric.HEART_RATE;
            case ID_HEALTH_SPO2:
                return HealthMetric.SPO2;
            case ID_HEALTH_TEMP:
                return HealthMetric.TEMPERATURE;
            default:
                return null;
        }
    }

    /**
     * 스위치/선택 줄을 한 번 눌렀을 때의 상태 변경. 건강 측정(ACTION)은 여기서 처리하지 않는다.
     *
     * @return 상태가 바뀌었으면 true
     */
    public static boolean activate(RingSettings settings, String id) {
        switch (id) {
            case ID_MODE:
                settings.toggleFastMode();
                return true;
            case ID_COMBO:
                settings.toggleComboEnabled();
                return true;
            case ID_COMBO_UP:
                if (!settings.isComboEnabled()) {
                    return false;
                }
                settings.cycleComboUp();
                return true;
            case ID_COMBO_DOWN:
                if (!settings.isComboEnabled()) {
                    return false;
                }
                settings.cycleComboDown();
                return true;
            case ID_HOLD:
                settings.toggleHoldEnabled();
                return true;
            case ID_HOLD_ACTION:
                if (!settings.isHoldEnabled()) {
                    return false;
                }
                settings.cycleHoldAction();
                return true;
            case ID_GUARD_WAKE:
                settings.toggleWakeGuard();
                return true;
            case ID_GUARD_MEDIA:
                settings.toggleMediaGuard();
                return true;
            case ID_STATUS_BATTERY:
                settings.toggleBatteryInStatus();
                return true;
            case ID_HIDE_SCREEN:
                settings.toggleHideScreen();
                return true;
            case ID_SOUND_FEEDBACK:
                settings.toggleSoundFeedback();
                return true;
            default:
                return false;
        }
    }

    private static String onOff(boolean value) {
        return value ? "켜짐" : "꺼짐";
    }

    /** 부가기능 줄에 들어가는 짧은 표기(좁은 안경 화면에서 잘리지 않게). */
    public static String shortCombo(ComboAction action) {
        switch (action) {
            case VOLUME_UP:
                return "볼륨 ↑";
            case VOLUME_DOWN:
                return "볼륨 ↓";
            case BRIGHTNESS_UP:
                return "밝기 ↑";
            case BRIGHTNESS_DOWN:
                return "밝기 ↓";
            case NONE:
            default:
                return "없음";
        }
    }

    public static String shortHold(HoldAction action) {
        switch (action) {
            case PROMPT:
                return "AI";
            case HI_ROKID:
                return "하이로키드";
            case PICKLE_AI:
                return "피클";
            case HIDE_SCREEN:
                return "가리기";
            case PHOTO:
                return "사진";
            case NONE:
            default:
                return "없음";
        }
    }
}
