#pragma once
// A priority alone was not enough on a headset: in the first minute of a world the game's thread
// still waited for a core half of the time. While somebody plays in a window, all other threads
// of the game leave the two fastest cores alone. VR has priorities of its own.
//
// Only Java's compiler may use the second one. On four cores with everything else it got a quarter
// of the time it wanted, and the game ran in slow code for minutes.
//
// The headset still moved the game's thread to the crowded cores now and then. Whether it should
// stay on the two depends on what the system itself does there, which nobody can see from here. So
// try both for a while, and take the one with less waiting.
#include <atomic>
#include <algorithm>
#include <chrono>
#include <cstdio>
#include <mutex>
#include <string>
#include <thread>
#include <utility>
#include <vector>
#include <sched.h>
#include "../runtime/threads.h"
namespace {
class Cores {
    std::atomic_bool wanted{false};
    std::atomic_int kept{0},drawer{0};
    cpu_set_t everywhere,quiet; // Written before kept says so.
    std::mutex lock;
    std::string most;
    // The trial, on the game's own thread.
    bool own=false,settled=false;
    int slot=0,again=40;
    double waited[2]{};
    int drawn[2]{};
    bool started=false;
    void reset(){settled=false;slot=0;waited[0]=waited[1]=0;drawn[0]=drawn[1]=0;}
    static long speed(int core){
        for(const char* what:{"cpu_capacity","cpufreq/cpuinfo_max_freq"}){
            char path[96];
            long value=0;
            std::snprintf(path,sizeof(path),"/sys/devices/system/cpu/cpu%d/%s",core,what);
            if(auto file=std::fopen(path,"r")){
                if(std::fscanf(file,"%ld",&value)!=1) value=0;
                std::fclose(file);
            }
            if(value>0) return value;
        }
        return 0;
    }
    void run(){
        // It got the name and the priority of the game's thread.
        pthread_setname_np(pthread_self(),"Cores");
        setpriority(PRIO_PROCESS,int(syscall(SYS_gettid)),5);
        cpu_set_t all,rest,compilers;
        CPU_ZERO(&all);
        if(sched_getaffinity(0,sizeof(all),&all)) return;
        std::vector<std::pair<long,int>> order;
        for(int i=0;i<CPU_SETSIZE;i++) if(CPU_ISSET(i,&all)) order.push_back({speed(i),i});
        if(order.size()<4) return; // Nothing to spare.
        std::sort(order.rbegin(),order.rend());
        rest=everywhere=all;
        CPU_ZERO(&quiet);
        const int spare=order.size()<6?1:2;
        for(int i=0;i<spare;i++) {CPU_CLR(order[i].second,&rest);CPU_SET(order[i].second,&quiet);}
        compilers=rest;
        if(spare>1) CPU_SET(order[1].second,&compilers);
        std::map<int,std::string> seen;
        bool now=false;
        for(int round=0;;round++){
            if(now && round%40==20) count();
            if(const bool want=wanted;want || now){
                if(want!=now || round%40==0) seen.clear(); // Android may have moved them all.
                now=want;
                place(!now,now?rest:all,now?compilers:all,seen);
                kept=now?spare:0;
            }
            std::this_thread::sleep_for(std::chrono::milliseconds(250));
        }
    }
    // Which threads used the processor most since the last time, for the exported log.
    std::map<int,double> before;
    std::chrono::steady_clock::time_point counted;
    void count(){
        const auto now=std::chrono::steady_clock::now();
        const double span=std::chrono::duration<double>(now-counted).count();
        std::map<int,double> after;
        std::map<std::string,double> sum;
        if(DIR* dir=opendir("/proc/self/task")){
            while(auto* entry=readdir(dir)){
                const int id=std::atoi(entry->d_name);
                char path[64],name[32]{};
                double run=0;
                std::snprintf(path,sizeof(path),"/proc/self/task/%d/schedstat",id);
                auto file=id>0?std::fopen(path,"r"):nullptr;
                if(!file) continue;
                if(std::fscanf(file,"%lf",&run)!=1) run=0;
                std::fclose(file);
                after[id]=run;
                auto old=before.find(id);
                if(old==before.end()) continue;
                std::snprintf(path,sizeof(path),"/proc/self/task/%d/comm",id);
                if((file=std::fopen(path,"r"))){
                    if(std::fgets(name,sizeof(name),file)) name[std::strcspn(name,"\n")]=0;
                    std::fclose(file);
                }
                std::string kind(name);
                while(!kind.empty() && std::strchr("0123456789-# :_",kind.back())) kind.pop_back();
                sum[kind]+=(run-old->second)/1e6;
            }
            closedir(dir);
        }
        const bool known=!before.empty() && span<30;
        before.swap(after);
        counted=now;
        if(!known) return;
        std::vector<std::pair<double,std::string>> list;
        for(auto& [name,time]:sum) list.push_back({time/span,name});
        std::sort(list.rbegin(),list.rend());
        std::string text;
        for(size_t i=0;i<list.size() && i<8 && list[i].first>=5;i++){
            char part[64];
            std::snprintf(part,sizeof(part),"%s%s %.0f",i?", ":"",list[i].second.c_str(),list[i].first);
            text+=part;
        }
        std::lock_guard<std::mutex> guard(lock);
        most=text;
    }
    // Threads come and go. The driver's helpers carry the name of the thread that made them.
    void place(bool free,const cpu_set_t& where,const cpu_set_t& compilers,std::map<int,std::string>& seen){
        DIR* dir=opendir("/proc/self/task");
        if(!dir) return;
        std::map<int,std::string> found;
        while(auto* entry=readdir(dir)){
            const int id=std::atoi(entry->d_name);
            if(id<=0) continue;
            char path[64],name[32]{};
            std::snprintf(path,sizeof(path),"/proc/self/task/%d/comm",id);
            auto file=std::fopen(path,"r");
            if(!file) continue;
            if(std::fgets(name,sizeof(name),file)) name[std::strcspn(name,"\n")]=0;
            std::fclose(file);
            found[id]=name;
            if(auto old=seen.find(id);old!=seen.end() && old->second==name) continue;
            if(id!=drawer && (free || (id!=getpid() && std::strcmp(name,"Render thread")))) {
                const bool compiler=!std::strncmp(name,"C1 Comp",7) || !std::strncmp(name,"C2 Comp",7);
                sched_setaffinity(id,sizeof(where),compiler?&compilers:&where);
            }
        }
        closedir(dir);
        seen.swap(found);
    }
public:
    void keep(bool on){
        if(on!=wanted) reset();
        if(!on) stay(false);
        drawer=int(syscall(SYS_gettid));
        wanted=on;
        if(on && !started){started=true;std::thread([this]{run();}).detach();}
    }
    void stay(bool on){
        if(on==own || (on && !kept)) return;
        sched_setaffinity(0,sizeof(cpu_set_t),on?&quiet:&everywhere);
        own=on;
    }
    /** Every half second of playing: how long the game's thread waited meanwhile, and for how many frames. */
    void judge(double wait,int frames){
        if(!kept || frames<1) return;
        waited[own]+=wait;drawn[own]+=frames;
        slot++;
        if(settled){
            if(slot>=again) reset();
            return;
        }
        const double free=waited[0]/std::max(1,drawn[0]),alone=waited[1]/std::max(1,drawn[1]);
        // Do not go on trying what is plainly worse.
        const bool bad=drawn[1]>0 && alone>free+4;
        if(slot<10 && !bad){stay(slot&1);return;}
        settled=true;slot=0;
        const bool better=free>.5 && alone<free*.9;
        again=better?120:std::min(again*3,1200); // In half seconds.
        char text[120];
        std::snprintf(text,sizeof(text),"Waiting for a core: %.1f ms when moved about, %.1f ms on the free ones",free,alone);
        said=text;
        stay(better);
    }
    std::string said; // What judge found, once.
    bool alone() const {return own;}
    int total() const {return kept?CPU_COUNT(&everywhere):0;}
    std::string busiest(){std::lock_guard<std::mutex> guard(lock);return std::exchange(most,{});}
    /** How many are free of the others right now, for the exported log. */
    int spared() const {return kept;}
};
}
