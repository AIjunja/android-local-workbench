# Architecture

The Android UI is written in Kotlin and Jetpack Compose. The project is a single Gradle app module with separate packages for the workspace, engine, and device functions.

```text
Compose → PocketModel
           ├── workspace → local files and snapshots
           ├── LocalPreview → loopback HTTP → WebView
           ├── extra → WorkManager, device tools and MCP
           └── AgentEngine → authenticated Termux command
                               └── PRoot / Ubuntu → Python, Node.js, npm and Git
```

The app owns the working files. The runtime operates on bounded copies. Project checks exclude traversal, symlinks and reserved configuration paths. A single checkpoint supports comparison and restoration. The Git action uses git diff --no-index. Public GitHub import downloads an archive. It does not bring in a commit history or grant push access.

The file limits are 800 files, 24 MiB in total, 2 MiB per file and 256 KiB for direct text editing. Static previews use a per-session path, a loopback socket and a restricted WebView. The Python and Vite servers stop after at most 30 minutes. The Vite adapter does not load the project's Vite configuration or open an HMR WebSocket. Package compatibility varies by Node version.

The runtime is launched via an explicit Termux intent. A fresh random secret travels over the command's standard input, separately from user content. The initial handshake is checked before sending a request. PRoot is not a separate Android security principal. See [the security guide](../SECURITY.md).

## Optional agent research

The default build sets `BuildConfig.AGENT_LAB` to false. The app hides the model setup and chat flow and rejects agent actions in the execution engine. Neither the model nor a provider CLI is required for the local tools.

The research adapter is included for code review. **Before using or distributing an integration**, review [the project notice](../NOTICE.md), [official product terms](https://code.claude.com/docs/en/legal-and-compliance) and [CLI authentication](https://code.claude.com/docs/en/authentication). The app does not accept a provider agreement on behalf of anyone else.

For an authorized local development test, `./gradlew -PagentLab=true assembleDebug` compiles the optional path. It targets the unmodified Claude Code CLI in the user's own Termux environment. Authentication stays in the official CLI and browser. The adapter checks login status, does not collect OAuth tokens, and does not substitute a different API credential. A provider account, availability, usage costs and restrictions remain subject to that provider.

The engine parses stream-json events and stores a session identifier for resume. Built-in arbitrary shell execution is not exposed. The adapter uses scoped MCP tools for file reads, changes and approved checks. Reviewed skill instructions can be expanded manually. A remote MCP response does not automatically become model input. Messages and execution details are stored with keys backed by Android Keystore.

The adapter compiled and its protocol logic was exercised with test fixtures. Successful subscriber authentication, real model output, live model tool use and upstream session restoration are unverified.
