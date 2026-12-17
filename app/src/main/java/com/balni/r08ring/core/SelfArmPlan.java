package com.balni.r08ring.core;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * 1.9 — <b>접근성 자동 유지 (Self-arm)</b> 규칙을 한 곳에 모은 순수 클래스.
 *
 * <p>사용자 요청 — <b>"사설앱이잖아. Github에 rokid nexus 앱 오픈소스 있을거야. 그런것도 참고해."</b>
 * 로키드(YodaOS)가 앱을 force-stop 하거나 다리를 접을 때 접근성을 꺼 버려도, 셸(shell) 사용자로
 * 도는 작은 감시기(워치독)가 1초마다 깨어나 접근성을 다시 켜고 앱을 깨운다.</p>
 *
 * <p>참고한 오픈소스(둘 다 Apache-2.0, 자세한 출처는 NOTICE·README):
 * {@code Anezium/R08-Access-Bridge} 의 {@code r08-a11y-watchdog.sh} 와
 * {@code Anezium/Rokid-Nexus} 의 {@code rokid-nexus-a11y-watchdog.sh}·{@code AdbLoopbackClient}.
 * 아이디어와 명령 구조만 참고했고 이 앱의 패키지·서비스 이름에 맞게 새로 썼다.</p>
 *
 * <p>안드로이드에 기대지 않는 순수 클래스라, 워치독 스크립트·부트스트랩 명령·상태 파싱·건강 판정을
 * 단위 테스트에서 그대로 확인한다. 실제 ADB 연결은 {@code service/AdbLoopbackClient},
 * 저장·실행은 {@code service/SelfArmController} 가 맡는다.</p>
 */
public final class SelfArmPlan {

    /** 안경 앱 패키지. */
    public static final String PKG = "com.balni.r08ring";
    /** 접근성 서비스 전체 이름(패키지/클래스). */
    public static final String SVC_CLASS = "com.balni.r08ring.service.RingA11yService";
    public static final String SVC = PKG + "/" + SVC_CLASS;
    /** settings 에 짧은 이름으로 저장된 경우도 같게 본다. */
    public static final String SVC_SHORT = PKG + "/.service.RingA11yService";
    /** 셸이 앱을 깨울 때 여는 투명 Activity(권한 DUMP — 셸만 열 수 있다). */
    public static final String WAKE_COMPONENT = PKG + "/.service.WakeActivity";
    public static final String WRITE_SECURE_SETTINGS = "android.permission.WRITE_SECURE_SETTINGS";

    public static final String SCRIPT_NAME = "balni-a11y-watchdog.sh";
    public static final String REMOTE_DIR = "/data/local/tmp";
    public static final String REMOTE_SCRIPT = REMOTE_DIR + "/" + SCRIPT_NAME;
    public static final String VERSION = "2026-12-17.1";

    /** 워치독이 접근성·앱 생존을 확인하는 주기(초). YodaOS 가 꺼도 1~2초 안에 다시 켠다. */
    public static final int POLL_SECONDS = 1;
    /** 하트비트가 이보다 오래되면 워치독이 멈춘 것으로 본다. */
    public static final long HEARTBEAT_TTL_SECONDS = 15L;
    /** touch 명령과 스크립트가 서로 맞는지 확인하는 문자열. */
    public static final String PROBE = "balni-self-arm";
    public static final String RESULT_MARKER = "BALNI_SELF_ARM_RESULT";

    /** 로컬 ADB 루프백 주소(안경 자신의 adbd). */
    public static final String ADB_HOST = "127.0.0.1";
    public static final int ADB_PORT = 5555;
    /** 앱이 만든 ADB 키의 주석(adbd 가 저장할 때 함께 남는다). */
    public static final String ADB_KEY_COMMENT = "balni@glasses";
    /** 0 이면 무선 디버깅으로 묶은 키가 7일 뒤에 풀리지 않는다(글로벌 설정). */
    public static final String SETTING_ADB_ALLOWED_CONNECTION_TIME = "adb_allowed_connection_time";

