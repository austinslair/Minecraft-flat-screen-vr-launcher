"""CI-only split-screen diagnostics. Never applied to launcher builds."""
from pathlib import Path
p=Path('renderer/client/Programs.java')
s=p.read_text().replace('                int id=Gles.link(es(variant.vertex,defines),es(variant.fragment,defines),','''                String vs=es(variant.vertex,defines),fs=es(variant.fragment,defines);
                if(pipeline.getLocation().toString().endsWith("_terrain")){
                    ClientEntry.stage("GLES variant "+pipeline.getLocation()+" "+pipeline.getVertexShader());
                    vs=vs.replaceFirst("void +main *[(] *[)]", "out vec4 dbgColor; out vec2 dbgTex; out vec2 dbgLight; void originalMain()")
                        +"\\nvoid main(){originalMain();dbgTex=UV0;dbgColor=Color;dbgLight=vec2(UV2)/256.0;}";
                    fs="""
                        #version 300 es
                        precision highp float;
                        uniform highp sampler2D Sampler0;
                        uniform highp sampler2D Sampler2;
                        in vec4 dbgColor;
                        in vec2 dbgTex;
                        in vec2 dbgLight;
                        out vec4 frag;
                        void main(){
                            vec4 a=textureLod(Sampler0,dbgTex,0.0);
                            
                            vec3 light=texture(Sampler2,clamp(dbgLight+0.03125,0.03125,0.96875)).rgb;
                            vec2 screen=gl_FragCoord.xy/vec2(854.0,480.0);
                            vec4 atlas=texelFetch(Sampler0,ivec2(fract(screen*vec2(4.0,1.0))*vec2(textureSize(Sampler0,0))),0);
                            frag=vec4(screen.x<0.25?a.rgb:screen.x<0.5?atlas.rgb:screen.x<0.75?vec3(dbgTex,0.0):light,1.0);
                        }
                        """;
                }
                int id=Gles.link(vs,fs,''')
p.write_text(s)
p=Path('renderer/client/Pass.java')
s=p.read_text().replace('    private void prepare(int base){','''    private static int samples;
    private void prepare(int base){''').replace('        int slot=0;', '''        if(terrainPass && terrainFrames==24 && samples++<8) {
            var v=Gles.map(encoder.buffer(vertex.slice()).id,0,32,true,false).order(java.nio.ByteOrder.nativeOrder());
            stage("GLES vertex "+samples+" "+v.getFloat(0)+" "+v.getFloat(4)+" "+v.getFloat(8)+" color "+v.getInt(12)+" uv "+v.getFloat(16)+" "+v.getFloat(20)+" light "+v.getShort(24)+" "+v.getShort(26));
            Gles.unmap(encoder.buffer(vertex.slice()).id);
            if(samples==1){
                var tex=target(textures.get("Sampler0").view);
                int scratch=Gles.texture(0x8058,1,1,1,1,false);
                var pixel=java.nio.ByteBuffer.allocateDirect(4);
                for(int[] xy:new int[][]{{260,956},{1612,252},{1164,1132},{256,960},{1620,260},{1172,1140}}){
                    if(!Gles.blit(tex.id,scratch,0,0,xy[0],xy[1],0,0,1,1,false)||!Gles.readPixel(scratch,pixel)) throw new IllegalStateException("Atlas readback");
                    stage("GLES atlas "+tex.getLabel()+" "+tex.id+" levels "+tex.getMipLevels()+" "+xy[0]+" "+xy[1]+" "+Integer.toHexString(pixel.getInt(0)));
                }
                Gles.releaseTexture(scratch);
            }
            for(var u:uniforms.entrySet()){
                var slice=u.getValue();
                if(!u.getKey().matches("Globals|ChunkSection")) continue;
                int b=encoder.buffer(slice).id;
                var data=Gles.map(b,slice.offset(),slice.length(),true,false).order(java.nio.ByteOrder.nativeOrder());
                StringBuilder line=new StringBuilder("GLES probe "+samples+" "+u.getKey()+" ");
                for(int off=u.getKey().equals("Globals")?0:64;off<data.capacity();off+=4){
                    int value=data.getInt(off);
                    if(Math.abs(value)<100000) line.append(value); else line.append(data.getFloat(off));
                    line.append(" ");
                }
                Gles.unmap(b);
                stage(line.toString());
            }
        }
        int slot=0;''')
p.write_text(s)

import zipfile
with zipfile.ZipFile('build/client/client.jar') as z:
    for name in z.namelist():
        if name.endswith(('/terrain.fsh','/terrain.vsh','/chunksection.glsl','/globals.glsl')):
            for line in z.read(name).decode().splitlines():
                if any(x in line for x in ['texture','Sampler','Color','Pos','Offset','Matrix','layout','uniform']): print('Contract',line)


p=Path('renderer/client/Programs.java')
s=p.read_text().replace('                int id=Gles.link(vs,fs,','''                if(pipeline.getLocation().toString().endsWith("/animate_sprite_blit")){
                    ClientEntry.stage("GLES atlas blit enabled");
                    vs="""
                        #version 300 es
                        precision highp float;
                        precision highp int;
                        layout(std140) uniform SpriteAnimationInfo {mat4 proj; mat4 sprite; vec2 pad; int level;};
                        out vec2 uv;
                        flat out int mip;
                        void main(){
                            int id=gl_VertexID & 7;
                            vec2 corner=vec2(id==1||id>=4?1.0:0.0,id==2||id==3||id==5?1.0:0.0);
                            vec4 p=proj*(sprite*vec4(corner,0.0,1.0));
                            gl_Position=vec4(p.xy,0.0,1.0);
                            uv=mix(-pad,1.0+pad,corner);
                            mip=level;
                        }
                        """;
                    fs="""
                        #version 300 es
                        precision highp float;
                        precision highp int;
                        uniform highp sampler2D Sprite;
                        in vec2 uv;
                        flat in int mip;
                        out vec4 frag;
                        void main(){frag=textureLod(Sprite,uv,float(mip));}
                        """;
                }
                int id=Gles.link(vs,fs,''')
assert 'atlas blit enabled' in s
p.write_text(s)
