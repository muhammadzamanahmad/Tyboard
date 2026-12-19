# Tyboard 2.0 security audit

Scope: the whole repository at the v2.0.0 commit (manifest, Kotlin sources, store/pack validation, build scripts, GitHub Actions).
Method: manual code review plus the automated checks in CI (unit tests, Android lint, APK signature and package verification).
Not done: no external penetration test, no dynamic analysis on a physical device, no automated dependency-CVE scanner was run (see "Open items").

## Summary

| # | Severity | Finding | Status |
|---|---|---|---|
| 1 | High | Release APK could be signed with the public debug key | Fixed |
| 2 | High | CI actions referenced by mutable tags; workflow had repo-wide write permission | Fixed |
| 3 | Medium | Network helpers accepted any URL scheme and unbounded responses | Fixed |
| 4 | Medium | Giphy / LibreTranslate API keys stored in plain SharedPreferences | Fixed |
| 5 | Medium | No explicit cleartext-traffic ban | Fixed |
| 6 | Low | Cloud backup / device transfer not explicitly excluded | Fixed |
| 7 | Low | Dependencies are not auto-scanned | Open (documented) |
| 8 | Info | Keystore-backed storage falls back to memory if the Keystore fails | By design |

## Details

**1. Release signing (High).** `app/build.gradle.kts` fell back to the debug signing config when no keystore was supplied. A release signed with the well-known debug key can be impersonated by anyone. *Fix:* the fallback is removed. Without the signing secrets Gradle produces an unsigned release and CI publishes no production APK. CI additionally refuses to ship a release whose certificate is `CN=Android Debug`. Files: `app/build.gradle.kts`, `.github/workflows/build.yml`, `docs/SIGNING.md`.

**2. CI supply chain (High).** Actions were referenced as `@v4`/`@v2` (tags can be moved) and the token had `contents: write` for every step. *Fix:* every third-party action is pinned to a full commit SHA; the workflow default is `contents: read`; only the separate `release` job has `contents: write`, and it runs no third-party code except pinned `download-artifact`. The release is created with the preinstalled `gh` CLI, removing a third-party release action. Signing secrets are passed to one step only, via `env`, are never echoed, the decoded keystore is written to `RUNNER_TEMP` with mode 600 and deleted, and the signing step's log output is filtered. `persist-credentials: false` on checkout. File: `.github/workflows/build.yml`.

**3. Network helpers (Medium).** `Http` opened any `URL`. *Fix:* `Http.open()` rejects non-HTTPS URLs and disables redirect following (so an https to http downgrade cannot occur); every response is capped at 6 MB. Theme/layout pack validation already required https image URLs, a 3 MB image cap, an id regex and row-shape limits (`store/PackStore.kt`); that is unchanged. Files: `net/Net.kt`.

**4. API keys (Medium).** Keys were stored in the default preferences file. *Fix:* secret settings now go to `EncryptedSharedPreferences` (AES-256-GCM, Android Keystore master key); existing plain keys are migrated once and removed. Reset-all clears them. No keys are bundled in source. Files: `data/Settings.kt`.

**5. Cleartext traffic (Medium).** *Fix:* `android:usesCleartextTraffic="false"` plus `res/xml/network_security_config.xml` (`cleartextTrafficPermitted=false`, system trust anchors only).

**6. Backup (Low).** `allowBackup` was already false; `dataExtractionRules` now also excludes everything from cloud backup and device transfer (Android 12+).

**7. Dependencies (Low, open).** Versions: core-ktx 1.15.0, appcompat 1.7.0, material 1.12.0, recyclerview 1.3.2, preference-ktx 1.2.1, security-crypto 1.0.0 (stable, final release of that line). No known critical advisory was identified by manual review, but no scanner ran. Recommendation: enable GitHub Dependabot and dependency review.

**8. Keystore fallback (Info).** If the Android Keystore cannot be initialised, private data (user dictionary, clipboard history, API keys) is held in memory only and never written unencrypted.

## Reviewed with no change needed

- **Permissions:** `INTERNET` (opt-in GIF search / translation only), `RECORD_AUDIO` (requested on first mic tap), `VIBRATE`. No storage, contacts, location or accessibility permission.
- **Exported components:** `MainActivity` (launcher) and `TyboardService` (protected by `BIND_INPUT_METHOD`, so only the system can bind) are exported. `PermissionActivity` and the `FileProvider` are not exported.
- **Passwords and private fields:** the engine, learning and clipboard capture are disabled for password, email, URL and visible-password fields and in incognito mode (logic reviewed; clipboard sensitivity filtering has unit tests in `EngineTest`; the IME field-type wiring is not covered by automated tests).
- **Clipboard:** history is encrypted at rest; entries that look like passwords, card numbers or one-time codes are filtered; history can be cleared.
- **Keystrokes:** typed text is never logged, stored outside the encrypted dictionary, or transmitted. Online features send only the text the user explicitly submits (GIF query, translation text) over HTTPS, and only after opt-in.
- **Downloaded packs:** JSON only, size-limited, strict id/field validation, https image URLs, no code execution.

## Open items

- Real-device testing of microphone, translation and IME behaviour in third-party apps could not be performed in the automated build environment and must be done by a person.
- Add Dependabot / a CVE scanner.
- Release signing requires the owner to create a key and add GitHub Secrets (docs/SIGNING.md).
