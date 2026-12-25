# REST API Reference

Base URL: `http://<device-ip>:<port>` (default port `8080`).

All API endpoints are served from the same origin as the embedded web explorer.

---

## Authentication

When **PIN Protection** (`requirePin`) is enabled on the server, all endpoints except `/`, static assets, `/api/auth/status`, `/api/auth/login`, and `/api/auth/logout` require authentication.

Supported credential mechanisms (checked in order):
1. **Session Cookie (Recommended for browsers)**: `Cookie: wfs_session=<token>`
   - Issued by `POST /api/auth/login` with `Path=/; HttpOnly; SameSite=Strict; Max-Age=43200` (12-hour sliding expiry).
2. **Custom Header**: `X-Access-PIN: <pin>`
3. **Bearer Token**: `Authorization: Bearer <pin-or-session-token>`
4. **HTTP Basic Auth**: `Authorization: Basic <base64>` (matches password or username against PIN)

> **Note:** Raw `?pin=` query parameters are **not** accepted by `/api/auth/status` or browser media URLs. Use the session cookie or an authorization header.

### Brute-Force Protection
- Per client IP, after **`5` consecutive failed login attempts**, `/api/auth/login` locks out further attempts for **`30` seconds**.
- Locked requests return HTTP **`429 Too Many Requests`** with a `Retry-After: <seconds>` header and JSON body:
  ```json
  {
    "success": false,
    "locked": true,
    "retryAfterSeconds": 30,
    "error": "Too many failed attempts. Locked for 30s."
  }
  ```

### Common Response Headers
- `X-Content-Type-Options: nosniff`
- `Access-Control-Allow-Origin: *` (on API / CORS-enabled responses; `OPTIONS` returns `204`)
- `Accept-Ranges: bytes` (on downloads)

---

## Mode Enforcement Summary

| Mode | Allowed Operations | Blocked (`HTTP 403`) |
| :--- | :--- | :--- |
| **Full Read/Write** (default) | All endpoints | None |
| **Read-Only** | Auth, info, list, thumbnail, download, zip, read-text, clipboard `GET` | Upload, save-text, mkdir, delete, rename-item, rename/move, copy, clipboard `POST` |
| **Upload-Only (Dropbox)** | Auth, limited `/api/system/info`, upload (forced to `/`), clipboard `POST` | List, thumbnail, download, zip, read-text, save-text, mkdir, delete, rename-item, rename/move, copy, clipboard `GET` |

---

## Endpoints

### Authentication

#### `GET /api/auth/status`
Returns authentication state and active server capabilities. Always accessible.

**Response (`200 OK`)**
```json
{
  "requirePin": false,
  "authenticated": true,
  "readOnlyMode": false,
  "uploadOnlyMode": false,
  "language": "en"
}
```

#### `POST /api/auth/login`
Verifies the PIN using constant-time comparison and sets an `HttpOnly; SameSite=Strict` session cookie.

**Request Body**
```json
{ "pin": "1234" }
```

**Responses**
- `200 OK` — Includes `Set-Cookie: wfs_session=...; Path=/; HttpOnly; SameSite=Strict; Max-Age=43200` and JSON `{ "success": true, "readOnlyMode": ..., "uploadOnlyMode": ..., "language": ... }`.
- `401 Unauthorized` — Invalid PIN; returns remaining attempts before lockout.
- `429 Too Many Requests` — Client IP temporarily locked out (`Retry-After` header set).

#### `POST /api/auth/logout`
Revokes the active `wfs_session` token and clears the session cookie (`Max-Age=0`).

**Response (`200 OK`)**
```json
{ "success": true }
```

---

### System & Shared Clipboard

#### `GET /api/system/info`
Returns device, port, and server capability metadata.
- In **Upload-Only** mode, sensitive fields (`rootPath`, `storage`, `interfaces`) are omitted.

**Response (`200 OK`)**
```json
{
  "deviceModel": "Google Pixel 9",
  "androidVersion": "Android 15",
  "sdkInt": 35,
  "port": 8080,
  "readOnlyMode": false,
  "uploadOnlyMode": false,
  "showHiddenFiles": false,
  "requirePin": false,
  "maxUploadBytes": 0,
  "maxUploadSizeMb": 0,
  "idleTimeoutMinutes": 0,
  "language": "en",
  "rootPath": "/storage/emulated/0",
  "storage": { "totalBytes": 0, "freeBytes": 0, "usedBytes": 0, "usedPercent": 0 },
  "interfaces": [{ "name": "Wi-Fi (wlan0)", "ip": "192.168.1.42", "url": "http://192.168.1.42:8080" }]
}
```

#### `GET /api/clipboard`
Reads the shared clipboard text. Blocked (`403`) in Upload-Only mode.

**Response (`200 OK`)**
```json
{ "text": "https://example.com" }
```

#### `POST /api/clipboard`
Replaces the shared clipboard text (capped at **`100,000` characters**). Blocked (`403`) in Read-Only mode. Allowed in Upload-Only mode (quick text drop).

**Request Body**
```json
{ "text": "Hello from laptop" }
```

