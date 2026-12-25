# Contributing to X-Server Pro

Thank you for contributing to **X-Server Pro**. Contributions that improve reliability, security, offline usability, accessibility, and documentation are welcome.

---

## Development Setup

### Prerequisites
- **JDK 17+** (Gradle / AGP `9.1.1`)
- **Android SDK** (`compileSdk 36`, `minSdk 24`)
- **Node.js 20+** *(optional, for checking embedded web JavaScript syntax)*

### Fresh Clone Keystore Setup
Because `debug.keystore` is excluded from Git, generate a local debug keystore once before your first build:

```bash
keytool -genkeypair -v \
  -keystore debug.keystore \
  -storepass android \
  -alias androiddebugkey \
  -keypass android \
  -keyalg RSA \
  -keysize 2048 \
  -validity 10000 \
  -dname "CN=Android Debug,O=Android,C=US"
```

### Build & Verify Commands
```bash
# Check embedded web explorer JavaScript syntax
node -c app/src/main/assets/web/app.js

# Assemble debug APK
./gradlew assembleDebug
```

---

## Guidelines

1. **Keep the Web Explorer 100% Offline**
   - Do **not** add external CDN links (Google Fonts, external icon packs, external JS libraries) to `app/src/main/assets/web/`.
   - Use the inline SVG sprite sheet in `index.html` and CSS custom properties in `style.css`.
2. **Preserve Security Guarantees**
   - Never pass PINs in URL query strings (`?pin=` / `&pin=`) or store raw PINs in `sessionStorage` / `localStorage`.
   - Enforce Read-Only and Upload-Only checks server-side in `HttpServerEngine.kt`, not just in the UI.
   - Use `FileManagerEngine.resolveFile(...)` for all filesystem path resolution.
3. **Android UI & Localization**
   - Follow Material Design 3 with calm, flat, native styling and `48.dp` minimum touch targets.
   - Keep English (`en`) and Bengali (`bn`) text aligned in `UiStrings.kt` and `app.js`.
4. **No Secrets or Keys in Commits**
   - Never commit `.env`, `local.properties`, `*.jks`, `*.keystore`, `debug.keystore.base64`, or `google-services.json`.
5. **Update Docs When Behavior Changes**
   - Update `docs/API.md`, `docs/ARCHITECTURE.md`, `docs/SECURITY.md`, or `CHANGELOG.md` whenever endpoints, settings, or security rules change.

---

## Pull Request Process

1. Fork the repository and create a feature branch from `main` (e.g. `feat/short-name` or `fix/short-name`).
2. Keep changes focused and modular.
3. Run `node -c app/src/main/assets/web/app.js` and `./gradlew assembleDebug`.
4. Open a Pull Request using the repository template, describing what changed, why, and how you tested it.
