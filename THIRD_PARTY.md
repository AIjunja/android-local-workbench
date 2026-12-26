# Third-party notices

The [resolved dependency inventory](app/src/main/assets/licenses/runtime-dependencies.txt) lists the debug and release runtime coordinates. The Gradle task `runtimeInventory` regenerates the inventory in app/build/reports. Recheck it before distributing a modified build.

| Component | Terms |
|---|---|
| [AndroidX](https://github.com/androidx/androidx), Jetpack Compose, Material Icons, Lifecycle, WorkManager, DocumentFile | Apache License 2.0 |
| [Kotlin](https://github.com/JetBrains/kotlin), Kotlin Coroutines and JetBrains annotations | Apache License 2.0 |
| [OkHttp](https://github.com/square/okhttp), [Okio](https://github.com/square/okio), Guava listenablefuture and JSpecify | Apache License 2.0 |
| [Markwon](https://github.com/noties/Markwon) | Apache License 2.0 |
| [commonmark-java](https://github.com/commonmark/commonmark-java) 0.13.0 | Copyright (c) 2015–2016, Atlassian Pty Ltd. [BSD 2-Clause license](app/src/main/assets/licenses/commonmark-java.txt) |
| [Gradle Wrapper 8.14.3](https://github.com/gradle/gradle/tree/v8.14.3/gradle/wrapper) and Android Gradle Plugin | Apache License 2.0 |

[Apache License 2.0 full text](app/src/main/assets/licenses/Apache-2.0.txt). Test-only dependencies include JUnit 4 (EPL-1.0) and org.json 20240303 (published as Public Domain in its POM). The Gradle Wrapper JAR is checked against the [published checksum](https://services.gradle.org/distributions/gradle-8.14.3-wrapper.jar.sha256).

## Installed separately

- [Termux](https://github.com/termux/termux-app/blob/master/LICENSE.md) and [proot-distro](https://github.com/termux/proot-distro/blob/master/LICENSE) are separate GPL projects. This repository uses the [Termux RUN_COMMAND interface](https://github.com/termux/termux-app/wiki/RUN_COMMAND-Intent). It does not bundle those apps, their packages or their artwork.
- Ubuntu, Python, Git, Node.js, npm and project dependencies retain their respective terms. The React example includes a dependency manifest and original example code. [React](https://github.com/facebook/react) and [Vite](https://github.com/vitejs/vite) are fetched only on a requested package installation.
- The optional adapter targets the [official CLI](https://github.com/anthropics/claude-code/blob/main/LICENSE.md). Its binary, credentials, logos and account services are not supplied here. See [NOTICE](NOTICE.md).
- Design references included [claude-droid](https://github.com/minedmap/claude-droid), [claude-code-android](https://github.com/ferrumclaudepilgrim/claude-code-android), [Operit](https://github.com/AAswordman/Operit) and [Shizuku](https://github.com/RikkaApps/Shizuku). Their code, logos and binaries are not bundled here.
