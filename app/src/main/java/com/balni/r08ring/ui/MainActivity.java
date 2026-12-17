package com.balni.r08ring.ui;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

import com.balni.r08ring.ble.RingBle;
import com.balni.r08ring.ble.RingHub;
import com.balni.r08ring.core.ExtraList;
import com.balni.r08ring.core.FocusNavigator;
import com.balni.r08ring.core.GestureRouter;
import com.balni.r08ring.core.HealthMetric;
import com.balni.r08ring.core.HudLayout;
import com.balni.r08ring.core.HudModel;
import com.balni.r08ring.core.HudScene;
import com.balni.r08ring.core.RingAction;
import com.balni.r08ring.core.RingSettings;
import com.balni.r08ring.core.TextMetrics;
import com.balni.r08ring.service.RingA11yService;
import com.balni.r08ring.service.RingActions;
import com.balni.r08ring.service.RingKeepAliveService;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 안경 화면 한 장으로 조작하는 메인 화면. */
public final class MainActivity extends Activity implements HudView.Listener, RingHub.Observer {

    private static final int REQ_PERMISSIONS = 10;
    private static final int REQ_BLUETOOTH_ON = 11;
    private static final int GUIDE_ACCESSIBILITY = 0;
    private static final int GUIDE_HIDE_SCREEN = 1;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<String> appPackages = new ArrayList<>();
    private final List<String> appLabels = new ArrayList<>();

    private HudView hud;
    private RingHub hub;
    private HudScene scene;
    private GestureRouter router;

    private HudModel.Screen screen = HudModel.Screen.MAIN;
    private String focusAction = HudLayout.ACTION_CONNECT;
    private int scrollTop;
    private int optionSlot = 3;
    private int guideKind = GUIDE_ACCESSIBILITY;
    private boolean pendingFlush;
    private boolean accessibilityPrompted;
    private boolean pendingConnectAfterAccessibility;
    private int downKey = KeyEvent.KEYCODE_UNKNOWN;
    private long downAt;
    private long lastBackAt;

    private final Runnable flushRunnable = () -> {
        pendingFlush = false;
        if (router != null) {
            handleResult(router.flush(SystemClock.uptimeMillis()));
        }
    };

    private final android.graphics.Paint measurePaint =
            new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

