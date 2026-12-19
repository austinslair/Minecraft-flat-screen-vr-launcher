#include <atomic>
#include <thread>
#include "../stream.h"
#include "../world.h"
#include "compat.h"
#include "pacing.h"
#include "../quest/scene.h"
#include "../menu.h"
#include <EGL/egl.h>
#include <cassert>
#include <cstdlib>
#include <cstdio>
#include <string>

// Simulate only the OpenXR runtime. All texture, draw and readback calls use GLES.
namespace {
enum Case { Normal, Hidden, HiddenDiscarded, TrackingLost, RightFailed, WaitFailed, BeginFailed,
            AcquireFailed, ImageFailed, ReleaseFailed, EndFailed, PreviousDiscarded };
Case scenario;
std::string calls;
uint32_t image;
XrTime tick;
GLuint textures[3];
XrSwapchain chain = reinterpret_cast<XrSwapchain>(3);
constexpr int size = 32;
}

XrResult xrWaitFrame(XrSession, const XrFrameWaitInfo*, XrFrameState* state) {
    calls += 'W';
    state->predictedDisplayTime = ++tick;
    state->shouldRender = scenario != Hidden && scenario != HiddenDiscarded;
    return scenario == WaitFailed ? XR_ERROR_SESSION_NOT_RUNNING : XR_SUCCESS;
}
XrResult xrBeginFrame(XrSession, const XrFrameBeginInfo*) {
    calls += 'B';
    if (scenario == PreviousDiscarded || scenario == HiddenDiscarded) return XR_FRAME_DISCARDED;
    return scenario == BeginFailed ? XR_ERROR_CALL_ORDER_INVALID : XR_SUCCESS;
}
XrResult xrLocateViews(XrSession, const XrViewLocateInfo* info, XrViewState* state,
                       uint32_t capacity, uint32_t* count, XrView* views) {
    calls += 'V';
    assert(capacity == 2 && info->displayTime == tick);
    *count = 2;
    if (scenario != TrackingLost)
        state->viewStateFlags = XR_VIEW_STATE_POSITION_VALID_BIT | XR_VIEW_STATE_ORIENTATION_VALID_BIT;
    for (int i=0;i<2;i++) {
        views[i].pose.orientation.w=1;
        views[i].fov={-.85f,.85f,.70f,-.70f};
    }
    views[0].pose.position.x = -0.032f;
    views[1].pose.position.x = 0.032f;
    return XR_SUCCESS;
}
XrResult xrAcquireSwapchainImage(XrSwapchain handle, const XrSwapchainImageAcquireInfo*, uint32_t* index) {
    calls += 'A';
    assert(handle == chain);
    *index = image = (image + 2) % 3;
    return scenario == AcquireFailed ? XR_ERROR_RUNTIME_FAILURE : XR_SUCCESS;
}
XrResult xrWaitSwapchainImage(XrSwapchain, const XrSwapchainImageWaitInfo*) {
    calls += 'I';
    return scenario == ImageFailed ? XR_ERROR_RUNTIME_FAILURE : XR_SUCCESS;
}
XrResult xrReleaseSwapchainImage(XrSwapchain, const XrSwapchainImageReleaseInfo*) {
    calls += 'R';
    return scenario == ReleaseFailed ? XR_ERROR_RUNTIME_FAILURE : XR_SUCCESS;
}
XrResult xrEndFrame(XrSession, const XrFrameEndInfo* end) {
    calls += 'E';
    assert(end->displayTime == tick);
    if (scenario == Normal || scenario == PreviousDiscarded || scenario == EndFailed) {
        assert(end->layerCount == 1);
        auto& pair = *reinterpret_cast<const XrCompositionLayerProjection*>(end->layers[0]);
        assert(pair.viewCount == 2);
        for (unsigned i = 0; i < 2; ++i) {
            const auto& eye = pair.views[i];
            assert(eye.subImage.swapchain == chain && eye.subImage.imageArrayIndex == i);
            assert(eye.pose.position.x == (i ? 0.032f : -0.032f));
        }
    } else assert(!end->layerCount && !end->layers);
    return scenario == EndFailed ? XR_ERROR_RUNTIME_FAILURE : XR_SUCCESS;
}

