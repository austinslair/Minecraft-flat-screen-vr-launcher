"""Verify real block-atlas pixels in the pinned 1.21.11 Android demo only."""
from pathlib import Path
import os,subprocess
# Exercise Vivecraft on the earlier game APIs before enabling their profiles.
older=Path("renderer/client/QuestLoop.java")
original=older.read_text()
stereo="""
            if(java.nio.file.Files.exists(java.nio.file.Path.of("profile-stereo"))){
                float[] poses=new float[61];
                poses[1]=1.62f;poses[6]=1;
                for(int i=0;i<2;i++){
                    int o=7+i*11;
                    poses[o]=(i==0?-.032f:.032f);poses[o+1]=1.62f;poses[o+6]=1;
                    poses[o+7]=-.8f;poses[o+8]=.8f;poses[o+9]=-.8f;poses[o+10]=.8f;
                    int k=29+i*8;
                    poses[k]=1;poses[k+1]=i==0?.24f:-.24f;
                    poses[k+2]=1.2f;poses[k+3]=-.3f;poses[k+7]=1;
                }
                if(!FRAME.valid()) ClientEntry.stage("Starting Vivecraft stereo check");
                long[] pair;
                float[] controls=new float[16];
                controls[0]=1;
                try{pair=render(384,384,poses,controls);}
                catch(Throwable err){
                    ClientEntry.stage("GLES Vivecraft test failure "+err);
                    for(var at:err.getStackTrace()) ClientEntry.stage("GLES at "+at);
                    throw err;
                }
                if(((net.minecraft.class_310)client).field_1724==null || ++worldFrames<20) return;
                if(pair==null || pair[0]>>>32==0 || pair[1]>>>32==0 || pair[0]>>>32==pair[1]>>>32)
                    throw new AssertionError("Invalid Vivecraft stereo pair");
                int sample=Gles.texture(0x8058,1,1,1,1,false);
                var pixel=java.nio.ByteBuffer.allocateDirect(4);
                try{
                    for(long packed:pair){
                        int nonBlack=0;
                        for(int y=64;y<384;y+=64) for(int x=64;x<384;x+=64){
                            if(!Gles.blit((int)(packed>>>32),sample,0,0,x,y,0,0,1,1,false) ||
                               !Gles.readPixel(sample,pixel)) throw new AssertionError("Eye readback failed");
                            if((pixel.get(0)|pixel.get(1)|pixel.get(2))!=0) nonBlack++;
                        }
                        ClientEntry.stage("GLES eye pixels "+nonBlack+"/25");
                        if(nonBlack==0) throw new AssertionError("Black Vivecraft eye");
                    }
                }finally{Gles.releaseTexture(sample);}
                ClientEntry.stage("GLES profile stereo verified");
                java.nio.file.Files.deleteIfExists(java.nio.file.Path.of("profile-stereo"));
                return;
            }
"""
try:
    older.write_text(original.replace('private static boolean advance;', 'private static boolean advance; private static int worldFrames;')
        .replace('            if(!Gles.xrFrame()){',stereo+'            if(!Gles.xrFrame()){'))
    for mc in ("1.21.10","1.21.8"):
        subprocess.run(["python3","renderer/client/profiles.py",mc,os.environ["ABI"]],check=True)
finally:
    older.write_text(original)
subprocess.run(['python3','.github/named_vr.py'],check=True)

# Run before binding terrain textures. Scratch copies change the active texture
# binding, so this must precede the regular sampler loop. No shader overrides.
render_pass = Path("renderer/client/Pass.java")
source = render_pass.read_text()
# Verify the optimized path actually runs in a world, not just that it builds.
source = source.replace('    private int used;', '    private int used;\n    private static boolean packetSeen; private static int packets,switches,draws;')
source = source.replace('int error=Gles.indexedBatch(commands,size);', '''int error=Gles.indexedBatch(commands,size);
        packets++;
        for(int k=0;k<size;k+=6){
            if(commands[k]==-2) switches++;
            if(commands[k]>=0) draws++;
        }
        if(!packetSeen && error==0 && size>=12){
            packetSeen=true;
            stage("GLES batched commands "+size/6);
        }''')
