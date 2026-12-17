package com.balni.r08ring.spp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

/** 평평한 JSON 한 줄 — 쓰기·읽기·깨진 줄 거르기. */
public class FlatJsonTest {

    @Test
    public void roundTripKeepsKoreanAndEscapes() {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("t", "pickle_call");
        fields.put("msg", "따옴표\"와 역슬래시\\, 줄바꿈\n탭\t");
        fields.put("ok", Boolean.TRUE);
        fields.put("n", 17L);
        String line = FlatJson.write(fields);

        Map<String, Object> back = FlatJson.read(line);
        assertEquals("pickle_call", back.get("t"));
        assertEquals("따옴표\"와 역슬래시\\, 줄바꿈\n탭\t", back.get("msg"));
        assertEquals(Boolean.TRUE, back.get("ok"));
        assertEquals(17L, back.get("n"));
    }

    @Test
    public void readToleratesSpacesAndKeyOrder() {
        Map<String, Object> back = FlatJson.read(" { \"b\" : 2 , \"a\" : \"x\" } ");
        assertEquals(2L, back.get("b"));
        assertEquals("x", back.get("a"));
    }

    @Test
    public void readEmptyObjectIsEmptyMap() {
        assertEquals(0, FlatJson.read("{}").size());
    }

    @Test
    public void readRejectsNested() {
        assertNull(FlatJson.read("{\"a\":{\"b\":1}}"));
        assertNull(FlatJson.read("{\"a\":[1,2]}"));
    }

    @Test
    public void readRejectsBrokenLines() {
        assertNull(FlatJson.read(null));
        assertNull(FlatJson.read(""));
        assertNull(FlatJson.read("{"));
        assertNull(FlatJson.read("{\"a\":\"열리지 않은 문자열}"));
        assertNull(FlatJson.read("{\"a\":01}"));
        assertNull(FlatJson.read("{\"a\":}"));
        assertNull(FlatJson.read("{\"a\":1 \"b\":2}"));
        assertNull(FlatJson.read("[\"a\"]"));
    }

    @Test
    public void readTooLongLineRejected() {
        StringBuilder big = new StringBuilder("{\"a\":\"");
        for (int i = 0; i < SppProto.MAX_LINE; i++) {
            big.append('가');
        }
        big.append("\"}");
        assertNull(FlatJson.read(big.toString()));
    }

    @Test
    public void readDecodesUnicodeEscape() {
        Map<String, Object> back = FlatJson.read("{\"a\":\"\\ud53c\\ud074\"}");
        assertEquals("피클", back.get("a"));
    }

    @Test
    public void writeSkipsNullValues() {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("a", null);
        fields.put("b", "x");
        assertEquals("{\"b\":\"x\"}", FlatJson.write(fields));
    }
}
