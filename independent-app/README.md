# ㅠㅜ 키보드

**0.3.0**은 Android용 한글 두벌식·영문 QWERTY 입력기다. 여러 손가락으로 누른 순서를 유지하며, 기존 도록 수정판 4.3.1의 보정 동작을 독립 앱에 구현했다. 이번 버전에서는 오타와 맞춤법 제안을 관리하고, 내가 키를 주로 어디에 누르는지 확인해 인식 범위를 조절할 수 있다.

## 설치와 사용

Android 8.0(API 26) 이상에서 개발용 APK를 설치한 뒤 **ㅠㅜ 키보드**를 연다. **키보드 활성화**를 눌러 시스템 목록에서 허용하고, 앱으로 돌아와 **키보드 선택**을 누른다. 다른 입력기로 바꿀 때는 설정의 **키보드 전환**을 사용한다. 같은 개발 키로 서명한 이전 버전 위에 업데이트할 수 있다.

**#!1**을 누르면 특수문자 자판이 열리고 **1/2**와 **2/2**로 두 페이지를 오간다. **한/영**은 언어를 바꾸고 웃는 얼굴은 이모지 자판을 열거나 닫는다. 숫자·전화·날짜 입력칸에서는 전용 자판이 먼저 열린다. 엔터 키는 편집기가 지정한 줄바꿈·검색·전송 등을 수행한다. 교정 후보가 생기면 키보드 위 툴바에 후보와 닫기 버튼이 표시된다.

**자판 설정**에서 자판 높이, 숫자줄 표시와 테마를 바꾼다. 문자·특수문자·이모지 자판의 숫자줄과 전체 높이가 함께 바뀐다. 숫자줄을 숨겼을 때 맨 윗줄의 열 개 키를 길게 누르면 왼쪽부터 1~9와 0을 입력한다. **키 입력 반응**의 **입력 소리**는 시스템 효과음 볼륨을 따르며 무음·진동 모드에서는 재생하지 않는다. **진동 세기**는 0~100%로 조절한다. 0%이거나 시스템 터치 진동이 꺼져 있으면 진동하지 않는다.

## 오타와 맞춤법

설정 홈의 **입력 보정 → 오타 제안 · 자동 교정**을 연다. **오타 제안**, **ㅊ·ㅍ·ㅠ·ㅜ 오타 자동 교정**, **삭제 후 다시 친 오타 학습**은 각각 켜거나 끌 수 있다. 하단 글쇠와 스페이스를 혼동한 입력은 근거가 충분할 때 자동으로 고친다. [오타·맞춤법 설정 화면](docs/host-previews/correction-overview.png)

| 메뉴 | 사용 방법 |
|---|---|
| 자동 학습한 오타 | 이웃한 글쇠를 잘못 누른 뒤 지우고 다시 친 오타가 모인다. 오타나 바꿀 말로 검색하고, 항목을 눌러 개인 규칙에 등록하거나 제외·삭제한다. 제외 목록에서 다시 학습에 포함할 수 있다. |
| 자동 교정 규칙 | **규칙 추가**로 고칠 글자와 바꿀 말을 저장한다. 예를 들어 `됬 → 됐`을 등록할 수 있다. 최대 200개를 수정·삭제할 수 있고, **등록한 규칙 자동 적용**은 하단 글쇠 자동 교정과 별도로 설정한다. |
| 맞춤법 목록 | 363개 항목의 892가지 표기 쌍을 검색한다. 분류·꺼진 항목 필터, 항목별 설정, 모두 다시 켜기를 제공한다. 맞춤법 제안은 툴바의 후보를 눌러 적용한다. |
| 사용 기록 | 개인 규칙과 맞춤법 목록에서 최근 30일·전체 횟수·마지막 사용일과 이번 달·지난달 1,000어절당 교정 횟수를 본다. 각 화면에서 사용 기록을 지울 수 있다. |

교정을 적용한 직후 같은 위치에서 15초 이내에 지우기를 누르면 원래 입력으로 돌아간다. 수락한 맞춤법 제안을 되돌리면 그 항목이 꺼진다. **맞춤법 목록 → 꺼진 항목만**에서 다시 켤 수 있다. [맞춤법 목록 화면](docs/host-previews/correction-spelling.png)

## 터치 범위 학습과 수동 보정

**입력 보정 → 터치 범위 학습 · 수동 보정**으로 들어간다. **터치 보정 사용**은 처음에 꺼져 있다. **따라쓰기 시작**에서 한국어 7문장과 영어 7문장, 총 14문장을 연습할 수 있고 연습을 시작하면 보정이 켜진다. [터치 보정 홈](docs/host-previews/touch-calibration-home.png) · [따라쓰기 화면](docs/host-previews/touch-calibration-practice.png)

