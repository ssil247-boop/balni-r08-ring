# 변경 기록

## 1.9 (2026-12-17)

사용자 요청 — **"사설앱이잖아. Github에 rokid nexus 앱 오픈소스 있을거야. 그런것도 참고해."**
로키드 안경 OS(YodaOS)가 앱을 나가거나 다리를 접을 때 서드파티 앱을 `force-stop` 하고 접근성을 꺼 버리는 문제를,
`Anezium/R08-Access-Bridge`·`Anezium/Rokid-Nexus` 의 오픈소스 방식(로컬 ADB 루프백 + 셸 접근성 워치독)을
참고해 해결했습니다. 두 저장소 모두 **Apache License 2.0** 이며 출처·참고 범위를 `NOTICE` 에 적었습니다.

### 1. 셸 워치독 — `core/SelfArmPlan`
- **1초마다** 접근성을 확인해 꺼져 있으면 다시 켜는 셸 스크립트 `balni-a11y-watchdog.sh` 를 만듭니다.
  - `/data/local/tmp/balni-a11y-watchdog.sh` 에 설치, PID·버전·하트비트·로그(64KB 회전) 파일을 같은 곳에 둡니다.
  - `settings get secure accessibility_enabled` / `enabled_accessibility_services` 로 우리 서비스
    (`com.balni.r08ring/com.balni.r08ring.service.RingA11yService`, 짧은 이름도)가 켜져 있는지 보고
    아니면 `settings put secure` 로 다시 켭니다.
  - 앱 프로세스(`pidof com.balni.r08ring`)가 없으면 **서비스 목록에서 잠깐 뺐다가 다시 넣어** 시스템이 서비스를
    다시 바인딩하게 하고, DUMP 권한으로 막힌 투명 `WakeActivity` 를 `am start` 해 force-stop 표시를 지우고
    앱·`RingKeepAliveService` 를 깨웁니다.
  - 이미 감시기가 돌고 있으면 새로 뜬 쪽이 물러나고(PID 파일의 하나만 유지), `start/stop/restart/status/repair` 를 지원합니다.
- 부트스트랩 명령: 스크립트 base64 푸시 → `chmod 755` → `pm grant com.balni.r08ring android.permission.WRITE_SECURE_SETTINGS`
  → `settings put global adb_allowed_connection_time 0` → `setprop persist.adb.tcp.port 5555` → `sh … start` → `sh … status` → 완료 표시.
- `status` 출력(key=value) 파서, 하트비트 **15초** TTL 건강 판정, 재무장 필요 판단(`shouldRearm`),
  오류 코드(연결 거부·키 미허용·TLS 요구·시간 초과)를 짧은 안내와 진단 줄로 바꾸는 표를 순수 클래스로 두어 테스트합니다.

### 2. 로컬 ADB 루프백 클라이언트 — `core/AdbProtocol`, `service/AdbLoopbackClient`, `service/SelfArmKey`
- 안경 자신의 adbd(`127.0.0.1:5555`)에 CNXN → AUTH(토큰 RSA-SHA1 서명 → 공개키) → OPEN(`shell:sh`) → WRTE/OKAY 로
  셸 명령을 보내고 출력을 모으는 최소 ADB 클라이언트를 외부 라이브러리 없이 Java 로 새로 썼습니다.
  - 안드로이드 adb 전용 RSA 공개키 형식(524바이트: `modulus_size_words`·`n0inv`·`modulus`·`rr`·`exponent`)도 직접 만듭니다.
  - 실패는 예외 대신 코드로: `refused`(USB 디버깅 꺼짐), `unauthorized`(키 미허용), `tls`(무선 디버깅 페어링 필요), `timeout`.
  - 앱 전용 RSA-2048 ADB 키를 처음 한 번 만들어 개인 저장소(MODE_PRIVATE)에 보관합니다.
- **한계(솔직히)**: `kadb` 같은 SPAKE2/TLS **무선 디버깅 자동 페어링은 넣지 않았습니다**(오프라인 빌드 환경에 의존성 없음).
  이 버전은 안경 설정에서 USB 디버깅이 켜져 로컬 ADB 루프백이 열려 있고 키가 허용된 기기에서 버튼 한 번으로 동작합니다.
  처음 연결 때 안경에 "USB 디버깅 허용" 확인이 뜨면 한 번 눌러 주세요. 페어링이 안 돼 있으면 버튼이 사유를 알려 줍니다.

### 3. 자동 유지 실행기 — `service/SelfArmController`, `service/WakeActivity`
- 부가기능 **맨 아래 진단 로그 위**에 **`접근성 자동 유지` (값 `Self-arm`)** 줄을 추가했습니다.
  누르면 `접근성 자동 유지 설정 중…` → 로컬 ADB 로 부트스트랩 → `자동 유지 완료 — 워치독 pid NNN · N초 전`
  (실패면 사유: `로컬 ADB 꺼짐 — USB 디버깅을 켜 주세요` / `ADB 허용 필요 — 안경 확인창을 눌러 주세요` 등).
- `SelfArmController`: 한 번 성공하면 무장(`armed`)을 저장하고,
  **`BootReceiver`**(재부팅 후 4초·30초·90초 재시도), **`RingA11yService.onServiceConnected()`**(2초 뒤 워치독 생존 확인),
  **앱 실행**(`MainActivity.onResume`), **`RingKeepAliveService` 5초 감시에서 접근성 꺼짐 감지**(30초에 한 번 백업 재무장) 때
  워치독이 살아 있는지 확인하고 죽어 있으면 다시 설치합니다. 이미 살아 있으면 조용히 넘어갑니다.
- 성공하면 앱에 생긴 `WRITE_SECURE_SETTINGS` 권한으로 USB 디버깅을 켜 두고(`Settings.Global.ADB_ENABLED`) 무선 디버깅 키 만료를 끕니다.
- `WakeActivity`: `Theme.NoDisplay`, `exported="true"` + `android:permission="android.permission.DUMP"` (셸만 열 수 있음 — R08 `RecoveryActivity` 방식),
  `RingKeepAliveService.restartIfWanted(this)` 후 바로 `finish()`.
- 매니페스트에 `WRITE_SECURE_SETTINGS` 권한 선언을 추가했습니다(`pm grant` 가 통하려면 선언이 필요).
- 진단 로그(`RingDiagLog`)에 `자동유지 워치독 시작 · 워치독 pid …` / `자동유지 실패 — …` 를 남깁니다(같은 문구는 반복하지 않음).

### 4. 테스트·검증
- 단위 테스트 합계 **258개**(`:app` 231 + `:spp` 27) 전부 통과.
  - 신규 `SelfArmPlanTest` 16 (스크립트 1초 폴링·접근성 재켜기·재바인딩·웨이크 Activity, base64 왕복, 부트스트랩 명령 순서와 `pm grant`, 상태 파싱·null·깨진 출력,
    하트비트 15초 경계, 재무장 판정, 시작 줄·완료 표시, 오류 코드 안내, 성공 문구).
  - 신규 `AdbProtocolTest` 8 (명령 4문자 코드, 체크섬, 헤더·magic 검증, RSA-SHA1 서명 검증, adb 공개키 524바이트 구조의 n0inv·rr·exponent, 공개키 텍스트·NUL 페이로드).
  - `ManifestTest` +2 (`WRITE_SECURE_SETTINGS` 선언, `WakeActivity` exported/DUMP/NoDisplay/noHistory/excludeFromRecents).
  - `ServiceWiringTest` +5 (부가기능 줄 위치, MainActivity 실행·결과 표시, BootReceiver·접근성 서비스·감시 서비스 연결, 컨트롤러 로그·지연 재시도, WakeActivity·키 저장소).
  - `RingSettingsTest`: 부가기능 16줄, `Self-arm` 줄이 진단 로그 바로 위.
