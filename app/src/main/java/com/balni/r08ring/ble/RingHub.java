package com.balni.r08ring.ble;

import android.content.Context;

import com.balni.r08ring.core.AppPresence;
import com.balni.r08ring.core.HealthMetric;
import com.balni.r08ring.core.RingSettings;
import com.balni.r08ring.prefs.RingPrefs;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 앱 전체가 보는 반지 상태 한 곳. Activity(화면)와 접근성 서비스(입력 처리)가 같은
 * 설정·배터리·연결 상태를 본다.
 */
public final class RingHub implements RingBle.Listener {

    public interface Observer {
        void onHubChanged();
    }

    private static RingHub instance;

    public static synchronized RingHub get(Context context) {
        if (instance == null) {
            instance = new RingHub(context.getApplicationContext());
        }
        return instance;
    }

    private final Context context;
    private final RingPrefs prefs;
    private final RingBle ble;
    private final RingSettings settings;
    private final List<Observer> observers = new CopyOnWriteArrayList<>();
    /** 앱 화면이 앞에 있는지 — 포그라운드 서비스가 살아 있으면 프로세스 importance 로는 알 수 없다. */
    private final AppPresence presence = new AppPresence();

    private RingBle.State state = RingBle.State.DISCONNECTED;
    private int battery = -1;
    private boolean charging;
    private String detail = "연결 안 됨";
    private String healthText = "";
    private String message = "";
    private HealthMetric measuring;

    private RingHub(Context context) {
        this.context = context;
        prefs = new RingPrefs(context);
        settings = prefs.loadSettings();
        battery = prefs.lastBattery();
        charging = prefs.lastCharging();
        healthText = prefs.lastHealth();
        ble = new RingBle(context, this);
        // 지난번에 붙었던 반지가 있으면 앱을 켜자마자 스캔 없이 그 주소로 먼저 붙어 본다.
        ble.setTarget(prefs.lastAddress());
    }

    public Context context() {
        return context;
    }

    public RingSettings settings() {
        return settings;
    }

    public RingPrefs prefs() {
        return prefs;
    }

    /**
     * 앱 화면(MainActivity)이 앞에 있는지 알린다.
     *
     * <p>포그라운드 서비스({@code RingKeepAliveService})와 접근성 서비스가 살아 있는 동안에는 앱을
     * 나가도 프로세스가 '포그라운드'로 남기 때문에, 화면이 앞에 있는지는 Activity 의 수명 주기가
     * 직접 알려 줘야 정확하다. 이 값이 false 면 접근성 서비스가 반지 키를 직접 처리한다.</p>
     */
    public void setMainForeground(boolean value) {
        presence.setMainForeground(value);
    }

    public boolean isMainForeground() {
        return presence.isMainForeground();
    }

    public void saveSettings() {
        prefs.saveSettings(settings);
        notifyObservers();
    }

    public void addObserver(Observer observer) {
        if (!observers.contains(observer)) {
            observers.add(observer);
        }
    }

    public void removeObserver(Observer observer) {
        observers.remove(observer);
    }

    public void notifyObservers() {
        for (Observer observer : observers) {
            observer.onHubChanged();
        }
    }

    public void connect() {
        prefs.setWantConnected(true);
        ble.start();
        ble.setInputEnabled(settings.inputEnabled());
        ble.connect();
    }

    public void disconnect() {
        prefs.setWantConnected(false);
        ble.disconnect();
    }

    public boolean isConnected() {
        return state == RingBle.State.CONNECTED;
    }

    public RingBle.State state() {
        return state;
    }

    public int battery() {
        return battery;
    }

    public boolean charging() {
        return charging;
    }

    public String detail() {
        return detail;
    }

    /** BLE 로 붙은(또는 붙으려는) 반지 이름 — HID 키 입력 장치 이름과 대조할 때 쓴다. */
    public String deviceName() {
        return ble.deviceName();
    }

    public String healthText() {
        return healthText;
    }

    public String message() {
        return message;
    }

    /** 화면 아래 한 줄 안내(동작 결과 안내). */
    public void setMessage(String text) {
        message = text == null ? "" : text;
        notifyObservers();
    }

    public boolean isMeasuring() {
        return measuring != null;
    }

    /** 상시 작동 ↔ 절전. 절전이면 반지에도 터치 중지를 보낸다. */
    public boolean toggleAlwaysActive() {
        boolean always = settings.toggleAlwaysActive();
        prefs.saveSettings(settings);
        ble.setInputEnabled(always);
        if (always) {
            ble.applyAppType(com.balni.r08ring.core.RingProtocol.APP_TYPE_STABLE);
        } else {
            ble.touchOff();
        }
        notifyObservers();
        return always;
    }

    public boolean measure(HealthMetric metric) {
        if (!isConnected()) {
            healthText = metric.label + " 측정은 연결 후에 됩니다";
            notifyObservers();
            return false;
        }
        measuring = metric;
        healthText = metric.label + " 재는 중…";
        notifyObservers();
        boolean started = ble.measure(metric);
        if (!started) {
            measuring = null;
        }
        return started;
    }

    public void applyGuards() {
        // 서비스가 살아 있으면 가드 설정을 즉시 반영한다.
        com.balni.r08ring.service.RingA11yService service = com.balni.r08ring.service.RingA11yService.get();
        if (service != null) {
            service.refreshGuards();
        }
    }

    // ------------------------------------------------------------ RingBle.Listener

    @Override
    public void onState(RingBle.State state, String detail) {
        this.state = state;
        this.detail = detail;
        if (state == RingBle.State.CONNECTED) {
            prefs.saveAddress(ble.address());
        }
        notifyObservers();
    }

    @Override
    public void onBattery(int percent, boolean charging) {
        this.battery = percent;
        this.charging = charging;
        prefs.saveBattery(percent, charging);
        notifyObservers();
    }

    @Override
    public void onHealth(HealthMetric metric, int raw, boolean valid) {
        measuring = null;
        if (valid) {
            healthText = metric.label + " " + metric.format(raw);
            prefs.saveHealth(healthText);
        } else {
            healthText = metric.label + " 측정 실패 — 반지를 낀 손을 움직이지 마세요";
        }
        notifyObservers();
    }
}
