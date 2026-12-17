package com.balni.r08ring.core;

/**
 * 안경 화면의 포커스 이동과 목록 스크롤을 한 곳에서 계산한다.
 * 화면(Activity)은 이 결과만 적용하므로, 스크롤이 걸린 목록에서도 포커스가 화면 밖으로
 * 나가지 않는지 테스트로 확인할 수 있다.
 */
public final class FocusNavigator {

    public static final class Move {
        public final String focusAction;
        public final int scrollTop;

        Move(String focusAction, int scrollTop) {
            this.focusAction = focusAction;
            this.scrollTop = scrollTop;
        }
    }

    private FocusNavigator() {
    }

    public static Move next(HudScene scene, String focusAction, boolean forward, int scrollTop) {
        if (scene == null || scene.focusables.isEmpty()) {
            return new Move(focusAction, scrollTop);
        }
        int size = scene.focusables.size();
        int index = scene.focusIndexOf(focusAction);
        int next = index < 0 ? 0 : index + (forward ? 1 : -1);

        boolean scrollableList = scene.totalRows > scene.visibleRows && scene.rowHeight > 0;
        int visible = Math.max(1, scene.visibleRows);
        int total = scene.totalRows;
        int first = scene.firstIndex;

        if (next < 0 || next >= size) {
            if (scrollableList) {
                int maxFirst = Math.max(0, total - visible);
                int newTop = Math.max(0, Math.min(maxFirst, scrollTop + (forward ? 1 : -1)));
                int target = forward ? Math.min(total - 1, newTop + visible - 1) : newTop;
                return new Move(HudLayout.PREFIX_LIST + target, newTop);
            }
            next = forward ? 0 : size - 1;
        }

        String focus = scene.focusables.get(next).action;
        int newTop = scrollTop;
        if (focus != null && focus.startsWith(HudLayout.PREFIX_LIST)) {
            int target = parseIndex(focus);
            if (target < first) {
                newTop = target;
            } else if (target >= first + visible) {
                newTop = target - visible + 1;
            }
        }
        return new Move(focus, newTop);
    }

    private static int parseIndex(String action) {
        try {
            return Integer.parseInt(action.substring(HudLayout.PREFIX_LIST.length()));
        } catch (RuntimeException exception) {
            return 0;
        }
    }
}
