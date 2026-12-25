// Mods for music bring their decoders for desktop Linux. The ones for its small C library, musl,
// have nearly all they need in themselves, and what is left Android has as well, under the same
// names. They only ask for a library called libc.musl-<processor>.so.1. This has that name, and
// passes them on to Android's. The host loads it first, see host.cpp. What decides between
// the kinds of Linux looks for "-musl-" among the files that are loaded, so its file is named that way.
#include <csignal>
#include <cstdint>
#include <cstring>
#define SHARED extern "C" __attribute__((visibility("default")))
#ifdef VOXY_NAMES
// A second library with what Android calls differently, for decoders that ask for libc.so, which is
// Android's own then. It is linked with "-z global", so that all others see it, and has nothing else in it.
#include <cassert>
#include <cerrno>
#include <dlfcn.h>
SHARED int* __errno_location(){return __errno();}
SHARED void __assert_fail(const char* what,const char* file,int line,const char* function){__assert2(file,line,function,what);}
// In musl these belong to libc.so as well. Android has them in others, which nobody opens for such a decoder.
template<class F> static F* find(const char* library,const char* name){
    return reinterpret_cast<F*>(dlsym(dlopen(library,RTLD_NOW|RTLD_LOCAL),name));
}
#define ONE(name) SHARED double name(double x){static auto real=find<double(double)>("libm.so",#name);return real(x);}
ONE(sin) ONE(cos) ONE(exp) ONE(sqrt)
SHARED double pow(double x,double y){static auto real=find<double(double,double)>("libm.so","pow");return real(x,y);}
struct dl_phdr_info;
using Each=int(dl_phdr_info*,size_t,void*);
SHARED int dl_iterate_phdr(Each* each,void* with){
    static auto real=find<int(Each*,void*)>("libdl.so","dl_iterate_phdr");
    return real?real(each,with):0;
}
#else
// Both only matter for errors thrown in C++, and those are found without them.
SHARED void __register_frame_info(const void*,void*){}
SHARED void* __deregister_frame_info(const void*){return nullptr;}
#ifdef __aarch64__
SHARED uintptr_t __stack_chk_guard;
uintptr_t __stack_chk_guard=0x5a7e3c1900d1f2b4;
#endif
#ifdef __ANDROID__
// The one thing with another shape. mpg123 looks with it whether the processor has what it needs.
struct MuslAction {
    void (*handler)(int);
    unsigned long mask[16];
    int flags;
    void (*restorer)();
};
SHARED int musl_sigaction(int signal,const MuslAction* set,MuslAction* old) __asm__("sigaction");
int musl_sigaction(int signal,const MuslAction* set,MuslAction* old){
    struct sigaction64 mine{},before{};
    if(set){
        mine.sa_handler=set->handler;mine.sa_flags=set->flags&~0x04000000; // Not its way back from a signal.
        std::memcpy(&mine.sa_mask,set->mask,sizeof mine.sa_mask);
    }
    int result=sigaction64(signal,set?&mine:nullptr,&before);
    if(old && result==0){
        *old={};
        old->handler=before.sa_handler;old->flags=before.sa_flags;
        std::memcpy(old->mask,&before.sa_mask,sizeof before.sa_mask);
    }
    return result;
}
#endif
#endif
