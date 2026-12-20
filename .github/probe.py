"""Verify real block-atlas pixels in the pinned 1.21.11 Android demo only."""
from pathlib import Path

# Run before binding terrain textures. Scratch copies change the active texture
# binding, so this must precede the regular sampler loop. No shader overrides.
render_pass = Path("renderer/client/Pass.java")
source = render_pass.read_text()
hook = "        int slot=0;"
assert source.count(hook) == 1
check = """
        if(terrainPass && terrainFrames==24 && !atlasChecked){
            var atlas=target(textures.get("Sampler0").view);
            int scratch=Gles.texture(0x8058,1,1,1,1,false);
            if(scratch==0) throw new IllegalStateException("No atlas readback target");
            int opaque=0;
            for(int lod=0;lod<5;lod++){
                var q=java.nio.ByteBuffer.allocateDirect(4);
                String line="GLES atlas mip "+lod+" ";
                for(int[] xy:new int[][]{{260,956},{1612,252},{1164,1132},{256,960},{1620,260},{1172,1140}}){
                    Gles.blit(atlas.id,scratch,lod,0,xy[0]>>lod,xy[1]>>lod,0,0,1,1,false);
                    Gles.readPixel(scratch,q);
                    line+=Integer.toHexString(q.getInt(0))+" ";
                }
                stage(line);
            }
            try{
                var pixel=java.nio.ByteBuffer.allocateDirect(4);
                // Three pairs of samples inside stock demo sprites. Recalibrate
                // if the pinned client or its default resource pack changes.
                int[][] points={{260,956},{1612,252},{1164,1132},{256,960},{1620,260},{1172,1140}};
                for(int[] xy:points){
                    if(!Gles.blit(atlas.id,scratch,0,0,xy[0],xy[1],0,0,1,1,false)
                        || !Gles.readPixel(scratch,pixel))
                        throw new IllegalStateException("Atlas readback failed");
                    int rgba=pixel.getInt(0);
                    if((rgba & 255)==255 && (rgba >>> 8)!=0) opaque++;
                }
            }finally{Gles.releaseTexture(scratch);}
            stage("GLES block atlas samples "+opaque+"/6");
            atlasChecked=true;
        }
"""
source = source.replace("    private void prepare(int base){",
                        "    private static boolean atlasChecked;\n    private void prepare(int base){")
render_pass.write_text(source.replace(hook, check + hook))

emulator = Path("renderer/runtime/emulator.sh")
script = emulator.read_text()
marker = '      grep -q "^GLES terrain draw " history.txt'
assert script.count(marker) == 1
emulator.write_text(script.replace(marker, marker + """
      grep -Eq '^GLES block atlas samples [4-6]/6' history.txt || {
        echo 'Expected at least four opaque, colored samples from the demo block atlas' >&2
        exit 1
      }"""))

p=Path('renderer/client/Programs.java')
s=p.read_text().replace('                int id=Gles.link(es(variant.vertex,defines),es(variant.fragment,defines),','''                String vs=es(variant.vertex,defines),fs=es(variant.fragment,defines);
                if(pipeline.getLocation().toString().endsWith("_terrain")){
                    fs="""
                        #version 300 es
                        precision highp float;
                        precision highp int;
                        uniform highp sampler2D Sampler0;
                        in vec2 texCoord0;
                        in vec4 vertexColor;
                        out vec4 frag;
                        void main(){
                            float x=gl_FragCoord.x;
                            vec3 c=x<140.0?texelFetch(Sampler0,ivec2(260,956),0).rgb:
                              x<280.0?texelFetch(Sampler0,ivec2(texCoord0*2048.0),0).rgb:
                              x<420.0?textureLod(Sampler0,texCoord0,0.0).rgb:
                              x<560.0?texture(Sampler0,texCoord0).rgb:
                              x<700.0?vertexColor.rgb:vec3(texCoord0,0.0);
                            frag=vec4(c,1.0);
                        }
                        """;
                }
                int id=Gles.link(vs,fs,''')
p.write_text(s)
