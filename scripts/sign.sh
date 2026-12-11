#!/usr/bin/env bash
# Re-sign a release APK with Navi's own release key (APK Signature Scheme v3 with key rotation).
#   scripts/sign.sh <in.apk> <out.apk>
# Key: NAVI_KEYSTORE (+ NAVI_KEYSTORE_PASS, NAVI_KEY_ALIAS) or ~/.config/navi/release-signing.properties.
# signing/lineage.bin proves the rotation from the old debug key to the release key (made once with
# `apksigner rotate`), so builds signed with the release key install over the debug-signed ones without
# losing the box's settings. minSdk 29: v3 only (Android 9 and newer read it), the old key is not needed any more. A fork with its own key sets
# NAVI_LINEAGE= (empty): the lineage belongs to this project's keys.
set -euo pipefail
cd "$(dirname "$0")/.."
in="$1"; out="$2"
. scripts/env.sh
apksigner="$(ls -d "$ANDROID_HOME"/build-tools/*/ | sort -V | tail -1)apksigner"
props="$HOME/.config/navi/release-signing.properties"
if [ -z "${NAVI_KEYSTORE:-}" ] && [ -f "$props" ]; then
  NAVI_KEYSTORE="$(sed -n 's/^storeFile=//p' "$props")"
  NAVI_KEY_ALIAS="$(sed -n 's/^keyAlias=//p' "$props")"
  NAVI_KEYSTORE_PASS="$(sed -n 's/^storePassword=//p' "$props")"
fi
if [ -z "${NAVI_KEYSTORE:-}" ]; then
  echo "sign.sh: no release key (NAVI_KEYSTORE or $props); keeping the debug signature" >&2
  cp "$in" "$out"; exit 0
fi
export NAVI_KEYSTORE_PASS
lineage=(--lineage "${NAVI_LINEAGE-signing/lineage.bin}" --rotation-min-sdk-version 28)
[ -n "${NAVI_LINEAGE-signing/lineage.bin}" ] || lineage=()
"$apksigner" sign --ks "$NAVI_KEYSTORE" --ks-key-alias "${NAVI_KEY_ALIAS:-navi}" --ks-pass env:NAVI_KEYSTORE_PASS \
  ${lineage[@]+"${lineage[@]}"} \
  --v1-signing-enabled false --v2-signing-enabled false --v3-signing-enabled true \
  --out "$out" "$in"
"$apksigner" verify --min-sdk-version 29 "$out"
