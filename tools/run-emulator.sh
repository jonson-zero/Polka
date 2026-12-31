#!/usr/bin/env bash
# Builds the app, installs it on the "auxio" virtual device and opens it.
set -e
cd "$(dirname "$(readlink -f "$0")")/.."
. tools/env.sh
app_id=io.github.jonson_zero.polka
./gradlew app:packageFast
if ! adb devices | grep -q '^emulator-'; then
    nohup "$ANDROID_HOME/emulator/emulator" -avd "${AVD:-auxio}" -no-snapshot -no-boot-anim \
        -memory 3072 -cores 4 -gpu host > build/emulator.log 2>&1 &
fi
echo "Waiting for the device..."
adb -e wait-for-device
until [ "$(adb -e shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 1; done
adb -e install -r app/build/outputs/apk/fast/app-fast.apk
adb -e shell am start -n "$app_id/org.oxycblt.auxio.MainActivity"
