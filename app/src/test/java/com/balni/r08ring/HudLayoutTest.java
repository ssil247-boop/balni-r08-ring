package com.balni.r08ring;

import com.balni.r08ring.core.DiagLog;
import com.balni.r08ring.core.ExtraList;
import com.balni.r08ring.core.HudItem;
import com.balni.r08ring.core.HudLayout;
import com.balni.r08ring.core.HudModel;
import com.balni.r08ring.core.HudScene;
import com.balni.r08ring.core.RingAction;
import com.balni.r08ring.core.RingSettings;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * 480x640(1세대 로키드 글래스)과 480x480 에서 HUD 글자가 서로 겹치지 않는지 실제 한글 폰트로 검사한다.
 */
public class HudLayoutTest {

    private static final int[][] SIZES = {{480, 640}, {480, 480}};

    private final com.balni.r08ring.core.TextMetrics metrics = new ApproxMetrics();

    // ------------------------------------------------------------ 시나리오

    private HudModel main(HudModel.Link link, int battery, boolean charging, boolean sleeping,
                          boolean dnd, boolean batteryVisible) {
        HudModel model = new HudModel();
        model.screen = HudModel.Screen.MAIN;
        model.link = link;
        model.battery = battery;
        model.charging = charging;
        model.settings.setAlwaysActive(!sleeping);
        model.settings.setHideScreen(dnd);
        model.settings.setBatteryInStatus(batteryVisible);
        model.slotLabels = model.settings.slotLabels(java.util.Collections.emptyMap());
        return model;
    }

    private HudModel options() {
        HudModel model = new HudModel();
        model.screen = HudModel.Screen.OPTIONS;
        model.title = "3터치 동작";
        model.listLabels = RingAction.labels();
        model.selectedIndex = 2;
        model.focusAction = "list:3";
        model.scrollTop = 0;
        return model;
    }

    private HudModel optionsLong() {
        HudModel model = options();
        model.title = "4터치 동작 고르기 (아주 긴 제목도 한 줄 안에)";
        model.settings.setAction(4, RingAction.LAUNCH_APP);
        model.settings.setPackage(4, "com.rokid.os.sprite.launcher.very.long.package.name");
        return model;
    }

    private HudModel extras() {
        HudModel model = new HudModel();
        model.screen = HudModel.Screen.EXTRAS;
        model.title = "부가기능";
        List<ExtraList.Row> rows = ExtraList.rows(model.settings);
        model.listLabels = new String[rows.size()];
        model.listValues = new String[rows.size()];
        model.listDisabled = new boolean[rows.size()];
        for (int i = 0; i < rows.size(); i++) {
            model.listLabels[i] = rows.get(i).label;
            model.listValues[i] = rows.get(i).value;
            model.listDisabled[i] = !rows.get(i).enabled;
        }
        model.focusAction = "list:5";
        model.scrollTop = 0;
        return model;
    }

    /** 1.9 — 부가기능 맨 아래: '접근성 자동 유지(Self-arm)' 줄과 긴 완료 안내. */
    private HudModel extrasEnd() {
        HudModel model = extras();
        int last = model.listLabels.length - 1;
        model.scrollTop = last;
        model.focusAction = "list:" + last;
        model.message = "자동 유지 완료 — 워치독 pid 4321 · 1초 전";
        return model;
    }

    private HudModel apps(int count) {
        HudModel model = new HudModel();
        model.screen = HudModel.Screen.APPS;
        model.title = "앱 실행 고르기";
        String[] labels = new String[count];
        for (int i = 0; i < count; i++) {
            labels[i] = "설치된 앱 " + (i + 1) + " (아주 긴 이름 테스트)";
        }
        model.listLabels = labels;
        model.scrollTop = count - 3;
        return model;
    }

    private HudModel guide() {
        HudModel model = new HudModel();
        model.screen = HudModel.Screen.GUIDE;
        model.title = "접근성 켜기";
        model.guideLines = new String[]{
                "설정에서 Balni 스마트링을 켜 주세요.",
                "켠 뒤 이 화면으로 돌아오면 자동으로 이어집니다.",
                "한 번만 하면 됩니다."
        };
        return model;
    }

