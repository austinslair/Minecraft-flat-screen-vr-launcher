#include "../bridge/mesh.h"
#include <jni.h>
#include <EGL/egl.h>
#include <fstream>
#include <cassert>

static EGLDisplay display;
static EGLContext context;
static EGLSurface surface;

static std::string source(JNIEnv* env,jstring path) {
    auto name=env->GetStringUTFChars(path,nullptr);
    std::ifstream stream(name);
    env->ReleaseStringUTFChars(path,name);
    return {std::istreambuf_iterator<char>(stream),{}};
}

extern "C" JNIEXPORT void JNICALL
Java_dev_voxyquest_bridge_MeshBridge_beginTest(JNIEnv* env,jclass,jstring vertex,jstring fragment) {
    display=eglGetDisplay(EGL_DEFAULT_DISPLAY);
    assert(eglInitialize(display,nullptr,nullptr));
    EGLint attrs[]={EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,EGL_RENDERABLE_TYPE,EGL_OPENGL_ES3_BIT,
        EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_ALPHA_SIZE,8,EGL_NONE};
    EGLConfig cfg;
    EGLint n;
    assert(eglChooseConfig(display,attrs,&cfg,1,&n) && n);
    EGLint dims[]={EGL_WIDTH,32,EGL_HEIGHT,32,EGL_NONE};
    surface=eglCreatePbufferSurface(display,cfg,dims);
    EGLint version[]={EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE};
    context=eglCreateContext(display,cfg,EGL_NO_CONTEXT,version);
    assert(eglMakeCurrent(display,surface,surface,context));
    voxy::destination=new voxy::Mesh;
    std::string message;
    if(!voxy::destination->init(source(env,vertex).c_str(),source(env,fragment).c_str(),message))
        env->ThrowNew(env->FindClass("java/lang/AssertionError"),message.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_dev_voxyquest_bridge_MeshBridge_verifyPixels(JNIEnv* env,jclass) {
    glClearColor(0,0,0,1);
    glClear(GL_COLOR_BUFFER_BIT);
    voxy::destination->draw(voxy::identity,voxy::identity);
    unsigned char expected[4][4]={{255,0,0,255},{0,128,0,255},{0,0,255,255},{0,0,0,255}};
    for(int i=0;i<4;i++) {
        unsigned char pixel[4]{};
        glReadPixels(8+16*(i%2),8+16*(i/2),1,1,GL_RGBA,GL_UNSIGNED_BYTE,pixel);
        if(glGetError()!=GL_NO_ERROR || !std::equal(pixel,pixel+4,expected[i])) {
            env->ThrowNew(env->FindClass("java/lang/AssertionError"),"Incorrect UV, tint or alpha");
            return;
        }
    }
}
extern "C" JNIEXPORT void JNICALL
Java_dev_voxyquest_bridge_MeshBridge_endTest(JNIEnv*,jclass) {
    delete voxy::destination;
    voxy::destination=nullptr;
    eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);
    eglDestroyContext(display,context);
    eglDestroySurface(display,surface);
    eglTerminate(display);
}
