# Security & Privacy Guide

This document summarizes the security controls built into **X-Server Pro**, its threat model, and known limitations.

---

## Built-In Security Controls

### 1. Authentication & Session Management
- **Session Cookies (`wfs_session`)**: Browser logins use `Set-Cookie: wfs_session=<hex>; Path=/; HttpOnly; SameSite=Strict; Max-Age=43200`.
  - `HttpOnly` prevents client-side JavaScript access to session tokens.
  - `SameSite=Strict` mitigates cross-site request forgery (CSRF).
  - Tokens are generated using `java.security.SecureRandom` (`24` random bytes, hex-encoded) with a 12-hour sliding TTL.
- **No PINs in Browser URLs**: The web explorer does not store PINs in `sessionStorage` or append `?pin=` query parameters to image, video, download, ZIP, or iframe URLs—preventing PIN exposure in browser history, bookmarks, or referrer headers.
- **Constant-Time Verification**: `constantTimeEquals` compares incoming PINs against the configured PIN to reduce timing side-channel risk.
- **Session Revocation**:
  - `POST /api/auth/logout` deletes the caller's token and clears the cookie.
  - Changing `pinCode` or toggling `requirePin` while the server is running immediately calls `clearAllSessions()`, forcing re-authentication.

### 2. Brute-Force Lockout Protection
- Failed login attempts to `POST /api/auth/login` are tracked per client IP address.
- After **`5` consecutive failures**, the IP is locked out for **`30` seconds** and receives **`HTTP 429 Too Many Requests`** with a `Retry-After` header.
- The web login modal displays a live countdown timer and disables submission during lockout.

### 3. Storage Confinement & Input Hardening
- **Path Traversal Prevention**: `FileManagerEngine.resolveFile(rawPath)` resolves `canonicalFile.canonicalPath` and verifies the target equals `rootDir` or begins with `rootDir + File.separator`. Requests attempting `../` escapes are rejected.
- **Non-Destructive Conflict Handling**: Uploads, copy, and move operations call `getUniqueFile(...)` (`name (1).ext`) rather than silently overwriting existing files. Single-item renames refuse to overwrite a different existing file.
- **Hidden File Filtering**: Dot-prefixed files and folders are excluded unless **Show Hidden Files** is explicitly enabled.
- **Upload & Clipboard Limits**:
  - `MultipartStreamParser` enforces the configured `maxUploadBytes` limit while streaming to disk.
  - Shared clipboard text is capped at `100,000` characters.
- **MIME Sniffing Protection**: Responses include `X-Content-Type-Options: nosniff`.

### 4. Access Mode Isolation
- **Read-Only Mode**: Rejects all write/mutation endpoints and clipboard `POST` with `HTTP 403`.
- **Upload-Only (Dropbox) Mode**: Enforces write-only drop behavior server-side—not just in the UI:
  - Omits `rootPath`, `storage`, and `interfaces` from `GET /api/system/info`.
  - Rejects directory listing, thumbnails, downloads, ZIP streaming, text read/write, mkdir, delete, rename, move, copy, and clipboard `GET` with `HTTP 403`.
  - Forces all uploads into the root directory (`/`) regardless of client-supplied `destinationDir`.

---

## Known Limitations (Honest Scope)

- **Plain HTTP (No Built-In TLS/HTTPS)**: X-Server Pro intentionally does not bundle a fake or self-signed SSL UI stub. Local traffic over `http://` is unencrypted on the wire.
- **In-Memory Session & Lockout State**: Active sessions, brute-force counters, access logs (ring buffer of 200 entries), and shared clipboard text live in memory and clear when the server stops.
- **CORS Header**: `Access-Control-Allow-Origin: *` is set on API/thumbnail responses to support LAN tooling; do not rely on CORS as an access-control boundary—enable PIN protection when on shared networks.
- **Static Server Default PIN**: The default placeholder PIN value is `"1234"` before customization; always set a strong PIN before enabling **Require PIN** on a shared network.

---

## Recommended Usage Guidelines

1. **Use Trusted Networks Only**: Prefer home Wi-Fi, your own phone hotspot, or an encrypted mesh VPN (e.g., Tailscale/WireGuard) when transferring sensitive files.
2. **Enable PIN Protection on Shared Wi-Fi**: Set a non-default PIN in Settings when using campus, office, or public networks.
3. **Prefer Least-Privilege Modes**:
   - Use **Read-Only** when sharing media/documents for viewing only.
   - Use **Upload-Only (Dropbox)** when collecting files from others without exposing existing device storage.
4. **Set an Idle Auto-Stop Timer**: Configure `idleTimeoutMinutes` so the server does not remain running unattended.
5. **Use Quick Settings / Stop Action**: Shut down the server immediately after transfers complete.
