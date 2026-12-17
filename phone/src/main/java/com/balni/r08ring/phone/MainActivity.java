package com.balni.r08ring.phone;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.balni.r08ring.spp.CallLog;
import com.balni.r08ring.spp.PhoneCallRoute;

import java.util.Locale;
import java.util.TimeZone;

/**
 * 폰 브릿지 화면 한 장 — ① 브릿지 켜기/끄기 ② 피클 앱 연결 테스트 ③ 마지막 안경 호출 시각.
 *
 * <p>안경 앱(Balni 스마트링 1.4)의 '피클 (음성 질문)' 을 반지로 누르면, 안경에 피클이 없을 때
 * 이 폰의 브릿지로 신호가 와서 폰의 피클이 열린다. 폰과 안경은 블루투스로 이미 짝지어져 있어야 한다.</p>
 */
public final class MainActivity extends Activity {

    private static final int REQ_PERMISSIONS = 20;
    private static final int BG = 0xFF0B0D0C;
    private static final int CARD = 0xFF161B18;
    private static final int ACCENT = 0xFF39D98A;
    private static final int TEXT = 0xFFF2F5F3;
    private static final int MUTED = 0xFF9AA79F;
    private static final int WARN = 0xFFFFC46B;

    private final Handler handler = new Handler(Looper.getMainLooper());

    private BridgePrefs prefs;
    private TextView statusView;
    private TextView lastView;
    private TextView resultView;
    private TextView overlayNote;
    private Button toggleButton;
    private Button testButton;
    private Button overlayButton;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            refresh();
            handler.postDelayed(this, 1000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new BridgePrefs(this);
        setContentView(buildScreen());
        requestMissingPermissions();
        if (prefs.enabled() && hasBluetoothPermission()) {
            PickleBridgeService.start(this);
        }
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
        handler.removeCallbacks(tick);
        handler.postDelayed(tick, 1000L);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(tick);
        super.onPause();
    }

    private View buildScreen() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(22);
        root.setPadding(pad, dp(28), pad, dp(28));
        scroll.addView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = text("Balni 피클 브릿지", 26, TEXT, true);
        root.addView(title);
        root.addView(text("반지로 안경을 톡 누르면 이 폰의 피클이 열립니다.", 15, MUTED, false), marginTop(6));

        statusView = text("", 16, TEXT, false);
        LinearLayout statusCard = card();
        statusCard.addView(statusView);
        root.addView(statusCard, marginTop(18));

        toggleButton = button("브릿지 끄기", ACCENT, 0xFF06120C, 60);
        toggleButton.setOnClickListener(v -> toggleBridge());
        root.addView(toggleButton, marginTop(14));

        testButton = button("피클 앱 연결 테스트", 0xFF24352C, TEXT, 64);
        testButton.setOnClickListener(v -> testPickle());
        root.addView(testButton, marginTop(12));

        resultView = text("", 14, MUTED, false);
        root.addView(resultView, marginTop(8));

        LinearLayout lastCard = card();
        lastCard.addView(text("마지막 안경 호출", 13, MUTED, false));
        lastView = text("없음", 18, TEXT, true);
        lastCard.addView(lastView, marginTop(4));
        root.addView(lastCard, marginTop(18));

        overlayNote = text("", 13, WARN, false);
        overlayNote.setVisibility(View.GONE);
        root.addView(overlayNote, marginTop(16));

