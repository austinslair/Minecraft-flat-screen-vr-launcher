#!/usr/bin/env bash
# Exercise the same app on a clean CI emulator, including service isolation.
# emulator.sh launcher|game|sodium|older|newest|previous|second26|first26|essential|neoforge|neoforge20|forge|forge20|forge18|neoforge21: parts that run side by side, each on its own machine.
# boot.sh has started the emulator.
set -eEuo pipefail
# A crashed emulator never answers, so say what it printed last instead of waiting for it.
trap 'echo "Failed at line $LINENO: $BASH_COMMAND"
  timeout 20 adb logcat -d -b crash | tail -25 | cut -c1-200 || true
  pgrep -f "qemu.*-avd runtime" >/dev/null || { echo "The emulator is gone"; grep -m1 "model name" /proc/cpuinfo; grep "Revision" "$ANDROID_HOME/emulator/source.properties"; free -m; tail -30 emulator.log; sudo dmesg | grep -E "segfault|Out of memory" -A1 | tail -8 || true; }' ERR
export PATH="$ANDROID_HOME/platform-tools:$PATH"
part=$1
for i in {1..150}; do
  if [[ $(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r') == 1 ]]; then break; fi
  if (( i==150 )); then tail -40 emulator.log; exit 1; fi
  sleep 2
done
adb shell input keyevent 82
adb install build/client/VoxyQuest-Alpha.apk
# The emulator draws with the processor. One part looks at the usual sharpness, the others play with "Fast".
if [[ $part != game && $part != launcher ]]; then
  echo '<map><int name="lines" value="720" /></map>' > home.xml
  adb push home.xml /data/local/tmp/home.xml
  adb shell "run-as dev.voxyquest.voxygles sh -c 'mkdir -p shared_prefs && cat > shared_prefs/home.xml' < /data/local/tmp/home.xml"
fi
adb shell am start -W -n dev.voxyquest.voxygles/dev.voxyquest.runtime.Home
snapshot() {
  for attempt in 1 2 3 4; do
    # A failed dump still reports success and would leave the screen before this one.
    adb shell rm -f /sdcard/screen.xml
    if adb shell uiautomator dump /sdcard/screen.xml >/dev/null &&
       adb exec-out cat /sdcard/screen.xml > screen.xml && grep -q '</hierarchy>' screen.xml; then return 0; fi
    sleep 2
  done
  adb logcat -d -s AndroidRuntime:E ActivityManager:W | tail -30
  return 1
}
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
# A mod asks for a file as on a desktop computer, in two ways. Android's window has to open, and
# what is tapped there has to reach the mod. $1 names the pictures.
pick_files() {
  adb push renderer/runtime/sound/tone.mp3 "/sdcard/Download/voxytone.mp3"
  for way in swing tiny; do
    game "echo $way > file-test"
    for wait in {1..20}; do
      sleep 2; snapshot
      if grep -q 'text="voxytone' screen.xml; then break; fi
    done
    adb exec-out screencap -p > "$1-files-$way.png"
    if ! grep -q 'text="voxytone' screen.xml; then
      grep -o 'text="[^"]\+"' screen.xml | head -40 || true
      game "ls -la file-requests; cat file-requests/*.ask" || true
      adb shell dumpsys activity activities | grep -E "ResumedActivity|Hist #" | head -8 || true
      break
    fi
    tap_label "$(grep -o 'text="voxytone[^"]*"' screen.xml | head -1 | cut -d'"' -f2)"
    for wait in {1..20}; do
      if game "cat logs/latest.log" 2>/dev/null | grep -q "File test $way"; then break; fi
      sleep 2
    done
  done
}
file_mod() {
  mkdir -p files/jar files/api/net/fabricmc/api files/api/org/slf4j
  echo 'package net.fabricmc.api; public interface ClientModInitializer { void onInitializeClient(); }' > files/api/net/fabricmc/api/ClientModInitializer.java
  echo 'package org.slf4j; public interface Logger { void error(String words); }' > files/api/org/slf4j/Logger.java
  echo 'package org.slf4j; public class LoggerFactory { public static Logger getLogger(String name) { return null; } }' > files/api/org/slf4j/LoggerFactory.java
  javac --release 21 -proc:none -d files/classes files/api/net/fabricmc/api/*.java files/api/org/slf4j/*.java
  javac --release 21 -proc:none -cp files/classes -d files/jar renderer/runtime/files/FileTest.java
  echo '{"schemaVersion":1,"id":"filetest","version":"1.0.0","entrypoints":{"client":["FileTest"]}}' > files/jar/fabric.mod.json
  (cd files/jar && zip -qr ../../filetest.jar .)
}
# Put a word on Android's clipboard. The game must be able to paste it later.
copy_word() {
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
}
sleep 3
snapshot
if [[ $part == launcher ]]; then
adb shell wm size 640x790
sleep 3
adb exec-out screencap -p > phone.png
adb shell wm size reset
sleep 3
snapshot
grep -q 'text="Instances"' screen.xml
adb exec-out screencap -p > home.png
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
# The page of one mod, with its pictures and description.
tap_label "About Fabric API"
for wait in {1..20}; do
  if grep -q 'downloads.*followers' screen.xml; then break; fi
  sleep 2; snapshot
done
grep -q 'downloads.*followers' screen.xml
sleep 2
adb exec-out screencap -p > project.png
tap_label Back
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
  if grep -q 'content-desc="Instance options"' screen.xml; then break; fi
  sleep 3; snapshot
done
grep -q 'content-desc="Instance options"' screen.xml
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
copy_word
adb shell input keyevent 4
sleep 1
snapshot
tap_label Library
tap_label "Open Minecraft 1.21.11"
grep -q 'text="Fabric API"' screen.xml
adb exec-out screencap -p > instance.png
tap_label "Turn off Fabric API"
grep -q 'content-desc="Turn on Fabric API"' screen.xml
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
adb shell input swipe 700 700 700 100
snapshot
grep -q 'text="Export log"' screen.xml
# Themes, the player's own colour and the layout. Every choice redraws the whole launcher.
colour() { adb exec-out screencap | python3 -c 'import sys; d=sys.stdin.buffer.read(); w=int.from_bytes(d[:4],"little"); o=len(d)-w*int.from_bytes(d[4:8],"little")*4; print(*d[o+(w*700+215)*4:][:3])'; }
tap_label Customize
adb exec-out screencap -p > custom-page.png
dark=$(colour)
tap_label "Light theme"
adb exec-out screencap -p > light.png
light=$(colour)
tap_label "Ocean theme"
adb exec-out screencap -p > custom-ocean.png
ocean=$(colour)
tap_label "Your own theme"
adb exec-out screencap -p > custom-own.png
own=$(colour)
# Drag the colour from one end to the other.
read -r x y < <(python3 - <<'PY'
import re
from xml.etree import ElementTree
v=next(t for t in ElementTree.parse('screen.xml').iter('node') if t.get('content-desc')=='Color')
a,b,c,d=map(int,re.findall(r'\d+',v.get('bounds')))
print(a+30,(b+d)//2)
PY
)
adb shell input swipe "$((x+200))" "$y" "$x" "$y" 500
sleep 1; snapshot
adb exec-out screencap -p > custom-red.png
red=$(colour)
echo "Page colours: dark $dark, light $light, ocean $ocean, own $own, red $red"
test "$(printf '%s\n' "$dark" "$light" "$ocean" "$own" "$red" | sort -u | wc -l)" = 5
for turn in 1 2; do adb shell input swipe 700 700 700 200; done
sleep 1; snapshot
tap_label Right
tap_label List
tap_label Glow
adb exec-out screencap -p > custom-style.png
tap_label Library
adb exec-out screencap -p > custom-library.png
tap_label Customize
for turn in 1 2 3; do adb shell input swipe 700 700 700 200; done
sleep 1; snapshot
tap_label "Reset look"
sleep 1; snapshot
for turn in 1 2 3; do adb shell input swipe 700 200 700 700; done
sleep 1; snapshot
test "$(colour)" = "$dark"
# A new one with a loader of its own. 1.21.11 has no NeoForge, so the version follows.
tap_label Library
tap_label "Add version"
tap_label NeoForge
sleep 1; snapshot
adb exec-out screencap -p > custom-new.png
chosen() { python3 - "$1" <<'PY'
import sys
from xml.etree import ElementTree
sys.exit(not any(t.get('content-desc')==sys.argv[1] and t.get('selected')=='true' for t in ElementTree.parse('screen.xml').iter('node')))
PY
}
chosen "Minecraft 1.21.5"
if grep -q 'content-desc="Minecraft 1.21.11"' screen.xml; then exit 1; fi
tap_label "Minecraft 1.21.4"
chosen "Minecraft 1.21.4"
adb shell input swipe 640 600 640 300 300; sleep 1; snapshot
tap_label Add
sleep 1; snapshot
grep -q 'text="NeoForge 1.21.4' screen.xml
adb exec-out screencap -p > custom-made.png
# It can go again, also from its card, and the one that the player uses stays.
tap_label Library
grep -q 'content-desc="Open NeoForge 1.21.4"' screen.xml
adb exec-out screencap -p > custom-cards.png
tap_label "Options for NeoForge 1.21.4"
adb exec-out screencap -p > custom-options.png
tap_label Delete
sleep 2; snapshot
grep -q 'text="Delete NeoForge 1.21.4?"' screen.xml
adb exec-out screencap -p > custom-delete.png
tap_label Delete
sleep 2; snapshot
if grep -q 'NeoForge 1.21.4' screen.xml; then exit 1; fi
grep -q 'content-desc="Open Minecraft 1.21.11"' screen.xml
adb shell run-as dev.voxyquest.voxygles ls -A files/instances
if adb shell run-as dev.voxyquest.voxygles ls -A files/instances | grep -q "^[.]gone"; then exit 1; fi
adb exec-out screencap -p > custom-after.png
echo "Launcher verified."
exit 0
fi
if [[ $part == game ]]; then
tap_label Discover
tap_label "Resource packs"
for wait in {1..20}; do
  if grep -q 'content-desc="Install ' screen.xml; then break; fi
  sleep 2; snapshot
done
copy_word
adb shell input keyevent 4
sleep 1
snapshot
tap_label Library
tap_label "Play demo"
sleep 2
adb exec-out screencap -p > loading.png
for i in {1..64}; do
  sleep 2
  if [[ $part == game ]]; then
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
        # The emulator draws about one frame a second, so give each step a few of them.
        adb shell input keyevent 48
        sleep 6
        adb shell input keycombination 113 50
        sleep 6
        adb exec-out screencap -p > paste.png
        adb shell input keyevent 66
        for wait in {1..15}; do
          if game "cat logs/latest.log" | grep -q 'CHAT.*frompaste'; then break; fi
          sleep 2
        done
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
        adb logcat -d -s VoxyWindow:I | tail -12
        adb logcat -d -s VoxyWindow:I | grep -q 'Mouse lock true'
        game "cat window.log"
        game "cat window.log" | grep -q "frame limit .*playing"
        # The game's thread has to come before those that load chunks and compile.
        game "cat window.log" | grep -q "priority -10, .*playing"
        # And Android must not have given it another name, for that is what the others go by.
        adb shell "run-as dev.voxyquest.voxygles sh -c 'cat /proc/\$(pidof dev.voxyquest.voxygles:openjdk)/task/*/comm'" | tr -d '\r' > names.txt
        grep -Fxq "Render thread" names.txt
        adb shell "run-as dev.voxyquest.voxygles sh -c 'for t in /proc/\$(pidof dev.voxyquest.voxygles:openjdk)/task/*; do echo \$(cat \$t/comm; cut -d\" \" -f19 \$t/stat); done'" | sort | uniq -c | sort -rn | head -40 || true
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
      exit 0
    fi
    continue
  fi
done
cat screen.xml
adb logcat -d | grep -Ei 'voxyquest|libjvm|libjava|fatal|linker|hotspot|java.lang|JNI DETECTED|AndroidRuntime' | tail -70 || true
exit 1
fi
if [[ $part == sodium ]]; then
  # First without mods. The second start then has a saved world and a changed set of mods.
  tap_label "Play demo"
  for wait in {1..150}; do
    sleep 2
    if game "cat client-timing" 2>/dev/null | grep -q "Minecraft menu ready"; then break; fi
  done
  sleep 8
  snapshot
  read -r px py < <(python3 renderer/client/tap.py)
  adb shell input tap "$px" "$py"
  sleep 6
  read -r px py < <(python3 renderer/client/tap.py world)
  adb shell input tap "$px" "$py"
  for wait in {1..150}; do
    sleep 2
    if game "cat logs/latest.log" 2>/dev/null | grep -q "joined the game"; then break; fi
  done
  sleep 15
  game "cat logs/latest.log" | grep "joined the game"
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
  # A mod that switches Java's desktop mode on and then draws a picture. Several real ones do.
  mkdir -p awt/probe
  cat > awt/probe/Awt.java <<'JAVA'
package probe;
public class Awt {
    public static void init() {
        System.setProperty("java.awt.headless","false");
        var image=new java.awt.image.BufferedImage(64,32,java.awt.image.BufferedImage.TYPE_INT_ARGB);
        var pen=image.createGraphics();
        pen.fillRect(0,0,8,8);
        pen.drawString("Voxy",4,24);
        System.out.println("AWT probe "+java.awt.Toolkit.getDefaultToolkit().getClass().getSimpleName()
            +" "+Integer.toHexString(image.getRGB(2,2))+" "+(pen.getFontMetrics().stringWidth("Voxy")>0));
    }
}
JAVA
  javac --release 21 -d awt/out awt/probe/Awt.java
  echo '{"schemaVersion":1,"id":"awtprobe","version":"1.0.0","entrypoints":{"client":["probe.Awt::init"]}}' > awt/out/fabric.mod.json
  jar --create --file awt/awtprobe.jar -C awt/out .
  adb push awt/awtprobe.jar /data/local/tmp/awtprobe.jar
  adb shell "run-as dev.voxyquest.voxygles sh -c 'cat > app_voxyclient/demo/mods/awtprobe.jar' < /data/local/tmp/awtprobe.jar"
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
  grep "AWT probe HeadlessToolkit ffffffff true" sodium.log
  grep -q "OpenGL for mods ready" sodium-history.txt
  grep -q "joined the game" sodium.log
  if grep -E "Pipeline .*failed|Game crashed" sodium-history.txt sodium.log; then exit 1; fi
  adb shell pidof dev.voxyquest.voxygles:openjdk >/dev/null
  python3 renderer/client/ground.py left.ppm
  # The usual way: Sodium stays unloaded and the launcher's own renderer draws the world.
  # This time the launcher names the world, and the game opens it without a tap.
  adb shell am force-stop dev.voxyquest.voxygles
  sleep 2
  game "echo sodium > demo/voxyquest-resting; printf %s \"world:\$(ls demo/saves | head -1)\" > demo/voxyquest-open; rm -f client-timing client-history client-stage logs/latest.log"
  adb shell am start -W -n dev.voxyquest.voxygles/dev.voxyquest.runtime.Home
  sleep 3
  snapshot
  tap_label "Play demo"
  for wait in {1..60}; do
    sleep 2
    if game "cat client-timing" 2>/dev/null | grep -q "Minecraft menu ready"; then break; fi
  done
  for wait in {1..75}; do
    sleep 2
    if game "cat client-history" 2>/dev/null | grep -q "GLES terrain draw"; then break; fi
  done
  sleep 10
  adb exec-out screencap -p > sodium-resting.png
  game "cat client-timing" | tee resting.txt | tail -20
  grep "Resting: sodium" resting.txt
  grep -q "GLES terrain draw" resting.txt
  if game "cat logs/latest.log" | grep "[[:space:]]- sodium "; then exit 1; fi
  echo "Sodium verified."
  exit 0
fi
if [[ $part == essential ]]; then
  # A mod with its own interface, its own OpenGL and its own Java libraries.
  curl -fsSL --retry 3 https://cdn.modrinth.com/data/k2ZPuTBm/versions/V5kejaea/Essential_1-5-3_fabric_1-21-11.jar -o essential.jar
  echo "f8dd305576a585d6d76334f63a4c7f41e30618a8  essential.jar" | sha1sum -c
  # The first start unpacks the game. Nothing but the folder is needed from it.
  tap_label "Play demo"
  for wait in {1..150}; do
    sleep 2
    if game "cat client-timing" 2>/dev/null | grep -q "Minecraft menu ready"; then break; fi
  done
  adb shell am force-stop dev.voxyquest.voxygles
  # A mod that sends 4 MB through both ends of Essential's world sharing. It needs the QUIC library.
  mkdir -p quic/{jar,stub/net/fabricmc/api,stub/org/slf4j,classes}
  unzip -qo essential.jar 'essential-*.jar' -x 'essential-loader*' -d quic
  echo 'package net.fabricmc.api;public interface ClientModInitializer{void onInitializeClient();}' > quic/stub/net/fabricmc/api/ClientModInitializer.java
  echo 'package org.slf4j;public interface Logger{void error(String words);}' > quic/stub/org/slf4j/Logger.java
  echo 'package org.slf4j;public class LoggerFactory{public static Logger getLogger(String name){return null;}}' > quic/stub/org/slf4j/LoggerFactory.java
  javac --release 21 -proc:none -d quic/classes $(find quic/stub -name '*.java')
  javac --release 21 -proc:none -cp "quic/classes:$(ls quic/essential-*.jar)" -d quic/jar renderer/client/quic/QuicTest.java
  echo '{"schemaVersion":1,"id":"quictest","version":"1.0.0","entrypoints":{"client":["QuicTest"]}}' > quic/jar/fabric.mod.json
  (cd quic/jar && zip -qr ../quictest.jar .)
  adb push quic/quictest.jar /data/local/tmp/quictest.jar
  # A mod with an OpenGL texture of its own, which also counts on starting in the game's folder.
  mkdir -p compat
  javac --release 21 -proc:none -cp quic/classes -d compat renderer/client/compat/ModTest.java
  echo '{"schemaVersion":1,"id":"modtest","version":"1.0.0","entrypoints":{"client":["ModTest"]}}' > compat/fabric.mod.json
  (cd compat && zip -qr ../modtest.jar .)
  adb push modtest.jar /data/local/tmp/modtest.jar
  # A real mod that plays music, with the player and the decoders that most of them share. Another
  # one uses them to play a tone and an MP3 file.
  curl -fsSL --retry 3 https://cdn.modrinth.com/data/Ln1bQgka/versions/8agtwXSd/simple-music-player-1.21.1-1.21.11-fabric-1.21.4-1.1.3.jar -o music.jar
  echo "34bd861339408900bf0cdf7ef1736f440b08bb7e  music.jar" | sha1sum -c
  curl -fsSL --retry 3 https://cdn.modrinth.com/data/P7dR8mSH/versions/aBAd8A8F/fabric-api-0.141.7%2B1.21.11.jar -o music-api.jar
  echo "e5805026aba354802b6117cc69ec483650909a73  music-api.jar" | sha1sum -c
  curl -fsSL --retry 3 https://cdn.modrinth.com/data/TsIDHtxa/versions/w7zubtb3/music-player-extended-fabric-1.2.0%2B1.21.11.jar -o music-extended.jar
  echo "2bb4a72f5b86fbc25c5a956f5256496fe9e93667  music-extended.jar" | sha1sum -c
  mkdir -p sound/{jar,mod}
  unzip -qo music.jar 'META-INF/jars/*' -d sound/mod
  javac --release 21 -proc:none -cp "quic/classes:music-extended.jar:sound/mod/META-INF/jars/*" -d sound/jar renderer/runtime/sound/SoundTest.java
  cp renderer/runtime/sound/tone.mp3 sound/jar/
  echo '{"schemaVersion":1,"id":"soundtest","version":"1.0.0","entrypoints":{"client":["SoundTest"]}}' > sound/jar/fabric.mod.json
  (cd sound/jar && zip -qr ../../soundtest.jar .)
  # This runs on a PC's processor. For the headset's, look whether Android has all that the decoder asks for.
  unzip -qo sound/mod/META-INF/jars/lavaplayer-natives-*.jar 'natives/linux-musl-aarch64/*' -d sound
  tools="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64"
  "$tools/bin/aarch64-linux-android29-clang++" -O2 -std=c++17 -Wall -Werror -shared -fPIC -nostdlib++ renderer/runtime/musl.cpp -Wl,--no-as-needed -lm -ldl -o sound/adapter.so
  "$tools/bin/aarch64-linux-android29-clang++" -shared -fPIC -static-libstdc++ renderer/runtime/sound.cpp -laaudio -Wl,--no-undefined -o sound/jsound.so
  { for from in sound/adapter.so "$tools"/sysroot/usr/lib/aarch64-linux-android/29/lib{c,m,dl}.so; do "$tools/bin/llvm-nm" -D --defined-only --format=just-symbols "$from"; done; } | sed 's/@.*//' | sort -u > sound/there.txt
  "$tools/bin/llvm-nm" -D --undefined-only --format=just-symbols sound/natives/linux-musl-aarch64/libconnector.so | sed 's/@.*//' | grep -v '^_ITM_' | sort -u > sound/asked.txt
  echo "The decoder asks for $(wc -l < sound/asked.txt) things. Missing on the headset: $(comm -13 sound/there.txt sound/asked.txt | tr '\n' ' ')"
  test -z "$(comm -13 sound/there.txt sound/asked.txt)"
  unzip -p music-extended.jar dependencies/lavadsp-0.7.8.jar.packed > sound/pitch.jar
  unzip -qo sound/pitch.jar 'natives/linux-musl-aarch64/*' -d sound
  "$tools/bin/aarch64-linux-android29-clang++" -shared -fPIC -nostdlib++ -fno-builtin -fno-threadsafe-statics -Wall -Werror -DVOXY_NAMES renderer/runtime/musl.cpp -o sound/names.so
  # It only asks for libc.so, so what is in libm.so does not count.
  { "$tools/bin/llvm-nm" -D --defined-only --format=just-symbols "$tools/sysroot/usr/lib/aarch64-linux-android/29/libc.so" | sed 's/@.*//'; "$tools/bin/llvm-nm" -D --defined-only --format=just-symbols sound/names.so; } | sort -u > sound/all.txt
  "$tools/bin/llvm-nm" -D --undefined-only --format=just-symbols sound/natives/linux-musl-aarch64/libtimescale.so | sed 's/@.*//' | grep -vE '^_ITM_|register_frame_info' | sort -u > sound/asked.txt
  echo "The pitch library asks for $(wc -l < sound/asked.txt) things. Missing on the headset: $(comm -13 sound/all.txt sound/asked.txt | tr '\n' ' ')"
  test -z "$(comm -13 sound/all.txt sound/asked.txt)"
  file_mod
  for mod in music music-extended music-api soundtest filetest; do
    adb push "$mod.jar" "/data/local/tmp/$mod.jar"
    adb shell "run-as dev.voxyquest.voxygles sh -c 'mkdir -p app_voxyclient/demo/mods && cat > app_voxyclient/demo/mods/$mod.jar' < /data/local/tmp/$mod.jar"
  done
  adb push essential.jar /data/local/tmp/essential.jar
  adb shell "run-as dev.voxyquest.voxygles sh -c 'mkdir -p app_voxyclient/demo/mods && cat > app_voxyclient/demo/mods/essential.jar' < /data/local/tmp/essential.jar"
  adb shell "run-as dev.voxyquest.voxygles sh -c 'cat > app_voxyclient/demo/mods/quictest.jar' < /data/local/tmp/quictest.jar"
  adb shell "run-as dev.voxyquest.voxygles sh -c 'cat > app_voxyclient/demo/mods/modtest.jar' < /data/local/tmp/modtest.jar"
  game "rm -f client-timing client-history client-stage logs/latest.log"
  adb shell am start -W -n dev.voxyquest.voxygles/dev.voxyquest.runtime.Home
  sleep 3
  snapshot
  tap_label "Play demo"
  for wait in {1..150}; do
    sleep 2
    if game "cat client-timing" 2>/dev/null | grep -q "Minecraft menu ready"; then break; fi
    if (( wait>10 )) && ! adb shell pidof dev.voxyquest.voxygles:openjdk >/dev/null; then break; fi
  done
  sleep 5
  # Continue on Minecraft's welcome screen, which has none of Essential's buttons.
  adb shell input tap 640 692
  sleep 10
  adb exec-out screencap -p > essential-menu.png
  for wait in {1..30}; do
    if game "cat logs/latest.log" 2>/dev/null | grep -q "QUIC test [pf]"; then break; fi
    sleep 2
  done
  for wait in {1..30}; do
    if game "cat logs/latest.log" 2>/dev/null | grep -qE "The end|MP3 WRONG|Sound test failed"; then break; fi
    sleep 2
  done
  pick_files essential
  game "cat logs/latest.log" > essential.log || true
  game "cat window.log" || true
  grep -E "(Sound|File) test|VoxyClient files|no window for files" essential.log | cut -c1-300 || true
  grep -E "[Ee]xception|[[:space:]]at .*essential" essential.log | cut -c1-210 | head -40 || true
  grep -qE "Reloading ResourceManager: .*[ ,]essential(,|$)" essential.log
  game "cat client-timing" | grep "Minecraft menu ready"
  adb shell pidof dev.voxyquest.voxygles:openjdk >/dev/null
  # Android has neither the Discord app, which Essential looks for on its own thread, nor
  # flite, the voice of Minecraft's narrator. Both do without.
  if grep -v "Essential Thread\|flite" essential.log | grep -E "Error occurred in method|UnsatisfiedLinkError|ClassCastException"; then exit 1; fi
  # The library must be the app's own. Essential's copy for desktop computers cannot run here.
  grep -E "QUIC test|Essential uses QUIC|Essential's server" essential.log || true
  grep -q "Explicitly enabled QUIC for SPS" essential.log
  grep -q "QUIC test passed: .*with .*/app_voxyclient/native/libnetty_quiche_linux_x86_64.so" essential.log
  grep -q "Found Speakers" essential.log
  grep -q "Tone played" essential.log
  grep -q "MP3 played: tone" essential.log
  # Another pitch takes one more library.
  grep -q "MP3 played by the mod: pitch 1.0" essential.log
  grep -q "MP3 played by the mod: pitch 1.5" essential.log
  size=$(stat -c %s renderer/runtime/sound/tone.mp3)
  grep -q "File test swing: voxytone.mp3, $size bytes" essential.log
  grep -q "File test tiny: voxytone.mp3, $size bytes" essential.log
  grep -A12 "Mod test" essential.log | cut -c1-300 || true
  grep -q "Mod test passed" essential.log
  game "cat demo/config/voxytest.txt" | grep -q "from a mod"
  echo "Essential, music, files and mods verified."
  exit 0
fi
# An older version, which keeps the OpenGL renderer of the game itself, or one of the
# newest, which run on a Java of their own.
version=1.20.1
if [[ $part == newest ]]; then version=26.4.1; fi
if [[ $part == previous ]]; then version=26.3; fi
if [[ $part == second26 ]]; then version=26.2; fi
if [[ $part == first26 ]]; then version=26.1.2; fi
loader=
case $part in
  neoforge) version=1.21.1; loader=NeoForge;;
  neoforge20) loader=NeoForge;;
  forge) version=1.21.1; loader=Forge;;
  forge20) loader=Forge;;
  forge18) version=1.18.2; loader=Forge;;
  neoforge21) version=1.21.5; loader=NeoForge;;
