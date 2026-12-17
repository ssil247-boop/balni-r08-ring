package com.balni.r08ring.core;

/** HUD 한 조각. 배경 상자와 글자를 따로 두어 겹침 검사가 정확해진다. */
public final class HudItem {

    public static final int TEXT = 0;
    public static final int BOX = 1;
    public static final int DIVIDER = 2;

    public static final int ALIGN_LEFT = 0;
    public static final int ALIGN_CENTER = 1;
    public static final int ALIGN_RIGHT = 2;

    public final int kind;
    public final int id;
    public final int left;
    public final int top;
    public final int right;
    public final int bottom;
    public final String text;
    public final float size;
    public final boolean bold;
    public final int align;
    public final boolean focused;
    public final boolean selected;
    public final boolean dimmed;
    /** 눌렀을 때 동작 키("connect", "row:0", "list:3", "extras", "guide"...). 없으면 null. */
    public final String action;

    private HudItem(int kind, int id, int left, int top, int right, int bottom, String text,
                    float size, boolean bold, int align, boolean focused, boolean selected,
                    boolean dimmed, String action) {
        this.kind = kind;
        this.id = id;
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
        this.text = text;
        this.size = size;
        this.bold = bold;
        this.align = align;
        this.focused = focused;
        this.selected = selected;
        this.dimmed = dimmed;
        this.action = action;
    }

    public static HudItem text(int id, int left, int top, int right, int bottom, String text,
                              float size, boolean bold, int align, boolean dimmed) {
        return new HudItem(TEXT, id, left, top, right, bottom, text, size, bold, align,
                false, false, dimmed, null);
    }

    public static HudItem box(int id, int left, int top, int right, int bottom, String action,
                              boolean focused, boolean selected) {
        return new HudItem(BOX, id, left, top, right, bottom, null, 0f, false, ALIGN_LEFT,
                focused, selected, false, action);
    }

    public static HudItem divider(int id, int left, int top, int right, int bottom) {
        return new HudItem(DIVIDER, id, left, top, right, bottom, null, 0f, false,
                ALIGN_LEFT, false, false, false, null);
    }

    public boolean isText() {
        return kind == TEXT;
    }

    public int width() {
        return right - left;
    }

    public int height() {
        return bottom - top;
    }

    public boolean contains(float x, float y) {
        return x >= left && x <= right && y >= top && y <= bottom;
    }

    public int centerY() {
        return (top + bottom) / 2;
    }

    public boolean overlapsText(HudItem other) {
        return left < other.right && other.left < right && top < other.bottom && other.top < bottom;
    }
}
