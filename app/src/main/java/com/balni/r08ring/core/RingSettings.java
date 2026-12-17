package com.balni.r08ring.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 앱 설정 전체. 안드로이드에 의존하지 않는 순수 모델이라 저장/복원과 스위치 전환을 그대로 테스트한다.
 */
public final class RingSettings {

    public static final String KEY_ALWAYS_ACTIVE = "always_active";
    public static final String KEY_FAST_MODE = "fast_mode";
    public static final String KEY_COMBO_ENABLED = "combo_enabled";
    public static final String KEY_COMBO_UP = "combo_up";
    public static final String KEY_COMBO_DOWN = "combo_down";
    public static final String KEY_HOLD_ENABLED = "hold_enabled";
    public static final String KEY_HOLD_ACTION = "hold_action";
    public static final String KEY_GUARD_WAKE = "guard_wake";
    public static final String KEY_GUARD_MEDIA = "guard_media";
    public static final String KEY_STATUS_BATTERY = "status_battery";
    public static final String KEY_HIDE_SCREEN = "hide_screen";
    public static final String KEY_SOUND_FEEDBACK = "sound_feedback";

    private static final String PREFIX_ACTION = "slot_action_";
    private static final String PREFIX_PACKAGE = "slot_package_";

    /** 상시 작동(true) / 절전 모드(false) */
    private boolean alwaysActive = true;
    /** 안정 모드(false) / 빠른 모드(true) */
    private boolean fastMode = false;
    private boolean comboEnabled = false;
    private ComboAction comboUp = ComboAction.VOLUME_UP;
    private ComboAction comboDown = ComboAction.VOLUME_DOWN;
    private boolean holdEnabled = true;
    private HoldAction holdAction = HoldAction.HIDE_SCREEN;
    private boolean wakeGuard = true;
    private boolean mediaGuard = true;
    private boolean batteryInStatus = true;
    private boolean hideScreen = false;
    /** 터치 확인음 — 반지 터치가 먹었는지 안경 스피커로 알려 준다(기본 켜짐). */
    private boolean soundFeedback = true;

    private final RingAction[] slotActions = {
            RingAction.SELECT, RingAction.BACK, RingAction.PROMPT, RingAction.PHOTO
    };
    private final String[] slotPackages = new String[TapCore.MAX_TAPS];

    public static RingSettings defaults() {
        return new RingSettings();
    }

    // ---- 반지 입력 ----

    /** 절전 모드면 반지 입력을 받지 않는다. */
    public boolean inputEnabled() {
        return alwaysActive;
    }

    public RingAction actionFor(int tapCount) {
        int index = clampSlot(tapCount);
        return slotActions[index];
    }

    public String packageFor(int tapCount) {
        return slotPackages[clampSlot(tapCount)];
    }

    public void setAction(int tapCount, RingAction action) {
        slotActions[clampSlot(tapCount)] = action == null ? RingAction.NONE : action;
    }

    public void setPackage(int tapCount, String packageName) {
        slotPackages[clampSlot(tapCount)] = packageName;
    }

    /** 그 터치에 실제로 실행할 패키지(앱 실행일 때만). */
    public String launchPackageFor(int tapCount) {
        int index = clampSlot(tapCount);
        return slotActions[index] == RingAction.LAUNCH_APP ? slotPackages[index] : null;
    }

    /** 화면에 보여 줄 4개 슬롯 요약. 앱 실행은 앱 이름을 넣는다. */
    public String[] slotLabels(Map<String, String> packageLabels) {
        String[] out = new String[TapCore.MAX_TAPS];
        for (int i = 0; i < TapCore.MAX_TAPS; i++) {
            RingAction action = slotActions[i];
            if (action == RingAction.LAUNCH_APP) {
                String label = slotPackages[i] == null ? null : packageLabels.get(slotPackages[i]);
                out[i] = label == null ? action.label : label;
            } else {
                out[i] = action.label;
            }
        }
        return out;
    }

    // ---- 부가기능 스위치 ----

    public boolean isAlwaysActive() {
        return alwaysActive;
    }

    /** 스마트링 작동 스위치: 상시 ↔ 절전. */
    public boolean toggleAlwaysActive() {
        alwaysActive = !alwaysActive;
        return alwaysActive;
    }

    public void setAlwaysActive(boolean value) {
        alwaysActive = value;
    }

    public boolean isFastMode() {
        return fastMode;
    }

    public boolean toggleFastMode() {
        fastMode = !fastMode;
        return fastMode;
    }

    public boolean isComboEnabled() {
        return comboEnabled;
    }

    public boolean toggleComboEnabled() {
        comboEnabled = !comboEnabled;
        return comboEnabled;
    }

    public ComboAction comboUp() {
        return comboUp;
    }

    public ComboAction comboDown() {
        return comboDown;
    }

    public void cycleComboUp() {
        comboUp = next(ComboAction.values(), comboUp);
    }

    public void cycleComboDown() {
        comboDown = next(ComboAction.values(), comboDown);
    }

    public boolean isHoldEnabled() {
        return holdEnabled;
    }

    public boolean toggleHoldEnabled() {
        holdEnabled = !holdEnabled;
        return holdEnabled;
    }

    public HoldAction holdAction() {
        return holdAction;
    }

