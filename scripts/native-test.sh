#!/usr/bin/env bash
set -u
adb logcat -c || true
adb logcat -v threadtime > native-logcat.txt &
logger=$!
trap 'kill "$logger" 2>/dev/null || true' EXIT
gradle :app:connectedDebugAndroidTest --stacktrace
rc=$?
if [ "$rc" -ne 0 ]; then
  echo '=== Runtime diagnostics ==='
  grep -E 'VideoEngine|FATAL EXCEPTION|Fatal signal|backtrace:|Abort message|DEBUG.*#0[0-9]' native-logcat.txt | tail -150 || true
fi
exit "$rc"