    private SelfArmPlan() {
    }

    /** 워치독 상태 한 벌 — {@code status} 명령 출력(key=value)을 파싱한 결과. */
    public static final class Status {
        public boolean running;
        public int pid;
        public long heartbeat;
        public int appPid;
        public boolean accessibilityEnabled;
        public String services = "";
        public String version = "";
        public int pollSeconds;
        public String raw = "";

        public boolean hasHeartbeat() {
            return heartbeat > 0L;
        }
    }

    /** 자동 유지 실행 결과 — 화면 한 줄 안내(message)와 진단 로그(diag). */
    public static final class Result {
        public final boolean ok;
        public final String message;
        public final String diag;

        public Result(boolean ok, String message, String diag) {
            this.ok = ok;
            this.message = message == null ? "" : message;
            this.diag = diag == null ? "" : diag;
        }
    }

    // ------------------------------------------------------------ 워치독 스크립트

    /**
     * 셸 워치독 스크립트 본문. {@code /data/local/tmp/balni-a11y-watchdog.sh} 로 밀어 넣어
     * {@code sh <스크립트> start} 로 실행한다.
     *
     * <p>매 1초마다: {@code accessibility_enabled=1}, {@code enabled_accessibility_services} 에
     * 우리 서비스가 있는지, 앱 프로세스(pidof)가 살아 있는지 확인하고 하나라도 아니면
     * 설정을 다시 쓰고, 앱이 force-stop 으로 죽었을 때는 서비스 목록을 껐다 켜 시스템이 서비스를
     * 다시 바인딩하도록 강제한 뒤, 투명 Activity 로 앱 프로세스·감시 서비스를 깨운다.</p>
     */
    public static String script() {
        StringBuilder s = new StringBuilder();
        s.append("#!/system/bin/sh\n");
        s.append("# Balni 스마트링 접근성 워치독 ").append(VERSION).append('\n');
        s.append("# 참고: Anezium/R08-Access-Bridge tools/r08-a11y-watchdog.sh (Apache-2.0)\n");
        s.append("#       Anezium/Rokid-Nexus rokid-nexus-a11y-watchdog.sh (Apache-2.0)\n");
        s.append("PKG=\"${BALNI_PKG:-").append(PKG).append("}\"\n");
        s.append("SVC=\"${BALNI_SVC:-").append(SVC).append("}\"\n");
        s.append("SVC_SHORT=\"${BALNI_SVC_SHORT:-").append(SVC_SHORT).append("}\"\n");
        s.append("WAKE=\"${BALNI_WAKE:-").append(WAKE_COMPONENT).append("}\"\n");
        s.append("NAME=\"balni-a11y-watchdog\"\n");
        s.append("BASE=\"").append(REMOTE_DIR).append("\"\n");
        s.append("PIDFILE=\"$BASE/$NAME.pid\"\n");
        s.append("VERSIONFILE=\"$BASE/$NAME.version\"\n");
        s.append("LOGFILE=\"$BASE/$NAME.log\"\n");
        s.append("HEARTBEAT=\"$BASE/$NAME.heartbeat\"\n");
        s.append("POLL_SECONDS=\"${BALNI_POLL_SECONDS:-").append(POLL_SECONDS).append("}\"\n");
        s.append("VERSION=\"").append(VERSION).append("\"\n");
        s.append("MAX_LOG_BYTES=65536\n");
        s.append('\n');
        s.append("log_msg() {\n");
        s.append("    echo \"$(date +%s) $*\" >> \"$LOGFILE\"\n");
        s.append("}\n");
        s.append('\n');
        s.append("rotate_log() {\n");
        s.append("    size=\"$(wc -c < \"$LOGFILE\" 2>/dev/null)\"\n");
        s.append("    case \"$size\" in\n");
        s.append("        ''|*[!0-9]*) return ;;\n");
        s.append("    esac\n");
        s.append("    if [ \"$size\" -gt \"$MAX_LOG_BYTES\" ]; then\n");
        s.append("        tail -c 32768 \"$LOGFILE\" > \"$LOGFILE.tmp\" 2>/dev/null && mv \"$LOGFILE.tmp\" \"$LOGFILE\"\n");
        s.append("    fi\n");
        s.append("}\n");
        s.append('\n');
        s.append("contains_service() {\n");
        s.append("    case \":$1:\" in\n");
        s.append("        *\":$SVC:\"*) return 0 ;;\n");
        s.append("        *\":$SVC_SHORT:\"*) return 0 ;;\n");
        s.append("        *) return 1 ;;\n");
        s.append("    esac\n");
        s.append("}\n");
        s.append('\n');
        s.append("is_alive() {\n");
        s.append("    pid=\"$1\"\n");
        s.append("    [ -n \"$pid\" ] || return 1\n");
        s.append("    [ -d \"/proc/$pid\" ] || return 1\n");
        s.append("    # cat 으로 읽는다: toybox tr 은 프로세스가 막 끝날 때 읽기 오류로 멈출 수 있다.\n");
        s.append("    cmdline=\"$(cat \"/proc/$pid/cmdline\" 2>/dev/null | tr '\\000' ' ')\"\n");
        s.append("    case \"$cmdline\" in\n");
        s.append("        *\"$NAME.sh\"*) return 0 ;;\n");
        s.append("        *) return 1 ;;\n");
        s.append("    esac\n");
        s.append("}\n");
        s.append('\n');
        s.append("read_pid() {\n");
        s.append("    cat \"$PIDFILE\" 2>/dev/null\n");
        s.append("}\n");
        s.append('\n');
        s.append("read_version() {\n");
        s.append("    cat \"$VERSIONFILE\" 2>/dev/null\n");
        s.append("}\n");
        s.append('\n');
        s.append("app_pid() {\n");
        s.append("    pids=\"$(pidof \"$PKG\" 2>/dev/null)\"\n");
        s.append("    echo \"${pids%% *}\"\n");
        s.append("}\n");
        s.append('\n');
        s.append("services_without_balni() {\n");
        s.append("    echo \"$1\" | tr ':' '\\n' | grep -v -F \"$SVC\" | grep -v -F \"$SVC_SHORT\" | tr '\\n' ':' | sed 's/:$//'\n");
        s.append("}\n");
        s.append('\n');
        s.append("wake_app() {\n");
        s.append("    # 투명 Activity 를 잠깐 열어 force-stop 표시를 지우고 앱 프로세스·감시 서비스를 깨운다.\n");
        s.append("    am start -n \"$WAKE\" >/dev/null 2>&1 || true\n");
        s.append("}\n");
        s.append('\n');
        s.append("repair_accessibility() {\n");
        s.append("    cur=\"$1\"\n");
        s.append("    was_missing=\"$2\"\n");
        s.append("    pid_before=\"$(app_pid)\"\n");
        s.append("    if [ \"$was_missing\" = \"1\" ]; then\n");
        s.append("        if [ -z \"$cur\" ]; then new=\"$SVC\"; else new=\"$cur:$SVC\"; fi\n");
        s.append("    else\n");
        s.append("        new=\"$cur\"\n");
        s.append("    fi\n");
        s.append("    settings put secure enabled_accessibility_services \"$new\" >/dev/null 2>&1\n");
        s.append("    settings put secure accessibility_enabled 1 >/dev/null 2>&1\n");
        s.append("    if [ -z \"$pid_before\" ]; then\n");
        s.append("        # force-stop 으로 죽은 앱은 설정만 다시 써서는 서비스가 붙지 않는다.\n");
        s.append("        # 서비스 목록에서 잠깐 뺐다가 다시 넣어 시스템이 재바인딩하게 한다.\n");
        s.append("        off=\"$(services_without_balni \"$new\")\"\n");
        s.append("        settings put secure enabled_accessibility_services \"$off\" >/dev/null 2>&1\n");
        s.append("        sleep 0.2\n");
        s.append("        settings put secure enabled_accessibility_services \"$new\" >/dev/null 2>&1\n");
        s.append("        settings put secure accessibility_enabled 1 >/dev/null 2>&1\n");
        s.append("        wake_app\n");
        s.append("    fi\n");
        s.append("    log_msg \"repaired cur='$cur' new='$new' pid=$(app_pid)\"\n");
        s.append("}\n");
        s.append('\n');
        s.append("run_loop() {\n");
        s.append("    echo \"$$\" > \"$PIDFILE\"\n");
        s.append("    echo \"$VERSION\" > \"$VERSIONFILE\"\n");
        s.append("    log_msg \"start pid=$$ version=$VERSION poll=$POLL_SECONDS\"\n");
        s.append("    tick=0\n");
        s.append("    while true; do\n");
        s.append("        # 두 번째로 실행된 감시기는 물러난다(PID 파일에 적힌 하나만 남는다).\n");
        s.append("        owner=\"$(read_pid)\"\n");
        s.append("        if [ -n \"$owner\" ] && [ \"$owner\" != \"$$\" ] && is_alive \"$owner\"; then\n");
        s.append("            log_msg \"duplicate pid=$$ exits for pid=$owner\"\n");
        s.append("            exit 0\n");
        s.append("        fi\n");
        s.append("        tick=$((tick + 1))\n");
        s.append("        echo \"$(date +%s)\" > \"$HEARTBEAT\"\n");
        s.append("        a11y=\"$(settings get secure accessibility_enabled 2>/dev/null)\"\n");
        s.append("        svcs=\"$(settings get secure enabled_accessibility_services 2>/dev/null)\"\n");
        s.append("        [ \"$svcs\" = \"null\" ] && svcs=\"\"\n");
        s.append("        pid=\"$(app_pid)\"\n");
        s.append("        reason=\"\"\n");
        s.append("        [ \"$a11y\" = \"1\" ] || reason=\"${reason}a11y=$a11y \"\n");
        s.append("        if contains_service \"$svcs\"; then :; else reason=\"${reason}service_missing \"; fi\n");
        s.append("        [ -n \"$pid\" ] || reason=\"${reason}pid_missing \"\n");
        s.append("        if [ -z \"$reason\" ]; then\n");
        s.append("            if [ $((tick % 30)) -eq 0 ]; then\n");
        s.append("                log_msg \"healthy tick=$tick pid=$pid\"\n");
        s.append("                rotate_log\n");
        s.append("            fi\n");
        s.append("        else\n");
        s.append("            log_msg \"repair_needed tick=$tick reason='$reason'\"\n");
        s.append("            if contains_service \"$svcs\"; then was_missing=0; else was_missing=1; fi\n");
        s.append("            repair_accessibility \"$svcs\" \"$was_missing\"\n");
        s.append("            rotate_log\n");
        s.append("        fi\n");
        s.append("        sleep \"$POLL_SECONDS\"\n");
        s.append("    done\n");
        s.append("}\n");
        s.append('\n');
        s.append("start_watchdog() {\n");
        s.append("    pid=\"$(read_pid)\"\n");
        s.append("    running_version=\"$(read_version)\"\n");
        s.append("    if is_alive \"$pid\" && [ \"$running_version\" = \"$VERSION\" ]; then\n");
        s.append("        echo \"already running pid=$pid version=$running_version\"\n");
        s.append("        exit 0\n");
        s.append("    fi\n");
        s.append("    if is_alive \"$pid\"; then\n");
        s.append("        kill \"$pid\" >/dev/null 2>&1 || true\n");
        s.append("        sleep 0.2\n");
        s.append("    fi\n");
        s.append("    rm -f \"$PIDFILE\"\n");
        s.append("    nohup sh \"$0\" run >/dev/null 2>&1 &\n");
        s.append("    sleep 0.4\n");
        s.append("    pid=\"$(read_pid)\"\n");
        s.append("    if is_alive \"$pid\"; then\n");
        s.append("        echo \"started pid=$pid version=$VERSION\"\n");
        s.append("    else\n");
        s.append("        echo \"failed to start\"\n");
        s.append("        exit 1\n");
        s.append("    fi\n");
        s.append("}\n");
        s.append('\n');
        s.append("stop_watchdog() {\n");
        s.append("    pid=\"$(read_pid)\"\n");
        s.append("    if is_alive \"$pid\"; then\n");
        s.append("        kill \"$pid\" >/dev/null 2>&1 || true\n");
        s.append("        log_msg \"stopped pid=$pid\"\n");
        s.append("        echo \"stopped pid=$pid\"\n");
        s.append("    else\n");
        s.append("        echo \"not running\"\n");
        s.append("    fi\n");
        s.append("    rm -f \"$PIDFILE\"\n");
        s.append("}\n");
        s.append('\n');
        s.append("status_watchdog() {\n");
        s.append("    pid=\"$(read_pid)\"\n");
        s.append("    if is_alive \"$pid\"; then\n");
        s.append("        echo \"running=yes\"\n");
        s.append("    else\n");
        s.append("        echo \"running=no\"\n");
        s.append("        pid=\"\"\n");
        s.append("    fi\n");
        s.append("    echo \"name=$NAME\"\n");
        s.append("    echo \"version=$(read_version)\"\n");
        s.append("    echo \"pid=$pid\"\n");
        s.append("    echo \"heartbeat=$(cat \"$HEARTBEAT\" 2>/dev/null)\"\n");
        s.append("    echo \"app_pid=$(app_pid)\"\n");
        s.append("    echo \"accessibility_enabled=$(settings get secure accessibility_enabled 2>/dev/null)\"\n");
        s.append("    echo \"enabled_accessibility_services=$(settings get secure enabled_accessibility_services 2>/dev/null)\"\n");
        s.append("    echo \"poll_seconds=$POLL_SECONDS\"\n");
        s.append("    echo \"log=$LOGFILE\"\n");
        s.append("}\n");
        s.append('\n');
        s.append("case \"$1\" in\n");
        s.append("    run)\n");
        s.append("        run_loop\n");
        s.append("        ;;\n");
        s.append("    start|\"\")\n");
        s.append("        start_watchdog\n");
        s.append("        ;;\n");
        s.append("    stop)\n");
        s.append("        stop_watchdog\n");
        s.append("        ;;\n");
        s.append("    restart)\n");
        s.append("        stop_watchdog >/dev/null 2>&1\n");
        s.append("        start_watchdog\n");
        s.append("        ;;\n");
        s.append("    status)\n");
        s.append("        status_watchdog\n");
        s.append("        ;;\n");
        s.append("    repair)\n");
        s.append("        cur=\"$(settings get secure enabled_accessibility_services 2>/dev/null)\"\n");
        s.append("        [ \"$cur\" = \"null\" ] && cur=\"\"\n");
        s.append("        if contains_service \"$cur\"; then was_missing=0; else was_missing=1; fi\n");
        s.append("        repair_accessibility \"$cur\" \"$was_missing\"\n");
        s.append("        ;;\n");
        s.append("    *)\n");
        s.append("        echo \"usage: $0 [start|stop|restart|status|repair]\"\n");
        s.append("        exit 2\n");
        s.append("        ;;\n");
        s.append("esac\n");
        return s.toString();
    }

