package com.balni.r08ring;

import com.balni.r08ring.core.SelfArmPlan;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * 1.9 — 자동 유지(Self-arm) 규칙({@link SelfArmPlan})을 그대로 검사한다.
 * 셸 워치독 스크립트·부트스트랩 명령·상태 파싱·건강 판정이 여기서 통과하면,
 * 앱이 실행할 명령과 재부팅 복구 판단도 같은 규칙을 따른다.
 */
public class SelfArmPlanTest {

    private static final String SAMPLE = ""
            + "running=yes\n"
            + "name=balni-a11y-watchdog\n"
            + "version=2026-12-17.1\n"
            + "pid=4321\n"
            + "heartbeat=1797512000\n"
            + "app_pid=8765\n"
            + "accessibility_enabled=1\n"
            + "enabled_accessibility_services=com.balni.r08ring/com.balni.r08ring.service.RingA11yService:other.pkg/.Svc\n"
            + "poll_seconds=1\n"
            + "log=/data/local/tmp/balni-a11y-watchdog.log\n";

    // ------------------------------------------------------------ 스크립트

    @Test
    public void watchdogScriptChecksEverySecondAndTurnsAccessibilityBackOn() {
        String script = SelfArmPlan.script();
        assertTrue(script.startsWith("#!/system/bin/sh\n"));
        assertEquals("1초마다 확인(1~2초 안에 복구)", 1, SelfArmPlan.POLL_SECONDS);
        assertTrue("1초 폴링", script.contains("POLL_SECONDS=\"${BALNI_POLL_SECONDS:-1}\""));
        assertTrue(script.contains("sleep \"$POLL_SECONDS\""));
        assertTrue("접근성 서비스 목록 다시 쓰기",
                script.contains("settings put secure enabled_accessibility_services"));
        assertTrue("접근성 전체 스위치 켜기",
                script.contains("settings put secure accessibility_enabled 1"));
        assertTrue("우리 패키지", script.contains("com.balni.r08ring"));
        assertTrue("우리 접근성 서비스", script.contains("com.balni.r08ring.service.RingA11yService"));
        assertTrue("짧은 이름도 알아본다", script.contains("com.balni.r08ring/.service.RingA11yService"));
    }

    @Test
    public void watchdogScriptWakesTheAppAndTheKeepAliveServicePath() {
        String script = SelfArmPlan.script();
        assertTrue("force-stop 표시를 지우는 투명 Activity 로 앱을 깨운다",
                script.contains("am start -n \"$WAKE\""));
        assertTrue("깨울 Activity 이름", script.contains("com.balni.r08ring/.service.WakeActivity"));
        assertTrue("앱이 죽었으면 서비스 목록을 껐다 켜 재바인딩한다",
                script.contains("services_without_balni"));
        assertTrue(script.contains("settings put secure enabled_accessibility_services \"$off\""));
        assertTrue("앱 pid 확인", script.contains("pidof \"$PKG\""));
    }

    @Test
    public void watchdogScriptKeepsOneInstanceAndRotatesItsLog() {
        String script = SelfArmPlan.script();
        assertTrue("PID 파일", script.contains("PIDFILE=\"$BASE/$NAME.pid\""));
        assertTrue("하트비트 파일", script.contains("HEARTBEAT=\"$BASE/$NAME.heartbeat\""));
        assertTrue("로그 파일", script.contains("LOGFILE=\"$BASE/$NAME.log\""));
        assertTrue("두 번째 감시기는 물러난다", script.contains("duplicate pid=$$ exits for pid=$owner"));
        assertTrue("로그 64KB 제한", script.contains("MAX_LOG_BYTES=65536"));
        assertTrue("오래된 로그 자르기", script.contains("tail -c 32768"));
        assertTrue("중복 실행 방지", script.contains("\"$NAME.sh\""));
        assertTrue("start/stop/restart/status/repair 동작",
                script.contains("start_watchdog") && script.contains("stop_watchdog")
                        && script.contains("status_watchdog") && script.contains("run_loop"));
        assertTrue("백그라운드로 떠날 때 nohup", script.contains("nohup sh \"$0\" run"));
        assertTrue("스크립트 위치", SelfArmPlan.REMOTE_SCRIPT.startsWith("/data/local/tmp/"));
        assertTrue(script.contains("/data/local/tmp"));
    }

