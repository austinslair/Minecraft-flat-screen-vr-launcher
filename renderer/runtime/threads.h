#pragma once
// The headset has few cores. Without priorities, chunk builders, the compiler and the
// garbage collector take turns on the core that draws, and frames arrive late.
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <map>
#include <string>
#include <cerrno>
#include <algorithm>
#include <dirent.h>
#include <sys/syscall.h>
#include <unistd.h>
#include <sys/resource.h>
#include <thread>

namespace threads {
struct Rule {const char* prefix;int nice;};
// Linux keeps 15 letters of a name. The first match wins.
constexpr Rule RULES[]={
    {"Render thread",-10},
    {"GC Thread#",-6},      // The game stands still until these finish.
    {"VM Thread",-6},
    {"Server thread",3},    // Has 50 ms per tick, a frame has 8.
    // Until Java has turned the game into fast code, everything takes longer, chunks as well. In
    // the first minute that kept these busy all the time, and chunk building took their turns.
    // Forge has several minutes of that. Too far behind it, chunk building got next to nothing.
    {"C1 CompilerThre",0},
    {"C2 CompilerThre",0},
    {"Worker-",2},          // Chunk building and world generation. Lower and mods can starve them.
    {"Chunk Render",2},     // The same work in Sodium.
    {"IO-Worker",5},
    {"DH-",8},              // Distant Horizons.
    {"ColoredLight",6},     // The mod of that name spreads the colours of its lights over the world.
    {"Download-",8},
    {"Strongholds",10},     // See Strongholds.java.
};
// Not every system lets an app put a thread in front. Then all the others step back as far.
inline int behind(){
    static const int by=[]{
        const int self=int(syscall(SYS_gettid)),own=getpriority(PRIO_PROCESS,self);
        errno=0;
        const bool may=!setpriority(PRIO_PROCESS,self,RULES[0].nice) && getpriority(PRIO_PROCESS,self)==RULES[0].nice;
        setpriority(PRIO_PROCESS,self,own);
        return may?0:-RULES[0].nice;
    }();
    return by;
}
inline void put(int id,int nice){setpriority(PRIO_PROCESS,id,std::min(19,nice+behind()));}
inline const Rule* find(const char* name){
    for(auto& rule:RULES) if(!std::strncmp(name,rule.prefix,std::strlen(rule.prefix))) return &rule;
    return nullptr;
}
// Threads come and go, and Java names them only after they start.
inline void scan(std::map<int,std::string>& seen){
    DIR* dir=opendir("/proc/self/task");
    if(!dir) return;
    std::map<int,std::string> now;
    while(auto* entry=readdir(dir)){
        int id=std::atoi(entry->d_name);
        if(id<=0) continue;
        char path[64],name[32]{};
        std::snprintf(path,sizeof(path),"/proc/self/task/%d/comm",id);
        auto file=std::fopen(path,"r");
        if(!file) continue;
        if(std::fgets(name,sizeof(name),file)) name[std::strcspn(name,"\n")]=0;
        std::fclose(file);
        now[id]=name;
        auto old=seen.find(id);
        if(old!=seen.end() && old->second==name) continue;
        if(auto* rule=find(name)) put(id,rule->nice);
        // A thread starts with the priority of the one that made it. Network, sound and mod
        // threads made by the render thread would compete with it. Android has its own RenderThread.
        else if(!behind() && std::strcmp(name,"RenderThread") && getpriority(PRIO_PROCESS,id)==RULES[0].nice) setpriority(PRIO_PROCESS,id,0);
    }
    closedir(dir);
    seen.swap(now);
}
inline void start(){
    std::thread([]{
        std::map<int,std::string> seen;
        for(int i=0;;i++){
            scan(seen);
            std::this_thread::sleep_for(std::chrono::milliseconds(i<240?500:2000));
        }
    }).detach();
}
}