**Response (`200 OK`)**
```json
{ "success": true, "text": "Hello from laptop" }
```

---

### File Browsing, Media & Downloads

#### `GET /api/fs/list` *(alias: `GET /api/files`)*
Lists entries in a directory (supports GZIP compression when accepted). Blocked (`403`) in Upload-Only mode.

- **Query Param**: `path` (default `/`)
- **Response (`200 OK`)**: `{ "path": "/", "files": [ ... ], "readOnlyMode": false }`

#### `GET /api/thumbnail` *(alias: `GET /api/fs/thumbnail`)*
Generates or serves a cached JPEG thumbnail with `ETag` and `If-None-Match` (`304 Not Modified`) support. Blocked (`403`) in Upload-Only mode.

- **Query Params**:
  - `path` *(required)* — Relative path to image or video
  - `size` *(optional)* — Max dimension in pixels (default `320`, clamped `64..720`)
- **Headers**: `Cache-Control: public, max-age=86400`, `ETag`
- **Status Codes**: `200 OK` (`image/jpeg`), `304 Not Modified`, `400`, `403`, `404`

#### `GET | HEAD /api/fs/download` *(alias: `/api/download`)*
Streams a file with HTTP `Range` support (`206 Partial Content`) for video/audio seeking and resumable downloads. Blocked (`403`) in Upload-Only mode.

- **Query Param**: `path` *(required)*
- **Status Codes**: `200 OK`, `206 Partial Content`, `400`, `403`, `404`, `416` (invalid range)

#### `GET /api/fs/zip` *(alias: `GET /api/zip`)*
Streams one or more selected files/folders as a single ZIP archive on the fly. Blocked (`403`) in Upload-Only mode.

- **Query Param**: `paths` — Comma-separated list of relative paths

#### `GET /api/fs/read-text` *(alias: `GET /api/read-text`)*
Reads a text file for the in-browser editor. Blocked (`403`) in Upload-Only mode.

- **Query Param**: `path` *(required)*

---

### File Mutations & Upload

All mutation endpoints below (except Upload) are blocked (`403`) in **both** Read-Only and Upload-Only modes.

#### `POST /api/fs/save-text` *(alias: `POST /api/save-text`)*
Saves UTF-8 text to an existing/new file, evicts its thumbnail cache entry, and triggers MediaScanner.
- **Body**: `{ "path": "/notes/todo.txt", "content": "..." }`

#### `POST /api/fs/mkdir` *(alias: `POST /api/mkdir`)*
Creates a new folder inside `parentDir`.
- **Body**: `{ "parentDir": "/", "name": "NewFolder" }`

#### `POST /api/fs/rename-item` *(alias: `POST /api/rename-item`)*
Renames a single file or folder. Rejects overwriting a different existing file/folder.
- **Body**: `{ "path": "/old.txt", "newName": "new.txt" }`

#### `POST /api/fs/rename` *(aliases: `/api/rename`, `/api/move`, `/api/fs/move`)*
Moves one or more items to `destinationDir` with automatic conflict renaming (`name (1).ext`). Skips items already in `destinationDir`.
- **Body**: `{ "sources": ["/a.jpg"], "destinationDir": "/Pictures" }`

#### `POST /api/fs/copy` *(alias: `POST /api/copy`)*
Copies one or more items to `destinationDir` without overwriting (`name (1).ext`).
- **Body**: `{ "sources": ["/a.jpg"], "destinationDir": "/Backup" }`

#### `DELETE | POST | GET /api/fs/delete` *(aliases: `/api/delete`, `/api/files`)*
Deletes one or more files/directories, evicts associated thumbnail cache entries, and refreshes MediaStore.
- **Body** (or query param): `{ "paths": ["/temp/a.txt"] }`

#### `POST /api/fs/upload` *(alias: `POST /api/upload`)*
Streams `multipart/form-data` uploads directly to disk with `64 KB` buffering, max file size enforcement, duplicate auto-rename (`name (1).ext`), and automatic MediaScanner indexing.
- Blocked (`403`) in **Read-Only** mode.
- In **Upload-Only** mode, destination is always forced to `/` regardless of query or form parameters.
- **Query Params (optional)**: `destinationDir` or `path` (default `/`).
- **Form Fields**: `destinationDir` (optional), `file` (one or more file parts).

---

## `curl` Examples

```bash
# 1. Authenticate and save session cookie
curl -c cookies.txt -X POST http://192.168.1.42:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"pin":"1234"}'

# 2. List root directory using session cookie
curl -b cookies.txt "http://192.168.1.42:8080/api/fs/list?path=/"

# 3. Upload a file to /Download
curl -b cookies.txt -X POST "http://192.168.1.42:8080/api/fs/upload?destinationDir=/Download" \
  -F "file=@report.pdf"

# 4. Send text to the Android shared clipboard
curl -b cookies.txt -X POST http://192.168.1.42:8080/api/clipboard \
  -H "Content-Type: application/json" \
  -d '{"text":"https://example.com"}'

# 5. Sign out and revoke session
curl -b cookies.txt -X POST http://192.168.1.42:8080/api/auth/logout
```