esac
# Its loader can be picked with the version, in the library or where the mods are.
tap_label "Add version"
if [[ $part == forge18 || $part == neoforge21 ]]; then tap_label "$loader"; fi
tap_label "Minecraft $version"
adb exec-out screencap -p > dropdown.png
adb shell input swipe 640 600 640 300 300; sleep 1; snapshot
tap_label Add
sleep 1; snapshot
if [[ $part == *forge20 ]]; then tap_label Library; else tap_label Discover; fi # The same buttons are there.
if [[ -n $loader ]]; then
  # The button for the mod loader. The mods on offer change with it.
  tap_label "$loader"
  sleep 4; snapshot
  adb exec-out screencap -p > $part-mods.png
fi
tap_label Library
if [[ -n $loader ]]; then grep -q "text=\"$loader $version" screen.xml; fi
adb exec-out screencap -p > library.png
folder=app_voxyclient-$version${loader:+-${loader,,}}
if [[ $part == previous || $part == newest ]]; then
  # Nearly every mod needs Fabric API, which adds its own code to the game's list of chunks, and from
  # 26.4 on writes their blocks itself. Each of these once made every block invisible. 26.2 runs the
  # same renderer without any mod.
  if [[ $part == newest ]]; then
    url=PBs6hru1/fabric-api-0.170.1%2B26.4.1.jar sum=f12968c58ba86ada3840f3cab59db7e695974498b7aa85f7b8c759201a1f977b
  else
    url=uim1dISX/fabric-api-0.170.0%2B26.3.jar sum=b09d2387498d66f1abaf68a88ad7d26e9f59d2a3eb75e6f7c4cd25b4972ce63b
  fi
  curl -fsSL --retry 3 "https://cdn.modrinth.com/data/P7dR8mSH/versions/$url" -o fabric-api.jar
  echo "$sum  fabric-api.jar" | sha256sum -c -
  adb push fabric-api.jar /data/local/tmp/fabric-api.jar
  adb shell "run-as dev.voxyquest.voxygles sh -c 'mkdir -p $folder/demo/mods && cat > $folder/demo/mods/fabric-api.jar' < /data/local/tmp/fabric-api.jar"
