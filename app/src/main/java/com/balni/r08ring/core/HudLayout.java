package com.balni.r08ring.core;

/**
 * 480x640 / 480x480 안경 화면용 초단순 HUD 레이아웃.
 *
 * <p>안드로이드에 의존하지 않고 사각형만 계산하므로, 같은 계산을 단위 테스트에서
 * 실제 한글 폰트로 측정해 "글자 겹침 0건"을 검증할 수 있다. 화면 높이에 따라
 * 구역 높이와 글자 크기를 비율로 줄여 480x480 에서도 4개 터치 줄이 모두 보인다.</p>
 */
public final class HudLayout {

    public static final int ID_STATUS = 1;
    public static final int ID_STATUS_RIGHT = 2;
    public static final int ID_CONNECT_BOX = 10;
    public static final int ID_CONNECT_TEXT = 11;
    public static final int ID_MODE_BOX = 9;
    public static final int ID_MODE_LABEL = 12;
    public static final int ID_MODE_PILL_BOX = 13;
    public static final int ID_MODE_PILL_TEXT = 14;
    public static final int ID_EXTRAS_BOX = 20;
    public static final int ID_EXTRAS_LABEL = 21;
    public static final int ID_EXTRAS_VALUE = 22;
    public static final int ID_MESSAGE = 30;
    /** 연결 오류 사유 줄 — 경고색으로 그린다. */
    public static final int ID_ALERT = 31;
    /** 한 줄 안내를 누를 수 있게 덮는 상자. */
    public static final int ID_MESSAGE_BOX = 32;
    public static final int ID_ACCESS_BOX = 33;
    public static final int ID_ACCESS_TEXT = 34;
    public static final int ID_TITLE = 40;
    public static final int ID_HINT = 60;
    public static final int ID_ROW_BOX = 100;
    public static final int ID_ROW_LABEL = 110;
    public static final int ID_ROW_VALUE = 120;
    public static final int ID_LIST_BOX = 300;
    public static final int ID_LIST_LABEL = 310;
    public static final int ID_LIST_VALUE = 320;
    public static final int ID_GUIDE_BOX = 400;
    public static final int ID_GUIDE_TEXT = 401;
    public static final int ID_GUIDE_LINE = 410;

    public static final String ACTION_CONNECT = "connect";
    public static final String ACTION_ACCESSIBILITY = "a11y";
    public static final String ACTION_SWITCH = "switch";
    public static final String ACTION_EXTRAS = "extras";
    public static final String ACTION_GUIDE = "guide";
    public static final String PREFIX_ROW = "row:";
    public static final String PREFIX_LIST = "list:";

    private HudLayout() {
    }

    public static HudScene build(HudModel model, int width, int height, TextMetrics metrics) {
        HudScene scene = new HudScene();
        if (width <= 0 || height <= 0) {
            return scene;
        }
        switch (model.screen) {
            case GUIDE:
                buildGuide(model, width, height, metrics, scene);
                break;
            case OPTIONS:
            case APPS:
            case EXTRAS:
                buildList(model, width, height, metrics, scene);
                break;
            case MAIN:
            default:
                buildMain(model, width, height, metrics, scene);
                break;
        }
        ensureFocusable(scene, model.focusAction);
        return scene;
    }

    // ---------------------------------------------------------------- 메인

