#include "menu.h"
#include "eye.h"
#include "compat/desktop.h"

namespace voxy {
Menu::~Menu() {
    if(program) glDeleteProgram(program);
    if(vao) glDeleteVertexArrays(1,&vao);
    if(sampler) glDeleteSamplers(1,&sampler);
}

bool Menu::init(std::string& error) {
    if(program) return false;
    program=compat::link(R"(#version 330 core
uniform mat4 camera;
out vec2 uv;
void main(){
    uv=vec2(gl_VertexID & 1,gl_VertexID >> 1);
    gl_Position=camera*vec4(2.0*uv-1.0,0.0,1.0);
})",R"(#version 330 core
uniform sampler2D game;
in vec2 uv;
out vec4 color;
void main(){color=vec4(texture(game,uv).rgb,1.0);}
)",error);
    if(!program) return false;
    matrix=glGetUniformLocation(program,"camera");
    glGenVertexArrays(1,&vao);
    glGenSamplers(1,&sampler);
    glSamplerParameteri(sampler,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
    glSamplerParameteri(sampler,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
    glSamplerParameteri(sampler,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
    glSamplerParameteri(sampler,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
    return matrix>=0 && glGetError()==GL_NO_ERROR;
}

bool Menu::draw(void* data,unsigned,const XrView& eye,XrTime) noexcept {
    if(!data) return false;
    const auto& frame=*static_cast<const Frame*>(data);
    const auto& menu=frame.menu;
    if(!menu.program || !frame.texture || frame.width<=0 || frame.height<=0) return false;
    const auto p=eye.pose.position;
    const float w=1.75f, h=w*frame.height/frame.width;
    auto camera=transform(eye,{w,0,0,0, 0,h,0,0, 0,0,1,0, -p.x,-p.y,-2.f-p.z,1});
    auto clip=multiply(camera.projection,camera.view);
    glDisable(GL_BLEND);
    glDisable(GL_DEPTH_TEST);
    glDisable(GL_CULL_FACE);
    glDisable(GL_STENCIL_TEST);
    glUseProgram(menu.program);
    glUniformMatrix4fv(menu.matrix,1,GL_FALSE,clip.data());
    glBindVertexArray(menu.vao);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D,frame.texture);
    glBindSampler(0,menu.sampler);
    glDrawArrays(GL_TRIANGLE_STRIP,0,4);
    glBindSampler(0,0);
    return true;
}
}
