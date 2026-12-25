# Release Guide

This guide explains how to publish a signed **X-Server Pro** release (`APK`, `AAB`, and `SHA256SUMS.txt`) automatically using GitHub Actions (`.github/workflows/release.yml`).

---

## One-Time Setup

### 1. Create a Release Upload Keystore
`app/build.gradle.kts` expects the release signing key alias to be **`upload`**.

#### Option A: Generate via GitHub Actions *(Private repo only)*
1. Go to **Actions → Generate Upload Keystore → Run workflow** (`.github/workflows/generate-keystore.yml`).
2. Enter your `store_password` (min 6 chars; optional `key_password`, certificate fields, and validity).
3. Download the `upload-keystore-DELETE-AFTER-USE` artifact immediately (contains `my-upload-key.jks` and `KEYSTORE_BASE64.txt`).
4. Save the secrets in Step 3 below, keep an offline backup of `my-upload-key.jks`, and **delete the workflow run immediately**.

> **Security Warning:** On **public** repositories, GitHub Actions artifacts are readable by anyone. Use Option B locally if your repository is public.

#### Option B: Generate Locally (Recommended for public repos)
```bash
keytool -genkeypair -v \
  -keystore my-upload-key.jks \
  -alias upload \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000
```

> **Important:** Never commit `my-upload-key.jks` or passwords to Git (already blocked by `.gitignore`). Losing this keystore prevents updating the app under the same signature.

### 2. Encode the Keystore as Base64

- **Linux / macOS:**
  ```bash
  base64 -w 0 my-upload-key.jks > keystore.b64   # Linux
  base64 -i my-upload-key.jks | tr -d '\n' > keystore.b64   # macOS
  ```
- **Windows (PowerShell):**
  ```powershell
  [Convert]::ToBase64String([IO.File]::ReadAllBytes("my-upload-key.jks")) | Set-Content keystore.b64
  ```

### 3. Add GitHub Actions Secrets
Go to **GitHub Repository → Settings → Secrets and variables → Actions → New repository secret** and add:

| Secret Name | Value |
| :--- | :--- |
| `KEYSTORE_BASE64` | Full single-line Base64 contents of `my-upload-key.jks` |
| `STORE_PASSWORD` | Keystore password chosen in Step 1 |
| `KEY_PASSWORD` | Key password for alias `upload` |

Delete the temporary `keystore.b64` file after adding the secret.

---

## Publishing a New Version

1. **Bump Version Numbers** in `app/build.gradle.kts`:
   - Increment `versionCode` (integer, e.g. `1` → `2`)
   - Update `versionName` (e.g. `"1.0"` → `"1.1.0"`)
2. **Update `CHANGELOG.md`** with the release notes for the new version.
3. **Commit and push** your changes to `main`.
4. **Create and push a version tag** matching `v*.*.*` or `V*.*.*` (optional suffixes like `-B1` also supported):
   ```bash
   git tag -a V1.0.0 -m "Release V1.0.0"
   git push origin V1.0.0
   ```
5. GitHub Actions automatically:
   - Validates the embedded web explorer (`node -c`, offline & cookie-auth checks)
   - Decodes the signing keystore into a temporary runner directory (removed in `if: always()`)
   - Builds signed **Release APK** (`assembleRelease`) and **Release AAB** (`bundleRelease`)
   - Generates `SHA256SUMS.txt`
   - Publishes a **GitHub Release** with all three files and auto-generated release notes

You can also trigger a release manually from **Actions → Release → Run workflow** (with optional pre-release flag).

---

## Distributing the Artifacts

- **`X-Server-Pro-vX.Y.Z.apk`**: Direct sideload install on Android devices.
- **`X-Server-Pro-vX.Y.Z.aab`**: Upload to **Google Play Console** (`com.tufaful.xserverpro`).
- **`SHA256SUMS.txt`**: Lets users verify file integrity with `sha256sum -c SHA256SUMS.txt`.

---

## Local Signed Release Build (Optional)

```bash
export KEYSTORE_PATH="$PWD/my-upload-key.jks"
export STORE_PASSWORD="your-store-password"
export KEY_PASSWORD="your-key-password"
./gradlew assembleRelease bundleRelease
```

Outputs are written to:
- `app/build/outputs/apk/release/app-release.apk`
- `app/build/outputs/bundle/release/app-release.aab`
