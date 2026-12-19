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
    Program compile(RenderPipeline pipeline,fyy override){
        gl.check();
        Program existing=cache.get(pipeline);
        if(existing!=null) return existing;
        fyy source=override==null?defaults:override;
        String defines=pipeline.getShaderDefines().b();
        try{
            int id=Gles.link(es(source.get(pipeline.getVertexShader(),ShaderType.VERTEX),defines),
                             es(source.get(pipeline.getFragmentShader(),ShaderType.FRAGMENT),defines),
                             pipeline.getVertexFormat().getElementAttributeNames().toArray(String[]::new));
            if(id==0) throw new IllegalStateException("No program allocated");
            Program p=new Program(id);
            cache.put(pipeline,p);
            if(cache.size()==1) ClientEntry.stage("GLES linked "+pipeline.getLocation());
            return p;
        }catch(Exception e){
            String error="Pipeline "+pipeline.getLocation()+" failed: "+e;
            try{ClientEntry.stage(error);}catch(Exception io){e.addSuppressed(io);}
            throw new IllegalStateException(error,e);
        }
    }
    void clear(){
        gl.check();
        cache.values().forEach(Program::close);
        cache.clear();
    }
}