- 스트레스 시뮬레이션 **195가지** (기존 177 + 자동유지 18), 실패 0건.
- HUD 실제 한글 폰트 **17화면 × 2크기 = 34조합** 글자 겹침 0건 / 화면 밖 0건 — 부가기능 맨 아래 `접근성 자동 유지 / Self-arm` 화면과 완료 안내 포함(`docs/preview_extras_end_480x640.png`).

### 배포
- `versionCode 10` / `versionName 1.9`, release APK 는 이전과 같은 debug 키로 서명(덮어쓰기 설치 가능).
- `main` 푸시, `apk-latest` 릴리스 교체(`balni-r08-ring-1.9.apk`, `balni-r08-phone-bridge-1.4.apk`, `sha256.txt`).

## 1.8 (2026-12-17)

사용자 보고 — **"앱에서 나오면 접근성이 꺼져."** (로키드 안경에서 홈으로 나가거나 다른 앱을 띄우면
반지 조작이 멈춤), 이어서 **"너가 앱로그기록은 확인못해?"**

원인은 두 가지였습니다.
① 접근성 서비스가 `android:exported="false"` 로 선언돼 있어, 앱 태스크를 정리한 로키드(YodaOS)가
서비스를 다시 붙이려 해도 시스템이 바인딩을 거부했습니다.
② 감시 서비스(`RingKeepAliveService`)가 `stopWithTask` 기본값(`true`) 때문에 태스크와 함께 정리되고,
되살아나도 확인 주기가 60초라 한참 뒤에야 "꺼졌다"를 알았습니다.

### 1. 접근성 서비스 재바인딩 (`AndroidManifest.xml`)
- `RingA11yService` 에 **`android:exported="true"`** 와 **`android:stopWithTask="false"`** 를 적용했습니다.
  실제 접근은 `android.permission.BIND_ACCESSIBILITY_SERVICE` 를 가진 시스템만 가능하므로,
  외부 앱이 이 서비스에 붙는 경로는 열리지 않습니다.
- `RingKeepAliveService` 에도 **`android:stopWithTask="false"`** 를 적용해 태스크가 닫혀도 살아남게 했습니다.

### 2. 태스크가 닫히면 스스로를 다시 예약 (`RingKeepAliveService`)
- `onTaskRemoved(Intent)` 를 새로 넣었습니다 — 앱 태스크가 닫히면 5초를 기다리지 않고 **즉시** 감시를
  다시 걸고, 프로세스가 통째로 죽는 경우를 대비해 **0.5초 뒤 `AlarmManager`** 로 자기 자신을 다시 예약합니다
  (`setExactAndAllowWhileIdle`, 정확한 알람 권한이 없는 기기에서는 `setAndAllowWhileIdle`).
- 확인 주기 `WATCH_MS` 를 **60초 → 5초** 로 당겼습니다. 접근성이 꺼지면 5초 안에 감지해
  `AccessibilityFixer.tryEnable()`(셸 권한이 있는 기기)와 알림 경고를 즉시 갱신하고, BLE 재연결도 5초 주기로 확인합니다.
  알림은 접근성이 꺼져 있을 때만 **경고 채널**(IMPORTANCE_DEFAULT, `setOnlyAlertOnce`)로 바뀝니다.
- 시작 경로를 안드로이드 8+ 표준인 **`startForegroundService`** 로 통일했습니다 —
  `MainActivity.connectNow()`, `BootReceiver` → `restartIfWanted()`, 되살리기 알람(PendingIntent.getForegroundService).

### 3. 판단은 core 로 (신규 `core/KeepAlivePlan`, `core/AccessibilityState`)
- `KeepAlivePlan` — 감시 주기, 시작 방식(8+ 포그라운드), 태스크 종료 시 재예약, 재연결 시점,
  경고 표시, 알람 시각, 알림 문구를 한 곳에 모았습니다(순수 클래스라 테스트·시뮬레이션이 그대로 씁니다).
- `AccessibilityState` — `ENABLED_ACCESSIBILITY_SERVICES` 판정. 예전 `contains()` 는 **짧은 이름**
  (`패키지/.service.RingA11yService`)을 못 찾고 **앞부분만 같은 다른 패키지**를 우리 것으로 착각했습니다.
  이제 항목을 `패키지/클래스` 로 풀어 정확히 비교하고, 덧붙일 때 빈 항목·끝 콜론을 정리하며 중복을 만들지 않습니다.

### 4. 안경에서 보는 진단 로그 (신규 `core/DiagLog`, `service/RingDiagLog`)
- 원격에서 기기 logcat 을 볼 수 없어, 앱이 스스로 중요한 사건을 **최대 25줄** 남깁니다
  (SharedPreferences 저장 — 앱을 나갔다 와도 유지). 기록 항목:
  접근성 `onServiceConnected` / `onUnbind` / `onDestroy`, 감시 서비스 시작, 앱 태스크 닫힘,
  접근성 꺼짐·다시 켜짐(상태가 **바뀔 때만**), 셸로 다시 켬, 최근 반지 키(`keyCode` + `deviceName`).
- 반지는 누를 때마다 키를 보내므로 **연달아 오는 키는 마지막 한 줄만 갱신**합니다(도배 방지).
  앱 화면 **안**에서 누른 키(`MainActivity.dispatchKeyEvent`)도 같은 줄에 남겨, 진단 로그 화면을 보면서
  반지를 눌러 바로 확인할 수 있습니다.
  표기는 `18:53:17 [키] R08-1234 · 탭 85` 처럼 장치 이름을 앞에 둬, 좁은 화면에서 끝이 잘려도
  "어떤 이름으로 잡히는지"는 남습니다. 같은 날은 `HH:mm:ss`, 다른 날은 `MM-dd HH:mm`.
- 부가기능 맨 아래 **`진단 로그 보기`**(15번째 줄) → 최신 기록이 위로 오는 스크롤 목록 화면.
  2터치(뒤로)를 누르면 부가기능 맨 아래 줄로 돌아옵니다.

### 5. 테스트·검증
- 신규 단위 테스트 — `KeepAlivePlanTest` 7, `AccessibilityStateTest` 7, `DiagLogTest` 9,
  `ManifestTest` 6(매니페스트 속성을 실제 파일에서 확인: 접근성 exported/stopWithTask/권한,
  감시 서비스 stopWithTask, 부팅 리시버, 필요한 권한), `ServiceWiringTest` 7(시작 경로·앱 안 키 기록이
  `startForegroundService` 로 이어지는지, 예전 `startService` 가 남지 않았는지).
- `HudLayoutTest` 에 진단 로그 화면(25줄, 아주 긴 장치 이름)과 마지막 줄 스크롤 도달 검사를 추가했습니다.
- 스트레스 시뮬레이션에 **유지 17 시나리오** 추가(총 **177가지**, 실패 0건) — 태스크 10번 닫기,
  5초 주기(1분 12회), 해제/재연결, 접근성 100회 전환, 알람 시각, 재연결 조건, 알림 문구, 로그 25줄·키 1줄.
