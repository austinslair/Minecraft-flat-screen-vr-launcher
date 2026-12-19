#!/usr/bin/env bash
# Use only the jars permitted by the on-device installer in a disposable process.
set -euo pipefail
cd "$1"
mkdir -p standalone/game
cp=client.jar
for f in *.jar; do
    case "$f" in client.jar|*natives-*|*transport-native-*) continue;; esac
    cp="$cp:$f"
done
result=0
timeout 70s java -Djava.awt.headless=true -Xmx1024m -XX:ActiveProcessorCount=4 -cp "$cp" \
  net.minecraft.client.main.Main --demo --version 1.21.11 --gameDir "$PWD/standalone/game" \
  --assetsDir "$PWD/assets" --assetIndex "$(cat asset-id)" --accessToken 0 \
  --username VoxyTest --width 854 --height 480 > standalone/startup.log 2>&1 || result=$?
echo "Standalone process status $result"
grep -E 'Error|Exception| at |^\s+at |LWJGL|[Ll]ibrary|Backend' standalone/startup.log | cut -c1-200 | tail -60 || true
grep -E '^com.mojang.blaze3d.*(GlDevice|GpuDevice|Window|RenderSystem|Backend|GlBackend) ->' client.map
javap -classpath client.jar -p -c net.minecraft.client.main.Main | grep -E 'Method (org/lwjgl|com/mojang/blaze3d|[a-z]+\.)' | head -60
