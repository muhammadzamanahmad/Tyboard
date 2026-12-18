# Tyboard

A private, customizable Android keyboard (input method) by **Tynote**. Original design, no third-party keyboard code or branding.

> **Status honesty:** the code is built and unit-tested by GitHub Actions. It has not been exercised on a physical device by the author, so expect rough edges. Please open issues.

## Features
- **Typing:** QWERTY (English, Spanish, German layouts), optional number row, shift / caps lock, backspace repeat, enter, space, long-press alternates, symbols pages, auto-capitalization, double-space period, auto-correct, word suggestions, next-word prediction, swipe typing, space-bar cursor drag.
- **Voice:** mic button with live partial results, mic permission flow, language selection, optional on-device preference.
- **Emoji:** categories, search, recents, favorites. **GIFs/stickers:** Giphy search + built-in sticker packs sent to apps that accept images.
- **Clipboard:** history, pin, copy/paste/edit/delete, clear; passwords, card numbers and OTPs are skipped; encrypted at rest.
- **Translation:** translate text or translate while typing (MyMemory or your own LibreTranslate), opt-in.
- **Customization:** 10 themes, light/dark/system, custom colours, custom background image, key style / corners / borders / opacity / fonts / text size, key sounds + volume, haptics, height, one-handed and floating-style modes, customizable toolbar.
- **Advanced:** searchable settings, personal dictionary, text shortcuts, incognito mode, recently used features, privacy controls (erase data).

## Install
1. Download `Tyboard-release.apk` (or `Tyboard-debug.apk`) from the [Releases](../../releases) page.
2. Open it on your phone and allow "install unknown apps" for your browser/files app when asked.
3. Open **Tyboard** → tap **Enable Tyboard** → switch it on in Android's keyboard list.
4. Tap **Switch to Tyboard** and choose it. Done.

Requires Android 7.0 (API 24) or newer.

## Build
```
./gradlew testDebugUnitTest assembleDebug assembleRelease
```
Needs JDK 17 and the Android SDK (platform 35). APKs land in `app/build/outputs/apk/`. The release APK is signed with the debug key unless you set `TYBOARD_KEYSTORE_FILE`, `TYBOARD_KEYSTORE_PASSWORD`, `TYBOARD_KEY_ALIAS`, `TYBOARD_KEY_PASSWORD`. For distribution (e.g. Play Store) use your own keystore. CI (`.github/workflows/build.yml`) builds on every push and attaches APKs to GitHub Releases for `v*` tags.

## Privacy
See [docs/PRIVACY.md](docs/PRIVACY.md). Summary: no analytics, no keystroke logging, nothing sent anywhere unless you enable Translation or GIF search; secure/password fields disable learning, suggestions and clipboard capture.

## Permissions
`RECORD_AUDIO` (voice, asked at use), `INTERNET` (opt-in translation/GIF only), `VIBRATE`.

## Online services: cost and limits
| Feature | Service | Cost | Limits |
|---|---|---|---|
| Translation | MyMemory | Free, no key | Daily character quota per IP |
| Translation | LibreTranslate | Free to self-host; hosted plans paid | Depends on your server |
| GIFs | Giphy | Free API key (developers.giphy.com) | Rate limits on beta keys; production key needs Giphy approval |
| Voice | Android SpeechRecognizer | Free | May use Google servers unless offline pack installed |

## Known limitations
- Android keyboards cannot truly float over other apps; "floating" is a narrower, draggable keyboard.
- Prediction/swipe use a compact built-in word list (no trained neural model), so accuracy is below Gboard.
- Undo is only available where the host app supports it.
- Only English, Spanish and German layouts/dictionaries ship; the layout system is built to add more.

## License
MIT — see [LICENSE](LICENSE).