    @Test
    public void scriptIsSentAsDecodableBase64() {
        byte[] decoded = Base64.getDecoder().decode(SelfArmPlan.scriptBase64());
        String text = new String(decoded, StandardCharsets.UTF_8);
        assertEquals(SelfArmPlan.script(), text);
        assertFalse("base64 한 줄에는 개행이 없어야 안전하게 전송된다",
                SelfArmPlan.scriptBase64().contains("\n"));
    }

    @Test
    public void scriptMentionsWhereTheIdeaCameFrom() {
        String script = SelfArmPlan.script();
        assertTrue(script.contains("R08-Access-Bridge"));
        assertTrue(script.contains("Rokid-Nexus"));
        assertTrue(script.contains("Apache-2.0"));
    }

    // ------------------------------------------------------------ 명령

    @Test
    public void bootstrapInstallsScriptGrantsPermissionAndStartsWatchdog() {
        String base64 = SelfArmPlan.scriptBase64();
        String command = SelfArmPlan.bootstrapCommand(base64);
        assertTrue("스크립트를 파일로 푸는다",
                command.contains("printf '%s' '" + base64 + "' | base64 -d > " + SelfArmPlan.REMOTE_SCRIPT));
        assertTrue("실행 권한", command.contains("chmod 755 " + SelfArmPlan.REMOTE_SCRIPT));
        assertTrue("WRITE_SECURE_SETTINGS 부여",
                command.contains("pm grant com.balni.r08ring android.permission.WRITE_SECURE_SETTINGS"));
        assertTrue("무선 디버깅 키 만료 끄기",
                command.contains("settings put global adb_allowed_connection_time 0"));
        assertTrue("재부팅 뒤 5555 로 열리게", command.contains("setprop persist.adb.tcp.port 5555"));
        assertTrue("워치독 시작", command.contains(SelfArmPlan.startCommand()));
        assertTrue("상태 확인", command.contains(SelfArmPlan.statusCommand()));
        assertTrue("끝 표시", command.endsWith(SelfArmPlan.RESULT_MARKER + "\n"));
        assertEquals("sh " + SelfArmPlan.REMOTE_SCRIPT + " start", SelfArmPlan.startCommand());
        assertEquals("sh " + SelfArmPlan.REMOTE_SCRIPT + " status", SelfArmPlan.statusCommand());
        assertEquals("sh " + SelfArmPlan.REMOTE_SCRIPT + " stop", SelfArmPlan.stopCommand());
        assertEquals("sh " + SelfArmPlan.REMOTE_SCRIPT + " repair", SelfArmPlan.repairCommand());
        assertEquals("echo " + SelfArmPlan.PROBE, SelfArmPlan.probeCommand());
    }

    @Test
    public void loopbackAddressIsTheLocalAdbPort() {
        assertEquals("127.0.0.1", SelfArmPlan.ADB_HOST);
        assertEquals(5555, SelfArmPlan.ADB_PORT);
    }

    // ------------------------------------------------------------ 파싱

    @Test
    public void parsesStatusOutputIntoStructuredState() {
        SelfArmPlan.Status status = SelfArmPlan.parseStatus(SAMPLE);
        assertTrue(status.running);
        assertEquals(4321, status.pid);
        assertEquals(1797512000L, status.heartbeat);
        assertEquals(8765, status.appPid);
        assertTrue(status.accessibilityEnabled);
        assertEquals("com.balni.r08ring/com.balni.r08ring.service.RingA11yService:other.pkg/.Svc",
                status.services);
        assertEquals("2026-12-17.1", status.version);
        assertEquals(1, status.pollSeconds);
        assertTrue(status.hasHeartbeat());
    }

