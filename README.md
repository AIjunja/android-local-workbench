# Mobile Workbench

**What could the next generation of mobile development on top of Termux look like?**

Open a project on your phone, edit a file, approve the command and see the result on the same screen. Mobile Workbench is an independent, non-commercial Android research project with a Korean interface.

[한국어 소개와 설치 방법](README.ko.md)  ·  [Build the app](#build-the-app)  ·  [What we tested](docs/TESTING.md)  ·  [Trust boundaries](SECURITY.md)

<p align="center">
  <img src="docs/media/quickstart.gif" width="31%" alt="Recording of project creation and a working HTML checklist on Android">
  <img src="docs/media/python.png" width="28%" alt="Python running on the device returns 123 times 456 equals 56088">
  <img src="docs/media/react.png" width="28%" alt="A React scoreboard running on the local Vite server">
</p>

**Termux 위에서 만드는 다음 세대 모바일 개발 환경**<br>
앱에서 파일을 열고 실행을 승인하면, 휴대폰 안에서 Python이 계산하고 React 화면이 열립니다. 위 화면은 Android 15 에뮬레이터에서 직접 실행해 캡처했습니다.

## Try three small projects

| Start here | What runs | What to check |
|---|---|---|
| **웹앱** — HTML checklist | The app's built-in loopback server | Tick an item, then edit `index.html` and view the change. No extra apps required. |
| **Python** — calculation | Python 3 in a Termux-hosted Ubuntu environment | Inspect `main.py`, approve once and check for `123 × 456 = 56088`. |
| **React** — scoreboard | Node.js, npm and Vite in the same environment | Install packages, run the Vite server and tap either team to change the score. |

Once installed, these workflows run on the Android device without a paired PC, SSH session or remote development server. Package installation requires network access. Standard app storage, editing and static HTML preview work offline.

## Why build this?

Termux already brings a powerful Linux toolchain to Android. This experiment puts a file editor, a command approval step and a live preview around that toolchain. The goal is to make the short trip from **edit → run → inspect** comfortable on a small screen.

<p align="center">
  <img src="docs/media/home.png" width="28%" alt="Recent projects and quick actions">
  <img src="docs/media/editor.png" width="28%" alt="Python editor before execution">
  <img src="docs/media/confirm.png" width="28%" alt="The command, project and permissions shown before running Python">
</p>

- Import a folder, a ZIP or a snapshot of a public GitHub repository. Review changes and restore files against a local checkpoint.
- Preview static HTML, CSS and JavaScript on `127.0.0.1`. Restart the Python or Vite preview to load a fresh project copy.
- Review and save `SKILL.md` instructions. Inspect local and remote MCP tools with explicit approvals.
- Schedule change checks and reminders using WorkManager. Optional phone control is limited to an approved calculator operation. File organization copies selected files.

## Build the app

This is a **source preview**. No prebuilt APK or vendor CLI is distributed in this release.

1. Open this repository in Android Studio with JDK 17 and Android SDK 35.
2. Build the debug variant with `./gradlew assembleDebug` on macOS or Linux, or `.\gradlew.bat assembleDebug` on Windows. The first build needs access to the dependency repositories.
3. Install your build from `app/build/outputs/apk/debug/app-debug.apk` on a test device. Choose **첫 프로젝트 만들기 → 웹앱 → 만들고 실행**.
4. For Python and Node.js, follow [the optional Termux setup](docs/SETUP.md). Use the F-Droid build and a 64-bit Android environment. The initial setup needs one paste into Termux and an Android permission grant.

**Before running imported code**, review [SECURITY.md](SECURITY.md). PRoot shares Termux's security boundary. Untrusted scripts can access data and use the network. Use a dedicated test environment.

## Research scope

The default build runs the local tools without an AI account. An [experimental CLI adapter](docs/ARCHITECTURE.md#optional-agent-research) is disabled by default. No paid-account sign-in or end-to-end model session was verified. The experiment does not supply credentials or subscriptions.

Testing took place on an Android 15 x86_64 emulator. Galaxy S24 hardware, ARM64 execution and the full Samsung calculator flow still need verification.

## Help test the next step

If you have tried this on a physical Android device, [share a compatibility report](https://github.com/AIjunja/android-local-workbench/issues/new?template=device-report.md). A device family, Android version and the first step that worked or failed are enough. Please keep account details, identifiers and logs private.

Mobile Workbench is independent. It is not an official Termux release or successor and has no affiliation with the Termux project or Anthropic. This is a non-commercial source publication for review. See the [project notice](NOTICE.md) and [third-party licenses](THIRD_PARTY.md).
