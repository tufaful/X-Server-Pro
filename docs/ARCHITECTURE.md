# Architecture Overview

This document describes the architecture, runtime components, data flow, concurrency model, and Android platform integrations of **X-Server Pro**.

---

## High-Level Diagram

```text
┌─────────────────────────────────────────────────────────────────────────┐
│                         Android UI (Jetpack Compose)                    │
│  MainActivity ── MainScreen ── Components (Hero, Settings, QR, Clip)    │
│                        │                                                │
│                        ▼                                                │
│                  MainViewModel  ◄──── UiStrings (EN / BN)               │
│                 /             \                                         │
│                ▼               ▼                                        │
│   ServerPreferencesRepo    FileServerService (companion StateFlows)     │
│   (DataStore Preferences)                                               │
└───────────────────────────────┬─────────────────────────────────────────┘
                                │ start / stop / restart / live updates
┌───────────────────────────────▼─────────────────────────────────────────┐
│                   Foreground Service Layer                              │
│  FileServerService (foregroundServiceType="dataSync")                   │
│   • PowerManager.WakeLock + WifiManager.WifiLock (Smart WakeLock)       │
│   • Idle Watchdog coroutine (auto-stop on inactivity)                   │
│   • ConnectivityManager.NetworkCallback (live IP/notification refresh)  │
│   • NsdManager mDNS broadcast (_http._tcp. "X-Server-Pro")              │
│   • ServerTileService sync (TileService.requestListeningState)          │
│   • Access log ring buffer (max 200 entries)                            │
└───────────────────────────────┬─────────────────────────────────────────┘
                                │ owns lifecycle
┌───────────────────────────────▼─────────────────────────────────────────┐
│                  Embedded Server & File Engine                          │
│  HttpServerEngine (ServerSocket + ThreadPool)                           │
│   • Static asset cache (assets/web/*)                                   │
│   • Auth gate (wfs_session cookie, Bearer, X-Access-PIN, Basic, 429)    │
│   • REST API router + HTTP Range 206 + ZIP streaming + Clipboard        │
│   • MultipartStreamParser (64 KB buffered streaming, size enforcement)  │
│                               │                                         │
│                               ▼                                         │
│  FileManagerEngine                                                      │
│   • Canonical root confinement & hidden-file filtering                  │
│   • Unique filename generator ("name (1).ext")                          │
│   • Thumbnail LruCache (1/16 heap) with targeted invalidation           │
│   • MediaScannerConnection indexing after mutations                     │
└───────────────────────────────▲─────────────────────────────────────────┘
                                │ HTTP/1.1 (LAN / Hotspot / VPN)
┌───────────────────────────────┴─────────────────────────────────────────┐
│                 Embedded Web Explorer (100% Offline)                    │
│  index.html (SVG sprite sheet) + style.css + app.js                     │
│   • Classic dual-pane manager / Upload-Only Dropbox screen              │
│   • Progressive batched list/grid (120 init, +150 IntersectionObserver) │
│   • Debounced filter (180 ms), PDF modal, lightbox, editor, clipboard   │
│   • XHR upload queue with rolling speed, ETA, cancel, EN/BN toggle      │
└─────────────────────────────────────────────────────────────────────────┘
```

---

## Component Responsibilities

### 1. Persistence Layer (`com.example.data`)
- **`ServerPreferencesRepository.kt`** stores all user settings in Jetpack DataStore Preferences (`xserver_pro_settings`).
- **`ServerConfig`** exposes computed helpers (`maxUploadBytes`, `effectiveCustomDirectory`).
- **Mutual Exclusivity**: Enabling `readOnlyMode` automatically disables `uploadOnlyMode`, and vice versa—both on writes and when mapping stored preferences.
- **Validation**: `port` is clamped/validated to `1024..65535`; `idleTimeoutMinutes` and `maxUploadSizeMb` are coerced to `>= 0`.

