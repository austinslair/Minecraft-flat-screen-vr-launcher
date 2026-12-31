#pragma once
// Every OpenGL function that Minecraft gets goes through a few instructions that remember which one
// it was. They touch no argument, so they fit all functions. When the driver crashes, crash.h tells.
#include <cstdint>
#include <cstring>
#include <string>
constexpr int CALLS=512;
extern "C" {
struct VoxyCalls {int32_t last,before;void* real[CALLS];};
__attribute__((visibility("hidden"))) extern VoxyCalls voxyCalls;
__attribute__((visibility("hidden"))) extern char voxyStubs[];
}
#ifdef __aarch64__
asm(R"(
    .text
    .balign 32
    .hidden voxyStubs
    .globl voxyStubs
voxyStubs:
    .set voxyAt,0
    .rept 512
    adrp x16,voxyCalls
    add x16,x16,:lo12:voxyCalls
    ldr w17,[x16]
    str w17,[x16,#4]
    mov w17,#voxyAt
    str w17,[x16]
    ldr x16,[x16,#(8+8*voxyAt)]
    br x16
    .set voxyAt,voxyAt+1
    .endr
)");
#else
asm(R"(
    .text
    .balign 32
    .hidden voxyStubs
    .globl voxyStubs
voxyStubs:
    .set voxyAt,0
    .rept 512
    .balign 32
    movl voxyCalls(%rip),%r11d
    movl %r11d,voxyCalls+4(%rip)
    movl $voxyAt,voxyCalls(%rip)
    jmp *voxyCalls+8+8*voxyAt(%rip)
    .set voxyAt,voxyAt+1
    .endr
)");
#endif
VoxyCalls voxyCalls{-1,-1,{}};
namespace calls {
inline char names[CALLS][48];
inline int count=0;
inline const char* name(int i){return i>=0 && i<count?names[i]:"none";}
inline void* follow(const char* text,void* real){
    for(int i=0;i<count;i++) if(voxyCalls.real[i]==real && !std::strcmp(names[i],text)) return voxyStubs+i*32;
    if(count>=CALLS || std::strlen(text)>=sizeof(names[0])) return real;
    std::strcpy(names[count],text);
    voxyCalls.real[count]=real;
    return voxyStubs+32*count++;
}
}
