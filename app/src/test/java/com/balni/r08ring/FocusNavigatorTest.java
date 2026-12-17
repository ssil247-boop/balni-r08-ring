package com.balni.r08ring;

import com.balni.r08ring.core.ExtraList;
import com.balni.r08ring.core.FocusNavigator;
import com.balni.r08ring.core.HudItem;
import com.balni.r08ring.core.HudLayout;
import com.balni.r08ring.core.HudModel;
import com.balni.r08ring.core.HudScene;
import com.balni.r08ring.core.TextMetrics;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** 포커스 이동/스크롤 시뮬레이션: 목록 13줄을 끝까지 내려도 포커스가 화면 안에 남는지 확인. */
public class FocusNavigatorTest {

    private final TextMetrics metrics = new ApproxMetrics();

    private HudModel extrasModel(int scrollTop) {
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
        model.scrollTop = scrollTop;
        model.focusAction = HudLayout.PREFIX_LIST + scrollTop;
        return model;
    }

    @Test
    public void focusWalksDownAndScrollsAtTheEdge() {
        int scrollTop = 0;
        String focus = HudLayout.PREFIX_LIST + 0;
        HudModel model = extrasModel(scrollTop);
        HudScene scene = HudLayout.build(model, 480, 640, metrics);
        int visible = scene.visibleRows;

        // 화면에 보이는 만큼 내려가면 마지막 줄에서 스크롤이 시작된다.
        for (int i = 1; i < visible; i++) {
            FocusNavigator.Move move = FocusNavigator.next(scene, focus, true, scrollTop);
            focus = move.focusAction;
            scrollTop = move.scrollTop;
            assertEquals(0, scrollTop);
        }
        FocusNavigator.Move moved = FocusNavigator.next(scene, focus, true, scrollTop);
        assertTrue("마지막 줄을 넘어가면 스크롤", moved.scrollTop > 0);
        focus = moved.focusAction;
        scrollTop = moved.scrollTop;

        // 남은 줄을 끝까지 내려도 포커스는 항상 보이는 범위 안이다.
        for (int i = 0; i < 20; i++) {
            HudScene current = HudLayout.build(extrasModel(scrollTop), 480, 640, metrics);
            int index = Integer.parseInt(focus.substring(HudLayout.PREFIX_LIST.length()));
            assertTrue("포커스가 화면 밖: " + index + " / " + current.firstIndex + "+" + current.visibleRows,
                    index >= current.firstIndex && index < current.firstIndex + current.visibleRows);
            FocusNavigator.Move next = FocusNavigator.next(current, focus, true, scrollTop);
            focus = next.focusAction;
            scrollTop = next.scrollTop;
        }
        assertEquals(ExtraList.rows(com.balni.r08ring.core.RingSettings.defaults()).size() - 1,
                Integer.parseInt(focus.substring(HudLayout.PREFIX_LIST.length())));
    }

    @Test
    public void focusMovesBackUpAndScrollsUp() {
        int scrollTop = 5;
        String focus = HudLayout.PREFIX_LIST + 5;
        for (int i = 0; i < 10; i++) {
            HudScene scene = HudLayout.build(extrasModel(scrollTop), 480, 640, metrics);
            FocusNavigator.Move move = FocusNavigator.next(scene, focus, false, scrollTop);
            focus = move.focusAction;
            scrollTop = move.scrollTop;
            int index = Integer.parseInt(focus.substring(HudLayout.PREFIX_LIST.length()));
            HudScene current = HudLayout.build(extrasModel(scrollTop), 480, 640, metrics);
            assertTrue(index >= current.firstIndex && index < current.firstIndex + current.visibleRows);
        }
        assertEquals(0, scrollTop);
        assertEquals(HudLayout.PREFIX_LIST + "0", focus);
    }

