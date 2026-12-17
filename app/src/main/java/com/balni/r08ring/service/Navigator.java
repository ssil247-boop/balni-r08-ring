package com.balni.r08ring.service;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.accessibility.AccessibilityNodeInfo;

import com.balni.r08ring.core.GuardPolicy;
import com.balni.r08ring.ble.RingHub;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 반지 스와이프/탭을 안경 화면의 포커스 이동·클릭·뒤로가기로 바꾼다.
 * 접근성 노드를 훑어 "읽는 순서"대로 후보를 모으고, 그 안에서 한 칸씩 움직인다.
 */
public final class Navigator {

    private static final int MAX_NODES = 90;
    private static final int MIN_SIZE = 6;
    private static final long LONG_PRESS_MS = 700L;

    private final RingA11yService service;

    private List<Rect> candidates = new ArrayList<>();
    private int index = -1;
    private int streak;
    private String streakCommand = "";
    private long lastMoveAt;

    public Navigator(RingA11yService service) {
        this.service = service;
    }

    public void reset() {
        candidates = new ArrayList<>();
        index = -1;
        streak = 0;
        lastMoveAt = 0L;
    }

    /** @param forward true 면 다음 항목(스와이프 아래) */
    public void move(boolean forward) {
        long now = SystemClock.uptimeMillis();
        long since = lastMoveAt == 0L ? Long.MAX_VALUE : now - lastMoveAt;
        String command = forward ? "f" : "b";
        streak = command.equals(streakCommand) ? streak + 1 : 1;
        streakCommand = command;
        lastMoveAt = now;
        int steps = GuardPolicy.moveSteps(streak, since, RingHub.get(service).settings().isFastMode());

        if (scrollAssistant(forward)) {
            return;
        }
        for (int i = 0; i < steps; i++) {
            if (!moveOne(forward)) {
                break;
            }
        }
    }

    private boolean moveOne(boolean forward) {
        List<Rect> nodes = collect();
        if (nodes.isEmpty()) {
            return swipe(forward);
        }
        if (!sameAsCached(nodes)) {
            candidates = nodes;
            index = indexOfFocused(nodes);
            if (index < 0) {
                index = forward ? -1 : nodes.size();
            }
        }
        int next = index + (forward ? 1 : -1);
        if (next < 0 || next >= candidates.size()) {
            if (scrollPage(forward)) {
                return true;
            }
            next = forward ? 0 : candidates.size() - 1;
        }
        index = next;
        Rect bounds = candidates.get(index);
        return focusAt(bounds);
    }

    private boolean sameAsCached(List<Rect> nodes) {
        if (nodes.size() != candidates.size()) {
            return false;
        }
        for (int i = 0; i < nodes.size(); i++) {
            if (!nodes.get(i).equals(candidates.get(i))) {
                return false;
            }
        }
        return true;
    }

