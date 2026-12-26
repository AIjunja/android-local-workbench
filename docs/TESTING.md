# Verification record

**Research preview 0.1.0** — Android 15, API 35, x86_64 emulator, 1080 × 2340 logical display override. The screenshots and screen recording are from this app. They contain starter data.

| Check | Observation |
|---|---|
| Build | Debug and unsigned Release built with Gradle 8.14.3, AGP 8.9.1 and Kotlin 2.1.20. Lint returned 0 errors and 14 warnings. |
| JVM | 33 passing tests covering workspace behavior, command boundaries, device rules and HTTP preview. |
| Android instrumentation | 8 passing tests including opt-in Termux execution, Git diff, Python server, Node.js, npm installation, React rendering with CSS, Keystore, local MCP and one-time WorkManager execution. |
| Linux worker | 9 passing unit tests in Ubuntu under WSL. Local worker tests substitute a PRoot launcher and simulated CLI events. |
| User interface | Created and used an HTML checklist. Inspected and approved a Python calculation yielding 56088. Ran the Vite scoreboard and changed the score to 2–1. |
| Optional agent path | Compiles, with protocol fixtures. No real account or paid model session tested. |

**Still to verify** — physical devices including Galaxy S24, ARM64 Linux compatibility, device-specific background limits, calculator accessibility flow and real external AI sessions. The emulator does not establish performance or battery behavior on Samsung hardware.

## Repeat the checks

```sh
./gradlew testDebugUnitTest assembleDebug assembleDebugAndroidTest lintDebug
python3 -B -m unittest discover -v -s runtime-tests
```

Run the Python command in Linux. For a full Android run, use a dedicated test device with the [local toolchain ready](SETUP.md), one starter project and no sensitive files. The npm test downloads packages. Use one connected test device or specify its serial explicitly.

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -e pocketRuntime true -e pocketVite true dev.mobileworkbench.test/androidx.test.runner.AndroidJUnitRunner
```

A test passing with simulated protocol messages is not verification of an actual provider session.