    /** 스크립트를 base64 한 줄로 — 셸 {@code printf '%s' '<b64>' | base64 -d > 파일} 로 전송한다. */
    public static String scriptBase64() {
        return Base64.getEncoder().encodeToString(script().getBytes(StandardCharsets.UTF_8));
    }

    // ------------------------------------------------------------ 셸 명령

    /** ADB 연결이 살아 있는지 확인하는 한 줄. 출력에 {@link #PROBE} 가 있어야 한다. */
    public static String probeCommand() {
        return "echo " + PROBE;
    }

    /**
     * 자동 유지 부트스트랩 — 스크립트 설치 → 실행권한 → {@code WRITE_SECURE_SETTINGS} 부여 →
     * 무선 디버깅 키 만료 끄기 → 재부팅 뒤 5555 로 열리게 → 워치독 시작 → 상태 확인.
     * 마지막에 {@link #RESULT_MARKER} 를 찍어 명령 전체가 끝까지 돌았는지 확인한다.
     */
    public static String bootstrapCommand(String scriptBase64) {
        StringBuilder s = new StringBuilder();
        s.append("printf '%s' '").append(scriptBase64).append("' | base64 -d > ").append(REMOTE_SCRIPT).append('\n');
        s.append("chmod 755 ").append(REMOTE_SCRIPT).append(" 2>/dev/null || true\n");
        s.append("pm grant ").append(PKG).append(' ').append(WRITE_SECURE_SETTINGS).append('\n');
        s.append("settings put global ").append(SETTING_ADB_ALLOWED_CONNECTION_TIME).append(" 0 >/dev/null 2>&1 || true\n");
        s.append("setprop persist.adb.tcp.port ").append(ADB_PORT).append(" >/dev/null 2>&1 || true\n");
        s.append(startCommand()).append('\n');
        s.append(statusCommand()).append('\n');
        s.append("echo ").append(RESULT_MARKER).append('\n');
        return s.toString();
    }