    private int indexOfFocused(List<Rect> nodes) {
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        if (root == null) {
            return -1;
        }
        try {
            AccessibilityNodeInfo focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
            if (focused == null) {
                focused = root.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY);
            }
            if (focused == null) {
                return -1;
            }
            Rect bounds = new Rect();
            focused.getBoundsInScreen(bounds);
            for (int i = 0; i < nodes.size(); i++) {
                if (nodes.get(i).equals(bounds)) {
                    return i;
                }
            }
            return -1;
        } finally {
            root.recycle();
        }
    }

    /** 후보 사각형 위치를 눌러 포커스를 옮긴다(포커스 액션이 없는 앱도 있어 위치 탭을 쓴다). */
    private boolean focusAt(Rect bounds) {
        AccessibilityNodeInfo node = nodeAt(bounds);
        if (node != null) {
            try {
                if (node.isFocusable() && node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)) {
                    return true;
                }
                if (node.isAccessibilityFocused()) {
                    return true;
                }
                node.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS);
            } finally {
                node.recycle();
            }
        }
        // 안경 앱들은 위치 기반 포커스가 더 확실하다.
        tap(bounds.centerX(), bounds.centerY());
        return true;
    }

    public void activate() {
        AccessibilityNodeInfo focused = focusedNode();
        if (focused != null) {
            try {
                AccessibilityNodeInfo clickable = findClickable(focused);
                if (clickable != null && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    clickable.recycle();
                    return;
                }
                Rect bounds = new Rect();
                focused.getBoundsInScreen(bounds);
                if (!bounds.isEmpty()) {
                    tap(bounds.centerX(), bounds.centerY());
                    return;
                }
            } finally {
                focused.recycle();
            }
        }
        if (index >= 0 && index < candidates.size()) {
            Rect bounds = candidates.get(index);
            tap(bounds.centerX(), bounds.centerY());
            return;
        }
        DisplayMetrics metrics = service.getResources().getDisplayMetrics();
        tap(metrics.widthPixels / 2f, metrics.heightPixels / 2f);
    }

    public void back() {
        if (NativeAssistant.get(service).stopRecordingIfAny()) {
            return;
        }
        if (!service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)) {
            DisplayMetrics metrics = service.getResources().getDisplayMetrics();
            swipeFrom(metrics.widthPixels * 0.25f, metrics.widthPixels * 0.85f, metrics.heightPixels * 0.5f);
        }
    }

    /** 네이티브 AI 대화 고정: 고정 안내가 떠 있으면 눌러 본다(펌웨어에 따라 길게 누르기). */
    public boolean pinAssistant() {
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        if (root == null) {
            return false;
        }
        try {
            if (!"com.rokid.os.sprite.assistserver".equals(String.valueOf(root.getPackageName()))) {
                return false;
            }
            List<AccessibilityNodeInfo> hints =
                    root.findAccessibilityNodeInfosByViewId("com.rokid.os.sprite.assistserver:id/id_tv_hold_tip");
            if (hints == null || hints.isEmpty()) {
                return false;
            }
            AccessibilityNodeInfo hint = hints.get(0);
            try {
                if (hint.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true;
                }
                Rect bounds = new Rect();
                hint.getBoundsInScreen(bounds);
                if (bounds.isEmpty()) {
                    return false;
                }
                longPress(bounds.centerX(), bounds.centerY());
                return true;
            } finally {
                hint.recycle();
            }
        } finally {
            root.recycle();
        }
    }

    /** AI 대화가 열려 있으면 스와이프를 대화 스크롤로 돌린다. */
    public boolean scrollAssistant(boolean forward) {
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        if (root == null) {
            return false;
        }
        try {
            if (!"com.rokid.os.sprite.assistserver".equals(String.valueOf(root.getPackageName()))) {
                return false;
            }
            List<AccessibilityNodeInfo> chat = root.findAccessibilityNodeInfosByViewId(
                    "com.rokid.os.sprite.assistserver:id/id_rv_ai_content");
            if (chat == null || chat.isEmpty()) {
                return false;
            }
            AccessibilityNodeInfo list = chat.get(0);
            try {
                boolean scrolled = list.performAction(forward
                        ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                        : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
                if (scrolled) {
                    return true;
                }
                Rect bounds = new Rect();
                list.getBoundsInScreen(bounds);
                if (bounds.isEmpty()) {
                    return false;
                }
                float x = bounds.centerX();
                float from = forward ? bounds.bottom - 40 : bounds.top + 40;
                float to = forward ? bounds.top + 40 : bounds.bottom - 40;
                verticalSwipe(x, from, to);
                return true;
            } finally {
                list.recycle();
            }
        } finally {
            root.recycle();
        }
    }

    // ------------------------------------------------------------ 노드 훑기

    private List<Rect> collect() {
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        if (root == null) {
            return Collections.emptyList();
        }
        List<Rect> out = new ArrayList<>();
        try {
            walk(root, out, new int[]{MAX_NODES});
        } finally {
            root.recycle();
        }
        out.sort(Comparator.comparingInt((Rect rect) -> rect.top).thenComparingInt(rect -> rect.left));
        return out;
    }

    private void walk(AccessibilityNodeInfo node, List<Rect> out, int[] budget) {
        if (node == null || budget[0]-- <= 0) {
            return;
        }
        if (node.isVisibleToUser() && (node.isClickable() || node.isFocusable())
                && !node.isEditable()) {
            Rect bounds = new Rect();
            node.getBoundsInScreen(bounds);
            if (bounds.width() >= MIN_SIZE && bounds.height() >= MIN_SIZE) {
                out.add(bounds);
            }
        }
        for (int i = 0; i < node.getChildCount() && budget[0] > 0; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                walk(child, out, budget);
                child.recycle();
            }
        }
    }

    private AccessibilityNodeInfo nodeAt(Rect target) {
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        if (root == null) {
            return null;
        }
        try {
            return findNodeByBounds(root, target, new int[]{MAX_NODES});
        } finally {
            root.recycle();
        }
    }

    private AccessibilityNodeInfo findNodeByBounds(AccessibilityNodeInfo node, Rect target, int[] budget) {
        if (node == null || budget[0]-- <= 0) {
            return null;
        }
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        if (bounds.equals(target) && node.isVisibleToUser()) {
            return AccessibilityNodeInfo.obtain(node);
        }
        for (int i = 0; i < node.getChildCount() && budget[0] > 0; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) {
                continue;
            }
            AccessibilityNodeInfo found = findNodeByBounds(child, target, budget);
            child.recycle();
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private AccessibilityNodeInfo focusedNode() {
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        if (root == null) {
            return null;
        }
        AccessibilityNodeInfo focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (focused == null) {
            focused = root.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY);
        }
        if (focused != null) {
            root.recycle();
            return focused;
        }
        if (index >= 0 && index < candidates.size()) {
            Rect bounds = candidates.get(index);
            root.recycle();
            return nodeAt(bounds);
        }
        root.recycle();
        return null;
    }

    private AccessibilityNodeInfo findClickable(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo current = AccessibilityNodeInfo.obtain(node);
        for (int depth = 0; depth < 6 && current != null; depth++) {
            if (current.isClickable()) {
                return current;
            }
            AccessibilityNodeInfo parent = current.getParent();
            current.recycle();
            current = parent;
        }
        return current;
    }

    private boolean scrollPage(boolean forward) {
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        if (root == null) {
            return false;
        }
        try {
            List<AccessibilityNodeInfo> scrollers =
                    root.findAccessibilityNodeInfosByViewId("");
            if (scrollers != null) {
                for (AccessibilityNodeInfo node : scrollers) {
                    node.recycle();
                }
            }
            return root.performAction(forward
                    ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
        } finally {
            root.recycle();
        }
    }

    // ------------------------------------------------------------ 제스처

    private boolean swipe(boolean forward) {
        DisplayMetrics metrics = service.getResources().getDisplayMetrics();
        float x = metrics.widthPixels * 0.5f;
        float from = forward ? metrics.heightPixels * 0.72f : metrics.heightPixels * 0.3f;
        float to = forward ? metrics.heightPixels * 0.3f : metrics.heightPixels * 0.72f;
        return verticalSwipe(x, from, to);
    }

    private boolean swipeFrom(float fromX, float toX, float y) {
        Path path = new Path();
        path.moveTo(fromX, y);
        path.lineTo(toX, y);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 140))
                .build();
        return service.dispatchGesture(gesture, null, null);
    }

    private boolean verticalSwipe(float x, float fromY, float toY) {
        Path path = new Path();
        path.moveTo(x, fromY);
        path.lineTo(x, toY);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 160))
                .build();
        return service.dispatchGesture(gesture, null, null);
    }

    private boolean tap(float x, float y) {
        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 60))
                .build();
        return service.dispatchGesture(gesture, null, null);
    }

    private boolean longPress(float x, float y) {
        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, LONG_PRESS_MS))
                .build();
        return service.dispatchGesture(gesture, null, null);
    }
}
