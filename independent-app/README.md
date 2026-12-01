# ㅠㅜ 키보드

**0.2.0**은 Android용 한글 두벌식·영문 QWERTY 입력기다. 기존 도록 수정판 4.3.1의 자판 배치와 보정 동작을 참고해 독립 구현했다. 여러 손가락이 겹쳐도 누른 순서로 입력하며, 일반 글쓰기 화면에서는 오타 후보를 확인하고 자주 틀리는 표현을 교정 규칙으로 등록할 수 있다.

## 설치와 사용

Android 8.0(API 26) 이상에서 개발용 APK를 설치한 뒤 **ㅠㅜ 키보드**를 연다. **키보드 활성화**를 눌러 시스템 목록에서 허용하고, 앱으로 돌아와 **키보드 선택**을 누른다. 다른 입력기로 바꿀 때는 설정의 **키보드 전환**을 사용한다. 같은 개발 키로 서명한 이전 버전 위에 업데이트할 수 있다.

**#!1**을 누르면 특수문자 자판이 열리고 **1/2**와 **2/2**로 두 페이지를 오간다. **한/영**은 언어를 바꾸고 웃는 얼굴은 이모지 자판을 열거나 닫는다. 숫자·전화·날짜 입력칸에서는 전용 자판이 먼저 열린다. 엔터 화살표는 편집기가 지정한 줄바꿈·검색·전송 등을 수행한다. 툴바에서 고정 언어 이름을 없애고 그 자리에 교정 후보가 있을 때만 후보와 닫기 버튼을 표시한다.

**자판 설정**에서 자판 높이, 숫자줄 표시와 테마를 바꾼다. 문자·특수문자·이모지 자판의 숫자줄과 전체 높이가 함께 바뀐다. 숫자줄을 숨겼을 때 맨 윗줄의 열 개 키를 길게 누르면 왼쪽부터 1~9와 0을 입력한다. **키 입력 반응**의 **입력 소리**는 시스템 효과음 볼륨을 따르며 무음·진동 모드에서는 재생하지 않는다. **진동 세기**는 0~100%로 조절한다. 0%이거나 시스템 터치 진동이 꺼져 있으면 진동하지 않는다.

## 오타 교정과 터치 학습

- **입력 보정 → 내 교정 규칙 → 규칙 추가**에서 고칠 글자와 바꿀 글자를 입력하고 **저장**을 누른다. 예를 들어 `됬`을 `됐`으로 등록할 수 있다. 최대 200개를 기기에 저장하며 기존 규칙은 수정하거나 삭제할 수 있다.
- **추천 단어 표시**와 **자동 고침**은 각각 켜거나 끌 수 있고 기본값은 둘 다 켜짐이다. 추천 단어를 누르면 적용하고 옆의 **×**를 누르면 닫는다. 자동 고침은 단어 끝에서 등록한 규칙이나 근거가 충분한 후보를 적용한다. 바뀐 직후 같은 커서 위치에서 15초 안에 지우기 키를 누르면 원래 입력으로 돌아간다.
- **터치 보정 → 터치 보정 시작**에서 한국어·영어 예문을 각각 7개씩 연습할 수 있다. **내 터치 습관 학습**은 처음에 꺼져 있고 연습을 시작하면 켜진다. 같은 언어와 화면 방향에서 한 키의 타점을 세 번 이상 확인하면 이웃 글쇠 경계의 입력 판정에 반영한다. 글쇠 중앙은 그대로 동작한다.
- 학습에는 키별 타점의 표본 수·평균·분산만 기기에 보관한다. 입력 문장이나 개별 터치 좌표는 보관하지 않는다. **학습 기록 지우기**로 모든 방향의 학습값을 지울 수 있다. 비밀번호·PIN·주소·이메일, 개인화 또는 추천이 금지된 입력창에서는 교정과 터치 학습을 사용하지 않는다.

Android 12 이상 일반 입력창의 커서 화살표는 글자 경계를 찾기 위해 커서 앞뒤로 최대 32 UTF-16 단위씩 요청하며 이 문맥을 저장하지 않는다. 비밀번호·개인화 금지 입력창과 이전 Android에서는 편집기의 방향키 처리를 사용한다. 비밀번호 칸의 한글은 방금 입력한 음절만으로 조합한다. 편집기가 커서 위치를 확인해 주지 않으면 기존 문자를 보호하기 위해 남은 자모를 낱자로 입력한다.

## 사전과 효과음 출처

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