- 단위 테스트 합계 **227개**(`:app` 200 + `:spp` 27) 전부 통과.
- HUD 실제 한글 폰트 검사 **16화면 × 2크기 = 32조합** 글자 겹침 0건 / 화면 밖 0건(`docs/preview_diag_480x640.png`).

### 배포
- `versionCode 9` / `versionName 1.8`, release APK 는 이전과 같은 debug 키로 서명(덮어쓰기 설치 가능).
- `main` 푸시, `apk-latest` 릴리스 교체(`balni-r08-ring-1.8.apk`, `balni-r08-phone-bridge-1.4.apk`,
  `sha256.txt`).

## 1.7 (2026-12-17)

사용자 보고 — **"링앱은 왜 자꾸 앱에서 나오면 링이 작동이 안되는것 같지?"**, 확인 결과 **"소리도 안나"**.

원인은 `service/MediaGuard` 였습니다. 화면이 꺼져 있거나 키가 미디어 세션으로 라우팅되면 반지의
`KEYCODE_MEDIA_PLAY_PAUSE` / `KEYCODE_MEDIA_NEXT` / `KEYCODE_MEDIA_PREVIOUS` 가 접근성 서비스가 아니라
**미디어 세션 콜백**으로 갑니다. 그 콜백이 `return enabled;` 한 줄로 키를 **그냥 삼켰습니다** —
접근성 서비스로 넘기지 않았으므로 제스처도, 확인음도 없었습니다(앱 밖에서만).

### 1. 미디어 세션 → 접근성 서비스 키 포워딩 (`service/MediaGuard`, `service/RingA11yService`)
- `MediaGuard.Listener`(`boolean onMediaKey(KeyEvent)`)를 두고, `onMediaButtonEvent` 에서
  `Intent.EXTRA_KEY_EVENT` 를 꺼내 `RingA11yService.handleMediaButtonKey(KeyEvent)` 로 넘깁니다.
  돌려받은 값이 곧 "이 키를 우리가 가져갈지" 입니다.
- `PlaybackState` 에 **ACTION_PLAY·PAUSE·PLAY_PAUSE·SKIP_TO_NEXT·SKIP_TO_PREVIOUS·STOP** 액션을 명시하고
  상태를 `STATE_PAUSED` 로 두었습니다. 액션이 비어 있거나 세션이 재생 상태로 보이지 않으면 안드로이드가
  반지 키를 다른 앱으로 보낼 수 있습니다.
- `RingA11yService.handleMediaButtonKey()` — 앱 화면이 앞이면 Activity 에 맡기고 삼키기만,
  절전이면 '뚜' 소리만, 그 밖에는 `KeyGesture` → `GestureRouter` → `RingSound` 로 정상 실행합니다.
- 제스처 실행부를 `runGesture()` 하나로 모아 앱 안(Activity)·밖(접근성)이 같은 표(`SoundPlan`)를 씁니다.

### 2. 두 길이 같은 누름을 두 번 실행하지 않게 — `core/MediaKeyRelay` (신규, 순수 클래스)
- 접근성 서비스(`onKeyEvent`)와 미디어 세션(`onMediaButtonEvent`)이 **같은 누름**을 모두 받을 수 있어,
  그대로 이으면 앱 밖에서 '두 칸'이 됩니다. **60ms**(`SAME_KEY_MS`, `KeyDebounce` 와 같은 값) 안에 같은 키를
  다른 길이 처리했으면 실행하지 않습니다.
  - 접근성 쪽이 먼저 처리 → 미디어 세션은 `DUPLICATE`, 그 키의 UP 은 `SWALLOW`(60ms 를 넘겨 도착해도 실행 금지).
  - 미디어 세션 쪽이 먼저 처리 → 접근성 쪽 `onKeyEvent` 도 같은 창에서 삼킵니다.
- 미디어 세션은 `ACTION_DOWN` 만 주고 UP 을 주지 않는 경우가 있어, DOWN 을 기억했다가 **640ms**
  (`SETTLE_MS = HOLD_MS + 120`) 뒤 짧은 탭·스와이프로 확정합니다. 그 뒤 **1.5초**(`LATE_UP_MS`) 안에
  늦게 오는 UP 은 버립니다. 반복 DOWN(`repeatCount > 0`)이 `HOLD_MS` 를 넘기면 길게 누르기로 확정합니다.

### 3. 앱 밖 입력 판정 강화 (`InputPolicy` 유지 + 보강)
- `RingA11yService.isRingDevice()` — `InputPolicy` 가 거부해도 `RingPrefs.wantConnected()` 이면서
  `KeyMap.isMediaKey()` 인 키는 받습니다. BLE 가 잠깐 끊겨 재연결 중이어도 반지는 HID 로 붙어 있을 수 있습니다.
- `handleMediaButtonKey()` 도 같은 규칙입니다. 반대로 사용자가 **해제**를 눌러 `wantConnected() == false` 이면
  미디어 세션 콜백이 `false` 를 돌려주어 키를 **시스템(음악 앱·헤드셋)에 그대로 통과**시킵니다.
  (전에는 가드가 켜져 있으면 무엇이든 삼켰습니다.)

### 4. 테스트·시뮬레이션
- 신규 `MediaKeyRelayTest` **14개**: 미디어 세션 단독 탭·스와이프, UP 없이 DOWN 만 왔을 때 확정,
  반복 DOWN 홀드, 접근성/미디어 두 경로가 겹칠 때 1회, 60ms 경계, reset.
- `StressSimulationTest` 에 **포워딩 20 시나리오** 추가(총 **160가지**, 실패 0건).
- **두 길 무작위 검사**: 200스트림 × 25누름 = **5,000누름**을 접근성 먼저/미디어 먼저/미디어만/
  DOWN 만/접근성만 다섯 방식으로 섞어 흘려보내 **"한 누름은 정확히 한 번만 실행" 위반 0회**.
- 단위 테스트 합계 **189개**(`:app` 162 + `:spp` 27) 전부 통과.

### 배포
- `versionCode 8` / `versionName 1.7`, release APK 는 이전과 같은 debug 키로 서명(덮어쓰기 설치 가능).
- `main` 푸시, `apk-latest` 릴리스 교체(`balni-r08-ring-1.7.apk`, `balni-r08-phone-bridge-1.4.apk`,
  `sha256.txt`).

## 1.6 (2026-12-17)

사용자 요청 — **"링앱도 전보단 터치가 먹지만 아직도 와리가리해. 그리고 터치음도 좀 더 부드럽게해.
터치와 스크롤 더 개선해. 시뮬레이션 100번이상해. 다됐다고 거짓말말구"**.

1.5 로 입력이 버려지던 문제(이름·타이머)는 풀렸지만, 남은 "와리가리"는 다른 원인이었습니다 —
① 손가락을 떼는 순간 반지가 같은 방향 스와이프를 한 번 더 보내 **두 칸** 이동,
② 떼며 튄 손가락이 반대 방향으로 한 번 더 잡혀 **커서가 제자리로 되돌아옴**,
③ 안경 다리 터치패드에 손가락을 얹었다 떼는 60px 안팎 움직임이 스와이프로 처리됨.

