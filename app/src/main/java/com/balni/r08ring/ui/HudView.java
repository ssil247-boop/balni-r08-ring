package com.balni.r08ring.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import com.balni.r08ring.core.HudItem;
import com.balni.r08ring.core.HudLayout;
import com.balni.r08ring.core.HudScene;

/** HudLayout 이 계산한 사각형을 그대로 그리는 화면. */
public final class HudView extends View {

    public interface Listener {
        void onHudAction(String action);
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

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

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
            // 접근성 안내 — 놓치지 않도록 경고색 테두리로 띄운다.
            paint.setColor(Color.parseColor("#2E2410"));
            canvas.drawRoundRect(rect, radius, radius, paint);
            stroke.setColor(WARN);
            stroke.setStrokeWidth(2.5f);
            canvas.drawRoundRect(rect, radius, radius, stroke);
            return;
        }
        if (button) {
            paint.setColor(Color.parseColor("#1C7A46"));
            canvas.drawRoundRect(rect, radius, radius, paint);
            stroke.setColor(ACCENT);
            stroke.setStrokeWidth(2.5f);
            canvas.drawRoundRect(rect, radius, radius, stroke);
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
            stroke.setColor(ACCENT);
            stroke.setStrokeWidth(2.5f);
            canvas.drawRoundRect(rect, radius, radius, stroke);
        } else if (item.selected) {
            stroke.setColor(Color.parseColor("#2E6E4C"));
            stroke.setStrokeWidth(1.6f);
            canvas.drawRoundRect(rect, radius, radius, stroke);
        }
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
                return WARN;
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

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_UP && scene != null && listener != null) {
            HudItem hit = scene.hitTest(event.getX(), event.getY());
            if (hit != null) {
                listener.onHudAction(hit.action);
                return true;
            }
        }
        return true;
    }
}
