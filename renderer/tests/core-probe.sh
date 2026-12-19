#!/usr/bin/env bash
set -euo pipefail
cd "$1"
# Trace how the release client creates a window and installs its graphics device.
for type in gfj fyk com.mojang.blaze3d.systems.RenderSystem; do
  javap -p -c -classpath client.jar "$type" > "$type.txt"
  grep -E 'Method (org/lwjgl/glfw/GLFW\.|com/mojang/blaze3d/systems/RenderSystem\.(init|setup)|fxe\.|fyk\.)' "$type.txt" | cut -d/ -f3- | sort -u | head -100 || true
done