### 2. UI Layer (`com.example.ui`)
- Follows **MVVM** with `MainViewModel` exposing immutable `StateFlow` streams collected in Compose via `collectAsStateWithLifecycle`.
- **`UiStrings.kt`** provides lightweight, zero-overhead English (`en`) and Bengali (`bn`) string tables (`stringsFor(AppLanguage)`).
- **Live Config Synchronization**:
  - Changes to read-only, upload-only, hidden files, PIN, idle timeout, max upload size, smart WakeLock, or language push directly to the running `FileServerService.updateLiveConfig(...)`.
  - Changes to binding parameters (port, storage scope) schedule a clean server restart when running.
- **Key Screens & Dialogs**:
  - `MainScreen.kt` — Adaptive Material 3 scaffold with top bar Quick Text trigger and Settings trigger.
  - `ServerHeroCard.kt` — Start/Stop control, primary URL copy/open/QR, and live telemetry strip (active clients, mDNS name, bytes sent/received).
  - `SettingsDialog.kt` / `SettingsConfigCards.kt` — Tabbed configuration including Appearance (theme + language) and Access (PIN, Read-Only, Upload-Only).
  - `SharedClipboardDialog.kt` — Draft input with Paste, Copy, Clear, and Share actions synced with `GET/POST /api/clipboard`.
  - `NetworkInterfacesCard.kt`, `StorageCard.kt`, `AccessLogsCard.kt`, `FolderPickerDialog.kt`, `QrDialog.kt`, `QrCodeHelper.kt` (ISO/IEC 18004 QR generation via **ZXing Core**), `PermissionCard.kt` (API-aware runtime prompt for Android 7–10 vs All Files Access for Android 11+).

### 3. Foreground Service Layer (`FileServerService` & `ServerTileService`)
- **`FileServerService`**:
  - Runs as `foregroundServiceType="dataSync"` with notification channel `file_server_channel` (ID `1001`) and monochrome vector icon `ic_notification_server`.
  - **Android 15 Compliance**: Implements `onTimeout(startId, fgsType)` to cleanly stop the HTTP server and release resources if the system enforces a foreground service timeout.
  - **Smart WakeLock**: Acquires `PowerManager.WakeLock` and `WifiManager.WifiLock` when transfers are active (`activeTransfers > 0`), releasing them automatically after a 2-minute cooldown (`SMART_WAKE_COOLDOWN_MS = 120_000L`) when disabled/idle.
  - **Idle Watchdog**: Periodically checks `lastActivityMs` and stops the service automatically after `idleTimeoutMinutes` of inactivity (`0` disables auto-stop).
  - **Network Callback**: Registers `ConnectivityManager.NetworkCallback` on start (unregisters on stop) to refresh `_networkAddresses` and the ongoing notification whenever Wi-Fi/hotspot/VPN interfaces change.
  - **mDNS / NSD**: Best-effort registration via `NsdManager` as service name `"X-Server-Pro"` and type `"_http._tcp."`; updates `nsdServiceName` StateFlow on success and unregisters cleanly on stop.
  - **Live Metrics**: Tracks `activeClientCount` (60s sliding client window), `bytesSentTotal`, `bytesReceivedTotal`, and `sharedClipboardText`.
  - **Tile Sync**: Notifies `ServerTileService` via `TileService.requestListeningState(...)` on start/stop.
- **`ServerTileService`**:
  - Bound with `BIND_QUICK_SETTINGS_TILE` and exported for `android.service.quicksettings.action.QS_TILE`.
  - Reads saved `ServerConfig` from DataStore when tapped while stopped, and toggles `FileServerService`.

### 4. Embedded HTTP Engine (`HttpServerEngine.kt`)
- Multithreaded `ServerSocket` engine serving both static assets (`app/src/main/assets/web/*`) and REST endpoints on a single origin.
- **Buffer Sizing**: `131,072` bytes (`128 KB`) TCP send/receive socket buffers and `65,536` bytes (`64 KB`) stream buffers.
- **Session & Auth Gate**: Runs before protected routes; allows `/`, static assets, `/api/auth/status`, `/api/auth/login`, and `/api/auth/logout`.
- **Upload Streaming**: `MultipartStreamParser` writes directly to disk using sliding-window boundary detection, enforces `maxUploadBytes`, uses `fileManager.getUniqueFile(...)` to prevent overwrites, and triggers `fileManager.scanMedia(...)` per completed file.
- **Byte Accounting**: Reports transferred bytes via `onBytesTransferred` callback across static assets, JSON/text responses, thumbnails, downloads (both `200` and `206`), counting ZIP streams, and multipart uploads.

