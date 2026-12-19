#include "../world.h"
#include "../multiview.h"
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

static void startContext(){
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
}
static void stopContext(){
    eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);
    eglDestroyContext(display,context);
    eglDestroySurface(display,surface);
    eglTerminate(display);
}

extern "C" JNIEXPORT void JNICALL
Java_dev_voxyquest_bridge_MeshBridge_beginTest(JNIEnv* env,jclass,jstring vertex,jstring fragment) {
    startContext();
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
    stopContext();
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

#include "../menu.h"

namespace {
// Only the CI probe borrows Minecraft's context. Restore its GL bindings
// before returning to the game, including on a failed pixel check.
struct RestoreGL {
    GLint program,vao,active,texture,sampler,read,draw,rb,viewport[4];
    GLboolean mask[4],enabled[5];
    const GLenum caps[5]={GL_DEPTH_TEST,GL_BLEND,GL_CULL_FACE,GL_STENCIL_TEST,GL_SCISSOR_TEST};
    RestoreGL() {
        glGetIntegerv(GL_CURRENT_PROGRAM,&program);
        glGetIntegerv(GL_VERTEX_ARRAY_BINDING,&vao);
        glGetIntegerv(GL_ACTIVE_TEXTURE,&active);
        glActiveTexture(GL_TEXTURE0);
        glGetIntegerv(GL_TEXTURE_BINDING_2D,&texture);
        glGetIntegerv(GL_SAMPLER_BINDING,&sampler);
        glGetIntegerv(GL_READ_FRAMEBUFFER_BINDING,&read);
        glGetIntegerv(GL_DRAW_FRAMEBUFFER_BINDING,&draw);
        glGetIntegerv(GL_RENDERBUFFER_BINDING,&rb);
        glGetIntegerv(GL_VIEWPORT,viewport);
        glGetBooleanv(GL_COLOR_WRITEMASK,mask);
        for(int i=0;i<5;++i) enabled[i]=glIsEnabled(caps[i]);
        glDisable(GL_SCISSOR_TEST);
        glColorMask(1,1,1,1);
    }
    ~RestoreGL() {
        glUseProgram(program);
        glBindVertexArray(vao);
        glBindTexture(GL_TEXTURE_2D,texture);
        glBindSampler(0,sampler);
        glActiveTexture(active);
        glBindFramebuffer(GL_READ_FRAMEBUFFER,read);
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER,draw);
        glBindRenderbuffer(GL_RENDERBUFFER,rb);
        glViewport(viewport[0],viewport[1],viewport[2],viewport[3]);
        glColorMask(mask[0],mask[1],mask[2],mask[3]);
        for(int i=0;i<5;++i) {
            if(enabled[i]) glEnable(caps[i]); else glDisable(caps[i]);
        }
    }
};

// In-world uploads and captures can leave the game row stride active.
// A client pointer is only valid with the pack buffer unbound.
struct TightReadback {
    GLint buffer=0, saved[4]{};
    static constexpr GLenum keys[]={GL_PACK_ALIGNMENT,GL_PACK_ROW_LENGTH,GL_PACK_SKIP_ROWS,GL_PACK_SKIP_PIXELS};
    TightReadback() {
        glGetIntegerv(GL_PIXEL_PACK_BUFFER_BINDING,&buffer);
        glBindBuffer(GL_PIXEL_PACK_BUFFER,0);
        for(int i=0;i<4;i++) {
            glGetIntegerv(keys[i],&saved[i]);
            glPixelStorei(keys[i],i==0?1:0);
        }
        printf("Client pack buffer %d alignment %d row %d skip %d,%d\n",buffer,saved[0],saved[1],saved[2],saved[3]);
    }
    ~TightReadback() {
        for(int i=0;i<4;i++) glPixelStorei(keys[i],saved[i]);
        glBindBuffer(GL_PIXEL_PACK_BUFFER,buffer);
    }
};

// Test harness for a shared client context. Reuse all GL objects until
// shutdown. Read pixels only at control points outside the timed sections.
struct PanelProbe {
    voxy::Menu panel;
    GLuint fb[2]{},color[2]{};
    GLuint texture=0;
    int width=0,height=0;
    bool init(std::string& error) {
        if(!panel.init(error)) return false;
        glGenFramebuffers(2,fb);
        glGenRenderbuffers(2,color);
        for(int i=0;i<2;i++) {
            glBindFramebuffer(GL_FRAMEBUFFER,fb[i]);
            glBindRenderbuffer(GL_RENDERBUFFER,color[i]);
            glRenderbufferStorage(GL_RENDERBUFFER,GL_RGBA8,256,256);
            glFramebufferRenderbuffer(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_RENDERBUFFER,color[i]);
            if(glCheckFramebufferStatus(GL_FRAMEBUFFER)!=GL_FRAMEBUFFER_COMPLETE) return false;
        }
        return true;
    }
    ~PanelProbe(){
        glDeleteFramebuffers(2,fb);
        glDeleteRenderbuffers(2,color);
    }
    bool draw() {
        voxy::Menu::Frame frame{panel,texture,width,height};
        glViewport(0,0,256,256);
        for(int eye=0;eye<2;eye++) {
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,fb[eye]);
            XrView view{};
            view.pose.orientation.w=1;
            view.pose.position.x=eye?.03125f:-.03125f;
            view.fov={-.78539816f,.78539816f,.78539816f,-.78539816f};
            const float black[]={0,0,0,1};
            glClearBufferfv(GL_COLOR,0,black);
            if(!voxy::Menu::draw(&frame,eye,view,0)) return false;
        }
        return true;
    }
};
thread_local PanelProbe* probe=nullptr;
}

