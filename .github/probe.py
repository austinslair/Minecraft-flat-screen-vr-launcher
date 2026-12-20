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
                            frag=vec4(gl_FragCoord.x<285.0?a.rgb:gl_FragCoord.x<570.0?a.rgb*dbgColor.rgb*light:vec3(dbgLight,1.0),1.0);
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
        if name.endswith(('/terrain.vsh','/chunksection.glsl','/globals.glsl')):
            for line in z.read(name).decode().splitlines():
                if any(x in line for x in ['Pos','Offset','Matrix','layout','uniform']): print('Contract',line)
