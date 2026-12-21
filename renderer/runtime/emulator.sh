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
emulator -memory 4096 -avd runtime -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader > emulator.log 2>&1 &
pid=$!
trap 'kill "$pid" 2>/dev/null || true' EXIT
for i in {1..90}; do
  if ! kill -0 "$pid" 2>/dev/null; then tail -40 emulator.log; exit 1; fi
  if [[ $(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r') == 1 ]]; then break; fi
  sleep 2
done
adb shell input keyevent 82
if [[ "${1:-}" == client ]]; then
  adb install build/client/VoxyQuest-Client.apk
  adb shell am start -W -n dev.voxyquest.client/dev.voxyquest.runtime.ClientActivity
elif [[ "${1:-}" == explorer ]]; then
  adb install build/runtime/VoxyQuest-Overworld-VR.apk
  adb shell am start -W -n dev.voxyquest.explorer/dev.voxyquest.runtime.ExplorerActivity
else
adb install build/runtime/VoxyQuest-Runtime-Check.apk
adb shell am start -W -n dev.voxyquest.runtime/.RuntimeActivity
fi
snapshot() {
  for attempt in 1 2 3 4; do
    if adb shell uiautomator dump /sdcard/screen.xml >/dev/null &&
       adb exec-out cat /sdcard/screen.xml > screen.xml && grep -q '</hierarchy>' screen.xml; then return 0; fi
    sleep 2
  done
  adb logcat -d -s AndroidRuntime:E ActivityManager:W | tail -30
  return 1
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
  if [[ "${1:-}" == client ]]; then
    if (( i%4==0 )); then snapshot; fi
    stage=$(adb shell run-as dev.voxyquest.client cat app_voxyclient/client-stage 2>/dev/null || true)
    echo "Android client stage: $stage"
    if grep -Eiq 'text="(close"|Stopped during|Runtime stopped)' screen.xml || [[ $stage == "GLES presented 60" || $stage == "GLES presented 300" || $stage == *Error* || $stage == *Exception* ]]; then
      if [[ $stage == "GLES presented "* ]]; then
        for frame_wait in {1..30}; do
          grep -q "^GLES presented 300" <(adb shell run-as dev.voxyquest.client cat app_voxyclient/client-history) && break
          adb shell pidof dev.voxyquest.client:openjdk >/dev/null || break
          if adb shell run-as dev.voxyquest.client cat app_voxyclient/logs/latest.log 2>/dev/null | grep -q "ClassNotFoundException: io.netty"; then break; fi
          sleep 1
        done
        sleep 4
        snapshot
        adb shell run-as dev.voxyquest.client cat app_voxyclient/logs/latest.log > client.log || adb shell run-as dev.voxyquest.client cat app_voxyclient/demo/logs/latest.log > client.log
        if grep -F "Cannot swap buffers" client.log; then exit 1; fi
      fi
      if grep -iq 'content-desc="Minecraft desktop"' screen.xml; then
        adb exec-out screencap -p > welcome.png
        read -r px py < <(python3 renderer/client/tap.py)
        adb shell input tap "$px" "$py"
        sleep 6
        snapshot
      fi
      adb exec-out screencap -p > client-screen.png
      if grep -iq 'content-desc="Minecraft desktop"' screen.xml; then
        read -r px py < <(python3 renderer/client/tap.py world)
        adb shell input tap "$px" "$py"
        for tick in {1..60}; do
          sleep 3
          adb shell pidof dev.voxyquest.client:openjdk >/dev/null || break
          if adb shell run-as dev.voxyquest.client cat app_voxyclient/logs/latest.log 2>/dev/null | grep -q "ClassNotFoundException: io.netty"; then break; fi
          if adb shell run-as dev.voxyquest.client cat app_voxyclient/client-history | grep -q "^GLES terrain draw"; then
            sleep 12
            snapshot
            adb exec-out screencap -p > demo.png
            read -r px py < <(python3 renderer/client/tap.py continue)
            adb shell input tap "$px" "$py"
            sleep 10
            adb exec-out screencap -p > first-world.png
            for pass_wait in {1..30}; do
              adb shell pidof dev.voxyquest.client:openjdk >/dev/null || break
              if adb shell run-as dev.voxyquest.client cat app_voxyclient/client-history | grep -q "^GLES terrain passes 60"; then break; fi
              sleep 2
            done
            sleep 12
            break
          fi
        done
        snapshot
        adb exec-out screencap -p > world.png
        adb shell run-as dev.voxyquest.client cat app_voxyclient/logs/latest.log | grep -E 'Preparing spawn|Preparing level|joined the game|Preparing start|Loaded [0-9]+|Time elapsed' | tail -14 || true
      fi
      # Main may call System.exit before the JVM host can return an exception.
      # Keep only the startup cause and stack, never the environment dump.
      for dir in app_voxyclient app_voxyclient/demo; do
        adb shell run-as dev.voxyquest.client cat "$dir/logs/latest.log" 2>/dev/null |
          grep -E 'ERROR|[Ee]xception|[Ee]rror:|[Ll]ibrary|[[:space:]]at ' | tail -35 | cut -c1-210 || true
        report=$(adb shell run-as dev.voxyquest.client ls "$dir/crash-reports" 2>/dev/null |
                 tr -d '\r' | grep -E '^crash-[0-9_.-]+-client.txt$' | tail -1 || true)
        if [[ -n "$report" ]]; then
          adb shell run-as dev.voxyquest.client cat "$dir/crash-reports/$report" |
            sed '/^-- /,$d' | head -55 | cut -c1-210 || true
        fi
      done
      adb shell run-as dev.voxyquest.client cat app_voxyclient/client-history > history.txt
      tail -18 history.txt | cut -c1-240
      grep -E "^(GLES|Starting|Minecraft|GLFW|LWJGL|Pipeline .*failed|ERROR:)" history.txt | cut -c1-240 | sort -u | head -90 || true
      adb logcat -d -s VoxyWindow:I AndroidRuntime:E | tail -40
      grep -Fxq "LWJGL core loaded" history.txt
      grep -Fxq "GLFW event callback passed" history.txt
      grep -Fxq "Starting Minecraft 1.21.11 demo" history.txt
      grep -Fxq "Minecraft event window 854x480" history.txt
      grep -q "^GLES ready " history.txt
      grep -q "^Minecraft texture verified .*copy and fence passed" history.txt
      grep -q "^GLES linked " history.txt
      grep -q "^GLES draw " history.txt
      grep -q "^GLES presented 60" history.txt
      grep -q "^GLES presented 300" history.txt
      grep -qi 'content-desc="Minecraft desktop"' screen.xml
      if grep -Eiq 'text="(Close preview|Enter Vivecraft|VR Controls|Setup [0-9])' screen.xml; then exit 1; fi
      grep -q "^GLES terrain draw " history.txt
      adb shell pidof dev.voxyquest.client:openjdk >/dev/null
      adb shell run-as dev.voxyquest.client cat app_voxyclient/logs/latest.log > world.log
      if grep -E 'UnsatisfiedLinkError.*STBImageResize|Unreported exception thrown' world.log; then exit 1; fi
      echo "300 live frames and a terrain draw verified."
      exit 0
    fi
    continue
  fi
  snapshot
  if [[ "${1:-}" == explorer ]] && grep -qi 'enter vr' screen.xml; then
    adb exec-out screencap -p > setup.png
    adb shell am force-stop dev.voxyquest.explorer
    adb shell am start -W -n dev.voxyquest.explorer/dev.voxyquest.runtime.ExplorerActivity
    snapshot
    grep -qi 'enter vr' screen.xml
    echo "Explorer setup and cached restart passed"
    exit 0
  fi
  if grep -q 'Overworld.*Seed 12345' screen.xml; then
    sleep 2
    adb exec-out screencap -p > terrain.png
    adb shell input swipe 100 210 240 240 450
    sleep 1
    adb exec-out screencap -p > rotated.png
    /usr/bin/python3 - <<'PYTEST'
from PIL import Image, ImageChops
a,b=[Image.open(name).convert("RGB") for name in ("terrain.png","rotated.png")]
w,h=a.size
diff=ImageChops.difference(a,b).crop((0,h//4,w,h*3//4)).convert("L")
n=sum(diff.histogram()[13:])
print("Terrain rotation changed",n,"pixels")
assert n>w*h*.02
PYTEST
    exit 0
  fi
  if grep -iq 'text="close"' screen.xml; then break; fi
done
cat screen.xml
adb logcat -d | grep -Ei 'voxyquest|libjvm|libjava|fatal|linker|hotspot|java.lang|JNI DETECTED|AndroidRuntime' | tail -70 || true
exit 1
