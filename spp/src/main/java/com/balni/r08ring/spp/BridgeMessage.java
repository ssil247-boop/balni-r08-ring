package com.balni.r08ring.spp;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * SPP 한 줄 메시지. 종류({@code t})·상관 id({@code id})·보낸 시각({@code ts})이 늘 있고,
 * 나머지는 종류마다 다른 평평한 값이다.
 *
 * <p>{@link #parse(String)} 는 우리가 아는 버전(v=1)의 JSON 만 받아들인다. 모르는 종류는
 * 받아들이되 {@link SppProto#isKnownType(String)} 로 걸러 무시한다(앞으로 종류가 늘어도
 * 옛 앱이 죽지 않게).</p>
 */
public final class BridgeMessage {

    public static final String KEY_VERSION = "v";
    public static final String KEY_TYPE = "t";
    public static final String KEY_ID = "id";
    public static final String KEY_TS = "ts";
    public static final String KEY_ROLE = "role";
    public static final String KEY_NAME = "name";
    public static final String KEY_APP_CODE = "code";
    public static final String KEY_APP_VERSION = "ver";
    public static final String KEY_SOURCE = "src";
    public static final String KEY_OK = "ok";
    public static final String KEY_ROUTE = "route";
    public static final String KEY_DETAIL = "detail";

    private final LinkedHashMap<String, Object> fields;
    private final String type;
    private final String id;
    private final long ts;

    private BridgeMessage(LinkedHashMap<String, Object> fields, String type, String id, long ts) {
        this.fields = fields;
        this.type = type;
        this.id = id;
        this.ts = ts;
    }

    // ---- 만들기 ----

    public static BridgeMessage build(String type, String id, long ts, Object... pairs) {
        LinkedHashMap<String, Object> map = new LinkedHashMap<>();
        map.put(KEY_VERSION, SppProto.VERSION);
        map.put(KEY_TYPE, type);
        map.put(KEY_ID, id == null ? "" : id);
        map.put(KEY_TS, ts);
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            String key = String.valueOf(pairs[i]);
            Object value = pairs[i + 1];
            if (KEY_VERSION.equals(key) || KEY_TYPE.equals(key) || KEY_ID.equals(key) || KEY_TS.equals(key)) {
                continue;
            }
            if (value != null) {
                map.put(key, value);
            }
        }
        return new BridgeMessage(map, type, id == null ? "" : id, ts);
    }

    /** 안경 → 폰: 연결 직후 내 이름·버전을 알린다. */
    public static BridgeMessage hello(String id, long ts, String name, int appCode, String appVersion) {
        return build(SppProto.T_HELLO, id, ts,
                KEY_ROLE, SppProto.ROLE_GLASSES,
                KEY_NAME, name,
                KEY_APP_CODE, appCode,
                KEY_APP_VERSION, appVersion);
    }

    /** 폰 → 안경: 브릿지가 살아 있다. */
    public static BridgeMessage welcome(String id, long ts, int appCode, String appVersion) {
        return build(SppProto.T_WELCOME, id, ts,
                KEY_ROLE, SppProto.ROLE_PHONE,
                KEY_APP_CODE, appCode,
                KEY_APP_VERSION, appVersion);
    }

    /** 안경 → 폰: 피클을 불러 달라. */
    public static BridgeMessage pickleCall(String id, long ts, String source) {
        return build(SppProto.T_PICKLE_CALL, id, ts, KEY_SOURCE, source);
    }

    /** 폰 → 안경: 불러 본 결과. */
    public static BridgeMessage callResult(String id, long ts, PhoneCallRoute route, String detail) {
        return build(SppProto.T_CALL_RESULT, id, ts,
                KEY_OK, route.opened,
                KEY_ROUTE, route.wire,
                KEY_DETAIL, detail);
    }

    public static BridgeMessage ping(String id, long ts) {
        return build(SppProto.T_PING, id, ts);
    }

    public static BridgeMessage pong(String id, long ts) {
        return build(SppProto.T_PONG, id, ts);
    }

    public static String newId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    // ---- 읽기 ----

    /** 잘못된 줄이면 null. */
    public static BridgeMessage parse(String line) {
        Map<String, Object> raw = FlatJson.read(line);
        if (raw == null) {
            return null;
        }
        Object type = raw.get(KEY_TYPE);
        if (!(type instanceof String)) {
            return null;
        }
        String typeText = (String) type;
        if (typeText.isEmpty() || typeText.length() > 32) {
            return null;
        }
        Object version = raw.get(KEY_VERSION);
        if (!(version instanceof Number) || ((Number) version).intValue() != SppProto.VERSION) {
            return null;
        }
        Object id = raw.get(KEY_ID);
        Object ts = raw.get(KEY_TS);
        return new BridgeMessage(new LinkedHashMap<>(raw), typeText,
                id instanceof String ? (String) id : "",
                ts instanceof Number ? ((Number) ts).longValue() : 0L);
    }

    public String type() {
        return type;
    }

    public String id() {
        return id;
    }

    public long ts() {
        return ts;
    }

    public boolean isKnown() {
        return SppProto.isKnownType(type);
    }

    public String toLine() {
        return FlatJson.write(fields);
    }

    public boolean has(String key) {
        return fields.containsKey(key);
    }

    public String text(String key, String fallback) {
        Object value = fields.get(key);
        return value instanceof String ? (String) value : fallback;
    }

    public long number(String key, long fallback) {
        Object value = fields.get(key);
        return value instanceof Number ? ((Number) value).longValue() : fallback;
    }

    public boolean flag(String key) {
        return Boolean.TRUE.equals(fields.get(key));
    }

    public String role() {
        return text(KEY_ROLE, "");
    }

    public String name() {
        return text(KEY_NAME, "");
    }

    public int appCode() {
        return (int) number(KEY_APP_CODE, 0L);
    }

    public String appVersion() {
        return text(KEY_APP_VERSION, "");
    }

    public String source() {
        return text(KEY_SOURCE, "");
    }

    public boolean ok() {
        return flag(KEY_OK);
    }

    public String detail() {
        return text(KEY_DETAIL, "");
    }

    public PhoneCallRoute route() {
        return PhoneCallRoute.fromWire(text(KEY_ROUTE, ""));
    }

    public Map<String, Object> fields() {
        return new LinkedHashMap<>(fields);
    }

    @Override
    public String toString() {
        return toLine();
    }
}