    /**
     * 접근성이 꺼져 '접근성 켜기' 버튼이 뜬 메인 화면: 연결 → 아래로 이동하면
     * 정확히 그 버튼으로 커서가 가고, 위로 가면 연결로 돌아온다.
     */
    @Test
    public void accessibilityPromptSitsRightBelowConnect() {
        HudModel model = new HudModel();
        model.screen = HudModel.Screen.MAIN;
        model.accessibilityPrompt = true;
        model.focusAction = HudLayout.ACTION_CONNECT;
        HudScene scene = HudLayout.build(model, 480, 640, metrics);

        assertEquals("연결 바로 뒤가 접근성 버튼이어야 함",
                1, scene.focusIndexOf(HudLayout.ACTION_ACCESSIBILITY));
        assertEquals(0, scene.focusIndexOf(HudLayout.ACTION_CONNECT));

        FocusNavigator.Move down = FocusNavigator.next(scene, HudLayout.ACTION_CONNECT, true, 0);
        assertEquals(HudLayout.ACTION_ACCESSIBILITY, down.focusAction);
        assertEquals(0, down.scrollTop);

        HudModel moved = new HudModel();
        moved.screen = HudModel.Screen.MAIN;
        moved.accessibilityPrompt = true;
        moved.focusAction = down.focusAction;
        HudScene afterMove = HudLayout.build(moved, 480, 640, metrics);
        HudItem box = afterMove.find(HudLayout.ID_ACCESS_BOX);
        assertNotNull(box);
        assertTrue("커서가 온 접근성 버튼이 포커스로 그려져야 함", box.focused);
        HudItem connect = afterMove.find(HudLayout.ID_CONNECT_BOX);
        assertFalse("연결 버튼은 포커스가 빠져야 함", connect.focused);

        FocusNavigator.Move up = FocusNavigator.next(afterMove, HudLayout.ACTION_ACCESSIBILITY, false, 0);
        assertEquals(HudLayout.ACTION_CONNECT, up.focusAction);
    }

    @Test
    public void mainScreenFocusWrapsWithoutScrolling() {
        HudModel model = new HudModel();
        model.screen = HudModel.Screen.MAIN;
        model.focusAction = HudLayout.ACTION_CONNECT;
        HudScene scene = HudLayout.build(model, 480, 640, metrics);
        String focus = HudLayout.ACTION_CONNECT;
        int count = scene.focusables.size();
        for (int i = 0; i < count + 2; i++) {
            FocusNavigator.Move move = FocusNavigator.next(scene, focus, true, 0);
            focus = move.focusAction;
            assertEquals(0, move.scrollTop);
            assertTrue(move.focusAction != null);
        }
        assertTrue("한 바퀴 돌면 처음 항목으로", scene.focusIndexOf(focus) >= 0);
    }

