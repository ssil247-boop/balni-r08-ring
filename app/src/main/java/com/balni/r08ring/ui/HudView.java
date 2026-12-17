package com.balni.r08ring.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;

import com.balni.r08ring.core.HudItem;
import com.balni.r08ring.core.HudLayout;
import com.balni.r08ring.core.HudScene;
import com.balni.r08ring.input.SwipeInput;

/** HudLayout 이 계산한 사각형을 그대로 그리는 화면. */
public final class HudView extends View {

    public interface Listener {
        void onHudAction(String action);

        /** 안경 다리 터치패드 스와이프 — 다음(forward=true)/이전 항목으로. */
        void onHudSwipe(boolean forward);
    }

    private static final int BG = Color.parseColor("#0B0B0F");
    private static final int CARD = Color.parseColor("#15151B");
    private static final int CARD_FOCUS = Color.parseColor("#16281F");
    private static final int ACCENT = Color.parseColor("#39D98A");
    private static final int ACCENT_SOFT = Color.parseColor("#8FE3B0");
    private static final int TEXT = Color.parseColor("#F2F2F6");
    private static final int TEXT_DIM = Color.parseColor("#9A9AA6");
    private static final int TEXT_OFF = Color.parseColor("#6C6C79");
    private static final int WARN = Color.parseColor("#FFC46B");
    /** 포커스된 상자의 테두리 — 어두운 화면에서 확실히 보이게 흰색. */
    private static final int FOCUS_RIM = Color.WHITE;
    private static final float FOCUS_STROKE = 4.5f;
    private static final int ACCESS_BG = Color.parseColor("#2E2410");
    private static final int ACCESS_BG_FOCUS = Color.parseColor("#4A3814");
    private static final int ACCESS_RIM = Color.parseColor("#FFC46B");
    private static final int ACCESS_RIM_FOCUS = Color.parseColor("#FFE082");
    private static final int BUTTON_BG = Color.parseColor("#1C7A46");
    private static final int BUTTON_BG_FOCUS = Color.parseColor("#249658");

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final RectF barRect = new RectF();
    private final SwipeInput swipe = new SwipeInput();

    private HudScene scene;
    private Listener listener;

    public HudView(Context context) {
        super(context);
        init();
    }

    public HudView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        setFocusable(true);
        stroke.setStyle(Paint.Style.STROKE);
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void setScene(HudScene scene) {
        this.scene = scene;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.drawColor(BG);
        if (scene == null) {
            return;
        }
        for (HudItem item : scene.items) {
            if (item.kind == HudItem.BOX) {
                drawBox(canvas, item);
            } else if (item.kind == HudItem.DIVIDER) {
                paint.setColor(Color.parseColor("#2A2A33"));
                canvas.drawRect(item.left, item.top, item.right, item.bottom, paint);
            }
        }
        for (HudItem item : scene.items) {
            if (item.isText() && item.text != null && !item.text.isEmpty()) {
                drawText(canvas, item);
            }
        }
    }