        overlayButton = button("다른 앱 위에 표시 허용 (권장)", 0xFF3A2B10, WARN, 54);
        overlayButton.setVisibility(View.GONE);
        overlayButton.setOnClickListener(v -> {
            prefs.setOverlayAsked(true);
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } catch (RuntimeException exception) {
                Toast.makeText(this, "설정에서 '다른 앱 위에 표시'를 켜 주세요", Toast.LENGTH_LONG).show();
            }
        });
        root.addView(overlayButton, marginTop(10));

        root.addView(text("폰과 안경은 블루투스로 이미 짝지어져 있어야 합니다. "
                + "안경 앱은 Balni 스마트링 1.4 이상이어야 하고, 1~4터치 중 하나에 '피클 (음성 질문)'을 골라 두세요.",
                12, MUTED, false), marginTop(22));
        return scroll;
    }

    private void toggleBridge() {
        boolean enable = !prefs.enabled();
        if (enable && !hasBluetoothPermission()) {
            requestMissingPermissions();
            Toast.makeText(this, "블루투스 권한을 허용해 주세요", Toast.LENGTH_LONG).show();
            return;
        }
        prefs.setEnabled(enable);
        if (enable) {
            PickleBridgeService.start(this);
        } else {
            PickleBridgeService.stop(this);
        }
        refresh();
    }

    private void testPickle() {
        PickleCall.Result result = PickleCall.open(this);
        String label = CallLog.label(result.route);
        resultView.setTextColor(result.route.opened ? ACCENT : WARN);
        resultView.setText("테스트 결과: " + label + " (" + result.detail + ")");
        if (result.route == PhoneCallRoute.NONE) {
            resultView.setText("테스트 결과: 폰에 피클 앱을 찾지 못했습니다");
        }
    }

    private void refresh() {
        boolean enabled = prefs.enabled();
        boolean serviceUp = PickleBridgeService.running;
        toggleButton.setText(enabled ? "브릿지 끄기" : "브릿지 켜기");
        tint(toggleButton, enabled ? 0xFF24352C : ACCENT, enabled ? TEXT : 0xFF06120C);

        String glasses = prefs.glassesName();
        String who = glasses.isEmpty() ? "안경" : glasses;
        if (enabled && !hasBluetoothPermission()) {
            statusView.setText("블루투스 권한이 필요합니다 — 허용해 주세요");
            statusView.setTextColor(WARN);
        } else if (!enabled) {
            statusView.setText("브릿지 꺼짐 — 반지로 피클을 부르지 못합니다");
            statusView.setTextColor(WARN);
        } else if (!serviceUp) {
            statusView.setText("브릿지 준비 중…");
            statusView.setTextColor(MUTED);
        } else if (PickleBridgeService.clients > 0) {
            statusView.setText("켜짐 · " + who + " 연결됨");
            statusView.setTextColor(ACCENT);
        } else {
            statusView.setText("켜짐 · 안경 연결 대기 중");
            statusView.setTextColor(TEXT);
        }

        lastView.setText(CallLog.describe(prefs.lastCallAt(), prefs.lastCallRoute(),
                TimeZone.getDefault(), Locale.KOREAN));

        boolean canOverlay = PickleCall.canOpenFromBackground(this);
        overlayButton.setVisibility(canOverlay ? View.GONE : View.VISIBLE);
        overlayNote.setVisibility(canOverlay ? View.GONE : View.VISIBLE);
        if (!canOverlay) {
            overlayNote.setText("'다른 앱 위에 표시'가 꺼져 있으면 폰이 잠겨 있을 때 피클 화면이 바로 열리지 않고 "
                    + "알림으로 대신 뜹니다. 한 번만 허용해 두면 반지 터치로 바로 열립니다.");
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMISSIONS && prefs.enabled() && hasBluetoothPermission()) {
            PickleBridgeService.start(this);
        }
        refresh();
    }

    /** 안드로이드 12+ 는 블루투스 권한 없이는 SPP 서버(포그라운드 서비스)를 열 수 없다. */
    private boolean hasBluetoothPermission() {
        return Build.VERSION.SDK_INT < 31
                || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestMissingPermissions() {
        java.util.ArrayList<String> wanted = new java.util.ArrayList<>();
        if (Build.VERSION.SDK_INT >= 31
                && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            wanted.add(Manifest.permission.BLUETOOTH_CONNECT);
        }
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            wanted.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!wanted.isEmpty()) {
            requestPermissions(wanted.toArray(new String[0]), REQ_PERMISSIONS);
        }
    }

    private LinearLayout card() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        layout.setPadding(pad, pad, pad, pad);
        GradientDrawable background = new GradientDrawable();
        background.setColor(CARD);
        background.setCornerRadius(dp(14));
        background.setStroke(dp(1), 0xFF2A342E);
        layout.setBackground(background);
        return layout;
    }

    private Button button(String label, int background, int textColor, int heightDp) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(17);
        button.setAllCaps(false);
        button.setTextColor(textColor);
        button.setGravity(Gravity.CENTER);
        tint(button, background, textColor);
        button.setMinHeight(dp(heightDp));
        button.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(heightDp)));
        return button;
    }

    private void tint(Button button, int background, int textColor) {
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(background));
        button.setTextColor(textColor);
    }

    private TextView text(String content, int sizeSp, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(content);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        view.setTextColor(color);
        view.setLineSpacing(dp(3), 1f);
        if (bold) {
            view.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        }
        return view;
    }

    private LinearLayout.LayoutParams marginTop(int dpValue) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(dpValue);
        return params;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