static bool draw(void*, unsigned eye, const XrView& view, XrTime time) noexcept {
    calls += eye ? '1' : '0';
    assert(time == tick && (view.pose.position.x > 0) == bool(eye));
    if (scenario == RightFailed && eye) return false;
    glEnable(GL_BLEND);
    glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
    glUniform2f(0, eye ? 0 : 1, eye ? 1 : 0);
    glDrawArrays(GL_TRIANGLES, 0, 3);
    // Deliberately leave dirty write state to detect cross-eye leakage.
    glColorMask(GL_FALSE, GL_FALSE, GL_FALSE, GL_FALSE);
    glEnable(GL_SCISSOR_TEST);
    glScissor(0, 0, 1, 1);
    return true;
}

static void run(voxy::Stereo& renderer, Case test, const char* order, bool success, bool visible) {
    scenario = test;
    calls.clear();
    bool submitted = true;
    auto status = renderer.frame(draw, nullptr, submitted);
    assert(calls == order && (status == XR_SUCCESS) == success && submitted == visible);
    assert(glGetError() == GL_NO_ERROR);
}

int main() {
    checkPacing();
    auto d = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    assert(eglInitialize(d, nullptr, nullptr));
    EGLint attribs[] = {EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT, EGL_NONE};
    EGLConfig cfg;
    EGLint count;
    assert(eglChooseConfig(d, attribs, &cfg, 1, &count) && count);
    EGLint version[] = {EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE};
    auto ctx = eglCreateContext(d, cfg, EGL_NO_CONTEXT, version);
    assert(eglMakeCurrent(d, EGL_NO_SURFACE, EGL_NO_SURFACE, ctx));
    checkDesktopInputs();

    auto program = glCreateProgram();
    auto attach = [&](GLenum stage, const char* source) {
        auto shader = glCreateShader(stage);
        glShaderSource(shader, 1, &source, nullptr);
        glCompileShader(shader);
        glAttachShader(program, shader);
        glDeleteShader(shader);
    };
    attach(GL_VERTEX_SHADER, R"(#version 310 es
    void main(){ gl_Position=vec4(gl_VertexID==1?3.0:-1.0,gl_VertexID==2?3.0:-1.0,0,1); })");
    attach(GL_FRAGMENT_SHADER, R"(#version 310 es
    precision highp float;
    layout(location=0) uniform vec2 color;
    out vec4 pixel;
    void main(){ pixel=vec4(color,0,0.5); })");
    glLinkProgram(program);
    GLint linked;
    glGetProgramiv(program, GL_LINK_STATUS, &linked);
    assert(linked);
    glUseProgram(program);
    glGenTextures(3, textures);
    for (auto id : textures) {
        glBindTexture(GL_TEXTURE_2D_ARRAY, id);
        glTexStorage3D(GL_TEXTURE_2D_ARRAY, 1, GL_RGBA8, size, size, 2);
    }
    {
        voxy::Stereo renderer;
        assert(renderer.attach(reinterpret_cast<XrSession>(1), reinterpret_cast<XrSpace>(2),
                               chain, size, size, textures, 3));
        GLuint read;
        glGenFramebuffers(1, &read);
        for (int i = 0; i < 120; ++i) {
            run(renderer, Normal, "WBVAI01RE", true, true);
            glBindFramebuffer(GL_FRAMEBUFFER, read);
            for (int eye = 0; eye < 2; ++eye) {
                glFramebufferTextureLayer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, textures[image], 0, eye);
                unsigned char rgba[4];
                glReadPixels(16, 16, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, rgba);
                assert(rgba[eye] >= 127 && rgba[eye] <= 128 && !rgba[1-eye] && !rgba[2]);
            }
        }
        {
            voxy::Menu menu;
            std::string error;
            assert(menu.init(error));
            GLuint game;
            glGenTextures(1,&game);
            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D,game);
            glTexStorage2D(GL_TEXTURE_2D,1,GL_RGBA8,2,1);
            voxy::Menu::Frame frame{menu,game,2,1};
            scenario=Normal;
            for(int channel=0;channel<3;++channel) {
                unsigned char pixels[8]{};
                pixels[channel]=pixels[4+channel]=255;
                glTexSubImage2D(GL_TEXTURE_2D,0,0,0,2,1,GL_RGBA,GL_UNSIGNED_BYTE,pixels);
                calls.clear();
                bool sent=false;
                assert(renderer.frame(voxy::Menu::draw,&frame,sent)==XR_SUCCESS && sent);
                assert(calls=="WBVAIRE");
                glBindFramebuffer(GL_FRAMEBUFFER,read);
                for(int eye=0;eye<2;++eye) {
                    glFramebufferTextureLayer(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,textures[image],0,eye);
                    unsigned char rgba[4]{};
                    glReadPixels(16,16,1,1,GL_RGBA,GL_UNSIGNED_BYTE,rgba);
                    assert(rgba[channel]==255 && rgba[(channel+1)%3]==0 && rgba[3]==255);
                    glReadPixels(16,1,1,1,GL_RGBA,GL_UNSIGNED_BYTE,rgba);
                    assert(rgba[channel]==0);
                }
            }
            assert(glIsTexture(game));
            glDeleteTextures(1,&game);
            glUseProgram(program);
            puts("Live menu texture changes reached both swapchain layers");
        }
        {
            Scene scene;
            assert(scene.init());
            scenario=Normal;
            // Two minutes of headset time at 120 Hz, no wall clock sleeps.
            const bool soak = std::getenv("VALLEY_SOAK") != nullptr;
            const int frames = soak ? 14400 : 18;
            const int interval = soak ? 60 : 1;
            XrTime base = tick;
            for(int frame=0;frame<frames;frame++){
                tick = base + frame/interval*500000000LL + (frame%interval)*500000000LL/interval;
                calls.clear();
                bool sent=false;
                assert(renderer.frame(Scene::draw,&scene,sent)==XR_SUCCESS && sent);
                assert(calls=="WBVAIRE");
                assert(scene.nextChunk==unsigned(8+frame/interval));
                if(frame%(4*interval)==0) scene.results(120,120);
                assert(glGetError()==GL_NO_ERROR);
                if(frame%interval) continue;
                glBindFramebuffer(GL_FRAMEBUFFER,read);
                for(int eye=0;eye<2;eye++){
                    glFramebufferTextureLayer(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,textures[image],0,eye);
                    unsigned char rgba[size*size*4];
                    glReadPixels(0,0,size,size,GL_RGBA,GL_UNSIGNED_BYTE,rgba);
                    int colored=0;
                    for(int k=0;k<size*size;k++)
                        if(rgba[4*k+1]>20 && rgba[4*k+1]<190) ++colored;
                    assert(colored>size*size/5);
                }
                assert(glGetError()==GL_NO_ERROR);
            }
            printf("Valley passed %d pairs with %u chunk replacements\n",frames,scene.nextChunk-8);
        }
        glUseProgram(program);
        glDeleteFramebuffers(1, &read);
        run(renderer, HiddenDiscarded, "WBE", true, false);
        run(renderer, Hidden, "WBE", true, false);
        run(renderer, TrackingLost, "WBVE", true, false);
        run(renderer, RightFailed, "WBVAI01RE", true, false);
        run(renderer, PreviousDiscarded, "WBVAI01RE", true, true);
        run(renderer, WaitFailed, "W", false, false);
        run(renderer, BeginFailed, "WB", false, false);
        run(renderer, AcquireFailed, "WBVAE", false, false);
        run(renderer, ImageFailed, "WBVAIE", false, false);
        run(renderer, ReleaseFailed, "WBVAI01RE", false, false);
        run(renderer, EndFailed, "WBVAI01RE", false, false);
    }
    for (auto id : textures) assert(glIsTexture(id));
    if(voxy::Multiview::supported()){
        voxy::Stereo stereo;
        assert(stereo.attach(reinterpret_cast<XrSession>(1), reinterpret_cast<XrSpace>(2),
                             chain,size,size,textures,3,true));
        GLuint atlas,read;
        glGenFramebuffers(1,&read);
        glGenTextures(1,&atlas);
        glBindTexture(GL_TEXTURE_2D,atlas);
        GLuint white=0xffffffff;
        glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA,1,1,0,GL_RGBA,GL_UNSIGNED_BYTE,&white);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
        voxy::World world;
        std::string error;
        if(!world.init(atlas,error)){fprintf(stderr,"%s\n",error.c_str());abort();}
        struct Vertex {float x,y,z; GLuint tint; float u,v; GLuint light,normal;};
        Vertex quad[4]{};
        for(int i=0;i<4;i++){
            quad[i]={i==1||i==2?.2f:-.2f,i>=2?.2f:-.2f,0,white,0,0,240,0};
        }
        assert(!world.upload(1,{},quad,sizeof(quad)-1));
        assert(world.upload(1,{0,0,-.5f},quad,sizeof(quad)));
        voxy::Bounds box{{0,0,0},{.01f,.01f,.01f}};
        voxy::Matrix view={1,0,0,0,0,1,0,0,0,0,1,0,0,0,0,1};
        voxy::Frustum left(view);
        view[12]=-.064f;
        voxy::Frustum right(view);
        assert(!left.sees(box,{1.02f,0,0}) && right.sees(box,{1.02f,0,0}));
        assert(!right.sees(box,{0,0,2}) && !left.sees(box,{0,0,-2}));
        scenario=Normal;
        for(int f=0;f<120;f++){
            calls.clear();
            bool sent=false;
            auto draw=[](void* w,const XrView (&views)[2],XrTime t) noexcept {
                calls+='M';
                return voxy::World::draw(w,views,t);
            };
            assert(stereo.frame(draw,&world,sent)==XR_SUCCESS && sent && calls=="WBVAIMRE");
            glBindFramebuffer(GL_FRAMEBUFFER,read);
            int center[2]{};
            for(int eye=0;eye<2;eye++){
                glFramebufferTextureLayer(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,textures[image],0,eye);
                unsigned char row[size*4];
                glReadPixels(0,size/2,size,1,GL_RGBA,GL_UNSIGNED_BYTE,row);
                for(int x=0;x<size;x++) if(row[x*4]>240) center[eye]+=x;
            }
            assert(glGetError()==GL_NO_ERROR && center[0]>center[1] && center[1]>0);
        }
        world.remove(1);
        voxy::Stream stream(sizeof(quad)*2);
        assert(!stream.offer({0,0,0},1,quad,sizeof quad,quad,sizeof(quad)-1));
        assert(stream.offer({-1,0,0},1,nullptr,0,quad,sizeof quad));
        assert(stream.offer({0,0,0},2,quad,sizeof quad));
        assert(stream.offer({0,0,0},1,nullptr,0));
        assert(!stream.offer({0,1,0},1,quad,sizeof quad));
        assert(stream.drain(world,{0,0,0},8,sizeof quad)==1 && stream.count()==1);
        assert(stream.drain(world,{0,0,0})==1 && stream.count()==2);
        assert(stream.offer({0,0,0},3,nullptr,0));
        assert(stream.drain(world,{0,0,0})==1 && stream.count()==1);
        assert(stream.offer({0,0,0},2,quad,sizeof quad));
        assert(stream.drain(world,{0,0,0})==0 && stream.count()==1);
        assert(stream.drain(world,{6,0,0})==0 && stream.count()==0);
        voxy::Stream concurrent;
        std::atomic<int> finished{0};
        auto producer=[&](int x){
            for(int revision=1;revision<=500;revision++)
                for(int z=-3;z<=3;z++)
                    assert(concurrent.offer({x,0,z},revision,quad,sizeof quad));
            ++finished;
        };
        std::thread a(producer,-1),b(producer,1);
        while(finished<2) assert(concurrent.drain(world,{0,0,0},2)>=0);
        a.join();
        b.join();
        assert(concurrent.drain(world,{0,0,0},16)>=0);
        assert(concurrent.count()==14);
        assert(concurrent.drain(world,{6,0,0})==0 && concurrent.count()==7);
        assert(concurrent.drain(world,{7,0,0})==0 && concurrent.count()==0);
        puts("Stream passed concurrent replacements, revision checks and boundary eviction");
        glDeleteFramebuffers(1,&read);
        glDeleteTextures(1,&atlas);
        puts("Multiview passed 120 single-pass pairs with stereo disparity");
    } else puts("GL_OVR_multiview2 unavailable, skipped multiview");
    glDeleteTextures(3, textures);
    glDeleteProgram(program);
    eglMakeCurrent(d, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    eglDestroyContext(d, ctx);
    eglTerminate(d);
    puts("Stereo checks passed: 120 pairs, 3 images, 11 lifecycle cases");
}