    public static String startCommand() {
        return "sh " + REMOTE_SCRIPT + " start";
    }

    public static String statusCommand() {
        return "sh " + REMOTE_SCRIPT + " status";
    }

    public static String stopCommand() {
        return "sh " + REMOTE_SCRIPT + " stop";
    }

    public static String repairCommand() {
        return "sh " + REMOTE_SCRIPT + " repair";
    }

    // ------------------------------------------------------------ 파싱·판정

    /** {@code status} 출력을 key=value 로 읽는다. 모르는 줄·빈 줄은 조용히 넘긴다. */
    public static Status parseStatus(String output) {
        Status status = new Status();
        status.raw = output == null ? "" : output;
        if (output == null || output.isEmpty()) {
            return status;
        }
        String services = null;
        for (String line : output.split("\n")) {
            int eq = line.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = line.substring(0, eq).trim();
            String value = line.substring(eq + 1).trim();
            switch (key) {
                case "running":
                    status.running = "yes".equals(value);
                    break;
                case "pid":
                    status.pid = parseInt(value);
                    break;
                case "heartbeat":
                    status.heartbeat = parseLong(value);
                    break;
                case "app_pid":
                    status.appPid = parseInt(value);
                    break;
                case "accessibility_enabled":
                    status.accessibilityEnabled = "1".equals(value);
                    break;
                case "enabled_accessibility_services":
                    services = value;
                    break;
                case "version":
                    status.version = value;
                    break;
                case "poll_seconds":
                    status.pollSeconds = parseInt(value);
                    break;
                default:
                    break;
            }
        }
        status.services = services == null || "null".equals(services) ? "" : services;
        return status;
    }

