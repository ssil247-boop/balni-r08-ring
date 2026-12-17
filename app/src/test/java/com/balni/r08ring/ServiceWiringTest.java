package com.balni.r08ring;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * 1.8 수정이 코드 안에서도 실제로 이어져 있는지 확인한다.
 *
 * <p>매니페스트 속성({@link ManifestTest})만 바뀌고 시작 경로가 예전 {@code startService} 로
 * 남아 있으면 안드로이드 12+ 에서 백그라운드 시작이 막혀 다시 같은 증상이 난다.</p>
 */
public class ServiceWiringTest {

    private static String source(String relative) throws IOException {
        File file = new File(relative);
        if (!file.isFile()) {
            file = new File("app/" + relative);
        }
        assertTrue("소스를 찾지 못함: " + file.getAbsolutePath(), file.isFile());
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static String keepAlive() throws IOException {
        return source("src/main/java/com/balni/r08ring/service/RingKeepAliveService.java");
    }

    @Test
    public void keepAliveServiceStartsAsForegroundOnAndroidEightAndUp() throws IOException {
        String code = keepAlive();
        assertTrue("startForegroundService 를 써야 한다", code.contains("startForegroundService"));
        assertTrue("8 미만 호환을 위해 startService 도 남아 있어야 한다", code.contains("context.startService"));
        assertTrue("감시 주기는 KeepAlivePlan 한 곳에서 온다", code.contains("KeepAlivePlan.WATCH_MS"));
    }

    @Test
    public void taskRemovalReschedulesTheWatch() throws IOException {
        String code = keepAlive();
        assertTrue("onTaskRemoved 가 있어야 한다", code.contains("public void onTaskRemoved"));
        assertTrue("태스크가 닫히면 스스로 다시 예약한다", code.contains("scheduleRestart()"));
        assertTrue("되살리기 알람을 걸어야 한다", code.contains("AlarmManager"));
        assertTrue("wantConnected 판단은 KeepAlivePlan 을 따른다",
                code.contains("KeepAlivePlan.restartOnTaskRemoved"));
    }

    @Test
    public void mainActivityUsesTheForegroundStarter() throws IOException {
        String code = source("src/main/java/com/balni/r08ring/ui/MainActivity.java");
        assertTrue("연결할 때 감시 서비스를 시작한다", code.contains("RingKeepAliveService.start(this)"));
        assertFalse("예전 startService 직접 호출이 남아 있으면 백그라운드에서 죽는다",
                code.contains("startService(new Intent(this, RingKeepAliveService.class))"));
    }

    @Test
    public void bootReceiverStillGoesThroughRestartIfWanted() throws IOException {
        String code = source("src/main/java/com/balni/r08ring/service/BootReceiver.java");
        assertTrue(code.contains("RingKeepAliveService.restartIfWanted(context)"));
    }

    @Test
    public void accessibilityServiceLogsItsLifecycleForTheDiagScreen() throws IOException {
        String code = source("src/main/java/com/balni/r08ring/service/RingA11yService.java");
        assertTrue("연결 시각을 남긴다", code.contains("RingDiagLog.event(this, \"접근성 연결\")"));
        assertTrue("해제 시각을 남긴다", code.contains("접근성 해제"));
        assertTrue("반지 키를 남긴다", code.contains("RingDiagLog.key("));
    }

    @Test
    public void mainActivityLogsKeysPressedInsideTheAppToo() throws IOException {
        String code = source("src/main/java/com/balni/r08ring/ui/MainActivity.java");
        assertTrue("진단 로그 화면에서 반지를 누르면 키 줄이 바뀌어야 한다",
                code.contains("RingDiagLog.key(this, code"));
        assertTrue("로그 화면으로 이동한다", code.contains("HudModel.Screen.DIAG"));
    }

    @Test
    public void extrasListEndsWithTheDiagnosticLogRow() throws IOException {
        String code = source("src/main/java/com/balni/r08ring/core/ExtraList.java");
        assertTrue("진단 로그 줄이 있어야 한다", code.contains("ID_DIAG"));
        String block = code.substring(code.indexOf("ID_HEALTH_TEMP, \"체온 재기\""));
        assertTrue("맨 아래(마지막 줄)에 있어야 한다", block.contains("ID_DIAG"));
    }
}
