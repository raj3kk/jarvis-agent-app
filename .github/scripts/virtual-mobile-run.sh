#!/usr/bin/env bash
set -u
mkdir -p artifacts/virtual-mobile
adb wait-for-device
adb shell getprop ro.build.version.sdk > artifacts/virtual-mobile/device.txt
adb shell getprop ro.product.model >> artifacts/virtual-mobile/device.txt
adb shell getprop ro.product.cpu.abi >> artifacts/virtual-mobile/device.txt
adb install -r "$APP_APK"
adb install -r "$TEST_APK"
adb shell pm clear "$APP_PACKAGE" || true
adb shell pm grant "$APP_PACKAGE" android.permission.CALL_PHONE || true
adb shell pm grant "$APP_PACKAGE" android.permission.READ_CONTACTS || true
adb shell pm grant "$APP_PACKAGE" android.permission.POST_NOTIFICATIONS || true
adb shell pm revoke "$APP_PACKAGE" android.permission.RECORD_AUDIO || true
adb shell settings put secure enabled_accessibility_services "$APP_PACKAGE/com.jarvis.autonomous.service.JarvisAccessibilityService" || true
adb shell settings put secure accessibility_enabled 1 || true
adb shell settings put global hide_error_dialogs 1 || true
adb shell pm disable-user --user 0 com.google.android.googlesdksetup || true
adb logcat -c || true
set +e
adb shell am instrument -w -r \
  -e class com.jarvis.autonomous.virtualtest.VirtualMobileFirstBatchTest \
  "$TEST_PACKAGE/androidx.test.runner.AndroidJUnitRunner" \
  > artifacts/virtual-mobile/instrumentation.txt 2>&1
STATUS=$?
set -e
cat artifacts/virtual-mobile/instrumentation.txt
adb pull "/sdcard/Android/data/$APP_PACKAGE/files/virtual-test" \
  artifacts/virtual-mobile/app-artifacts || true
adb exec-out screencap -p > artifacts/virtual-mobile/final-device.png || true
adb shell uiautomator dump /sdcard/virtual-mobile-window.xml || true
adb pull /sdcard/virtual-mobile-window.xml \
  artifacts/virtual-mobile/final-device.xml || true
adb logcat -d > artifacts/virtual-mobile/logcat.txt || true
if grep -q "FAILURES" artifacts/virtual-mobile/instrumentation.txt; then
  STATUS=1
fi
if [ -f artifacts/virtual-mobile/app-artifacts/virtual-test/summary.txt ]; then
  cat artifacts/virtual-mobile/app-artifacts/virtual-test/summary.txt
  cat artifacts/virtual-mobile/app-artifacts/virtual-test/summary.txt >> "$GITHUB_STEP_SUMMARY"
fi
if [ -f artifacts/virtual-mobile/app-artifacts/virtual-test/results.json ]; then
  python3 -c "import json,sys; d=json.load(open('artifacts/virtual-mobile/app-artifacts/virtual-test/results.json')); print('results.json passed=%s failed=%s' % (d.get('passed'), d.get('failed'))); sys.exit(1 if d.get('failed') else 0)" || STATUS=1
else
  echo "results.json missing from app artifacts"
  STATUS=1
fi
exit $STATUS
