#!/usr/bin/env bash
# Exercise the same app on a clean CI emulator, including service isolation.
set -euo pipefail
export PATH="$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
export ANDROID_AVD_HOME="$RUNNER_TEMP/avd"
mkdir -p "$ANDROID_AVD_HOME"
image='system-images;android-32;default;x86_64'
sdkmanager "emulator" "$image" >/dev/null
echo no | avdmanager create avd --name runtime --package "$image" --force
emulator -list-avds
test -f "$ANDROID_AVD_HOME/runtime.ini"
if [[ ! -w /dev/kvm ]]; then sudo setfacl -m "u:$(id -un):rw" /dev/kvm; fi
emulator -avd runtime -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader > emulator.log 2>&1 &
pid=$!
trap 'kill "$pid" 2>/dev/null || true' EXIT
for i in {1..90}; do
  if ! kill -0 "$pid" 2>/dev/null; then tail -40 emulator.log; exit 1; fi
  if [[ $(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r') == 1 ]]; then break; fi
  sleep 2
done
adb shell input keyevent 82
adb install build/runtime/VoxyQuest-Runtime-Check.apk
adb shell am start -W -n dev.voxyquest.runtime/.RuntimeActivity
snapshot() {
  adb shell uiautomator dump /sdcard/screen.xml >/dev/null
  adb exec-out cat /sdcard/screen.xml > screen.xml
}
snapshot
cat screen.xml
read -r x y < <(python3 - <<'PY'
import re
from xml.etree import ElementTree
button = ElementTree.parse('screen.xml').find(".//node[@class='android.widget.Button']")
x,y,r,b=map(int,re.findall(r'\d+',button.get('bounds')))
print((x+r)//2,(y+b)//2)
PY
)
adb shell input tap "$x" "$y"
for i in {1..64}; do
  sleep 2
  snapshot
  if grep -Eq 'PASS +Java 21.*1166 blocks registered' screen.xml; then cat screen.xml; echo "Android registries and GLES passed"; exit 0; fi
  if grep -iq 'text="close"' screen.xml; then break; fi
done
cat screen.xml
adb logcat -d | grep -Ei 'voxyquest|libjvm|libjava|fatal|linker|hotspot|java.lang|JNI DETECTED|AndroidRuntime' | tail -70 || true
exit 1
