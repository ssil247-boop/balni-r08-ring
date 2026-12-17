package com.balni.r08ring;

import com.balni.r08ring.core.TextMetrics;

/**
 * 단위 테스트용 글자 폭 계산. 안드로이드 단위 테스트에는 java.awt 가 없어서, Noto Sans CJK KR 의
 * 글자 폭 비율(한글 1.0em, 영문 소문자 0.55em …)을 그대로 옮겨 결정적으로 계산한다.
 * 실제 폰트 파일로 재는 검사는 tools/hud/VerifyHud.java 가 담당한다.
 */
public final class ApproxMetrics implements TextMetrics {

    @Override
    public float width(String text, float sizePx, boolean bold) {
        if (text == null || text.isEmpty()) {
            return 0f;
        }
        float sum = 0f;
        for (int i = 0; i < text.length(); i++) {
            sum += factor(text.charAt(i));
        }
        return sum * sizePx * (bold ? 1.03f : 1.0f);
    }

    private static float factor(char c) {
        if (c >= 0xAC00 && c <= 0xD7A3) {
            return 1.0f;   // 한글 음절
        }
        if (c >= 0x3130 && c <= 0x318F) {
            return 0.6f;   // 한글 자모
        }
        if (c == ' ') {
            return 0.27f;
        }
        if (c >= '0' && c <= '9') {
            return 0.57f;
        }
        if (c >= 'A' && c <= 'Z') {
            return 0.67f;
        }
        if (c >= 'a' && c <= 'z') {
            return 0.55f;
        }
        switch (c) {
            case '%':
                return 0.9f;
            case '·':
                return 0.45f;
            case '…':
                return 1.0f;
            case '›':
                return 0.42f;
            case '●':
                return 1.0f;
            case '(':
            case ')':
            case '[':
            case ']':
                return 0.33f;
            case '.':
            case ',':
                return 0.28f;
            case '-':
                return 0.35f;
            case '/':
                return 0.3f;
            default:
                return 0.62f;
        }
    }
}
