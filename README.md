# X-Server Pro

![Android](https://img.shields.io/badge/Android-7.0%2B%20(API%2024%E2%80%9336)-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.2.10-7F52FF?logo=kotlin&logoColor=white)
![Offline Web UI](https://img.shields.io/badge/Web%20Explorer-100%25%20Offline-2563EB)
![License](https://img.shields.io/badge/License-MIT-blue.svg)

**X-Server Pro** is a lightweight, offline-first embedded HTTP file server and dual-pane web file explorer for Android. It lets you browse, stream, edit, upload, and manage device files from any browser on the same local network—with zero cloud services, zero external CDN assets, and a calm, native Material 3 interface.

---

## Documentation Index

| Document | Purpose |
| :--- | :--- |
| [Architecture](docs/ARCHITECTURE.md) | System diagram, Android/Web layers, concurrency, permissions, and service lifecycle |
| [REST API Reference](docs/API.md) | Endpoints, auth schemes, Upload-Only / Read-Only rules, status codes, and `curl` examples |
| [Security Guide](docs/SECURITY.md) | Session cookies, brute-force lockout, path traversal guards, mode isolation, and LAN safety |
| [Security Policy](SECURITY.md) | Supported versions and private vulnerability reporting process |
| [Release Guide](docs/RELEASING.md) | Signed APK/AAB builds, GitHub Secrets, and tag-based releases |
| [Contributing](CONTRIBUTING.md) | Development setup, offline/security rules, and pull request workflow |
| [Code of Conduct](CODE_OF_CONDUCT.md) | Community standards for collaboration |
| [Changelog](CHANGELOG.md) | Release and milestone history in Keep a Changelog format |

---

## Key Features

### Android App (Jetpack Compose + Material 3)
- **Foreground HTTP Server Service**: Persistent `dataSync` foreground service with custom monochrome notification icon, live status/transfer actions, and Android 15 `onTimeout` graceful shutdown.
- **Quick Settings Tile**: Start or stop the server directly from Android Quick Settings (`ServerTileService`) using saved DataStore settings.
- **Live Network & Discovery**: `ConnectivityManager.NetworkCallback` refreshes active IPv4 interfaces (Wi-Fi, Hotspot, VPN/Tailscale, Ethernet) and notifications automatically; best-effort mDNS/NSD broadcasts `_http._tcp.` as `X-Server-Pro`.
- **Live Telemetry Strip**: Shows active client count (60-second sliding window), registered mDNS service name, and total bytes sent/received inside the server hero card while running.
- **Shared Clipboard / Quick Text Drop**: Dedicated dialog to view, paste, copy, clear, and share text snippets synced live with the web explorer.
- **QR Code Pairing**: Generates a standards-compliant offline QR code (ISO/IEC 18004 via ZXing) for instant browser access from phones, tablets, or laptops.
- **Full Configuration Persistence**: All settings persist in Jetpack DataStore (`xserver_pro_settings`) and apply live or auto-restart the running server immediately.
- **Bilingual UI (`English` / `বাংলা`)**: Instant language toggle across the Android app and embedded web explorer, plus `System` / `Dark` / `Light` theme support.

### Embedded Web Explorer (`100% Offline`)
- **Classic Dual-Pane File Manager**: Single-pane or side-by-side dual-pane workspace with breadcrumbs, quick-access sidebar, folder tree, and copy/move between panes.
- **Fast Large-Folder Rendering**: Progressive batched rendering (`120` initial items, `+150` per batch via `IntersectionObserver`), 180 ms debounced filter search, incremental selection state, and skeleton loading states.
- **Rich In-Browser Media & Document Previews**:
  - Image lightbox with touch swipe and arrow-key navigation
  - HTTP `Range` (`206`) video streaming and floating audio player dock
  - In-browser **PDF preview modal**
  - Built-in **text/code editor** (read-only when Read-Only mode is enabled)
  - Cached JPEG thumbnails with `ETag` / `304 Not Modified`
- **Resilient Upload Engine**: Drag-and-drop overlay, real-time speed & ETA calculation, active cancel button, max file size enforcement, duplicate auto-rename (`name (1).ext`), and automatic `MediaScannerConnection` indexing.
- **Upload-Only (Dropbox) Mode**: Replaces the file explorer with a minimal dropbox screen and optional quick-text note sender—browsing, downloads, and directory metadata are disabled server-side (`403`).
- **Mobile-Ready Layout**: Inline SVG icon sprite sheet (no emoji/CDN dependencies), slide-out drawer sidebar, and contextual bottom action bar.

### Security & Hardening
- `HttpOnly; SameSite=Strict` session cookies (`wfs_session`, 12-hour sliding TTL) instead of raw URL query PINs.
- Constant-time PIN comparison (`constantTimeEquals`) and automatic invalidation of active sessions when PIN settings change.
- Brute-force lockout protection: `5` failed login attempts trigger a `30`-second lock (`HTTP 429` with `Retry-After`).
- `POST /api/auth/logout` endpoint and header sign-out button.
- Strict canonical path validation to prevent directory traversal attacks.
- `X-Content-Type-Options: nosniff` on responses.

---

## Tech Stack & Requirements

| Component | Version / Detail |
| :--- | :--- |
| Language | Kotlin `2.2.10` (Android), Vanilla JS / HTML5 / CSS3 (Web UI) |
| Build System | Gradle Kotlin DSL, AGP `9.1.1` |
| SDK Levels | `minSdk = 24` (Android 7.0), `targetSdk = 36`, `compileSdk = 36` |
| Java Target | Java `11` |
| UI Framework | Jetpack Compose (BOM `2024.09.00`), Material 3 |
| QR Generation | ZXing Core `3.5.3` (ISO/IEC 18004, offline) |
| Persistence | Jetpack DataStore Preferences `1.1.7` |
| Concurrency | Kotlin Coroutines `1.10.2`, `StateFlow` / `collectAsStateWithLifecycle` |
| Server Engine | Custom multithreaded `ServerSocket` HTTP/1.1 engine (`128 KB` socket / `64 KB` stream buffers) |
| Release Optimization | R8 minification & resource shrinking enabled; unused libraries excluded |
| Application ID | `com.tufaful.xserverpro` |

---

## Quick Start

### 1. Build & Install
On a fresh GitHub clone, generate a local `debug.keystore` once (it is gitignored):

```bash
keytool -genkeypair \
  -keystore debug.keystore \
  -storepass android \
  -alias androiddebugkey \
  -keypass android \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000 \
  -dname "CN=Android Debug,O=Android,C=US"

# Assemble debug APK
./gradlew assembleDebug

# Install onto a connected device (optional)
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### 2. Verify Embedded Web Assets
```bash
# Syntax check the embedded JavaScript client
node -c app/src/main/assets/web/app.js
```

### 3. Run the Server
1. Open **X-Server Pro** and grant **All Files Access** (Android 11+) or storage permission (Android 7–10), plus notification permission (Android 13+).
2. Optionally adjust **Settings** (port, scope, PIN, Read-Only / Upload-Only mode, hidden files, upload limit, idle auto-stop, theme, language).
3. Tap **Start Server** (or toggle the **X-Server Pro** Quick Settings tile).
4. Open the displayed `http://<device-ip>:<port>` URL or scan the QR code from a browser on the same Wi-Fi/hotspot/VPN network.

---

## Configuration Reference

All preferences are persisted in `ServerPreferencesRepository` (`xserver_pro_settings` DataStore):

| Setting | Key | Default | Notes |
| :--- | :--- | :--- | :--- |
| Server Port | `server_port` | `8080` | Valid range: `1024–65535` |
| Scope Mode | `scope_mode` | `FULL_DEVICE` | `FULL_DEVICE` or `CUSTOM_DIRECTORY` |
| Custom Directory | `custom_directory` | Public `Download` | Used when scope is `CUSTOM_DIRECTORY` |
| Require PIN | `require_pin` | `false` | Enables authentication gate on web & API |
| PIN Code | `pin_code` | `"1234"` | Changing PIN/toggle clears active sessions |
| Read-Only Mode | `read_only_mode` | `false` | Blocks uploads, edits, mkdir, copy, move, rename, delete, clipboard writes; mutually exclusive with Upload-Only |
| Upload-Only Mode | `upload_only_mode` | `false` | Dropbox mode: allows uploads to `/` and clipboard POST only; blocks browsing & downloads; mutually exclusive with Read-Only |
| Show Hidden Files | `show_hidden_files` | `false` | Toggles dot-prefixed entries (`.hidden`) |
| Idle Auto-Stop | `idle_timeout_minutes` | `0` | `0` = Off; stops service after inactivity |
| Max Upload Size | `max_upload_size_mb` | `0` | `0` = Unlimited; enforced per uploaded file |
| Smart WakeLock | `smart_wake_lock` | `true` | Holds CPU/Wi-Fi locks during active transfers with a 2-minute cooldown |
| App Theme | `app_theme_mode` | `SYSTEM` | `SYSTEM`, `DARK`, or `LIGHT` |
| App Language | `app_language` | `EN` | `EN` (`en`) or `BN` (`bn`) |

---

## Web Explorer Keyboard Shortcuts

| Shortcut | Action |
| :--- | :--- |
| `/` or `Ctrl+K` / `Cmd+K` | Focus the filter/search box in the active pane |
| `Backspace` | Navigate to the parent directory |
| `Ctrl+A` / `Cmd+A` | Select all visible items in the active pane |
| `←` / `→` | Browse previous/next image when lightbox is open |
| `Esc` | Close active modal, drawer, clear selection, or clear search |

---

## Project Structure

```text
.
├── app/
│   ├── build.gradle.kts                  # App Gradle config, Compose, signing, dependencies
│   └── src/main/
│       ├── AndroidManifest.xml           # Permissions, MainActivity, FileServerService, ServerTileService
│       ├── assets/web/                   # 100% offline web explorer (zero external dependencies)
│       │   ├── index.html                # Layout, inline SVG sprite sheet, dropbox & modals
│       │   ├── style.css                 # Dark/Light theme tokens, responsive & dropbox styles
│       │   └── app.js                    # Batched rendering, upload engine, cookie auth, i18n
│       ├── java/com/example/
│       │   ├── MainActivity.kt           # Compose entry point & theme binding
│       │   ├── data/
│       │   │   └── ServerPreferencesRepository.kt  # DataStore persistence & ServerConfig
│       │   ├── server/
│       │   │   ├── FileServerService.kt  # Foreground service, WakeLock, NSD, NetworkCallback
│       │   │   ├── HttpServerEngine.kt   # Multithreaded HTTP/1.1 server & MultipartStreamParser
│       │   │   ├── FileManagerEngine.kt  # Safe FS ops, thumbnails LRU, MediaScanner, unique naming
│       │   │   ├── NetworkUtils.kt       # IPv4 interface enumeration & priority sorting
│       │   │   └── ServerTileService.kt  # Android Quick Settings tile integration
│       │   └── ui/
│       │       ├── MainScreen.kt         # Adaptive Compose scaffold & top bar
│       │       ├── MainViewModel.kt      # StateFlow orchestration & live server sync
│       │       ├── UiStrings.kt          # English / Bengali string catalog
│       │       ├── theme/                # Material 3 Color, Theme, Typography
│       │       └── components/           # Hero card, settings dialogs, QR, clipboard, logs, picker
│       └── res/                          # Adaptive launcher icons, notification vector, strings
├── docs/
│   ├── ARCHITECTURE.md
│   ├── API.md
│   ├── RELEASING.md
│   └── SECURITY.md
├── .github/workflows/
│   ├── ci.yml                            # Offline web checks & debug APK CI
│   ├── release.yml                       # Signed APK/AAB & GitHub Release automation
│   └── generate-keystore.yml             # Optional manual upload keystore generator
├── CHANGELOG.md
└── gradle/libs.versions.toml             # Centralized dependency version catalog
```

---

## Known Limitations & Scope

- **Plain HTTP on Local Networks**: Traffic between browsers and the device uses HTTP (`http://`), not HTTPS/TLS. Use on trusted LAN/Wi-Fi, hotspot, or encrypted VPN/Tailscale networks only. See [SECURITY.md](docs/SECURITY.md) for details.
- **No Automated Emulator Tests in Offline Builds**: Standard unit/Robolectric tests are present under `app/src/test/`, though offline environments without Maven access to Robolectric JARs should verify builds with `./gradlew assembleDebug` and `node -c app/src/main/assets/web/app.js`.

---

## CI/CD & Release Automation

- **Continuous Integration (`.github/workflows/ci.yml`)**: Runs on pushes and pull requests to validate embedded offline web assets and build a downloadable debug APK artifact.
- **Release Pipeline (`.github/workflows/release.yml`)**: Triggered by `v*.*.*` / `V*.*.*` tags (including suffixes such as `V1.0.0-B1`) or manual dispatch. Validates signing secrets via a pre-flight `keytool` check, builds R8-shrunk signed **APK** and **AAB** binaries, generates `SHA256SUMS.txt`, and publishes a GitHub Release.
- **Keystore Generator (`.github/workflows/generate-keystore.yml`)**: Manual (`workflow_dispatch`) helper to generate a verified `my-upload-key.jks` upload keystore (alias `upload`) and single-line `KEYSTORE_BASE64.txt` bundle artifact (expires in 1 day). See the [Release Guide](docs/RELEASING.md) for required repository secrets (`KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_PASSWORD`).

---

## License

Released under the [MIT License](LICENSE).
