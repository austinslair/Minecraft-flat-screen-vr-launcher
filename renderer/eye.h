#pragma once
#include <array>
#include <cmath>
#include <openxr/openxr.h>

namespace voxy {
using Matrix = std::array<float,16>;
inline voxy::Matrix multiply(const voxy::Matrix& a,const voxy::Matrix& b) {
    voxy::Matrix c{};
    for(int col=0;col<4;++col)
        for(int row=0;row<4;++row)
            for(int k=0;k<4;++k)
                c[4*col+row]+=a[4*k+row]*b[4*col+k];
    return c;
}
// Supply the model translated relative to this eye in reference space.
struct EyeTransform { Matrix view, projection; };
inline EyeTransform transform(const XrView& eye,const Matrix& model) {
    const auto q=eye.pose.orientation;
    const float x=-q.x,y=-q.y,z=-q.z,w=q.w;
    const voxy::Matrix inv={
        1-2*(y*y+z*z),2*(x*y+w*z),2*(x*z-w*y),0,
        2*(x*y-w*z),1-2*(x*x+z*z),2*(y*z+w*x),0,
        2*(x*z+w*y),2*(y*z-w*x),1-2*(x*x+y*y),0,
        0,0,0,1};
    const auto f=eye.fov;
    float l=tanf(f.angleLeft),r=tanf(f.angleRight),b=tanf(f.angleDown),u=tanf(f.angleUp);
    constexpr float nearZ=.045f,farZ=48;
    const voxy::Matrix projection={2/(r-l),0,0,0, 0,2/(u-b),0,0,
        (r+l)/(r-l),(u+b)/(u-b),-(farZ+nearZ)/(farZ-nearZ),-1,
        0,0,-2*nearZ*farZ/(farZ-nearZ),0};
    return {multiply(inv,model),projection};
}
}
