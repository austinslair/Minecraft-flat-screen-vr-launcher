// Converts desktop GLSL to GLSL ES through SPIR-V. The fast text translation in
// Programs.java handles known shaders. This handles any other shader, such as one
// from a mod, including the implicit int to float conversions that ES forbids.
#include <jni.h>
#include <cstdlib>
#include <cstring>
#include <sstream>
#include <string>
#include <glslang/Public/ShaderLang.h>
#include <glslang/Public/ResourceLimits.h>
#include <SPIRV/GlslangToSpv.h>
#include <spirv_glsl.hpp>

namespace {
std::string convert(std::string source,bool fragment){
    static const bool ready=glslang::InitializeProcess();
    if(!ready) return "";
    // Replace the version line. Extensions stay directly below it.
    size_t at=source.find("#version");
    if(at!=std::string::npos) source.erase(0,source.find('\n',at));
    // Nobody changes these two from zero and one, and ES through SPIR-V does not know their name.
    bool ranged=false;
    for(size_t i=0;(i=source.find("gl_DepthRange",i))!=std::string::npos;i+=14){source.replace(i,13,"voxyDepthRange");ranged=true;}
    if(ranged){
        // After what has to come first.
        size_t first=0,line=0;
        while(line<source.size()){
            size_t end=source.find('\n',line);
            if(end==std::string::npos) end=source.size()-1;
            const size_t word=source.find_first_not_of(" \t",line);
            if(word<=end && source.compare(word,10,"#extension")==0) first=end+1;
            line=end+1;
        }
        source.insert(first,"struct VoxyDepth{float near,far,diff;};\nconst VoxyDepth voxyDepthRange=VoxyDepth(0.0,1.0,1.0);\n");
    }
    source="#version 450 core\n"+source;
    // ES picks the precision of derivatives itself.
    for(const std::string name:{"dFdxFine","dFdyFine","fwidthFine","dFdxCoarse","dFdyCoarse","fwidthCoarse"})
        for(size_t i=0;(i=source.find(name+"(",i))!=std::string::npos;) source.erase(i+name.find_first_of("FC",3),name.size()-name.find_first_of("FC",3));
    const EShLanguage stage=fragment?EShLangFragment:EShLangVertex;
    glslang::TShader shader(stage);
    const char* text=source.c_str();
    shader.setStrings(&text,1);
    shader.setEnvInput(glslang::EShSourceGlsl,stage,glslang::EShClientOpenGL,100);
    shader.setEnvClient(glslang::EShClientOpenGL,glslang::EShTargetOpenGL_450);
    shader.setEnvTarget(glslang::EShTargetSpv,glslang::EShTargetSpv_1_0);
    shader.setAutoMapLocations(true);
    shader.setAutoMapBindings(true);
    const auto rules=static_cast<EShMessages>(EShMsgDefault|EShMsgSpvRules);
    if(!shader.parse(GetDefaultResources(),450,ECoreProfile,false,true,rules)) return std::string("!")+shader.getInfoLog();
    glslang::TProgram program;
    program.addShader(&shader);
    if(!program.link(rules) || !program.mapIO()) return std::string("!")+program.getInfoLog();
    std::vector<unsigned> words;
    glslang::SpvOptions options;
    options.disableOptimizer=true;
    glslang::GlslangToSpv(*program.getIntermediate(stage),words,&options);
    spirv_cross::CompilerGLSL compiler(std::move(words));
    auto target=compiler.get_common_options();
    target.version=300;
    target.es=true;
    target.vertex.fixup_clipspace=false;
    target.enable_420pack_extension=false;
    target.fragment.default_float_precision=spirv_cross::CompilerGLSL::Options::Highp;
    target.fragment.default_int_precision=spirv_cross::CompilerGLSL::Options::Highp;
    compiler.set_common_options(target);
    // The caller names its attributes, uniforms and blocks. Automatic numbers would
    // only hide them. The two stages are matched by name.
    auto resources=compiler.get_shader_resources();
    auto clear=[&](const spirv_cross::SmallVector<spirv_cross::Resource>& list){
        for(auto& r:list){
            compiler.unset_decoration(r.id,spv::DecorationLocation);
            compiler.unset_decoration(r.id,spv::DecorationBinding);
            compiler.unset_decoration(r.id,spv::DecorationDescriptorSet);
        }
    };
    clear(resources.stage_inputs);
    if(!fragment || resources.stage_outputs.size()==1) clear(resources.stage_outputs);
    clear(resources.uniform_buffers);
    clear(resources.sampled_images);
    clear(resources.gl_plain_uniforms);
    // ES has no default uniform values. Leave them in a comment for glbridge.cpp.
    std::istringstream lines(compiler.compile());
    std::string out;
    for(std::string line;std::getline(lines,line);){
        const size_t value=line.find(" = ");
        if(line.rfind("uniform ",0)==0 && value!=std::string::npos) line=line.substr(0,value)+"; //="+line.substr(value+2);
        out+=line+"\n";
    }
    return out;
}
char* run(const char* source,int fragment){
    std::string out;
    try{out=convert(source,fragment!=0);}
    catch(const std::exception& e){out=std::string("!")+e.what();}
    return strdup(out.c_str());
}
}
#define GLSL(name) Java_dev_voxyquest_runtime_Gles_##name
extern "C" {
// Returns ES source, or the reason after an exclamation mark.
JNIEXPORT jstring JNICALL GLSL(convert)(JNIEnv* env,jclass,jstring source,jboolean fragment){
    auto text=env->GetStringUTFChars(source,nullptr);
    if(!text) return nullptr;
    char* out=run(text,fragment);
    env->ReleaseStringUTFChars(source,text);
    auto result=env->NewStringUTF(out);
    std::free(out);
    return result;
}
// The desktop GL bridge in libvoxygpu.so calls the same function directly.
JNIEXPORT jlong JNICALL GLSL(converter)(JNIEnv*,jclass){return reinterpret_cast<jlong>(&run);}
}
