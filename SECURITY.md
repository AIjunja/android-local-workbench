# Security and privacy

This is a source preview for a test device. Start with a new, disposable project. Never use sensitive source code, production credentials or an account you cannot afford to expose.

## What leaves the device

| User action | Data flow |
|---|---|
| Create and edit a project, preview local HTML | App-private storage and a temporary loopback URL. The app does not need a development backend. |
| Install the optional toolchain | Termux package repositories, Ubuntu image and package sources. A separate Ubuntu environment named `mobileworkbench` is used. |
| Install npm packages or import from GitHub | Package metadata, registry requests and repository URLs go to the relevant services. The user's choice of storage provider can also send data off-device. |
| Test or use remote MCP | After approval, the selected endpoint receives MCP initialization and tool requests. A server can affect external state. Do not register untrusted endpoints. |
| Use the opt-in agent experiment | Requests, attachments, file names and approved tool results can reach the model provider. Speech recognition depends on the selected system provider. |

## Trust boundaries

- F-Droid Termux requires user-granted command access. `allow-external-apps` is a Termux-wide switch. Only grant the companion permission to trusted apps. The app checks Termux's signing certificate and uses a fresh authenticated loopback connection per task.
- PRoot does not securely sandbox untrusted code. Executed projects can access the network and data belonging to Termux. The project's own development servers bind to 127.0.0.1. User-written programs can behave differently. Review code and dependencies before running them.
- The WebView limits file, content and external navigation. Local preview links use a random path. Other apps on the device with the link may access the preview. Opening a browser can put the link in browser history.
- The optional Android accessibility service is off by default. Only an approved multiplication on supported system calculators is in scope. A locked screen, unsupported UI or package mismatch should stop it. File sorting uses the system picker and copies selected files. These features do not require full storage access.
- Reviewed skill instructions are separate from executable dependencies. Imported scripts, permission overrides, auto-run commands and project hooks are not automatically installed as skills.
- Projects and snapshots are plain files in app-private storage. Conversation records and execution details use Android Keystore-backed encryption. Configuration, timestamps and some operation metadata may be stored separately. Secret masking is best effort. Do not enter credentials into prompts or diagnostic output.
- Cancellation cannot reverse completed actions. A package operation that has already started can continue in Termux. Uninstalling this app does not remove the separate Termux environment.

## Reporting

Use [private vulnerability reporting](https://github.com/AIjunja/android-local-workbench/security/advisories/new) if GitHub makes that option available. Never paste credentials, authentication links, full logs, private repositories or personal data in a public issue. For a regular bug, share a minimal example made with the included templates, the Android version and what happened.