    @Test
    public void parsesNullServicesAndBrokenOutputSafely() {
        SelfArmPlan.Status stopped = SelfArmPlan.parseStatus(
                "running=no\npid=\nheartbeat=\napp_pid=\naccessibility_enabled=0\n"
                        + "enabled_accessibility_services=null\n");
        assertFalse(stopped.running);
        assertEquals(0, stopped.pid);
        assertEquals(0L, stopped.heartbeat);
        assertFalse(stopped.accessibilityEnabled);
        assertEquals("null 은 빈 목록", "", stopped.services);
        assertFalse(stopped.hasHeartbeat());

        SelfArmPlan.Status empty = SelfArmPlan.parseStatus(null);
        assertFalse(empty.running);
        assertEquals(0, empty.pid);

        SelfArmPlan.Status garbage = SelfArmPlan.parseStatus("sh: not found\n\npid=abc\nrunning=maybe\n");
        assertFalse(garbage.running);
        assertEquals("숫자가 아닌 pid 는 0", 0, garbage.pid);
    }

    // ------------------------------------------------------------ 건강 판정

    @Test
    public void healthyNeedsRunningProcessAndFreshHeartbeat() {
        SelfArmPlan.Status status = SelfArmPlan.parseStatus(SAMPLE);
        assertTrue("방금 하트비트", SelfArmPlan.isHealthy(status, 1797512000L + 3L));
        assertTrue("경계 15초", SelfArmPlan.isHealthy(status, 1797512000L + SelfArmPlan.HEARTBEAT_TTL_SECONDS));
        assertFalse("16초는 오래됨", SelfArmPlan.isHealthy(status, 1797512000L + SelfArmPlan.HEARTBEAT_TTL_SECONDS + 1L));

        SelfArmPlan.Status stopped = SelfArmPlan.parseStatus(SAMPLE.replace("running=yes", "running=no"));
        assertFalse("멈춘 워치독", SelfArmPlan.isHealthy(stopped, 1797512000L));

        SelfArmPlan.Status noHeartbeat = SelfArmPlan.parseStatus(SAMPLE.replace("heartbeat=1797512000", "heartbeat="));
        assertFalse("하트비트 없음", SelfArmPlan.isHealthy(noHeartbeat, 1797512000L));

        SelfArmPlan.Status noPid = SelfArmPlan.parseStatus(SAMPLE.replace("pid=4321", "pid=0"));
        assertFalse("pid 없음", SelfArmPlan.isHealthy(noPid, 1797512000L));
        assertFalse(SelfArmPlan.isHealthy(null, 0L));
    }

    @Test
    public void rearmOnlyWhenArmedAndWatchdogIsNotAlive() {
        long now = 1797512000L;
        SelfArmPlan.Status alive = SelfArmPlan.parseStatus(SAMPLE);
        SelfArmPlan.Status dead = SelfArmPlan.parseStatus(SAMPLE.replace("running=yes", "running=no"));
        assertFalse("무장 전에는 건드리지 않는다", SelfArmPlan.shouldRearm(false, dead, now));
        assertFalse("살아 있으면 다시 설치하지 않는다", SelfArmPlan.shouldRearm(true, alive, now));
        assertTrue("멈췄으면 다시 설치", SelfArmPlan.shouldRearm(true, dead, now));
        assertTrue("상태가 없으면 다시 설치", SelfArmPlan.shouldRearm(true, null, now));
        assertTrue("하트비트가 끊겼으면 다시 설치",
                SelfArmPlan.shouldRearm(true, alive, now + 60L));
    }

