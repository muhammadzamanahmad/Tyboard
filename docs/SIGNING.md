# Release signing

Production APKs are signed with **your own permanent key**. The key is never committed; CI reads it from GitHub Secrets.
If the secrets are missing, CI builds no production APK (and never signs a release with the debug key).

## One-time setup

1. On your own computer (JDK required), run `tools/generate-keystore.sh`. It creates `tyboard-release.jks` and prints the values you need.
2. **Back up the keystore and passwords somewhere safe.** If you lose the key you can never publish an update that installs over the old one.
3. In GitHub: Settings, Secrets and variables, Actions, add:
   - `TYBOARD_KEYSTORE_BASE64`: output of `base64 -w0 tyboard-release.jks`
   - `TYBOARD_KEYSTORE_PASSWORD`
   - `TYBOARD_KEY_ALIAS` (default `tyboard`)
   - `TYBOARD_KEY_PASSWORD`
4. Re-run the "Build Tyboard" workflow. The release will then include `Tyboard-release.apk`.

Never commit `*.jks` / `*.keystore` (they are in `.gitignore`).

## Local signed build

    TYBOARD_KEYSTORE_FILE=/path/tyboard-release.jks TYBOARD_KEYSTORE_PASSWORD=... \
    TYBOARD_KEY_ALIAS=tyboard TYBOARD_KEY_PASSWORD=... ./gradlew assembleRelease

## Verifying an APK

    apksigner verify --print-certs Tyboard-release.apk
    sha256sum -c SHA256SUMS.txt