    private static void buildMain(HudModel model, int w, int h, TextMetrics tm, HudScene scene) {
        int pad = clamp(Math.round(Math.min(w, h) * 0.035f), 12, 22);
        int gap = clamp(Math.round(h * 0.016f), 6, 12);
        int rowGap = clamp(gap / 2, 3, 8);
        int statusH = clamp(Math.round(h * 0.075f), 32, 52);
        int btnH = clamp(Math.round(h * 0.145f), 56, 100);
        int accessH = clamp(Math.round(h * 0.075f), 30, 48);
        int switchH = clamp(Math.round(h * 0.090f), 36, 62);
        int extrasH = clamp(Math.round(h * 0.085f), 34, 58);
        int msgH = clamp(Math.round(h * 0.048f), 20, 32);

        int statusSize = clamp(Math.round(h * 0.043f), 16, 28);
        int btnSize = clamp(Math.round(h * 0.062f), 24, 42);
        int labelSize = clamp(Math.round(h * 0.038f), 14, 26);
        int accessSize = clamp(Math.round(h * 0.032f), 13, 22);
        int rowSize = clamp(Math.round(h * 0.034f), 13, 23);
        int msgSize = clamp(Math.round(h * 0.030f), 11, 20);

        int contentLeft = pad;
        int contentRight = w - pad;

        // 위에서부터: 상태줄 → 연결 버튼 → 작동 스위치
        int y = pad;
        addStatus(model, scene, tm, contentLeft, y, contentRight, statusH, statusSize);
        y += statusH + gap;

        String connectLabel = model.link == HudModel.Link.CONNECTED ? "해제"
                : model.link == HudModel.Link.ERROR ? "다시 시도" : "연결";
        scene.items.add(HudItem.box(ID_CONNECT_BOX, contentLeft, y, contentRight, y + btnH,
                ACTION_CONNECT, ACTION_CONNECT.equals(model.focusAction), false));
        scene.items.add(HudItem.text(ID_CONNECT_TEXT, contentLeft, y, contentRight, y + btnH,
                connectLabel, btnSize, true, HudItem.ALIGN_CENTER, false));
        focusable(scene, ID_CONNECT_BOX, ACTION_CONNECT, contentLeft, y);
        y += btnH + gap;

        // 접근성이 꺼져 있으면 연결 버튼 바로 아래에 크게 띄운다. 누르면 설정이 열린다.
        if (model.accessibilityPrompt) {
            scene.items.add(HudItem.box(ID_ACCESS_BOX, contentLeft, y, contentRight, y + accessH,
                    ACTION_ACCESSIBILITY, ACTION_ACCESSIBILITY.equals(model.focusAction), false));
            scene.items.add(HudItem.text(ID_ACCESS_TEXT, contentLeft, y, contentRight, y + accessH,
                    ellipsize("접근성 켜기 (설정 열기)", accessSize, true, contentRight - contentLeft, tm),
                    accessSize, true, HudItem.ALIGN_CENTER, false));
            focusable(scene, ID_ACCESS_BOX, ACTION_ACCESSIBILITY, contentLeft, y);
            y += accessH + gap;
        }

        addModeSwitch(model, scene, tm, contentLeft, y, contentRight, switchH, labelSize);
        y += switchH + gap;

        // 아래에서부터: 안내 문구 → 부가기능
        int msgTop = h - pad - msgH;
        int extrasTop = msgTop - gap - extrasH;

        String message;
        int messageId = ID_MESSAGE;
        if (model.link == HudModel.Link.ERROR) {
            // "연결 오류" 만으로는 뭘 고쳐야 할지 알 수 없다. 사유를 그대로 보여 준다.
            String detail = model.linkDetail == null ? "" : model.linkDetail.trim();
            message = detail.isEmpty() ? "연결 오류 — 연결을 다시 눌러 주세요" : detail;
            messageId = ID_ALERT;
        } else {
            message = model.message == null || model.message.isEmpty()
                    ? "스와이프 이동 · 2터치 뒤로" : model.message;
        }
        scene.items.add(HudItem.text(messageId, contentLeft, msgTop, contentRight, msgTop + msgH,
                ellipsize(message, msgSize, false, contentRight - contentLeft, tm),
                msgSize, false, HudItem.ALIGN_LEFT, false));
        if (model.messageAction != null && !message.isEmpty()) {
            scene.items.add(HudItem.box(ID_MESSAGE_BOX, contentLeft, msgTop, contentRight, msgTop + msgH,
                    model.messageAction, false, false));
        }

        scene.items.add(HudItem.box(ID_EXTRAS_BOX, contentLeft, extrasTop, contentRight, extrasTop + extrasH,
                ACTION_EXTRAS, ACTION_EXTRAS.equals(model.focusAction), false));
        int extrasPad = Math.max(Math.round(labelSize * 0.7f), clamp(Math.round(Math.min(w, h) * 0.030f), 12, 18));
        String extrasValue = "›";
        float extrasValueWidth = tm.width(extrasValue, labelSize, true);
        int extrasLabelRight = contentRight - extrasPad - Math.round(extrasValueWidth) - gap;
        scene.items.add(HudItem.text(ID_EXTRAS_LABEL, contentLeft + extrasPad, extrasTop,
                extrasLabelRight, extrasTop + extrasH,
                ellipsize("부가기능", labelSize, true, extrasLabelRight - contentLeft - extrasPad, tm),
                labelSize, true, HudItem.ALIGN_LEFT, false));
        scene.items.add(HudItem.text(ID_EXTRAS_VALUE, extrasLabelRight + gap, extrasTop,
                contentRight - extrasPad, extrasTop + extrasH, extrasValue, labelSize, true,
                HudItem.ALIGN_RIGHT, false));

        // 4개 터치 줄은 남는 공간을 나눠 가진다.
        int rowsTop = y;
        int rowsBottom = extrasTop - gap;
        int available = rowsBottom - rowsTop;
        int rowH = (available - rowGap * 3) / 4;
        if (rowH < 30) {
            rowH = Math.max(24, (available - 3) / 4);
            rowGap = 1;
        }
        // 포커스 표시(흰 세로 막대)가 글자 첫 자를 덮지 않도록 왼쪽 여백을 그만큼 둔다.
        int focusGutter = clamp(Math.round(Math.min(w, h) * 0.030f), 12, 18);
        int rowPad = Math.max(Math.round(rowSize * 0.6f), focusGutter);
        int labelWidth = Math.round(w * 0.24f);
        for (int i = 0; i < 4; i++) {
            int top = rowsTop + i * (rowH + rowGap);
            String action = PREFIX_ROW + (i + 1);
            boolean focused = action.equals(model.focusAction);
            scene.items.add(HudItem.box(ID_ROW_BOX + i, contentLeft, top, contentRight, top + rowH,
                    action, focused, false));
            focusable(scene, ID_ROW_BOX + i, action, contentLeft, top);
            int labelRight = contentLeft + rowPad + labelWidth;
            scene.items.add(HudItem.text(ID_ROW_LABEL + i, contentLeft + rowPad, top, labelRight, top + rowH,
                    (i + 1) + "터치", rowSize, true, HudItem.ALIGN_LEFT, false));
            int valueLeft = labelRight + gap;
            String value = model.slotLabels != null && i < model.slotLabels.length
                    ? model.slotLabels[i] : "";
            scene.items.add(HudItem.text(ID_ROW_VALUE + i, valueLeft, top, contentRight - rowPad, top + rowH,
                    ellipsize(value, rowSize, false, contentRight - rowPad - valueLeft, tm),
                    rowSize, false, HudItem.ALIGN_LEFT, false));
        }
        // 부가기능은 1~4터치 줄보다 <b>아래</b>에 있으므로 포커스 순서에서도 맨 마지막이다.
        // (예전에는 이 줄이 1~4터치보다 먼저라 스와이프 한 번에 '스마트링 작동'을 지나쳐
        //  부가기능으로 튀었다 — 사용자 보고 "절전칸을 건너뛰고 스크롤되네".)
        focusable(scene, ID_EXTRAS_BOX, ACTION_EXTRAS, contentLeft, extrasTop);
    }

