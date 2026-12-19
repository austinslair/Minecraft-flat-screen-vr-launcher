#include "../quest/beacon.h"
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
        EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_ALPHA_SIZE,8,EGL_DEPTH_SIZE,16,EGL_NONE};
    EGLConfig cfg;
    EGLint n;
    assert(eglChooseConfig(display,attrs,&cfg,1,&n) && n);
    EGLint dims[]={EGL_WIDTH,256,EGL_HEIGHT,256,EGL_NONE};
    surface=eglCreatePbufferSurface(display,cfg,dims);
    EGLint version[]={EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE};
    context=eglCreateContext(display,cfg,EGL_NO_CONTEXT,version);
    assert(eglMakeCurrent(display,surface,surface,context));
    voxy::destination=new voxy::Mesh;
    std::string message;
    glViewport(0,0,vertex?32:256,vertex?32:256);
    bool valid=vertex ?
        voxy::destination->init(source(env,vertex).c_str(),source(env,fragment).c_str(),message) :
        voxy::destination->init(beacon::vertex,beacon::fragment,message,voxy::Format::Block);
    if(!valid)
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

extern "C" JNIEXPORT void JNICALL
Java_dev_voxyquest_bridge_MeshBridge_verifySectionPixels(JNIEnv*,jclass) {
    glEnable(GL_DEPTH_TEST);
    double center[2]{};
    for(int i=0;i<2;i++){
        XrView view{};
        view.pose.orientation.w=1;
        view.pose.position.x=i?.032f:-.032f;
        view.fov={-.65f,.65f,.65f,-.65f};
        glClearColor(0,0,0,1);
        glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
        beacon::draw(*voxy::destination,view,0);
        std::vector<unsigned char> data(256*256*4);
        glReadPixels(0,0,256,256,GL_RGBA,GL_UNSIGNED_BYTE,data.data());
        assert(glGetError()==GL_NO_ERROR);
        int lamp=0, red=0, trees=0;
        for(int j=0;j<256*256;++j) {
            auto p=data.data()+4*j;
            if(p[0]>220 && p[1]>165 && p[2]<110) {++lamp; center[i]+=j%256;}
            if(p[0]>110 && p[0]>2*p[1]) ++red;
            if(p[1]>60 && p[1]>2*p[0]) ++trees;
        }
        assert(lamp>8 && red>8 && trees>8);
        center[i]/=lamp;
    }
    assert(center[0]>center[1]+2 && center[0]<center[1]+10);
    puts("BLOCK light, tint and stereo disparity checks passed");
}

// Compare the same menu sampled by both eyes at a known integer disparity.
extern "C" JNIEXPORT void JNICALL
Java_dev_voxyquest_bridge_MeshBridge_verifyPanelPixels(JNIEnv* env,jclass) {
    constexpr int w=224, h=126, shift=4;
    std::vector<unsigned char> images[2];
    glViewport(0,0,w,h);
    for(int eye=0;eye<2;eye++) {
        auto view=voxy::identity;
        view[12]=(eye?-1.f:1.f)*shift/w;
        glClearColor(0,0,0,1);
        glClear(GL_COLOR_BUFFER_BIT);
        voxy::destination->draw(view,voxy::identity);
        images[eye].resize(w*h*4);
        glReadPixels(0,0,w,h,GL_RGBA,GL_UNSIGNED_BYTE,images[eye].data());
    }
    int errors=0, low=255, high=0, edges=0;
    for(int y=0;y<h;y++) for(int x=1;x<w-shift;x++) {
        int i=4*(y*w+x);
        int a=images[0][i+4*shift], b=images[1][i];
        low=std::min(low,b);
        high=std::max(high,b);
        errors+=std::abs(a-b)>3;
        edges+=std::abs(b-images[1][i-4])>20;
    }
    printf("Title stereo panel range %d..%d, edges %d, mismatches %d\n",low,high,edges,errors);
    if(glGetError()!=GL_NO_ERROR || high-low<80 || edges<200 || errors>w*h/100)
        env->ThrowNew(env->FindClass("java/lang/AssertionError"),"Empty or inconsistent title frame");
}