fi
if [[ $part == newest ]]; then
  # Bedrock players join through Geyser, which brings its connection library only for desktop
  # computers. Open to Bedrock lets them find the world. BedrockTest.java sends data through the library.
  curl -fsSL --retry 3 https://cdn.modrinth.com/data/wKkoqHrH/versions/bnPtRElx/Geyser-Fabric-2.13.0-b1361.jar -o geyser.jar
  curl -fsSL --retry 3 https://cdn.modrinth.com/data/bWrNNfkb/versions/B2A3nP6t/Floodgate-Fabric-2.2.8-b72.jar -o floodgate.jar
  curl -fsSL --retry 3 "https://raw.githubusercontent.com/$GITHUB_REPOSITORY/fe6fb91e96d5ade6da58138613f1dfd7ef30250c/open-to-bedrock/open-to-bedrock-1.0.0.jar" -o open-to-bedrock.jar
  sha256sum -c - <<'SUMS'
8d7adc178a187f5177df33b29fb02a5bea79c18e7b451b7e73390970a5777d05  geyser.jar
9b14ec94c1a49afc6e14f20709f92781b7da9eb280ee4b62a78940a161fa0794  floodgate.jar
5da9caa43939cb7a3eb18d4e9379f86fe8e64fdad9fa75a9dafcd79b94b9c695  open-to-bedrock.jar
SUMS
  mkdir -p bedrock/{stub/net/fabricmc/api,stub/org/slf4j,classes,jar,library}
  unzip -qo geyser.jar 'META-INF/jars/libdatachannel-java-0*' -d bedrock/library
  echo 'package net.fabricmc.api;public interface ClientModInitializer{void onInitializeClient();}' > bedrock/stub/net/fabricmc/api/ClientModInitializer.java
  echo 'package org.slf4j;public interface Logger{void error(String words);}' > bedrock/stub/org/slf4j/Logger.java
  echo 'package org.slf4j;public class LoggerFactory{public static Logger getLogger(String name){return null;}}' > bedrock/stub/org/slf4j/LoggerFactory.java
  javac --release 21 -proc:none -d bedrock/classes $(find bedrock/stub -name '*.java')
  javac --release 21 -proc:none -cp "bedrock/classes:$(ls bedrock/library/META-INF/jars/*.jar)" -d bedrock/jar renderer/client/bedrock/BedrockTest.java
  echo '{"schemaVersion":1,"id":"bedrocktest","version":"1.0.0","entrypoints":{"client":["BedrockTest"]}}' > bedrock/jar/fabric.mod.json
  (cd bedrock/jar && zip -qr ../../bedrocktest.jar .)
  for mod in geyser floodgate open-to-bedrock bedrocktest; do
    adb push $mod.jar /data/local/tmp/$mod.jar
    adb shell "run-as dev.voxyquest.voxygles sh -c 'cat > $folder/demo/mods/$mod.jar' < /data/local/tmp/$mod.jar"
  done