    private static void addStatus(HudModel model, HudScene scene, TextMetrics tm,
                                  int left, int y, int right, int height, int size) {
        String statusText;
        if (!model.settings.isAlwaysActive()) {
            statusText = "절전 모드 (작동 중지)";
        } else {
            statusText = HudModel.linkLabel(model.link);
        }
        String rightText = "";
        if (model.settings.isBatteryInStatus()) {
            if (model.battery >= 0) {
                rightText = "반지 " + model.battery + "%" + (model.charging ? " 충전" : "");
            } else if (model.link == HudModel.Link.CONNECTED) {
                rightText = "반지 –";
            }
        }
        int rightWidth = 0;
        if (!rightText.isEmpty()) {
            rightWidth = Math.round(tm.width(rightText, size, true));
            // 오른쪽 글자가 너무 길면 상태줄에서는 생략한다(겹침 방지).
            if (rightWidth + size + 60 > right - left) {
                rightWidth = 0;
            } else {
                scene.items.add(HudItem.text(ID_STATUS_RIGHT, right - rightWidth, y, right, y + height,
                        rightText, size, true, HudItem.ALIGN_RIGHT, false));
            }
        }
        int leftMax = right - left - (rightWidth > 0 ? rightWidth + size : 0);
        scene.items.add(HudItem.text(ID_STATUS, left, y, left + leftMax, y + height,
                ellipsize(statusText, size, true, leftMax, tm),
                size, true, HudItem.ALIGN_LEFT, false));
    }

