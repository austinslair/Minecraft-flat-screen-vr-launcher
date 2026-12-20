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
            String converted = es(source,"").replace(" ", "");
            if (!converted.contains("depth_layers[6]=float[](0.0,0.0,0.0,0.0,0.0,0.0)"))
                throw new AssertionError("Expected six float depths");
            if (!converted.contains("intactive_layers=0;"))
                throw new AssertionError("Layer counter must remain an integer");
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

# Emulator-only comparison of cached startup scheduling. Reuse the same
# verified files and queue implementation, alternating order on each pass.
service = Path("renderer/runtime/RuntimeService.java")
runtime = service.read_text()
hook = "            long ready=SystemClock.elapsedRealtime()-begin;"
assert runtime.count(hook) == 1
runtime = runtime.replace(hook, hook + """
            StringBuilder times=new StringBuilder("cold_ms="+ready);
            for(int pass=0;pass<6;pass++){
                boolean overlap=pass%4==1 || pass%4==2;
                long t=SystemClock.elapsedRealtime();
                if(overlap) prepare(root,true,ui);
                else serialSetup(root);
                times.append(overlap?" overlap_ms=":" phased_ms=").append(SystemClock.elapsedRealtime()-t);
            }
            Files.write(root.resolve("benchmark.txt"),times.toString().getBytes("UTF-8"));
""")
service.write_text(runtime.rstrip()[:-1] + """
    private void serialSetup(Path root) throws Exception {
        install(root);
        client(root);
        serialBatch(root.resolve("libraries"),"libraries.txt");
        try(BufferedReader index=new BufferedReader(new InputStreamReader(asset("index.txt")))){
            download(root.resolve("assets/indexes").resolve(index.readLine()+".json"),new URL(index.readLine()),index.readLine());
        }
        serialBatch(root.resolve("assets/objects"),"objects.txt");
    }
    private void serialBatch(Path dir,String manifest) throws Exception {
        ExecutorService pool=Executors.newFixedThreadPool(4);
        CompletionService<Void> jobs=new ExecutorCompletionService<>(pool);
        try {
            for(int remaining=queue(jobs,dir,manifest); remaining>0; remaining--) jobs.take().get();
        } finally {pool.shutdownNow();}
    }
}
""")
script = emulator.read_text()
hook = "      adb shell run-as dev.voxyquest.client cat app_voxyclient/client-history > history.txt"
assert script.count(hook) == 1
emulator.write_text(script.replace(hook,hook + """
      adb shell run-as dev.voxyquest.client cat app_voxyclient/benchmark.txt
      echo
"""))
