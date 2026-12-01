# ㅠㅜ 키보드

독립 Android 입력기 0.1.1. 한글 두벌식, 영문 QWERTY, 특수문자 두 페이지, 이모지, 숫자·전화·날짜 자판을 제공한다. 입력창 종류에 맞춰 첫 자판과 엔터 동작을 선택한다. 사용자는 자판 높이와 숫자줄, 테마, 키 입력 소리와 진동을 설정할 수 있다.

Android 12 이상 일반 입력창에서 사용자가 커서 버튼을 누르면 글자 경계를 찾기 위해 커서 앞뒤로 최대 32 UTF-16 단위씩 요청한다. 이 문맥은 저장하지 않는다. 비밀번호·개인화 금지 입력창과 이전 Android에서는 편집기의 방향키 처리를 사용한다. 비밀번호 칸의 한글은 편집기 본문을 읽지 않고 키보드가 방금 입력한 한 음절 단위로 조합한다.

비밀번호 편집기가 새 글자의 커서 위치를 다음 음절까지 확인해 주지 않으면, 기존 문자를 보호하기 위해 미전달 자모를 낱자로 입력한다.

## 설치와 사용

Android 8.0(API 26) 이상에서 개발용 APK를 설치한 뒤 **ㅠㅜ 키보드**를 연다. 첫 설치 시 **키보드 활성화**로 시스템 목록에서 허용하고 입력기로 선택한다. 0.1.0 사용자는 같은 앱 위에 업데이트할 수 있다.

**#!1**을 눌러 특수문자를 열고 **1/2**와 **2/2**로 두 페이지를 오간다. 하단의 **한/영**은 언어를 바꾸고, 웃는 얼굴은 이모지 자판을 열거나 닫는다. 문자·특수문자·이모지 자판은 숫자줄 설정과 전체 높이를 공유한다. 엔터 화살표는 입력창이 지정한 줄바꿈·검색·전송 등의 동작을 수행한다. 툴바의 언어 이름을 누르면 시스템 입력기 선택창이 열린다.

숫자줄을 끈 경우 맨 윗줄의 열 개 키를 길게 눌러 왼쪽부터 1~9와 0을 입력할 수 있다. 입력 소리와 진동은 기본으로 켜져 있다. 키보드 설정에서 각각 끌 수 있다. 무음·진동 모드에서는 키 소리가 나지 않으며, 기기의 시스템 효과음과 터치 진동 설정을 따른다.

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
