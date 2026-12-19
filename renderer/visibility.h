#pragma once
#include "eye.h"
#include <algorithm>
#include <cstring>

namespace voxy {
struct Bounds {
    float lo[3],hi[3];
    // Derive actual extents once, including any geometry outside the section.
    bool measure(const void* vertices,size_t bytes,size_t stride){
        auto data=static_cast<const unsigned char*>(vertices);
        for(size_t offset=0;offset<bytes;offset+=stride){
            float v[3];
            std::memcpy(v,data+offset,sizeof v);
            for(unsigned j=0;j<3;j++){
                if(!std::isfinite(v[j])) return false;
                lo[j]=offset?std::min(lo[j],v[j]):v[j];
                hi[j]=offset?std::max(hi[j],v[j]):v[j];
            }
        }
        return true;
    }
};

class Frustum {
    struct Plane {float n[3],d;};
    Plane planes[6];
public:
    explicit Frustum(const Matrix& m){
        for(int i=0;i<6;i++){
            int row=i/2;
            float sign=i%2?1.f:-1.f;
            for(int j=0;j<3;j++) planes[i].n[j]=m[4*j+3]+sign*m[4*j+row];
            planes[i].d=m[15]+sign*m[12+row];
        }
    }
    bool sees(const Bounds& b,XrVector3f origin) const {
        float offset[]={origin.x,origin.y,origin.z};
        for(auto& plane:planes){
            float farthest=plane.d;
            for(int i=0;i<3;i++){
                float n=plane.n[i];
                farthest+=n*(offset[i]+(n>=0?b.hi[i]:b.lo[i]));
            }
            if(farthest < -0.0001f) return false;
        }
        return true;
    }
};
}
