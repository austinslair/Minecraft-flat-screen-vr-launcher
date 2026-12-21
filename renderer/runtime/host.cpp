#ifndef VOXY_CLIENT_ONLY
#include "../bridge/mesh.h"
#include "../menu.h"
#endif
#include <string>
#include <utility>
#include <vector>
#include <jni.h>
#include <EGL/egl.h>
#include <dlfcn.h>
#include <unistd.h>
#include <thread>
#include <cstdio>
#include <cstdlib>

namespace {
using std::string;
// Survive an abrupt VM exit without calling ART from a HotSpot thread.
thread_local string stageFile;
void stage(const string& name) {
    if(stageFile.empty()) return;
    const string tmp=stageFile+".tmp";
    if(auto file=std::fopen(tmp.c_str(),"w")) {
        std::fprintf(file,"%s\n",name.c_str());
        if(std::fclose(file)==0) std::rename(tmp.c_str(),stageFile.c_str());
    }
}

#ifndef VOXY_CLIENT_ONLY
struct Context {
    EGLDisplay d=eglGetDisplay(EGL_DEFAULT_DISPLAY);
    EGLSurface surface=EGL_NO_SURFACE;
    EGLContext context=EGL_NO_CONTEXT;
    bool init() {
        if(!eglInitialize(d,nullptr,nullptr)) return false;
        EGLint config[]={EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,EGL_RENDERABLE_TYPE,EGL_OPENGL_ES3_BIT,
            EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_NONE};
        EGLConfig cfg;
        EGLint count;
        if(!eglChooseConfig(d,config,&cfg,1,&count) || !count) return false;
        EGLint dims[]={EGL_WIDTH,256,EGL_HEIGHT,256,EGL_NONE};
        EGLint version[]={EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE};
        surface=eglCreatePbufferSurface(d,cfg,dims);
        context=eglCreateContext(d,cfg,EGL_NO_CONTEXT,version);
        return surface && context && eglMakeCurrent(d,surface,surface,context);
    }
    ~Context() {
        if(context) {
            eglMakeCurrent(d,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);
            eglDestroyContext(d,context);
        }
        if(surface) eglDestroySurface(d,surface);
        if(d) eglTerminate(d);
    }
};

string render(const char* vs,const char* fs) {
    stage("EGL context creation");
    Context context;
    if(!context.init()) return "GLES 3 initialization failed";
    voxy::Mesh mesh;
    voxy::Menu menu;
    string error;
    stage("Client shader compilation");
    if(!mesh.init(vs,fs,error) || !menu.init(error)) return "Shader initialization failed "+error;
    struct Vertex { float x,y,z,u,v; uint32_t color; };
    static_assert(sizeof(Vertex)==24);
    Vertex quad[]={{-1,-1,0,0,0,~0u},{1,-1,0,1,0,~0u},{1,1,0,1,1,~0u},{-1,1,0,0,1,~0u}};
    unsigned char pixels[]={255,0,0,255,0,255,0,255};
    if(!mesh.upload(quad,sizeof(quad),pixels,2,1)) return "Quad upload failed";
    GLuint texture,fbo;
    glGenTextures(1,&texture);
    glBindTexture(GL_TEXTURE_2D,texture);
    glTexStorage2D(GL_TEXTURE_2D,1,GL_RGBA8,256,256);
    glGenFramebuffers(1,&fbo);
    glBindFramebuffer(GL_FRAMEBUFFER,fbo);
    glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,texture,0);
    glViewport(0,0,256,256);
    bool valid=glCheckFramebufferStatus(GL_FRAMEBUFFER)==GL_FRAMEBUFFER_COMPLETE;
    stage("Client draw");
    if(valid) mesh.draw(voxy::identity,voxy::identity);
    glBindFramebuffer(GL_FRAMEBUFFER,0);
    voxy::Menu::Frame frame{menu,texture,256,256};
    stage("Stereo panel draw");
    for(int eye=0;eye<2 && valid;eye++) {
        XrView view{};
        view.pose.orientation.w=1;
        view.pose.position.x=eye?.03125f:-.03125f;
        view.fov={-.78539816f,.78539816f,.78539816f,-.78539816f};
        glClear(GL_COLOR_BUFFER_BIT);
        valid=voxy::Menu::draw(&frame,eye,view,0);
        unsigned char color[4]{};
        glReadPixels(128,128,1,1,GL_RGBA,GL_UNSIGNED_BYTE,color);
        valid=valid && color[eye]>220 && color[1-eye]<35 && glGetError()==GL_NO_ERROR;
    }
    glDeleteFramebuffers(1,&fbo);
    glDeleteTextures(1,&texture);
    return valid?"":"GLES stereo color check failed";
}