    private final TextMetrics metrics = (text, sizePx, bold) -> {
        if (text == null || text.isEmpty()) {
            return 0f;
        }
        measurePaint.setTypeface(bold ? android.graphics.Typeface.DEFAULT_BOLD : android.graphics.Typeface.DEFAULT);
        measurePaint.setTextSize(sizePx);
        return measurePaint.measureText(text);
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        hub = RingHub.get(this);
        router = new GestureRouter(hub.settings());
        hud = new HudView(this);
        hud.setListener(this);
        setContentView(hud);
        loadApps();
        requestMissingPermissions(false);
        hud.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> render());
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        hub.addObserver(this);
        router = new GestureRouter(hub.settings());
        // 설정에서 돌아오면 접근성 상태를 바로 다시 본다 — 켰으면 버튼이 사라지고 연결이 이어진다.
        if (isAccessibilityEnabled()) {
            accessibilityPrompted = false;
            if (screen == HudModel.Screen.GUIDE && guideKind == GUIDE_ACCESSIBILITY) {
                screen = HudModel.Screen.MAIN;
                focusAction = HudLayout.ACTION_CONNECT;
                hub.setMessage("접근성 켜짐 — 연결을 누르세요");
            }
            if (pendingConnectAfterAccessibility) {
                pendingConnectAfterAccessibility = false;
                if (!busyWithRing()) {
                    connectNow();
                }
            }
        }
        render();
    }

    @Override
    protected void onPause() {
        super.onPause();
        hub.removeObserver(this);
    }

    // ------------------------------------------------------------ 그리기

    @Override
    public void onHubChanged() {
        runOnUiThread(() -> {
            if (screen == HudModel.Screen.MAIN && accessibilityPrompted && isAccessibilityEnabled()) {
                // 접근성이 켜지면 안내 버튼을 즉시 지운다(셸 자동 복구 등으로 켜진 경우 포함).
                accessibilityPrompted = false;
                hub.setMessage("접근성 켜짐 — 이제 반지로 조작할 수 있습니다");
                return;
            }
            render();
        });
    }

    private HudModel buildModel() {
        HudModel model = new HudModel();
        model.screen = screen;
        model.link = convert(hub.state());
        if (model.link == HudModel.Link.ERROR) {
            // "연결 오류" 만 띄우지 않고, 왜 안 되는지(권한·미발견·서비스 없음)를 함께 보여 준다.
            model.linkDetail = hub.detail() == null ? "" : hub.detail();
        }
        model.battery = hub.settings().isBatteryInStatus() ? hub.battery() : -1;
        model.charging = hub.charging();
        model.settings = hub.settings();
        model.slotLabels = hub.settings().slotLabels(packageLabels());
        model.focusAction = focusAction;
        model.scrollTop = scrollTop;

        String message = hub.message();
        if (message == null || message.isEmpty()) {
            message = hub.healthText();
        }
        model.message = message == null ? "" : message;

        // 접근성이 꺼져 있으면 메인 화면에 큰 '접근성 켜기' 버튼을 띄운다(누르면 설정이 열린다).
        if (screen == HudModel.Screen.MAIN && !isAccessibilityEnabled()) {
            accessibilityPrompted = true;
            model.accessibilityPrompt = true;
            if (model.link != HudModel.Link.ERROR) {
                // 오류 사유 줄을 눌렀을 때 설정이 열리면 헷갈리므로 오류일 때는 붙이지 않는다.
                model.messageAction = HudLayout.ACTION_ACCESSIBILITY;
                if (model.message.isEmpty()) {
                    model.message = "접근성만 켜면 반지 조작이 됩니다";
                }
            }
        }

        switch (screen) {
            case OPTIONS:
                model.title = optionSlot + "터치 동작";
                model.listLabels = RingAction.labels();
                model.selectedIndex = indexOfAction(hub.settings().actionFor(optionSlot));
                model.message = "";
                break;
            case APPS:
                model.title = "앱 실행 고르기";
                model.listLabels = appLabels.toArray(new String[0]);
                model.message = "";
                break;
            case EXTRAS:
                model.title = "부가기능";
                List<ExtraList.Row> rows = ExtraList.rows(hub.settings());
                String[] labels = new String[rows.size()];
                String[] values = new String[rows.size()];
                boolean[] disabled = new boolean[rows.size()];
                for (int i = 0; i < rows.size(); i++) {
                    labels[i] = rows.get(i).label;
                    values[i] = rows.get(i).value;
                    disabled[i] = !rows.get(i).enabled;
                }
                model.listLabels = labels;
                model.listValues = values;
                model.listDisabled = disabled;
                break;
            case GUIDE:
                model.title = guideKind == GUIDE_ACCESSIBILITY ? "접근성 켜기" : "방해금지 허용";
                model.guideLines = guideKind == GUIDE_ACCESSIBILITY
                        ? new String[]{
                        "설정에서 'Balni 스마트링'을 켜 주세요.",
                        "켠 뒤 돌아오면 자동으로 이어집니다.",
                        "한 번만 하면 됩니다."}
                        : new String[]{
                        "설정에서 'Balni 스마트링'의 접근을 허용해 주세요.",
                        "화면 가리기(방해금지)에 필요합니다."};
                model.guideLabel = "설정 열기";
                break;
            case MAIN:
            default:
                break;
        }
        return model;
    }

    private void render() {
        HudModel model = buildModel();
        int width = hud.getWidth() > 0 ? hud.getWidth() : 480;
        int height = hud.getHeight() > 0 ? hud.getHeight() : 640;
        scene = HudLayout.build(model, width, height, metrics);
        if (scene.focusIndexOf(focusAction) < 0 && !scene.focusables.isEmpty()) {
            focusAction = scene.focusables.get(0).action;
        }
        hud.setScene(scene);
    }

    private Map<String, String> packageLabels() {
        Map<String, String> map = new HashMap<>();
        for (int i = 0; i < appPackages.size() && i < appLabels.size(); i++) {
            map.put(appPackages.get(i), appLabels.get(i));
        }
        return map;
    }

    private static HudModel.Link convert(RingBle.State state) {
        switch (state) {
            case CONNECTED:
                return HudModel.Link.CONNECTED;
            case SCANNING:
                return HudModel.Link.SCANNING;
            case CONNECTING:
                return HudModel.Link.CONNECTING;
            case ERROR:
                return HudModel.Link.ERROR;
            case DISCONNECTED:
            default:
                return HudModel.Link.DISCONNECTED;
        }
    }

    private static int indexOfAction(RingAction action) {
        RingAction[] values = RingAction.values();
        for (int i = 0; i < values.length; i++) {
            if (values[i] == action) {
                return i;
            }
        }
        return 0;
    }

    // ------------------------------------------------------------ 터치/동작

    @Override
    public void onHudAction(String action) {
        if (action == null) {
            return;
        }
        focusAction = action;
        if (HudLayout.ACTION_CONNECT.equals(action)) {
            toggleConnect();
        } else if (HudLayout.ACTION_SWITCH.equals(action)) {
            boolean always = hub.toggleAlwaysActive();
            hub.setMessage(always ? "상시 작동" : "절전 모드 — 반지 입력을 쉬는 중");
            render();
        } else if (HudLayout.ACTION_EXTRAS.equals(action)) {
            openScreen(HudModel.Screen.EXTRAS);
        } else if (HudLayout.ACTION_ACCESSIBILITY.equals(action)) {
            openAccessibilitySettings();
        } else if (HudLayout.ACTION_GUIDE.equals(action)) {
            openGuideSettings();
        } else if (action.startsWith(HudLayout.PREFIX_ROW)) {
            optionSlot = Integer.parseInt(action.substring(HudLayout.PREFIX_ROW.length()));
            openScreen(HudModel.Screen.OPTIONS);
        } else if (action.startsWith(HudLayout.PREFIX_LIST)) {
            int index = Integer.parseInt(action.substring(HudLayout.PREFIX_LIST.length()));
            activateListRow(index);
        }
        render();
    }

    private void openScreen(HudModel.Screen next) {
        screen = next;
        scrollTop = 0;
        focusAction = HudLayout.PREFIX_LIST + 0;
        render();
    }

    private void activateListRow(int index) {
        switch (screen) {
            case OPTIONS: {
                RingAction[] values = RingAction.values();
                if (index < 0 || index >= values.length) {
                    return;
                }
                hub.settings().setAction(optionSlot, values[index]);
                hub.saveSettings();
                hub.setMessage(optionSlot + "터치 → " + values[index].label);
                if (values[index] == RingAction.LAUNCH_APP) {
                    loadApps();
                    openScreen(HudModel.Screen.APPS);
                } else {
                    screen = HudModel.Screen.MAIN;
                    focusAction = HudLayout.PREFIX_ROW + optionSlot;
                }
                break;
            }
            case APPS: {
                if (index < 0 || index >= appPackages.size()) {
                    return;
                }
                String pkg = appPackages.get(index);
                hub.settings().setAction(optionSlot, RingAction.LAUNCH_APP);
                hub.settings().setPackage(optionSlot, pkg);
                hub.saveSettings();
                hub.setMessage(optionSlot + "터치 → " + appLabels.get(index) + " 실행");
                screen = HudModel.Screen.MAIN;
                focusAction = HudLayout.PREFIX_ROW + optionSlot;
                break;
            }
            case EXTRAS: {
                List<ExtraList.Row> rows = ExtraList.rows(hub.settings());
                if (index < 0 || index >= rows.size()) {
                    return;
                }
                String id = rows.get(index).id;
                if (ExtraList.isHealth(id)) {
                    HealthMetric metric = ExtraList.healthMetric(id);
                    hub.setMessage(metric.label + " 측정을 시작합니다");
                    hub.measure(metric);
                    render();
                    return;
                }
                if (ExtraList.ID_HIDE_SCREEN.equals(id)) {
                    RingActions.toggleHideScreen(this);
                    render();
                    return;
                }
                if (ExtraList.activate(hub.settings(), id)) {
                    hub.saveSettings();
                    hub.applyGuards();
                }
                break;
            }
            default:
                break;
        }
    }

    private void toggleConnect() {
        if (busyWithRing()) {
            hub.disconnect();
            stopService(new Intent(this, RingKeepAliveService.class));
            hub.setMessage("연결 해제");
            render();
            return;
        }
        if (!ensureBluetoothPermissions()) {
            return;
        }
        if (!ensureBluetoothOn()) {
            return;
        }
        connectNow();
        if (!isAccessibilityEnabled()) {
            accessibilityPrompted = true;
            guideKind = GUIDE_ACCESSIBILITY;
            screen = HudModel.Screen.GUIDE;
            focusAction = HudLayout.ACTION_GUIDE;
            hub.setMessage("접근성만 켜면 반지 조작이 됩니다");
        }
        render();
    }

    private boolean busyWithRing() {
        RingBle.State state = hub.state();
        return state == RingBle.State.CONNECTED || state == RingBle.State.CONNECTING
                || state == RingBle.State.SCANNING;
    }

    /** 반지 연결만 담당한다(접근성 안내 화면과 분리). */
    private void connectNow() {
        hub.connect();
        startService(new Intent(this, RingKeepAliveService.class));
        hub.setMessage("반지에 연결합니다");
        requestBatteryOptimizationOnce();
    }

    /**
     * 접근성 설정을 바로 연다. 안드로이드 보안상 앱이 대신 켜 줄 수는 없고(셸 권한이 있으면
     * AccessibilityFixer 가 조용히 시도), 사용자가 켜고 돌아오면 onResume 이 버튼을 지우고
     * 반지 연결을 이어 간다.
     */
    private void openAccessibilitySettings() {
        accessibilityPrompted = true;
        guideKind = GUIDE_ACCESSIBILITY;
        if (!busyWithRing()) {
            pendingConnectAfterAccessibility = true;
        }
        screen = HudModel.Screen.GUIDE;
        focusAction = HudLayout.ACTION_GUIDE;
        render();
        openGuideSettings();
    }

    private void openGuideSettings() {
        Intent intent = guideKind == GUIDE_ACCESSIBILITY
                ? new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                : RingActions.hideScreenSettings(this);
        try {
            startActivity(intent);
            if (guideKind != GUIDE_ACCESSIBILITY) {
                hub.setMessage("권한을 허용한 뒤 다시 눌러 주세요");
            }
        } catch (RuntimeException exception) {
            Toast.makeText(this, "설정을 열지 못했습니다", Toast.LENGTH_SHORT).show();
        }
    }

    // ------------------------------------------------------------ 키 입력

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        if (isMappedKey(code) && (isRingDevice(event.getDevice()) || event.getDevice() == null)) {
            if (handleRingKey(event)) {
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private boolean handleRingKey(KeyEvent event) {
        long now = SystemClock.uptimeMillis();
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (event.getRepeatCount() > 0) {
                return true;
            }
            downKey = event.getKeyCode();
            downAt = event.getEventTime();
            return true;
        }
        if (event.getAction() != KeyEvent.ACTION_UP) {
            return true;
        }
        if (event.getKeyCode() != downKey) {
            return true;
        }
        long duration = event.getEventTime() - downAt;
        downKey = KeyEvent.KEYCODE_UNKNOWN;
        int code = event.getKeyCode();
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
            goBack();
            return true;
        }
        boolean tapKey = isTapKey(code);
        boolean up = isSwipeUpKey(code);
        boolean down = isSwipeDownKey(code);
        if (!tapKey && !up && !down) {
            return false;
        }
        if (tapKey && duration >= RingA11yService.HOLD_MS) {
            handleResult(router.onHold(now));
            return true;
        }
        if (up || down) {
            handleResult(router.onSwipe(now, up));
            return true;
        }
        handleResult(router.onTap(now));
        return true;
    }

    private void handleResult(GestureRouter.Result result) {
        if (result == null) {
            return;
        }
        RingSettings settings = hub.settings();
        switch (result.kind) {
            case WAIT:
                if (!pendingFlush) {
                    pendingFlush = true;
                    long delay = Math.max(1L, router.deadline(SystemClock.uptimeMillis()) - SystemClock.uptimeMillis());
                    handler.postDelayed(flushRunnable, delay);
                }
                break;
            case SLOT: {
                RingAction action = settings.actionFor(result.tapCount);
                if (action == RingAction.SELECT) {
                    activateFocused();
                } else if (action == RingAction.BACK) {
                    goBack();
                } else {
                    RingActions.run(this, action, settings.launchPackageFor(result.tapCount));
                    render();
                }
                break;
            }
            case COMBO_UP:
                RingActions.runCombo(this, settings.comboUp());
                break;
            case COMBO_DOWN:
                RingActions.runCombo(this, settings.comboDown());
                break;
            case HOLD:
                RingActions.runHold(this, settings.holdAction());
                render();
                break;
            case MOVE_FORWARD:
                moveFocus(true);
                break;
            case MOVE_BACKWARD:
                moveFocus(false);
                break;
            default:
                break;
        }
    }

    private void activateFocused() {
        if (scene == null) {
            return;
        }
        int index = scene.focusIndexOf(focusAction);
        if (index < 0 && !scene.focusables.isEmpty()) {
            index = 0;
        }
        if (index >= 0) {
            String action = scene.focusables.get(index).action;
            onHudAction(action);
        }
    }

    private void moveFocus(boolean forward) {
        if (scene == null || scene.focusables.isEmpty()) {
            return;
        }
        FocusNavigator.Move move = FocusNavigator.next(scene, focusAction, forward, scrollTop);
        focusAction = move.focusAction;
        scrollTop = move.scrollTop;
        render();
    }

    private boolean isListScreen() {
        return screen == HudModel.Screen.EXTRAS || screen == HudModel.Screen.OPTIONS
                || screen == HudModel.Screen.APPS;
    }

    private void goBack() {
        long now = SystemClock.uptimeMillis();
        if (now - lastBackAt < 400L) {
            return;
        }
        lastBackAt = now;
        if (screen != HudModel.Screen.MAIN) {
            screen = HudModel.Screen.MAIN;
            focusAction = HudLayout.ACTION_CONNECT;
            render();
            return;
        }
        moveTaskToBack(true);
    }

    @Override
    public void onBackPressed() {
        goBack();
    }

    // ------------------------------------------------------------ 권한/자동 복구

    private boolean ensureBluetoothPermissions() {
        List<String> missing = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 31) {
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.BLUETOOTH_SCAN);
            }
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.BLUETOOTH_CONNECT);
            }
        } else if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (!missing.isEmpty()) {
            requestPermissions(missing.toArray(new String[0]), REQ_PERMISSIONS);
            hub.setMessage("블루투스 권한을 허용해 주세요");
            return false;
        }
        return true;
    }

    private void requestMissingPermissions(boolean quiet) {
        List<String> missing = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (Build.VERSION.SDK_INT >= 31) {
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.BLUETOOTH_SCAN);
            }
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                missing.add(Manifest.permission.BLUETOOTH_CONNECT);
            }
        }
        if (!missing.isEmpty() && !quiet) {
            requestPermissions(missing.toArray(new String[0]), REQ_PERMISSIONS);
        }
    }

    private boolean ensureBluetoothOn() {
        android.bluetooth.BluetoothManager manager =
                (android.bluetooth.BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
        if (manager != null && manager.getAdapter() != null && manager.getAdapter().isEnabled()) {
            return true;
        }
        try {
            startActivityForResult(new Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE),
                    REQ_BLUETOOTH_ON);
        } catch (RuntimeException ignored) {
            hub.setMessage("블루투스를 켜 주세요");
        }
        return false;
    }

    private void requestBatteryOptimizationOnce() {
        PowerManager manager = (PowerManager) getSystemService(POWER_SERVICE);
        if (manager == null || manager.isIgnoringBatteryOptimizations(getPackageName())) {
            return;
        }
        try {
            startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())));
        } catch (RuntimeException ignored) {
            // 안경에 이 화면이 없으면 넘어간다.
        }
    }

    private boolean isAccessibilityEnabled() {
        String enabled = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null) {
            return false;
        }
        String expected = getPackageName() + "/" + RingA11yService.class.getName();
        String shortForm = getPackageName() + "/.service.RingA11yService";
        return enabled.contains(expected) || enabled.contains(shortForm);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_PERMISSIONS) {
            boolean granted = grantResults.length > 0;
            for (int result : grantResults) {
                if (result != PackageManager.PERMISSION_GRANTED) {
                    granted = false;
                }
            }
            if (granted) {
                toggleConnect();
            } else {
                hub.setMessage("권한이 없으면 반지에 연결할 수 없습니다");
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_BLUETOOTH_ON) {
            if (resultCode == RESULT_OK) {
                toggleConnect();
            } else {
                hub.setMessage("블루투스가 꺼져 있습니다");
            }
        }
    }

    // ------------------------------------------------------------ 앱 목록

    private void loadApps() {
        appPackages.clear();
        appLabels.clear();
        PackageManager manager = getPackageManager();
        Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> resolved = manager.queryIntentActivities(intent, 0);
        if (resolved == null) {
            return;
        }
        List<ResolveInfo> sorted = new ArrayList<>(resolved);
        sorted.sort((a, b) -> String.valueOf(a.loadLabel(manager))
                .compareToIgnoreCase(String.valueOf(b.loadLabel(manager))));
        for (ResolveInfo info : sorted) {
            String pkg = info.activityInfo.packageName;
            if (pkg.equals(getPackageName()) || appPackages.contains(pkg)) {
                continue;
            }
            appPackages.add(pkg);
            appLabels.add(String.valueOf(info.loadLabel(manager)));
            if (appPackages.size() >= 60) {
                break;
            }
        }
        if (appPackages.isEmpty()) {
            appPackages.addAll(Collections.singletonList(""));
            appLabels.add("설치된 앱이 없습니다");
        }
    }

    // ------------------------------------------------------------ 키 분류

    private static boolean isRingDevice(InputDevice device) {
        if (device == null || device.getName() == null) {
            return false;
        }
        String upper = device.getName().toUpperCase(Locale.US);
        return upper.contains("R08") || upper.contains("SMART RING");
    }

    private static boolean isTapKey(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY:
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_SPACE:
                return true;
            default:
                return false;
        }
    }

    private static boolean isSwipeUpKey(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS:
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_PAGE_UP:
            case KeyEvent.KEYCODE_VOLUME_UP:
                return true;
            default:
                return false;
        }
    }

    private static boolean isSwipeDownKey(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_MEDIA_NEXT:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_PAGE_DOWN:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
                return true;
            default:
                return false;
        }
    }

    private static boolean isMappedKey(int code) {
        return isTapKey(code) || isSwipeUpKey(code) || isSwipeDownKey(code)
                || code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE;
    }
}
