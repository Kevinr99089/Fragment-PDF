#!/usr/bin/env bash
set -uo pipefail
package=io.github.kevinr99089.fragmentpdf
mkdir -p screenshots
./gradlew assembleDebug assembleDebugAndroidTest || exit 1
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural
adb shell settings put global sysui_demo_allowed 1
demo() { adb shell am broadcast -a com.android.systemui.demo -e command "$@" > /dev/null; }
sleep 5
demo enter
demo clock -e hhmm 1000
demo battery -e level 100 -e plugged false
demo network -e wifi show -e level 4 -e mobile hide -e fully true
demo notifications -e visible false
adb shell am instrument -w -e class "$package.ReadmeShots" "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee results.txt
grep -E '^(Error in|java|kotlin|androidx|org.junit).*' results.txt | head -10 | sed 's/^/::warning::/'
for image in $(adb shell run-as "$package" ls files | tr -d '\r' | grep png); do
  adb exec-out run-as "$package" cat "files/$image" > "screenshots/$image"
done
grep -q '^OK (' results.txt