fi
if [[ $part == previous ]]; then
  # A mod with a TrueType font. Without FreeType the game failed to load and left VR without textures.
  mkdir -p testfont/assets/testfont/font
  adb pull /system/fonts/DroidSansMono.ttf testfont/assets/testfont/font/words.ttf
  echo '{"schemaVersion":1,"id":"testfont","version":"1.0.0"}' > testfont/fabric.mod.json
  echo '{"providers":[{"type":"ttf","file":"testfont:words.ttf","size":11,"oversample":4}]}' > testfont/assets/testfont/font/words.json
  (cd testfont && zip -qr ../testfont.jar .)
  adb push testfont.jar /data/local/tmp/testfont.jar
  adb shell "run-as dev.voxyquest.voxygles sh -c 'cat > $folder/demo/mods/testfont.jar' < /data/local/tmp/testfont.jar"
  # The files of a mod, this time with Java 25.
  file_mod
  adb push filetest.jar /data/local/tmp/filetest.jar
  adb shell "run-as dev.voxyquest.voxygles sh -c 'cat > $folder/demo/mods/filetest.jar' < /data/local/tmp/filetest.jar"
fi
if [[ $part == neoforge ]]; then
  # Lets Bedrock players in, with Geyser and ViaProxy inside the game.
  adb push bedrock-mods/bedrock-bridge-neoforge-1.21.1.jar /data/local/tmp/bridge.jar
  adb shell "run-as dev.voxyquest.voxygles sh -c 'mkdir -p $folder/demo/mods && cat > $folder/demo/mods/bridge.jar' < /data/local/tmp/bridge.jar"
