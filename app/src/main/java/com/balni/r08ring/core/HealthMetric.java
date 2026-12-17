package com.balni.r08ring.core;

/**
 * 수동 건강 측정 항목. 값(manualType/manualSub)은
 * Anezium/R08-Access-Bridge (Apache-2.0) ring-health 모듈의 검증된 프레임 정의를 따릅니다.
 */
public enum HealthMetric {
    HEART_RATE(0x01, 0x00, "심박수", "회/분"),
    SPO2(0x03, 0x25, "산소포화도", "%"),
    TEMPERATURE(0x0B, 0x25, "체온", "°C");

    public final int manualType;
    public final int manualSub;
    public final String label;
    public final String unit;

    HealthMetric(int manualType, int manualSub, String label, String unit) {
        this.manualType = manualType;
        this.manualSub = manualSub;
        this.label = label;
        this.unit = unit;
    }

    public static HealthMetric fromManualType(int type) {
        for (HealthMetric metric : values()) {
            if (metric.manualType == type) {
                return metric;
            }
        }
        return null;
    }

    public boolean isTemperature() {
        return this == TEMPERATURE;
    }

    /** 측정 응답 [opcode, type, error, raw] 을 사람이 읽는 값으로 바꾼다. */
    public String format(int raw) {
        if (isTemperature()) {
            double celsius = 20.0 + raw / 10.0;
            return String.format(java.util.Locale.US, "%.1f%s", celsius, unit);
        }
        return raw + unit;
    }

    public boolean isValidRaw(int raw) {
        switch (this) {
            case HEART_RATE:
                return raw > 0 && raw < 250;
            case SPO2:
                return raw >= 1 && raw <= 100;
            case TEMPERATURE:
            default:
                return raw > 0;
        }
    }
}