    public void cycleHoldAction() {
        holdAction = next(HoldAction.values(), holdAction);
    }

    public boolean isWakeGuard() {
        return wakeGuard;
    }

    public boolean toggleWakeGuard() {
        wakeGuard = !wakeGuard;
        return wakeGuard;
    }

    public boolean isMediaGuard() {
        return mediaGuard;
    }

    public boolean toggleMediaGuard() {
        mediaGuard = !mediaGuard;
        return mediaGuard;
    }

    public boolean isBatteryInStatus() {
        return batteryInStatus;
    }

    public boolean toggleBatteryInStatus() {
        batteryInStatus = !batteryInStatus;
        return batteryInStatus;
    }

    public void setBatteryInStatus(boolean value) {
        batteryInStatus = value;
    }

    /** 화면 가리기(방해금지) 상태. */
    public boolean isHideScreen() {
        return hideScreen;
    }

    public boolean toggleHideScreen() {
        hideScreen = !hideScreen;
        return hideScreen;
    }

    public void setHideScreen(boolean value) {
        hideScreen = value;
    }

    /** 터치 확인음(안경 스피커). 켜면 탭·스와이프·확정마다 짧은 소리가 난다. */
    public boolean isSoundFeedback() {
        return soundFeedback;
    }

    public boolean toggleSoundFeedback() {
        soundFeedback = !soundFeedback;
        return soundFeedback;
    }

    public void setSoundFeedback(boolean value) {
        soundFeedback = value;
    }

    // ---- 저장/복원 ----

    public Map<String, String> toMap() {
        Map<String, String> out = new LinkedHashMap<>();
        out.put(KEY_ALWAYS_ACTIVE, Boolean.toString(alwaysActive));
        out.put(KEY_FAST_MODE, Boolean.toString(fastMode));
        out.put(KEY_COMBO_ENABLED, Boolean.toString(comboEnabled));
        out.put(KEY_COMBO_UP, comboUp.id);
        out.put(KEY_COMBO_DOWN, comboDown.id);
        out.put(KEY_HOLD_ENABLED, Boolean.toString(holdEnabled));
        out.put(KEY_HOLD_ACTION, holdAction.id);
        out.put(KEY_GUARD_WAKE, Boolean.toString(wakeGuard));
        out.put(KEY_GUARD_MEDIA, Boolean.toString(mediaGuard));
        out.put(KEY_STATUS_BATTERY, Boolean.toString(batteryInStatus));
        out.put(KEY_HIDE_SCREEN, Boolean.toString(hideScreen));
        out.put(KEY_SOUND_FEEDBACK, Boolean.toString(soundFeedback));
        for (int i = 0; i < slotActions.length; i++) {
            out.put(PREFIX_ACTION + (i + 1), slotActions[i].id);
            if (slotPackages[i] != null) {
                out.put(PREFIX_PACKAGE + (i + 1), slotPackages[i]);
            }
        }
        return out;
    }

    public static RingSettings fromMap(Map<String, String> in) {
        RingSettings settings = new RingSettings();
        if (in == null) {
            return settings;
        }
        settings.alwaysActive = bool(in, KEY_ALWAYS_ACTIVE, true);
        settings.fastMode = bool(in, KEY_FAST_MODE, false);
        settings.comboEnabled = bool(in, KEY_COMBO_ENABLED, false);
        settings.comboUp = ComboAction.fromId(in.get(KEY_COMBO_UP), ComboAction.VOLUME_UP);
        settings.comboDown = ComboAction.fromId(in.get(KEY_COMBO_DOWN), ComboAction.VOLUME_DOWN);
        settings.holdEnabled = bool(in, KEY_HOLD_ENABLED, true);
        settings.holdAction = HoldAction.fromId(in.get(KEY_HOLD_ACTION), HoldAction.HIDE_SCREEN);
        settings.wakeGuard = bool(in, KEY_GUARD_WAKE, true);
        settings.mediaGuard = bool(in, KEY_GUARD_MEDIA, true);
        settings.batteryInStatus = bool(in, KEY_STATUS_BATTERY, true);
        settings.hideScreen = bool(in, KEY_HIDE_SCREEN, false);
        settings.soundFeedback = bool(in, KEY_SOUND_FEEDBACK, true);
        for (int i = 0; i < settings.slotActions.length; i++) {
            settings.slotActions[i] = RingAction.fromId(in.get(PREFIX_ACTION + (i + 1)),
                    RingSettings.defaults().slotActions[i]);
            settings.slotPackages[i] = in.get(PREFIX_PACKAGE + (i + 1));
        }
        return settings;
    }

    private static boolean bool(Map<String, String> in, String key, boolean fallback) {
        String value = in.get(key);
        return value == null ? fallback : Boolean.parseBoolean(value);
    }

    private static int clampSlot(int tapCount) {
        return Math.max(1, Math.min(TapCore.MAX_TAPS, tapCount)) - 1;
    }

    private static <T> T next(T[] values, T current) {
        int index = 0;
        for (int i = 0; i < values.length; i++) {
            if (values[i] == current) {
                index = i;
                break;
            }
        }
        return values[(index + 1) % values.length];
    }

    public List<String> describeSlots() {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < slotActions.length; i++) {
            out.add((i + 1) + "터치 " + slotActions[i].label);
        }
        return out;
    }
}
