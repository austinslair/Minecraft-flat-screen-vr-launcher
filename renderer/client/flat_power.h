#pragma once
// Included once by gpu.cpp. A game in a window gets a 72 Hz display and slow clocks unless it
// asks. VR asks through OpenXR, a window through Android. Every request is optional.
#include <cstdint>
#include <cstdio>
#include <chrono>
#include <dlfcn.h>
#include <unistd.h>
#include <android/log.h>
namespace {
class FlatPower {
    using Clock=std::chrono::steady_clock;
    static constexpr int64_t TARGET=8333333; // One frame at 120 Hz.
    void* library=nullptr;
    void* session=nullptr;
    int32_t (*setRate)(ANativeWindow*,float,int8_t)=nullptr;
    int (*report)(void*,int64_t)=nullptr;
    ANativeWindow* asked=nullptr;
    bool ready=false,running=false,fresh=true;
    Clock::time_point resumed,shown;
    // For the exported log.
    double work=0,worst=0,span=0;
    int frames=0;
    void open(){
        ready=true;
        library=dlopen("libandroid.so",RTLD_NOW);
        if(!library) return;
        setRate=reinterpret_cast<decltype(setRate)>(dlsym(library,"ANativeWindow_setFrameRate"));
        // Tells the scheduler how long a frame may take and how long it took.
        auto manager=reinterpret_cast<void*(*)()>(dlsym(library,"APerformanceHint_getManager"));
        auto create=reinterpret_cast<void*(*)(void*,const int32_t*,size_t,int64_t)>(dlsym(library,"APerformanceHint_createSession"));
        report=reinterpret_cast<decltype(report)>(dlsym(library,"APerformanceHint_reportActualWorkDuration"));
        const int32_t self=int32_t(gettid());
        if(manager && create && report) if(void* service=manager()) session=create(service,&self,1,TARGET);
    }
    void note(const char* text){
        __android_log_print(ANDROID_LOG_INFO,"VoxyWindow","%s",text);
        if(auto file=std::fopen("window.log",fresh?"w":"a")){
            fresh=false;
            std::fprintf(file,"%s\n",text);
            std::fclose(file);
        }
    }
public:
    /** Right before a frame goes to the window. */
    void finish(ANativeWindow* window,int width,int height){
        if(!ready) open();
        char line[160];
        if(window!=asked){
            asked=window;
            int rate=setRate?setRate(window,120.f,0):-1;
            std::snprintf(line,sizeof(line),"120 Hz request %d, speed hints %s",rate,session?"on":"not available");
            note(line);
        }
        if(!running) return;
        auto now=Clock::now();
        int64_t took=std::chrono::duration_cast<std::chrono::nanoseconds>(now-resumed).count();
        if(session && took>0) report(session,took);
        work+=took/1e6;
        double whole=std::chrono::duration<double,std::milli>(now-shown).count();
        shown=now;
        span+=whole;
        worst=std::max(worst,whole);
        if(++frames && span>=10000){
            std::snprintf(line,sizeof(line),"%.1f frames/s, %dx%d, work %.1f ms, slowest %.1f ms",frames*1000/span,width,height,work/frames,worst);
            note(line);
            work=worst=span=0;frames=0;
        }
    }
    /** Right after it. What follows until finish is the work of the next frame. */
    void begin(){
        resumed=Clock::now();
        if(!running) shown=resumed;
        running=true;
    }
    /** The window is hidden or VR draws. That time is no frame. */
    void pause(){running=false;}
};
}
