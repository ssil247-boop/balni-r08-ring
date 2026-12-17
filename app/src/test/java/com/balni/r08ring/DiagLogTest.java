package com.balni.r08ring;

import com.balni.r08ring.core.DiagLog;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 안경에서 보는 진단 로그(최대 25줄)의 규칙.
 * 반지는 누를 때마다 키를 보내므로, 키 줄이 화면을 다 채우지 않는지가 핵심이다.
 */
public class DiagLogTest {

    /** 2026-12-17 18:52:07 (KST). */
    private static final long T = 1797501127000L;

    @Test
    public void keepsOnlyTheNewestTwentyFiveLines() {
        List<String> lines = new ArrayList<>();
        for (int i = 1; i <= 40; i++) {
            lines = DiagLog.push(lines, "줄 " + i);
        }
        assertEquals(25, lines.size());
        assertEquals("가장 오래된 줄부터 버린다", "줄 16", lines.get(0));
        assertEquals("가장 새 줄이 맨 뒤", "줄 40", lines.get(lines.size() - 1));
    }

    @Test
    public void emptyLineIsIgnored() {
        assertEquals(0, DiagLog.push(null, "").size());
        assertEquals(0, DiagLog.push(null, null).size());
        assertEquals(1, DiagLog.push(null, "한 줄").size());
    }

    @Test
    public void repeatedKeysTakeOneLineNotTwentyFive() {
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            lines = DiagLog.pushKey(lines, DiagLog.keyLine(T + i, T, 85, "R08-1234"));
        }
        assertEquals("연달아 오는 키는 한 줄만 남긴다", 1, lines.size());
        assertTrue(lines.get(0).contains("탭 85"));
        assertTrue("장치 이름이 함께 남는다", lines.get(0).contains("R08-1234"));
    }

    @Test
    public void keyAfterAnotherEventStartsANewLine() {
        List<String> lines = new ArrayList<>();
        lines = DiagLog.pushKey(lines, DiagLog.keyLine(T, T, 85, "R08-1234"));
        lines = DiagLog.push(lines, DiagLog.line(T + 1000, T, "접근성 연결"));
        lines = DiagLog.pushKey(lines, DiagLog.keyLine(T + 2000, T, 87, "R08-1234"));
        assertEquals(3, lines.size());
        assertTrue(lines.get(2).contains("아래 87"));
    }

    @Test
    public void keyLineCarriesKeyCodeAndDeviceName() {
        String line = DiagLog.keyLine(T, T, 87, "R08-1234");
        assertTrue(line, line.contains("[키]"));
        assertTrue(line, line.contains("아래 87"));
        assertTrue("장치 이름이 앞에 온다", line.indexOf("R08-1234") < line.indexOf("아래 87"));
        assertTrue(line, line.contains("R08-1234"));
        assertTrue("알 수 없는 키도 숫자는 남는다", DiagLog.keyLine(T, T, 200, null).contains("KEY 200"));
        assertTrue("장치 이름이 없으면 ? 로", DiagLog.keyLine(T, T, 200, null).contains("장치 ?"));
    }

    @Test
    public void stampIsShortForTodayAndDatedForOtherDays() {
        assertEquals("18:52:07", DiagLog.stamp(T, T));
        assertEquals("12-20 18:52", DiagLog.stamp(T + 3L * 24 * 60 * 60 * 1000, T));
        assertEquals("12-17 18:52:07", DiagLog.fullStamp(T));
    }

    @Test
    public void eventLineShowsTimeThenText() {
        String line = DiagLog.line(T, T, "접근성 연결");
        assertEquals("18:52:07 접근성 연결", line);
        assertEquals("18:52:07 ", DiagLog.line(T, T, null));
    }

    @Test
    public void joinAndSplitRoundTrip() {
        List<String> lines = new ArrayList<>();
        lines.add(DiagLog.line(T, T, "감시 서비스 시작"));
        lines.add(DiagLog.keyLine(T, T, 87, "R08-1234"));
        String raw = DiagLog.join(lines);
        assertEquals("한 줄에 개행이 없어야 한다", 2, raw.split("\n").length);
        assertEquals(lines, DiagLog.split(raw));
    }

    @Test
    public void splitDropsBlankLinesAndCapsAtTwentyFive() {
        StringBuilder raw = new StringBuilder();
        for (int i = 0; i < 30; i++) {
            raw.append("줄 ").append(i).append('\n');
        }
        raw.append('\n');
        List<String> lines = DiagLog.split(raw.toString());
        assertEquals(25, lines.size());
        assertEquals("줄 5", lines.get(0));
        assertEquals(0, DiagLog.split(null).size());
        assertEquals(0, DiagLog.split("").size());
        assertFalse(DiagLog.split("\n\n").contains(""));
    }
}
