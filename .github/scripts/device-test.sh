#!/usr/bin/env bash
set -uo pipefail

package=io.github.kevinr99089.fragmentpdf
mkdir -p screenshots

./gradlew assembleDebug assembleDebugAndroidTest || exit 1
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell settings put secure show_ime_with_hard_keyboard 1
adb shell settings put global hide_error_dialogs 1
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural
sleep 5
adb shell am force-stop com.google.android.apps.nexuslauncher
adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null
adb logcat -c
adb shell am instrument -w "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee results.txt

adb logcat -d -s FragmentPdfTest:I | grep -o 'FragmentPdfTest: .*' | sed 's/^FragmentPdfTest: /::notice::/'
grep -E '^(Error in|java|kotlin|Only|androidx|org.junit).*' results.txt | head -10 | sed 's/^/::warning::/'
for image in start handle handle-bottom handle-top selection invalid search keyboard watermark watermark-keyboard watermarked; do
  adb exec-out run-as "$package" cat "files/$image.png" > "screenshots/$image.png"
done

adb logcat -d -b crash | grep -E 'FATAL|Exception|at io.github|at androidx' | head -12 | sed 's/^/::warning::/'

grep -q '^OK (' results.txt