    /** 워치독이 살아 있고 최근 15초 안에 하트비트를 찍었는지. */
    public static boolean isHealthy(Status status, long nowSeconds) {
        if (status == null || !status.running || status.pid <= 0 || !status.hasHeartbeat()) {
            return false;
        }
        long age = nowSeconds - status.heartbeat;
        return age >= -5L && age <= HEARTBEAT_TTL_SECONDS;
    }

    /**
     * 재부팅·접근성 연결·앱 실행 때 ADB 를 다시 두드려야 하는지.
     * 무장(true)돼 있고 워치독이 살아 있지 않으면(중지·하트비트 끊김·상태 없음) 다시 설치한다.
     */
    public static boolean shouldRearm(boolean armed, Status status, long nowSeconds) {
        return armed && !isHealthy(status, nowSeconds);
    }

    /** 안경 화면 한 줄 안내·진단 로그에 쓰는 짧은 설명. */
    public static String describe(Status status, long nowSeconds) {
        if (status == null || !status.running) {
            return "워치독 멈춤";
        }
        if (!status.hasHeartbeat()) {
            return "워치독 pid " + status.pid + " · 하트비트 없음";
        }
        long age = Math.max(0L, nowSeconds - status.heartbeat);
        return "워치독 pid " + status.pid + " · " + age + "초 전";
    }

