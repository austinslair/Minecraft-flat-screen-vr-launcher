#pragma once
#include <EGL/egl.h>
#include <GLES3/gl3.h>
#include <cstring>
#include <vector>

namespace voxy {
// Color belongs to the host. Each eye needs independent depth during a
// single pass, but successive swapchain images share the depth array.
class Multiview {
    using Attach=void (GL_APIENTRYP)(GLenum,GLenum,GLuint,GLint,GLint,GLsizei);
    GLuint depth=0;
    std::vector<GLuint> targets;
public:
    Multiview()=default;
    Multiview(const Multiview&)=delete;
    Multiview& operator=(const Multiview&)=delete;
    ~Multiview(){
        if(!targets.empty()) glDeleteFramebuffers(targets.size(),targets.data());
        if(depth) glDeleteTextures(1,&depth);
    }
    static bool supported(){
        GLint n=0;
        glGetIntegerv(GL_NUM_EXTENSIONS,&n);
        for(int i=0;i<n;++i) {
            auto name=reinterpret_cast<const char*>(glGetStringi(GL_EXTENSIONS,i));
            if(name && !std::strcmp(name,"GL_OVR_multiview2")){
                GLint views=0;
                glGetIntegerv(0x9631 /* GL_MAX_VIEWS_OVR */,&views);
                return views>=2 && eglGetProcAddress("glFramebufferTextureMultiviewOVR");
            }
        }
        return false;
    }
    bool attach(int width,int height,const GLuint* colors,unsigned n) {
        if(depth || !colors || !n || n>1024 || width<1 || height<1 || !supported()) return false;
        auto bind=reinterpret_cast<Attach>(eglGetProcAddress("glFramebufferTextureMultiviewOVR"));
        glGenTextures(1,&depth);
        glBindTexture(GL_TEXTURE_2D_ARRAY,depth);
        glTexStorage3D(GL_TEXTURE_2D_ARRAY,1,GL_DEPTH24_STENCIL8,width,height,2);
        glBindTexture(GL_TEXTURE_2D_ARRAY,0);
        targets.resize(n);
        glGenFramebuffers(n,targets.data());
        for(unsigned i=0;i<n;i++) {
            if(!targets[i] || !colors[i]) return false;
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,targets[i]);
            bind(GL_DRAW_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,colors[i],0,0,2);
            bind(GL_DRAW_FRAMEBUFFER,GL_DEPTH_STENCIL_ATTACHMENT,depth,0,0,2);
            bool ok=glCheckFramebufferStatus(GL_DRAW_FRAMEBUFFER)==GL_FRAMEBUFFER_COMPLETE;
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER,0);
            if(!ok) return false;
        }
        return glGetError()==GL_NO_ERROR;
    }
    GLuint target(unsigned index) const {return targets[index];}
};
}