    private static void addModeSwitch(HudModel model, HudScene scene, TextMetrics tm,
                                      int left, int y, int right, int height, int size) {
        boolean always = model.settings.isAlwaysActive();
        String pillText = always ? "상시" : "절전";
        int pillPad = Math.round(size * 0.55f);
        int pillTextWidth = Math.round(tm.width(pillText, size, true));
        int pillWidth = pillTextWidth + pillPad * 2;
        int pillLeft = right - pillWidth;
        int pillTop = y + Math.round(height * 0.12f);
        int pillBottom = y + height - Math.round(height * 0.12f);
        // 스위치 줄 전체(라벨 + 알약)가 눌리는 영역이다.
        scene.items.add(HudItem.box(ID_MODE_BOX, left, y, right, y + height,
                ACTION_SWITCH, ACTION_SWITCH.equals(model.focusAction), false));
        scene.items.add(HudItem.box(ID_MODE_PILL_BOX, pillLeft, pillTop, right, pillBottom,
                null, false, always));
        scene.items.add(HudItem.text(ID_MODE_PILL_TEXT, pillLeft + pillPad, pillTop, right - pillPad, pillBottom,
                pillText, size, true, HudItem.ALIGN_CENTER, false));
        int labelRight = pillLeft - size;
        // 포커스 세로 막대가 '스' 자를 덮지 않도록 왼쪽을 띄운다.
        int modeGutter = Math.max(Math.round(size * 0.8f), 16);
        scene.items.add(HudItem.text(ID_MODE_LABEL, left + modeGutter, y, labelRight, y + height,
                ellipsize("스마트링 작동", size, true, labelRight - left - modeGutter, tm),
                size, true, HudItem.ALIGN_LEFT, false));
        focusable(scene, ID_MODE_BOX, ACTION_SWITCH, left, y);
    }

    // ---------------------------------------------------------------- 목록

    private static void buildList(HudModel model, int w, int h, TextMetrics tm, HudScene scene) {
        int pad = clamp(Math.round(Math.min(w, h) * 0.035f), 12, 22);
        int gap = clamp(Math.round(h * 0.016f), 6, 12);
        int titleH = clamp(Math.round(h * 0.085f), 32, 58);
        int hintH = clamp(Math.round(h * 0.045f), 18, 30);
        int titleSize = clamp(Math.round(h * 0.045f), 17, 30);
        int rowSize = clamp(Math.round(h * 0.036f), 13, 24);
        int hintSize = clamp(Math.round(h * 0.028f), 10, 19);

        scene.items.add(HudItem.text(ID_TITLE, pad, pad, w - pad, pad + titleH,
                ellipsize(model.title == null ? "" : model.title, titleSize, true,
                        w - pad * 2, tm), titleSize, true, HudItem.ALIGN_LEFT, false));

        scene.listTop = pad + titleH + gap;
        scene.listBottom = h - pad - hintH;
        int rowH = clamp(Math.round(h * 0.072f), 34, 62);
        scene.rowHeight = rowH;
        int visible = Math.max(3, (scene.listBottom - scene.listTop) / rowH);
        int total = model.listLabels == null ? 0 : model.listLabels.length;
        scene.visibleRows = visible;
        scene.totalRows = total;
        int maxFirst = Math.max(0, total - visible);
        int first = Math.max(0, Math.min(model.scrollTop, maxFirst));
        scene.firstIndex = first;

        int rowPad = Math.max(Math.round(rowSize * 0.6f),
                clamp(Math.round(Math.min(w, h) * 0.030f), 12, 18));
        for (int i = 0; i < visible; i++) {
            int index = first + i;
            if (index >= total) {
                break;
            }
            int top = scene.listTop + i * rowH;
            String action = PREFIX_LIST + index;
            boolean focused = action.equals(model.focusAction);
            boolean selected = index == model.selectedIndex;
            scene.items.add(HudItem.box(ID_LIST_BOX + i, pad, top, w - pad, top + rowH,
                    action, focused, selected));
            focusable(scene, ID_LIST_BOX + i, action, pad, top);
            String label = model.listLabels[index];
            if (selected) {
                label = "● " + label;
            }
            String value = model.listValues != null && index < model.listValues.length
                    ? model.listValues[index] : null;
            boolean dimmed = model.listDisabled != null && index < model.listDisabled.length
                    && model.listDisabled[index];
            int valueWidth = value == null ? 0 : Math.round(tm.width(value, rowSize, true)) + 2;
            int valueLeft = value == null ? w - pad - rowPad : w - pad - rowPad - valueWidth;
            int labelRight = value == null ? w - pad - rowPad : valueLeft - gap;
            scene.items.add(HudItem.text(ID_LIST_LABEL + i, pad + rowPad, top, labelRight, top + rowH,
                    ellipsize(label, rowSize, selected, labelRight - pad - rowPad, tm),
                    rowSize, selected, HudItem.ALIGN_LEFT, dimmed));
            if (value != null) {
                scene.items.add(HudItem.text(ID_LIST_VALUE + i, valueLeft, top, w - pad - rowPad, top + rowH,
                        ellipsize(value, rowSize, true, w - pad - rowPad - valueLeft, tm),
                        rowSize, true, HudItem.ALIGN_RIGHT, dimmed));
            }
        }

        String hint = model.message;
        if (hint == null || hint.isEmpty()) {
            hint = model.screen == HudModel.Screen.APPS
                    ? "1터치 선택 · 2터치 뒤로" : "1터치 선택 · 2터치 뒤로 · 스와이프 이동";
        }
        scene.items.add(HudItem.text(ID_HINT, pad, h - pad - hintH, w - pad, h - pad,
                ellipsize(hint, hintSize, false, w - pad * 2, tm), hintSize, false,
                HudItem.ALIGN_LEFT, false));
    }

