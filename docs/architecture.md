# LinuxBox Android — Architecture

LinuxBox Android is a self-contained Linux VM & developer sandbox for Android combining an embedded WebAssembly Linux 7.x kernel with native Android networking, `/dev/fb0` graphical desktops, and a pure-Kotlin QEMU/VNC workspace.

---

## 1. Runtime Modes

### Term & Display (`unkernel` Linux 7.x in WebView)
- **Kernel & Userland**: `pithings/unkernel` (`unkernel@0.3.0-261211-8c60aa6`) runs a real Linux 7.3+ kernel compiled to WebAssembly with `kwemu` AArch64 userland emulation and WebAssembly JSPI.
- **Asset Delivery**: Bundled `web-runtime/dist` is synced into `app/src/main/assets/web-runtime/` by Gradle `:app:syncWebRuntimeAssets` and served over HTTPS via `androidx.webkit.WebViewAssetLoader` (`https://appassets.androidplatform.net/assets/web-runtime/index.html`).
- **Memory Management**: `UnkernelController` requests `2048 MiB` by default and cascades down (`2048 -> 1536 -> 1024 MiB`) if WebView memory allocation fails, providing up to `1 GB` of `tmpfs` space for heavy compiler installations.
- **Terminal & File Bridge**: `@xterm/xterm` with `FitAddon`, Termux-style extra-keys bar (`ExtraKeysEncoder`), and Kotlin `LinuxBoxBridgeCore` (`@JavascriptInterface`) bridging Android SAF file pickers into `/shared` (`MemoryFs`).
- **Graphical Display (`/dev/fb0` + `evdev`)**: `FbCanvasController` renders `/dev/fb0` frames onto `<canvas id="fb-canvas">` and translates touch/mouse/keyboard events into Linux `evdev` absolute coordinates (`EVDEV_ABS_MAX`).

### Space (Workspace, Distros & QEMU/VNC)
- **System Monitor & Guest Files**: Live telemetry (`/proc/meminfo`, `uname`, `ps`, `/dev/fb0` status) and interactive guest directory browser over `LinuxBoxBridgeCore`.
- **Distro Manager**: `DistroDownloadManager` streams official `.erofs` images with SHA-256 verification and real-time progress bars; `DistroLocalHttpServer` serves cached images with RFC 7233 `206 Partial Content` HTTP Range support.
- **One-Tap Stacks**:
  - **Dev Toolkit** (`devToolkit.ts`): `bash`, `curl`, `wget`, `python3`, `git`, `docker-cli`/`docker.io`, `nano`, `htop`, `jq`, `systemd`.
  - **Harness Multitool** (`multitoolInstaller.ts`): Auto-ensures Debian 13 (`glibc`), verifies prerequisites, and runs `https://harness-multitool.dev/install.sh --no-service`.
  - **Compilers & Dev Stack** (`compilersSuite.ts`): Drops `/shared/install_compilers.sh` (avoiding PTY line-buffer limits) to install C/C++ (`gcc`, `g++`, `cmake`, `make`, `pkg-config`), C libraries (`openssl`, `sqlite3`, `zlib`), Go, Rust (`rustc`, `cargo`), and everyday CLI tools, followed by a real compile-and-execute proof.
- **Mode B — QEMU + Pure-Kotlin VNC**: `VmProfileRepository`, `QemuCommandBuilder`, `QemuRuntimeInstaller` (SHA-256), `QemuProcessManager`, `QemuForegroundService`, and a pure-Kotlin RFB 3.8 `RfbClient` + Compose `VncDesktopView`.

---

## 2. Native Android Networking Bridge

Because browser/WebView sandboxes cannot open raw TCP sockets directly, `DistroLocalHttpServer` exposes a localhost networking bridge bound to `127.0.0.1:<ephemeral-port>`:
- `GET /dns?name=<host>` — Resolves IPv4 addresses via `InetAddress.getAllByName`.
- `GET /tcp?host=<ip>&port=<port>` — Upgrades to an RFC 6455 binary WebSocket relaying raw TCP streams to/from `AndroidNetBackend` inside `unkernel`.

---

## 3. Debug Telemetry & Verification (`BuildConfig.DEBUG`)

All telemetry and debug endpoints are strictly gated by `BuildConfig.DEBUG`:
- **`DebugRouter`**: Localhost step-debug router (`/debug/status`, `/debug/approve`) gated by `MULTITOOL_DEBUG_MODE=1` (default-off).
- **`AppCrashMonitor` & `LinuxBoxApplication`**: Global `UncaughtExceptionHandler` (blocking 2s crash flush), `ActivityLifecycleCallbacks`, `ComponentCallbacks2` memory-trim alerts, and `WebViewClient.onRenderProcessGone` / `onReceivedError` reporting.
- **Host-Side AVD Monitor (`scripts/avd-harness-monitor.ps1`)**: Auto-configures `adb reverse`, reports device boot readiness, and streams `adb logcat` for app startup, JVM `FATAL EXCEPTION`, native `Fatal signal`, `ANR`, `lowmemorykiller`, and `RenderProcessGone` events with 5-second deduplication.
