#!/usr/bin/env bash
# Record public signatures of the pinned graphics API for both Android ABIs.
set -euo pipefail
jar="$1"
javap -classpath "$jar" -protected \
    com.mojang.blaze3d.systems.GpuDevice com.mojang.blaze3d.systems.CommandEncoder \
    com.mojang.blaze3d.buffers.GpuBuffer com.mojang.blaze3d.textures.{GpuTexture,GpuTextureView,AddressMode,FilterMode,TextureFormat} \
    fzf fyy
javap -classpath "$jar" -p -c com.mojang.blaze3d.systems.RenderSystem | grep -A26 'void initRenderer('
