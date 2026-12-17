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

    // ------------------------------------------------------------ 1.9 자동 유지(Self-arm)

    @Test
    public void extrasListHasTheSelfArmRowJustAboveTheDiagnosticLog() throws IOException {
        String code = source("src/main/java/com/balni/r08ring/core/ExtraList.java");
        assertTrue(code.contains("ID_SELF_ARM"));
        assertTrue("접근성 자동 유지 버튼 이름", code.contains("접근성 자동 유지"));
        assertTrue("버튼 값 표시", code.contains("\"Self-arm\""));
        assertTrue("실행 판정", code.contains("isSelfArm"));
        int selfArm = code.indexOf("new Row(ID_SELF_ARM");
        int diag = code.indexOf("new Row(ID_DIAG");
        assertTrue("셀프암 줄이 있어야 한다", selfArm > 0);
        assertTrue("진단 로그 줄은 맨 아래에 남는다", diag > selfArm);
    }

    @Test
    public void mainActivityRunsSelfArmAndShowsTheResult() throws IOException {
        String code = source("src/main/java/com/balni/r08ring/ui/MainActivity.java");
        assertTrue("부가기능에서 셀프암을 실행한다", code.contains("ExtraList.isSelfArm(id)"));
        assertTrue("SelfArmController.arm 을 부른다", code.contains("SelfArmController.arm(this"));
        assertTrue("결과를 화면 한 줄에 보여 준다", code.contains("result.message"));
        assertTrue("앱을 열 때 워치독 생존 확인", code.contains("SelfArmController.onLaunch(this)"));
    }

    @Test
    public void bootReceiverAndAccessibilityServiceRecoverTheWatchdog() throws IOException {
        assertTrue("재부팅 뒤 재무장", source("src/main/java/com/balni/r08ring/service/BootReceiver.java")
                .contains("SelfArmController.onBoot(context)"));
        assertTrue("접근성 연결 때 확인", source("src/main/java/com/balni/r08ring/service/RingA11yService.java")
                .contains("SelfArmController.onServiceConnected(this)"));
        assertTrue("감시 서비스가 꺼짐을 보면 백업 재무장", source(
                        "src/main/java/com/balni/r08ring/service/RingKeepAliveService.java")
                .contains("SelfArmController.requestAutoRearm"));
    }

    @Test
    public void selfArmControllerInstallsOverLoopbackAndLogsToDiag() throws IOException {
        String code = source("src/main/java/com/balni/r08ring/service/SelfArmController.java");
        assertTrue("로컬 ADB 클라이언트로 셸 명령", code.contains("AdbLoopbackClient.shell("));
        assertTrue("부트스트랩 명령으로 설치", code.contains("SelfArmPlan.bootstrapCommand("));
        assertTrue("진단 로그에 남긴다", code.contains("RingDiagLog.event("));
        assertTrue("재부팅 후 재시도 지연", code.contains("BOOT_DELAYS_MS"));
        assertTrue("성공하면 무장 상태 저장", code.contains("KEY_ARMED"));
        assertTrue("WRITE_SECURE_SETTINGS 이후 USB 디버깅 유지", code.contains("keepAdbAliveFromApp"));
        assertTrue("이미 살아 있으면 조용히 넘어간다", code.contains("onlyIfUnhealthy"));
    }

    @Test
    public void wakeActivityRestartsTheKeepAliveService() throws IOException {
        String code = source("src/main/java/com/balni/r08ring/service/WakeActivity.java");
        assertTrue(code.contains("RingKeepAliveService.restartIfWanted(this)"));
        assertTrue(code.contains("finish()"));
    }

    @Test
    public void selfArmUsesTheAppsOwnAdbKeyStore() throws IOException {
        String code = source("src/main/java/com/balni/r08ring/service/SelfArmKey.java");
        assertTrue(code.contains("RSAKeyGenParameterSpec"));
        assertTrue(code.contains("MODE_PRIVATE"));
        assertTrue(code.contains("adbPublicKeyText"));
    }
}