hook = "        int slot=0;"
assert source.count(hook) == 1
check = """
        if(terrainPass && terrainFrames==24 && !atlasChecked){
            var atlas=target(textures.get("Sampler0").view);
            int scratch=Gles.texture(0x8058,1,1,1,1,false);
            if(scratch==0) throw new IllegalStateException("No atlas readback target");
            int opaque=0;
            var samples=new StringBuilder();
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
                    samples.append(" ").append(Integer.toHexString(rgba));
                    if((rgba & 255)==255 && (rgba >>> 8)!=0) opaque++;
                }
            }finally{Gles.releaseTexture(scratch);}
            stage("GLES tested atlas "+atlas.getLabel()+" "+atlas.getWidth(0)+"x"+atlas.getHeight(0)+samples);
            stage("GLES chunk packets "+packets+" vertex switches "+switches+" draws "+draws);
            int saved=Gles.skippedBindings()-initialSkipped;
            stage("GLES skipped bindings "+saved);
            if(saved<=0) throw new AssertionError("Binding cache inactive");
            int reused=Gles.reuseCount()-initialReuse;
            stage("GLES stream maps "+Transfers.maps+" writes "+Transfers.staged+
                " uploads "+Transfers.uploads+" framebuffer reuses "+reused);
            if(Transfers.maps==0 || Transfers.uploads==0 || reused<=0)
                throw new AssertionError("Streaming or transfer cache inactive");
            stage("GLES block atlas samples "+opaque+"/6");
            atlasChecked=true;
        }
"""
source = source.replace("    private void prepare(int base){",
                        "    private static boolean atlasChecked;\n    private void prepare(int base){")


emulator = Path("renderer/runtime/emulator.sh")
script = emulator.read_text()
marker = '      grep -q "^GLES terrain draw " history.txt'
assert script.count(marker) == 1
emulator.write_text(script.replace(marker, marker + """
      grep -Eq '^GLES block atlas samples [4-6]/6' history.txt || {
        echo 'Expected at least four opaque, colored samples from the demo block atlas' >&2
        exit 1
      }"""))

# Readback alone can pass even when a mip-filtered sampler sees an
# incomplete texture. Check the actual level limit on the emulator too.
gpu = Path("renderer/client/gpu.cpp")
native = gpu.read_text()
marker = "    else glTexStorage2D(target,levels,format,width,height);"
assert native.count(marker) == 1
gpu.write_text(native.replace(marker, marker + """
    GLint last = -1;
    glGetTexParameteriv(target, GL_TEXTURE_MAX_LEVEL, &last);
    if (last != levels - 1) {
        glBindTexture(target, 0);
        glDeleteTextures(1, &name);
        return 0;
    }"""))

# CI-only counters. Record work after terrain starts, excluding startup uploads.
transfers=Path('renderer/client/Transfers.java')
transfers.write_text(transfers.read_text()
    .replace('    private int start,end;', '    private int start,end; static int staged,uploads,maps;')
    .replace('        if(pendingUpload==b &&', '        staged++; if(pendingUpload==b &&')
    .replace('        if(!Gles.write(b.id,start,', '        uploads++; if(!Gles.write(b.id,start,')
    .replace('        var bytes=stream!=null?', '        if(stream!=null) maps++; var bytes=stream!=null?'))