    @Test
    public void describesWatchdogStateShortly() {
        long now = 1797512000L + 3L;
        SelfArmPlan.Status alive = SelfArmPlan.parseStatus(SAMPLE);
        String text = SelfArmPlan.describe(alive, now);
        assertTrue(text, text.contains("pid 4321"));
        assertTrue(text, text.contains("3초 전"));
        assertTrue("멈춤", SelfArmPlan.describe(SelfArmPlan.parseStatus("running=no\n"), now).contains("멈춤"));
        assertTrue("하트비트 없음", SelfArmPlan.describe(
                SelfArmPlan.parseStatus("running=yes\npid=9\nheartbeat=\n"), now).contains("하트비트 없음"));
    }

    // ------------------------------------------------------------ 결과 해석

    @Test
    public void readsStartLineAndFinishMarkerFromBootstrapOutput() {
        String ok = "started pid=4321 version=2026-12-17.1\nrunning=yes\n" + SelfArmPlan.RESULT_MARKER + "\n";
        assertTrue(SelfArmPlan.startSucceeded(ok));
        assertTrue(SelfArmPlan.bootstrapFinished(ok));
        assertTrue("이미 실행 중이어도 성공", SelfArmPlan.startSucceeded("already running pid=4321 version=x"));
        assertFalse(SelfArmPlan.startSucceeded("failed to start"));
        assertFalse(SelfArmPlan.startSucceeded(null));
        assertFalse(SelfArmPlan.bootstrapFinished("started pid=1"));
        assertFalse(SelfArmPlan.bootstrapFinished(null));
    }

    @Test
    public void errorCodesBecomeShortGuidesAndDiagLines() {
        SelfArmPlan.Result refused = SelfArmPlan.explainError("refused");
        assertFalse(refused.ok);
        assertTrue(refused.message, refused.message.contains("USB 디버깅"));
        assertTrue(refused.diag.startsWith("자동유지 실패"));

        SelfArmPlan.Result unauthorized = SelfArmPlan.explainError("unauthorized");
        assertTrue(unauthorized.message, unauthorized.message.contains("ADB 허용"));
        assertTrue(unauthorized.diag.contains("미허용"));

        assertTrue(SelfArmPlan.explainError("auth_failed").diag.contains("미허용"));
        assertTrue(SelfArmPlan.explainError("tls").message.contains("무선 디버깅"));
        assertTrue(SelfArmPlan.explainError("timeout").diag.contains("시간 초과"));
        assertTrue(SelfArmPlan.explainError("SocketTimeoutException: x").diag.contains("시간 초과"));
        assertTrue(SelfArmPlan.explainError("probe").diag.contains("확인 문구"));
        assertTrue(SelfArmPlan.explainError("weird").diag.contains("weird"));
        assertTrue(SelfArmPlan.explainError(null).diag.contains("알 수 없음"));
        assertFalse(SelfArmPlan.explainError("weird").ok);
    }

    @Test
    public void successResultCarriesWatchdogPidAndAge() {
        SelfArmPlan.Status status = SelfArmPlan.parseStatus(SAMPLE);
        SelfArmPlan.Result result = SelfArmPlan.success(status, 1797512005L);
        assertTrue(result.ok);
        assertTrue(result.message, result.message.startsWith("자동 유지 완료"));
        assertTrue(result.message, result.message.contains("pid 4321"));
        assertTrue(result.message, result.message.contains("5초 전"));
        assertTrue(result.diag, result.diag.startsWith("자동유지 워치독 시작"));
        assertNotNull(result.message);
    }

    @Test
    public void heartbeatTimeoutIsSeveralPollCycles() {
        assertTrue("1초 폴링이 여러 번 지나야 '끊김'으로 본다",
                SelfArmPlan.HEARTBEAT_TTL_SECONDS >= SelfArmPlan.POLL_SECONDS * 10L);
        assertTrue("너무 길면 복구가 늦다", SelfArmPlan.HEARTBEAT_TTL_SECONDS <= 30L);
    }
}