### 1. 스와이프 안정화 게이트 — 앱 안·밖이 같은 규칙 (`core/GestureRouter`)
- 게이트를 서비스(`RingA11yService`)와 Activity(`MainActivity`)에 각각 두면 한쪽만 고쳐질 수 있어,
  **두 곳이 함께 쓰는 라우터**에 넣었습니다.
- **같은 방향 연속 스와이프 340ms**(`SWIPE_REPEAT_MS`) 안 → `NOTHING`(중복).
- **직전 스와이프 뒤 420ms**(`SWIPE_REBOUND_MS`) 안 **반대 방향** → `NOTHING`(손가락이 떼며 튄 반동).
- 버려진 스와이프는 **게이트 시각을 밀지 않습니다** — 버려진 입력이 기준을 밀면 계속 쓸어도 커서가
  멈추기 때문입니다.
- 반동으로 버려져도 **대기 중이던 1탭은 살아 있습니다**(콤보 후보를 잃지 않음).
- `TapCore.BOUNCE_MS` 35 → **75ms**: 반지가 눌렀다 뗄 때 물리 스위치와 정전식 센서가 40~70ms 사이로
  두 번 잡히는 것이 진짜 2터치로 세어져 "1터치 하려다 뒤로가기"가 났습니다. 창(480ms)은 그대로.
- `input/SwipeInput.THRESHOLD_PX` 56 → **72px**: 얹었다 떼는 움직임은 탭으로 남습니다.
- `input/MoveGate.INTERVAL_MS` 260 → **340ms**: 한 번 쓸었는데 키(DPAD·미디어)와 스크롤 축이
  270~330ms 사이로 갈라져 들어와 두 번째 이동이 커서를 되돌리던 경우를 막습니다. 터치패드 스와이프·
  스크롤 축·DPAD 키 세 경로가 모두 이 문지기를 지납니다.
- 새 **`core/KeyDebounce`**(`SAME_KEY_MS = 60ms`): `ACTION_UP` 직후 같은 키 재입력, UP 없이 같은
  DOWN 반복을 한 번의 누름으로 보고 버립니다. 접근성 서비스와 Activity 양쪽 `onKeyEvent`/`handleRingKey`
  에서 반복 DOWN(길게 누르기의 `repeatCount`)도 그대로 걸러 냅니다.

### 2. 부드러운 확인음 (`core/ToneGen`, `audio/RingSound`)
- 1100~1350Hz 의 날카로운 고음을 버리고 **저·중음 물방울/마림바 톤**으로 전면 교체했습니다.
  - 탭 **580Hz·28ms·진폭 0.24**, 위 **660Hz·24ms·0.22**, 아래 **480Hz·24ms·0.22**,
    확정 **520→660Hz 두 음·52ms·0.25**, 절전 차단 **260Hz·45ms·0.20**.
- 째지는 소리는 세 가지를 함께 없앴습니다 — ① 고조파 없는 **순수 사인파**, ② 진폭 0.55 → 0.20~0.25
  (작은 안경 스피커에서 클리핑 없음), ③ 시작·끝 **8ms raised-cosine(코사인) 페이드**(예전 3ms 선형은
  기울기가 갑자기 꺾여 딱딱한 '틱'이 들렸습니다). 양끝 샘플이 정확히 0 이라 클릭 노이즈가 없습니다.
- `RingSound`: 나중에 만든 `AudioTrack` 에도 사용자가 고른 볼륨을 적용하고(예전에는 먼저 부른
  `setVolume` 이 무시됨), `AudioTrack` 을 못 쓰는 기기의 시스템 대체음 볼륨을 80 → 60 으로 낮췄습니다.

### 3. 시뮬레이션 120회 이상 (`StressSimulationTest`)
- 앱이 실제로 쓰는 클래스 그대로(장치 판정 → 키 중복 → 제스처 → 라우터 → 소리 → 파형) **140가지
  시나리오**를 실행하고 **실패 0건**을 확인했습니다.
  - 반동(와리가리) **20** · 같은 방향 중복 **15** · 75ms 바운스 **15** · 1~4터치/콤보/홀드/절전/앱 앞뒤 **27** ·
    `Virtual`·`null`·연결/미연결 장치 **33** · 부드러운 파형(주파수·길이·진폭·RMS·코사인 페이드) **17** ·
    키 중복 **6** · 배터리 **7**.
- 사람이 짜 둔 시나리오가 놓치는 간격까지 훑는 **무작위 스트림 200개 × 40입력 = 8,000입력**(고정 씨앗)을
  추가했습니다. 성질은 하나 — **커서가 두 번 움직인 간격은 언제나 340ms 이상**. 위반 **0회**,
  커서 이동 2,255회.
- 단위 테스트 합계 **175개**(`:app` 148 + `:spp` 27) 전부 통과.

### 배포
- `versionCode 7` / `versionName 1.6`, release APK 는 이전과 같은 debug 키로 서명(덮어쓰기 설치 가능).
- `main` 푸시, `apk-latest` 릴리스 교체(`balni-r08-ring-1.6.apk`, `balni-r08-phone-bridge-1.4.apk`,
  `sha256.txt`).

## 1.5 (2026-12-17)

사용자 요청 — **"터치가 잘안먹어. 터치가 먹었는지 안경에서 소리나게해줘. 왜 링이 작동터치 및 스와이프가 잘안되지?"**, **"반지 배터리 표시해주고"**.

터치가 안 먹는 원인은 세 가지가 겹쳐 있었습니다 — ① 반지 키가 블루투스 HID/AVRCP/가상 입력으로 들어오면
이름 검사에서 통째로 버려짐, ② 2·3터치 때 확정 타이머가 연장되지 않아 1터치로 확정됨,
③ 연속 탭 창(320ms)이 작은 반지에 너무 좁음. 셋을 모두 고치고, 눈이 아니라 귀로 확인할 수 있게
**짧은 확인음**을 넣었습니다.

### 터치 확인음 — 안경 스피커로 바로
- `core/ToneGen`(순수 파형) + `audio/RingSound`(재생). 파형은 앱이 켜질 때 미리 16비트 PCM 으로
  계산해 두고, 소리마다 `AudioTrack`(MODE_STATIC) 하나에 미리 채워 둡니다. 재생은
  `stop() → reloadStaticData() → play()` 뿐이라 버퍼 쓰기·리샘플링이 없습니다. AudioTrack 을 만들 수
  없는 기기에서는 `ToneGenerator` 시스템 음으로 같은 뜻을 전합니다.
- 안경은 블루투스(A2DP) 스피커로 붙어 있어 `USAGE_MEDIA` 로 보내 안경 쪽으로 소리가 가게 했고,
  재생은 전용 스레드에서 해 접근성 서비스의 키 처리(메인 스레드)를 막지 않습니다.
- 소리 구분: **탭 = 틱(1100Hz·22ms)**, **위 스와이프 = 톡(1350Hz)**, **아래 = 톡(880Hz)**,
  **동작 확정(1~4터치·홀드·콤보) = 띠릭(980→1320Hz 두 음·42ms)**, **절전 차단 = 뚜(360Hz·55ms)**.
  시작·끝에 3ms 페이드를 넣어 '지직' 잡음 없이 끊깁니다.
- `RingSettings.soundFeedback`(기본 **켜짐**) + 부가기능 **14번째 줄 "터치 확인음"** 으로 끄고 켭니다.
  `RingA11yService`(앱 밖)와 `MainActivity`(앱 안) 모두 같은 순간에 같은 소리를 냅니다.