    /** bootstrap 출력에서 워치독 시작 줄을 찾는다("started pid=123 …" / "already running pid=123 …"). */
    public static boolean startSucceeded(String bootstrapOutput) {
        if (bootstrapOutput == null) {
            return false;
        }
        return bootstrapOutput.contains("started pid=") || bootstrapOutput.contains("already running pid=");
    }

    /** bootstrap 출력에 결과 표시가 있는지 — 셸 명령이 끝까지 돌았는지. */
    public static boolean bootstrapFinished(String bootstrapOutput) {
        return bootstrapOutput != null && bootstrapOutput.contains(RESULT_MARKER);
    }

    /**
     * ADB 연결 실패 코드를 사용자 안내(짧은 줄)와 진단 로그로 바꾼다.
     *
     * @param code {@link #errorCode} 가 돌려주는 값: refused / unauthorized / tls / timeout / …
     */
    public static Result explainError(String code) {
        String value = code == null ? "" : code;
        if (value.equals("refused") || value.toLowerCase(java.util.Locale.US).contains("refused")) {
            return new Result(false, "로컬 ADB 꺼짐 — USB 디버깅을 켜 주세요",
                    "자동유지 실패 — 로컬 ADB 연결 안 됨(USB 디버깅 꺼짐)");
        }
        if (value.equals("unauthorized") || value.equals("auth_failed")) {
            return new Result(false, "ADB 허용 필요 — 안경 확인창을 눌러 주세요",
                    "자동유지 실패 — ADB 키 미허용(안경 확인창 또는 무선 디버깅 페어링 필요)");
        }
        if (value.equals("tls")) {
            return new Result(false, "무선 디버깅 페어링이 필요합니다",
                    "자동유지 실패 — adbd 가 TLS 연결을 요구(무선 디버깅 페어링 필요)");
        }
        if (value.equals("timeout") || value.startsWith("SocketTimeoutException")) {
            return new Result(false, "ADB 응답 없음 — 다시 시도해 주세요",
                    "자동유지 실패 — ADB 응답 시간 초과");
        }
        if (value.equals("probe")) {
            return new Result(false, "로컬 ADB 응답이 이상합니다 — 다시 시도해 주세요",
                    "자동유지 실패 — ADB 확인 문구가 오지 않음");
        }
        return new Result(false, "자동 유지 실패 — 진단 로그를 보세요",
                "자동유지 실패 — " + (value.isEmpty() ? "알 수 없음" : value));
    }

    /** 성공 결과 한 벌 — 화면 안내와 진단 로그. */
    public static Result success(Status status, long nowSeconds) {
        String desc = describe(status, nowSeconds);
        return new Result(true, "자동 유지 완료 — " + desc, "자동유지 워치독 시작 · " + desc);
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    private static long parseLong(String value) {
        try {
            return Long.parseLong(value.trim());
        } catch (RuntimeException ignored) {
            return 0L;
        }
    }
}
