#pragma once
#include "../quest/pacing.h"
#include <cassert>

inline void checkPacing() {
    using namespace std::chrono;
    voxy::Pacing p;
    auto now=steady_clock::time_point{};
    p.submitted(now);
    for(int i=0;i<100;++i) {
        now+=milliseconds(i<95?8:i<99?16:60);
        p.submitted(now);
    }
    auto a=p.report();
    assert(a.pairs==101 && a.gaps==100 && a.p95==8 && a.p99==16 && a.maximum==60 && a.over50==1);
    assert(!p.report().pairs);
    p.submitted(now+=milliseconds(75));
    auto b=p.report();
    assert(b.gaps==1 && b.maximum==75 && b.p99==75 && b.over50==1);
    p.resetSession();
    p.submitted(now+=seconds(90));
    assert(!p.report().gaps);
    p.submitted(now+=milliseconds(65));
    for(int i=0;i<512;i++) p.submitted(now+=milliseconds(8));
    auto c=p.report();
    assert(c.gaps==513 && c.maximum==65 && c.over50==1 && c.p99==8);
}