- **학습 결과 보기**에서 한국어·영어와 현재 가로·세로 방향별로 타점, 다른 키로 인식된 횟수, 따라쓰기·평소 타자·오타 교정 기록을 확인한다. 평소 타자의 일반 키는 25%, 스페이스는 34% 확률로 표본을 남긴다. 평소 타자에서 실제 누른 키는 의도한 키의 추정값이며, 추천 계산에서는 목표가 확인된 표본보다 낮은 가중치를 받는다.
- 같은 언어·방향에서 한 키에 표본이 **5개 이상** 쌓이면 추천 위치를 계산한다. 현재 범위, 추천과 직접 그린 범위를 함께 쓴 경우, 추천 범위만 쓴 경우를 같은 기록으로 비교한 뒤 적용할 수 있다. 표시하는 오타 수는 저장한 표본에 다시 대입한 결과다.
- **터치 범위 상세 설정**에서는 기호·공백 등 하단 기능키를 포함한 34개의 물리 키 중 하나를 선택한다. 좌우·상하 위치와 크기를 조절하거나 지도에 판정 영역의 테두리를 직접 그린다. 선택한 키 또는 해당 언어·방향의 모든 키를 기본값으로 복원할 수 있다. [학습 결과](docs/host-previews/touch-calibration-results.png) · [키별 상세 설정](docs/host-previews/touch-calibration-detail.png)

## 저장하는 데이터와 민감 입력칸

터치 보정을 켠 동안 이 기기에 **최근 4,000개**의 터치 표본을 보관한다. 한국어·영어와 화면 방향을 합한 한도이며, 가득 차면 가장 오래된 표본부터 교체한다. 각 표본에는 자판 위 좌표, 키 번호(의도한 키와 실제 키), 수집 경로와 언어·방향이 들어간다. 입력 문장, 어느 앱에서 쳤는지, 개별 터치 시각은 기록하지 않는다. **학습 결과 보기 → 터치 기록 삭제**에서 전체 또는 따라쓰기·평소 타자·오타 교정 중 한 종류만 지울 수 있다. 키 위치·크기·직접 그린 범위는 **터치 범위 상세 설정**에서 별도로 복원한다.

- 삭제 후 다시 친 오타 학습은 후보의 오타·바꿀 말과 학습 횟수·시각을 기기에 저장한다. 개인 규칙·제외한 오타와 맞춤법 항목별 사용 여부·교정 집계도 기기에 저장한다. 앱에 인터넷 권한이 없고 Android 자동 백업은 꺼져 있다.
- 비밀번호·PIN·이메일·주소, 숫자·전화 입력, 개인 맞춤 학습이나 추천을 금지한 입력칸에서는 오타·맞춤법 제안, 오타 학습과 새 터치 표본 수집을 사용하지 않는다.
- 0.2.0에서 업데이트하면 등록한 개인 규칙과 설정을 이어 간다. 이전 자동 고침을 끈 경우 개인 규칙 자동 적용도 꺼진 상태로 시작한다. 충분한 기존 평균 타점은 해당 키의 시작 위치에 반영한다. 개별 터치 기록 수집은 업그레이드 후 **터치 보정 사용**을 다시 켜거나 따라쓰기를 시작할 때부터 동작한다.

Android 12 이상 일반 입력창의 커서 화살표는 글자 경계를 찾기 위해 커서 앞뒤로 최대 32 UTF-16 단위씩 요청하며 이 문맥을 저장하지 않는다. 비밀번호·개인화 금지 입력창과 이전 Android에서는 편집기의 방향키 처리를 사용한다. 비밀번호 칸의 한글은 방금 입력한 음절만으로 조합한다. 편집기가 커서 위치를 확인해 주지 않으면 기존 문자를 보호하기 위해 남은 자모를 낱자로 입력한다.

## 사전과 효과음 출처

- 맞춤법 목록은 사용자가 작성한 도록 수정판 목록에서 잘못된 표기와 교정 표기, 적용 위치, 분류를 옮긴다. 원 목록의 출처 주석과 0.3.0 변환 범위는 배포본에 포함한다. [맞춤법 목록 출처 고지](app/src/main/assets/SPELLING-NOTICE.txt)

- 한국어 교정용 빈도표는 Tatoeba 기여자의 한국어 문장 15,970개에서 추출한 서로 다른 어휘 20,502개의 출현 횟수다. 앱에는 문장 원문을 담지 않는다. CC BY 2.0 FR이 적용되며 배포본에 출처와 기여자 목록을 포함한다. [Tatoeba 출처·라이선스·기여자](app/src/main/assets/TATOEBA-NOTICE.txt)
- 짧은 키 클릭음은 Kenney의 *Interface Sounds 1.0* 중 `click_002.ogg`를 WAV로 변환한 것이다. CC0 1.0으로 공개된 음원이다. [Kenney 원본·라이선스와 변환 내역](app/src/main/assets/licenses/kenney-interface-sounds.txt)