### 5. File Engine (`FileManagerEngine.kt`)
- **Path Confinement**: `resolveFile(rawPath)` resolves canonical paths and rejects anything outside `rootDir.canonicalFile`.
- **Conflict Resolution**: `getUniqueFile(parentDir, desiredName)` appends ` (1)`, ` (2)`, etc. when a file already exists (used on uploads, copy, and move).
- **Thumbnail Cache**: `LruCache<String, ByteArray>` sized to `1/16` of JVM max memory, keyed by canonical path, `lastModified`, `length`, and clamped dimension (`64..720 px`). Targeted eviction runs on delete (including directory subtree deletion), rename, move, and text save.
- **Media Indexing**: `MediaScannerConnection.scanFile(...)` notifies Android's MediaStore after uploads, deletes, renames, moves, copies, and text edits so gallery and file apps stay up to date.

### 6. Network Interface Discovery (`NetworkUtils.kt`)
Enumerates active IPv4 `NetworkInterface` addresses and classifies/sorts them in priority order:
1. Wi-Fi (`wlan*`, `wifi*`)
2. Wi-Fi Hotspot / AP (`ap*`, `tether*`, `softap*`, `192.168.43.*`, `192.168.49.*`)
3. VPN / Tailscale / Mesh (`tun*`, `tap*`, `ppp*`, `tailscale*`, `wg*`, `100.*`)
4. Ethernet (`eth*`, `en*`)
5. Cellular (`rmnet*`, `ccmni*`, `pdp*`)
6. Other
7. Loopback (`127.*`)

---

## Android Permissions Matrix

| Permission | Purpose | Scope |
| :--- | :--- | :--- |
| `INTERNET` | Open `ServerSocket` and serve HTTP traffic | Normal |
| `ACCESS_NETWORK_STATE` | Observe connectivity changes via `NetworkCallback` | Normal |
| `ACCESS_WIFI_STATE` | Inspect Wi-Fi state and acquire Wi-Fi lock | Normal |
| `CHANGE_WIFI_MULTICAST_STATE` | Support mDNS / NSD LAN discovery | Normal |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_DATA_SYNC` | Run persistent transfer service | Normal |
| `WAKE_LOCK` | Keep CPU/Wi-Fi awake during active file transfers | Normal |
| `POST_NOTIFICATIONS` | Display ongoing server notification & controls | Runtime (API 33+) |
| `READ_EXTERNAL_STORAGE` / `WRITE_EXTERNAL_STORAGE` | Storage access on Android 7–10 (runtime dialog with App Settings fallback) | Runtime (API 24–29), `maxSdkVersion="32"` / `"29"` |
| `MANAGE_EXTERNAL_STORAGE` | Full device storage browsing & edits | Special permission (API 30+) |

---

## Web Explorer Architecture (`app/src/main/assets/web/`)

- **Zero External Requests**: Inline SVG sprite sheet (`<symbol id="ic-*">`), local CSS tokens (`:root` + `body.theme-light`), and vanilla ES6+ JavaScript.
- **Same-Origin Cookie Auth**: All `fetch` calls use `credentials: 'same-origin'` and `XMLHttpRequest` uses `xhr.withCredentials = true`—no PINs are stored in `sessionStorage` or leaked into URL query strings.
- **Performance**:
  - Initial render displays `120` rows/cards (`BATCH_INITIAL = 120`), appending `150` more (`BATCH_STEP = 150`) via `IntersectionObserver` or the **Load more items** button.
  - Search filtering is debounced at `180 ms`.
  - Checkbox selection toggles classes/counts incrementally without full DOM re-renders.
- **Mode Classes**:
  - `body.read-only` hides `.btn-write-action` controls and switches the text editor to read-only.
  - `body.upload-only` hides `.workspace`, `.mobile-bottom-bar`, `.storage-badge-group`, `#btnDualPane`, `#btnMobileMenu`, and `#btnServerInfo`, exposing only `#dropboxView` and quick-text sending.