void JNICALL draw(JNIEnv* env,jclass,jstring vertex,jstring fragment) {
    auto v=env->GetStringUTFChars(vertex,nullptr);
    if(!v) return;
    auto f=env->GetStringUTFChars(fragment,nullptr);
    string error;
    if(f) {
        error=render(v,f);
        if(error.empty()) stage("Minecraft registry initialization");
        env->ReleaseStringUTFChars(fragment,f);
    }
    env->ReleaseStringUTFChars(vertex,v);
    if(!error.empty()) env->ThrowNew(env->FindClass("java/lang/IllegalStateException"),error.c_str());
}

#endif
string launch(const string& root,const string& home,const string& natives={},std::vector<string> session={}) {
    stageFile=root+"/stage";
    // Dedicated process. Keep relative Log4j and game paths in private storage.
    if(chdir(root.c_str())!=0) return "Cannot enter private game directory";
    string lib=home+"/lib/";
    setenv("JAVA_HOME",home.c_str(),1);
    setenv("HOME",root.c_str(),1);
    setenv("TMPDIR",root.c_str(),1);
    auto open=[&](const char* name){
        stage(string("Loading ")+name);
        return dlopen((lib+name).c_str(),RTLD_NOW|RTLD_GLOBAL);
    };
#ifdef __ANDROID__
    if(!open("libjli.so")) return dlerror();
#endif
    void* jvm=open("server/libjvm.so");
    if(!jvm) return dlerror();
#ifdef __ANDROID__
    for(auto name:{"libverify.so","libjava.so","libjimage.so","libzip.so","libnet.so","libnio.so"})
        if(!open(name)) return dlerror();
#endif
    using Create=jint(JNICALL *)(JavaVM**,void**,void*);
    auto create=reinterpret_cast<Create>(dlsym(jvm,"JNI_CreateJavaVM"));
    if(!create) return dlerror();
    string options[]={"-Xms32m","-Xmx1024m","-XX:ActiveProcessorCount=4","-Duser.dir="+root,"-Xrs","-Djava.awt.headless=true",
        "-XX:ErrorFile="+root+"/hotspot.log",
        "-Djava.home="+home,"-Djava.io.tmpdir="+root,"-Duser.home="+root,
        "-Djava.class.path="+root+"/bootstrap.jar:"+root+"/client.jar"};
    const bool client=!natives.empty();
    if(client){
        options[0]="-Xms256m";
        options[1]="-Xmx1536m";
    }
    string platform[]={"--add-exports=java.base/jdk.internal.org.objectweb.asm=ALL-UNNAMED",
        "-javaagent:"+root+"/bootstrap.jar","-Djava.library.path="+natives,"-Dorg.lwjgl.librarypath="+natives,
        "-Dorg.lwjgl.system.allocator=system","-Djna.boot.library.path="+natives,"-Djna.nosys=true",
        // World transitions can request a full GC while an XR frame is open.
        // Let G1 perform that work concurrently. The pause target is advisory.
        "-XX:+UseG1GC","-XX:+ExplicitGCInvokesConcurrent","-XX:MaxGCPauseMillis=35"
#ifdef __aarch64__
        ,"-Dvoxy.quest=true"
#endif
    };
    std::vector<JavaVMOption> flags;
    for(auto& option:options) flags.push_back({option.data(),nullptr});
    if(client) for(auto& option:platform) flags.push_back({option.data(),nullptr});
    // Keep C1 and C2, but limit background compilation on the four-core
    // client while chunk builders and the integrated server are busy.
    string compilers="-XX:CICompilerCount=2";
    if(client) flags.push_back({compilers.data(),nullptr});
    JavaVMInitArgs args{JNI_VERSION_1_6,jint(flags.size()),flags.data(),JNI_FALSE};
    JavaVM* vm=nullptr;
    JNIEnv* env=nullptr;
    stage("OpenJDK startup");
    int status=create(&vm,reinterpret_cast<void**>(&env),&args);
    if(status!=JNI_OK) return "Java VM startup failed "+std::to_string(status);
    string result="OpenJDK could not run Bootstrap";
    stage("Java bootstrap lookup");
    auto cls=env->FindClass(client?"dev/voxyquest/runtime/ClientEntry":"dev/voxyquest/runtime/Bootstrap");
    bool ready=cls && client;
#ifndef VOXY_CLIENT_ONLY
    JNINativeMethod method{const_cast<char*>("draw"),const_cast<char*>("(Ljava/lang/String;Ljava/lang/String;)V"),reinterpret_cast<void*>(draw)};
    if(cls && !client) ready=!env->RegisterNatives(cls,&method,1);
#endif
    if(ready) {
        jobjectArray fields=nullptr;
        if(!session.empty()){
            if(!client || session.size()!=6) return "Invalid instance request";
            auto type=env->FindClass("java/lang/String");
            if(!type || !(fields=env->NewObjectArray(6,type,nullptr))) return "Cannot prepare instance";
            for(int i=0;i<6;i++){
                auto item=env->NewStringUTF(session[i].c_str());
                if(!item) return "Cannot prepare instance field";
                env->SetObjectArrayElement(fields,i,item);
                env->DeleteLocalRef(item);
                session[i].clear();
                if(env->ExceptionCheck()) return "Invalid instance field";
            }
        }
        auto run=env->GetStaticMethodID(cls,"run",client?"([Ljava/lang/String;)Ljava/lang/String;":"()Ljava/lang/String;");
        stage("Minecraft startup");
        auto text=run?static_cast<jstring>(client?env->CallStaticObjectMethod(cls,run,fields):env->CallStaticObjectMethod(cls,run)):nullptr;
        if(text && !env->ExceptionCheck()) {
            if(auto value=env->GetStringUTFChars(text,nullptr)) {
                result=value;
                env->ReleaseStringUTFChars(text,value);
            }
        }
    }
    if(env->ExceptionCheck()) env->ExceptionDescribe();
    stage("OpenJDK shutdown");
    vm->DestroyJavaVM();
    return result;
}
}

