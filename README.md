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

## What's new in 2.0.0
- **Typing engine rebuilt:** ~133k-word English dictionary (SymSpell/Google Books n-grams, see [NOTICE.md](NOTICE.md)), keyboard-proximity and frequency ranking, conservative autocorrect (known words are never replaced, short words and names protected, ambiguous typos left alone), contraction/`I` fixes, trigram + bigram next-word prediction, local learning (accepted corrections, restored words, personal dictionary). Fully offline.
- **Suggestion bar:** always three items, your typed word first so you can keep it, one-tap restore after an autocorrect (or Backspace), emoji suggestions, independent switches for suggestions / autocorrect / next-word.
- **Security:** HTTPS-only networking with size limits, API keys in encrypted storage, backup exclusions, pinned least-privilege CI. See [docs/SECURITY_AUDIT.md](docs/SECURITY_AUDIT.md).
- **Releases:** debug APK + signed production APK (only when you add your own signing key as GitHub Secrets, see [docs/SIGNING.md](docs/SIGNING.md)), SHA-256 checksums, APK verification and test reports attached to each release.
- **Honest limits:** Spanish and German dictionaries are still small, so autocorrect is off for them. Microphone, translation and IME behaviour in other apps need on-device testing; CI runs JVM unit tests and lint only.

## 1.1.0
- **Voice typing:** reworked permission flow (falls back to Android's app-settings page if the system prompt is blocked), listening / processing / error states, offline-to-online fallback, clearer error messages.
- **Translation:** in-panel "Turn on" consent (no detour into settings), language-code fixes, entity decoding, and specific errors for no internet, timeouts and quota limits.
- **Clipboard:** copy, pin, edit, delete, "Save current clipboard", and an honest note that Android only lets the active keyboard see copies made while it is active.
- **Emoji:** skin-tone selector, frequently used tab, emoji suggestions in the suggestion bar, plus the existing categories, search, recents and favourites.
- **Layouts:** dedicated numeric keypad (also opens automatically in number/phone fields), French AZERTY and Colemak, more via the store.
- **Theme & layout store:** download, preview, install, apply and uninstall theme and layout packs; favourites and recents. Packs are data-only JSON, see [store/README.md](store/README.md).
- Material-style vector toolbar icons, "Reset all settings".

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
- English, Spanish and German have word lists; French AZERTY and store layouts type fine but have no suggestions unless a layout pack names an existing dictionary.
- Skin tones apply only to emoji your device's font supports; there are no gender/other variation pickers.
- Android doesn't let any keyboard read clipboard items copied before it became active.

## License
MIT — see [LICENSE](LICENSE).