    /** 1.8 — 진단 로그 화면(최대 25줄, 긴 장치 이름 포함) 이 가장 빡빡한 목록이다. */
    private HudModel diagLog() {
        HudModel model = new HudModel();
        model.screen = HudModel.Screen.DIAG;
        model.title = "진단 로그";
        long now = System.currentTimeMillis();
        String[] labels = new String[DiagLog.MAX];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = DiagLog.keyLine(now - (labels.length - i) * 60_000L, now, 85,
                    "R08-1234 (아주 긴 블루투스 장치 이름)");
        }
        model.listLabels = labels;
        model.message = "2터치 뒤로 · 누르면 새로 고침";
        return model;
    }

    /** 연결 오류 + 사유(예: 반지 못 찾음 — 폰 QRing 연결 해제). */
    private HudModel errorWithReason() {
        HudModel model = main(HudModel.Link.ERROR, -1, false, false, false, true);
        model.linkDetail = "반지 못 찾음 — 폰 QRing 연결 해제";
        return model;
    }

    /** 접근성이 꺼져 있어 '접근성 켜기' 버튼이 뜬 메인 화면. */
    private HudModel needsAccessibility() {
        HudModel model = main(HudModel.Link.DISCONNECTED, -1, false, false, false, true);
        model.accessibilityPrompt = true;
        model.message = "접근성만 켜면 반지 조작이 됩니다";
        model.messageAction = HudLayout.ACTION_ACCESSIBILITY;
        return model;
    }

    /** 접근성 버튼과 오류 사유가 한 화면에 같이 뜰 때(가장 빡빡한 조합). */
    private HudModel errorWithReasonAndAccessibility() {
        HudModel model = errorWithReason();
        model.accessibilityPrompt = true;
        return model;
    }

    // ------------------------------------------------------------ 검사
    private List<HudModel> allModels() {
        List<HudModel> models = new ArrayList<>();
        models.add(main(HudModel.Link.DISCONNECTED, -1, false, false, false, true));
        models.add(main(HudModel.Link.SCANNING, -1, false, false, false, true));
        models.add(main(HudModel.Link.CONNECTING, -1, false, false, false, true));
        models.add(main(HudModel.Link.CONNECTED, 82, false, false, false, true));
        models.add(main(HudModel.Link.CONNECTED, 12, true, false, false, true));
        models.add(main(HudModel.Link.CONNECTED, 100, false, true, false, true));
        models.add(main(HudModel.Link.ERROR, -1, false, false, false, true));
        models.add(errorWithReason());
        models.add(needsAccessibility());
        models.add(errorWithReasonAndAccessibility());
        models.add(main(HudModel.Link.CONNECTED, 82, false, false, true, true));
        models.add(main(HudModel.Link.CONNECTED, 82, false, false, false, false));
        models.add(options());
        models.add(optionsLong());
        models.add(extras());
        models.add(extrasEnd());
        models.add(apps(30));
        models.add(guide());
        models.add(diagLog());
        return models;
    }

    @Test
    public void everyScreenHasNoOverlappingOrOverflowingText() {
        for (int[] size : SIZES) {
            int w = size[0];
            int h = size[1];
            for (HudModel model : allModels()) {
                HudScene scene = HudLayout.build(model, w, h, metrics);
                String label = model.screen + " " + w + "x" + h + " \"" + model.message + "\"";
                checkInside(scene, w, h, label);
                checkTextFits(scene, label);
                checkNoTextOverlap(scene, label);
                assertFalse(label + ": 포커스 가능한 항목 없음", scene.focusables.isEmpty());
            }
        }
    }

    @Test
    public void mainScreenKeepsAllFourTouchRowsVisible() {
        for (int[] size : SIZES) {
            HudScene scene = HudLayout.build(
                    main(HudModel.Link.CONNECTED, 82, false, false, false, true), size[0], size[1], metrics);
            for (int i = 0; i < 4; i++) {
                HudItem box = scene.find(HudLayout.ID_ROW_BOX + i);
                assertTrue("4개 터치 줄이 모두 보여야 함: " + size[1], box != null && box.height() >= 28);
                HudItem value = scene.find(HudLayout.ID_ROW_VALUE + i);
                assertTrue(value != null && value.text.length() > 0);
            }
            HudItem connect = scene.find(HudLayout.ID_CONNECT_BOX);
            assertTrue("연결 버튼은 눈으로 보기 좋게 커야 함", connect.height() >= 56);
            HudItem mode = scene.find(HudLayout.ID_MODE_BOX);
            assertTrue("작동 스위치 줄이 있어야 함", mode != null && mode.height() >= 34);
            assertTrue("부가기능 줄이 있어야 함", scene.find(HudLayout.ID_EXTRAS_BOX) != null);
        }
    }

    @Test
    public void sleepingMainShowsSleepLabelAndInsetsSwitch() {
        for (int[] size : SIZES) {
            HudModel model = main(HudModel.Link.CONNECTED, 82, false, true, false, true);
            HudScene scene = HudLayout.build(model, size[0], size[1], metrics);
            HudItem status = scene.find(HudLayout.ID_STATUS);
            assertEquals("절전 모드 (작동 중지)", status.text);
            HudItem pill = scene.find(HudLayout.ID_MODE_PILL_TEXT);
            assertEquals("절전", pill.text);
        }
    }

    @Test
    public void batteryHiddenRemovesBatteryText() {
        HudModel model = main(HudModel.Link.CONNECTED, 82, false, false, false, false);
        HudScene scene = HudLayout.build(model, 480, 640, metrics);
        assertEquals(null, scene.find(HudLayout.ID_STATUS_RIGHT));
        model.settings.setBatteryInStatus(true);
        scene = HudLayout.build(model, 480, 640, metrics);
        assertEquals("반지 82%", scene.find(HudLayout.ID_STATUS_RIGHT).text);
    }

    @Test
    public void extrasListScrollsToShowEveryFeature() {
        HudModel model = extras();
        HudScene scene = HudLayout.build(model, 480, 640, metrics);
        assertTrue("부가기능은 스크롤로 전부 볼 수 있어야 함", scene.visibleRows < scene.totalRows);
        assertTrue(scene.focusIndexOf("list:5") >= 0);
        model.scrollTop = 100;   // 범위를 넘겨도 안전하게 보정
        scene = HudLayout.build(model, 480, 640, metrics);
        assertTrue(scene.firstIndex <= scene.totalRows - scene.visibleRows);
        assertTrue(scene.find(HudLayout.ID_LIST_LABEL).text.length() > 0);
    }

    @Test
    public void errorScreenShowsTheReasonNotJustConnectionError() {
        for (int[] size : SIZES) {
            HudModel model = errorWithReason();
            HudScene scene = HudLayout.build(model, size[0], size[1], metrics);
            HudItem status = scene.find(HudLayout.ID_STATUS);
            assertEquals("연결 오류", status.text);
            HudItem alert = scene.find(HudLayout.ID_ALERT);
            assertNotNull("오류 사유 줄이 있어야 함", alert);
            assertTrue("사유가 보여야 함: " + alert.text, alert.text.startsWith("반지 못 찾음"));
            assertEquals("다시 시도", scene.find(HudLayout.ID_CONNECT_TEXT).text);
        }
    }

    @Test
    public void accessibilityPromptShowsBigButtonThatOpensSettings() {
        for (int[] size : SIZES) {
            HudModel model = needsAccessibility();
            HudScene scene = HudLayout.build(model, size[0], size[1], metrics);
            HudItem box = scene.find(HudLayout.ID_ACCESS_BOX);
            assertNotNull("접근성 켜기 버튼", box);
            assertEquals(HudLayout.ACTION_ACCESSIBILITY, box.action);
            assertTrue("눈에 띄게 커야 함: " + size[1], box.height() >= 30);
            HudItem text = scene.find(HudLayout.ID_ACCESS_TEXT);
            assertTrue(text.text.contains("접근성"));
            HudItem hit = scene.hitTest((box.left + box.right) / 2f, (box.top + box.bottom) / 2f);
            assertTrue("버튼을 누르면 설정 열기 동작", hit != null
                    && HudLayout.ACTION_ACCESSIBILITY.equals(hit.action));
            // 버튼이 떠도 4개 터치 줄은 그대로 보여야 한다.
            for (int i = 0; i < 4; i++) {
                HudItem row = scene.find(HudLayout.ID_ROW_BOX + i);
                assertTrue("'접근성 켜기' 버튼이 떠도 4줄 유지: " + size[1],
                        row != null && row.height() >= 28);
            }
        }
    }

    /**
     * 커서 강조는 상자에만 그려지므로, 포커스 가능한 항목마다 같은 동작을 가진 상자가 있어야
     * 한다. '접근성 켜기' 버튼도 포커스를 받으면 focused 로 그려지는지 확인한다.
     */
    @Test
    public void accessibilityButtonShowsFocusWhenTheCursorMovesToIt() {
        HudModel model = needsAccessibility();
        model.focusAction = HudLayout.ACTION_ACCESSIBILITY;
        HudScene scene = HudLayout.build(model, 480, 640, metrics);
        HudItem access = scene.find(HudLayout.ID_ACCESS_BOX);
        HudItem connect = scene.find(HudLayout.ID_CONNECT_BOX);
        assertTrue("커서가 온 접근성 버튼은 포커스로 그려져야 함", access.focused);
        assertFalse("연결 버튼은 포커스가 빠져야 함", connect.focused);

        for (HudItem focusable : scene.focusables) {
            boolean hasBox = false;
            for (HudItem item : scene.items) {
                if (item.kind == HudItem.BOX && focusable.action.equals(item.action)) {
                    hasBox = true;
                    break;
                }
            }
            assertTrue("포커스 항목에 대응하는 상자가 없음: " + focusable.action, hasBox);
        }
    }

    @Test
    public void messageLineIsTappableWhenItOffersSettings() {
        HudScene scene = HudLayout.build(needsAccessibility(), 480, 640, metrics);
        HudItem message = scene.find(HudLayout.ID_MESSAGE);
        HudItem hit = scene.hitTest((message.left + message.right) / 2f,
                (message.top + message.bottom) / 2f);
        assertTrue("한 줄 안내도 누르면 설정이 열려야 함", hit != null
                && HudLayout.ACTION_ACCESSIBILITY.equals(hit.action));
    }

    @Test
    public void hitTestFindsTappableBoxes() {
        HudMeshAssist.assertHit(HudLayout.build(
                main(HudModel.Link.CONNECTED, 82, false, false, false, true), 480, 640, metrics));
    }

    /** 히트 테스트 보조. */
    private static final class HudMeshAssist {
        static void assertHit(HudScene scene) {
            HudItem connect = scene.find(HudLayout.ID_CONNECT_BOX);
            HudItem hit = scene.hitTest(connect.centerY() * 0 + (connect.left + connect.right) / 2f,
                    (connect.top + connect.bottom) / 2f);
            assertTrue(hit != null && HudLayout.ACTION_CONNECT.equals(hit.action));
            HudItem row = scene.find(HudLayout.ID_ROW_BOX + 2);
            HudItem rowHit = scene.hitTest((row.left + row.right) / 2f, (row.top + row.bottom) / 2f);
            assertTrue(rowHit != null && (HudLayout.PREFIX_ROW + 3).equals(rowHit.action));
        }
    }

    // ------------------------------------------------------------ 실제 검사기

    private void checkInside(HudScene scene, int w, int h, String label) {
        for (HudItem item : scene.items) {
            assertTrue(label + " 왼쪽 밖: " + item.kind + "/" + item.id, item.left >= 0);
            assertTrue(label + " 위쪽 밖: " + item.kind + "/" + item.id, item.top >= 0);
            assertTrue(label + " 오른쪽 밖: " + item.kind + "/" + item.id + " right=" + item.right,
                    item.right <= w);
            assertTrue(label + " 아래쪽 밖: " + item.kind + "/" + item.id + " bottom=" + item.bottom,
                    item.bottom <= h);
        }
    }

    private void checkTextFits(HudScene scene, String label) {
        for (HudItem item : scene.items) {
            if (!item.isText() || item.text == null || item.text.isEmpty()) {
                continue;
            }
            float measured = metrics.width(item.text, item.size, item.bold);
            assertTrue(label + " 가로 넘침 id=" + item.id + " text=\"" + item.text + "\" "
                            + measured + " > " + item.width(),
                    measured <= item.width() + 1.0f);
            assertTrue(label + " 세로 넘침 id=" + item.id + " size=" + item.size
                            + " height=" + item.height(),
                    item.size <= item.height() + 8f);
        }
    }

    private void checkNoTextOverlap(HudScene scene, String label) {
        List<HudItem> texts = new ArrayList<>();
        for (HudItem item : scene.items) {
            if (item.isText() && item.text != null && !item.text.isEmpty()) {
                texts.add(item);
            }
        }
        for (int i = 0; i < texts.size(); i++) {
            for (int j = i + 1; j < texts.size(); j++) {
                HudItem a = texts.get(i);
                HudItem b = texts.get(j);
                assertFalse(label + " 글자 겹침: \"" + a.text + "\"(" + a.id + ") ↔ \"" + b.text + "\"(" + b.id + ")",
                        a.overlapsText(b));
            }
        }
    }

    // ------------------------------------------------ 배터리 표기(1.5)

    @Test
    public void batteryPlaceholderShowsBeforeTheFirstReading() {
        for (int[] size : SIZES) {
            HudModel model = main(HudModel.Link.CONNECTED, -1, false, false, false, true);
            HudScene scene = HudLayout.build(model, size[0], size[1], metrics);
            HudItem right = scene.find(HudLayout.ID_STATUS_RIGHT);
            assertNotNull("값이 없어도 자리를 표시해야 함", right);
            assertEquals("반지 --%", right.text);
        }
    }

    @Test
    public void batteryPercentAndChargingAreSpelledOutClearly() {
        HudModel model = main(HudModel.Link.CONNECTED, 82, false, false, false, true);
        HudScene scene = HudLayout.build(model, 480, 640, metrics);
        assertEquals("반지 82%", scene.find(HudLayout.ID_STATUS_RIGHT).text);

        model.charging = true;
        scene = HudLayout.build(model, 480, 640, metrics);
        assertEquals("충전 82%", scene.find(HudLayout.ID_STATUS_RIGHT).text);
    }

    @Test
    public void batteryTextNeverOverlapsTheStatusLine() {
        for (int[] size : SIZES) {
            HudModel model = main(HudModel.Link.CONNECTED, 100, true, false, false, true);
            HudScene scene = HudLayout.build(model, size[0], size[1], metrics);
            HudItem status = scene.find(HudLayout.ID_STATUS);
            HudItem right = scene.find(HudLayout.ID_STATUS_RIGHT);
            assertNotNull(right);
            assertFalse("상태줄과 배터리가 겹치면 안 됨", status.overlapsText(right));
            assertTrue(right.right <= size[0]);
        }
    }

    // ------------------------------------------------ 진단 로그(1.8)

    @Test
    public void diagnosticLogScreenScrollsThroughTwentyFiveLines() {
        for (int[] size : SIZES) {
            HudScene scene = HudLayout.build(diagLog(), size[0], size[1], metrics);
            assertEquals("진단 로그 25줄", DiagLog.MAX, scene.totalRows);
            assertTrue("스크롤이 필요해야 함", scene.visibleRows < scene.totalRows);
            assertTrue("한 화면에 여러 줄이 보여야 함", scene.visibleRows >= 3);
            assertTrue("첫 줄이 보여야 함", scene.focusIndexOf("list:0") >= 0);
            assertEquals("2터치 뒤로 · 누르면 새로 고침", scene.find(HudLayout.ID_HINT).text);
        }
    }

    @Test
    public void diagnosticLogLastLineIsReachableWithoutLeavingTheScreen() {
        HudModel model = diagLog();
        model.scrollTop = DiagLog.MAX;
        model.focusAction = "list:" + (DiagLog.MAX - 1);
        for (int[] size : SIZES) {
            HudScene scene = HudLayout.build(model, size[0], size[1], metrics);
            assertTrue("마지막 줄까지 스크롤", scene.firstIndex + scene.visibleRows >= DiagLog.MAX);
            assertTrue("마지막 줄에 커서", scene.focusIndexOf("list:" + (DiagLog.MAX - 1)) >= 0);
        }
    }
}
