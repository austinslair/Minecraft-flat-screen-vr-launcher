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

# Trace a bounded sample of uploads and animated copies into large atlases.
p=Path('renderer/client/Transfers.java')
s=p.read_text().replace('    private boolean verified;', '''    private boolean verified;
    private static int uploads,copies,clears;
    private static void trace(String line){
        try{ ClientEntry.stage("GLES atlas "+line); }catch(Exception e){throw new IllegalStateException(e);}
    }''')
s=s.replace('        if(level>=texture(t).physicalLevels)', '''        if(level==0 && t.getWidth(0)==2048 && channels==4 && uploads++<5){
            trace("upload "+id+" "+t.getLabel()+" at "+x+","+y+" size "+width+"x"+height+" center "+Integer.toHexString(data.getInt(4*((height/2)*stride+width/2))));
        }
        if(level>=texture(t).physicalLevels)''')
s=s.replace('        if(src==dst || src.getFormat()', '''        if(level==0 && (src.getWidth(0)==2048||dst.getWidth(0)==2048) && copies++<4)
            trace("copy "+texture(src).id+" "+sx+","+sy+" to "+texture(dst).id+" "+dx+","+dy+" size "+w+"x"+h);
        if(src==dst || src.getFormat()''')
s=s.replace('        if(!Gles.clear(','''        if(t!=null && t.getWidth(0)==2048 && clears++<4) trace("clear "+texture(t).id+" "+t.getLabel()+" "+color);
        if(!Gles.clear(''')
p.write_text(s)

p=Path('renderer/client/Pass.java')
s=p.read_text().replace('    private int fbo;', '''    private int fbo;
    private boolean atlas;
    private static int begins, draws, scissors;''').replace('        fbo=Gles.beginPass', '''        atlas=c.getLabel().contains("atlas/blocks") && cm==0;
        if(atlas && begins++<6) stage("GLES atlas pass "+begins+" "+c.id+" clear "+clear+" "+c.getWidth(cm)+"x"+c.getHeight(cm));
        fbo=Gles.beginPass''').replace('        int error=Gles.draw', '''        if(atlas && draws++<5){
            stage("GLES atlas draw "+draws+" "+pipeline.getLocation()+" "+mode+" "+first+" "+count+" "+instances+" "+uniforms.keySet());
            var slice=uniforms.get("SpriteAnimationInfo");
            var data=Gles.map(encoder.buffer(slice).id,slice.offset(),slice.length(),true,false).order(java.nio.ByteOrder.nativeOrder());
            var out=new StringBuilder("GLES atlas matrix "+draws+" "+slice.offset()+" "+slice.length()+" ");
            for(int k=0;k<data.capacity();k+=4) out.append(data.getFloat(k)).append(" ");
            Gles.unmap(encoder.buffer(slice).id);
            stage(out.toString());
            for(var e:textures.entrySet()){
                var v=e.getValue().view;
                var pix=java.nio.ByteBuffer.allocateDirect(4);
                var tmp=Gles.texture(0x8058,1,1,1,1,false);
                Gles.blit(target(v).id,tmp,0,0,6,6,0,0,1,1,false);
                Gles.readPixel(tmp,pix);
                Gles.releaseTexture(tmp);
                stage("GLES atlas pixel "+draws+" "+Integer.toHexString(pix.getInt(0))+" cull "+pipeline.isCull()+" depth "+pipeline.getDepthTestFunction()+" mask "+pipeline.isWriteColor());
                prepare(0);
                stage("GLES atlas source "+draws+" "+e.getKey()+" "+v.texture().getLabel()+" "+v.baseMipLevel()+" "+v.texture().getWidth(0)+"x"+v.texture().getHeight(0));
            }
        }
        int error=Gles.draw''').replace('check();Gles.scissor(x,y,w,h);','check();if(atlas && scissors++<3) stage("GLES atlas scissor "+x+" "+y+" "+w+" "+h);Gles.scissor(x,y,w,h);')
s=s.replace('        if(error!=0)', '''        if(atlas && draws<=5){
            var pix=java.nio.ByteBuffer.allocateDirect(4);
            var tmp=Gles.texture(0x8058,1,1,1,1,false);
            var slice=uniforms.get("SpriteAnimationInfo");
            var data=Gles.map(encoder.buffer(slice).id,slice.offset(),slice.length(),true,false).order(java.nio.ByteOrder.nativeOrder());
            int x=(int)data.getFloat(112)+22,y=(int)data.getFloat(116)+22;
            Gles.unmap(encoder.buffer(slice).id);
            for(int trial=0;trial<3;trial++){
                if(trial>0){
                    prepare(0);
                    if(trial==1) Gles.uniform(programs.compile(pipeline,null).location("SpriteAnimationInfo",true),encoder.buffer(slice).id,slice.offset(),144);
                    if(trial==2) Gles.uniform(programs.compile(pipeline,null).location("SpriteAnimationInfo",true),encoder.buffer(slice).id,slice.offset(),slice.length());
                    Gles.draw(mode,buffer,bytes,first,count,instances);
                }
                Gles.blit(atlasId,tmp,0,0,x,y,0,0,1,1,false);
                Gles.readPixel(tmp,pix);
                stage("GLES atlas result "+draws+" trial "+trial+" "+Integer.toHexString(pix.getInt(0))+" "+x+" "+y+" indexed "+buffer+" "+bytes);
            }
            Gles.releaseTexture(tmp);
        }
        if(error!=0)''')
s=s.replace('private boolean atlas;', 'private boolean atlas; private int atlasId;').replace('atlas=c.getLabel()', 'atlasId=c.id;atlas=c.getLabel()')
p.write_text(s)