gpu.write_text(gpu.read_text()
    .replace('struct DrawState {', 'static thread_local int skipped=0; struct DrawState {')
    .replace('if(program!=id){', 'if(program==id) skipped++; if(program!=id){')
    .replace('if(u.target!=target || u.texture!=id){', 'if(u.target==target && u.texture==id) skipped++; if(u.target!=target || u.texture!=id){')
    .replace('r.bytes==bytes) return;', 'r.bytes==bytes){skipped++;return;}')
    .replace('    Target targets[64]', '    int reused=0; Target targets[64]')
    .replace('                return t.fb;', '                if(point!=GL_FRAMEBUFFER) reused++; return t.fb;')+"""
extern "C" JNIEXPORT jint JNICALL GPU(skippedBindings)(JNIEnv*,jclass){
    return skipped;
}
extern "C" JNIEXPORT jint JNICALL GPU(reuseCount)(JNIEnv*,jclass){
    return current?current->reused:0;
}
""")
source=source.replace('            terrain=true;', '''            packets=switches=draws=0;
            Transfers.staged=Transfers.uploads=Transfers.maps=0;
            initialReuse=Gles.reuseCount();
            initialSkipped=Gles.skippedBindings();
            terrain=true;''')
source=source.replace('    private static int terrainFrames;', '    private static int terrainFrames,initialReuse,initialSkipped;')
render_pass.write_text(source.replace(hook, check + hook))

# The emulator accepts integer elements in float arrays that Quest rejects.
# Exercise the real converter on the stock post-process shader even when the
# emulator's graphics settings do not activate the transparency pass.
import subprocess
import tempfile

programs = Path("renderer/client/Programs.java").read_text()
start = programs.index("    private static String es(")
end = programs.index("\n    }", start) + len("\n    }")
test = """
import java.util.Objects;
import java.util.zip.ZipFile;
import java.nio.charset.StandardCharsets;
class TransparencyCheck {
""" + programs[start:end] + """
    public static void main(String[] args) throws Exception {
        try (var jar = new ZipFile(args[0])) {
            var entry = jar.getEntry("assets/minecraft/shaders/post/transparency.fsh");
            if (entry == null) throw new AssertionError("Missing transparency shader");
            String source = new String(jar.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8);
            String eye = es("int eye; float circle_offset; float center=0.5+eye*circle_offset;", "");
            if(!eye.contains("int eye;") || !eye.contains("float(eye)*circle_offset"))
                throw new AssertionError("Vivecraft eye conversion");
            String converted = es(source,"").replace(" ", "");
            if (!converted.contains("depth_layers[6]=float[](0.0,0.0,0.0,0.0,0.0,0.0)"))
                throw new AssertionError("Expected six float depths");
            if (!converted.contains("intactive_layers=0;"))
                throw new AssertionError("Layer counter must remain an integer");
            String vr = "float depth_layers[9] = float[](0,0,0,0,0,0,0,0,0);";
            if(!es(vr,"").replace(" ","").contains("float[](0.0,0.0,0.0,0.0,0.0,0.0,0.0,0.0,0.0)"))
                throw new AssertionError("Expected nine Vivecraft float depths");
            String custom = "float depth_layers[6] = float[](1.,2.,3.,4.,5.,6.);";
            if (!es(custom,"").contains(custom)) throw new AssertionError("Custom depths changed");
            System.out.println("GLES transparency depth types verified");
        }
    }
}
"""
with tempfile.TemporaryDirectory() as tmp:
    check_file = Path(tmp, "TransparencyCheck.java")
    check_file.write_text(test)
    subprocess.run(["java", str(check_file), "build/client/client.jar"], check=True)