## 독립 빌드

이 README가 있는 폴더가 Gradle 루트다. JDK 17, Gradle 8.11.1, Android Gradle Plugin 8.9.2, SDK Platform 34, Build Tools 35.0.0으로 빌드한다. 런타임 라이브러리는 Android 플랫폼과 자체 `engine` 모듈이다. JUnit 4.13.2, Robolectric 4.14.1은 테스트에만 사용한다.

공용 도구가 설정된 Windows PC에서는 다음 PowerShell 명령을 사용한다. 이미 만든 개발 APK를 업데이트하려면 같은 개발 키가 필요하다. 아래 예의 개발 키는 이 PC의 공용 키 보관 폴더에 있다. 새 개발 환경에서 최초 설치용 기본 Android 디버그 키를 사용하려면 `TT_KEYBOARD_DEBUG_STORE`를 지정하지 않는다.

```powershell
$gradle = Join-Path $env:DEVTOOLS_HOME 'gradle/gradle-8.11.1/bin/gradle.bat'
$cache = Join-Path $env:DEVTOOLS_HOME 'work/tt-independent/project-cache'
$debugStore = Join-Path $env:DEVTOOLS_HOME 'keys/tt-independent-debug.keystore'
if (Test-Path -LiteralPath $debugStore) { $env:TT_KEYBOARD_DEBUG_STORE = $debugStore }
$testJars = Join-Path $env:DEVTOOLS_HOME 'android-extra/robolectric-4.14.1'
if (Test-Path -LiteralPath $testJars) { $env:TT_KEYBOARD_ROBOLECTRIC_JARS = $testJars }
& $gradle --project-cache-dir $cache :engine:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

공용 Gradle 실행 파일이 없는 환경에서는 같은 작업 이름을 `./gradlew` 또는 `.\gradlew.bat`에 전달한다. 일반 Gradle 실행은 필요한 빌드 의존성을 공식 저장소에서 해석한다. 로컬 Robolectric JAR 보관소를 지정하면 API 28과 35용 4.14.1 호환 instrumented JAR가 필요하다. 앱과 SDK의 위치는 환경변수 `DEVTOOLS_HOME`, `GRADLE_USER_HOME`, `ANDROID_HOME`, `JAVA_HOME`을 따른다. 공용 도구를 사용할 때 APK는 `DEVTOOLS_HOME/work/tt-independent/app/outputs/apk/debug/app-debug.apk`에 있다.

설정 화면과 키보드의 호스트 렌더링 PNG는 `TT_KEYBOARD_PREVIEW_DIR`에 절대경로를 설정하고 `:app:testDebugUnitTest --rerun-tasks`로 갱신할 수 있다. 이 캡처는 Robolectric의 Android View 렌더링 결과다. [Android 플러그인 빌드 호환 표](https://developer.android.com/build/releases/agp-8-9-0-release-notes)와 [Gradle 배포 파일 체크섬](https://gradle.org/release-checksums/)을 기준으로 도구 버전과 래퍼 해시를 확인했다.

## 디자인 원본

GPT Image가 승인된 1번 아이콘을 참조해 [컬러 원화](design/launcher-gpt-image.png)와 [투명 전경](design/foreground-gpt-image.png)을 생성했다. 컬러 앱 아이콘에는 이 전경이 들어간다. [편집용 SVG](design/launcher.svg)는 단순화한 벡터 버전이다. [런처 마스크](design/launcher-masks.png) 및 [한국어 이름이 표시된 기능 아이콘](design/function-icons.png)에서 크기와 형태를 확인할 수 있다. [단계별 기능과 자산 출처](docs/PLAN.md)에 이후 기능의 범위가 있다.

설정의 **기능 아이콘 미리보기**에서 숫자줄, 설정, 커서 제스처, 맞춤법을 기능명과 함께 볼 수 있다. 네 그림은 키캡·톱니·화살표·한글이라는 소재만 전달해 GPT Image로 새로 생성했다. 앱의 맞춤법 메뉴에는 한 글자 ‘왠’을 사용한다. [기능 아이콘 원화](design/settings-symbols-gpt-image.png) · [맞춤법 ‘왠’](design/spelling-single-gpt-image.png) · [비교 시안 ‘왠 웬’](design/spelling-pair-gpt-image.png) · [보정 메뉴 아이콘 원화](design/settings-icons-gpt-image.png)
