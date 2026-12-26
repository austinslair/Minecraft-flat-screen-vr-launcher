#pragma once
// Included once by gpu.cpp. A game in a window gets a 72 Hz display and slow clocks unless it
// asks. VR asks through OpenXR, a window through Android. Every request is optional.
#include <cstdint>
#include <cstdio>
#include <algorithm>
#include <chrono>
#include <cstring>
#include <cstdlib>
#include <ctime>
#include <string>
#include <vector>
#include <dirent.h>
#include <sched.h>
#include <sys/resource.h>
#include <dlfcn.h>
#include <unistd.h>
#include <fcntl.h>
#include <android/log.h>
#include "cores.h"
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
    Clock::time_point resumed,shown,resumedAt;
    // For the exported log.
    double worst=0,span=0,cpu=0,idle=0,outside=0,waited=0;
    int frames=0;
    std::string scene;
    Cores cores;
    Clock::time_point entered;
    static double spent(){
        timespec t{};
        clock_gettime(CLOCK_THREAD_CPUTIME_ID,&t);
        return t.tv_sec*1e3+t.tv_nsec/1e6;
    }
    double started=0;
    bool busy=true;
    double given=0;
    double sinceWait=0,sinceSpan=0;
    int sinceFrames=0;
    static double ms(Clock::duration d){return std::chrono::duration<double,std::milli>(d).count();}
    // This thread, and those that compile the game's code. A new screen runs slowly until they are done.
    static std::vector<int32_t> threads(){
        std::vector<int32_t> ids{int32_t(gettid())};
        DIR* dir=opendir("/proc/self/task");
        if(!dir) return ids;
        while(auto* entry=readdir(dir)){
            char path[64],name[32]{};
            std::snprintf(path,sizeof(path),"/proc/self/task/%d/comm",std::atoi(entry->d_name));
            auto file=std::fopen(path,"r");
            if(!file) continue;
            if(std::fgets(name,sizeof(name),file) && (!std::strncmp(name,"C1 Comp",7) || !std::strncmp(name,"C2 Comp",7))) ids.push_back(std::atoi(entry->d_name));
            std::fclose(file);
        }
        closedir(dir);
        return ids;
    }
    // VR gets the headset's own priority for this thread, a window does not. Without any, it waited
    // for a free core for longer than it worked. By its number, for its name may not have arrived.
    static void first(){setpriority(PRIO_PROCESS,gettid(),-10);}
    // How long this thread was ready to go on while others had the cores, in ms, and how often it
    // waited for memory that had been put away.
    double queued=0;
    long fetched=0;
    int stat=-1;
    double queue(){
        if(stat<0){
            char path[64];
            std::snprintf(path,sizeof(path),"/proc/self/task/%d/schedstat",gettid());
            stat=::open(path,O_RDONLY|O_CLOEXEC);
            if(stat<0) return 0;
        }
        char text[96]{};
        double run=0,wait=0;
        if(pread(stat,text,sizeof(text)-1,0)<=0 || std::sscanf(text,"%lf %lf",&run,&wait)!=2) return 0;
        return wait/1e6;
    }
    // On which cores that was: the wait of each frame counts for the core it ended on.
    double lastWait=0,coreWait[16]{};
    int coreFrames[16]{};
    std::string places(){
        std::string text;
        for(int i=0;i<16;i++) if(coreFrames[i]*20>=frames){
            char part[48];
            std::snprintf(part,sizeof(part),"%score %d %.1f ms in %d%% of the frames",text.empty()?"":", ",i,coreWait[i]/coreFrames[i],coreFrames[i]*100/std::max(1,frames));
            text+=part;
        }
        std::fill(coreWait,coreWait+16,0);std::fill(coreFrames,coreFrames+16,0);
        return text;
    }
    static long faults(){rusage use{};getrusage(RUSAGE_THREAD,&use);return use.ru_majflt;}
    static long clock(int core){
        char path[96];
        long khz=0;
        std::snprintf(path,sizeof(path),"/sys/devices/system/cpu/cpu%d/cpufreq/scaling_cur_freq",core);
        if(auto file=std::fopen(path,"r")){
            if(std::fscanf(file,"%ld",&khz)!=1) khz=0;
            std::fclose(file);
        }
        return khz/1000;
    }
    void open(){
        ready=true;
        first();
        queued=queue();fetched=faults();
        library=dlopen("libandroid.so",RTLD_NOW);
        if(!library) return;
        setRate=reinterpret_cast<decltype(setRate)>(dlsym(library,"ANativeWindow_setFrameRate"));
        // Tells the scheduler how long a frame may take and how long it took.
        auto manager=reinterpret_cast<void*(*)()>(dlsym(library,"APerformanceHint_getManager"));
        auto create=reinterpret_cast<void*(*)(void*,const int32_t*,size_t,int64_t)>(dlsym(library,"APerformanceHint_createSession"));
        report=reinterpret_cast<decltype(report)>(dlsym(library,"APerformanceHint_reportActualWorkDuration"));
        if(manager && create && report) if(void* service=manager()){
            auto ids=threads();
            session=create(service,ids.data(),ids.size(),TARGET);
            if(!session) session=create(service,ids.data(),1,TARGET);
        }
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
    /** Minecraft held the frame back itself, for its frame limit. */
    void rest(double time){waited+=time;}
    void show(std::string name){
        scene=std::move(name);
        // A loading screen is over sooner with every core.
        busy=scene.find("oading")!=std::string::npos || scene.find("Progress")!=std::string::npos || scene.find("Connect")!=std::string::npos;
        if(running) cores.keep(!busy);
    }
    /** The benchmark has a window of its own. */
    void window(){running=true;}
    /** The frame is drawn. What follows until begin is the window's share. */
    void enter(){entered=Clock::now();}
    /** Right before a frame goes to the window. */
    void finish(ANativeWindow* window,int width,int height,bool synced=true){
        if(!ready) open();
        char line[520];
        if(window!=asked){
            asked=window;
            int rate=setRate?setRate(window,120.f,0):-1;
            std::snprintf(line,sizeof(line),"120 Hz request %d, speed hints %s",rate,session?"on":"not available");
            note(line);
        }
        auto now=Clock::now();
        resumedAt=now;
        if(!running) return;
        int64_t took=std::chrono::duration_cast<std::chrono::nanoseconds>(now-resumed).count();
        const double held=std::min(waited,took/1e6);
        waited=0;
        if(int64_t busy=took-int64_t(held*1e6);session && busy>0) report(session,busy);
        idle+=held;
        cpu+=spent()-started;
        outside+=ms(now-entered);
        double whole=std::chrono::duration<double,std::milli>(now-shown).count();
        shown=now;
        span+=whole;
        worst=std::max(worst,whole);
        sinceFrames++;
        {
            const double all=queue();
            const int at=sched_getcpu()&15;
            if(lastWait>0){coreWait[at]+=all-lastWait;coreFrames[at]++;}
            lastWait=all;
        }
        if((sinceSpan+=whole)>=500){
            const double waits=queue();
            if(sinceWait>0) cores.judge(waits-sinceWait,sinceFrames);
            sinceWait=waits;sinceSpan=0;sinceFrames=0;
            if(!cores.said.empty()){note(cores.said.c_str());cores.said.clear();}
        }
        if(++frames && span>=10000){
            int core=sched_getcpu();
            first(); // Coming back from VR may have changed it.
            cpu_set_t allowed;
            CPU_ZERO(&allowed);
            const int count=cores.total()?cores.total():sched_getaffinity(0,sizeof(allowed),&allowed)?0:CPU_COUNT(&allowed);
            const double waits=queue();
            const long gets=faults();
            std::snprintf(line,sizeof(line),"%.1f frames/s, %dx%d, frame %.1f ms: CPU %.1f, frame limit %.1f, window %.1f (handing over %.1f, VSync %s), waiting for a core %.1f (%d kept free%s). Slowest %.1f ms, core %d of %d at %ld MHz, priority %d, %ld fetches of memory, %s",
                frames*1000/span,width,height,span/frames,cpu/frames,idle/frames,outside/frames,given/frames,synced?"on":"off",(waits-queued)/frames,cores.spared(),cores.alone()?", staying there":"",worst,core,count,clock(core),
                getpriority(PRIO_PROCESS,gettid()),gets-fetched,scene.c_str());
            queued=waits;fetched=gets;
            if(auto text=cores.busiest();!text.empty()) note(("Busiest threads, ms per second: "+text).c_str());
            note(line);
            note(("Waiting by core: "+places()).c_str());
            worst=span=cpu=idle=outside=given=0;frames=0;
        }
    }
    /** Right after it. What follows until finish is the work of the next frame. */
    void begin(){
        auto now=Clock::now();
        if(running){outside+=ms(now-resumedAt);given+=ms(now-resumedAt);}
        resumed=now;
        started=spent();
        if(!running) shown=resumed;
        running=true;
    }
    /** The window is hidden or VR draws. That time is no frame. */
    void pause(){running=false;cores.keep(false);}
};
}