### 반지 입력 필터 완화 — 왜 터치가 버려졌나
- 예전 `RingA11yService.isRingDevice()` 는 입력 장치 이름에 `R08/SR08/QRING/COLMI` 가 없거나
  `event.getDevice()` 가 null 이면 **전부 무시**했습니다. 반지가 안드로이드 블루투스 HID 키보드나
  AVRCP 미디어 키, 이름이 `Virtual` 인 가상 입력으로 다시 붙는 순간 키가 사라졌습니다.
- `RingMatcher.isAcceptableRingInput(deviceName, isExternal, isMediaOrMappedKey, ringConnected)`
  (+BLE 반지 이름까지 넘기는 오버로드)로 규칙을 한 곳에 모았습니다.
  ① 이름이 반지이거나 BLE 로 붙은 반지와 같은 이름이면 언제나 수락,
  ② 이름을 알 수 없어도 **반지가 BLE 로 연결 중**이면 외부(블루투스·USB·가상) 장치 키 또는
  `MEDIA_PLAY_PAUSE/PLAY/PAUSE/NEXT/PREVIOUS` 를 수락(`device == null`, `Virtual` 포함).
- 다만 앱 **밖**에서는 안경 다리 터치패드의 `DPAD_LEFT/RIGHT/UP/DOWN/CENTER` 와 뒤로·볼륨 키를
  반지 이름이 확인된 경우에만 받습니다 — 다른 앱의 커서·볼륨을 가로채지 않기 위해서입니다.

### 연속 터치 타이머 버그 · 창 넓힘
- `TapCore.DEFAULT_WINDOW_MS` 320 → **480ms**, `BOUNCE_MS` 45 → **35ms**. 작은 반지에 손가락이
  연달아 닿을 때 2·3·4터치가 하나로 뭉개지지 않습니다(느린 3연타도 3터치).
- `RingA11yService.dispatch(WAIT)`·`MainActivity.handleResult(WAIT)` 이 `if (!pendingFlush)` 만 보고
  있어 **두 번째 탭에서 타이머가 연장되지 않았습니다**. 이제 매번 `removeCallbacks(flushRunnable)`
  후 새 마감 시각으로 다시 예약합니다 → 2·3터치가 제대로 이어집니다.
- HID/AVRCP 로 `ACTION_DOWN` 없이 `ACTION_UP` 만 오는 경우에도 `duration = 0` 인 짧은 탭/스와이프로
  처리합니다(예전에는 `downKey` 불일치로 버려졌습니다).

### 반지 배터리 표시
- `RingBle`: CCCD 알림(`onDescriptorWrite` → `onNotificationsReady`) 직후 `requestBattery()` 를 보내고,
  **2초 뒤에도 값이 없으면(`lastBattery < 0`) 한 번 더** 요청합니다. 값이 오면 대기 요청은 취소.
- `core/BatteryText` 로 표기를 한 곳에 모았습니다 — 값이 없으면 **`반지 --%`**(자리를 지켜 값이 와도
  글자가 움직이지 않음), 보통 **`반지 82%`**, 충전 중 **`충전 82%`**. 안경 상단 오른쪽이 늘 이 표기를 씁니다.
- `RingKeepAliveService` 상단 알림도 `반지 입력 대기 중 · 반지 82%` 처럼 배터리를 함께 보여 주고,
  배터리·연결이 바뀌면 `RingHub` 옵저버로 알림을 즉시 갱신합니다.

### 판단을 순수 클래스로 모음 — 앱 안·밖이 같은 규칙
입력 처리 판단이 Android 코드 안에 흩어져 있어 앱 안(Activity)과 밖(접근성 서비스)이 서로 다르게
동작할 수 있었고, 시뮬레이션으로 검증할 수도 없었습니다. 네 가지를 `core/` 로 옮겼습니다.
- `core/KeyGesture` — 키 + 누른 시간 → 탭·위/아래 스와이프·홀드·뒤로. DOWN 없이 UP 만 온 입력은
  길게 누르기로 볼 수 없어(길이 0) 탭으로 처리. 두 곳에 따로 있던 코드를 하나로 합쳤습니다.
- `core/InputPolicy` — 이름·외부 장치·연결 상태·키로 '반지 입력인가'를 판정. 두 곳이 같은 기준을 씁니다.
- `core/SoundPlan` — 제스처 결과 → 확인음(틱/톡↑/톡↓/띠릭/뚜). 앱 안·밖이 같은 소리를 냅니다.
- `core/BatteryPlan` — 배터리 재요청 시점(2초)과 주기(3분) 규칙.

### 검증
- 단위 테스트 **164개 전부 통과** — `:spp` 27개 + `:app` 137개(1.4 의 108 + 신규 29:
  `ToneGenTest` 9, `RingMatcherTest` 5, `TapCoreTest` 4, `HudLayoutTest` 3, `BatteryTextTest` 3,
  `RingSettingsTest` 2, `KeyMapTest` 1, `StressSimulationTest` 2). 창이 480ms 로 넓어진 것에 맞춰
  시각을 고친 기존 테스트: `GestureRouterTest` 3건, `SimulationTest` 4건(검사하는 동작은 그대로).
- **스트레스 시뮬레이션 107가지 상황, 실패 0건** — `StressSimulationTest` 가 앱이 실제로 쓰는 클래스
  그대로 입력 장치 이름 → `InputPolicy` → `KeyGesture` → `GestureRouter` → `SoundPlan` → `ToneGen`
  순서로 끝까지 돌립니다.
  · 입력 장치 52조합: `null`·`Virtual`·`R08-1234`·`Rokid Glasses`·`AVRCP` × 연결/미연결 ×
    탭·스와이프·DPAD·볼륨·뒤로 키 (반지 이름은 미연결에서도 수락, 이름을 모르는 장치는 연결 중일 때만
    미디어/탭 키 수락, DPAD·볼륨·뒤로는 반지 이름일 때만)
  · DOWN 없이 UP 만 온 입력 6가지(탭·스와이프·뒤로·2터치 이어짐)
  · 연속 터치 13가지: 바운스 경계 30/34/36/50ms, 150~470ms 2터치, 3터치, 4터치 즉시 확정,
    500ms 이상 분리 탭, 두 번째·세 번째 탭에서 마감이 뒤로 밀리는지(타이머 재예약), 창 직전/직후
  · 제스처 10가지: 위/아래 스와이프, 1탭+스와이프 콤보(켜짐/꺼짐), 520ms 홀드, 519ms 탭,
    절전 차단(탭·스와이프·홀드), 절전 복귀, 홀드 끄기
  · 앱 안/밖 5가지: `mainForeground` true/false 에서 결과·소리가 같은지, 중간에 전환해도 2터치가
    이어지는지, 돌아와도 타이머가 살아 있는지
  · 배터리 7가지: 즉시 수신(재요청 0회) / 2초 지연(재요청 1회) / 응답 없음(`반지 --%`) / 충전 표기 /
    알림 꼬리표 / 0%·100%·범위 밖
  · 확인음 파형 8가지: 다섯 소리의 길이·샘플 수·클리핑 없음·무음 아님(RMS)·서로 다름·확정음 두 음·
    차단음이 가장 낮음
