#!/usr/bin/env bash
set -uo pipefail

package=io.github.kevinr99089.fragmentpdf
mkdir -p screenshots

./gradlew assembleDebug assembleDebugAndroidTest || exit 1
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell settings put secure show_ime_with_hard_keyboard 1
adb shell settings put global hide_error_dialogs 1
adb logcat -c
adb shell am instrument -w "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee results.txt

adb logcat -d -s FragmentPdfTest:I | grep -o 'FragmentPdfTest: .*' | sed 's/^FragmentPdfTest: /::notice::/'
grep -E '^(Error in|java|kotlin|Only|androidx|org.junit).*' results.txt | head -10 | sed 's/^/::warning::/'
for image in start selection invalid keyboard keyboard-before; do
  adb exec-out run-as "$package" cat "files/$image.png" > "screenshots/$image.png"
done

grep -q '^OK (' results.txt