#ifdef __ANDROID__
extern "C" JNIEXPORT jstring JNICALL
Java_dev_voxyquest_runtime_RuntimeService_startVM(JNIEnv* art,jclass,jstring path,jstring nativePath,jobjectArray fields) {
    auto chars=art->GetStringUTFChars(path,nullptr);
    if(!chars) return nullptr;
    string root(chars),result;
    art->ReleaseStringUTFChars(path,chars);
    string natives;
    if(nativePath){
        auto dir=art->GetStringUTFChars(nativePath,nullptr);
        if(!dir) return nullptr;
        natives=dir;
        art->ReleaseStringUTFChars(nativePath,dir);
    }
    // Never pass ART's JNIEnv or references to HotSpot.
    std::vector<string> session;
    if(fields){
        if(art->GetArrayLength(fields)!=6) return art->NewStringUTF("Invalid instance request");
        for(int i=0;i<6;i++){
            auto item=static_cast<jstring>(art->GetObjectArrayElement(fields,i));
            if(!item) return art->NewStringUTF("Incomplete instance request");
            auto value=art->GetStringUTFChars(item,nullptr);
            if(!value) return nullptr;
            session.emplace_back(value);
            art->ReleaseStringUTFChars(item,value);
            art->DeleteLocalRef(item);
        }
    }
    std::thread worker([&]{result=launch(root,root+"/jre",natives,std::move(session));});
    worker.join();
    return art->NewStringUTF(result.c_str());
}
#else
int main(int argc,char** argv) {
    if(argc!=3) return 2;
    string result;
    std::thread worker([&]{result=launch(argv[1],argv[2]);});
    worker.join();
    puts(result.c_str());
    return result.rfind("PASS ",0)==0?0:1;
}
#endif