- HUD 검증 30조합(15화면 × 480×640·480×480) **글자 겹침 0건 / 넘침 0건 / 화면 밖 0건** 통과,
  `docs/` 미리보기 재생성(부가기능 14줄 포함).
- 릴리스 APK 두 개 모두 1.0~1.4 와 같은 debug 키로 서명: `balni-r08-ring-1.5.apk`(versionCode 6 / 1.5),
  `balni-r08-phone-bridge-1.4.apk`(versionCode 1 / 1.4, 변경 없음).
- 릴리스 자산을 다시 내려받아 sha256·versionCode·서명을 원격에서 재확인.

## 1.4 (2026-12-17)

사용자 요청 — **"기능선택사항에 피클앱을 음성으로 실행시키는것 추가해줄수 있어. 반지터치로 실행시 하이로키드 ai말구 너를 불러서 질문하게"**, **"그것도 한번에 만들어줘"**.

1.3 의 '피클 (음성 질문)' 은 안경에 피클 앱이 없으면 `pickle://call` 이 열리지 않아 그대로 막혔다.
1.4 는 **폰에 초경량 브릿지 앱을 한 번 설치**하면, 반지 터치가 블루투스로 폰에 닿아 폰의 피클 통화를
연다(안경의 블루투스 마이크·스피커로 그대로 대화).

### 안경 앱 1.4 (versionCode 5)
- '피클 (음성 질문)' 실행 경로를 세 단계로 넓혔다 — `core/PicklePlan`.
  1. 안경에 피클 앱이 있으면 그 자리에서(딥링크 `pickle://call` → 없으면 이름에 pickle 이 든 앱 런처).
  2. 없으면 **블루투스 SPP** 로 짝지어 둔 폰의 `BalniPickleBridge` 에 `pickle_call` 한 줄을 보낸다.
  3. 폰 브릿지도 응답이 없을 때만 **`폰에 Balni 피클 브릿지를 켜 주세요`** 안내.
- `service/PickleBridgeClient` — 짝지은 폰(주요 기기 클래스 0x200)을 먼저, insecure → secure RFCOMM 순서로
  붙는다. 화면을 열 때 미리 붙어 두어 반지 터치 순간에는 소켓을 새로 열지 않고, 붙어 있지 않으면
  짧게(최대 4초) 붙어 보는 일을 백그라운드로 넘겨 입력이 멈추지 않게 했다. 연결은 계속 살려 둔다.
- 폰이 돌려준 결과를 안경 아래 한 줄로 표시한다 — `피클 열림 — 말해 보세요` / `폰에서 피클 열림` /
  `폰 알림을 눌러 피클 열기` / `폰에 피클 앱이 없습니다`.

### 폰 브릿지 앱 1.4 (신규 — 패키지 `com.balni.r08ring.phone`, versionCode 1)
- `PickleBridgeService` 포그라운드 서비스(connectedDevice)가 insecure + secure RFCOMM SPP 서버
  (`a7c4e210-8b3d-4f92-9c11-6e2d5a4b8f10`)를 열고 안경의 접속을 받는다.
- `pickle_call` 을 받으면 ① `pickle://call` 딥링크 ② 없으면 이름에 pickle 이 든 앱 런처
  ③ 둘 다 없으면 `none`. 결과를 `call_result` 로 안경에 돌려주고, 알림과 화면에 마지막 호출 시각을 남긴다.
- 화면 한 장: **브릿지 켜기/끄기**(기본 켜짐, 부팅·업데이트 뒤 자동 재시작), **피클 앱 연결 테스트**,
  **마지막 안경 호출**, **다른 앱 위에 표시 허용**.
- 폰에서 블루투스를 껐다 켜면 SPP 서버 소켓이 죽으므로, 상태 방송을 받아 **스스로 서버를 다시 연다**
  (앱을 다시 열 필요 없음).
- 왜 '다른 앱 위에 표시'인가: 안드로이드 10+ 는 포그라운드 서비스에서 화면 열기를 막는다. 이 권한이
  있으면 백그라운드 화면 열기가 허용되고, 없으면 같은 동작을 **알림(눌러서 열기)** 으로 대신하며 그
  사실을 폰 화면과 안경 양쪽에 표시한다. 폰이 잠겨 있어도 반지 터치로 바로 열리게 하려면 한 번 허용이 필요하다.

### 프로토콜 (`:spp` 공용 모듈 신규)
- 안경·폰이 같은 코드를 쓴다. 줄바꿈으로 끝나는 평평한 JSON 한 줄(`v`·`t`·`id`·`ts`), 종류는
  `hello`·`welcome`·`pickle_call`·`call_result`·`ping`·`pong`, 최대 2048바이트, 모르는 버전(v≠1)은 거부.
- 안드로이드 `org.json` 대신 필요한 만큼만 구현한 `FlatJson`(중첩 거부·길이 제한·깨진 줄 거부)을 두어
  순수 JVM 에서 파싱·패킷·라우팅을 그대로 테스트한다. `PhoneCallRoute`·`CallLog` 도 여기에 있다.

### 긴급 수정 — 앱 밖에서 반지가 안 먹던 문제
사용자 보고 — **"왜 스마트링앱안에서만 반지가 작동하지. 항상 스마트링이 작동해야지. 24시간 앱 밖에서도"**.

- **원인**: `RingA11yService.isOwnAppActive()` 가 `ActivityManager.getRunningAppProcesses()` 의
  `IMPORTANCE_FOREGROUND` 를 봤다. `RingKeepAliveService`(포그라운드 서비스)와 접근성 서비스가
  살아 있는 동안에는 앱을 나가도 프로세스 importance 가 FOREGROUND 로 남아 **항상 '앱 안'으로 잘못 판정**,
  `onKeyEvent()` 가 앱 밖에서 온 반지 키를 전부 무시(`return false`)했다.
- **수정**: 화면이 앞에 있는지는 Activity 의 수명 주기가 직접 알린다 — `core/AppPresence`
  (`volatile boolean mainForeground`)를 두고 `MainActivity.onResume()` → `true`,
  `onPause()`·`onDestroy()` → `false`. `RingHub.setMainForeground()/isMainForeground()` 가 이 값을
  들고 있고, `RingA11yService.isOwnAppActive()` 는 `RingHub.get(this).isMainForeground()` 만 본다.
  이제 홈·다른 앱·화면 꺼짐 어디서든 접근성 서비스가 반지 키를 받아 24시간 동작한다.
- 회귀 테스트 `AppPresenceTest` 4개: 처음엔 백그라운드, onResume 이면 Activity 담당, 앱을 나가면 다시
  백그라운드(포그라운드 서비스가 살아 있어도), 판정은 언제나 `!mainForeground`.

### 검증
- 단위 테스트 **135개 전부 통과** — `:spp` 27개(JSON 쓰기/읽기·깨진 줄·버전, 패킷 종류별 필드,
  폰 라우팅, 호출 기록 문구), `:app` 108개(1.3 의 97 + `PicklePlanTest` 7 + `AppPresenceTest` 4).
- 릴리스 APK 두 개 모두 1.0~1.3 과 같은 debug 키(인증서 SHA-256 `e1044484…a8462`):
  `balni-r08-ring-1.4.apk`(versionCode 5 / 1.4), `balni-r08-phone-bridge-1.4.apk`(versionCode 1 / 1.4).

## 1.3 (2026-12-17)

