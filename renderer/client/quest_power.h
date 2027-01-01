#pragma once
// Included once by quest_xr.h. Measures what a frame costs and asks the headset for no
// more than the game needs. A cooler headset keeps its clock speeds for longer.
#include <atomic>
#include <chrono>
#include <memory>
#include <thread>
#include <dlfcn.h>
namespace {
// Fixed foveated rendering. The lenses blur the edge of the view, so it gets fewer
// pixels. Both eyes draw into one texture, so the sharp area covers both eye centres.
class Foveation {
    using Parameters=void(*)(GLuint,GLuint,GLuint,GLfloat,GLfloat,GLfloat,GLfloat,GLfloat);
    Parameters set=nullptr;
    // The world's picture trades places with the finished eyes, so there are three.
    struct Target {GLuint texture=0;int level=-1;float centers[4]{};};
    Target targets[4];
    unsigned next=0,frames=0;
    int applied=-1;
public:
    void load(){
        if(hasExtension("GL_QCOM_texture_foveated"))
            set=reinterpret_cast<Parameters>(eglGetProcAddress("glTextureFoveationParametersQCOM"));
    }
    bool available() const {return set!=nullptr;}
    int level() const {return applied<0?0:applied;}
    void apply(GLuint target,const XrView (&views)[2],int level){
        if(!set || !target) return;
        float middle[4];
        for(int i=0;i<2;i++){
            auto& fov=views[i].fov;
            float l=std::tan(fov.angleLeft),r=std::tan(fov.angleRight),d=std::tan(fov.angleDown),u=std::tan(fov.angleUp);
            if(!(r>l) || !(u>d)) return;
            middle[i*2]=-(r+l)/(r-l);middle[i*2+1]=-(u+d)/(u-d);
        }
        // A new texture can get the number of an old one, so set it again now and then.
        if(++frames%1024==0) for(auto& t:targets) t={};
        Target* found=nullptr;
        for(auto& t:targets) if(t.texture==target) found=&t;
        bool same=found && found->level==level;
        for(int i=0;i<4;i++) same=same && std::abs(middle[i]-found->centers[i])<.02f;
        if(same) return;
        constexpr GLenum FEATURES=0x8BFB,DENSITY=0x8BFC,QUERY=0x8BFD;
        constexpr GLint SCALED_BINS=3;
        // Full detail while gain*distance is below 1.4, about half of it at 1.7.
        constexpr GLfloat gains[]={0,1.7f,2.1f,2.6f},least[]={1,.5f,.25f,.25f};
        GLint old=0,can=0;
        Context::drain();
        glGetIntegerv(GL_TEXTURE_BINDING_2D,&old);
        glBindTexture(GL_TEXTURE_2D,target);
        glGetTexParameteriv(GL_TEXTURE_2D,QUERY,&can);
        bool ok=(can&SCALED_BINS)==SCALED_BINS;
        if(ok){
            if(!found) glTexParameteri(GL_TEXTURE_2D,FEATURES,SCALED_BINS);
            glTexParameterf(GL_TEXTURE_2D,DENSITY,least[level]);
            for(int i=0;i<2;i++) set(target,0,i,middle[i*2],middle[i*2+1],gains[level],gains[level],level?1.f:0.f);
        }
        glBindTexture(GL_TEXTURE_2D,GLuint(old));
        GLenum code=glGetError();
        Context::drain();
        if(!ok || code!=GL_NO_ERROR){
            INFO("Foveation not used, supported %d, error 0x%x",can,code);
            set=nullptr;
            return;
        }
        if(applied!=level) INFO("Foveation level %d",level);
        applied=level;
        if(!found) found=&targets[next++%4];
        found->texture=target;found->level=level;
        std::copy(middle,middle+4,found->centers);
    }
};

// Times one frame in eight on the GPU.
class GpuTimer {
    static constexpr GLenum ELAPSED=0x88BF,DISJOINT=0x8FBB;
    GLuint query=0;
    enum {OFF,IDLE,OPEN,WAITING} state=OFF;
    unsigned frames=0;
public:
    double total=0;
    unsigned samples=0;
    void load(){
        if(!hasExtension("GL_EXT_disjoint_timer_query")) return;
        glGenQueries(1,&query);
        if(query) state=IDLE;
    }
    void begin(){
        if(state==WAITING){
            GLuint ready=0,time=0;
            glGetQueryObjectuiv(query,GL_QUERY_RESULT_AVAILABLE,&ready);
            if(!ready) return;
            glGetQueryObjectuiv(query,GL_QUERY_RESULT,&time);
            GLint disjoint=0;
            glGetIntegerv(DISJOINT,&disjoint);
            if(!disjoint && time<1000000000u){total+=time/1e6;samples++;}
            state=IDLE;
        }
        if(state==IDLE && frames++%8==0){glBeginQuery(ELAPSED,query);state=OPEN;}
    }
    void end(){
        if(state==OPEN){glEndQuery(ELAPSED);state=WAITING;}
    }
    void close(){
        if(query) glDeleteQueries(1,&query);
        query=0;state=OFF;
    }
};

// Asking Android for the temperature is a call to another process, so not on the render thread.
class Heat {
    struct Shared {std::atomic_bool stop{false};std::atomic_int status{-1};std::atomic<float> headroom{-1};};
    std::shared_ptr<Shared> shared;
public:
    void start(){
        shared=std::make_shared<Shared>();
        std::thread([s=shared]{
            // Present since Android 11. The game still starts on older systems.
            auto library=dlopen("libandroid.so",RTLD_NOW);
            if(!library) return;
            auto open=reinterpret_cast<void*(*)()>(dlsym(library,"AThermal_acquireManager"));
            auto close=reinterpret_cast<void(*)(void*)>(dlsym(library,"AThermal_releaseManager"));
            auto status=reinterpret_cast<int(*)(void*)>(dlsym(library,"AThermal_getCurrentThermalStatus"));
            auto headroom=reinterpret_cast<float(*)(void*,int)>(dlsym(library,"AThermal_getThermalHeadroom"));
            if(!open || !close || !status) return;
            auto manager=open();
            if(!manager) return;
            for(int i=0;!s->stop;i++){
                if(i%20==0){
                    s->status=status(manager);
                    if(headroom) s->headroom=headroom(manager,10);
                }
                std::this_thread::sleep_for(std::chrono::milliseconds(500));
            }
            close(manager);
        }).detach();
    }
    void stop(){if(shared) shared->stop=true;}
    int status() const {return shared?shared->status.load():-1;}
    float headroom() const {return shared?shared->headroom.load():-1;}
    ~Heat(){stop();}
};

// Decides every two seconds. Going up is quick. Going down needs a long quiet time, and
// each time that turns out to be wrong the wait doubles.
class Governor {
    struct Domain {
        bool high=true;
        int quiet=0,patience=8;
        // Returns whether the level changed.
        bool step(double load,bool late){
            if(!high && (load>.8 || late)){
                high=true;quiet=0;patience=std::min(patience*2,120);
                return true;
            }
            quiet=load>0 && load<.5 && !late?quiet+1:0;
            if(high && quiet>=patience){high=false;quiet=0;return true;}
            return false;
        }
    };
    int calm=0;
public:
    // Above its lasting level the processor runs up to a quarter faster, and warms the headset. So
    // only while frames come late because of it, and only as long as there is a good distance to
    // the heat at which Android slows everything down (headroom 1).
    struct Push {
        bool on=false;
        int late=0,quiet=0;
        // Returns whether it changed.
        bool step(double load,bool missed,int status,float headroom){
            bool cool=status==0 && headroom>=0;
            bool needed=missed && load>.8;
            late=needed?late+1:0;
            quiet=!missed && load<.6?quiet+1:0; // Enough room to do without.
            bool want=on?cool && headroom<.78f && quiet<10:cool && headroom<.68f && late>=2;
            if(want==on) return false;
            on=want;late=quiet=0;
            return true;
        }
    } push;
    Domain cpu,gpu;
    int foveation=1;
    void reset(){push={};cpu={};gpu={};calm=0;foveation=1;}
    void foveate(double load,bool hot){
        // Only heat may blur the edges further. A busy GPU keeps the picture as sharp as it is.
        if(hot && foveation<3){foveation++;calm=0;}
        else if(load>0 && load<.55 && !hot && foveation>1){if(++calm>=10){foveation--;calm=0;}}
        else calm=0;
    }
};
}
