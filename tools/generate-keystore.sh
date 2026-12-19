#!/usr/bin/env bash
# Creates a permanent release keystore for Tyboard. Run on YOUR machine; never commit the output.
set -euo pipefail
OUT="${1:-tyboard-release.jks}"
ALIAS="${TYBOARD_KEY_ALIAS:-tyboard}"
[ -e "$OUT" ] && { echo "$OUT already exists, refusing to overwrite"; exit 1; }
read -r -s -p "Choose a keystore password (min 8 chars): " PASS; echo
keytool -genkeypair -v -keystore "$OUT" -alias "$ALIAS" -keyalg RSA -keysize 4096 -validity 36500 \
  -storepass "$PASS" -keypass "$PASS" -dname "CN=Tyboard, O=Tynote"
echo
echo "Created $OUT. Add these GitHub Actions secrets:"
echo "  TYBOARD_KEYSTORE_BASE64   = $(base64 -w0 "$OUT" | cut -c1-12)... (run: base64 -w0 $OUT)"
echo "  TYBOARD_KEYSTORE_PASSWORD = the password you just typed"
echo "  TYBOARD_KEY_ALIAS         = $ALIAS"
echo "  TYBOARD_KEY_PASSWORD      = the same password"
echo "BACK UP $OUT AND THE PASSWORD. Losing them means you can never ship an update."
