## Summary
<!-- Briefly describe what this PR changes and why. -->

## Type of Change
- [ ] Bug fix
- [ ] New feature
- [ ] Security hardening
- [ ] Performance / UI improvement
- [ ] Documentation / CI

## Checklist
- [ ] `node -c app/src/main/assets/web/app.js` passes (if web assets changed)
- [ ] `./gradlew assembleDebug` succeeds without errors
- [ ] Embedded web explorer stays 100% offline (no external CDN links)
- [ ] Security checks enforced server-side (no `?pin=` URL params or `sessionStorage` PINs)
- [ ] No secrets, `.env`, keystores, or `google-services.json` committed
- [ ] Documentation updated (`README.md`, `docs/`, `CHANGELOG.md`) if behavior changed
