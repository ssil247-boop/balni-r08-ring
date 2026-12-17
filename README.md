# Balni 스마트링 (R08)

로키드 AI 글래스(480×640, Android 12 / YodaOS-Sprite)에서 **R08 스마트링**으로 안경을 조작하는
아주 단순한 한국어 앱입니다. 화면은 한 장, 버튼은 크게, 글자는 적게.

- 안경 앱: 패키지 `com.balni.r08ring` (1.9 / versionCode 10)
- 폰 브릿지: 패키지 `com.balni.r08ring.phone` (1.4 / versionCode 1) — 반지로 폰의 피클 부르기
- 릴리스: [apk-latest](https://github.com/ssil247-boop/balni-r08-ring/releases/tag/apk-latest)
- 안내서: [USER_GUIDE.md](USER_GUIDE.md)

## 무엇을 하나

| 구역 | 내용 |
| --- | --- |
| 상태줄 | 연결됨/연결 안 됨, 반지 배터리(값이 없으면 `반지 --%`, 충전 중이면 `충전 82%`), 모드(안정·빠른), 절전 표시 |
| 연결 버튼 | 누르면 **이미 짝지어 둔 반지(기억한 주소 → 페어링 기기)로 바로 연결**, 없으면 BLE 스캔 → 반지 자동 탐색 → 본딩 → `appType 1`(안정 모드) 설정 → 배터리 조회까지 자동 |
| 접근성 켜기 | 접근성이 꺼져 있으면 연결 버튼 아래에 주황색 버튼이 뜬다. 누르면 접근성 설정이 바로 열리고, 켜고 돌아오면 사라지며 연결이 이어진다 |
| 스마트링 작동 | **상시 / 절전** 스위치. 절전이면 반지 입력을 모두 무시하고 반지에도 터치 중지 패킷을 보낸다 |
| 1~4터치 | 각 터치에 11가지 동작 중 하나를 배정(선택·뒤로·사진·동영상·녹음·프롬프트·**하이로키드**·**피클(음성 질문)**·대화 고정·앱 실행·사용 안 함) |
| 피클 (음성 질문) | 안경에 피클 앱이 있으면 그 자리에서 열고, 없으면 **블루투스 SPP 로 폰 브릿지**에 신호를 보내 **폰의 피클 통화**를 연다. 폰 브릿지도 없을 때만 `폰에 Balni 피클 브릿지를 켜 주세요` 안내 (1.4) |
| 스와이프 | 위/아래 = 이전/다음 항목 이동. 한 번 쓸면 **한 칸만** 움직인다 — 340ms 문지기 + 72px 임계, 같은 방향 340ms·반대 방향 420ms 안의 중복·반동은 버린다 (1.6 "와리가리" 제거) |
| 터치 확인음 | 반지 터치가 먹었는지 **안경 스피커로 바로** 알려 준다 — 탭 '톡'(580Hz), 위/아래 스와이프 '톡'(660/480Hz), 동작 확정 '띠릭'(520→660Hz), 절전 차단 '뚜'(260Hz). 1.6 에서 저·중음·8ms 코사인 페이드로 부드럽게 |
| 안경 다리 터치패드 | 반지 없이도 다리 터치패드의 방향·선택·뒤로 키와 스와이프로 커서를 움직인다 (`DPAD_*`·`ENTER`·`BACK`·터치 스와이프) |
| 커서 표시 | 커서가 온 항목(연결 버튼·스마트링 작동·1~4터치·부가기능·목록)은 모두 흰 테두리 4.5px + 밝은 배경 + 왼쪽 흰 막대로 표시한다 |
| 부가기능 | 반응 모드, 콤보 제스처, 길게 누르기, 화면 깨우기 보호, 미디어 키 가드, 배터리 표시, 화면 가리기, 터치 확인음, 건강 측정, **진단 로그 보기** |
| 앱 밖 유지 (1.8) | 앱을 나가거나 태스크를 닫아도 접근성 서비스와 감시 서비스가 살아남는다 — `exported="true"`·`stopWithTask="false"`, 태스크 종료 시 즉시 재예약 + 0.5초 알람, 확인 주기 5초 |
| 접근성 자동 유지 (1.9) | 부가기능의 **접근성 자동 유지 (Self-arm)** — 로컬 ADB 루프백(`127.0.0.1:5555`)으로 셸 워치독을 설치해, YodaOS 가 앱을 `force-stop` 하거나 접근성을 꺼도 **1초 안에** 다시 켜고 앱·감시 서비스를 깨운다. 재부팅·접근성 연결·앱 실행 때 워치독 생존을 확인해 자동 복구 |


## 폰 브릿지 (1.4)

안경에 피클 앱이 없어도 반지 터치로 **폰의 피클**을 부를 수 있게 해 주는 초경량 앱입니다.
폰과 안경은 블루투스로 이미 짝지어져 있어서, 폰에서 피클 통화가 열리면 안경의 마이크·스피커로 그대로 말합니다.

- 폰이 **SPP 서버**(insecure + secure RFCOMM, UUID `a7c4e210-8b3d-4f92-9c11-6e2d5a4b8f10`),
  안경이 클라이언트입니다(Balni 내비·부동산 급매와 같은 검증된 구조).
- 안경 `pickle_call` → 폰 `pickle://call` 딥링크 → 없으면 이름에 pickle 이 든 앱 런처 → 결과를 `call_result` 로 회신.
- 안드로이드 10+ 는 포그라운드 서비스에서 화면 열기를 막기 때문에, **'다른 앱 위에 표시'** 를 허용하면
  바로 열리고, 허용하지 않으면 같은 동작을 **알림(눌러서 열기)** 으로 대신합니다.
- 폰 화면 한 장: 브릿지 켜기/끄기(기본 켜짐, 부팅 시 자동 시작) · 피클 앱 연결 테스트 · 마지막 안경 호출.

| 모듈 | 내용 |
| --- | --- |
| `:app` | 안경 앱 (`com.balni.r08ring`) — 반지·HUD·동작 |
| `:phone` | 폰 브릿지 (`com.balni.r08ring.phone`) — SPP 서버·피클 호출 |
| `:spp` | 공용 프로토콜 (순수 Java) — 한 줄 JSON 패킷·파싱·라우팅·호출 기록 |

앱 안(Activity)과 앱 밖(접근성 서비스)의 판단은 `core/KeyGesture`(키→탭·스와이프·홀드),
`core/InputPolicy`(반지 입력인가), `core/SoundPlan`(결과→확인음), `core/BatteryPlan`(배터리 재요청)에
모여 있어 두 곳이 같은 규칙으로 움직입니다.
1.7 에서는 `core/MediaKeyRelay` 가 **세 번째 길**(미디어 세션 `MediaGuard`)까지 같은 규칙으로 잇습니다 —
같은 누름이 두 길로 와도 60ms 안이면 한 번만 실행합니다.
1.8 에서는 `core/KeepAlivePlan`(감시 주기 5초·태스크 종료 재예약·재연결 시점)과
`core/AccessibilityState`(켜짐 판정), `core/DiagLog`(진단 로그 25줄)가 앱 밖 동작의 판단을 맡습니다.
1.9 에서는 `core/SelfArmPlan`(셸 워치독 스크립트·부트스트랩 명령·상태 파싱·건강 판정)과
`core/AdbProtocol`(ADB 루프백 패킷·RSA 서명·adb 공개키)이 **접근성 자동 유지(Self-arm)** 를 맡습니다.

## 접근성 자동 유지 (Self-arm, 1.9)

로키드 안경 OS(YodaOS)는 앱을 나가거나 다리를 접을 때 서드파티 앱을 `force-stop` 하고 접근성 서비스를
꺼 버립니다. 1.9 는 `Anezium/R08-Access-Bridge` 와 `Anezium/Rokid-Nexus`(둘 다 Apache-2.0)의 오픈소스 방식인
**로컬 ADB 루프백 + 셸 접근성 워치독**을 참고해 해결합니다(출처·참고 범위는 [NOTICE](NOTICE)).

1. 부가기능 맨 아래 **진단 로그 보기** 바로 위의 **`접근성 자동 유지`** (값 `Self-arm`)를 누릅니다.
2. 앱이 로컬 adbd(`127.0.0.1:5555`)에 붙어(CNXN → AUTH RSA 서명 → `shell:sh`)
   - `/data/local/tmp/balni-a11y-watchdog.sh` 를 설치·실행하고
   - `pm grant com.balni.r08ring android.permission.WRITE_SECURE_SETTINGS` 로 권한을 주고
   - `settings put global adb_allowed_connection_time 0` · `setprop persist.adb.tcp.port 5555` 로 재부팅 뒤에도 이어지게 합니다.
3. 셸 워치독은 **1초마다** `accessibility_enabled`·`enabled_accessibility_services`·앱 pid 를 보고, 꺼져 있거나
   앱이 없으면 설정을 다시 쓰고, 서비스 목록을 껐다 켜 재바인딩한 뒤 DUMP 권한으로 막힌 투명 `WakeActivity` 로 앱을 깨웁니다.
4. 한 번 성공하면 `BootReceiver`(재부팅), `RingA11yService.onServiceConnected()`, 앱 실행, 감시 서비스의 접근성 꺼짐 감지 때
   워치독 생존을 확인해 자동으로 다시 설치합니다. 결과는 진단 로그에 `자동유지 워치독 시작 · 워치독 pid …` / `자동유지 실패 — …` 로 남습니다.

**준비물과 한계(솔직히)**: 이 버전은 안경 설정에서 **USB 디버깅**이 켜져 로컬 ADB 루프백이 열려 있고 키가 허용된 기기에서
버튼 한 번으로 동작합니다. 처음 연결 때 안경에 **"USB 디버깅 허용"** 확인이 뜨면 한 번 눌러 주세요.
무선 디버깅의 **자동 페어링(SPAKE2/TLS, kadb)** 은 이번 버전에 넣지 않았습니다 — 페어링이 안 돼 있으면 버튼이 사유를 알려 줍니다.
실기기 확인 항목은 [docs/실기기-확인-목록.md](docs/실기기-확인-목록.md) 47~52번입니다.

## 부가기능 화면 16줄

1. 반응 모드 — 안정(1칸씩) / 빠른(연속 스와이프 시 2칸)
2. 콤보 제스처 — 켜기/끄기 (끄면 1~4터치가 가장 빠르게 반응)
3. 1탭+위 — 볼륨 ↑ / 밝기 ↑ / 사용 안 함
4. 1탭+아래 — 볼륨 ↓ / 밝기 ↓ / 사용 안 함
5. 길게 누르기 — 켜기/끄기
6. 길게 누르면 — 프롬프트 / 하이로키드 / 피클(음성 질문) / 화면 가리기 / 사진 / 사용 안 함
7. 화면 깨우기 보호 — 화면이 꺼져 있을 때 첫 입력은 화면만 켠다
8. 미디어 키 충돌 방지 — 음악·영상 재생 중에도 반지 입력이 곡 넘김으로 새지 않는다. 1.7 부터는 이 가드가
   받은 키를 **접근성 서비스로 넘겨** 앱 밖(홈·다른 앱·화면 꺼짐)에서도 제스처·확인음이 그대로 동작한다
9. 반지 배터리 표시 — 상태줄에 % 표시
10. 화면 가리기 — 방해금지로 알림을 한 번에 끄고 다시 켠다
11. 터치 확인음 — 탭·스와이프·확정마다 안경 스피커로 짧고 부드러운 소리 (1.5 → 1.6 부드러운 톤)
12~14. 심박수 / 산소포화도 / 체온 재기 — 누를 때만 측정
15. **접근성 자동 유지** (값 `Self-arm`) — 로컬 ADB 로 셸 워치독 설치. 누르면 완료/실패 사유를 아래 한 줄과 진단 로그에 남긴다 (1.9)
16. 진단 로그 보기 — 접근성 연결·해제, 감시 시작, 앱 태스크 닫힘, 자동유지, 마지막 반지 키를 최신순으로 (1.8)

## 빌드

```bash
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk      # compileSdk 36
export BALNI_KEYSTORE=$HOME/.android/debug.keystore
./gradlew :app:assembleRelease :phone:assembleRelease :app:testDebugUnitTest :spp:test
```

서명 키는 `BALNI_KEYSTORE`(없으면 표준 debug 키)를 사용합니다. 개인용 빌드라 release 도 debug 키로 서명합니다.

## 테스트

```bash
./gradlew :spp:test :app:testDebugUnitTest
```

- **258개** 단위 테스트(`:spp` 27 + `:app` 231): 패킷/체크섬/배터리/건강 파싱, 1~4탭 판별(창 480ms·바운스 75ms), 절전 모드 입력 차단,
  콤보/홀드 라우팅, 설정 저장·복원, 부가기능 토글, 가드 정책, 포커스·스크롤, 끝단 시뮬레이션,
  반지 이름·서비스 UUID 판별(오탐 방지), 키 분류(미디어 키·다리 터치패드), 터치 스와이프 판정(72px),
  이동 문지기(340ms), 스와이프 안정화 게이트(같은 방향 340ms·반대 방향 420ms)·키 중복(60ms),
  메인 화면 포커스 전체 순회(위→아래), 하이로키드·피클 선택·저장,
  HUD 오류 사유·접근성 버튼·포커스 상자,
  SPP 한 줄 JSON 쓰기/읽기·깨진 줄·버전 거부, 패킷 종류별 필드, 폰 라우팅(딥링크→런처→없음),
  마지막 호출 문구, 반지→폰→결과 회신 흐름, 앱 밖에서도 반지가 작동하는지(화면 앞 판정),
  확인음 파형(길이·주파수·코사인 페이드·진폭·RMS·두 음), 반지 입력 수락 규칙(이름·외부·가상·미디어 키),
  배터리 표기(반지 --%/충전 82%),
  **앱 밖 유지**(매니페스트 exported·stopWithTask, startForegroundService 시작 경로, 태스크 종료 재예약,
  5초 감시 주기, 켜짐 판정 문자열의 짧은 이름·다른 패키지 구분, 진단 로그 25줄·키 1줄·시각 표기),
  **자동 유지(Self-arm)**(셸 워치독 스크립트 1초 폴링·접근성 재켜기·서비스 토글 재바인딩·웨이크 Activity,
  base64 왕복, 부트스트랩 명령 순서·`pm grant`, 상태 파싱·null·깨진 출력, 하트비트 15초 경계, 재무장 판정,
  오류 코드 안내, ADB 패킷 헤더·체크섬·magic 검증, RSA-SHA1 서명 검증, adb 공개키 524바이트 구조,
  WakeActivity 매니페스트 보호, 부팅·서비스 연결·앱 실행 자동 복구 연결),
  **스트레스 시뮬레이션 195가지 상황**(장치 33 · 반동 20 · 중복 스와이프 15 · 바운스 15 · 터치/콤보/홀드 27 ·
  확인음 파형 17 · 키 중복 6 · 배터리 7 · 앱 밖 포워딩 20 · 유지 17 · 자동유지 18), **무작위 스트림 200개 × 40입력 = 8,000입력**(두 번 움직임 간격 340ms 미만 0회),
  **두 길 포워딩 200스트림 × 25누름 = 5,000누름**(한 누름이 두 번 실행된 횟수 0회)
- HUD 검사(실제 한글 폰트): `tools/hud/VerifyHud.java`

```bash
# core 는 입력 판정(KeyMap·RingMatcher)까지 참조하므로 android.jar 를 컴파일 때만 붙인다.
javac -encoding UTF-8 -cp $ANDROID_HOME/platforms/android-36/android.jar -d build/hud/classes \
  $(find app/src/main/java/com/balni/r08ring/core spp/src/main/java -name '*.java') \
  app/src/main/java/com/balni/r08ring/ble/RingMatcher.java \
  app/src/main/java/com/balni/r08ring/input/KeyMap.java \
  tools/hud/VerifyHud.java
java -Djava.awt.headless=true -cp build/hud/classes VerifyHud docs
```

480×640·480×480 × 17개 화면(총 34조합, 접근성 버튼·오류 사유·동작 11줄·진단 로그 25줄·부가기능 맨 아래 Self-arm 화면 포함)에서 **글자 겹침 0건 / 화면 밖 0건**을 확인하고 미리보기 PNG 를 만듭니다.
결과는 `docs/hud-report.txt`.

## 화면

| 메인 | 절전 | 부가기능 |
| --- | --- | --- |
| ![메인](docs/preview_glasses_r08.png) | ![절전](docs/preview_main_sleep_480x640.png) | ![부가기능](docs/preview_extras_480x640.png) |

| 접근성 안내(1.1) | 오류 사유(1.1) | 커서가 접근성 버튼으로(1.2) |
| --- | --- | --- |
| ![접근성](docs/preview_accessibility_480x640.png) | ![오류](docs/preview_error_480x640.png) | ![포커스](docs/preview_accessibility_focus_480x640.png) |

| 커서가 스마트링 작동 칸으로(1.3) | 커서가 1터치 줄로(1.3) | 진단 로그(1.8) |
| --- | --- | --- |
| ![스위치 포커스](docs/preview_main_switch_focus_480x640.png) | ![줄 포커스](docs/preview_main_row_focus_480x640.png) | ![진단 로그](docs/preview_diag_480x640.png) |

| 부가기능 맨 아래 — 접근성 자동 유지(1.9) |
| --- |
| ![Self-arm](docs/preview_extras_end_480x640.png) |

## 라이선스

Apache License 2.0. 자세한 출처 표기는 [NOTICE](NOTICE) 를 보세요.
R08 BLE 패킷/건강 프레임/어시스턴트 바인더와 셸 접근성 워치독·로컬 ADB 루프백 방식은
[Anezium/R08-Access-Bridge](https://github.com/Anezium/R08-Access-Bridge) 와
[Anezium/Rokid-Nexus](https://github.com/Anezium/Rokid-Nexus) (둘 다 Apache-2.0)에서
참고·각색했습니다.