fi
tap_label "Play demo"
if [[ $part == forge ]]; then
  # The player looks at something else while it loads. The window is gone when the game wants to draw.
  sleep 6
  adb shell input keyevent KEYCODE_HOME
  for wait in {1..120}; do
    sleep 2
    if game "cat client-history" 2>/dev/null | grep -q "^GLES ready"; then break; fi
  done
  game "cat client-history" | grep "^GLES ready"
  adb shell monkey -p dev.voxyquest.voxygles -c android.intent.category.LAUNCHER 1
fi
# Forge also makes its game jar first.
tries=150
if [[ -n $loader ]]; then tries=300; fi
for (( wait=0; wait<tries; wait++ )); do
  sleep 2
  if game "cat client-timing" 2>/dev/null | grep -q "Minecraft menu ready"; then break; fi
  # Nothing comes after a crash.
  if (( wait>20 )) && ! adb shell pidof dev.voxyquest.voxygles:openjdk >/dev/null; then break; fi
done
sleep 8
snapshot
adb exec-out screencap -p > $part-welcome.png
read -r px py < <(python3 renderer/client/tap.py)
adb shell input tap "$px" "$py"
sleep 6
adb exec-out screencap -p > $part-menu.png
if [[ $part == previous ]]; then
  pick_files previous
  size=$(stat -c %s renderer/runtime/sound/tone.mp3)
  game "cat client-timing" | grep "File window" || true
  game "cat logs/latest.log" > files.log
  grep "File test" files.log | cut -c1-300 || true
  grep -q "File test swing: voxytone.mp3, $size bytes" files.log
  grep -q "File test tiny: voxytone.mp3, $size bytes" files.log
  snapshot