    // ---------------------------------------------------------------- 안내

    private static void buildGuide(HudModel model, int w, int h, TextMetrics tm, HudScene scene) {
        int pad = clamp(Math.round(Math.min(w, h) * 0.035f), 12, 22);
        int gap = clamp(Math.round(h * 0.020f), 8, 14);
        int titleH = clamp(Math.round(h * 0.080f), 32, 56);
        int buttonH = clamp(Math.round(h * 0.140f), 54, 96);
        int lineH = clamp(Math.round(h * 0.062f), 28, 46);
        int titleSize = clamp(Math.round(h * 0.045f), 17, 30);
        int lineSize = clamp(Math.round(h * 0.036f), 13, 24);
        int buttonSize = clamp(Math.round(h * 0.050f), 20, 36);

        scene.items.add(HudItem.text(ID_TITLE, pad, pad, w - pad, pad + titleH,
                ellipsize(model.title == null ? "안내" : model.title, titleSize, true, w - pad * 2, tm),
                titleSize, true, HudItem.ALIGN_LEFT, false));

        int y = pad + titleH + gap;
        int lines = model.guideLines == null ? 0 : Math.min(3, model.guideLines.length);
        for (int i = 0; i < lines; i++) {
            scene.items.add(HudItem.text(ID_GUIDE_LINE + i, pad, y, w - pad, y + lineH,
                    ellipsize(model.guideLines[i], lineSize, false, w - pad * 2, tm),
                    lineSize, false, HudItem.ALIGN_LEFT, false));
            y += lineH + gap / 2;
        }

        int buttonTop = h - pad - buttonH;
        scene.items.add(HudItem.box(ID_GUIDE_BOX, pad, buttonTop, w - pad, buttonTop + buttonH,
                ACTION_GUIDE, ACTION_GUIDE.equals(model.focusAction), false));
        scene.items.add(HudItem.text(ID_GUIDE_TEXT, pad, buttonTop, w - pad, buttonTop + buttonH,
                ellipsize(model.guideLabel, buttonSize, true, w - pad * 2, tm),
                buttonSize, true, HudItem.ALIGN_CENTER, false));
        focusable(scene, ID_GUIDE_BOX, ACTION_GUIDE, pad, buttonTop);
    }

    // ---------------------------------------------------------------- 도우미

    private static void focusable(HudScene scene, int id, String action, int left, int top) {
        scene.focusables.add(HudItem.box(id, left, top, left + 1, top + 1, action, false, false));
    }

    /** 포커스가 화면 밖으로 밀렸는지는 Activity 가 scene.focusIndexOf 로 확인한다. */
    private static void ensureFocusable(HudScene scene, String focusAction) {
        // 화면에 포커스 가능한 항목이 하나도 없을 수는 없지만(항상 버튼이 있다),
        // 방어적으로 비어 있으면 아무것도 하지 않는다.
    }

    static String ellipsize(String text, float size, boolean bold, float maxWidth, TextMetrics tm) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        if (maxWidth <= 0) {
            return "";
        }
        if (tm.width(text, size, bold) <= maxWidth) {
            return text;
        }
        String ellipsis = "…";
        float ellipsisWidth = tm.width(ellipsis, size, bold);
        if (ellipsisWidth > maxWidth) {
            return "";
        }
        int low = 0;
        int high = text.length();
        while (low < high) {
            int mid = (low + high + 1) / 2;
            String candidate = text.substring(0, mid).trim() + ellipsis;
            if (tm.width(candidate, size, bold) <= maxWidth) {
                low = mid;
            } else {
                high = mid - 1;
            }
        }
        if (low <= 0) {
            return ellipsis;
        }
        return text.substring(0, low).trim() + ellipsis;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