    /**
     * 사용자 보고 "스마트링 작동(절전)칸을 건너뛰고 스크롤되네" 의 재발 방지 —
     * 메인 화면에서 아래로 한 칸씩 내려가면 화면에 보이는 순서 그대로
     * 연결 → 스마트링 작동 → 1터치 → 2터치 → 3터치 → 4터치 → 부가기능 을 한 칸도
     * 건너뛰지 않고 모두 방문하고, 부가기능 다음은 다시 연결로 돌아온다.
     */
    @Test
    public void mainScreenWalksEveryRowTopToBottomWithoutSkipping() {
        HudModel model = new HudModel();
        model.screen = HudModel.Screen.MAIN;
        model.accessibilityPrompt = false;
        model.focusAction = HudLayout.ACTION_CONNECT;
        HudScene scene = HudLayout.build(model, 480, 640, metrics);

        String[] expected = {
                HudLayout.ACTION_CONNECT,
                HudLayout.ACTION_SWITCH,
                HudLayout.PREFIX_ROW + "1",
                HudLayout.PREFIX_ROW + "2",
                HudLayout.PREFIX_ROW + "3",
                HudLayout.PREFIX_ROW + "4",
                HudLayout.ACTION_EXTRAS,
        };
        assertEquals("포커스 가능한 칸 수", expected.length, scene.focusables.size());
        for (int i = 0; i < expected.length; i++) {
            assertEquals("포커스 순서", expected[i], scene.focusables.get(i).action);
        }
        assertEquals("부가기능은 맨 마지막 칸", expected.length - 1,
                scene.focusIndexOf(HudLayout.ACTION_EXTRAS));

        // 순서가 화면 위→아래 위치와 실제로 같은지(박스 y 좌표가 계속 내려가는지)도 본다.
        int previousTop = Integer.MIN_VALUE;
        StringBuilder walked = new StringBuilder();
        String focus = HudLayout.ACTION_CONNECT;
        for (int step = 0; step < expected.length; step++) {
            assertEquals("아래로 " + step + "칸 이동한 위치", expected[step], focus);
            HudItem box = scene.focusables.get(scene.focusIndexOf(focus));
            assertTrue("포커스 순서가 화면 위치와 다름: " + focus + " top=" + box.top,
                    box.top > previousTop);
            previousTop = box.top;
            walked.append(focus).append(step == expected.length - 1 ? "" : " → ");

            FocusNavigator.Move move = FocusNavigator.next(scene, focus, true, 0);
            assertEquals("메인 화면은 스크롤하지 않음", 0, move.scrollTop);
            focus = move.focusAction;
        }
        assertEquals("부가기능에서 한 칸 더 내려가면 다시 연결", HudLayout.ACTION_CONNECT, focus);
        assertEquals("연결 → 스마트링 작동 → 1~4터치 → 부가기능",
                "connect → switch → row:1 → row:2 → row:3 → row:4 → extras", walked.toString());

        // 위로 올라가는 것도 정확히 거꾸로 같은 순서다.
        focus = HudLayout.ACTION_EXTRAS;
        for (int step = expected.length - 1; step > 0; step--) {
            FocusNavigator.Move up = FocusNavigator.next(scene, focus, false, 0);
            assertEquals(expected[step - 1], up.focusAction);
            focus = up.focusAction;
        }
    }

    /** 접근성 켜기 버튼이 뜬 화면에서도 순서는 연결 → 접근성 → 스마트링 작동 → 1~4터치 → 부가기능. */
    @Test
    public void mainScreenWithAccessibilityPromptKeepsVisualOrder() {
        HudModel model = new HudModel();
        model.screen = HudModel.Screen.MAIN;
        model.accessibilityPrompt = true;
        model.focusAction = HudLayout.ACTION_CONNECT;
        HudScene scene = HudLayout.build(model, 480, 640, metrics);

        String[] expected = {
                HudLayout.ACTION_CONNECT,
                HudLayout.ACTION_ACCESSIBILITY,
                HudLayout.ACTION_SWITCH,
                HudLayout.PREFIX_ROW + "1",
                HudLayout.PREFIX_ROW + "2",
                HudLayout.PREFIX_ROW + "3",
                HudLayout.PREFIX_ROW + "4",
                HudLayout.ACTION_EXTRAS,
        };
        String focus = HudLayout.ACTION_CONNECT;
        for (int step = 0; step < expected.length; step++) {
            assertEquals("아래로 " + step + "칸 이동한 위치", expected[step], focus);
            focus = FocusNavigator.next(scene, focus, true, 0).focusAction;
        }
        assertEquals(HudLayout.ACTION_CONNECT, focus);
    }

    /** 스마트링 작동 칸에 커서가 오면 그 칸이 포커스로 그려지는지(보이는 강조). */
    @Test
    public void switchRowIsMarkedFocusedWhenCursorIsThere() {
        HudModel model = new HudModel();
        model.screen = HudModel.Screen.MAIN;
        model.focusAction = HudLayout.ACTION_SWITCH;
        HudScene scene = HudLayout.build(model, 480, 640, metrics);

        HudItem mode = scene.find(HudLayout.ID_MODE_BOX);
        assertNotNull(mode);
        assertTrue("스마트링 작동 칸이 포커스로 그려져야 함", mode.focused);
        HudItem connect = scene.find(HudLayout.ID_CONNECT_BOX);
        assertFalse("연결 버튼은 포커스가 빠져야 함", connect.focused);
    }
}