fi
read -r px py < <(python3 renderer/client/tap.py $(if [[ $part == neoforge || $part == neoforge21 ]]; then echo higher; else echo world; fi))
# With a mouse this time.
adb shell input mouse tap "$px" "$py"
for wait in {1..150}; do
  sleep 2
  if game "cat logs/latest.log" 2>/dev/null | grep -q "joined the game"; then break; fi
done
sleep 25
adb exec-out screencap -p > $part-world.png
game "cat client-history" > $part-history.txt || true
game "cat logs/latest.log" > $part.log || true
grep -E "OpenGL for mods|VoxyGL|failed|ERROR:" $part-history.txt $part.log | cut -c1-240 | head -30 || true
grep -E "[Ee]xception|[[:space:]]at " $part.log | cut -c1-210 | head -30 || true
# 26.4.1 has no Vivecraft yet, so there is only the window to look at.
if [[ $version == 26.4.1 ]]; then
  read -r px py < <(python3 renderer/client/tap.py continue)
  adb shell input tap "$px" "$py"
  sleep 6
  adb exec-out screencap -p > $part-world.png
  adb exec-out screencap > left.raw
  python3 renderer/client/window.py left.raw left.ppm
else
  look 0 0 $part-vr.png
fi
grep -Fxq "Starting Minecraft $version demo" $part-history.txt
grep -q "joined the game" $part.log
if [[ $part == newest ]]; then grep -q "[[:space:]]- fabric-api " $part.log; fi
if [[ $part == previous ]]; then
  grep -q "[[:space:]]- fabric-api " $part.log
  grep -q "[[:space:]]- testfont " $part.log
  if grep "Caught error loading resourcepacks" -A12 $part.log; then exit 1; fi
