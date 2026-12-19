#pragma once
#include "landscape.h"

namespace voxy {
struct Motion {
    XrVector3f position{24.5f,0,24.5f};
    XrVector2f move{},look{};
    XrVector3f previous{};
    bool anchored=false,latched=false;
    XrTime last=0;
    float yaw=0;
    void reset(){last=0; anchored=false; move={}; look={};}
    void update(const Landscape& land,const XrView (&eyes)[2],XrTime time,XrView (&out)[2]){
        float dt=last && time>last?std::min(.05f,float(time-last)*1e-9f):0.f;
        last=time;
        XrVector3f head{};
        for(auto& eye:eyes){
            auto p=eye.pose.position;
            head.x+=p.x*.5f;head.y+=p.y*.5f;head.z+=p.z*.5f;
        }
        if(!anchored){previous=head;anchored=true;}
        if(std::abs(look.x)<.35f) latched=false;
        if(!latched && std::abs(look.x)>.75f){
            yaw=std::remainder(yaw-std::copysign(.52359878f,look.x),6.28318531f);
            latched=true;
        }
        float s=std::sin(yaw),c=std::cos(yaw);
        auto old=position;
        float dx=head.x-previous.x,dz=head.z-previous.z;
        if(dx*dx+dz*dz<.25f && std::abs(head.y-previous.y)<.5f){
            position.x+=c*dx+s*dz;position.z+=c*dz-s*dx;
            position.y+=head.y-previous.y;
        }
        previous=head;
        float half=std::sin(yaw*.5f),real=std::cos(yaw*.5f);
        for(int i=0;i<2;i++){
            out[i]=eyes[i];
            auto p=eyes[i].pose.position;
            out[i].pose.position={c*(p.x-head.x)+s*(p.z-head.z),p.y-head.y,c*(p.z-head.z)-s*(p.x-head.x)};
            auto q=eyes[i].pose.orientation;
            out[i].pose.orientation={real*q.x+half*q.z,real*q.y+half*q.w,real*q.z-half*q.x,real*q.w-half*q.y};
        }
        auto q=out[0].pose.orientation;
        float fx=-2*(q.x*q.z+q.w*q.y),fz=2*(q.x*q.x+q.y*q.y)-1;
        float norm=std::hypot(fx,fz),mag=std::hypot(move.x,move.y);
        if(mag>.2f && norm>.01f){
            float stride=dt*3.f*std::min(1.f,(mag-.2f)/.8f)/(norm*mag);
            position.x+=(fx*move.y-fz*move.x)*stride;
            position.z+=(fz*move.y+fx*move.x)*stride;
        }
        position.x=std::clamp(position.x,1.f,47.f);
        position.z=std::clamp(position.z,1.f,47.f);
        if(std::abs(look.y)>.25f && std::abs(look.x)<.5f) position.y+=look.y*dt*3;
        // A tall cliff should stop the stick, never lift the camera to the summit.
        if(land.floorAt(position.x,old.z)+.8f>position.y) position.x=old.x;
        if(land.floorAt(position.x,position.z)+.8f>position.y) position.z=old.z;
        position.y=std::clamp(position.y,land.floorAt(position.x,position.z)+.8f,420.f);
    }
};
}
