#!/usr/bin/env bash
# Exercise the same app on a clean CI emulator, including service isolation.
set -eEuo pipefail
trap 'echo "Failed at line $LINENO: $BASH_COMMAND"' ERR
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
emulator -memory 4096 -avd runtime -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader > emulator.log 2>&1 &
pid=$!
trap 'kill "$pid" 2>/dev/null || true' EXIT
for i in {1..90}; do
  if ! kill -0 "$pid" 2>/dev/null; then tail -40 emulator.log; exit 1; fi
  if [[ $(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r') == 1 ]]; then break; fi
  sleep 2
done
adb shell input keyevent 82
adb install build/client/VoxyQuest-Alpha.apk
adb shell am start -W -n dev.voxyquest.voxygles/dev.voxyquest.runtime.Home
snapshot() {
  for attempt in 1 2 3 4; do
    if adb shell uiautomator dump /sdcard/screen.xml >/dev/null &&
       adb exec-out cat /sdcard/screen.xml > screen.xml && grep -q '</hierarchy>' screen.xml; then return 0; fi
    sleep 2
  done
  adb logcat -d -s AndroidRuntime:E ActivityManager:W | tail -30
  return 1
}
adb shell wm size 640x790
sleep 3
adb exec-out screencap -p > phone.png
adb shell wm size reset
sleep 3
snapshot
grep -q 'text="Instances"' screen.xml
adb exec-out screencap -p > home.png
tap_label() {
  local x y
  read -r x y < <(python3 - "$1" <<'PY'
import re,sys
from xml.etree import ElementTree
v=next(t for t in ElementTree.parse('screen.xml').iter('node') if sys.argv[1].lower() in (t.get('text','').lower(),t.get('content-desc','').lower()))
a,b,c,d=map(int,re.findall(r'\d+',v.get('bounds')))
print((a+c)//2,(b+d)//2)
PY
)
  adb shell input tap "$x" "$y"
  snapshot
}
# Draw the VR picture with a simulated headset: head pitch, yaw and image name.
folder=app_voxyclient
game() { adb shell "run-as dev.voxyquest.voxygles sh -c 'cd $folder && $1'"; }
look() {
  game "rm -f left.ppm right.ppm; echo $1 $2 > simulated-headset"
  for wait in {1..120}; do
    sleep 1
    if game "ls right.ppm" 2>/dev/null | grep -q '^right.ppm'; then break; fi
  done
  if ! game "ls right.ppm" 2>/dev/null | grep -q '^right.ppm'; then
    echo "No VR picture for $3"
    adb shell pidof dev.voxyquest.voxygles:openjdk || echo "The game process is gone"
    for file in client-history client-timing hotspot.log openxr.log logs/latest.log; do
      echo "-- $file"; game "tail -n 40 $file" | cut -c1-240 || true
    done
    game "ls -la . crash-reports" || true
    game "cat hs_err*" 2>/dev/null | head -120 | cut -c1-200 || true
    adb logcat -d -b crash | tail -60 | cut -c1-200 || true
    adb logcat -d | grep -Ei 'lowmemorykiller|lmkd|voxy|has died|libjvm' | tail -40 | cut -c1-220 || true
    adb exec-out screencap -p > "$3" || true
    exit 1
  fi
  adb exec-out "run-as dev.voxyquest.voxygles cat $folder/left.ppm" > left.ppm
  adb exec-out "run-as dev.voxyquest.voxygles cat $folder/right.ppm" > right.ppm
  python3 renderer/client/eyes.py left.ppm right.ppm "$3"
}
tap_label Discover
for wait in {1..20}; do
  if grep -q 'content-desc="Install ' screen.xml; then break; fi
  sleep 2; snapshot
done
sleep 3
adb exec-out screencap -p > browse.png
# A real search, download, hash check and install.
grep -q 'content-desc="Install Fabric API"' screen.xml
tap_label "Install Fabric API"
for wait in {1..20}; do
  if grep -q 'text="Installed"' screen.xml; then break; fi
  sleep 2; snapshot
done
grep -q 'text="Installed"' screen.xml
# A modpack becomes its own instance, with every file downloaded and checked.
tap_label Modpacks
for wait in {1..20}; do
  if grep -q 'content-desc="Install Fabulously Optimized"' screen.xml; then break; fi
  sleep 2; snapshot
done
sleep 3
adb exec-out screencap -p > modpacks.png
tap_label "Install Fabulously Optimized"
for wait in {1..60}; do
  if grep -q 'content-desc="Delete instance"' screen.xml; then break; fi
  sleep 3; snapshot
done
grep -q 'content-desc="Delete instance"' screen.xml
grep -q 'text="Fabulously Optimized"' screen.xml
adb exec-out screencap -p > modpack.png
adb shell "run-as dev.voxyquest.voxygles sh -c 'ls files/instances/i*/mods'" | tee pack.txt | wc -l
grep -q '^sodium.*[.]jar' pack.txt
if grep -i '^iris.*[.]jar.\?$' pack.txt; then exit 1; fi
tap_label Discover
tap_label "Resource packs"
for wait in {1..20}; do
  if grep -q 'content-desc="Install ' screen.xml; then break; fi
  sleep 2; snapshot
done
sleep 3
adb exec-out screencap -p > resources.png
# Put a word on Android's clipboard. The game must be able to paste it later.
tap_label "Search resource packs"
adb shell input text frompaste
snapshot
read -r x y < <(python3 - <<'PY'
import re
from xml.etree import ElementTree
v=next(t for t in ElementTree.parse('screen.xml').iter('node') if t.get('text')=='frompaste')
a,b,c,d=map(int,re.findall(r'\d+',v.get('bounds')))
print(a+45,(b+d)//2)
PY
)
adb shell input swipe "$x" "$y" "$x" "$y" 900
sleep 1
adb shell input keyevent 277
sleep 1
snapshot
# Cut out of the field, so it is on the clipboard now.
if grep -q 'text="frompaste"' screen.xml; then exit 1; fi
adb shell input keyevent 4
sleep 1
snapshot
tap_label Library
tap_label "Open Minecraft 1.21.11"
grep -q 'text="Fabric API"' screen.xml
adb exec-out screencap -p > instance.png
tap_label "Turn off"
grep -q 'text="Turn on"' screen.xml
adb shell run-as dev.voxyquest.voxygles ls files/instances/1.21.11/mods | grep '[.]jar[.]disabled'
tap_label Worlds
grep -q 'text="No worlds yet"' screen.xml
tap_label Settings
grep -q 'text="Allow microphone"' screen.xml
adb exec-out screencap -p > settings.png
tap_label "Allow microphone"
adb exec-out screencap -p > microphone.png
sleep 2; snapshot
tap_label "While using the app"
sleep 1; snapshot
grep -q 'text="Allowed"' screen.xml
tap_label "Choose theme"
tap_label Light
adb exec-out screencap -p > light.png
tap_label "Choose theme"
tap_label Dark
adb shell input swipe 700 700 700 100
snapshot
grep -q 'text="Export log"' screen.xml
tap_label Library
tap_label "Play demo"
sleep 2
adb exec-out screencap -p > loading.png
for i in {1..64}; do
  sleep 2
  if [[ "${1:-}" == client ]]; then
    if (( i%4==0 )); then snapshot; fi
    stage=$(adb shell run-as dev.voxyquest.voxygles cat app_voxyclient/client-stage 2>/dev/null || true)
    echo "Android client stage: $stage"
    if grep -Eiq 'text="(close"|Stopped during|Runtime stopped)' screen.xml || [[ $stage == "GLES presented 60" || $stage == "GLES presented 300" || $stage == *Error* || $stage == *Exception* ]]; then
      if [[ $stage == "GLES presented "* ]]; then
        for frame_wait in {1..30}; do
          grep -q "^GLES presented 300" <(adb shell run-as dev.voxyquest.voxygles cat app_voxyclient/client-history) && break
          adb shell pidof dev.voxyquest.voxygles:openjdk >/dev/null || break
          if adb shell run-as dev.voxyquest.voxygles cat app_voxyclient/logs/latest.log 2>/dev/null | grep -q "ClassNotFoundException: io.netty"; then break; fi
          sleep 1
        done
        sleep 4
        snapshot
        adb shell run-as dev.voxyquest.voxygles cat app_voxyclient/logs/latest.log > client.log || adb shell run-as dev.voxyquest.voxygles cat app_voxyclient/demo/logs/latest.log > client.log
        if grep -F "Cannot swap buffers" client.log; then exit 1; fi
      fi
      # The loading screen also draws frames, but a tap on it does nothing.
      for menu_wait in {1..60}; do
        if game "cat client-timing" 2>/dev/null | grep -q "Minecraft menu ready"; then break; fi
        sleep 1
      done
      sleep 3
      if grep -iq 'content-desc="Minecraft desktop"' screen.xml; then
        adb exec-out screencap -p > welcome.png
        read -r px py < <(python3 renderer/client/tap.py)
        adb shell input tap "$px" "$py"
        sleep 6
        snapshot
      fi
      adb exec-out screencap -p > client-screen.png
      if grep -iq 'content-desc="Minecraft desktop"' screen.xml; then
        look 0 0 vr-menu.png
        look -40 0 vr-menu-down.png
        look 40 0 vr-menu-up.png
        game "rm -f simulated-headset"
        sleep 5
        adb exec-out screencap -p > after-vr.png
        read -r px py < <(python3 renderer/client/tap.py world)
        adb shell input tap "$px" "$py"
        for tick in {1..60}; do
          sleep 3
          adb shell pidof dev.voxyquest.voxygles:openjdk >/dev/null || break
          if adb shell run-as dev.voxyquest.voxygles cat app_voxyclient/logs/latest.log 2>/dev/null | grep -q "ClassNotFoundException: io.netty"; then break; fi
          if adb shell run-as dev.voxyquest.voxygles cat app_voxyclient/client-history | grep -q "^GLES terrain draw"; then
            sleep 12
            snapshot
            adb exec-out screencap -p > demo.png
            read -r px py < <(python3 renderer/client/tap.py continue)
            adb shell input tap "$px" "$py"
            sleep 10
            adb exec-out screencap -p > first-world.png
            for pass_wait in {1..30}; do
              adb shell pidof dev.voxyquest.voxygles:openjdk >/dev/null || break
              if adb shell run-as dev.voxyquest.voxygles cat app_voxyclient/client-history | grep -q "^GLES terrain passes 60"; then break; fi
              sleep 2
            done
            sleep 12
            break
          fi
        done
        snapshot
        adb exec-out screencap -p > world.png
        # Paste into the chat what the launcher copied.
        adb shell input keyevent 48
        sleep 2
        adb shell input keycombination 113 50
        sleep 2
        adb exec-out screencap -p > paste.png
        adb shell input keyevent 66
        sleep 3
        game "cat logs/latest.log" | grep 'CHAT.*frompaste'
        # Reshape the running game, as dragging a window corner does.
        adb shell wm size 760x800
        sleep 5
        adb exec-out screencap -p > resized.png
        adb shell wm size 1280x480
        sleep 5
        adb exec-out screencap -p > resized-back.png
        adb shell wm size reset
        sleep 4
        adb logcat -d -s VoxyWindow:I | grep -q 'Mouse lock true'
        adb shell pidof dev.voxyquest.voxygles:openjdk >/dev/null
        look 0 0 vr-world.png
        look -40 0 vr-world-down.png
        look 30 90 vr-world-side.png
        game "rm -f simulated-headset"
        sleep 4
        adb shell run-as dev.voxyquest.voxygles cat app_voxyclient/logs/latest.log | grep -E 'Preparing spawn|Preparing level|joined the game|Preparing start|Loaded [0-9]+|Time elapsed' | tail -14 || true
      fi
      # Main may call System.exit before the JVM host can return an exception.
      # Keep only the startup cause and stack, never the environment dump.
      for dir in app_voxyclient app_voxyclient/demo; do
        adb shell run-as dev.voxyquest.voxygles cat "$dir/logs/latest.log" 2>/dev/null |
          grep -E 'ERROR|[Ee]xception|[Ee]rror:|[Ll]ibrary|[[:space:]]at ' | tail -35 | cut -c1-210 || true
        report=$(adb shell run-as dev.voxyquest.voxygles ls "$dir/crash-reports" 2>/dev/null |
                 tr -d '\r' | grep -E '^crash-[0-9_.-]+-client.txt$' | tail -1 || true)
        if [[ -n "$report" ]]; then
          adb shell run-as dev.voxyquest.voxygles cat "$dir/crash-reports/$report" |
            sed '/^-- /,$d' | head -55 | cut -c1-210 || true
        fi
      done
      adb shell run-as dev.voxyquest.voxygles cat app_voxyclient/client-history > history.txt
      tail -18 history.txt | cut -c1-240
      echo "Startup timing"
      adb shell run-as dev.voxyquest.voxygles cat app_voxyclient/client-timing | head -40 | cut -c1-120
      adb logcat -d -s VoxySetup:I | tail -2
      grep -q "Minecraft menu ready" <(adb shell run-as dev.voxyquest.voxygles cat app_voxyclient/client-timing)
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
      if grep -Eiq 'text="(Switch to VR|VR controls|Setup [0-9])' screen.xml; then exit 1; fi
      grep -q "^GLES terrain draw " history.txt
      adb shell pidof dev.voxyquest.voxygles:openjdk >/dev/null
      adb shell run-as dev.voxyquest.voxygles cat app_voxyclient/logs/latest.log > world.log
      if grep -E 'UnsatisfiedLinkError.*STBImageResize|Unreported exception thrown' world.log; then exit 1; fi
      echo "300 live frames and a terrain draw verified."
      # The same world again, with a mod that draws with its own OpenGL.
      adb shell am force-stop dev.voxyquest.voxygles
      sleep 2
      adb shell am start -W -n dev.voxyquest.voxygles/dev.voxyquest.runtime.Home
      sleep 3
      snapshot
      tap_label Discover
      for wait in {1..20}; do
        if grep -q 'content-desc="Install Sodium"' screen.xml; then break; fi
        sleep 2; snapshot
      done
      tap_label "Install Sodium"
      for wait in {1..20}; do
        if adb shell run-as dev.voxyquest.voxygles ls files/instances/1.21.11/mods | grep -q '^sodium.*[.]jar'; then break; fi
        sleep 2
      done
      adb shell run-as dev.voxyquest.voxygles ls files/instances/1.21.11/mods | grep '^sodium.*[.]jar'
      # The demo has its own game folder. Playing the instance needs a Microsoft account.
      adb shell "run-as dev.voxyquest.voxygles sh -c 'mkdir -p app_voxyclient/demo/mods && cp files/instances/1.21.11/mods/sodium*.jar app_voxyclient/demo/mods/'"
      snapshot
      tap_label Library
      game "rm -f client-timing client-history client-stage logs/latest.log"
      tap_label "Play demo"
      for wait in {1..60}; do
        sleep 2
        if game "cat client-timing" 2>/dev/null | grep -q "Minecraft menu ready"; then break; fi
      done
      sleep 6
      adb exec-out screencap -p > sodium-menu.png
      read -r px py < <(python3 renderer/client/tap.py world)
      adb shell input tap "$px" "$py"
      for wait in {1..150}; do
        sleep 2
        if game "cat logs/latest.log" 2>/dev/null | grep -q "joined the game"; then break; fi
      done
      sleep 25
      adb exec-out screencap -p > sodium-world.png
      look 0 0 sodium-vr.png
      game "cat client-history" > sodium-history.txt || true
      game "cat logs/latest.log" > sodium.log || true
      grep -E "OpenGL for mods|VoxyGL|failed|ERROR:" sodium-history.txt sodium.log | cut -c1-240 | head -30 || true
      grep -E "[Ee]xception|[[:space:]]at " sodium.log | cut -c1-210 | head -30 || true
      grep -q "[[:space:]]- sodium " sodium.log
      grep -q "OpenGL for mods ready" sodium-history.txt
      grep -q "joined the game" sodium.log
      if grep -E "Pipeline .*failed|Game crashed" sodium-history.txt sodium.log; then exit 1; fi
      adb shell pidof dev.voxyquest.voxygles:openjdk >/dev/null
      python3 renderer/client/ground.py left.ppm
      echo "Sodium verified."
      # An older version, which keeps the OpenGL renderer of the game itself.
      adb shell am force-stop dev.voxyquest.voxygles
      sleep 2
      adb shell am start -W -n dev.voxyquest.voxygles/dev.voxyquest.runtime.Home
      sleep 3
      snapshot
      tap_label Discover
      tap_label "Choose version"
      adb exec-out screencap -p > dropdown.png
      tap_label "Minecraft 1.20.1"
      tap_label Library
      adb exec-out screencap -p > library.png
      folder=app_voxyclient-1.20.1
      tap_label "Play demo"
      for wait in {1..90}; do
        sleep 2
        if game "cat client-timing" 2>/dev/null | grep -q "Minecraft menu ready"; then break; fi
      done
      sleep 8
      snapshot
      adb exec-out screencap -p > older-welcome.png
      read -r px py < <(python3 renderer/client/tap.py)
      adb shell input tap "$px" "$py"
      sleep 6
      adb exec-out screencap -p > older-menu.png
      read -r px py < <(python3 renderer/client/tap.py world)
      adb shell input tap "$px" "$py"
      for wait in {1..150}; do
        sleep 2
        if game "cat logs/latest.log" 2>/dev/null | grep -q "joined the game"; then break; fi
      done
      sleep 25
      adb exec-out screencap -p > older-world.png
      game "cat client-history" > older-history.txt || true
      game "cat logs/latest.log" > older.log || true
      grep -E "OpenGL for mods|VoxyGL|failed|ERROR:" older-history.txt older.log | cut -c1-240 | head -30 || true
      grep -E "[Ee]xception|[[:space:]]at " older.log | cut -c1-210 | head -30 || true
      look 0 0 older-vr.png
      grep -Fxq "Starting Minecraft 1.20.1 demo" older-history.txt
      grep -q "joined the game" older.log
      if grep -E "Pipeline .*failed|Game crashed" older-history.txt older.log; then exit 1; fi
      adb shell pidof dev.voxyquest.voxygles:openjdk >/dev/null
      python3 renderer/client/ground.py left.ppm
      echo "Minecraft 1.20.1 verified."
      exit 0
    fi
    continue
  fi
done
cat screen.xml
adb logcat -d | grep -Ei 'voxyquest|libjvm|libjava|fatal|linker|hotspot|java.lang|JNI DETECTED|AndroidRuntime' | tail -70 || true
exit 1