fi
if grep -E "Pipeline .*failed|Game crashed" $part-history.txt $part.log; then exit 1; fi
adb shell pidof dev.voxyquest.voxygles:openjdk >/dev/null
python3 renderer/client/ground.py left.ppm
if [[ $version != 26.4.1 ]]; then
  # The headset may change its lenses during play. The picture has to follow.
  mv left.ppm before.ppm
  look 0 "0 .15" $part-lens.png
  python3 renderer/client/lens.py before.ppm left.ppm
fi
if [[ -n $loader ]]; then
  # The list of classes that comes with the app has to be of use, see Preload.java.
  game "cat client-timing" | grep "classes" || true
  game "cat client-timing" | grep -Eq "Loaded [0-9]{4} of [0-9]+ classes ahead"
fi
# Every loader has to open the sound device, and find the files that it asks for.
grep -E "OpenAL initialized|Sound engine started|Error starting SoundSystem" $part.log || true
game "cat sound.log openal.log" || true
grep -q "Sound engine started" $part.log
if [[ $part == newest ]]; then
  game "touch demo/bedrock-go"
  for wait in {1..60}; do
    sleep 2
    game "cat logs/latest.log" > bedrock.log
    if grep -Eq "Bedrock test failed|Showing .* to Bedrock players|Could not show|could not be reached" bedrock.log; then break; fi
  done
  sleep 3
  adb exec-out screencap -p > bedrock-world.png
  grep -E "Bedrock|[Gg]eyser|juice" bedrock.log | cut -c1-240 | head -60
  adb shell dumpsys wifi | grep -i -A4 "multicast" | head -20 || true
  # The one of the app, and not one that Geyser brought.
  grep -q "Library: /data/.*/$folder/native/libdatachannel-java.so" bedrock.log
  grep -q "Sent 100000 bytes there and back: the same" bedrock.log
  grep -q "World opened: true" bedrock.log
  grep -q 'Showing .* to Bedrock players on this network' bedrock.log
  adb logcat -d -s VoxySetup | grep "Listening for Bedrock players"
  adb shell dumpsys wifi | grep -q "VoxyQuest Bedrock"
  adb shell pidof dev.voxyquest.voxygles:openjdk >/dev/null
  # Once more with a horror mod and Hydraulic, which turns its monsters into ones for Bedrock.
  curl -fsSL --retry 3 https://cdn.modrinth.com/data/1kP3RkHq/versions/vrMntFwx/void_horrors_fabric-26.4.1-3.1.1.jar -o horrors.jar
  curl -fsSL --retry 3 https://cdn.modrinth.com/data/8BmcQJ2H/versions/bIvIVKMZ/geckolib-fabric-26.4.1-5.6.jar -o geckolib.jar
  sha256sum -c - <<'SUMS'