사용자 보고 — **"안경으로 스크롤되는데, 스마트링 작동(절전)칸을 건너뛰고 스크롤되네"**, **"안경 스크롤이 예민해 두 칸씩 건너뛰어"**, **"기능선택사항에 하이로키드/피클(음성 질문)도 넣어줘"**.

### 포커스 순서 — 건너뜀의 원인
- `HudLayout` 의 `focusables` 에 `ID_EXTRAS_BOX`(부가기능)가 1~4터치 4줄보다 **먼저** 들어가 있었다. 그래서 아래로 한 칸 내려가면 화면 맨 아래 부가기능으로 튀고 `스마트링 작동` 칸을 지나쳤다. 이제 1~4터치 4줄을 먼저 넣고 부가기능을 **맨 마지막**에 넣는다 → `연결 → (접근성 켜기) → 스마트링 작동 → 1터치 → 2터치 → 3터치 → 4터치 → 부가기능` 순서로 한 칸씩만 움직인다(끝에서 다시 연결로 순환).
- `FocusNavigatorTest` 에 메인 화면 전체 순회 테스트를 넣어, 위 순서와 화면 y 좌표가 함께 내려가는지(순서 = 화면 위치) 확인한다. 접근성 켜기 버튼이 뜬 화면도 같은 테스트로 확인.

### 두 칸 건너뜀 방지
- 안경 다리 터치패드는 한 번 쓸어도 같은 이동이 `KeyEvent`(DPAD)·`MotionEvent`(드래그)·`AXIS_VSCROLL`(스크롤 축) 세 갈래로 들어온다. `input/MoveGate` 를 새로 두어 **260ms** 안에 들어온 두 번째 이동을 버린다(방향이 달라도 버림 — 떨림으로 커서가 흔들리지 않게). 화면을 옮기면 즉시 초기화되어 다음 이동은 바로 먹는다.
- `SwipeInput.THRESHOLD_PX` 36px → **56px**. 40px 정도의 미세한 흔들림은 탭으로 남고 스와이프로 넘어가지 않는다.

### 포커스 강조 — '스마트링 작동' 칸도 한눈에
- `ID_MODE_BOX`(스마트링 작동)·`ID_ROW_BOX`(1~4터치)·`ID_EXTRAS_BOX`·목록 줄도 커서가 오면 `CARD_FOCUS` 배경 + **흰 테두리 4.5px(`FOCUS_RIM`)** + **왼쪽 흰 막대**로 그린다. 연결 버튼과 같은 강조라 어두운 화면에서도 위치가 바로 보인다.
- 흰 막대가 글자 첫 자를 덮지 않도록 카드·목록 줄의 왼쪽 여백을 12~18px 띄웠다(480×640·480×480 모두).
- `tools/hud/VerifyHud.java` 에 `preview_main_switch_focus_480x640.png`(커서가 스마트링 작동 칸), `preview_main_row_focus_480x640.png`(커서가 1터치 줄) 미리보기를 추가.

### 새 동작 — 하이로키드 (Hi Rokid) · 피클 (음성 질문)
- 1~4터치 동작과 길게 누르기 목록에 **`하이로키드 (Hi Rokid)`** 와 **`피클 (음성 질문)`** 을 추가했다. 저장은 이름(`hi_rokid` · `pickle_ai`)으로 하므로 목록 순서가 바뀌어도 다른 동작으로 둔갑하지 않는다.
- **하이로키드**: `com.rokid.os.sprite.assistserver` 의 `hi_rokid` 씬을 요청한다. 펌웨어 1.28 은 씬 브로드캐스트 수신자를 userdebug 빌드에만 등록하므로 ① 수신자가 있는지 먼저 확인해 브로드캐스트 ② 없으면 어시스턴트 서비스 transaction 3 으로 씬 열기 ③ 그래도 안 되면 Hi Rokid 앱(`com.rokid.sprite.global.aiapp` · `com.rokid.sprite.aiapp`) 실행 ④ 마지막으로 Rokid AI(`ai_assist`) 화면.
- **피클**: `pickle://call` 딥링크로 피클의 음성 질문(통화) 화면을 연다. 딥링크를 받을 앱이 없으면 이름에 `pickle` 이 들어간 앱(`com.pickle…` · `ai.pickle…`)의 런처를 열고, 둘 다 없으면 **`안경에 피클 앱이 없습니다 (폰 피클 연동 필요)`** 를 띄운다. Android 11+ 패키지 가시성을 위해 매니페스트 `<queries>` 에 `pickle` 스킴 조회를 넣었다.

### 검증
- 단위 테스트 **97개 통과** (1.2 의 77 + `MoveGateTest` 6, `FocusNavigatorTest` 3, `SwipeInputTest` 1, `RingActionTest` 10 — 하이로키드·피클 선택/저장/홀드 순환)
- HUD 480×640·480×480 **30조합** → 글자 겹침 0건 / 화면 밖 0건 (`docs/hud-report.txt`)
- 릴리스 APK `versionCode 4` / `versionName 1.3`, v1.0~1.2 와 같은 debug 키(인증서 SHA-256 `e1044484…a8462`)로 서명 — 덮어쓰기 설치 가능

## 1.2 (2026-12-17)

사용자 보고 두 가지를 고친 버전 — **"접근성 켜기로 커서가 안 움직여"**, **"반지 누르니 음악 재생돼"**.

### 커서 이동 (안경 다리 터치패드)
- **방향·선택·뒤로 키를 기기와 무관하게 처리**: 예전에는 `dispatchKeyEvent` 가 "반지로 이름이 확인된 기기"에서 온 키만 받아서, 반지가 붙기 전 안경 다리 터치패드/버튼(`DPAD_UP/DOWN/LEFT/RIGHT/CENTER`, `ENTER`, `BACK`, `ESCAPE`)이 모두 무시되어 **커서가 움직이지 않았다**. 이제 이 키들은 `InputDevice` 와 상관없이 앱 화면 안에서 `moveFocus()` · `activateFocused()` · `goBack()` 으로 처리하고 즉시 `render()` 한다.
- **`DPAD_LEFT` 를 위로 쓸기로 추가**: 로키드 글래스 다리의 '뒤로 쓸기'가 `DPAD_LEFT` 로 들어온다.
- **템플 터치 스와이프**: `HudView` 가 `ACTION_DOWN → MOVE → UP` 드래그(36px 임계)와 `onGenericMotionEvent` 의 `AXIS_VSCROLL`·`AXIS_HSCROLL` 스크롤을 모두 읽어 위/아래=이전/다음 항목으로 커서를 옮기고, 움직이지 않고 떼면 기존 탭 동작을 실행한다.

### 미디어 키 누출 (음악 재생)
- **반지 이름 판별 확장**: `R08`/`SMART RING` 두 낱말만 보던 것을 `RingMatcher`(SR08 · QRing · Colmi · SMARTRING · RINGCON · RINGFIT, `SPRING`·`EARRING` 같은 낱말 함정 제외) 기준으로 바꿨다. `RingA11yService.onKeyEvent` 도 같은 기준을 쓴다.
- **BLE 이름과 HID 장치 이름 대조**(`RingMatcher.sameName`): 반지가 HID 키보드로 다시 붙어 장치 이름이 달라도("R08-1234" ↔ "R08 Keyboard") 반지 입력으로 인식한다.
- **앱 화면 안에서는 기기 이름과 상관없이 미디어 키 소비**: `MEDIA_PLAY_PAUSE`·`MEDIA_NEXT`·`MEDIA_PREVIOUS`·`ENTER`·`DPAD_*` 는 반지로 판별되지 않은 기기(다리 버튼·리모컨)에서 와도 탭/스와이프로만 해석하고 시스템(음악·곡 넘김)으로 넘기지 않는다. 볼륨·페이지 키만 반지가 아닌 기기일 때 시스템에 양보한다.
- 키 분류를 `input/KeyMap` 한 곳으로 모아 화면(Activity)과 접근성 서비스가 같은 규칙을 쓰게 했다.

