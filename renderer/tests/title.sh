#!/usr/bin/env bash
set -euo pipefail
source_dir="$(cd "$(dirname "$0")" && pwd)"
cd "$1"
mkdir game
printf 'onboardAccessibility:false\n' > game/options.txt
exports="--add-exports=java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED"
javac "$exports" -proc:none -cp '.:*' -d probe "$source_dir/TitleFrame.java" "$source_dir/TitleProbe.java" "$source_dir/FrameTimes.java" "$source_dir/WorldProbe.java" "$source_dir/SectionProbe.java"
echo 'Premain-Class: dev.voxyquest.tests.TitleProbe' > probe.mf
jar cfm probe.jar probe.mf -C probe .
export EGL_PLATFORM=surfaceless LIBGL_ALWAYS_SOFTWARE=1 ALSOFT_DRIVERS=null
timeout 360s xvfb-run -a java "$exports" -Xmx3G -javaagent:probe.jar -cp '.:*' \
  net.minecraft.client.main.Main --demo --version 1.21.11 --gameDir "$PWD/game" \
  --assetsDir "$PWD/assets" --assetIndex "$(cat asset-id)" --accessToken 0 \
  --username VoxyTest --width 854 --height 480
test -f world.ready
