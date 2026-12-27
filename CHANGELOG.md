# Changelog

All notable changes to **X-Server Pro** are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project tracks releases starting at `1.0`.

---

## [Unreleased]

### Added
- **Standards-Compliant QR Code Generation**: Replaced the custom incomplete QR encoder in `QrCodeHelper.kt` with official **ZXing (`com.google.zxing:core:3.5.3`)** ISO/IEC 18004 encoding for reliable scanning by phone cameras and Google Lens.
- **Keystore Generator Workflow**: Added manual GitHub Actions workflow `.github/workflows/generate-keystore.yml` to generate and verify `my-upload-key.jks` (alias `upload`) plus single-line `KEYSTORE_BASE64.txt`.
- **Release Pre-Flight Verification**: Added fast `keytool` keystore/password verification in `.github/workflows/release.yml` before compiling release binaries.

### Fixed
- **Storage Access on Android 7–10 (API 24–29 / 32-bit Devices)**: Fixed `MainViewModel` assuming storage permission was granted on devices below Android 11. Added runtime `READ_EXTERNAL_STORAGE` / `WRITE_EXTERNAL_STORAGE` checking and request flow, App Settings fallback if permanently denied, API-aware copy and `48.dp` touch target in `PermissionCard`, and live `FileServerService.refreshStorageStats()` updates upon grant.
- **GitHub Actions Configuration Cache Failure**: Added `--no-configuration-cache` to Gradle commands in `ci.yml` and `release.yml` to prevent AGP `ProcessNavigationXmlTask` serialization crashes on ephemeral runners.

### Changed
- **Release APK/AAB Size Optimization**: Enabled R8 minification (`isMinifyEnabled = true`) and resource shrinking (`isShrinkResources = true`) for release builds and commented out unused Firebase, Room, Retrofit, OkHttp, and Moshi dependencies in `app/build.gradle.kts`.

---

## [1.0.0] - 2026-12-24

### Added
- **Security & Authentication Hardening**
  - `HttpOnly; SameSite=Strict` session cookies (`wfs_session`, 12-hour sliding TTL) generated via `SecureRandom`.
  - Constant-time PIN verification (`constantTimeEquals`) and automatic session invalidation when PIN settings change live.
  - Per-IP brute-force lockout on `POST /api/auth/login` (`5` failed attempts → `30`s lock, `HTTP 429` + `Retry-After`) with live countdown in the web UI.
  - `POST /api/auth/logout` endpoint and web header Sign Out button.
  - `X-Content-Type-Options: nosniff` response header.
- **Upload-Only (Dropbox) Mode**
  - Mutually exclusive toggle with Read-Only mode in Settings and DataStore persistence.
  - Server-side enforcement blocking browsing, downloads, thumbnails, ZIPs, directory mutations, and clipboard reads (`403`), omitting sensitive `/api/system/info` fields, and forcing upload destinations to `/`.
  - Dedicated offline Dropbox web view with drag-and-drop upload zone and optional quick text note form.
- **Shared Clipboard / Quick Text Drop**
  - `GET /api/clipboard` and `POST /api/clipboard` (capped at `100,000` characters).
  - Android `SharedClipboardDialog` (Paste, Copy, Clear, Share) accessible from the top bar.
  - Embedded web modal for reading/sending snippets across devices.
- **Bilingual Localization (`EN` / `বাংলা`)**
  - `AppLanguage` preference persisted in DataStore and applied live via `UiStrings.kt` across Android screens and dialogs.
  - Language toggle button (`BN` / `EN`) in the embedded web explorer header.
- **Android System Integrations & Reliability**
  - Quick Settings tile (`ServerTileService`) synced with running state and saved configuration.
  - Custom monochrome vector notification icon (`ic_notification_server.xml`).
  - Android 15 foreground service `onTimeout(startId, fgsType)` graceful shutdown handling.
  - `ConnectivityManager.NetworkCallback` for live IP address list and notification updates.
  - Best-effort mDNS / NSD registration (`NsdManager`, `_http._tcp.`, `X-Server-Pro`).
  - `MediaScannerConnection.scanFile(...)` indexing after uploads, deletes, renames, moves, copies, and text edits.
  - Duplicate filename auto-rename (`name (1).ext`) across uploads, copy, and move.
  - Targeted LRU thumbnail cache eviction on file delete (including directories), rename, move, and save.
  - Live hero card telemetry strip showing active clients (60s window), mDNS name, and total bytes sent/received.
- **Web Explorer Enhancements (100% Offline)**
  - Classic clean single/dual-pane file manager UI with inline SVG sprite sheet (zero external CDNs or emoji icons).
  - Progressive batched rendering (`120` initial, `+150` per `IntersectionObserver` step) and incremental checkbox selection.
  - 180 ms debounced filter search, skeleton loader, and drag-and-drop upload overlay.
  - Real-time upload speed, ETA, and cancel controls via `XMLHttpRequest`.
  - In-browser PDF preview modal (`#pdfModal`) alongside touch-swipe image lightbox, video streaming (`Range 206`), floating audio dock, and text/code editor.
  - Keyboard shortcuts (`/`, `Ctrl+K`, `Backspace`, `Ctrl+A`, `←`/`→`, `Esc`) and mobile bottom action bar.
- **Settings & Persistence**
  - Persistent Jetpack DataStore configuration (`xserver_pro_settings`) covering port, scope (`FULL_DEVICE` / `CUSTOM_DIRECTORY`), PIN, Read-Only, Upload-Only, hidden files, idle auto-stop timer, max upload size limit, smart WakeLock, theme (`System` / `Dark` / `Light`), and language.
  - Live config push and automatic restart when binding settings change.
- **Documentation**
  - Added `README.md`, `docs/ARCHITECTURE.md`, `docs/API.md`, `docs/SECURITY.md`, and `CHANGELOG.md`.

### Changed
- Removed raw `?pin=` URL query parameter usage and `sessionStorage` PIN header reliance from the embedded web explorer in favor of same-origin `HttpOnly` cookies.
- Redesigned Android Compose UI and dialogs with a calm, flat, native Material 3 layout (`48.dp` minimum touch targets).
