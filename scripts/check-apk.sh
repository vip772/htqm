#!/usr/bin/env bash
apk="${1:?Specify a release APK}"
tool="${AAPT2:-${ANDROID_HOME:?Set ANDROID_HOME}/build-tools/36.0.0/aapt2}"
badge=$("$tool" dump badging "$apk") || exit 1
perms=$("$tool" dump permissions "$apk") || exit 1
grep -Fq "package: name='com.hongtai.qimao'" <<<"$badge" || exit 1
grep -Fq "application-label:'宏泰汽贸'" <<<"$badge" || exit 1
grep -Fq "launchable-activity: name='com.hongtai.qimao.MainActivity'" <<<"$badge" || exit 1
if grep -q 'application-debuggable' <<<"$badge"; then echo 'Debug APK' >&2; exit 1; fi
if grep -Eq 'android.permission.(INTERNET|READ_CONTACTS|WRITE_CONTACTS|READ_CALL_LOG|WRITE_CALL_LOG|CALL_PHONE|READ_SMS|READ_PHONE_STATE|MANAGE_EXTERNAL_STORAGE|READ_EXTERNAL_STORAGE|WRITE_EXTERNAL_STORAGE)' <<<"$perms"; then
    echo 'Unwanted permission' >&2
    exit 1
fi
echo 'Release identity, launch activity and permission checks passed.'

if [[ ${2:-} == --official ]]; then
    tools="${ANDROID_HOME:?Set ANDROID_HOME}/build-tools/36.0.0"
    # Public certificate from 1.0.0. A different valid signature cannot upgrade existing installs.
    expected=e2d73ed0f7acf21d07ad2cc779d46f329f7dedc3116ba849ce28c0f1cf58d127
    report=$("$tools/apksigner" verify --verbose --print-certs "$apk") || exit 1
    if ! grep -Fxq 'Number of signers: 1' <<<"$report" ||
       ! grep -Fxq "Signer #1 certificate SHA-256 digest: $expected" <<<"$report" ||
       ! grep -Eq '^Verified using v2 scheme .*: true$' <<<"$report" ||
       ! grep -Eq '^Verified using v3 scheme .*: true$' <<<"$report"; then
        echo 'Unexpected signing certificate or missing v2/v3 signature' >&2
        exit 1
    fi
    "${ZIPALIGN:-$tools/zipalign}" -c -P 16 4 "$apk" || exit 1
    echo "Verified v2/v3, alignment and production certificate SHA-256: $expected"
fi
