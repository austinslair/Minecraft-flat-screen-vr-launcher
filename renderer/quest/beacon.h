#pragma once
#include "../bridge/mesh.h"
#include <openxr/openxr.h>
#include <cmath>

namespace beacon {
// Original shaders for the test APK. The client fixture stays on the CI runner.
constexpr char vertex[]=R"(#version 330 core
in vec2 UV0;
in vec4 Color;
in vec3 Position;
in ivec2 UV2;
in vec3 Normal;
layout(std140) uniform Projection { mat4 clip; };
layout(std140) uniform DynamicTransforms { mat4 view; vec4 tint; vec4 offset; mat4 uvMatrix; };
out vec2 coord;
out vec4 shade;
void main(){
    coord=(uvMatrix*vec4(UV0,0,1)).xy;
    float sun=max(0.,dot(Normal,normalize(vec3(-.45,1.,.55))));
    float sky=(.54+.52*sun)*float(UV2.y)/240.;
    float light=max(sky,float(UV2.x)/240.);
    shade=tint*Color*vec4(vec3(light),1.);
    gl_Position=clip*(view*vec4(Position+offset.xyz,1));
})";
constexpr char fragment[]=R"(#version 330 core
uniform sampler2D Sampler0;
in vec2 coord;
in vec4 shade;
out vec4 pixel;
void main(){
    pixel=texture(Sampler0,coord)*shade;
    if(pixel.a<0.5) discard;
})";

inline void draw(const voxy::Mesh& mesh,const XrView& eye,float t) {
    const auto p=eye.pose.position;
    const float c=cosf(.26f*t),s=sinf(.26f*t);
    const voxy::Matrix model={c,0,-s,0, 0,1,0,0, s,0,c,0,
        -p.x,-.24f-p.y,-1.98f-p.z,1};
    auto camera=voxy::transform(eye,model);
    mesh.draw(camera.view,camera.projection);
}
}
