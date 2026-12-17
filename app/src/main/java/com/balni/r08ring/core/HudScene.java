package com.balni.r08ring.core;

import java.util.ArrayList;
import java.util.List;

/** 한 화면을 그리는 데 필요한 모든 조각과 스크롤/포커스 정보. */
public final class HudScene {

    public final List<HudItem> items = new ArrayList<>();
    public final List<HudItem> focusables = new ArrayList<>();
    public int listTop;
    public int listBottom;
    public int rowHeight;
    public int visibleRows;
    public int firstIndex;
    public int totalRows;

    public HudItem find(int id) {
        for (HudItem item : items) {
            if (item.id == id) {
                return item;
            }
        }
        return null;
    }

    /** 누른 지점에 있는 상자(동작이 있는 것)를 찾는다. */
    public HudItem hitTest(float x, float y) {
        for (int i = items.size() - 1; i >= 0; i--) {
            HudItem item = items.get(i);
            if (item.kind == HudItem.BOX && item.action != null && item.contains(x, y)) {
                return item;
            }
        }
        return null;
    }

    public int focusIndexOf(String action) {
        if (action == null) {
            return -1;
        }
        for (int i = 0; i < focusables.size(); i++) {
            if (action.equals(focusables.get(i).action)) {
                return i;
            }
        }
        return -1;
    }
}
