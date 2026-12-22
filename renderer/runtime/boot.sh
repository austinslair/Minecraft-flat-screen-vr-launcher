#!/usr/bin/env bash
# Install and start the emulator. Runs in the background while the app is compiled.
set -euo pipefail
export PATH="$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
export ANDROID_AVD_HOME="$RUNNER_TEMP/avd"
mkdir -p "$ANDROID_AVD_HOME"
image='system-images;android-32;default;x86_64'
sdkmanager "emulator" "$image" >/dev/null
echo no | avdmanager create avd --name runtime --package "$image" --force
emulator -list-avds
test -f "$ANDROID_AVD_HOME/runtime.ini"
# A landscape screen like a Quest window.
config="$ANDROID_AVD_HOME/runtime.avd/config.ini"
sed -i -E '/^hw\.lcd\.(width|height|density) *=/d' "$config"
printf 'hw.lcd.width=1280\nhw.lcd.height=800\nhw.lcd.density=160\n' >> "$config"
if [[ ! -w /dev/kvm ]]; then sudo setfacl -m "u:$(id -un):rw" /dev/kvm; fi
exec emulator -memory 4096 -avd runtime -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader
