// Render the same deterministic frame through Mesa desktop GL and GLES.
// The shared entry points use Mesa's EGL dispatch for the current context.
#include "../quest/scene.h"
#include <cassert>
#include <cstdio>

static constexpr int w=320, h=240;
static std::vector<uint8_t> render(EGLDisplay d, bool desktop) {
    assert(eglBindAPI(desktop ? EGL_OPENGL_API : EGL_OPENGL_ES_API));
    EGLint attrs[]={EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,EGL_RENDERABLE_TYPE,
        desktop ? EGL_OPENGL_BIT : EGL_OPENGL_ES3_BIT,EGL_DEPTH_SIZE,24,
        EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_NONE};
    EGLConfig cfg;
    EGLint n;
    assert(eglChooseConfig(d,attrs,&cfg,1,&n) && n);
    EGLint version[]={EGL_CONTEXT_MAJOR_VERSION,3,EGL_CONTEXT_MINOR_VERSION,desktop?3:0,EGL_NONE};
    EGLint dims[]={EGL_WIDTH,w,EGL_HEIGHT,h,EGL_NONE};
    auto surface=eglCreatePbufferSurface(d,cfg,dims);
    auto ctx=eglCreateContext(d,cfg,EGL_NO_CONTEXT,version);
    assert(ctx && surface && eglMakeCurrent(d,surface,surface,ctx));
    std::vector<uint8_t> pixels(w*h*8);
    {
        GLuint target,buffers[2];
        glGenFramebuffers(1,&target);
        glBindFramebuffer(GL_FRAMEBUFFER,target);
        glGenRenderbuffers(2,buffers);
        glBindRenderbuffer(GL_RENDERBUFFER,buffers[0]);
        glRenderbufferStorage(GL_RENDERBUFFER,GL_RGBA8,w,h);
        glFramebufferRenderbuffer(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_RENDERBUFFER,buffers[0]);
        glBindRenderbuffer(GL_RENDERBUFFER,buffers[1]);
        glRenderbufferStorage(GL_RENDERBUFFER,GL_DEPTH24_STENCIL8,w,h);
        glFramebufferRenderbuffer(GL_FRAMEBUFFER,GL_DEPTH_STENCIL_ATTACHMENT,GL_RENDERBUFFER,buffers[1]);
        assert(glCheckFramebufferStatus(GL_FRAMEBUFFER)==GL_FRAMEBUFFER_COMPLETE);
        glViewport(0,0,w,h);
        Scene scene;
        GLuint program=0;
        if(desktop){
            // Compile the original GLSL 330 source.
            program=glCreateProgram();
            for(auto stage : {GL_VERTEX_SHADER, GL_FRAGMENT_SHADER}){
                GLuint shader=glCreateShader(stage);
                const char* source=stage==GL_VERTEX_SHADER?valley::vertex:valley::fragment;
                glShaderSource(shader,1,&source,nullptr);
                glCompileShader(shader);
                glAttachShader(program,shader);
                glDeleteShader(shader);
            }
            glLinkProgram(program);
            GLint linked=0;
            glGetProgramiv(program,GL_LINK_STATUS,&linked);
            assert(linked);
            glEnable(0x8642); // GL_PROGRAM_POINT_SIZE
        }
        assert(scene.init(program));
        XrView view{XR_TYPE_VIEW};
        view.pose.orientation.w=1;
        view.fov={-.85f,.85f,.70f,-.70f};
        for(int eye=0;eye<2;++eye){
            view.pose.position.x=eye?.032f:-.032f;
            glClear(GL_DEPTH_BUFFER_BIT);
            Scene::draw(&scene,eye,view,1000000000);
            glReadPixels(0,0,w,h,GL_RGBA,GL_UNSIGNED_BYTE,pixels.data()+eye*w*h*4);
        }
        assert(glGetError()==GL_NO_ERROR);
        glDeleteFramebuffers(1,&target);
        glDeleteRenderbuffers(2,buffers);
    }
    eglMakeCurrent(d,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);
    eglDestroyContext(d,ctx);
    eglDestroySurface(d,surface);
    return pixels;
}

int main(){
    auto d=eglGetDisplay(EGL_DEFAULT_DISPLAY);
    assert(eglInitialize(d,nullptr,nullptr));
    auto a=render(d,true);
    auto b=render(d,false);
    eglTerminate(d);
    int different=0;
    for(int i=0;i<2*w*h;++i) for(int c=0;c<3;++c)
        if(std::abs(a[i*4+c]-b[i*4+c])>3) {++different; break;}
    printf("%d of %d pixels differ by more than 3 RGB levels\n",different,2*w*h);
    return different>2*w*h/100;
}
