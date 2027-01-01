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
