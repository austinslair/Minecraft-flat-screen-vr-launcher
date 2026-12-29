#pragma once
// Included once by gpu.cpp for the benchmark, in place of a headset. Frames start on a 120 Hz
// beat, as xrWaitFrame does it: one that takes too long misses the next beat. What each one
// cost goes to frames.csv: start, time and CPU time of the render thread, all in nanoseconds.
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <ctime>
#include <vector>
namespace {
EyeCopy benchCopy;
const bool benchWindow=(output=reinterpret_cast<ANativeWindow*>(1),true); // Only tells that there is one.
GLuint benchImages[2]{},benchTargets[2]{};
FILE* benchLog=nullptr;
int64_t benchClock(clockid_t which){
    timespec t{};
    clock_gettime(which,&t);
    return int64_t(t.tv_sec)*1000000000+t.tv_nsec;
}
int benchSize(){static int size=std::getenv("BENCH_EYE")?std::atoi(std::getenv("BENCH_EYE")):640;return size;}
const bool benchFlat=std::getenv("BENCH_FLAT")!=nullptr; // The game in a window, without VR.
void benchPicture(GLuint from=0,int width=0,int height=0){
    FILE* ask=std::fopen("picture","r"); // Holds the name to save to.
    if(!ask) return;
    char name[200]{};
    bool ok=std::fscanf(ask,"%199s",name)==1;
    std::fclose(ask);
    std::remove("picture");
    FILE* out=ok?std::fopen(name,"wb"):nullptr;
    if(!out) return;
    if(!from){from=benchTargets[0];width=height=benchSize();}
    std::vector<unsigned char> rgba(size_t(width)*height*4);
    glBindFramebuffer(GL_READ_FRAMEBUFFER,from);
    glPixelStorei(GL_PACK_ALIGNMENT,4);
    glReadPixels(0,0,width,height,GL_RGBA,GL_UNSIGNED_BYTE,rgba.data());
    std::fprintf(out,"P6 %d %d 255\n",width,height);
    for(int y=height-1;y>=0;y--) for(int x=0;x<width;x++) std::fwrite(&rgba[(size_t(y)*width+x)*4],1,3,out);
    std::fclose(out);
}
}
extern "C" {
void traceFrame() __attribute__((weak)); // From a library that counts calls, if one is loaded first.
JNIEXPORT void JNICALL GPU(worldBoost)(JNIEnv*,jclass,jboolean){}
JNIEXPORT void JNICALL GPU(exitVr)(JNIEnv*,jclass){}
static int64_t benchStart=0,benchCpu=0;
static bool benchPending=false;
static jclass benchLoop=nullptr;
static void benchRow(){
    if(!benchLog) benchLog=std::fopen("frames.csv","w");
    if(benchLog) std::fprintf(benchLog,"%lld,%lld,%lld,%llu,%llu\n",(long long)benchStart,(long long)(benchClock(CLOCK_MONOTONIC)-benchStart),(long long)(benchClock(CLOCK_THREAD_CPUTIME_ID)-benchCpu),
        (unsigned long long)current->terrain.calls,(unsigned long long)current->terrain.triangles[0]);
    current->terrain.calls=current->terrain.triangles[0]=0;
}
// Waits for the next beat of a display at 120 Hz.
static void benchBeat(){
    constexpr int64_t beat=8333333;
    static int64_t next=0;
    static const bool paced=!std::getenv("BENCH_UNPACED");
    if(!paced) return;
    int64_t now=benchClock(CLOCK_MONOTONIC);
    if(!next) next=now;
    else if(next<now) next+=(now-next+beat-1)/beat*beat;
    if(next>now){
        timespec until{time_t(next/1000000000),long(next%1000000000)};
        clock_nanosleep(CLOCK_MONOTONIC,TIMER_ABSTIME,&until,nullptr);
    }
    next+=beat;
}
static void benchFinish(JNIEnv* env,jlongArray ids){
    benchPending=false;
    const int size=benchSize();
    if(env->ExceptionCheck() || !ids) return;
    jlong textures[2]{};
    env->GetLongArrayRegion(ids,0,2,textures);
    env->DeleteLocalRef(ids);
    for(int i=0;i<2;i++){
        glBindFramebuffer(GL_FRAMEBUFFER,benchTargets[i]);
        benchCopy.draw(GLuint(textures[i]>>32),size,size);
    }
    glFlush();
    benchPicture();
    current->state={};
    current->endFrame();
    if(traceFrame) traceFrame();
    benchRow();
}
static bool benchFrame(JNIEnv* env){
    if(!current) return false;
    if(const char* noop=benchSkip?nullptr:std::getenv("BENCH_NOOP");noop && *noop){
        benchSkip=true;
        current->caps.drawBase=[](GLenum,GLsizei,GLenum,const void*,GLint){};
        current->caps.multiIndirect=[](GLenum,GLenum,const void*,GLsizei,GLsizei){};
    }
    simulating=true;
    if(benchFlat) return false;
    static int64_t number=0;
    benchBeat();
    if(!benchCopy.colorProgram && !benchCopy.init(env,false,true)) return false;
    const int size=benchSize();
    if(!benchImages[0]) for(int i=0;i<2;i++){
        glGenTextures(1,&benchImages[i]);
        glBindTexture(GL_TEXTURE_2D,benchImages[i]);
        glTexStorage2D(GL_TEXTURE_2D,1,GL_RGBA8,size,size);
        glGenFramebuffers(1,&benchTargets[i]);
        glBindFramebuffer(GL_FRAMEBUFFER,benchTargets[i]);
        glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,benchImages[i],0);
    }
    current->state={};
    benchStart=benchClock(CLOCK_MONOTONIC);benchCpu=benchClock(CLOCK_THREAD_CPUTIME_ID);
    // A head is never quite still. When asked to, it also looks around.
    // It faces east, where the player goes and builds.
    static float turned=-90;
    if(FILE* file=std::fopen("turning","r")){std::fclose(file);turned+=.5f;}else turned=-90;
    // To compare two pictures: the head holds still, and a file turns the grouping of draws off.
    static const bool compare=std::getenv("BENCH_COMPARE")!=nullptr;
    if(compare){
        FILE* single=std::fopen("single","r");
        current->packs.on=!single;
        if(single) std::fclose(single);
    }
    const double t=compare?0:number++/120.;
    constexpr float rad=3.14159265f/360; // Half angles in degrees.
    const float pitch=float(-8+2*std::sin(t*.9)),yaw=float(turned+1.5*std::sin(t*.7)),lift=float(.004*std::sin(t*1.3));
    const float cp=std::cos(pitch*rad),sp=std::sin(pitch*rad),cy=std::cos(yaw*rad),sy=std::sin(yaw*rad);
    const float q[]={cy*sp,sy*cp,-sy*sp,cy*cp};
    float data[61]{};
    auto pose=[&](float* out,float side,float y,float z,const float* turn){
        out[0]=side*std::cos(2*yaw*rad);out[1]=y;out[2]=z-side*std::sin(2*yaw*rad);
        for(int i=0;i<4;i++) out[3+i]=turn[i];
    };
    pose(data,0,1.62f+lift,0,q);
    for(int i=0;i<2;i++){
        float* eye=data+7+i*11;
        pose(eye,i?.032f:-.032f,1.62f+lift,0,q);
        eye[7]=i?-.7f:-.8f;eye[8]=i?.8f:.7f;eye[9]=-.85f;eye[10]=.75f;
    }
    // A file with "slot value" pairs holds buttons down. Slots 16 and 17 turn the hands left and up, in degrees.
    float input[18]={1};
    if(FILE* file=std::fopen("hands","r")){
        int slot;float value;
        while(std::fscanf(file,"%d %f",&slot,&value)==2) if(slot>0 && slot<18) input[slot]=value;
        std::fclose(file);
    }
    const float hy=(2*yaw*rad+input[16]*2*rad)/2,hp=input[17]*rad;
    const float level[]={std::cos(hy)*std::sin(hp),std::sin(hy)*std::cos(hp),-std::sin(hy)*std::sin(hp),std::cos(hy)*std::cos(hp)},handle[]={cy*.3827f,sy*.9239f,-sy*.3827f,cy*.9239f};
    for(int i=0;i<4;i++){
        data[29+i*8]=1;
        pose(data+30+i*8,i%2?-.2f:.2f,1.25f,0,i<2?level:handle);
        data[30+i*8]-=.35f*std::sin(2*yaw*rad);
        data[32+i*8]-=.35f*std::cos(2*yaw*rad);
    }
    benchPending=true;
    static jmethodID draw=nullptr;
    if(!draw){
        auto found=env->FindClass("dev/voxyquest/runtime/QuestLoop");
        if(!found) return false;
        benchLoop=static_cast<jclass>(env->NewGlobalRef(found));
        draw=env->GetStaticMethodID(benchLoop,"render","(II[F[F)[J");
        if(!draw) return false;
    }
    auto values=env->NewFloatArray(61),controls=env->NewFloatArray(16);
    env->SetFloatArrayRegion(values,0,61,data);
    env->SetFloatArrayRegion(controls,0,16,input);
    auto ids=static_cast<jlongArray>(env->CallStaticObjectMethod(benchLoop,draw,size,size,values,controls));
    env->DeleteLocalRef(values);env->DeleteLocalRef(controls);
    if(benchPending) benchFinish(env,ids);
    return true;
}
// As on the headset: while a world loads, the first nested tick ends the frame that was begun,
// and each later one has a frame of its own.
JNIEXPORT jboolean JNICALL GPU(xrFrame)(JNIEnv* env,jclass){return benchFrame(env);}
JNIEXPORT jboolean JNICALL GPU(loadingFrame)(JNIEnv* env,jclass loop){
    if(!benchPending) return benchFrame(env);
    static jmethodID pair=env->GetStaticMethodID(benchLoop,"loadingPair","()[J");
    auto ids=static_cast<jlongArray>(env->CallStaticObjectMethod(benchLoop,pair));
    benchFinish(env,ids);
    return true;
}
}
namespace {
extern "C" void Java_dev_voxyquest_runtime_RuntimeService_enqueuePointer(JNIEnv*,jclass,jint,jint,jint);
bool benchWindowFrame(GLuint texture,int width,int height){
    if(!benchFlat || !simulating) return false;
    if(!std::getenv("BENCH_SHARED")) flatPower.window(); // Otherwise all threads share all cores.
    if(benchStart){glFlush();benchRow();}
    // Lines of three numbers: what ClientActivity sends for the mouse and the keyboard.
    if(FILE* file=std::fopen("events","r")){
        int action,x,y;
        while(std::fscanf(file,"%d %d %d",&action,&x,&y)==3) Java_dev_voxyquest_runtime_RuntimeService_enqueuePointer(nullptr,nullptr,action,x,y);
        std::fclose(file);
        std::remove("events");
    }
    if(FILE* ask=std::fopen("picture","r")){
        std::fclose(ask);
        GLuint from=0;
        glGenFramebuffers(1,&from);
        glBindFramebuffer(GL_READ_FRAMEBUFFER,from);
        glFramebufferTexture2D(GL_READ_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,texture,0);
        benchPicture(from,width,height);
        glDeleteFramebuffers(1,&from);
    }
    current->state={};
    current->endFrame();
    benchBeat();
    benchStart=benchClock(CLOCK_MONOTONIC);benchCpu=benchClock(CLOCK_THREAD_CPUTIME_ID);
    return true;
}
}
