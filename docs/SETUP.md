# Build and run / 설치 안내

## First project

Use JDK 17, Android SDK 35 and Android Studio. The app targets SDK 35 and has minSdk 28. Use a current 64-bit Android test device for the Linux tools. There is no prebuilt APK attached to the release.

```sh
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Windows users can run `.\gradlew.bat assembleDebug`. You can also use Android Studio's Run action. Building from source requires a development environment. Once installed, the app runs without a computer connection. The project editor and local HTML preview require no additional app or account.

Android Studio에서 폴더를 열고 Debug로 빌드해 시험 기기에 설치하세요. 설치 후 **첫 프로젝트 만들기 → 웹앱 → 만들고 실행**을 누르면 정적 웹앱이 기기에서 열립니다. 창을 닫거나 새로고침하면 예제의 임시 체크 상태는 초기화됩니다.

## Optional Linux tools

1. Install [Termux from F-Droid](https://f-droid.org/packages/com.termux/) and launch it once. The app checks the F-Droid signing certificate. Do not uninstall an existing Termux environment without a backup.
2. Open **설정 → 실행 환경**. Tap **설정 복사하고 Termux 열기**. Paste once into Termux and press Enter. If external app access is already enabled, skip this step.
3. Return to Mobile Workbench, grant the Termux command permission, then select **개발 환경 설치**. Allow time for the package downloads. Keep the screen awake during setup.
4. Create the Python starter, open `main.py` and choose **실행**. Read the approval sheet before continuing.
5. For React, create the scoreboard starter. Choose **패키지 설치** and **Vite 서버**. Package installations contact npm. The Vite server uses a temporary project copy. To pick up source edits, refresh and approve the new copy.

Termux와 Ubuntu를 처음 준비할 때는 충분한 여유 공간과 안정적인 인터넷이 필요합니다. 4GB 이상의 여유 공간을 권장합니다. F-Droid판 Termux를 한 번 연 뒤 **설정 → 실행 환경**에서 설정을 복사하고 Termux에 길게 눌러 붙여 넣은 후 Enter를 누릅니다. 앱으로 돌아와 실행 권한을 허용하고 개발 환경 설치를 누르세요. 준비가 끝나면 Python과 React 예제를 실행할 수 있습니다.

The copied command is shown below for inspection. It changes a [Termux-wide setting](https://github.com/termux/termux-app/wiki/RUN_COMMAND-Intent). Only grant the command permission to trusted applications. If you no longer need access, revoke that permission in Android settings.

```sh
mkdir -p ~/.termux && printf '\nallow-external-apps=true\n' >> ~/.termux/termux.properties && termux-reload-settings
```

## Common issues

- **Permission missing** — Check the Termux distribution, the initial launch and the app's Android permissions.
- **Package download interrupted** — Wait for any existing package operation to end. Check connectivity and available space, then retry the failed stage.
- **Blank preview** — Check for an index.html at the top level or start the appropriate Vite server. Check the in-app console. Remote CDNs and external resources can be blocked.
- **Work did not run on time** — Android controls background execution and can defer scheduled tasks.
- **Data backup** — Export important source files to ZIP before uninstalling. Secrets, app-managed skills and history are intentionally excluded. The Termux environment has a separate lifecycle.
