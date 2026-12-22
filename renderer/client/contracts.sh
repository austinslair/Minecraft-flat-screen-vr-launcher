#!/usr/bin/env bash
# Record public signatures of the pinned graphics API for both Android ABIs.
set -euo pipefail
jar="$1"
javap -classpath "$jar" -protected \
    com.mojang.blaze3d.systems.GpuDevice com.mojang.blaze3d.systems.CommandEncoder \
    com.mojang.blaze3d.buffers.GpuBuffer com.mojang.blaze3d.textures.{GpuTexture,GpuTextureView,AddressMode,FilterMode,TextureFormat} \
    fzf fyy fyh 'fyh$a' com.mojang.blaze3d.buffers.GpuBufferSlice 'com.mojang.blaze3d.buffers.GpuBuffer$MappedView'
javap -classpath "$jar" -p -c com.mojang.blaze3d.systems.RenderSystem | grep -A26 'void initRenderer('
javap -classpath "$jar" -p -c ilc | grep -E 'GpuTexture|CommandEncoder|fyh\.' 
javap -classpath "$jar" -protected com.mojang.blaze3d.pipeline.{RenderPipeline,CompiledRenderPipeline} com.mojang.blaze3d.systems.RenderPass 'com.mojang.blaze3d.systems.RenderPass$a' com.mojang.blaze3d.vertex.{VertexFormat,VertexFormatElement} com.mojang.blaze3d.shaders.ShaderType com.mojang.blaze3d.buffers.GpuFence
javap -classpath "$jar" -protected 'com.mojang.blaze3d.vertex.VertexFormat$a' 'com.mojang.blaze3d.vertex.VertexFormat$b' 'com.mojang.blaze3d.systems.RenderPass$b' com.mojang.blaze3d.pipeline.BlendFunction com.mojang.blaze3d.platform.DepthTestFunction
# The panorama does not write alpha. gpu.cpp must present an opaque window.
panorama=$(python3 - "$jar" <<'PY'
import sys,zipfile
with zipfile.ZipFile(sys.argv[1]) as z:
    for n in z.namelist():
        if n.endswith('.class') and b'pipeline/panorama' in z.read(n): print(n[:-6]);break
PY
)
javap -classpath "$jar" -p -c "$panorama" | grep -A24 'String pipeline/panorama'