    private void drawBox(Canvas canvas, HudItem item) {
        boolean pill = item.id == HudLayout.ID_MODE_PILL_BOX;
        boolean button = item.id == HudLayout.ID_CONNECT_BOX || item.id == HudLayout.ID_GUIDE_BOX;
        boolean access = item.id == HudLayout.ID_ACCESS_BOX;
        float radius = pill ? item.height() / 2f : Math.min(14f, item.height() / 3f);
        rect.set(item.left, item.top, item.right, item.bottom);
        if (access) {
            // 접근성 안내 — 평소엔 어둡게, 커서가 오면 밝은 주황 테두리로 확실히 띄운다.
            paint.setColor(item.focused ? ACCESS_BG_FOCUS : ACCESS_BG);
            canvas.drawRoundRect(rect, radius, radius, paint);
            stroke.setColor(item.focused ? ACCESS_RIM_FOCUS : ACCESS_RIM);
            stroke.setStrokeWidth(item.focused ? FOCUS_STROKE : 2.5f);
            canvas.drawRoundRect(rect, radius, radius, stroke);
            drawFocusBar(canvas, item, radius);
            return;
        }
        if (button) {
            paint.setColor(item.focused ? BUTTON_BG_FOCUS : BUTTON_BG);
            canvas.drawRoundRect(rect, radius, radius, paint);
            stroke.setColor(item.focused ? FOCUS_RIM : ACCENT);
            stroke.setStrokeWidth(item.focused ? FOCUS_STROKE : 2.5f);
            canvas.drawRoundRect(rect, radius, radius, stroke);
            drawFocusBar(canvas, item, radius);
            return;
        }
        if (pill) {
            paint.setColor(item.selected ? Color.parseColor("#1C7A46") : Color.parseColor("#232330"));
            canvas.drawRoundRect(rect, radius, radius, paint);
            stroke.setColor(item.selected ? ACCENT : Color.parseColor("#555566"));
            stroke.setStrokeWidth(1.6f);
            canvas.drawRoundRect(rect, radius, radius, stroke);
            return;
        }
        paint.setColor(item.focused ? CARD_FOCUS : CARD);
        canvas.drawRoundRect(rect, radius, radius, paint);
        if (item.focused) {
            stroke.setColor(FOCUS_RIM);
            stroke.setStrokeWidth(FOCUS_STROKE);
            canvas.drawRoundRect(rect, radius, radius, stroke);
            drawFocusBar(canvas, item, radius);
        } else if (item.selected) {
            stroke.setColor(Color.parseColor("#2E6E4C"));
            stroke.setStrokeWidth(1.6f);
            canvas.drawRoundRect(rect, radius, radius, stroke);
        }
    }

    /**
     * 포커스된 상자 왼쪽에 세로 막대를 그린다. 테두리만으로는 어두운 화면에서 커서 위치가
     * 잘 안 보이므로, 커서가 어디 있는지 한눈에 알 수 있게 표시를 하나 더 둔다.
     */
    private void drawFocusBar(Canvas canvas, HudItem item, float radius) {
        if (!item.focused) {
            return;
        }
        float barWidth = Math.max(4f, Math.min(7f, item.height() * 0.10f));
        float inset = Math.max(3f, item.height() * 0.12f);
        if (item.bottom - inset <= item.top + inset) {
            return;
        }
        float cx = item.left + inset + barWidth / 2f;
        barRect.set(cx - barWidth / 2f, item.top + inset, cx + barWidth / 2f, item.bottom - inset);
        paint.setColor(FOCUS_RIM);
        canvas.drawRoundRect(barRect, barWidth / 2f, barWidth / 2f, paint);
    }

