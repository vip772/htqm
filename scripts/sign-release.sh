#!/usr/bin/env bash
# Local only. Do not run on an untrusted checkout or in CI. No secret appears in the APK project.
umask 077
: "${ANDROID_HOME:?Set ANDROID_HOME}"
: "${HTQM_KEYSTORE:?Set the absolute path to a private PKCS12 keystore}"
: "${HTQM_PASSFILE:?Set the absolute path to its private password file}"
base=$(cd "$(dirname "$0")/.." && pwd) || exit 1
tools="$ANDROID_HOME/build-tools/36.0.0"
unsigned="$base/app/build/outputs/apk/release/app-release-unsigned.apk"
dest="${1:?Specify a new APK path outside the repository}"
for file in "$HTQM_KEYSTORE" "$HTQM_PASSFILE" "$dest"; do
    location=$(realpath -m "$file") || exit 1
    case "$location" in "$base"/*) echo 'Refusing key or output inside source tree' >&2; exit 1 ;; esac
done
if [[ -e $dest || -L $dest ]]; then echo 'Output already exists' >&2; exit 1; fi
if [[ ! -r $unsigned || ! -r $HTQM_KEYSTORE || ! -r $HTQM_PASSFILE ]]; then echo 'Missing input' >&2; exit 1; fi
work=$(mktemp -d) || exit 1
trap 'rm -rf -- "$work"' EXIT
align="${ZIPALIGN:-$tools/zipalign}"
"$align" -P 16 4 "$unsigned" "$work/aligned.apk" || exit 1
"$tools/apksigner" sign --ks "$HTQM_KEYSTORE" --ks-key-alias htqm-release \
    --ks-pass "file:$HTQM_PASSFILE" --v2-signing-enabled true --v3-signing-enabled true \
    --v4-signing-enabled false --out "$work/release.apk" "$work/aligned.apk" || exit 1
"$tools/apksigner" verify --verbose "$work/release.apk" || exit 1
"$align" -c -P 16 4 "$work/release.apk" || exit 1
cp -n -- "$work/release.apk" "$dest" && cmp -s "$work/release.apk" "$dest" || exit 1
printf 'Verified: %s\n' "$dest"
