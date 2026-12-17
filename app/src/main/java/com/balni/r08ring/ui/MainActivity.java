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

import com.balni.r08ring.audio.RingSound;
import com.balni.r08ring.ble.RingBle;
import com.balni.r08ring.ble.RingHub;
import com.balni.r08ring.core.ExtraList;
import com.balni.r08ring.core.FocusNavigator;
import com.balni.r08ring.core.GestureRouter;
import com.balni.r08ring.core.HealthMetric;
import com.balni.r08ring.core.HudLayout;
import com.balni.r08ring.core.HudModel;
import com.balni.r08ring.core.HudScene;
import com.balni.r08ring.core.InputPolicy;
import com.balni.r08ring.core.KeyDebounce;
import com.balni.r08ring.core.KeyGesture;
import com.balni.r08ring.core.RingAction;
import com.balni.r08ring.core.RingSettings;
import com.balni.r08ring.core.SoundPlan;
import com.balni.r08ring.core.TextMetrics;
import com.balni.r08ring.core.ToneGen;
import com.balni.r08ring.input.KeyMap;
import com.balni.r08ring.input.MoveGate;
import com.balni.r08ring.service.PickleBridgeClient;
import com.balni.r08ring.service.RingA11yService;
import com.balni.r08ring.service.RingActions;
import com.balni.r08ring.service.RingDiagLog;
import com.balni.r08ring.service.RingKeepAliveService;
import com.balni.r08ring.service.SelfArmController;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 안경 화면 한 장으로 조작하는 메인 화면. */
public final class MainActivity extends Activity implements HudView.Listener, RingHub.Observer {

    private static final int REQ_PERMISSIONS = 10;
    private static final int REQ_BLUETOOTH_ON = 11;
    private static final int GUIDE_ACCESSIBILITY = 0;
    private static final int GUIDE_HIDE_SCREEN = 1;