# Feed a known pair of poses through the real Vivecraft game tick once in
# this emulator job only. Verify two separate client-owned color textures.
provider=Path('renderer/client/vivecraft/QuestProvider.java')
provider.write_text(provider.read_text().rstrip()[:-1]+"""
    public void verifyTouch(){
        String[] keys={"vivecraft.key.ingameMenuButton","key.jump","key.inventory","vivecraft.key.radialMenu",
            "key.attack","key.use","key.sneak","key.sprint","vivecraft.key.teleport","vivecraft.key.hotbarPrev","vivecraft.key.hotbarNext"};
        int[] expected={15,5,8,6,1,2,9,10,7,4,3};
        for(int i=0;i<keys.length;i++){
            float[] press=new float[16];
            press[0]=press[expected[i]]=1;
            touch.poll(press,false,dh,true);
            if(!getInputAction(keys[i]).isButtonPressed()) throw new AssertionError("Missing button "+keys[i]);
            touch.release();
        }
        var path=java.nio.file.Path.of(System.getProperty("user.dir"),"touch.properties");
        try{
            var edits=new java.util.Properties();
            edits.setProperty("key.jump","8");
            edits.setProperty("key.inventory","5");
            edits.setProperty("swapSticks","true");
            try(var out=java.nio.file.Files.newOutputStream(path)){edits.store(out,"emulator");}
            var custom=new TouchInput(getInputActions());
            var remap=new float[16];
            remap[0]=remap[8]=1;remap[12]=.65f;
            custom.poll(remap,false,dh,true);
            if(!getInputAction("key.jump").isButtonPressed() || getInputAction("key.inventory").isButtonPressed()
                    || getInputAction("vivecraft.key.freeMoveStrafe").getAxis2D(false).y()!=.65f)
                throw new AssertionError("Saved Quest controls were not applied");
            custom.release();
        }catch(java.io.IOException e){throw new AssertionError(e);}
        finally{path.toFile().delete();}
        float[] pad=new float[16];
        pad[0]=1;pad[13]=.38f;pad[14]=.72f;pad[11]=-.36f;
        touch.poll(pad,false,dh,false);
        var move=getInputAction("vivecraft.key.freeMoveStrafe").getAxis2DUseTracked();
        var rotate=getInputAction("vivecraft.key.rotateAxis").getAxis2DUseTracked();
        if(move.x()!=.38f || move.y()!=.72f || rotate.x()!=-.36f)
            throw new AssertionError("Touch movement or rotation failed "+move+" "+rotate);
        pad[0]=0;
        touch.poll(pad,false,dh,false);
        if(getInputAction("vivecraft.key.freeMoveStrafe").getAxis2DUseTracked().lengthSquared()!=0)
            throw new AssertionError("Touch lost focus with held movement");
        pad=new float[16];pad[0]=1;pad[1]=1;
        touch.poll(pad,true,dh,true);
        if(!getInputAction("vivecraft.key.guiLeftClick").isButtonPressed() || getInputAction("key.attack").isButtonPressed())
            throw new AssertionError("GUI trigger was not isolated");
        touch.poll(pad,false,dh,true);
        if(getInputAction("key.attack").isButtonPressed()) throw new AssertionError("Trigger leaked into game");
        touch.release();
    }
}
""")
loop=Path('renderer/client/QuestLoop.java')
loop.write_text(loop.read_text().replace('if(task!=null && uploaded++==0) uploadStart=System.nanoTime();', '''
        if(task!=null && uploaded++==0){
            if(!seenUpload){
                seenUpload=true;
                try{ClientEntry.stage("GLES budgeted chunk uploads");}catch(Exception e){throw new RuntimeException(e);}
            }
            uploadStart=System.nanoTime();
        }''').replace('private static boolean budgeting;', 'private static boolean budgeting,seenUpload;').replace('private static boolean advance;','private static boolean advance; private static int attempts,completedPairs,preset;')
    .replace('if(!Gles.xrFrame()){', """
            if(!Gles.probe && java.nio.file.Files.deleteIfExists(java.nio.file.Path.of("probe-join"))){
                if(preset==0){
                    var root=net.minecraft.class_1064.method_45858(java.nio.file.Path.of("assets"),"29");
                    try(var sound=java.nio.file.Files.newInputStream(root.resolve("minecraft/sounds/step/grass1.ogg"))){
                        if(!java.util.Arrays.equals(sound.readNBytes(4),new byte[]{79,103,103,83}))
                            throw new AssertionError("Missing Ogg header");
                    }
                    ClientEntry.stage("GLES indexed Ogg sound verified");
                    // Use the live Minecraft loader to decode a second sound and
                    // require a nonempty buffer in the current OpenAL context.
                    var manager=((net.minecraft.class_310)client).method_1483();
                    var engineField=net.minecraft.class_1144.class.getDeclaredField("field_5590");
                    engineField.setAccessible(true);
                    var engine=engineField.get(manager);
                    var loaderField=engine.getClass().getDeclaredField("field_18947");
                    loaderField.setAccessible(true);
                    var loader=loaderField.get(engine);
                    var load=loader.getClass().getDeclaredMethod("method_19743",net.minecraft.class_2960.class);
                    load.setAccessible(true);
                    var pending=(java.util.concurrent.CompletableFuture<?>)load.invoke(loader,
                        net.minecraft.class_2960.method_60656("sounds/step/stone1.ogg"));
                    var decoded=pending.get(25,java.util.concurrent.TimeUnit.SECONDS);
                    var buffer=decoded.getClass().getDeclaredMethod("method_19686");
                    buffer.setAccessible(true);
                    int id=((java.util.OptionalInt)buffer.invoke(decoded)).orElseThrow();
                    int bytes=org.lwjgl.openal.AL10.alGetBufferi(id,org.lwjgl.openal.AL10.AL_SIZE);
                    if(bytes<=0) throw new AssertionError("Empty OpenAL buffer");
                    ClientEntry.stage("GLES decoded Minecraft sound bytes "+bytes);
                }
                ClientEntry.stage("GLES starting VR during world join");
                completedPairs=attempts=0;
                Gles.probe=true;
            }
            if(Gles.probe){
                Gles.probe=false;
                if(!FRAME.valid()){
                    var option=org.vivecraft.client_vr.settings.VRSettings.VrOptions.VR_ENABLED;
                    var settings=org.vivecraft.client_vr.ClientDataHolderVR.getInstance().vrSettings;
                    boolean previous=settings.vrEnabled;
                    var change=option.getClass().getDeclaredMethod("onOptionChange");
                    change.setAccessible(true);
                    try{settings.vrEnabled=true;change.invoke(option);}
                    finally{settings.vrEnabled=previous;}
                }
                float[] poses=new float[61];
                poses[1]=1.62f;poses[6]=1;
                for(int i=0;i<2;i++){
                    int o=7+i*11;
                    poses[o]=(i==0?-.032f:.032f);poses[o+1]=1.62f;poses[o+6]=1;
                    poses[o+7]=-.8f;poses[o+8]=.8f;poses[o+9]=-.8f;poses[o+10]=.8f;
                    int k=29+i*8;
                    poses[k]=1;poses[k+1]=i==0?.24f:-.24f;
                    poses[k+2]=1.2f;poses[k+3]=-.3f;poses[k+7]=1;
                }
                if(!FRAME.valid()) ClientEntry.stage("Starting Vivecraft stereo check");
                long[] pair;
                float[] controls=new float[16];
                controls[0]=1;
                try{pair=render(384,384,poses,controls);}
                catch(Throwable err){
                    ClientEntry.stage("GLES Vivecraft test failure "+err);
                    for(var at:err.getStackTrace()) ClientEntry.stage("GLES at "+at);
                    throw err;
                }
                if(Gles.terrainReady && ((net.minecraft.class_310)client).field_1724==null){Gles.probe=true;return;}
                if(!Gles.terrainReady){Gles.probe=true;return;}
                if(pair==null && ++attempts<8){Gles.probe=true;return;}
                if(pair==null || pair[0]>>>32==0 || pair[1]>>>32==0 || pair[0]>>>32==pair[1]>>>32)
                    throw new AssertionError("Invalid Vivecraft stereo pair");
                if(completedPairs==4 && preset<3){
                    String target=preset++==1?"FABULOUS":"FANCY";
                    ClientEntry.stage("GLES switching to "+target);
                    var options=((net.minecraft.class_310)client).field_1690;
                    var graphics=options.method_75329();
                    graphics.method_41748(net.minecraft.class_5365.valueOf(target));
                    ClientEntry.stage("GLES preset "+graphics.method_41753().name()+" transparency "+options.method_75337().method_41753());
                    completedPairs=0;
                    Gles.probe=true;
                    return;
                }
                if(++completedPairs<6){Gles.probe=true;return;}
                int sample=Gles.texture(0x8058,1,1,1,1,false);
                var pixel=java.nio.ByteBuffer.allocateDirect(4);
                try{
                    for(long packed:pair){
                        int nonBlack=0;
                        for(int y=64;y<384;y+=64) for(int x=64;x<384;x+=64){
                            if(!Gles.blit((int)(packed>>>32),sample,0,0,x,y,0,0,1,1,false) ||
                               !Gles.readPixel(sample,pixel)) throw new AssertionError("Eye readback failed");
                            if((pixel.get(0)|pixel.get(1)|pixel.get(2))!=0) nonBlack++;
                        }
                        ClientEntry.stage("GLES eye pixels "+nonBlack+"/25");
                        if(nonBlack==0) throw new AssertionError("Black Vivecraft eye");
                    }
                }finally{Gles.releaseTexture(sample);}
                QuestProvider.current().verifyTouch();
                ClientEntry.stage("GLES Quest defaults and remapped controls verified");
                ClientEntry.stage("GLES Vivecraft Touch actions verified");
                ClientEntry.stage("GLES Vivecraft stereo pair verified");
                return;
            }
            if(!Gles.xrFrame()){
    """))