    private void drawText(Canvas canvas, HudItem item) {
        paint.setTypeface(item.bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        paint.setTextSize(item.size);
        paint.setTextAlign(item.align == HudItem.ALIGN_CENTER
                ? Paint.Align.CENTER
                : item.align == HudItem.ALIGN_RIGHT ? Paint.Align.RIGHT : Paint.Align.LEFT);
        paint.setColor(colorFor(item));
        float measured = paint.measureText(item.text);
        // 안드로이드 폰트 폭이 계산과 조금 달라도 상자 밖으로 나가지 않게 살짝 줄인다.
        paint.setTextScaleX(measured > item.width() && measured > 0
                ? Math.max(0.6f, item.width() / measured) : 1f);
        Paint.FontMetrics fm = paint.getFontMetrics();
        float baseline = item.centerY() - (fm.ascent + fm.descent) / 2f;
        float x = item.align == HudItem.ALIGN_CENTER ? (item.left + item.right) / 2f
                : item.align == HudItem.ALIGN_RIGHT ? item.right : item.left;
        if (item.align == HudItem.ALIGN_RIGHT) {
            x = item.right - 1f;
        }
        canvas.drawText(item.text, x, baseline, paint);
        paint.setTextScaleX(1f);
    }

    private boolean isFocusedBox(int boxId) {
        HudItem box = scene == null ? null : scene.find(boxId);
        return box != null && box.focused;
    }

    private int colorFor(HudItem item) {
        switch (item.id) {
            case HudLayout.ID_STATUS:
                return item.text.startsWith("절전") ? WARN : TEXT;
            case HudLayout.ID_STATUS_RIGHT:
                return ACCENT_SOFT;
            case HudLayout.ID_MESSAGE:
            case HudLayout.ID_HINT:
                return TEXT_DIM;
            case HudLayout.ID_ALERT:
                return WARN;
            case HudLayout.ID_ACCESS_TEXT:
                return isFocusedBox(HudLayout.ID_ACCESS_BOX) ? Color.WHITE : WARN;
            case HudLayout.ID_CONNECT_TEXT:
            case HudLayout.ID_GUIDE_TEXT:
                return Color.WHITE;
            case HudLayout.ID_MODE_PILL_TEXT:
                return Color.parseColor("#EAFFF2");
            case HudLayout.ID_LIST_VALUE:
                return ACCENT_SOFT;
            case HudLayout.ID_TITLE:
            case HudLayout.ID_EXTRAS_LABEL:
            case HudLayout.ID_GUIDE_LINE:
                return TEXT;
            default:
                return item.dimmed ? TEXT_OFF : TEXT;
        }
    }

    // ------------------------------------------------------------ 터치

    /**
     * 안경 다리 터치패드는 화면 위 터치와 같은 {@code ACTION_DOWN → MOVE → UP} 으로 들어온다.
     * 임계치(56px)를 넘게 밀면 스와이프(커서 이동), 움직이지 않고 떼면 탭(항목 실행)이다.
     */
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                swipe.down(event.getX(), event.getY());
                return true;
            case MotionEvent.ACTION_MOVE: {
                int direction = swipe.move(event.getX(), event.getY());
                if (direction != SwipeInput.NONE && listener != null) {
                    listener.onHudSwipe(direction == SwipeInput.FORWARD);
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                int result = swipe.up(event.getX(), event.getY());
                if (result == SwipeInput.TAP && scene != null && listener != null) {
                    HudItem hit = scene.hitTest(event.getX(), event.getY());
                    if (hit != null) {
                        listener.onHudAction(hit.action);
                    }
                } else if (result == SwipeInput.FORWARD || result == SwipeInput.BACKWARD) {
                    if (listener != null) {
                        listener.onHudSwipe(result == SwipeInput.FORWARD);
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                swipe.cancel();
                return true;
            default:
                return true;
        }
    }

    /**
     * 터치패드가 손가락 대신 스크롤 축({@code AXIS_VSCROLL}, {@code AXIS_HSCROLL})으로
     * 보내는 경우에도 같은 방향 규칙으로 커서를 움직인다.
     */
    @Override
    public boolean onGenericMotionEvent(MotionEvent event) {
        if (event.getAction() != MotionEvent.ACTION_SCROLL) {
            return super.onGenericMotionEvent(event);
        }
        int source = event.getSource();
        boolean pointer = (source & InputDevice.SOURCE_CLASS_POINTER) != 0
                || source == InputDevice.SOURCE_TOUCHPAD;
        if (!pointer) {
            return super.onGenericMotionEvent(event);
        }
        int direction = SwipeInput.directionForScroll(
                event.getAxisValue(MotionEvent.AXIS_VSCROLL),
                event.getAxisValue(MotionEvent.AXIS_HSCROLL));
        if (direction == SwipeInput.NONE) {
            return super.onGenericMotionEvent(event);
        }
        if (listener != null) {
            listener.onHudSwipe(direction == SwipeInput.FORWARD);
        }
        return true;
    }
}
