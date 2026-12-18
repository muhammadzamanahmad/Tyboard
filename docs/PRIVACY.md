# Tyboard privacy

- **No keystroke logging, no analytics, no ads, no accounts.**
- Password, visible-password and other secure fields: suggestions, learning and clipboard capture are disabled.
- Personal dictionary, text shortcuts and clipboard history are stored only on your device, encrypted via Android Keystore-backed EncryptedSharedPreferences. Settings are stored in the app's private storage.
- Clipboard capture skips content that looks like passwords, card numbers (Luhn-valid) or one-time codes, and content flagged sensitive by Android.
- Incognito mode stops learning and clipboard capture.
- **Network use (opt-in only):** Translation sends only the text being translated to MyMemory or your configured LibreTranslate server. GIF search sends your search words to Giphy using your API key. Both are off by default.
- **Voice:** uses Android's speech recognizer; the system service may send audio to Google. Tyboard never stores audio.
- Erase everything from Settings → Privacy.
