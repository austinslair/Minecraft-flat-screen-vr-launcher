#pragma once
// A priority alone was not enough on a headset: in the first minute of a world the game's thread
// still waited for a core half of the time. While somebody plays in a window, the threads that
// build chunks and compile leave the two fastest cores alone. VR has priorities of its own.
#include <atomic>
#include <algorithm>
#include <chrono>
#include <cstdio>
#include <string>
#include <thread>
#include <utility>
#include <vector>
#include <sched.h>
#include "../runtime/threads.h"
namespace {
class Cores {
    std::atomic_bool wanted{false};
    std::atomic_int kept{0};
    bool started=false;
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
        cpu_set_t all,rest;
        CPU_ZERO(&all);
        if(sched_getaffinity(0,sizeof(all),&all)) return;
        std::vector<std::pair<long,int>> order;
        for(int i=0;i<CPU_SETSIZE;i++) if(CPU_ISSET(i,&all)) order.push_back({speed(i),i});
        if(order.size()<4) return; // Nothing to spare.
        std::sort(order.rbegin(),order.rend());
        rest=all;
        const int spare=order.size()<6?1:2;
        for(int i=0;i<spare;i++) CPU_CLR(order[i].second,&rest);
        std::map<int,std::string> seen;
        bool now=false;
        for(int round=0;;round++){
            if(const bool want=wanted;want || now){
                if(want!=now || round%40==0) seen.clear(); // Android may have moved them all.
                now=want;
                place(now?rest:all,seen);
                kept=now?spare:0;
            }
            std::this_thread::sleep_for(std::chrono::milliseconds(250));
        }
    }
    // Threads come and go. Only those that threads.h puts behind the game's own.
    static void place(const cpu_set_t& where,std::map<int,std::string>& seen){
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
            if(auto* rule=threads::find(name);rule && rule->nice>=0) sched_setaffinity(id,sizeof(where),&where);
        }
        closedir(dir);
        seen.swap(found);
    }
public:
    void keep(bool on){
        wanted=on;
        if(on && !started){started=true;std::thread([this]{run();}).detach();}
    }
    /** How many are free of the others right now, for the exported log. */
    int spared() const {return kept;}
};
}