    private final Handler handler = new Handler(Looper.getMainLooper());
    /**
     * 한 번의 쓸기가 두 갈래(키 + 터치 + 스크롤 축)로 들어와 커서가 두 칸 가는 것을 막는다.
     * 260ms 안에 들어온 두 번째 이동은 버린다(안경 터치패드는 한 번 쓸어도 스크롤 이벤트를
     * 여러 개 보내기 때문에 간격을 넉넉히 둔다).
     */
    private final MoveGate moveGate = new MoveGate();
    /** 같은 키가 떼진 뒤 60ms 안에 또 들어오는 중복(손가락이 떨려 다시 닿음)을 버린다. 1.6. */
    private final KeyDebounce keyDebounce = new KeyDebounce();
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
        // 다음 반지 터치 때 폰 피클이 곧바로 열리도록 미리 붙어 둔다(없으면 조용히 실패).
        PickleBridgeClient.get(this).preconnect();
        router = new GestureRouter(hub.settings());
        hud = new HudView(this);
        hud.setListener(this);
        setContentView(hud);
        // 첫 터치부터 확인음이 늦지 않게 파형을 미리 만들어 둔다.
        RingSound.get(this).preload();
        loadApps();
        requestMissingPermissions(false);
        hud.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> render());
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 앱 화면이 앞에 있으면 반지 키는 Activity 가 직접 다룬다(서비스는 양보).
        hub.setMainForeground(true);
        hub.addObserver(this);
        router = new GestureRouter(hub.settings());
        // 1.9 — 자동 유지(Self-arm)를 한 번 설치해 두었으면 앱을 열 때마다 워치독 생존을 확인한다.
        SelfArmController.onLaunch(this);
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
        // 앱을 나가면(홈·다른 앱·화면 꺼짐) 서비스가 반지 키를 받아 24시간 동작한다.
        hub.setMainForeground(false);
        hub.removeObserver(this);
    }

    @Override
    protected void onDestroy() {
        if (hub != null) {
            hub.setMainForeground(false);
        }
        super.onDestroy();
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
        // 배터리 값은 설정과 무관하게 늘 넘긴다 — 보일지 말지는 HudLayout 이 '반지 배터리 표시' 설정으로 정한다.
        // (예전에는 설정이 꺼져 있을 때 -1 을 넘겨서, 새 '반지 --%' 표기가 꺼진 설정에서도 뜰 수 있었다.)
        model.battery = hub.battery();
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
            case DIAG:
                // 1.8 — 최신 줄이 맨 위로 오게 뒤집어 보여 준다(안경에서는 위가 먼저 읽힌다).
                model.title = "진단 로그";
                List<String> logLines = RingDiagLog.read(this);
                String[] logLabels = new String[logLines.size()];
                for (int i = 0; i < logLines.size(); i++) {
                    logLabels[i] = logLines.get(logLines.size() - 1 - i);
                }
                model.listLabels = logLabels.length == 0 ? new String[]{"기록 없음"} : logLabels;
                model.message = "2터치 뒤로 · 누르면 새로 고침";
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
            // 목록 줄을 실행했을 때도 '먹었다'는 확인음(터치 확인음이 켜져 있을 때만).
            cue(ToneGen.Cue.CONFIRM);
        }
        render();
    }

    private void openScreen(HudModel.Screen next) {
        screen = next;
        scrollTop = 0;
        focusAction = HudLayout.PREFIX_LIST + 0;
        moveGate.reset();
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
                if (ExtraList.isDiag(id)) {
                    // 1.8 — 앱이 남긴 진단 로그를 안경에서 바로 본다.
                    openScreen(HudModel.Screen.DIAG);
                    return;
                }
                if (ExtraList.isSelfArm(id)) {
                    // 1.9 — 접근성 자동 유지(Self-arm): 로컬 ADB 로 셸 워치독 설치.
                    hub.setMessage("접근성 자동 유지 설정 중…");
                    render();
                    SelfArmController.arm(this, result -> {
                        hub.setMessage(result.message);
                        render();
                    });
                    return;
                }
                if (ExtraList.activate(hub.settings(), id)) {
                    hub.saveSettings();
                    hub.applyGuards();
                }
                break;
            }
            case DIAG:
                // 읽기 전용 화면 — 줄을 누르면(onHudAction → render) 최신 기록으로 다시 그려진다.
                break;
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
        // 1.8 — 안드로이드 8+ 표준인 startForegroundService 로 시작한다(백그라운드에서 죽지 않게).
        RingKeepAliveService.start(this);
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

    /**
     * 키 하나를 앱 화면 안에서 다룬다.
     *
     * <p>예전에는 "반지로 보이는 기기"에서 온 키만 받아서, ① 반지가 HID 키보드로 다시 붙어
     * 이름이 달라지면 미디어 키가 시스템으로 새어 <b>음악이 재생</b>되고, ② 안경 다리
     * 터치패드의 방향 키는 아예 무시되어 <b>커서가 움직이지 않았다</b>. 지금은</p>
     * <ul>
     *   <li>반지(이름 기준 넓은 판별 + BLE 로 붙은 이름 대조)에서 온 키 → 탭·콤보·홀드 규칙,</li>
     *   <li>방향/선택/뒤로 키 → 기기와 상관없이 커서 이동·선택·뒤로가기,</li>
     *   <li>그 밖의 미디어 키 → 기기와 상관없이 탭·스와이프로만 처리(시스템으로 넘기지 않음)</li>
     * </ul>
     * 으로 처리한다. 앱 화면 안에서는 반지/다리 키로 음악이 재생되거나 볼륨이 바뀌지 않는다.
     */
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event == null) {
            return super.dispatchKeyEvent(event);
        }
        int code = event.getKeyCode();
        if (!KeyMap.isMappedKey(code)) {
            return super.dispatchKeyEvent(event);
        }
        // 1.8 진단 로그 — 앱 화면 안에서 누른 반지 키도 남긴다(진단 로그 화면에서 바로 확인).
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
            RingDiagLog.key(this, code,
                    event.getDevice() == null ? null : event.getDevice().getName());
        }
        boolean ringInput = isRingInput(event.getDevice(), code);
        if (ringInput) {
            // 반지(또는 출처를 알 수 없는 입력)는 1~4터치·콤보·홀드 규칙을 그대로 쓴다.
            if (handleRingKey(event)) {
                return true;
            }
            return super.dispatchKeyEvent(event);
        }
        if (KeyMap.isNavKey(code)) {
            handleNavKey(event);
            return true;
        }
        if (KeyMap.isMediaKey(code)) {
            // 반지가 아닌 기기(안경 다리 버튼·미디어 리모컨)의 미디어 키도 재생으로 새지 않게
            // 탭·스와이프로 해석한다.
            handleRingKey(event);
            return true;
        }
        if (KeyMap.isTapKey(code) || KeyMap.isSwipeUpKey(code) || KeyMap.isSwipeDownKey(code)) {
            if (KeyMap.isVolumeOrPageKey(code)) {
                // 볼륨·페이지 키는 반지로 판별되지 않았으면 시스템에 그대로 둔다.
                return super.dispatchKeyEvent(event);
            }
            handleRingKey(event);
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    /**
     * 방향·선택·뒤로 키를 앱 화면 안의 커서로 바꾼다. 앱이 앞에 있을 때는 언제나
     * 포커스가 실제로 움직이도록 즉시 {@link #render()} 까지 부른다.
     */
    private void handleNavKey(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_UP || event.getAction() == KeyEvent.ACTION_MULTIPLE) {
            return;
        }
        if (event.getAction() != KeyEvent.ACTION_DOWN || event.getRepeatCount() > 0) {
            return;
        }
        switch (KeyMap.navCommand(event.getKeyCode())) {
            case KeyMap.CMD_FORWARD:
                moveFocus(true);
                break;
            case KeyMap.CMD_BACKWARD:
                moveFocus(false);
                break;
            case KeyMap.CMD_ACTIVATE:
                activateFocused();
                break;
            case KeyMap.CMD_BACK:
                goBack();
                break;
            default:
                break;
        }
    }

    /** 안경 다리 터치패드 스와이프 — 다음/이전 항목으로 커서를 옮긴다. */
    @Override
    public void onHudSwipe(boolean forward) {
        moveFocus(forward);
    }

    private boolean handleRingKey(KeyEvent event) {
        long now = SystemClock.uptimeMillis();
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (event.getRepeatCount() > 0) {
                // 길게 누르는 동안 반복해서 오는 DOWN 은 첫 DOWN 이 이미 처리했다.
                return true;
            }
            // 손가락이 떼지며 같은 키가 한 번 더 오거나(UP 직후 60ms 안), UP 없이 같은 DOWN 이
            // 또 오면 한 번의 누름으로 본다(1.6 — 서비스와 같은 규칙, core/KeyDebounce).
            if (keyDebounce.reject(event.getKeyCode(), false, now)) {
                return true;
            }
            downKey = event.getKeyCode();
            downAt = event.getEventTime();
            return true;
        }
        if (event.getAction() != KeyEvent.ACTION_UP) {
            return true;
        }
        if (keyDebounce.reject(event.getKeyCode(), true, now)) {
            return true;
        }
        // DOWN 없이 UP 만 들어오는 HID/AVRCP 입력도 짧은 탭·스와이프로 본다.
        boolean sawDown = downKey != KeyEvent.KEYCODE_UNKNOWN && event.getKeyCode() == downKey;
        long duration = sawDown ? event.getEventTime() - downAt : 0L;
        downKey = KeyEvent.KEYCODE_UNKNOWN;
        // 제스처 판단은 core/KeyGesture 한 곳에서 — 앱 밖(접근성 서비스)과 같은 규칙이다.
        switch (KeyGesture.of(event.getKeyCode(), sawDown, duration)) {
            case BACK:
                goBack();
                return true;
            case HOLD:
                handleResult(router.onHold(now));
                return true;
            case SWIPE_UP:
                handleResult(router.onSwipe(now, true));
                return true;
            case SWIPE_DOWN:
                handleResult(router.onSwipe(now, false));
                return true;
            case TAP:
                handleResult(router.onTap(now));
                return true;
            case NONE:
            default:
                return false;
        }
    }

    private void handleResult(GestureRouter.Result result) {
        if (result == null) {
            return;
        }
        RingSettings settings = hub.settings();
        ToneGen.Cue sound = SoundPlan.forKind(result.kind);
        if (sound != null) {
            cue(sound);
        }
        switch (result.kind) {
            case WAIT:
                // 창은 매번 새 마감 시각으로 다시 건다(두 번째 탭에서 타이머 연장).
                handler.removeCallbacks(flushRunnable);
                pendingFlush = true;
                long delay = Math.max(1L, router.deadline(SystemClock.uptimeMillis()) - SystemClock.uptimeMillis());
                handler.postDelayed(flushRunnable, delay);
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
            case BLOCKED:
            default:
                break;
        }
    }

    /** 설정에서 '터치 확인음'이 켜져 있을 때만 소리를 낸다. */
    private void cue(ToneGen.Cue sound) {
        if (hub == null || !hub.settings().isSoundFeedback()) {
            return;
        }
        RingSound.get(this).play(sound);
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
        // 같은 쓸기가 키·터치·스크롤 축으로 겹쳐 들어오면 여기서 한 번만 통과시킨다.
        if (!moveGate.allow(SystemClock.uptimeMillis())) {
            return;
        }
        FocusNavigator.Move move = FocusNavigator.next(scene, focusAction, forward, scrollTop);
        focusAction = move.focusAction;
        scrollTop = move.scrollTop;
        render();
    }

    private boolean isListScreen() {
        return screen == HudModel.Screen.EXTRAS || screen == HudModel.Screen.OPTIONS
                || screen == HudModel.Screen.APPS || screen == HudModel.Screen.DIAG;
    }

    private void goBack() {
        long now = SystemClock.uptimeMillis();
        if (now - lastBackAt < 400L) {
            return;
        }
        lastBackAt = now;
        if (screen == HudModel.Screen.DIAG) {
            // 로그는 부가기능에서 열었으므로 뒤로 가면 부가기능으로 돌아간다(맨 아래 줄에 커서).
            int last = Math.max(0, ExtraList.rows(hub.settings()).size() - 1);
            screen = HudModel.Screen.EXTRAS;
            scrollTop = last;
            focusAction = HudLayout.PREFIX_LIST + last;
            moveGate.reset();
            render();
            return;
        }
        if (screen != HudModel.Screen.MAIN) {
            screen = HudModel.Screen.MAIN;
            focusAction = HudLayout.ACTION_CONNECT;
            moveGate.reset();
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

    /**
     * 반지에서 온 입력인지. 이름이 R08 만이 아니라 SR08·QRing·Colmi 등이거나
     * ('SMART RING' 같은 낱말 함정은 RingMatcher 가 걸러 낸다), BLE 로 붙은 반지 이름과
     * 같은 HID 키보드 장치면 반지로 본다.
     */
    private boolean isRingInput(InputDevice device, int keyCode) {
        String name = device == null ? null : device.getName();
        boolean external = device == null
                || (name != null && name.toLowerCase(java.util.Locale.US).contains("virtual"))
                || isExternalDevice(device);
        // 앱 밖 접근성 서비스와 같은 기준(core/InputPolicy)을 쓴다.
        return InputPolicy.accepts(name, hub == null ? null : hub.deviceName(), external,
                keyCode, hub != null && hub.isConnected());
    }

    private static boolean isExternalDevice(InputDevice device) {
        try {
            return device.isExternal();
        } catch (RuntimeException exception) {
            return false;
        }
    }
}
