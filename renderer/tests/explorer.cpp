#include "../explorer/motion.h"
#include "../multiview.h"
#include <cassert>
#include <cstdio>

int main(int argc,char** argv){
    assert(argc==2);
    voxy::Landscape land;
    assert(land.load(argv[1]));
    voxy::Motion motion;
    motion.position.y=land.floorAt(24,24)+2.25f;
    XrView eyes[2]{},local[2]{};
    for(int i=0;i<2;i++){
        eyes[i].pose.orientation={-sinf(.27f),0,0,cosf(.27f)};
        eyes[i].pose.position={i?.032f:-.032f,1.5f,0};
        eyes[i].fov={-.78f,.78f,.78f,-.78f};
    }
    motion.update(land,eyes,1,local);
    assert(std::abs(local[1].pose.position.x-local[0].pose.position.x-.064f)<.00001f);
    EGLDisplay display=eglGetDisplay(EGL_DEFAULT_DISPLAY);
    assert(eglInitialize(display,nullptr,nullptr));
    EGLint attrs[]={EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,EGL_RENDERABLE_TYPE,EGL_OPENGL_ES3_BIT,EGL_NONE};
    EGLConfig cfg;
    EGLint n;
    assert(eglChooseConfig(display,attrs,&cfg,1,&n) && n);
    EGLint dims[]={EGL_WIDTH,32,EGL_HEIGHT,32,EGL_NONE};
    auto surface=eglCreatePbufferSurface(display,cfg,dims);
    EGLint version[]={EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE};
    auto ctx=eglCreateContext(display,cfg,EGL_NO_CONTEXT,version);
    assert(eglMakeCurrent(display,surface,surface,ctx));
    {
        voxy::Stream stream;
        assert(land.build(stream));
        voxy::World world;
        voxy::Multiview target;
        GLuint color,atlas,read;
        glGenTextures(1,&color);
        glBindTexture(GL_TEXTURE_2D_ARRAY,color);
        glTexStorage3D(GL_TEXTURE_2D_ARRAY,1,GL_RGBA8,192,192,2);
        assert(target.attach(192,192,&color,1));
        glGenTextures(1,&atlas);
        glBindTexture(GL_TEXTURE_2D,atlas);
        std::vector<GLuint> pixels(80*16);
        for(unsigned i=0;i<pixels.size();i++) pixels[i]=0xffaaaa00|(i%16)*16;
        glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,80,16,0,GL_RGBA,GL_UNSIGNED_BYTE,pixels.data());
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
        std::string error;
        assert(world.init(atlas,error));
        assert(stream.drain(world,{1,int(motion.position.y)/16,1},256,64u<<20)>0);
        world.locate(motion.position);
        glBindFramebuffer(GL_FRAMEBUFFER,target.target(0));
        glViewport(0,0,192,192);
        glClear(GL_COLOR_BUFFER_BIT|GL_DEPTH_BUFFER_BIT);
        glEnable(GL_CULL_FACE);
        assert(voxy::World::draw(&world,local,1));
        glGenFramebuffers(1,&read);
        glBindFramebuffer(GL_FRAMEBUFFER,read);
        std::vector<GLuint> layers[2];
        for(int i=0;i<2;i++){
            glFramebufferTextureLayer(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,color,0,i);
            layers[i].resize(192*192);
            glReadPixels(0,0,192,192,GL_RGBA,GL_UNSIGNED_BYTE,layers[i].data());
            assert(std::count_if(layers[i].begin(),layers[i].end(),[](GLuint p){return p!=0;})>1000);
        }
        assert(glGetError()==GL_NO_ERROR && layers[0]!=layers[1]);
        printf("Explorer rendered %zu sections into two distinct views\n",stream.count());
        glDeleteFramebuffers(1,&read);
        glDeleteTextures(1,&color);
        glDeleteTextures(1,&atlas);
    }
    eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);
    eglDestroyContext(display,ctx);
    eglDestroySurface(display,surface);
    eglTerminate(display);
    motion.position.y=400; // A movement test above any generated cliff.
    motion.move={0,1};
    for(int i=1;i<=120;i++) motion.update(land,eyes,1+i*8333333LL,local);
    assert(std::abs(motion.position.z-21.5f)<.001f);
    motion.move={};
    motion.look={1,0};
    motion.update(land,eyes,1100000000,local);
    motion.update(land,eyes,1200000000,local);
    assert(std::abs(motion.yaw+.52359878f)<.0001f);
    motion.reset();
    float x=motion.position.x;
    for(auto& eye:eyes) eye.pose.position.x+=1;
    motion.update(land,eyes,2000000000,local);
    assert(motion.position.x==x);
    puts("Movement, snap latch and reference reset passed");
}