extern "C" JNIEXPORT void JNICALL
Java_dev_voxyquest_tests_TitleFrame_close(JNIEnv*,jclass) {
    delete probe;
    probe=nullptr;
}

extern "C" JNIEXPORT void JNICALL
Java_dev_voxyquest_tests_TitleFrame_present(JNIEnv* env,jclass) {
    RestoreGL guard;
    if(!probe || !probe->draw())
        env->ThrowNew(env->FindClass("java/lang/AssertionError"),"Missing live game target");
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_voxyquest_tests_TitleFrame_check(JNIEnv* env,jclass,jint id,jint width,jint height) {
    RestoreGL guard;
    if(!probe) {
        probe=new PanelProbe;
        std::string error;
        if(!probe->init(error)) {
            delete probe;
            probe=nullptr;
            env->ThrowNew(env->FindClass("java/lang/AssertionError"),("Panel init failed "+error).c_str());
            return 0;
        }
    }
    probe->texture=GLuint(id);
    probe->width=width;
    probe->height=height;
    if(!probe->draw()){
        env->ThrowNew(env->FindClass("java/lang/AssertionError"),"Game target rejected");
        return 0;
    }
    // At 2 m and 90 degrees FOV, 62.5 mm eye separation shifts by 4 pixels.
    TightReadback pack;
    constexpr int w=224,h=120;
    std::vector<unsigned char> images[2];
    for(int eye=0;eye<2;eye++) {
        images[eye].resize(w*h*4);
        glBindFramebuffer(GL_READ_FRAMEBUFFER,probe->fb[eye]);
        glReadPixels(eye?14:18,68,w,h,GL_RGBA,GL_UNSIGNED_BYTE,images[eye].data());
    }
    int errors=0,edges=0;
    uint32_t sample=0;
    for(int i=0;i<w*h*4;i+=4) {
        bool different=false;
        for(int c=0;c<3;++c) {
            different|=std::abs(images[0][i+c]-images[1][i+c])>3;
            sample=sample*31+images[0][i+c];
        }
        errors+=different;
        if(i%(4*w)) edges+=std::abs(images[0][i]-images[0][i-4])>20;
    }
    printf("Live panel %dx%d, edges %d, stereo mismatches %d/%d\n",width,height,edges,errors,w*h);
    if(glGetError()!=GL_NO_ERROR || edges<200 || errors>w*h/100)
        env->ThrowNew(env->FindClass("java/lang/AssertionError"),"Empty or inconsistent live panel");
    return jint(sample);
}

#include "../stream.h"
namespace {
voxy::Stream stream;
struct LiveWorld {
    static constexpr int size=384;
    voxy::World world;
    voxy::Multiview target;
    GLuint color=0,atlas=0,read=0;
    ~LiveWorld(){
        glDeleteFramebuffers(1,&read);
        glDeleteTextures(1,&atlas);
        glDeleteTextures(1,&color);
    }
};
LiveWorld* live=nullptr;
}

extern "C" JNIEXPORT void JNICALL
Java_dev_voxyquest_tests_SectionProbe_offer(JNIEnv* env,jclass,jint x,jint y,jint z,jlong revision,jobject data,jobject cutout){
    stream.offer({x,y,z},revision,data?env->GetDirectBufferAddress(data):nullptr,
                 data?env->GetDirectBufferCapacity(data):0,
                 cutout?env->GetDirectBufferAddress(cutout):nullptr,
                 cutout?env->GetDirectBufferCapacity(cutout):0);
}

extern "C" JNIEXPORT void JNICALL
Java_dev_voxyquest_tests_SectionProbe_open(JNIEnv* env,jclass,jobject pixels,jint w,jint h){
    startContext();
    live=new LiveWorld;
    constexpr int size=LiveWorld::size;
    glGenFramebuffers(1,&live->read);
    glGenTextures(1,&live->color);
    glBindTexture(GL_TEXTURE_2D_ARRAY,live->color);
    glTexStorage3D(GL_TEXTURE_2D_ARRAY,1,GL_RGBA8,size,size,2);
    assert(live->target.attach(size,size,&live->color,1));
    glGenTextures(1,&live->atlas);
    glBindTexture(GL_TEXTURE_2D,live->atlas);
    assert(env->GetDirectBufferCapacity(pixels)==4LL*w*h);
    glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,w,h,0,GL_RGBA,GL_UNSIGNED_BYTE,env->GetDirectBufferAddress(pixels));
    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
    std::string error;
    assert(live->world.init(live->atlas,error));
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_voxyquest_tests_SectionProbe_sample(JNIEnv* env,jclass,jdouble x,jdouble y,jdouble z,jobject pair){
    constexpr int size=LiveWorld::size;
    auto& world=live->world;
    assert(stream.drain(world,{int(floor(x/16)),int(floor(y/16)),int(floor(z/16))})>=0);
    world.locate({float(x),float(y),float(z)});
    glBindFramebuffer(GL_FRAMEBUFFER,live->target.target(0));
    glViewport(0,0,size,size);
    glClearColor(.54f,.74f,.97f,0);
    glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
    XrView eyes[2]{};
    for(int i=0;i<2;i++){
        eyes[i].pose.position={i?-.032f:.032f,1.62f,0};
        eyes[i].pose.orientation={0,cosf(.15f),sinf(.15f),0};
        eyes[i].fov={-.78f,.78f,.78f,-.78f};
    }
    assert(voxy::World::draw(&world,eyes,0));
    if(pair){
        assert(env->GetDirectBufferCapacity(pair)==8*size*size);
        auto output=static_cast<unsigned char*>(env->GetDirectBufferAddress(pair));
        glBindFramebuffer(GL_FRAMEBUFFER,live->read);
        for(int i=0;i<2;i++){
            glFramebufferTextureLayer(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,live->color,0,i);
            glReadPixels(0,0,size,size,GL_RGBA,GL_UNSIGNED_BYTE,output+4*i*size*size);
        }
    }
    assert(glGetError()==GL_NO_ERROR);
    return stream.count();
}

extern "C" JNIEXPORT void JNICALL
Java_dev_voxyquest_tests_SectionProbe_close(JNIEnv*,jclass){
    if(!live) return;
    delete live;
    live=nullptr;
    stopContext();
}
