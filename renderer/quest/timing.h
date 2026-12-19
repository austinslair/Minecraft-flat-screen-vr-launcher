#pragma once
#include <EGL/egl.h>
#include <GLES3/gl3.h>
#include <cstring>
#include <ctime>
#include <cmath>
#include <array>

struct Timing {
    using Query64 = void (GL_APIENTRYP)(GLuint, GLenum, GLuint64*);
    Query64 result = nullptr;
    static constexpr GLenum elapsed=0x88BF, disjoint=0x8FBB;
    struct Slot { GLuint id=0; bool pending=false; };
    std::array<Slot,8> ring{};
    unsigned cursor=0;
    bool measuring=false;
    double cpuStart=0, cpuTotal=0, gpuTotal=0;
    unsigned cpuCount=0, gpuCount=0;

    static double threadMs() {
        timespec t{};
        clock_gettime(CLOCK_THREAD_CPUTIME_ID,&t);
        return t.tv_sec*1000.+t.tv_nsec*1e-6;
    }
    void init() {
        GLint n=0;
        glGetIntegerv(GL_NUM_EXTENSIONS,&n);
        for(int i=0;i<n;i++)
            if(!std::strcmp((const char*)glGetStringi(GL_EXTENSIONS,i),"GL_EXT_disjoint_timer_query"))
                result=reinterpret_cast<Query64>(eglGetProcAddress("glGetQueryObjectui64vEXT"));
        if(result) for(auto& s:ring) glGenQueries(1,&s.id);
    }
    ~Timing(){for(auto& s:ring) if(s.id) glDeleteQueries(1,&s.id);}
    void begin() {
        cpuStart=threadMs();
        if(!result) return;
        GLint invalid=0;
        glGetIntegerv(disjoint,&invalid);
        if(invalid) {
            for(auto& q:ring) q.pending=false;
            gpuTotal=0; gpuCount=0;
        }
        auto& q=ring[cursor];
        if(q.pending) {
            GLuint available=0;
            glGetQueryObjectuiv(q.id,GL_QUERY_RESULT_AVAILABLE,&available);
            if(!available) return;
            GLuint64 ns=0;
            result(q.id,GL_QUERY_RESULT,&ns);
            gpuTotal+=double(ns)*1.e-6;
            ++gpuCount;
            q.pending=false;
        }
        glBeginQuery(elapsed,q.id);
        measuring=true;
    }
    void end() {
        if(measuring) {
            glEndQuery(elapsed);
            ring[cursor].pending=true;
            cursor=(cursor+1)%ring.size();
            measuring=false;
        }
        cpuTotal+=threadMs()-cpuStart;
        ++cpuCount;
    }
    void reset() {cpuTotal=gpuTotal=0; cpuCount=gpuCount=0;}
    int cpu() const {return cpuCount?int(std::round(10*cpuTotal/cpuCount)):0;}
    int gpu() const {return gpuCount?int(std::round(10*gpuTotal/gpuCount)):-1;}
};