### 포커스 강조
- `ID_ACCESS_BOX`: 평소 어두운 주황(`#2E2410` + `#FFC46B` 2.5px) → **커서가 오면 `#4A3814` + `#FFE082` 4.5px**, 글자도 흰색.
- `ID_CONNECT_BOX`·`ID_GUIDE_BOX`: 평소 `#1C7A46` + `#39D98A` 2.5px → **커서가 오면 `#249658` + 흰색 4.5px**.
- 포커스된 상자 왼쪽에 **흰 세로 막대**를 그려 커서 위치를 한눈에 알 수 있게 했다.
- 미리보기 그림도 같은 색·두께로 그리도록 `tools/hud/VerifyHud.java` 를 맞췄다(`docs/preview_accessibility_focus_480x640.png`).

### 검증
- 단위 테스트 **77개 통과** (기존 60 + `KeyMapTest` 6, `SwipeInputTest` 8, `FocusNavigatorTest` 접근성 버튼 이동 1, `HudLayoutTest` 포커스 상자 1, `RingMatcherTest` 이름 대조 1)
- HUD 480×640·480×480 **30개 화면 조합** → 글자 겹침 0건 / 화면 밖 0건
- 릴리스 APK `versionCode 3` / `versionName 1.2`, v1.0·1.1 과 같은 debug 키(인증서 SHA-256 `e1044484…a8462`)로 서명 — 덮어쓰기 설치 가능

## 1.1 (2026-12-17)

사용자 보고 두 가지를 고친 버전 — **"반지앱 실행시 연결오류"**, **"반지찾는 중 나오구 연결오류"**.

### 연결 (BLE)
- **이미 페어링된 반지로 바로 연결**: ① 지난번에 붙었던 반지 주소(이제 저장됨) → ② `getBondedDevices()` 중 반지로 보이는 기기 → ③ 스캔 순으로 시도한다. 반지가 이미 안경에 짝지어져 있으면 광고를 기다리지 않고 `connectGatt` 로 바로 붙는다(단계별 12초 가드, 서비스 탐색 10초 가드, 실패하면 다음 단계로).
- **탐색 범위 확장**: `R08` 로 시작하는 이름만 보던 것을 ㉠ 광고 서비스 UUID `6e40fff0-…`(제어 서비스, `getServiceUuids` + `getServiceData`) ㉡ 이름에 `R08`·`SR08`·`QRING`·`COLMI`·`SMARTRING` 등이 들어간 기기까지 잡도록 넓혔다. `SPRING`·`EARRING`·`KEYRING`·`HEARING`·`Pairing`·`Rokid Glasses` 같은 비반지 이름은 걸러낸다(`RingMatcher`).
- **반복 연결 방지**: 반지가 아닌 기기에 붙어 제어 서비스를 못 찾으면 기억한 주소를 버리고 스캔으로 돌아가며, 같은 실패가 3번 반복되면 백오프 재시도로만 넘어간다.

### 화면
- **오류 사유 표시**: `ERROR` 일 때 상태줄은 "연결 오류" 그대로 두고, 하단 한 줄에 사유를 주황색으로 보여 준다 — `반지 못 찾음 — 폰 QRing 연결 해제`, `반지 응답 없음 — 폰 QRing 연결 해제`, `반지 서비스 미지원 — QRing 연결 해제`, `반지 채널 없음`, `블루투스 권한 필요`, `블루투스를 켜 주세요`, `스캔 실패(n)`.
- `ERROR` 일 때 큰 버튼 라벨이 "다시 시도"로 바뀐다.
- **접근성 켜기 버튼**: 접근성이 꺼져 있으면 메인 화면 '연결' 버튼 바로 아래에 `접근성 켜기 (설정 열기)` 버튼이 뜬다. 누르면 곧바로 접근성 설정이 열리고, 켜고 돌아오면(`onResume`) 버튼이 사라지며 연결이 이어진다. 하단 안내줄을 눌러도 같은 설정이 열린다. (안드로이드 보안상 앱이 대신 켜 줄 수는 없고, 셸 권한이 있으면 기존 자동 복구 경로를 그대로 쓴다.)

### 권한/매니페스트
- `uses-feature android.hardware.bluetooth_le required=true` 추가.
- Android 11 이하용 `ACCESS_COARSE_LOCATION(maxSdk 30)` 추가. `BLUETOOTH_SCAN` 의 `neverForLocation` 은 유지 — 구글 문서상 이 플래그로 걸러지는 것은 비콘 형식뿐이고 일반 연결형 BLE 주변기기 스캔 결과에는 영향이 없다.

### 검증
- 단위 테스트 **60개 통과** (기존 51 + `RingMatcherTest` 6, HUD 오류사유·접근성 버튼·안내줄 탭 3)
- HUD 480×640·480×480 **30개 화면 조합**(접근성 버튼·오류 사유 화면 포함) → 글자 겹침 0건 / 화면 밖 0건
- 릴리스 APK `versionCode 2` / `versionName 1.1`, v1.0 과 **같은 debug 키**(인증서 SHA-256 `e1044484…a8462`)로 서명 — 덮어쓰기 설치 가능

## 1.0 (2026-12-17)

첫 배포.

### 화면
- 초단순 한글 HUD (480×640 / 480×480 대응): 상태줄 · 큰 연결/해제 버튼 · 작동 스위치 · 1~4터치 4줄 · 부가기능 · 한 줄 안내
- 부가기능 화면 13줄(스위치·선택·측정), 앱 실행 고르기 화면, 안내 화면

### 반지 제어
- R08 BLE 자동 탐색·본딩·재연결(백오프), `appType 1`(안정 모드) 자동 설정, 3분 배터리 조회
- 1~4터치 판별(바운스 무시, 4터치 즉시 확정), 스와이프 이동/스크롤
- 9가지 터치 동작, 콤보(1탭+위/아래), 길게 누르기, 안정/빠른 반응 모드
- **절전 모드**: 입력 전면 무시 + 반지에 터치 중지 패킷 전송
- 자동 복구: 부팅·업데이트 시 재시작, 1분 생존 감시, 접근성 자동 재활성 시도(셸 권한 시)
- 화면 가리기(방해금지), 화면 깨우기 보호, 미디어 키 충돌 방지
- 건강 측정: 심박수 · 산소포화도 · 체온 (0x69/0x6A 프레임)

### 안경 연동
- 로키드 1.28+ 어시스턴트 바인더로 사진·동영상·녹음·AI 화면
- AI 대화 고정(안내 문구 누르기/길게 누르기) 및 대화 스크롤

### 검증
- 단위 테스트 51개 통과
- HUD 480×640·480×480 × 18개 조합, 실제 한글 폰트 측정 → 글자 겹침 0건 / 화면 밖 0건
- 릴리스 APK debug 키 서명 확인, sha256 공개
