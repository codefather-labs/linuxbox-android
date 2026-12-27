<div align="center">

<img src="docs/social-preview.jpg" alt="LinuxBox Android — Real Linux 7.x on Android, No Root" width="100%" />

# LinuxBox Android

**A real Linux 7.x VM, developer terminal, native compiler suite, and `/dev/fb0` graphical desktop running natively on Android — no root required.**

[![Android](https://img.shields.io/badge/Android-API%2029%2B-3DDC84?style=flat-square&logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Linux Kernel](https://img.shields.io/badge/Kernel-Linux%207.x%20Wasm-FCC624?style=flat-square&logo=linux&logoColor=black)](https://github.com/pithings/unkernel)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue?style=flat-square)](LICENSE)

[Features](#features) • [Screenshots](#screenshots) • [Architecture](#architecture) • [Quick Start](#quick-start) • [Testing](#testing)

</div>

---

## Features

- **Real Linux 7.x Kernel in Android WebView (No Root)**
  Powered by [`unkernel`](https://github.com/pithings/unkernel) (Linux 7.x compiled to WebAssembly + `kwemu` AArch64 userland emulator with WebAssembly JSPI), served offline over HTTPS via `WebViewAssetLoader`. Cascading memory allocation (`2048 → 1536 → 1024 MiB`) provides up to `1 GB tmpfs` headroom.
- **Bundled Alpine 3.24 + One-Tap Debian 13 (glibc)**
  Boots immediately into bundled **Alpine Linux 3.24** (`alpine.erofs`), with streaming SHA-256 verified downloads and RFC 7233 HTTP Range serving for **Debian 13** (`debian.erofs`) and **Base Linux 7.3**.
- **Native Android TCP + DNS Networking**
  Built-in Kotlin localhost bridge (`DistroLocalHttpServer`) providing `/dns` resolution and RFC 6455 binary WebSocket `/tcp` relay so `apk`, `apt-get`, `curl`, `git`, `cargo`, and `go` work seamlessly inside Linux without VPN hacks or root.
- **Full Native Compilers & Everyday Dev Stack**
  One-tap installation and live compile-and-run verification for:
  - **C / C++17 & C Libraries**: `gcc`, `g++`, `make`, `cmake`, `pkg-config`, **OpenSSL**, **SQLite3**, **zlib**
  - **Go**: `go` / `golang-go` (native `linux/arm64` binaries)
  - **Rust**: `rustc` + `cargo`
  - **CLI Toolkit**: `git`, `ripgrep`, `tmux`, `sqlite3`, `jq`, `curl`, `wget`, `python3`, `nano`, `htop`, `docker-cli`
- **One-Tap Harness Multitool (`aarch64`)**
  Automatically prepares and switches to Debian 13 (`glibc`) and installs [`harness-multitool`](https://harness-multitool.dev) directly from the official installer.
- **Graphical Linux Desktops on `/dev/fb0` + `evdev`**
  Zero-copy 60fps `/dev/fb0` framebuffer `<canvas>` with touch-to-pointer, left/right mouse toggle, and keyboard forwarding for **Openbox** and **Ubuntu-style XFCE** — plus a pure-Kotlin **QEMU + RFB 3.8 VNC** desktop mode.
- **Modern Dark Workspace UI**
  Jetpack Compose Material 3 graphite interface (`Term | Display | Space`), Termux-style extra-keys bar (`Ctrl`, `Alt`, `Esc`, `Tab`, arrows, paste), Android SAF `/shared` file bridge, live System Monitor, and Guest Filesystem browser.
- **Debug Telemetry & Crash-Catcher (`BuildConfig.DEBUG`)**
  In-app `AppCrashMonitor` (global `UncaughtExceptionHandler`, lifecycle & memory-trim warnings, WebView `onRenderProcessGone` hooks) paired with a host-side AVD `adb logcat` monitor (`scripts/avd-harness-monitor.ps1`).

---

## Screenshots

<table>
  <tr>
    <td align="center" width="33%">
      <img src="docs/modern-term-avd.png" alt="LinuxBox Terminal" width="260" /><br/>
      <b>Flagship Terminal (Term)</b><br/>
      <sub>Real Linux 7.x + xterm.js + extra-keys bar</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/e2e-compilers-avd.png" alt="Native Compilers Verified" width="260" /><br/>
      <b>C/C++, Go & Rust Live Proof</b><br/>
      <sub>OpenSSL + SQLite3 + zlib + Go + Rust compiled &amp; run</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/e2e-multitool-avd.png" alt="Harness Multitool on Debian 13" width="260" /><br/>
      <b>Harness Multitool (Debian 13)</b><br/>
      <sub>Official aarch64 release running inside LinuxBox</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <img src="docs/modern-workspace-avd.png" alt="Space Workspace" width="260" /><br/>
      <b>Workspace (Space)</b><br/>
      <sub>Monitor, Guest Files, Distros &amp; One-Tap Stacks</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/e2e-gui-display-avd.png" alt="Graphical Desktop Display" width="260" /><br/>
      <b>Display Canvas (/dev/fb0)</b><br/>
      <sub>Zero-copy framebuffer + evdev touch/mouse</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/design-modern-mockup.jpg" alt="Design System" width="260" /><br/>
      <b>UI Design System</b><br/>
      <sub>Graphite #0B0D12 + Indigo/Mint accents</sub>
    </td>
  </tr>
</table>

---

## Architecture

```mermaid
flowchart LR
    subgraph Android["Android App (Kotlin + Jetpack Compose)"]
        UI["LinuxBoxShell (Term | Display | Space)"]
        Bridge["LinuxBoxBridgeCore (@JavascriptInterface)"]
        Net["DistroLocalHttpServer (/distros Range, /dns, /tcp WS)"]
        VNC["QEMU Process Manager + Pure-Kotlin RFB 3.8 VNC"]
        Diag["AppCrashMonitor (DEBUG telemetry)"]
    end

    subgraph WebView["Android WebView (WebViewAssetLoader HTTPS)"]
        Xterm["xterm.js + /dev/fb0 Canvas + evdev"]
        Ctrl["UnkernelController (2048 -> 1536 -> 1024 MiB)"]
        NetJS["AndroidNetBackend (WS TCP + HTTP DNS)"]
        Kernel["unkernel Linux 7.x Wasm + kwemu (aarch64)"]
    end

    UI <--> Bridge
    Bridge <--> Xterm
    Xterm <--> Ctrl
    Ctrl <--> Kernel
    Kernel <--> NetJS
    NetJS <--> Net
```

For full architectural details, see [docs/architecture.md](docs/architecture.md).

---

## Quick Start

### Prerequisites

- **JDK 17+** (tested with JDK 21)
- **Node.js 20+** & **npm**
- **Android SDK** (API 36/37, `ANDROID_HOME` configured)
- Android device or emulator with **Android WebView supporting WebAssembly JSPI** (Chrome/WebView 137+ recommended)

### 1. Build the Web Runtime

```bash
cd web-runtime
npm install
npm run build
```

### 2. Build & Install the Android APK

```bash
cd ..
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

> `:app:preBuild` automatically runs `:app:syncWebRuntimeAssets` to bundle `web-runtime/dist/` into the APK assets alongside the bundled `alpine.erofs` image.

---

## Testing

### Web Runtime (Vitest — unit + live Node.js `unkernel` boot)

```bash
cd web-runtime
npm test
```

### Android Unit & Mocked Integration Tests (JUnit)

```bash
./gradlew :app:testDebugUnitTest
```

### Host-Side AVD Monitor Self-Test (PowerShell)

```powershell
powershell -ExecutionPolicy Bypass -File scripts/test-avd-monitor.ps1
```

---

## Repository Structure

```text
linuxbox-android/
├── app/                         # Android Kotlin + Jetpack Compose application
│   └── src/main/
│       ├── assets/distros/      # Bundled Alpine Linux 3.24 EROFS image
│       └── java/dev/linuxbox/android/
│           ├── debug/           # DebugRouter, DebugCallbackClient, AppCrashMonitor
│           ├── desktop/         # Workspace UI, DistroCatalog, DistroLocalHttpServer (DNS/TCP/Range)
│           ├── qemu/            # QEMU VM profiles, command builder, foreground service
│           ├── terminal/        # WebView host, LinuxBoxBridge, ExtraKeysEncoder
│           ├── ui/              # ModernDarkColorScheme & theme tokens
│           └── vnc/             # Pure-Kotlin RFB 3.8 client & Compose VNC view
├── web-runtime/                 # TypeScript + Vite + unkernel + xterm.js runtime
│   └── src/                     # UnkernelController, AndroidNetBackend, FbCanvas, installers
├── scripts/                     # AVD E2E verification & host-side logcat monitor
├── docs/                        # Architecture docs, social preview & verified screenshots
└── CONTRIBUTING.md              # Contribution guide
```

---

## Contributing

Contributions, issues, and feature requests are welcome! See [CONTRIBUTING.md](CONTRIBUTING.md) for guidelines.

## License

Licensed under the **GNU General Public License v3.0** — see [LICENSE](LICENSE) for details.
