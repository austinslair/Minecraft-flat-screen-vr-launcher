import com.mojang.blaze3d.pipeline.CompiledRenderPipeline;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.shaders.ShaderType;
import dev.voxyquest.runtime.ClientEntry;
import dev.voxyquest.runtime.Gles;
import java.util.IdentityHashMap;
import java.util.Objects;

/** Own linked programs for one graphics context and resource-pack generation. */
final class Programs {
    static final class Program implements CompiledRenderPipeline {
        int id;
        Program(int id){this.id=id;}
        public boolean isValid(){return id!=0;}
        void close(){if(id!=0) Gles.releaseProgram(id);id=0;}
    }
    private final Gles gl;
    private final fyy defaults;
    private final IdentityHashMap<RenderPipeline,Program> cache=new IdentityHashMap<>();
    Programs(Gles gl,fyy defaults){this.gl=gl;this.defaults=defaults;}

    private static String es(String source,String defines){
        Objects.requireNonNull(source,"Shader source missing");
        // Desktop GLSL promotes integer light-map coordinates implicitly.
        // GLES requires an explicit vector conversion before float division.
        source=source.replaceAll("(clamp\\s*[(]\\s*)([a-zA-Z_]\\w*)\\s*/\\s*256[.]0\\b","$1vec2($2) / 256.0");
        return """
            #version 300 es
            precision highp float;
            precision highp int;
            precision highp sampler2D;
            precision highp samplerCube;
            precision highp sampler2DArray;
            precision highp isampler2D;
            precision highp usampler2D;
            """+defines+"\n"+source.replaceFirst("(?m)^\\h*#version[^\\r\\n]*","");
    }
    // Early loading screens can request a pipeline before the first resource reload.
    // Prefer the client provider, then resolve built-in shaders in the verified JAR.
    private static String shader(fyy source,amo key,ShaderType type) throws java.io.IOException {
        String text=source.get(key,type);
        if(text!=null) return text;
        return builtin(key.toString(),type==ShaderType.VERTEX?".vsh":".fsh",new java.util.HashSet<>());
    }
    private static final java.util.regex.Pattern IMPORT=java.util.regex.Pattern.compile(
        "(?m)^\\h*#moj_import\\h+<([^>]+)>\\h*$");
    private static String builtin(String key,String suffix,java.util.Set<String> loaded) throws java.io.IOException {
        String[] id=key.split(":",2);
        String name=id.length==1?id[0]:id[1];
        String ns=id.length==1?"minecraft":id[0];
        String path="assets/"+ns+"/shaders/"+(suffix.isEmpty()?"include/":"")+name+suffix;
        if(!path.matches("[a-z0-9_./-]+") || path.contains("..")) throw new java.io.IOException("Bad shader key");
        if(!loaded.add(path)) return "";
        try(var stream=Gles.class.getClassLoader().getResourceAsStream(path)){
            if(stream==null) throw new java.io.IOException("Missing "+path);
            String raw=new String(stream.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
            var matcher=IMPORT.matcher(raw.replaceAll("(?m)^\\h*#version[^\\r\\n]*",""));
            var output=new StringBuilder();
            while(matcher.find()){
                String code=builtin(matcher.group(1),"",loaded);
                matcher.appendReplacement(output,java.util.regex.Matcher.quoteReplacement(code+"\n"));
            }
            return matcher.appendTail(output).toString();
        }
    }
    Program compile(RenderPipeline pipeline,fyy override){
        gl.check();
        Program existing=cache.get(pipeline);
        if(existing!=null) return existing;
        fyy source=override==null?defaults:override;
        String defines=pipeline.getShaderDefines().b();
        try{
            int id=Gles.link(es(shader(source,pipeline.getVertexShader(),ShaderType.VERTEX),defines),
                             es(shader(source,pipeline.getFragmentShader(),ShaderType.FRAGMENT),defines),
                             pipeline.getVertexFormat().getElementAttributeNames().toArray(String[]::new));
            if(id==0) throw new IllegalStateException("No program allocated");
            Program p=new Program(id);
            cache.put(pipeline,p);
            if(cache.size()==1) ClientEntry.stage("GLES linked "+pipeline.getLocation());
            return p;
        }catch(Exception e){
            String error="Pipeline "+pipeline.getLocation()+" failed: "+e;
            try{ClientEntry.stage(error);}catch(Exception io){e.addSuppressed(io);}
            if(override!=null) return new Program(0); // Report invalid precompiled variants to the resource manager.
            throw new IllegalStateException(error,e);
        }
    }
    void clear(){
        gl.check();
        cache.values().forEach(Program::close);
        cache.clear();
    }
}
