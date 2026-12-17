package com.balni.r08ring.prefs;

import android.content.Context;
import android.content.SharedPreferences;

import com.balni.r08ring.core.RingSettings;

import java.util.HashMap;
import java.util.Map;

/** 설정·연결 의향·마지막 측정값 저장. */
public final class RingPrefs {

    private static final String PREFS = "balni_r08_ring";
    private static final String KEY_WANT_CONNECTED = "want_connected";
    private static final String KEY_LAST_BATTERY = "last_battery";
    private static final String KEY_LAST_CHARGING = "last_charging";
    private static final String KEY_LAST_HEALTH = "last_health";
    private static final String KEY_LAST_HEALTH_AT = "last_health_at";
    private static final String KEY_LAST_ADDRESS = "last_ring_address";

    private final SharedPreferences prefs;

    public RingPrefs(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public RingSettings loadSettings() {
        Map<String, String> raw = new HashMap<>();
        for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
            if (entry.getValue() instanceof String) {
                raw.put(entry.getKey(), (String) entry.getValue());
            }
        }
        return RingSettings.fromMap(raw);
    }

    public void saveSettings(RingSettings settings) {
        SharedPreferences.Editor editor = prefs.edit();
        for (Map.Entry<String, String> entry : settings.toMap().entrySet()) {
            editor.putString(entry.getKey(), entry.getValue());
        }
        editor.apply();
    }

    public boolean wantConnected() {
        return prefs.getBoolean(KEY_WANT_CONNECTED, false);
    }

    public void setWantConnected(boolean value) {
        prefs.edit().putBoolean(KEY_WANT_CONNECTED, value).apply();
    }

    /** 한 번이라도 붙었던 반지 주소. 앱을 다시 켜면 스캔 없이 이 주소로 먼저 붙어 본다. */
    public String lastAddress() {
        return prefs.getString(KEY_LAST_ADDRESS, "");
    }

    public void saveAddress(String address) {
        if (address == null || address.isEmpty()) {
            return;
        }
        prefs.edit().putString(KEY_LAST_ADDRESS, address).apply();
    }

    public int lastBattery() {
        return prefs.getInt(KEY_LAST_BATTERY, -1);
    }

    public boolean lastCharging() {
        return prefs.getBoolean(KEY_LAST_CHARGING, false);
    }

    public void saveBattery(int percent, boolean charging) {
        prefs.edit().putInt(KEY_LAST_BATTERY, percent).putBoolean(KEY_LAST_CHARGING, charging).apply();
    }

    public String lastHealth() {
        return prefs.getString(KEY_LAST_HEALTH, "");
    }

    public void saveHealth(String text) {
        prefs.edit()
                .putString(KEY_LAST_HEALTH, text)
                .putLong(KEY_LAST_HEALTH_AT, System.currentTimeMillis())
                .apply();
    }
}
