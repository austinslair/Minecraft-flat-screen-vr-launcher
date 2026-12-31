#pragma once
// Where native code crashed. Java asks the handlers that were there before its own when it cannot
// go on, and only writes a file itself when there are none. Android has one, whose note does not
// always reach the app on a headset. So ours comes first, writes a short one and calls Android's.
// It has library names, places in them and the kind of crash. No paths, and nothing from memory.
#include <algorithm>
#include <csignal>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <dlfcn.h>
#include <fcntl.h>
#include <pthread.h>
#include <string>
#include <sys/prctl.h>
#include <sys/uio.h>
#include <ucontext.h>
#include <unistd.h>

namespace crash {
constexpr int SIGNALS[]={SIGSEGV,SIGBUS,SIGILL,SIGFPE,SIGABRT};
inline char path[512];
inline struct sigaction before[5];
inline volatile sig_atomic_t busy=0;
inline int file=-1;
inline int (*graphics)(char*,int)=nullptr; // voxyGraphics in glbridge.cpp.
template<class... A> void say(const char* format,A... args){
    char line[320];
    int n=std::snprintf(line,sizeof(line),format,args...);
    if(n>0 && write(file,line,std::min<size_t>(n,sizeof(line)-1))<0) return;
}
inline bool read(uintptr_t at,void* to,size_t bytes){
    iovec here{to,bytes},there{reinterpret_cast<void*>(at),bytes};
    return process_vm_readv(getpid(),&here,1,&there,1,0)==ssize_t(bytes);
}
/** As much as there is. A thread that does little is near the end of its stack. */
inline size_t some(uintptr_t at,void* to,size_t bytes){
    iovec here{to,bytes},there[2]{};
    const size_t page=4096-at%4096;
    there[0]={reinterpret_cast<void*>(at),std::min(page,bytes)};
    there[1]={reinterpret_cast<void*>(at+page),bytes>page?bytes-page:0};
    const ssize_t got=process_vm_readv(getpid(),&here,1,there,2,0);
    return got>0?size_t(got):0;
}
/** Names a place in a library. Java's own compiled code belongs to none. */
inline bool place(const char* what,uintptr_t at){
    Dl_info info{};
    if(!at || !dladdr(reinterpret_cast<void*>(at),&info) || !info.dli_fname) return false;
    const char* name=std::strrchr(info.dli_fname,'/');
    name=name?name+1:info.dli_fname;
    const auto in=(unsigned long)(at-reinterpret_cast<uintptr_t>(info.dli_fbase));
    if(info.dli_sname) say("%s%s+0x%lx %.120s\n",what,name,in,info.dli_sname);
    else say("%s%s+0x%lx\n",what,name,in);
    return true;
}
/** Whether a call ends right before it. Otherwise it is only a number that looks like a place. */
inline bool returns(uintptr_t at){
#ifdef __aarch64__
    uint32_t code=0;
    if(at%4 || !read(at-4,&code,4)) return false;
    return (code&0xfc000000)==0x94000000 || (code&0xfffffc1f)==0xd63f0000;
#else
    unsigned char code[5];
    return read(at-5,code,5) && (code[0]==0xe8 || code[3]==0xff || code[2]==0xff || code[1]==0xff);
#endif
}
inline void note(int signal,siginfo_t* info,void* context){
    file=open(path,O_WRONLY|O_CREAT|O_TRUNC|O_CLOEXEC,0600);
    if(file<0) return;
    auto& m=static_cast<ucontext_t*>(context)->uc_mcontext;
#ifdef __aarch64__
    const uintptr_t pc=m.pc,sp=m.sp,link=m.regs[30];
#else
    const uintptr_t pc=m.gregs[REG_RIP],sp=m.gregs[REG_RSP],link=0;
#endif
    char thread[17]{};
    prctl(PR_GET_NAME,thread);
    const auto fault=reinterpret_cast<uintptr_t>(info->si_addr);
    say("Signal %d, code %d, thread %s\n",signal,info->si_code,thread);
    if(signal==SIGSEGV || signal==SIGBUS) say("Address %s\n",fault<4096?"zero, a missing object or function":
        fault+(1<<16)>sp && fault<sp+(1<<16)?"at the end of the stack":pc==fault?"is the code itself":"somewhere else");
    if(!place("In ",pc)) say("In %s\n",pc<4096?"a function that is missing":"Java's compiled code");
    if(link && link!=pc) place("Called from ",link);
    if(graphics){
        static char text[1600];
        const int n=graphics(text,sizeof(text));
        if(n>0 && write(file,text,std::min<size_t>(size_t(n),sizeof(text)-1))<0) return;
    }
    // Everything on the stack that a call left there. It goes on through Java's code, where the
    // usual way of looking stops. A driver leaves a lot, so after some of it only the others count.
    static uintptr_t words[512];
    int found=0,same=0;
    void* library=nullptr;
    for(int part=0;part<24 && found<40;part++){
        const size_t got=some(sp+part*sizeof(words),words,sizeof(words))/sizeof(words[0]);
        if(!got) break;
        for(size_t i=0;i<got;i++) if(const auto word=words[i];found<40 && word>4096){
            Dl_info known{};
            if(!dladdr(reinterpret_cast<void*>(word),&known) || !known.dli_fname || !returns(word)) continue;
            if(known.dli_fbase!=library){library=known.dli_fbase;same=0;}
            if(++same<=12 && place("  ",word)) found++;
        }
    }
    close(file);
}
inline void handle(int signal,siginfo_t* info,void* context){
    int which=0;
    while(which<4 && SIGNALS[which]!=signal) which++;
    if(!busy){
        busy=1;
        alarm(5); // Should this hang, the game ends all the same.
        note(signal,info,context);
        alarm(0);
    }
    auto& old=before[which];
    sigaction(signal,&old,nullptr);
    if(old.sa_flags&SA_SIGINFO) old.sa_sigaction(signal,info,context);
    else if(old.sa_handler!=SIG_DFL && old.sa_handler!=SIG_IGN) old.sa_handler(signal);
    else{
        // Java has its own handler in front, so what was there before has to be put back for real.
        struct sigaction none{};
        none.sa_handler=SIG_DFL;
        sigaction(signal,&none,nullptr);
        raise(signal);
    }
}
/** Has to run before Java starts. */
inline void record(const std::string& to){
    std::snprintf(path,sizeof(path),"%s",to.c_str());
    for(int i=0;i<5;i++){
        struct sigaction mine{};
        mine.sa_sigaction=handle;
        mine.sa_flags=SA_SIGINFO|SA_ONSTACK;
        sigfillset(&mine.sa_mask);
        sigaction(SIGNALS[i],&mine,&before[i]);
    }
}
}
