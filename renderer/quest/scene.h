#pragma once
#include "../stereo.h"
#include <cmath>

struct Scene {
    GLuint program = 0;
    GLint origin, rotation, angles;
    bool init() {
        program = glCreateProgram();
        auto add = [&](GLenum stage, const char* src) {
            GLuint shader = glCreateShader(stage);
            glShaderSource(shader, 1, &src, nullptr);
            glCompileShader(shader);
            glAttachShader(program, shader);
            glDeleteShader(shader);
        };
        add(GL_VERTEX_SHADER, R"(#version 300 es
        out vec2 uv;
        void main(){
            uv=vec2(gl_VertexID==1?2.:0.,gl_VertexID==2?2.:0.);
            gl_Position=vec4(uv*2.-1.,0,1);
        })");
        add(GL_FRAGMENT_SHADER, R"(#version 300 es
        precision highp float;
        in vec2 uv;
        uniform vec3 origin;
        uniform vec4 rotation, angles;
        out vec4 pixel;
        void main(){
            vec3 ray=vec3(mix(angles.xy,angles.zw,uv),-1.);
            ray=normalize(ray+2.*cross(rotation.xyz,cross(rotation.xyz,ray)+rotation.w*ray));
            vec3 c=mix(vec3(.62,.80,.90),vec3(.08,.22,.43),max(ray.y,0.));
            float t=1000.;
            if(ray.y<-.001){
                t=(-1.55-origin.y)/ray.y;
                vec2 cell=floor((origin+t*ray).xz*2.);
                float grid=mod(cell.x+cell.y,2.);
                c=mix(vec3(.09,.24,.24)+grid*.11,c,smoothstep(3.,14.,t));
            }
            for(int i=0;i<3;i++){
                vec3 center=vec3(float(i-1)*.62,-.14,-1.35-float(i)*.55);
                vec3 p=origin-center;
                float b=dot(ray,p), h=b*b-dot(p,p)+.0625;
                if(h>0.){
                    float hit=-b-sqrt(h);
                    if(hit>0. && hit<t){
                        t=hit;
                        vec3 n=normalize(p+t*ray);
                        vec3 base=i==0?vec3(1.,.29,.16):i==1?vec3(.98,.75,.21):vec3(.1,.79,.68);
                        c=base*(.42+.58*max(dot(n,normalize(vec3(-1,2,1))),0.));
                    }
                }
            }
            pixel=vec4(c,1.);
        })");
        glLinkProgram(program);
        GLint ok;
        glGetProgramiv(program, GL_LINK_STATUS, &ok);
        origin = glGetUniformLocation(program, "origin");
        angles = glGetUniformLocation(program, "angles");
        rotation = glGetUniformLocation(program, "rotation");
        return ok && origin >= 0 && angles >= 0 && rotation >= 0;
    }
    ~Scene() { if (program) glDeleteProgram(program); }
    static bool draw(void* data, unsigned, const XrView& v, XrTime) noexcept {
        const Scene& s = *static_cast<Scene*>(data);
        auto p = v.pose.position;
        auto q = v.pose.orientation;
        auto f = v.fov;
        glUseProgram(s.program);
        glUniform3f(s.origin, p.x, p.y, p.z);
        glUniform4f(s.rotation, q.x, q.y, q.z, q.w);
        glUniform4f(s.angles, tanf(f.angleLeft), tanf(f.angleDown), tanf(f.angleRight), tanf(f.angleUp));
        glDrawArrays(GL_TRIANGLES, 0, 3);
        return true;
    }
};