# QuestLoop is compiled against the intermediary game after the device. Use
# a flag in Gles, shared by the device and the Fabric client, for the trigger.
gles=Path('renderer/client/Gles.java')
# Verify fresh link, cache reuse on supporting drivers, and source fallback.
gles.write_text(gles.read_text().replace('            ClientEntry.stage("GLES ready', '''
            String vs="#version 300 es\\nvoid main(){gl_Position=vec4(0.0,0.0,0.0,1.0);}";
            String fs="#version 300 es\\nprecision highp float;out vec4 c;void main(){c=vec4(1.0);}";
            int test=cachedLink(vs,fs,new String[0]);
            if(test==0) throw new AssertionError("Initial GLES link");
            releaseProgram(test);
            test=cachedLink(vs,fs,new String[0]);
            if(test==0) throw new AssertionError("Repeated GLES link");
            releaseProgram(test);
            if(binaries!=null){
                try(var entries=Files.list(binaries)){
                    if(entries.findAny().isPresent() && hits==0)
                        throw new AssertionError("GLES driver rejected repeated program");
                }
            }
            ClientEntry.stage("GLES program test "+cacheStats());
            ClientEntry.stage("GLES ready''').replace('public interface Resource','public static native int skippedBindings(); public static native int reuseCount(); public static boolean probe,terrainReady; public interface Resource'))
