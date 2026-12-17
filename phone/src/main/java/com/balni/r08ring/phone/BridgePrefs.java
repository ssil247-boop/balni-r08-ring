package com.balni.r08ring.phone;

import android.content.Context;
import android.content.SharedPreferences;

import com.balni.r08ring.spp.PhoneCallRoute;

/** 폰 브릿지 설정·마지막 호출 기록. */
public final class BridgePrefs {

    private static final String PREFS = "balni_pickle_bridge";
    private static final String KEY_ENABLED = "bridge_enabled";
    private static final String KEY_GLASSES_NAME = "glasses_name";
    private static final String KEY_GLASSES_CODE = "glasses_code";
    private static final String KEY_GLASSES_VERSION = "glasses_version";
    private static final String KEY_LAST_HELLO = "last_hello_at";
    private static final String KEY_LAST_CALL_AT = "last_call_at";
    private static final String KEY_LAST_CALL_ROUTE = "last_call_route";
    private static final String KEY_LAST_CALL_DETAIL = "last_call_detail";
    private static final String KEY_OVERLAY_ASKED = "overlay_asked";

    private final SharedPreferences prefs;

    public BridgePrefs(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** 브릿지는 기본으로 켜 둔다(부팅하면 스스로 다시 시작). */
    public boolean enabled() {
        return prefs.getBoolean(KEY_ENABLED, true);
    }

    public void setEnabled(boolean value) {
        prefs.edit().putBoolean(KEY_ENABLED, value).apply();
    }

    public void saveGlasses(String name, int code, String version, long at) {
        prefs.edit()
                .putString(KEY_GLASSES_NAME, name == null ? "" : name)
                .putInt(KEY_GLASSES_CODE, code)
                .putString(KEY_GLASSES_VERSION, version == null ? "" : version)
                .putLong(KEY_LAST_HELLO, at)
                .apply();
    }

    public String glassesName() {
        return prefs.getString(KEY_GLASSES_NAME, "");
    }

    public int glassesCode() {
        return prefs.getInt(KEY_GLASSES_CODE, 0);
    }

    public String glassesVersion() {
        return prefs.getString(KEY_GLASSES_VERSION, "");
    }

    public long lastHelloAt() {
        return prefs.getLong(KEY_LAST_HELLO, 0L);
    }

    public void saveCall(long at, PhoneCallRoute route, String detail) {
        prefs.edit()
                .putLong(KEY_LAST_CALL_AT, at)
                .putString(KEY_LAST_CALL_ROUTE, route == null ? PhoneCallRoute.NONE.wire : route.wire)
                .putString(KEY_LAST_CALL_DETAIL, detail == null ? "" : detail)
                .apply();
    }

    public long lastCallAt() {
        return prefs.getLong(KEY_LAST_CALL_AT, 0L);
    }

    public PhoneCallRoute lastCallRoute() {
        return PhoneCallRoute.fromWire(prefs.getString(KEY_LAST_CALL_ROUTE, ""));
    }

    public String lastCallDetail() {
        return prefs.getString(KEY_LAST_CALL_DETAIL, "");
    }

    public boolean overlayAsked() {
        return prefs.getBoolean(KEY_OVERLAY_ASKED, false);
    }

    public void setOverlayAsked(boolean value) {
        prefs.edit().putBoolean(KEY_OVERLAY_ASKED, value).apply();
    }
}
