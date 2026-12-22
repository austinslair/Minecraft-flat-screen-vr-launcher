// Desktop OpenGL 3.3 entry points for mods, on top of the GLES context in gpu.cpp.
// LWJGL asks glProc for every function. Most exist in GLES with the same meaning.
// The rest are translated here. Calls that change state shared with the renderer
// set a flag, so gpu.cpp forgets what it cached before it draws again.
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <map>
#include <string>
#include <vector>
#include <dlfcn.h>
#include <jni.h>
#include <EGL/egl.h>
#include <GLES3/gl32.h>
#ifdef __ANDROID__
#include <android/log.h>
#define NOTE(...) __android_log_print(ANDROID_LOG_INFO,"VoxyGL",__VA_ARGS__)
#else
#define NOTE(...) (std::fprintf(stderr,"VoxyGL " __VA_ARGS__),std::fputc('\n',stderr))
#endif

bool foreignState=false;
namespace {
using Convert=char*(*)(const char*,int);
Convert converter=nullptr;
void* library(){
#ifdef __ANDROID__
    static void* lib=dlopen("libGLESv3.so",RTLD_NOW);
#else
    static void* lib=dlopen("libGLESv2.so.2",RTLD_NOW);
#endif
    return lib;
}
int version(){
    static int value=[]{
        GLint a=3,b=0;
        glGetIntegerv(GL_MAJOR_VERSION,&a);glGetIntegerv(GL_MINOR_VERSION,&b);
        return a*10+b;
    }();
    return value;
}
template<class T> T real(const char* name){return reinterpret_cast<T>(dlsym(library(),name));}

// Same call, same meaning. Only tell the renderer that shared state changed.
#define PASS(name,params,args) void name params { foreignState=true; ::name args; }
namespace shared {
PASS(glActiveTexture,(GLenum a),(a))
PASS(glBindTexture,(GLenum a,GLuint b),(a,b))
PASS(glBindSampler,(GLuint a,GLuint b),(a,b))
PASS(glBindFramebuffer,(GLenum a,GLuint b),(a,b))
PASS(glBindVertexArray,(GLuint a),(a))
PASS(glBindBufferBase,(GLenum a,GLuint b,GLuint c),(a,b,c))
PASS(glBindBufferRange,(GLenum a,GLuint b,GLuint c,GLintptr d,GLsizeiptr e),(a,b,c,d,e))
PASS(glUseProgram,(GLuint a),(a))
PASS(glViewport,(GLint a,GLint b,GLsizei c,GLsizei d),(a,b,c,d))
PASS(glScissor,(GLint a,GLint b,GLsizei c,GLsizei d),(a,b,c,d))
PASS(glColorMask,(GLboolean a,GLboolean b,GLboolean c,GLboolean d),(a,b,c,d))
PASS(glDepthMask,(GLboolean a),(a))
PASS(glDepthFunc,(GLenum a),(a))
PASS(glCullFace,(GLenum a),(a))
PASS(glFrontFace,(GLenum a),(a))
PASS(glBlendFunc,(GLenum a,GLenum b),(a,b))
PASS(glBlendFuncSeparate,(GLenum a,GLenum b,GLenum c,GLenum d),(a,b,c,d))
PASS(glBlendEquation,(GLenum a),(a))
PASS(glBlendEquationSeparate,(GLenum a,GLenum b),(a,b))
PASS(glPixelStorei,(GLenum a,GLint b),(a,b))
PASS(glPolygonOffset,(GLfloat a,GLfloat b),(a,b))
PASS(glDeleteTextures,(GLsizei a,const GLuint* b),(a,b))
PASS(glDeleteFramebuffers,(GLsizei a,const GLuint* b),(a,b))
PASS(glDeleteProgram,(GLuint a),(a))
PASS(glDeleteBuffers,(GLsizei a,const GLuint* b),(a,b))
}
// GLES has no switch for these. Enabling one would only leave an error behind.
bool known(GLenum cap){
    switch(cap){
        case GL_BLEND: case GL_CULL_FACE: case GL_DEPTH_TEST: case GL_DITHER: case GL_POLYGON_OFFSET_FILL:
        case GL_PRIMITIVE_RESTART_FIXED_INDEX: case GL_RASTERIZER_DISCARD: case GL_SAMPLE_ALPHA_TO_COVERAGE:
        case GL_SAMPLE_COVERAGE: case GL_SCISSOR_TEST: case GL_STENCIL_TEST: return true;
        case GL_SAMPLE_MASK: return version()>=31;
        case GL_SAMPLE_SHADING: case GL_DEBUG_OUTPUT: case GL_DEBUG_OUTPUT_SYNCHRONOUS: return version()>=32;
        default: return false;
    }
}
void enable(GLenum cap){if(known(cap)){foreignState=true;glEnable(cap);}}
void disable(GLenum cap){if(known(cap)){foreignState=true;glDisable(cap);}}
GLboolean isEnabled(GLenum cap){return known(cap)?glIsEnabled(cap):GLboolean(0);}

const GLubyte* getString(GLenum name){
    switch(name){
        case GL_VERSION: return reinterpret_cast<const GLubyte*>("3.3.0 Voxy GLES");
        case GL_SHADING_LANGUAGE_VERSION: return reinterpret_cast<const GLubyte*>("3.30");
        case GL_EXTENSIONS: return nullptr; // Core profiles list them one at a time.
        default: return glGetString(name);
    }
}
// Only promise what works. A mod then picks its plain OpenGL 3.3 path.
constexpr const char* EXTENSIONS[]={"GL_ARB_vertex_array_object","GL_ARB_framebuffer_object","GL_ARB_sampler_objects",
    "GL_ARB_uniform_buffer_object","GL_ARB_map_buffer_range","GL_ARB_copy_buffer","GL_ARB_sync"};
const GLubyte* getStringi(GLenum name,GLuint i){
    if(name!=GL_EXTENSIONS || i>=sizeof(EXTENSIONS)/sizeof(*EXTENSIONS)) return nullptr;
    return reinterpret_cast<const GLubyte*>(EXTENSIONS[i]);
}
void getIntegerv(GLenum name,GLint* out){
    switch(name){
        case GL_MAJOR_VERSION: case GL_MINOR_VERSION: *out=3; return;
        case GL_NUM_EXTENSIONS: *out=sizeof(EXTENSIONS)/sizeof(*EXTENSIONS); return;
        case 0x9126: *out=1; return; // GL_CONTEXT_PROFILE_MASK, core.
        case 0x821e: *out=0; return; // GL_CONTEXT_FLAGS.
        case 0x0c01: glGetIntegerv(GL_DRAW_BUFFER0,out); return; // GL_DRAW_BUFFER.
        default: *out=0; glGetIntegerv(name,out);
    }
}

void bindBuffer(GLenum target,GLuint id){
    if(target==GL_PIXEL_UNPACK_BUFFER || target==GL_PIXEL_PACK_BUFFER) foreignState=true;
    glBindBuffer(target,id);
}
void shaderSource(GLuint shader,GLsizei count,const GLchar* const* text,const GLint* length){
    std::string source;
    for(GLsizei i=0;i<count;i++){
        if(length && length[i]>=0) source.append(text[i],length[i]);
        else source.append(text[i]);
    }
    GLint type=0;
    glGetShaderiv(shader,GL_SHADER_TYPE,&type);
    char* converted=nullptr;
    if(source.find(" es")==std::string::npos || source.find(" es")>source.find('\n',source.find("#version"))){
        if(converter) converted=converter(source.c_str(),type==GL_FRAGMENT_SHADER);
    }
    const char* use=converted && *converted!='!'?converted:source.c_str();
    if(converted && *converted=='!') NOTE("Shader not converted: %.900s",converted+1);
    glShaderSource(shader,1,&use,nullptr);
    std::free(converted);
}
void bindFragDataLocation(GLuint,GLuint,const char*){} // One output is always zero in GLES.
void clearDepth(double v){glClearDepthf(float(v));}
void depthRange(double a,double b){glDepthRangef(float(a),float(b));}
void drawBuffer(GLenum mode){
    foreignState=true;
    GLint fb=0;
    glGetIntegerv(GL_DRAW_FRAMEBUFFER_BINDING,&fb);
    if(!fb) mode=mode?GL_BACK:GL_NONE;
    glDrawBuffers(1,&mode);
}
void* mapBuffer(GLenum target,GLenum access){
    GLint size=0;
    glGetBufferParameteriv(target,GL_BUFFER_SIZE,&size);
    GLbitfield bits=access==0x88b8?GL_MAP_READ_BIT:access==0x88b9?GL_MAP_WRITE_BIT:GL_MAP_READ_BIT|GL_MAP_WRITE_BIT;
    return glMapBufferRange(target,0,size,bits);
}
void getBufferSubData(GLenum target,GLintptr offset,GLsizeiptr size,void* out){
    if(size<=0) return;
    if(void* p=glMapBufferRange(target,offset,size,GL_MAP_READ_BIT)){
        std::memcpy(out,p,size);
        glUnmapBuffer(target);
    }
}
// GLES 3.2 adds a base vertex. Older contexts move every attribute instead.
void drawBase(GLenum mode,GLsizei count,GLenum type,const void* first,GLint base){
    static const auto direct=version()>=32?real<decltype(&glDrawElementsBaseVertex)>("glDrawElementsBaseVertex"):nullptr;
    if(direct){direct(mode,count,type,first,base);return;}
    if(!base){glDrawElements(mode,count,type,first);return;}
    GLint old=0,limit=0;
    glGetIntegerv(GL_ARRAY_BUFFER_BINDING,&old);
    glGetIntegerv(GL_MAX_VERTEX_ATTRIBS,&limit);
    auto move=[&](int by){
        for(GLint i=0;i<limit;i++){
            GLint on=0;
            glGetVertexAttribiv(i,GL_VERTEX_ATTRIB_ARRAY_ENABLED,&on);
            if(!on) continue;
            GLint buffer=0,size=0,kind=0,norm=0,stride=0,integer=0;
            void* ptr=nullptr;
            glGetVertexAttribiv(i,GL_VERTEX_ATTRIB_ARRAY_BUFFER_BINDING,&buffer);
            glGetVertexAttribiv(i,GL_VERTEX_ATTRIB_ARRAY_SIZE,&size);
            glGetVertexAttribiv(i,GL_VERTEX_ATTRIB_ARRAY_TYPE,&kind);
            glGetVertexAttribiv(i,GL_VERTEX_ATTRIB_ARRAY_NORMALIZED,&norm);
            glGetVertexAttribiv(i,GL_VERTEX_ATTRIB_ARRAY_STRIDE,&stride);
            glGetVertexAttribiv(i,GL_VERTEX_ATTRIB_ARRAY_INTEGER,&integer);
            glGetVertexAttribPointerv(i,GL_VERTEX_ATTRIB_ARRAY_POINTER,&ptr);
            glBindBuffer(GL_ARRAY_BUFFER,buffer);
            auto at=reinterpret_cast<const void*>(reinterpret_cast<intptr_t>(ptr)+intptr_t(stride)*by);
            if(integer) glVertexAttribIPointer(i,size,kind,stride,at);
            else glVertexAttribPointer(i,size,kind,norm,stride,at);
        }
    };
    move(base);
    glDrawElements(mode,count,type,first);
    move(-base);
    glBindBuffer(GL_ARRAY_BUFFER,old);
}
void multiDrawBase(GLenum mode,const GLsizei* count,GLenum type,const void* const* first,GLsizei n,const GLint* base){
    for(GLsizei i=0;i<n;i++) if(count[i]>0) drawBase(mode,count[i],type,first[i],base[i]);
}
void multiDrawElements(GLenum mode,const GLsizei* count,GLenum type,const void* const* first,GLsizei n){
    for(GLsizei i=0;i<n;i++) if(count[i]>0) glDrawElements(mode,count[i],type,first[i]);
}
void multiDrawArrays(GLenum mode,const GLint* first,const GLsizei* count,GLsizei n){
    for(GLsizei i=0;i<n;i++) if(count[i]>0) glDrawArrays(mode,first[i],count[i]);
}
// Desktop code may pick any pair of formats. GLES wants matching ones.
struct Format{GLint internal;GLenum format,type;bool swap;};
Format pick(GLint internal,GLenum format,GLenum type){
    bool swap=format==0x80e1; // GL_BGRA.
    if(swap) format=GL_RGBA;
    if(type==0x8367 || type==0x8035) type=GL_UNSIGNED_BYTE; // 8_8_8_8 variants, little endian.
    switch(internal){
        case GL_RGBA: case 4: internal=GL_RGBA8; break;
        case GL_RGB: case 3: internal=GL_RGB8; break;
        case GL_RG: internal=GL_RG8; break;
        case GL_RED: case 1: internal=GL_R8; break;
        case GL_DEPTH_COMPONENT: case 0x81a7: // GL_DEPTH_COMPONENT32.
            internal=type==GL_FLOAT?GL_DEPTH_COMPONENT32F:type==GL_UNSIGNED_SHORT?GL_DEPTH_COMPONENT16:GL_DEPTH_COMPONENT24;
            break;
        case GL_DEPTH_STENCIL: internal=GL_DEPTH24_STENCIL8; break;
        case 0x805b: internal=GL_RGBA16F; break; // GL_RGBA16.
        default: break;
    }
    switch(internal){
        case GL_DEPTH_COMPONENT24: case GL_DEPTH_COMPONENT16: format=GL_DEPTH_COMPONENT;
            type=internal==GL_DEPTH_COMPONENT16?GL_UNSIGNED_SHORT:GL_UNSIGNED_INT; break;
        case GL_DEPTH_COMPONENT32F: format=GL_DEPTH_COMPONENT;type=GL_FLOAT;break;
        case GL_DEPTH24_STENCIL8: format=GL_DEPTH_STENCIL;type=GL_UNSIGNED_INT_24_8;break;
        case GL_RGBA16F: case GL_RGB16F: case GL_R11F_G11F_B10F: case GL_RGBA32F: case GL_RG16F: case GL_R16F:
            if(type==GL_UNSIGNED_BYTE) type=GL_FLOAT; break;
        default: break;
    }
    return {internal,format,type,swap};
}
const void* swizzle(const void* data,size_t pixels,std::vector<unsigned char>& copy){
    GLint unpack=0,row=0;
    glGetIntegerv(GL_PIXEL_UNPACK_BUFFER_BINDING,&unpack);
    glGetIntegerv(GL_UNPACK_ROW_LENGTH,&row);
    if(!data || unpack || row) return data;
    copy.assign(static_cast<const unsigned char*>(data),static_cast<const unsigned char*>(data)+pixels*4);
    for(size_t i=0;i<pixels;i++) std::swap(copy[i*4],copy[i*4+2]);
    return copy.data();
}
void texImage2D(GLenum target,GLint level,GLint internal,GLsizei w,GLsizei h,GLint border,GLenum format,GLenum type,const void* data){
    if(target==0x8064) return; // A proxy only asks whether the size fits.
    foreignState=true;
    auto f=pick(internal,format,type);
    std::vector<unsigned char> copy;
    if(f.swap && f.type==GL_UNSIGNED_BYTE) data=swizzle(data,size_t(w)*h,copy);
    glTexImage2D(target,level,f.internal,w,h,border,f.format,f.type,data);
}
void texSubImage2D(GLenum target,GLint level,GLint x,GLint y,GLsizei w,GLsizei h,GLenum format,GLenum type,const void* data){
    foreignState=true;
    auto f=pick(0,format,type);
    std::vector<unsigned char> copy;
    if(f.swap && f.type==GL_UNSIGNED_BYTE) data=swizzle(data,size_t(w)*h,copy);
    glTexSubImage2D(target,level,x,y,w,h,f.format,f.type,data);
}
void getTexImage(GLenum target,GLint level,GLenum format,GLenum type,void* out){
    GLint texture=0,old=0,w=0,h=0;
    static const auto levels=version()>=31?real<decltype(&glGetTexLevelParameteriv)>("glGetTexLevelParameteriv"):nullptr;
    if(target!=GL_TEXTURE_2D || !levels) return;
    glGetIntegerv(GL_TEXTURE_BINDING_2D,&texture);
    levels(target,level,GL_TEXTURE_WIDTH,&w);
    levels(target,level,GL_TEXTURE_HEIGHT,&h);
    glGetIntegerv(GL_READ_FRAMEBUFFER_BINDING,&old);
    GLuint fb=0;
    glGenFramebuffers(1,&fb);
    glBindFramebuffer(GL_READ_FRAMEBUFFER,fb);
    glFramebufferTexture2D(GL_READ_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,texture,level);
    if(glCheckFramebufferStatus(GL_READ_FRAMEBUFFER)==GL_FRAMEBUFFER_COMPLETE){
        auto f=pick(0,format,type);
        glReadPixels(0,0,w,h,f.format,f.type,out);
        if(f.swap && f.type==GL_UNSIGNED_BYTE){
            auto p=static_cast<unsigned char*>(out);
            for(size_t i=0;i<size_t(w)*h;i++) std::swap(p[i*4],p[i*4+2]);
        }
    }
    glBindFramebuffer(GL_READ_FRAMEBUFFER,old);
    glDeleteFramebuffers(1,&fb);
}
bool parameter(GLenum name){return name!=0x8501 && name!=0x8191 && name!=0x884b;} // LOD bias, mipmaps, depth mode.
void texParameteri(GLenum t,GLenum n,GLint v){
    if(!parameter(n)) return;
    if(v==0x2900) v=GL_CLAMP_TO_EDGE; // GL_CLAMP.
    glTexParameteri(t,n,v);
}
void texParameterf(GLenum t,GLenum n,GLfloat v){if(parameter(n)) glTexParameterf(t,n,v);}
intptr_t nothing(){return 0;}

struct Entry{const char* name;void* call;};
#define OWN(name,call) {name,reinterpret_cast<void*>(&call)}
#define SHARED(name) {#name,reinterpret_cast<void*>(&shared::name)}
const Entry TABLE[]={
    SHARED(glActiveTexture),SHARED(glBindTexture),SHARED(glBindSampler),SHARED(glBindFramebuffer),SHARED(glBindVertexArray),
    SHARED(glBindBufferBase),SHARED(glBindBufferRange),SHARED(glUseProgram),SHARED(glViewport),SHARED(glScissor),
    SHARED(glColorMask),SHARED(glDepthMask),SHARED(glDepthFunc),SHARED(glCullFace),SHARED(glFrontFace),SHARED(glBlendFunc),
    SHARED(glBlendFuncSeparate),SHARED(glBlendEquation),SHARED(glBlendEquationSeparate),SHARED(glDeleteTextures),
    SHARED(glDeleteFramebuffers),SHARED(glDeleteProgram),SHARED(glDeleteBuffers),SHARED(glPixelStorei),SHARED(glPolygonOffset),OWN("glBindBuffer",bindBuffer),
    OWN("glEnable",enable),OWN("glDisable",disable),OWN("glIsEnabled",isEnabled),
    OWN("glGetString",getString),OWN("glGetStringi",getStringi),OWN("glGetIntegerv",getIntegerv),
    OWN("glShaderSource",shaderSource),OWN("glBindFragDataLocation",bindFragDataLocation),
    OWN("glClearDepth",clearDepth),OWN("glDepthRange",depthRange),OWN("glDrawBuffer",drawBuffer),
    OWN("glMapBuffer",mapBuffer),OWN("glGetBufferSubData",getBufferSubData),
    OWN("glDrawElementsBaseVertex",drawBase),OWN("glMultiDrawElementsBaseVertex",multiDrawBase),
    OWN("glMultiDrawElements",multiDrawElements),OWN("glMultiDrawArrays",multiDrawArrays),
    OWN("glTexImage2D",texImage2D),OWN("glTexSubImage2D",texSubImage2D),OWN("glGetTexImage",getTexImage),
    OWN("glTexParameteri",texParameteri),OWN("glTexParameterf",texParameterf)
};
}
extern "C" {
JNIEXPORT void JNICALL Java_dev_voxyquest_runtime_Gles_setConverter(JNIEnv*,jclass,jlong call){
    converter=reinterpret_cast<Convert>(call);
    while(glGetError()!=GL_NO_ERROR){} // LWJGL takes an old error for a missing context.
}
JNIEXPORT jlong JNICALL Java_dev_voxyquest_runtime_Gles_glProc(JNIEnv* env,jclass,jstring name){
    auto text=env->GetStringUTFChars(name,nullptr);
    if(!text) return 0;
    void* found=nullptr;
    for(auto& e:TABLE) if(!std::strcmp(e.name,text)){found=e.call;break;}
    if(!found) found=dlsym(library(),text);
    // A core function that GLES lacks does nothing. LWJGL would stop the game instead.
    if(!found) found=reinterpret_cast<void*>(&nothing);
    env->ReleaseStringUTFChars(name,text);
    return reinterpret_cast<jlong>(found);
}
}