7166f3657a3de03b7543563bf1962b0a669548720ece1e06745f55340adcb30e  horrors.jar
e8d4e9e1bb10521a3f78158755da56f212693827be190df2bb3da2fac5f31a3f  geckolib.jar
SUMS
  cp bedrock-mods/hydraulic-fabric-144-voxyquest.jar hydraulic.jar
  adb shell am force-stop dev.voxyquest.voxygles
  for mod in horrors geckolib hydraulic; do
    adb push $mod.jar /data/local/tmp/$mod.jar
    adb shell "run-as dev.voxyquest.voxygles sh -c 'cat > $folder/demo/mods/$mod.jar' < /data/local/tmp/$mod.jar"
  done
  game "rm -f client-timing client-history client-stage logs/latest.log demo/bedrock-go"
  adb shell am start -W -n dev.voxyquest.voxygles/dev.voxyquest.runtime.Home
  sleep 3
  snapshot
  tap_label "Play demo"
  for wait in {1..150}; do
    sleep 2
    if game "cat client-timing" 2>/dev/null | grep -q "Minecraft menu ready"; then break; fi
    if (( wait>20 )) && ! adb shell pidof dev.voxyquest.voxygles:openjdk >/dev/null; then break; fi
  done
  sleep 8
  adb exec-out screencap -p > horror-menu.png
  # Minecraft's welcome screen comes again when it was not finished.
  read -r px py < <(python3 renderer/client/tap.py world)
  adb shell input tap "$px" "$py"
  game "touch demo/bedrock-go"
  for wait in {1..150}; do
    sleep 2
    game "cat logs/latest.log" > horror.log 2>/dev/null || true
    if grep -Eq "Bedrock test failed|Showing .* to Bedrock players|Could not show|could not be reached" horror.log; then break; fi
  done
  sleep 3
  adb exec-out screencap -p > horror-world.png
  grep -E "void_horrors|custom (blocks|items|entities)|World opened|Showing|ydraulic.*(ERROR|WARN)|Error processing" horror.log | cut -c1-240 | head -60
  grep -E "[Ee]xception|LinkageError|UnsatisfiedLink|NoClassDef" horror.log | sort | uniq -c | head -20 || true
  grep -q "GeckoLib entities to convert: 9 in mod void_horrors" horror.log
  grep -Eq "Registered 9 custom entities" horror.log
  grep -q "World opened: true" horror.log
  grep -q 'Showing .* to Bedrock players on this network' horror.log
  # Not every LinkageError: Minecraft itself always asks for a narrator and a system library that Android has not.
  if grep -E "Failed to (convert|export|pre-process)|Error processing" horror.log; then exit 1; fi
  adb shell pidof dev.voxyquest.voxygles:openjdk >/dev/null
fi
if [[ $part == neoforge ]]; then
  # The button is in the corner of the pause menu, whatever the size of the menus is.
  snapshot
  read -r right top < <(python3 -c "import re
from xml.etree import ElementTree
view=ElementTree.parse('screen.xml').find(\".//node[@content-desc='Minecraft desktop']\")
x,y,r,b=map(int,re.findall(r'\d+',view.get('bounds')));print(r,y)")
  adb shell input keyevent KEYCODE_ESCAPE
  sleep 3
  adb exec-out screencap -p > bridge-pause.png
  for scale in 1 2 3 4; do
    adb shell input tap $((right-64*scale)) $((top+14*scale))
    sleep 3
    game "cat logs/latest.log" > bridge.log
    if grep -q "Published\|Bedrock Bridge\|Starting the translator" bridge.log; then break; fi
  done
  for wait in {1..120}; do
    sleep 2
    game "cat logs/latest.log" > bridge.log
    if grep -q "Bedrock players" bridge.log; then break; fi
  done
  adb exec-out screencap -p > bridge-world.png
  grep -E "Bedrock|Geyser|ViaProxy|translator" bridge.log | cut -c1-220 | head -60 || true
  game "ls -la demo/bedrock demo/bedrock/plugins/Geyser" || true
  game "cat demo/bedrock/logs/latest.log" | sed 's/\x1b\[[0-9;]*m//g' | cut -c1-220 | head -80 || true
  grep -q "Bedrock players on your network can now join" bridge.log
fi
if [[ $part == older ]]; then
  # A crash in native code has to leave a note, see crash.h.
  crashed=$(adb shell pidof dev.voxyquest.voxygles:openjdk | tr -d '\r')
  adb shell "run-as dev.voxyquest.voxygles kill -11 $crashed"
  sleep 4
  if adb shell pidof dev.voxyquest.voxygles:openjdk | grep -q "$crashed"; then echo "Still running"; exit 1; fi
  game "cat native-crash.log" | tee crash-note.txt
  grep -q "^Signal 11" crash-note.txt
  grep -q "^Last graphics call gl" crash-note.txt
fi
echo "Minecraft $version verified."