render_pass.write_text(render_pass.read_text().replace("atlasChecked=true;", "atlasChecked=true;Gles.terrainReady=true;"))

# Exercise a normal Save and Quit, then reopen the same emulator-only demo.
script=emulator.read_text().replace('      for dir in app_voxyclient app_voxyclient/demo; do', '''      adb shell run-as dev.voxyquest.client cat app_voxyclient/logs/latest.log | grep -A 35 -E 'Failed to initialize VR|Starting Vivecraft stereo check|Failed to setup VR|Vivecraft:.*[Ee]rror' | tail -110 | cut -c1-240 || true
      for dir in app_voxyclient app_voxyclient/demo; do''')
script=script.replace('        for tick in {1..60}; do', '''        adb shell run-as dev.voxyquest.client touch app_voxyclient/probe-join
        for tick in {1..75}; do''')
marker='      echo "300 live frames and a terrain draw verified."'
assert script.count(marker)==1
emulator.write_text(script.replace(marker,marker+r"""
      grep -F 'GLES indexed Ogg sound verified' history.txt
      grep -F 'GLES decoded Minecraft sound bytes ' history.txt
      adb shell run-as dev.voxyquest.client cat app_voxyclient/logs/latest.log > audio-engine.log
      grep -iE 'OpenAL|Sound engine|audio device|sound system|sounds.json|Failed to load sound' audio-engine.log | cut -c1-180 | head -15 || true
      grep -iF 'Sound engine started' audio-engine.log
      grep -F 'GLES preset FANCY' history.txt
      grep -F 'GLES preset FABULOUS transparency true' history.txt
      test "$(grep -c '^GLES preset FANCY' history.txt)" -ge 2
      grep -F 'GLES budgeted chunk uploads' history.txt
      grep -F 'GLES chunk packets ' history.txt
      grep -F 'GLES skipped bindings ' history.txt
      grep -F 'GLES stream maps ' history.txt
      grep -F 'GLES batched commands ' history.txt
      grep -q '^GLES Vivecraft stereo pair verified' history.txt
      adb logcat -d -s VoxyWindow:I > vr-activation.txt
      grep -F "Vivecraft settings requested immersive activity" vr-activation.txt
      adb shell input keyevent 111
      sleep 4
      adb exec-out screencap -p > demo.png
      read -r sx sy < <(python3 renderer/client/tap.py save)
      adb shell input tap "$sx" "$sy"
      for tries in {1..20}; do
        sleep 2
        adb shell run-as dev.voxyquest.client cat app_voxyclient/logs/latest.log > save.log
        if grep -q 'All dimensions are saved' save.log; then break; fi
      done
      grep -E 'Saving chunks|All dimensions are saved|Stopping server' save.log | tail -6
      grep -q 'All dimensions are saved' save.log
      sleep 6
      adb exec-out screencap -p > client-screen.png
      read -r px py < <(python3 renderer/client/tap.py world)
      adb shell input tap "$px" "$py"
      adb shell run-as dev.voxyquest.client touch app_voxyclient/probe-join
      for tries in {1..40}; do
        sleep 2
        adb shell run-as dev.voxyquest.client cat app_voxyclient/logs/latest.log > reopen.log
        if [[ $(grep -c 'joined the game' reopen.log) -ge 2 ]]; then break; fi
      done
      test "$(grep -c 'joined the game' reopen.log)" -ge 2
      sleep 8
      adb shell pidof dev.voxyquest.client:openjdk >/dev/null
      adb exec-out screencap -p > world.png
      adb shell run-as dev.voxyquest.client cat app_voxyclient/client-history > reopened-history.txt
      test "$(grep -c '^GLES Vivecraft stereo pair verified' reopened-history.txt)" -ge 2
      echo 'Demo save and stereo reopen verified'
"""))
tap=Path("renderer/client/tap.py")
tap.write_text(tap.read_text().replace('if "continue" in sys.argv:', '''if "save" in sys.argv:
    print((x+r)//2,y+int((b-y)*.72))
elif "continue" in sys.argv:'''))
# Smoke-test the other profiles in the same clean emulator, with separate roots.
# Do not allow a previous profile's frame counter to satisfy a new launch.
import shutil
for mc in ('1.21.8','1.21.10'):
    base=Path('build')/('gles-'+mc)/'assets'
    dst=Path('build/client/assets')/mc
    dst.mkdir(exist_ok=True)
    for name in ('bootstrap.jar','client.txt','index.txt','objects.txt','libraries.txt','voxyxr.jar','fabric.txt'):
        shutil.copyfile(base/name,dst/name)
