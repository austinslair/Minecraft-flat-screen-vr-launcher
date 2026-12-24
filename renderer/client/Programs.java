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
        boolean packedVr;
        Program solid; // The section shader without the test for holes, for quads that have none.
        Program sections; // The same shader for chunk sections in shared buffers.
        boolean sectionOffset; // Its table holds the camera offset instead of the block position.
        int id;
        private final java.util.Map<String,Integer> blocks=new java.util.HashMap<>();
        private final java.util.Map<String,Integer> samplers=new java.util.HashMap<>();
        Program(int id){this.id=id;}
        int location(String name,boolean block){
            var table=block?blocks:samplers;
            Integer value=table.get(name);
            if(value==null){
                value=Gles.location(id,name,block);
                table.put(name,value);
            }
            return value;
        }
        // Sampler units are program state. Return -1 when already assigned.
        private final int[] units=new int[32];
        int assign(int location,int unit){
            if(location>=units.length) return location;
            if(units[location]==unit+1) return -1;
            units[location]=unit+1;
            return location;
        }
        // Lists that the shader reads out of a buffer, and how one entry is stored.
        String[] lists;
        int[] listFormats;
        boolean listed(String name){
            for(String list:lists) if(list.equals(name)) return true;
            return false;
        }
        public boolean isValid(){return id!=0;}
        void close(){
            if(sections!=null) sections.close();
            if(solid!=null) solid.close();
            if(id!=0) Gles.releaseProgram(id);id=0;
        }
    }
    private record Variant(String vertex,String fragment,String defines,java.util.List<String> attributes){}
    private final java.util.Map<Variant,Program> linked=new java.util.HashMap<>();
    private final Gles gl;
    private final fyy defaults;
    private final IdentityHashMap<RenderPipeline,Program> cache=new IdentityHashMap<>();
    Programs(Gles gl,fyy defaults){this.gl=gl;this.defaults=defaults;}

    private final java.util.Map<String,String> translated=new java.util.HashMap<>();
    private String translatedSource(String source,String defines){
        // Define variants share the same desktop-to-ES conversion.
        String body=translated.computeIfAbsent(source,s->es(s,"/*VOXY_DEFINES*/"));
        int i=body.indexOf("/*VOXY_DEFINES*/");
        return body.substring(0,i)+defines+body.substring(i+"/*VOXY_DEFINES*/".length());
    }
    private static String lightOnly(String source){
        int at=source.indexOf("in ivec2 UV2;")+13;
        return source.substring(0,at)+source.substring(at).replaceAll("\\bUV2\\b(?! *&)","(UV2 & 255)");
    }
    private static final int SLOTS=4096; // Same as Terrain::SLOTS.
    /** Read a section's own values from a table instead of a uniform range per section. */
    private static String sectionVertex(String s){
        boolean block=s.contains("ivec3 ChunkPosition;");
        int main=s.indexOf("void main()");
        int open=s.indexOf('{',main);
        if(main<0 || open<0 || !s.contains("in ivec2 UV2;") || (!block && !(s.contains("vec3 ModelOffset;") && s.contains("mat4 TextureMat;")))) return null;
        String head=lightOnly(s.substring(0,main)),body=s.substring(open+1).replaceAll("\\bUV2\\b","(UV2 & 255)");
        // Only the main function may use it, or a helper would still read the old value.
        String name=block?"ChunkPosition":"ModelOffset";
        if(head.indexOf(name)!=head.lastIndexOf(name) || !body.contains(name)) return null;
        body=block?body.replaceAll("ChunkPosition\\s*-\\s*CameraBlockPos","vec3(voxySlot.xyz - CameraBlockPos)")
                       .replaceAll("\\bChunkPosition\\b","voxySlot.xyz")
                  :body.replaceAll("\\bModelOffset\\b","voxyOffset");
        return head+"layout(std140) uniform VoxySections { ivec4 VoxySection["+SLOTS+"]; };\n"
            +(block?"flat out float voxyVisibility;\n":"")+"void main() {\n"
            +"    ivec4 voxySlot = VoxySection[((UV2.x >> 8) & 255) | (((UV2.y >> 8) & 15) << 8)];\n"
            // A list with places in the world brings the camera along, see older/SectionValues.java.
            +(block?"    voxyVisibility = intBitsToFloat(voxySlot.w);\n":"    vec3 voxyOffset = TextureMat[3].w == 2.0 ? vec3(voxySlot.xyz - ivec3(TextureMat[0].xyz) * 4096"
                +" - ivec3(TextureMat[1].xyz)) - TextureMat[2].xyz : intBitsToFloat(voxySlot.xyz);\n")+body;
    }
    private static String sectionFragment(String s){
        int main=s.indexOf("void main()");
        if(main<0 || !s.contains("float ChunkVisibility;")) return s;
        String head=s.substring(0,main);
        if(head.indexOf("ChunkVisibility")!=head.lastIndexOf("ChunkVisibility")) return null;
        return head+"flat in float voxyVisibility;\n"+s.substring(main).replaceAll("\\bChunkVisibility\\b","voxyVisibility");
    }
    private Program sections(Variant v,String defines){
        String vertex=sectionVertex(v.vertex),fragment=vertex==null?null:sectionFragment(v.fragment);
        if(fragment==null) return null;
        try{
            int id=gl.cachedLink(vertex,fragment,v.attributes.toArray(String[]::new),defines,this::translatedSource);
            if(id==0) return null;
            Program p=new Program(id);
            p.sectionOffset=!v.vertex.contains("ivec3 ChunkPosition;");
            String without=defines.replaceAll("(?m)^\\h*#define\\h+ALPHA_CUTOUT\\b.*$","");
            // Distant leaves also use it. Their holes must not make the picture itself see-through.
            if(!without.equals(defines) && fragment.contains("out vec4 fragColor;")){
                String full=fragment.replaceFirst("void\\s+main\\s*\\(\\s*\\)","void voxyMain()")+"\nvoid main(){voxyMain();fragColor.a=1.0;}\n";
                int solid=gl.cachedLink(vertex,full,v.attributes.toArray(String[]::new),without,this::translatedSource);
                if(solid!=0) p.solid=new Program(solid);
            }
            return p;
        }catch(RuntimeException e){ // A resource pack's shader may not fit. Draw it the usual way.
            try{ClientEntry.stage("Terrain batching off for a shader: "+e.getMessage());}catch(Exception io){e.addSuppressed(io);}
            return null;
        }
    }
    /** The same block textures with half the reads, and colors in the precision a mobile GPU is fastest with. */
    private static String lightFilter(String s){
        // Reading between two sizes of the texture is what the sampler does by itself. Four reads
        // in a row need no list of places either, which is slow to look up on a mobile GPU.
        int table=s.indexOf("const vec2 offsets[4] = vec2[]("),last=s.indexOf("vec4 rgssColor = mix(rgssColorLow, rgssColorHigh, mipBlend);",table);
        if(table>0 && last>0){
            String old=s.substring(table,last).replaceAll("\\s+"," ");
            String expected="const vec2 offsets[4] = vec2[]( vec2(0.125, 0.375), vec2(-0.125, -0.375), vec2(0.375, -0.125), vec2(-0.375, 0.125) ); "
                +"vec4 rgssColorLow = vec4(0.0); vec4 rgssColorHigh = vec4(0.0); for (int i = 0; i < 4; ++i) { vec2 sampleUV = uv + offsets[i] * pixelSize; "
                +"rgssColorLow += textureLod(source, sampleUV, mipLevelLow); rgssColorHigh += textureLod(source, sampleUV, mipLevelHigh); } "
                +"rgssColorLow *= 0.25; rgssColorHigh *= 0.25; ";
            if(old.equals(expected)) s=s.substring(0,table)+"""
                float level = min(mipLevelExact, 10.0);
                vec2 a = vec2(0.125, 0.375) * pixelSize, b = vec2(0.375, -0.125) * pixelSize;
                vec4 rgssColor = (textureLod(source, uv + a, level) + textureLod(source, uv - a, level)
                    + textureLod(source, uv + b, level) + textureLod(source, uv - b, level)) * 0.25;"""
                +s.substring(s.indexOf(';',last)+1);
        }
        // This filter never comes with anisotropy, so one level says as much as two gradients.
        int from=s.indexOf("vec4 sampleRGSS(");
        String near="sampleNearest(source, uv, pixelSize, du, dv, texelScreenSize)";
        String signature="vec4 sampleNearest(sampler2D sampler, vec2 uv, vec2 pixelSize, vec2 du, vec2 dv, vec2 texelScreenSize) {";
        int start=s.indexOf(signature),end=start<0?-1:s.indexOf("\n}",start);
        if(from>0 && end>0 && end<from && s.substring(start,end).contains("return textureGrad(sampler, uv, du, dv);")){
            String level=s.substring(start,end+2).replace("vec4 sampleNearest(","vec4 voxyNearest(")
                .replace("return textureGrad(sampler, uv, du, dv);",
                    "return textureLod(sampler, uv, 0.5 * log2(clamp(max(dot(du, du), dot(dv, dv)) / (pixelSize.x * pixelSize.x), 1.0, 1048576.0)));");
            s=s.substring(0,from)+level+"\n"+s.substring(from).replace(near,near.replace("sampleNearest","voxyNearest"));
        }
        return s.replaceAll("\\bsampler2D\\b","mediump sampler2D")
                .replaceAll("\\bvec4 (?=(?:sampleNearest|voxyNearest|sampleRGSS|rgssColor|rgssColorLow|rgssColorHigh|nearestColor|color|apply_fog|inColor|fogColor|vertexColor|fragColor)\\b)","mediump vec4 ");
    }
    // ES 3.0 has no such lists. Both stages must be of the same version.
    private static final String LISTS="//voxy: reads lists\n";
    private static final java.util.regex.Pattern LIST=java.util.regex.Pattern.compile("\\buniform\\s+(?:(?:high|medium|low)p\\s+)?([iu]?)samplerBuffer\\s+(\\w+)\\s*;");
    /** Every value of a pipeline with its kind, as text. Minecraft 26.2 has another list of them. */
    private static String uniforms(RenderPipeline pipeline){
        for(String name:new String[]{"getUniforms","getBindGroupLayouts"})
            try{return String.valueOf(RenderPipeline.class.getMethod(name).invoke(pipeline));}catch(ReflectiveOperationException other){}
        return "";
    }
    private static void lists(Program p,Variant v,RenderPipeline pipeline){
        var found=new java.util.LinkedHashMap<String,Integer>();
        String described=uniforms(pipeline);
        for(String source:new String[]{v.vertex,v.fragment}) for(var m=LIST.matcher(source);m.find();){
            if(m.group(2).equals("CloudFaces")) continue;
            var own=java.util.regex.Pattern.compile("\\b"+m.group(2)+",[^\\[\\]]*\\b([A-Z][A-Z0-9_]+)\\]").matcher(described);
            found.put(m.group(2),own.find()?listFormat(own.group(1)):m.group(1).isEmpty()?0x8058:m.group(1).equals("i")?0x8235:0x8236);
        }
        for(var each=p;each!=null;each=each==p?p.sections:each==p.sections?p.sections.solid:null){
            each.lists=found.keySet().toArray(String[]::new);
            each.listFormats=found.values().stream().mapToInt(i->i).toArray();
        }
    }
    private static int listFormat(String name){
        return switch(name){
            case "RGBA8","RGBA8_UNORM" -> 0x8058;
            case "RED8","R8_UNORM" -> 0x8229;
            case "RED8I","R8_SINT" -> 0x8231;
            case "R8_UINT" -> 0x8232;
            case "RG8_UNORM" -> 0x822b;
            case "RGBA8_SINT" -> 0x8d8e;
            case "RGBA8_UINT" -> 0x8d7c;
            case "R16_FLOAT" -> 0x822d;
            case "RG16_FLOAT" -> 0x822f;
            case "RGBA16_FLOAT" -> 0x881a;
            case "R16_SINT" -> 0x8233;
            case "R16_UINT" -> 0x8234;
            case "R32_FLOAT" -> 0x822e;
            case "RG32_FLOAT" -> 0x8230;
            case "RGB32_FLOAT" -> 0x8815;
            case "RGBA32_FLOAT" -> 0x8814;
            case "R32_SINT" -> 0x8235;
            case "R32_UINT" -> 0x8236;
            case "RG32_SINT" -> 0x823b;
            case "RG32_UINT" -> 0x823c;
            case "RGBA32_SINT" -> 0x8d82;
            case "RGBA32_UINT" -> 0x8d70;
            default -> throw new IllegalStateException("Unsupported list of "+name);
        };
    }
    private static String es(String source,String defines){
        Objects.requireNonNull(source,"Shader source missing");
        // The texture filter reads up to nine samples and then may use only one, or only eight.
        source=source.replace("float duLength = length(du);",
                "if (blendFactor <= 0.0) return sampleNearest(source, uv, pixelSize, du, dv, texelScreenSize);\n    float duLength = length(du);")
            .replace("vec4 nearestColor = sampleNearest(source, uv, pixelSize, du, dv, texelScreenSize);",
                "if (blendFactor >= 1.0) return rgssColor;\n    vec4 nearestColor = sampleNearest(source, uv, pixelSize, du, dv, texelScreenSize);");
        if(source.contains("vec4 sampleRGSS(") && !Boolean.getBoolean("voxy.desktopFilter")) source=lightFilter(source);
        source=source.replaceAll("(?<=\\d)f\\b","")
                     .replaceAll("(textureLod\\([^;\\n]+?,\\s*)MipMapLevel\\s*\\)","$1float(MipMapLevel))");
        // Keep Vivecraft's integer eye selector in its uniform block. Only the
        // arithmetic for the vignette center requires a float on GLSL ES.
        if(source.contains("circle_offset") && source.contains("int eye"))
            source=source.replaceAll("\\beye\\s*\\*\\s*circle_offset\\b","float(eye)*circle_offset");
        // The 1.21.11 transparency compositor initializes a float array with
        // integer zeros. Strict GLES compilers require the exact element type.
        // Leave integer indices, counters and nonzero initializers untouched.
        // Vanilla has six layers. Vivecraft adds occluded, unoccluded and hand targets.
        if(source.contains("depth_layers")){
            for(int n:new int[]{6,9})
                source=source.replaceAll(
                    "(\\bdepth_layers\\s*\\[\\s*"+n+"\\s*\\]\\s*=\\s*float\\s*\\[\\s*\\]\\s*\\()\\s*0(?:\\s*,\\s*0){"+(n-1)+"}\\s*\\)",
                    "$1 0.0"+", 0.0".repeat(n-1)+")");
        }
        // Whole numbers times a named constant, as in Vivecraft's End portal.
        source=source.replaceAll("(?<![\\w.])(\\d+)(?=\\s*[*]\\s*PI\\b)","$1.0");
        // The pinned desktop shaders rely on implicit int-to-float promotion.
        // Change only the mixed expressions, preserving integer texel addressing.
        source=source.replaceAll("/\\s*TextureSize\\b","/ vec2(TextureSize)");
        // Only call sites with three scalar expressions. Leave the function declaration intact.
        source=source.replaceAll("linear_fog_value\\((?!\\s*float\\s)([^,;]+),([^,;]+),([^);]+)\\)",
                "linear_fog_value(float($1),float($2),float($3))");
        if(source.contains("ivec2 uv"))
            source=source.replaceAll("\\buv\\s*/\\s*256[.]0","vec2(uv) / 256.0");
        if(source.contains("CameraBlockPos"))
            source=source.replaceAll("ChunkPosition\\s*-\\s*CameraBlockPos","vec3(ChunkPosition - CameraBlockPos)");
        // Shared section buffers keep the section's slot above the light value.
        if(source.contains("in ivec2 UV2;") && !source.contains("VoxySection") && (source.contains("ChunkPosition") || source.contains("ModelOffset")))
            source=lightOnly(source);
        if(source.contains("ivec2 UV2"))
            source=source.replaceAll("=\\s*UV2\\s*;","= vec2(UV2);");
        if(source.contains("1000.0"))
            source=source.replaceAll("(float\\s+\\w+\\s*=\\s*)([^;\\n]+?)/\\s*1000[.]0","$1float($2) / 1000.0");
        if(source.contains("texCoord.x") && source.contains("block_brightness"))
            source=source.replaceAll("(texCoord[.][xy]\\s*[*]\\s*)16(?![.0-9])","$116.0")
                         .replaceAll("/\\s*15(?![.0-9])","/ 15.0");
        if(source.contains("isamplerBuffer CloudFaces")){
            // ES 3.0 uses a signed integer texture for the packed face list.
            source=source.replace("isamplerBuffer CloudFaces","highp isampler2D CloudFaces")
                    .replaceAll("texelFetch\\(CloudFaces,\\s*([^)]+)\\)","texelFetch(CloudFaces, ivec2(($1) % 1024, ($1) / 1024), 0)");
        }
        String version="#version 300 es\n";
        if(source.contains(LISTS)) version=(Gles.newest?"#version 320 es\n":"#version 310 es\n#extension GL_EXT_texture_buffer : require\n")
            +"precision highp samplerBuffer;\nprecision highp isamplerBuffer;\nprecision highp usamplerBuffer;\n";
        return version+"""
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
    // The 1.21.11 sprite pass packs the animation fraction into the high
    // vertex-ID bits. Compute the two triangles without indexing a GLSL array.
    // Keep the std140 byte offsets (0, 64, 128, 136) of SpriteAnimationInfo.
    private static final String SPRITE_VERTEX="""
        #version 300 es
        precision highp float;
        precision highp int;
        layout(std140) uniform SpriteAnimationInfo {
            mat4 proj;
            mat4 sprite;
            vec2 pad;
            int level;
        };
        out vec2 uv;
        flat out int mip;
        out float progress;
        void main(){
            int id=gl_VertexID & 7;
            vec2 corner=vec2(id==1||id>=4?1.0:0.0,id==2||id==3||id==5?1.0:0.0);
            vec4 p=proj*(sprite*vec4(corner,0.0,1.0));
            gl_Position=vec4(p.xy,0.0,1.0);
            uv=mix(-pad,1.0+pad,corner);
            mip=level;
            progress=float(gl_VertexID >> 3)/1000.0;
        }
        """;
    private static final String SPRITE_FRAGMENT="""
        #version 300 es
        precision highp float;
        precision highp int;
        in vec2 uv;
        flat in int mip;
        out vec4 frag;
        """;
    private static final String BLIT=SPRITE_FRAGMENT+"""
        uniform highp sampler2D Sprite;
        void main(){frag=textureLod(Sprite,uv,float(mip));}
        """;
    private static final String INTERPOLATE=SPRITE_FRAGMENT+"""
        in float progress;
        uniform highp sampler2D CurrentSprite;
        uniform highp sampler2D NextSprite;
        void main(){
            vec4 a=textureLod(CurrentSprite,uv,float(mip));
            vec4 b=textureLod(NextSprite,uv,float(mip));
            frag=mix(a,b,progress);
        }
        """;

    Program compile(RenderPipeline pipeline,fyy override){
        gl.check();
        Program existing=cache.get(pipeline);
        if(existing!=null) return existing;
        fyy source=override==null?defaults:override;
        String defines=pipeline.getShaderDefines().b();
        try{
            Variant variant=new Variant(shader(source,pipeline.getVertexShader(),ShaderType.VERTEX),
                shader(source,pipeline.getFragmentShader(),ShaderType.FRAGMENT),defines,
                java.util.List.copyOf(pipeline.getVertexFormat().getElementAttributeNames()));
            // Only specialize the built-in sprite atlas passes. Keep custom
            // shaders and all world rendering on the normal translation path.
            if(pipeline.getVertexShader().toString().equals("minecraft:core/animate_sprite")
                && variant.vertex.contains("gl_VertexID & 7") && variant.vertex.contains("SpriteAnimationInfo")){
                String fragment=switch(pipeline.getFragmentShader().toString()){
                    case "minecraft:core/animate_sprite_blit" -> BLIT;
                    case "minecraft:core/animate_sprite_interpolate" -> INTERPOLATE;
                    default -> null;
                };
                if(fragment!=null) variant=new Variant(SPRITE_VERTEX,fragment,"",variant.attributes);
            }
            // GLES guarantees only 16 fragment samplers. Vivecraft uses 18.
            // Combine the three same-sized RGBA targets, preserving all depths.
            boolean pack=gl.fragmentUnits<18 && pipeline.getFragmentShader().toString().equals("vivecraft:post/vrtransparency")
                && variant.fragment.contains("uniform sampler2D VrOccludedSampler;");
            if(pack){
                String f=variant.fragment;
                int layer=0;
                for(String name:new String[]{"VrOccludedSampler","VrUnoccludedSampler","VrHandsSampler"}){
                    f=f.replace("uniform sampler2D "+name+";",layer==0?"uniform highp sampler2DArray VrOccludedSampler;":"")
                       .replace("texture("+name+", texCoord)","texture(VrOccludedSampler, vec3(texCoord,"+layer+".0))");
                    layer++;
                }
                variant=new Variant(variant.vertex,f,variant.defines,variant.attributes);
            }
            if(!Boolean.getBoolean("voxy.noLists") && LIST.matcher((variant.vertex+variant.fragment).replace("isamplerBuffer CloudFaces;","")).find())
                variant=new Variant(LISTS+variant.vertex,LISTS+variant.fragment,variant.defines,variant.attributes);
            Program p=linked.get(variant);
            if(p==null){
                int id=gl.cachedLink(variant.vertex,variant.fragment,variant.attributes.toArray(String[]::new),
                                     defines,this::translatedSource);
                if(id==0) throw new IllegalStateException("No program allocated");
                p=new Program(id);
                p.packedVr=pack;
                if(pipeline.getVertexShader().toString().equals("minecraft:core/terrain")) p.sections=sections(variant,defines);
                linked.put(variant,p);
            }
            cache.put(pipeline,p);
            if(p.lists==null) lists(p,variant,pipeline);
            if(cache.size()==1) ClientEntry.stage("GLES linked "+pipeline.getLocation());
            return p;
        }catch(Exception e){
            String error="Pipeline "+pipeline.getLocation()+" failed: "+e;
            try{ClientEntry.stage(error);}catch(Exception io){e.addSuppressed(io);}
            // Report invalid precompiled variants to the resource manager. During play,
            // leave out what this shader draws. One bad shader must not end the game.
            Program missing=new Program(0);
            if(override==null) cache.put(pipeline,missing);
            return missing;
        }
    }
    private int layers,width,height;
    int packLayers(VoxyDevice.Texture a,VoxyDevice.Texture b,VoxyDevice.Texture c){
        int w=a.getWidth(0),h=a.getHeight(0);
        if(b.getWidth(0)!=w || c.getWidth(0)!=w || b.getHeight(0)!=h || c.getHeight(0)!=h)
            throw new IllegalStateException("VR layer size mismatch");
        if(layers==0 || width!=w || height!=h){
            if(layers!=0) Gles.releaseTexture(layers);
            layers=Gles.texture(0x8058,w,h,3,1,false);
            width=w;height=h;
        }
        if(layers==0 || !Gles.packLayers(layers,w,h,a.id(),b.id(),c.id()))
            throw new IllegalStateException("VR layer copy failed");
        return layers;
    }
    void clear(){
        gl.check();
        if(layers!=0){Gles.releaseTexture(layers);layers=0;}
        linked.values().forEach(Program::close);
        linked.clear();
        translated.clear();
        cache.clear();
    }
}
