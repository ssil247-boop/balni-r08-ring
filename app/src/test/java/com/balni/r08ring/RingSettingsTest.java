package com.balni.r08ring;

import com.balni.r08ring.core.ComboAction;
import com.balni.r08ring.core.ExtraList;
import com.balni.r08ring.core.HealthMetric;
import com.balni.r08ring.core.HoldAction;
import com.balni.r08ring.core.RingAction;
import com.balni.r08ring.core.RingSettings;

import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class RingSettingsTest {

    @Test
    public void defaultsMatchTheGuide() {
        RingSettings s = RingSettings.defaults();
        assertEquals(RingAction.SELECT, s.actionFor(1));
        assertEquals(RingAction.BACK, s.actionFor(2));
        assertEquals(RingAction.PROMPT, s.actionFor(3));
        assertEquals(RingAction.PHOTO, s.actionFor(4));
        assertTrue(s.inputEnabled());
        assertTrue(s.isWakeGuard());
        assertTrue(s.isMediaGuard());
        assertTrue(s.isBatteryInStatus());
        assertTrue(s.isHoldEnabled());
        assertFalse(s.isComboEnabled());
        assertFalse(s.isFastMode());
        assertFalse(s.isHideScreen());
    }

    @Test
    public void sleepSwitchStopsAndRestartsInput() {
        RingSettings s = RingSettings.defaults();
        assertFalse(s.toggleAlwaysActive());
        assertFalse(s.inputEnabled());
        assertTrue(s.toggleAlwaysActive());
        assertTrue(s.inputEnabled());
    }

    @Test
    public void saveAndRestoreKeepsEverySwitch() {
        RingSettings s = RingSettings.defaults();
        s.setAlwaysActive(false);
        s.toggleFastMode();
        s.toggleComboEnabled();
        s.cycleComboUp();
        s.cycleComboDown();
        s.toggleHoldEnabled();
        s.cycleHoldAction();
        s.toggleWakeGuard();
        s.toggleMediaGuard();
        s.toggleBatteryInStatus();
        s.toggleHideScreen();
        s.setAction(1, RingAction.LAUNCH_APP);
        s.setPackage(1, "com.rokid.os.sprite.launcher");
        s.setAction(3, RingAction.AI_PIN);

        Map<String, String> saved = s.toMap();
        RingSettings restored = RingSettings.fromMap(new HashMap<>(saved));

        assertEquals(saved, restored.toMap());
        assertFalse(restored.inputEnabled());
        assertTrue(restored.isFastMode());
        assertTrue(restored.isComboEnabled());
        assertEquals(s.comboUp(), restored.comboUp());
        assertEquals(s.comboDown(), restored.comboDown());
        assertFalse(restored.isHoldEnabled());
        assertEquals(s.holdAction(), restored.holdAction());
        assertFalse(restored.isWakeGuard());
        assertFalse(restored.isMediaGuard());
        assertFalse(restored.isBatteryInStatus());
        assertTrue(restored.isHideScreen());
        assertEquals(RingAction.LAUNCH_APP, restored.actionFor(1));
        assertEquals("com.rokid.os.sprite.launcher", restored.launchPackageFor(1));
        assertEquals(RingAction.AI_PIN, restored.actionFor(3));
    }

    @Test
    public void launchPackageOnlyForLaunchAction() {
        RingSettings s = RingSettings.defaults();
        s.setPackage(2, "com.example.app");
        assertNull(s.launchPackageFor(2));
        s.setAction(2, RingAction.LAUNCH_APP);
        assertEquals("com.example.app", s.launchPackageFor(2));
    }

    @Test
    public void slotLabelsShowAppName() {
        RingSettings s = RingSettings.defaults();
        s.setAction(4, RingAction.LAUNCH_APP);
        s.setPackage(4, "com.rokid.os.sprite.launcher");
        Map<String, String> labels = new HashMap<>();
        labels.put("com.rokid.os.sprite.launcher", "로키드 실행기");
        String[] slots = s.slotLabels(labels);
        assertEquals("선택 (확인)", slots[0]);
        assertEquals("로키드 실행기", slots[3]);
    }

    @Test
    public void unknownIdsFallBackToDefaults() {
        Map<String, String> broken = new HashMap<>();
        broken.put(RingSettings.KEY_COMBO_UP, "??");
        broken.put("slot_action_1", "??");
        RingSettings s = RingSettings.fromMap(broken);
        assertEquals(ComboAction.VOLUME_UP, s.comboUp());
        assertEquals(RingAction.SELECT, s.actionFor(1));
    }

    @Test
    public void extrasListCoversEveryFeature() {
        RingSettings s = RingSettings.defaults();
        List<ExtraList.Row> rows = ExtraList.rows(s);
        assertEquals(16, rows.size());
        assertEquals("안정", rows.get(0).value);
        assertEquals("꺼짐", rows.get(1).value);
        assertFalse(rows.get(2).enabled);
        assertEquals("켜짐", rows.get(4).value);
        assertEquals("가리기", rows.get(5).value);
        // 1.9 — 맨 아래 진단 로그 바로 위에 '접근성 자동 유지 (Self-arm)' 실행 줄.
        ExtraList.Row selfArm = rows.get(rows.size() - 2);
        assertEquals(ExtraList.ID_SELF_ARM, selfArm.id);
        assertEquals("접근성 자동 유지", selfArm.label);
        assertEquals("Self-arm", selfArm.value);
        assertTrue(selfArm.enabled);
        assertTrue(ExtraList.isSelfArm(selfArm.id));
        assertFalse("셀프암은 토글 대상이 아니다", ExtraList.activate(s, ExtraList.ID_SELF_ARM));
        // 1.8 — 맨 아래는 진단 로그(읽기 전용 실행 줄).
        ExtraList.Row diag = rows.get(rows.size() - 1);
        assertEquals(ExtraList.ID_DIAG, diag.id);
        assertEquals("진단 로그 보기", diag.label);
        assertTrue(diag.enabled);
        assertTrue(ExtraList.isDiag(diag.id));
        assertFalse("진단 로그는 토글 대상이 아니다", ExtraList.activate(s, ExtraList.ID_DIAG));
    }

    @Test
    public void extrasTogglesChangeSettings() {
        RingSettings s = RingSettings.defaults();
        assertTrue(ExtraList.activate(s, ExtraList.ID_MODE));
        assertTrue(s.isFastMode());
        assertEquals("빠른", ExtraList.rows(s).get(0).value);

        ExtraList.activate(s, ExtraList.ID_COMBO);
        assertTrue(s.isComboEnabled());
        assertTrue(ExtraList.rows(s).get(2).enabled);
        ExtraList.activate(s, ExtraList.ID_COMBO_UP);
        assertEquals(ComboAction.VOLUME_DOWN, s.comboUp());

        ExtraList.activate(s, ExtraList.ID_HOLD);
        assertFalse(s.isHoldEnabled());
        assertFalse(ExtraList.activate(s, ExtraList.ID_HOLD_ACTION));

        ExtraList.activate(s, ExtraList.ID_HIDE_SCREEN);
        assertTrue(s.isHideScreen());
    }

    @Test
    public void healthRowsMapToMetrics() {
        assertEquals(HealthMetric.HEART_RATE, ExtraList.healthMetric(ExtraList.ID_HEALTH_HEART));
        assertEquals(HealthMetric.SPO2, ExtraList.healthMetric(ExtraList.ID_HEALTH_SPO2));
        assertEquals(HealthMetric.TEMPERATURE, ExtraList.healthMetric(ExtraList.ID_HEALTH_TEMP));
        assertNull(ExtraList.healthMetric(ExtraList.ID_MODE));
        assertTrue(ExtraList.isHealth(ExtraList.ID_HEALTH_HEART));
        assertFalse(ExtraList.activate(RingSettings.defaults(), ExtraList.ID_HEALTH_HEART));
        assertNotNull(ExtraList.healthMetric(ExtraList.ID_HEALTH_TEMP));
    }

    @Test
    public void soundFeedbackIsOnByDefaultAndCanBeTurnedOff() {
        RingSettings s = RingSettings.defaults();
        assertTrue(s.isSoundFeedback());
        List<ExtraList.Row> rows = ExtraList.rows(s);
        ExtraList.Row sound = null;
        for (ExtraList.Row row : rows) {
            if (ExtraList.ID_SOUND_FEEDBACK.equals(row.id)) {
                sound = row;
            }
        }
        assertNotNull("부가기능에 '터치 확인음' 줄이 있어야 함", sound);
        assertEquals("터치 확인음", sound.label);
        assertEquals("켜짐", sound.value);
        assertTrue(sound.isSwitch());

        assertTrue(ExtraList.activate(s, ExtraList.ID_SOUND_FEEDBACK));
        assertFalse(s.isSoundFeedback());
        assertTrue(ExtraList.activate(s, ExtraList.ID_SOUND_FEEDBACK));
        assertTrue(s.isSoundFeedback());
    }

    @Test
    public void soundFeedbackSettingSurvivesSaveAndRestore() {
        RingSettings s = RingSettings.defaults();
        s.toggleSoundFeedback();
        RingSettings restored = RingSettings.fromMap(s.toMap());
        assertFalse(restored.isSoundFeedback());
        // 예전 저장값(sound_feedback 키 없음)은 켜짐으로 복원된다 — 1.4 에서 올라온 사용자도 소리를 듣는다.
        assertTrue(RingSettings.fromMap(new HashMap<>()).isSoundFeedback());
    }
}