# Exercise the same Messenger -> ART -> HotSpot path as Play using a disposable
# demo identity. A dummy legacy Vivecraft archive must never reach Knot.
activity=Path("renderer/client/ClientActivity.java")
point='        if(session!=null){\n            request.getData().putStringArray("instanceSession",session);'
assert point in activity.read_text()
activity.write_text(activity.read_text().replace(point,'''        if(!version.equals("1.21.11")){
            java.io.File instance=new java.io.File(getDir(storage(),MODE_PRIVATE),"fixture instance");
            java.io.File mods=new java.io.File(instance,"mods");
            mods.mkdirs();
            try{new java.io.File(mods,"Vivecraft.jar").createNewFile();}
            catch(java.io.IOException failure){throw new IllegalStateException(failure);}
            session=new String[]{instance.getPath(),version,"VoxyTest","00000000000000000000000000000001","0","true"};
        }
''' + point))
profile_smoke=r"""
for mc in 1.21.8 1.21.10; do
  adb shell am force-stop dev.voxyquest.client
  adb shell am start -W -n dev.voxyquest.client/dev.voxyquest.runtime.ClientActivity --es voxyVersion "$mc"
  sleep 3
  snapshot
  read -r sx sy < <(python3 - <<'TAP'
import re
from xml.etree import ElementTree
node=ElementTree.parse('screen.xml').find(".//node[@class='android.widget.Button']")
x,y,r,b=map(int,re.findall(r'\d+',node.get('bounds')))
print((x+r)//2,(y+b)//2)
TAP
)
  adb shell input tap "$sx" "$sy"
  root=app_voxyclient-$mc
  for tick in {1..70}; do
    sleep 2
    adb shell run-as dev.voxyquest.client cat "$root/client-history" > profile.log 2>/dev/null || true
    grep -qx 'GLES presented 300' profile.log && break
    if (( tick>5 )) && ! adb shell pidof dev.voxyquest.client:openjdk >/dev/null; then break; fi
  done
  tail -20 profile.log | cut -c1-240
  adb shell run-as dev.voxyquest.client cat "$root/logs/latest.log" | grep -E 'Caused by|Exception|ERROR|GLES|OpenAL' | tail -15 |cut -c1-200 || true
  grep -Fxq "Starting Minecraft $mc demo" profile.log
  grep -Fxq "GLES presented 300" profile.log
  echo "Fabric $mc GLES menu verified"
  sleep 5
  snapshot
  read -r ax ay < <(python3 renderer/client/tap.py)
  adb shell input tap "$ax" "$ay"
  sleep 7
  snapshot
  read -r ax ay < <(python3 renderer/client/tap.py world)
  adb shell input tap "$ax" "$ay"
  adb shell run-as dev.voxyquest.client touch "$root/profile-stereo"
  for tick in {1..65}; do
    sleep 2
    adb shell run-as dev.voxyquest.client cat "$root/client-history" > profile.log
    grep -qx 'GLES profile stereo verified' profile.log && break
    adb shell pidof dev.voxyquest.client:openjdk >/dev/null || break
  done
  tail -25 profile.log | cut -c1-240
  adb shell run-as dev.voxyquest.client cat "$root/logs/latest.log" | grep -E 'Caused by|Exception|ERROR|joined the game|Pipeline .*failed' | tail -18 |cut -c1-200 || true
  if ! grep -Fxq "GLES profile stereo verified" profile.log; then
    adb shell run-as dev.voxyquest.client cat "$root/logs/latest.log" | tail -60 | cut -c1-240 || true
    adb exec-out screencap -p > world.png
    exit 1
  fi
  adb shell "run-as dev.voxyquest.client ls -d '$root/fixture instance/saves'"
  adb shell "run-as dev.voxyquest.client ls -l '$root/fixture instance/mods/Vivecraft.jar'"
  echo "Fabric $mc world stereo verified in instance storage"
done
adb shell am force-stop dev.voxyquest.client
"""
body=emulator.read_text()
anchor='  adb shell am start -W -n dev.voxyquest.client/dev.voxyquest.runtime.ClientActivity'
assert body.count(anchor)==1
body=body.replace(anchor,"")
emulator.write_text(body.replace("\nsnapshot\ncat screen.xml","\n"+profile_smoke+anchor+"\nsnapshot\ncat screen.xml"))
