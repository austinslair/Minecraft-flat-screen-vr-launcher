#pragma once
#include "eye.h"
#include "visibility.h"
#include "gpu.h"
#include <map>

namespace voxy {
// Render-thread owned. Origins are relative to the current OpenXR space.
// Upload only dirty solid and cutout sections, before acquiring a swapchain image.
class World {
    struct Section {
        GLuint vao=0, buffer=0;
        GLsizei count=0;
        XrVector3f origin{};
        Bounds bounds{};
        ~Section(){glDeleteBuffers(1,&buffer); glDeleteVertexArrays(1,&vao);}
    };
    std::map<uint64_t,Section> sections;
    compat::Quads indices;
    XrVector3f anchor{};
    GLuint program=0, atlas=0;
    GLint cameras=-1, origin=-1;
public:
    World()=default;
    World(const World&)=delete;
    World& operator=(const World&)=delete;
    ~World(){if(program) glDeleteProgram(program);}
    bool init(GLuint borrowedAtlas,std::string& error){
        if(program || !borrowedAtlas) return false;
        program=compat::linkES(R"(#version 300 es
#extension GL_OVR_multiview2 : require
layout(num_views=2) in;
layout(location=0) in vec3 position;
layout(location=1) in vec4 tint;
layout(location=2) in vec2 uv;
layout(location=3) in ivec2 light;
uniform mat4 camera[2];
uniform vec3 origin;
out highp vec2 tex;
out lowp vec3 shade;
void main(){
    gl_Position=camera[gl_ViewID_OVR]*vec4(position+origin,1.0);
    tex=uv;
    shade=tint.rgb*clamp(float(max(light.x,light.y))/240.0,0.12,1.0);
})",R"(#version 300 es
precision highp float;
in highp vec2 tex;
in lowp vec3 shade;
uniform sampler2D blocks;
out vec4 color;
void main(){
    vec4 block=texture(blocks,tex);
    if(block.a<0.5) discard;
    color=vec4(block.rgb*shade,1.0);
}
)",error);
        if(!program) return false;
        cameras=glGetUniformLocation(program,"camera[0]");
        origin=glGetUniformLocation(program,"origin");
        atlas=borrowedAtlas;
        return cameras>=0 && origin>=0;
    }
    void locate(XrVector3f player){anchor=player;}
    void remove(uint64_t key){sections.erase(key);}
    bool upload(uint64_t key,XrVector3f offset,const void* data,size_t bytes){
        constexpr int stride=32;
        if(!program || !data || !bytes || bytes%(stride*4) || bytes>32*1024*1024) return false;
        Bounds bounds{};
        if(!bounds.measure(data,bytes,stride)) return false;
        auto& s=sections[key];
        if(!s.vao){
            glGenVertexArrays(1,&s.vao);
            glGenBuffers(1,&s.buffer);
        }
        glBindVertexArray(s.vao);
        glBindBuffer(GL_ARRAY_BUFFER,s.buffer);
        glBufferData(GL_ARRAY_BUFFER,bytes,data,GL_STATIC_DRAW);
        glVertexAttribPointer(0,3,GL_FLOAT,GL_FALSE,stride,nullptr);
        glVertexAttribPointer(1,4,GL_UNSIGNED_BYTE,GL_TRUE,stride,(void*)12);
        glVertexAttribPointer(2,2,GL_FLOAT,GL_FALSE,stride,(void*)16);
        glVertexAttribIPointer(3,2,GL_SHORT,stride,(void*)24);
        for(int i=0;i<4;i++) glEnableVertexAttribArray(i);
        indices.bind(bytes/stride);
        glBindVertexArray(0);
        glBindBuffer(GL_ARRAY_BUFFER,0);
        if(glGetError()!=GL_NO_ERROR){remove(key);return false;}
        s.origin=offset;
        s.bounds=bounds;
        s.count=GLsizei(bytes/(stride*4)*6);
        return true;
    }
    static bool draw(void* user,const XrView (&eyes)[2],XrTime) noexcept {
        auto& world=*static_cast<World*>(user);
        if(!world.program) return false;
        Matrix vp[2];
        for(int i=0;i<2;i++){
            auto p=eyes[i].pose.position;
            auto t=transform(eyes[i],{1,0,0,0,0,1,0,0,0,0,1,0,-p.x,-p.y,-p.z,1});
            vp[i]=multiply(t.projection,t.view);
        }
        glEnable(GL_DEPTH_TEST);
        glDepthFunc(GL_LESS);
        glDisable(GL_BLEND);
        glUseProgram(world.program);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D,world.atlas);
        glUniformMatrix4fv(world.cameras,2,GL_FALSE,vp[0].data());
        Frustum left(vp[0]),right(vp[1]);
        for(auto& entry:world.sections){
            auto& s=entry.second;
            XrVector3f offset{s.origin.x-world.anchor.x,s.origin.y-world.anchor.y,s.origin.z-world.anchor.z};
            if(!left.sees(s.bounds,offset) && !right.sees(s.bounds,offset)) continue;
            glUniform3f(world.origin,offset.x,offset.y,offset.z);
            glBindVertexArray(s.vao);
            glDrawElements(GL_TRIANGLES,s.count,GL_UNSIGNED_INT,nullptr);
        }
        glBindVertexArray(0);
        return true;
    }
};
}
