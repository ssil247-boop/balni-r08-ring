package com.balni.r08ring.core;

/** 화면에 그릴 글자의 폭을 재는 최소 인터페이스. 안드로이드 Paint 와 테스트용 폰트가 각각 구현한다. */
public interface TextMetrics {
    float width(String text, float sizePx, boolean bold);
}
