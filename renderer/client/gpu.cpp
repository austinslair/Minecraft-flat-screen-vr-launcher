#include <jni.h>
#include <EGL/egl.h>
#include <GLES3/gl3.h>
#include <memory>
#include <limits>

// The isolated client harness has no headset. A pbuffer makes resources
// available to the game without a desktop window or presentation path.
namespace {
struct Context {
    EGLDisplay display=EGL_NO_DISPLAY;
    EGLContext context=EGL_NO_CONTEXT;
    EGLSurface surface=EGL_NO_SURFACE;
    bool start(){
        display=eglGetDisplay(EGL_DEFAULT_DISPLAY);
        if(!display || !eglInitialize(display,nullptr,nullptr) || !eglBindAPI(EGL_OPENGL_ES_API)) return false;
        const EGLint attrs[]={EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,EGL_RENDERABLE_TYPE,EGL_OPENGL_ES3_BIT,EGL_NONE};
        EGLConfig config;
        EGLint count=0;
        if(!eglChooseConfig(display,attrs,&config,1,&count) || count!=1) return false;
        const EGLint dims[]={EGL_WIDTH,1,EGL_HEIGHT,1,EGL_NONE};
        surface=eglCreatePbufferSurface(display,config,dims);
        const EGLint version[]={EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE};
        context=eglCreateContext(display,config,EGL_NO_CONTEXT,version);
        return context && surface && eglMakeCurrent(display,surface,surface,context);
    }
    ~Context(){
        if(!display) return;
        if(context && eglGetCurrentContext()==context)
            eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);
        if(context) eglDestroyContext(display,context);
        if(surface) eglDestroySurface(display,surface);
        eglTerminate(display);
    }
};
}
#define GPU(name) Java_dev_voxyquest_runtime_Gles_##name
extern "C" {
JNIEXPORT jlong JNICALL GPU(open)(JNIEnv*,jclass){
    auto ctx=std::make_unique<Context>();
    if(!ctx->start()) return 0;
    return reinterpret_cast<jlong>(ctx.release());
}
JNIEXPORT void JNICALL GPU(destroy)(JNIEnv*,jclass,jlong ptr){delete reinterpret_cast<Context*>(ptr);}
JNIEXPORT jint JNICALL GPU(integer)(JNIEnv*,jclass,jint token){
    GLint value=0;
    glGetIntegerv(token,&value);
    return value;
}
JNIEXPORT jstring JNICALL GPU(string)(JNIEnv* env,jclass,jint token){
    auto s=glGetString(token);
    return s?env->NewStringUTF(reinterpret_cast<const char*>(s)):nullptr;
}
JNIEXPORT jint JNICALL GPU(buffer)(JNIEnv* env,jclass,jlong bytes,jobject data){
    if(bytes<=0 || bytes>std::numeric_limits<GLsizeiptr>::max()) return 0;
    auto src=data?env->GetDirectBufferAddress(data):nullptr;
    if(data && (!src || env->GetDirectBufferCapacity(data)<bytes)) return 0;
    GLuint id=0;
    glGenBuffers(1,&id);
    glBindBuffer(GL_COPY_WRITE_BUFFER,id);
    glBufferData(GL_COPY_WRITE_BUFFER,bytes,src,GL_DYNAMIC_DRAW);
    glBindBuffer(GL_COPY_WRITE_BUFFER,0);
    if(glGetError()==GL_NO_ERROR) return id;
    glDeleteBuffers(1,&id);
    return 0;
}
JNIEXPORT void JNICALL GPU(releaseBuffer)(JNIEnv*,jclass,jint id){
    GLuint name=id;
    glDeleteBuffers(1,&name);
}
JNIEXPORT jint JNICALL GPU(texture)(JNIEnv*,jclass,jint format,jint width,jint height,jint layers,jint levels,jboolean cube){
    GLuint name=0;
    GLenum target=cube?GL_TEXTURE_CUBE_MAP:layers>1?GL_TEXTURE_2D_ARRAY:GL_TEXTURE_2D;
    glGenTextures(1,&name);
    glBindTexture(target,name);
    if(target==GL_TEXTURE_2D_ARRAY) glTexStorage3D(target,levels,format,width,height,layers);
    else glTexStorage2D(target,levels,format,width,height);
    glBindTexture(target,0);
    if(glGetError()==GL_NO_ERROR) return name;
    glDeleteTextures(1,&name);
    return 0;
}
JNIEXPORT void JNICALL GPU(releaseTexture)(JNIEnv*,jclass,jint id){
    GLuint name=id;
    glDeleteTextures(1,&name);
}
JNIEXPORT jint JNICALL GPU(sampler)(JNIEnv*,jclass,jboolean u,jboolean v,jboolean min,jboolean mag,jfloat maxLod){
    GLuint name=0;
    glGenSamplers(1,&name);
    glSamplerParameteri(name,GL_TEXTURE_WRAP_S,u?GL_REPEAT:GL_CLAMP_TO_EDGE);
    glSamplerParameteri(name,GL_TEXTURE_WRAP_T,v?GL_REPEAT:GL_CLAMP_TO_EDGE);
    glSamplerParameteri(name,GL_TEXTURE_MAG_FILTER,mag?GL_LINEAR:GL_NEAREST);
    glSamplerParameteri(name,GL_TEXTURE_MIN_FILTER,maxLod<=0?(min?GL_LINEAR:GL_NEAREST):
                        (min?GL_LINEAR_MIPMAP_LINEAR:GL_NEAREST_MIPMAP_NEAREST));
    glSamplerParameterf(name,GL_TEXTURE_MAX_LOD,maxLod);
    if(glGetError()==GL_NO_ERROR) return name;
    glDeleteSamplers(1,&name);
    return 0;
}
JNIEXPORT void JNICALL GPU(releaseSampler)(JNIEnv*,jclass,jint id){
    GLuint name=id;
    glDeleteSamplers(1,&name);
}
}
