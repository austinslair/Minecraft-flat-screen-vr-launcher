#pragma once
#include <algorithm>
#include <array>
#include <chrono>

namespace voxy {
// Wall-clock intervals between successful OpenXR frame submissions.
// Never infer compositor FPS or dropped frames from app timestamps.
class Pacing {
    using Clock=std::chrono::steady_clock;
    Clock::time_point previous{};
    bool started=false;
    std::array<double,512> intervals{};
    unsigned stored=0;
public:
    struct Summary {
        unsigned pairs=0, gaps=0, over50=0;
        double p95=0,p99=0,maximum=0;
    };
private:
    Summary stats;
public:
    void resetSession() {
        started=false;
        stored=0;
        stats={};
    }
    void submitted(Clock::time_point now) {
        if(started) {
            double gap=std::chrono::duration<double,std::milli>(now-previous).count();
            intervals[stats.gaps%intervals.size()]=gap;
            if(stored<intervals.size()) ++stored;
            ++stats.gaps;
            stats.over50+=gap>50;
            stats.maximum=std::max(stats.maximum,gap);
        }
        ++stats.pairs;
        previous=now;
        started=true;
    }
    // Keep the last timestamp across reports to catch stalls on the boundary.
    Summary report() {
        if(stored) {
            std::sort(intervals.begin(),intervals.begin()+stored);
            stats.p95=intervals[(95*stored-1)/100];
            stats.p99=intervals[(99*stored-1)/100];
        }
        Summary result=stats;
        stored=0;
        stats={};
        return result;
    }
};
}
