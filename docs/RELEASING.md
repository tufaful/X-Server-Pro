# Release Guide

This document describes the end-to-end process for signing, building, and publishing **X-Server Pro** releases (`APK`, `AAB`, and `SHA256SUMS.txt`) via GitHub Actions (`.github/workflows/release.yml`).

---

## Prerequisites & Signing Setup (One-Time)

`app/build.gradle.kts` reads release signing credentials from environment variables (`KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`) and expects the signing key alias **`upload`**.

### 1. Generate a Release Upload Keystore

**Option A — Locally via `keytool` (Recommended):**
Run `keytool` on your local machine and store an encrypted offline backup of `my-upload-key.jks`:

```bash
keytool -genkeypair -v \
  -keystore my-upload-key.jks \
  -alias upload \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000
```

**Option B — Via GitHub Actions (`Generate Upload Keystore`):**
If you do not have `keytool` installed locally, run **Actions → Generate Upload Keystore → Run workflow** (`.github/workflows/generate-keystore.yml`). Leave `key_password` blank to reuse `store_password` (avoids password mismatch errors). Download the `upload-keystore-bundle` artifact (auto-expires after 1 day), copy the contents of `KEYSTORE_BASE64.txt`, and store `my-upload-key.jks` safely offline.

> **Important:** Never commit `my-upload-key.jks`, `.b64` exports, `KEYSTORE_BASE64.txt`, or passwords to Git (blocked by `.gitignore`). Losing this keystore prevents publishing signed updates for existing installs.

### 2. Encode the Keystore as Single-Line Base64

- **Linux:**
  ```bash
  base64 -w 0 my-upload-key.jks > keystore.b64
  ```
- **macOS:**
  ```bash
  base64 -i my-upload-key.jks | tr -d '\n' > keystore.b64
  ```
- **Windows (PowerShell):**
  ```powershell
  [Convert]::ToBase64String([IO.File]::ReadAllBytes("my-upload-key.jks")) | Set-Content keystore.b64
  ```

### 3. Configure GitHub Actions Secrets
In **GitHub → Settings → Secrets and variables → Actions → New repository secret**, add:

| Secret Name | Value |
| :--- | :--- |
| `KEYSTORE_BASE64` | Single-line Base64 contents from `keystore.b64` |
| `STORE_PASSWORD` | Keystore password chosen in Step 1 |
| `KEY_PASSWORD` | Key password for alias `upload` |

Delete the temporary `keystore.b64` file once the secret is saved.

---

## Publishing a Release

1. **Bump Version Numbers** in `app/build.gradle.kts`:
   - Increment `versionCode` (e.g. `1` → `2`)
   - Update `versionName` (e.g. `"1.0"` → `"1.1.0"`)
2. **Update `CHANGELOG.md`** with user-facing highlights for the release.
3. **Commit and push** to the default branch.
4. **Tag and push** using either `v*.*.*` or `V*.*.*` (optional suffixes such as `-B1` or `-beta.1` are supported):
   ```bash
   git tag -a V1.0.0 -m "Release V1.0.0"
   git push origin V1.0.0
   ```
5. **Automated Pipeline Execution**:
   - Validates embedded web explorer syntax (`node -c`), offline asset guarantees, and cookie-only auth
   - Decodes the upload keystore into temporary runner storage (purged in `if: always()`)
   - Runs a fast pre-flight `keytool` check verifying alias `upload`, `STORE_PASSWORD`, and `KEY_PASSWORD`
   - Builds R8-minified, resource-shrunk signed **APK** (`assembleRelease`) and **App Bundle** (`bundleRelease`) with `--no-configuration-cache`
   - Computes `SHA256SUMS.txt`
   - Publishes a **GitHub Release** with all artifacts and generated release notes

You can also trigger a release manually from **Actions → Release → Run workflow** (including an optional **Pre-release** toggle).

---

## Release Artifacts

| Artifact | Purpose |
| :--- | :--- |
| `X-Server-Pro-<tag>.apk` | Direct sideload installation on Android devices |
| `X-Server-Pro-<tag>.aab` | Google Play Console upload (`com.tufaful.xserverpro`) |
| `SHA256SUMS.txt` | Checksum verification (`sha256sum -c SHA256SUMS.txt`) |

---

## Local Signed Release Build (Optional)

```bash
export KEYSTORE_PATH="$PWD/my-upload-key.jks"
export STORE_PASSWORD="your-store-password"
export KEY_PASSWORD="your-key-password"
./gradlew assembleRelease bundleRelease
```

Generated binaries are placed at:
- `app/build/outputs/apk/release/app-release.apk`
- `app/build/outputs/bundle/release/app-release.aab`
