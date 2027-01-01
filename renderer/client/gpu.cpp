#include <string>
#include <cstring>
#include <jni.h>
#include <EGL/egl.h>
#include <GLES3/gl31.h>
#include <memory>
#include <mutex>
#include <shared_mutex>
#include <atomic>
#include <array>
#include <cstdio>
#include <thread>
#include <chrono>
#include <deque>
#include <climits>
#include <limits>

#include <android/native_window_jni.h>
#include "attach.h"
// Forge keeps libraries apart from the game, and there a library cannot find QuestLoop by its name.
// So it introduces itself, see Gles.loop. Null with an exception when it has not.
static jclass questLoop(JNIEnv* env){
    auto gles=env->FindClass("dev/voxyquest/runtime/Gles");
    auto field=gles?env->GetStaticFieldID(gles,"loop","Ljava/lang/Class;"):nullptr;
    return field?static_cast<jclass>(env->GetStaticObjectField(gles,field)):nullptr;
}
#include "flat_power.h"
#ifdef VOXY_XR
#include "../quest/session.h"
#endif
// Set by glbridge.cpp when a mod changed OpenGL state behind DrawState's back.
extern bool foreignState,foreignCode;
namespace {
struct Context;
thread_local Context* current=nullptr;
std::mutex displayLock;
std::atomic_int detachState{0};
// Flat Android windows can disappear independently of the OpenXR activity.
std::atomic_bool flatHidden{false},flatReplacement{false};
std::atomic_bool vrRequest{false};
bool simulating=false; // Emulator only. See simulated_xr.h.
// The player's VSync option. Minecraft may set it before a surface exists.
std::atomic_int swapInterval{1};
ANativeWindow* replacement=nullptr;
ANativeWindow* output=nullptr;
FlatPower flatPower;
#ifdef VOXY_BENCH
bool benchWindowFrame(GLuint texture,int width,int height); // See bench_xr.h.
#endif
std::mutex inputLock;
std::deque<jint> events;
struct VertexStream {
    // The pinned client's single interleaved stream fits the ES 3 minimum.
    jint layout[16*4]{};
    int count=0,stride=0;
    GLuint vao=0;
    void bind(GLuint buffer,GLintptr offset){
        if(vao){
            glBindVertexBuffer(0,buffer,offset,stride);
            return;
        }
        glBindBuffer(GL_ARRAY_BUFFER,buffer);
        for(int i=0;i<count;i++){
            const auto* a=layout+4*i;
            auto ptr=reinterpret_cast<const void*>(offset+a[3]);
            if(!a[2] && a[1]!=GL_FLOAT) glVertexAttribIPointer(i,a[0],a[1],stride,ptr);
            else glVertexAttribPointer(i,a[0],a[1],a[2],stride,ptr);
        }
    }
    void setup(GLuint buffer,int step,GLintptr offset,const jint* words,int n){
        // The Quest compositor binds a different VAO after each pair.
        if(vao) glBindVertexArray(vao);
        for(int i=count;i<n;i++) glEnableVertexAttribArray(i);
        for(int i=n;i<count;i++) glDisableVertexAttribArray(i);
        if(count!=n || std::memcmp(layout,words,n*4*sizeof(jint))!=0){
            count=n;
            std::memcpy(layout,words,n*4*sizeof(jint));
            if(vao) for(int i=0;i<n;i++){
                const auto* a=layout+4*i;
                glVertexAttribBinding(i,0);
                if(!a[2] && a[1]!=GL_FLOAT) glVertexAttribIFormat(i,a[0],a[1],a[3]);
                else glVertexAttribFormat(i,a[0],a[1],a[2],a[3]);
            }
        }
        stride=step;
        bind(buffer,offset);
    }
};
// Only cache bindings made by this GLES context. OpenXR uses the same
// context to copy both eyes, so it invalidates this state before taking over.
struct DrawState {
    struct Range { GLuint buffer=0; GLintptr offset=0; GLsizeiptr bytes=0; };
    Range ranges[24]{};
    struct Unit { GLenum target=0; GLuint texture=0,sampler=0; };
    Unit units[16]{};
    int active=-1,program=-1,cull=-1,test=-1,src=-2,dst=-1,srcA=-1,dstA=-1;
    int rgb=-1,alpha=-1,depth=-1,width=-1,height=-1;
    // Passes leave their target bound. Unbinding between passes to the same
    // target makes a tiled GPU store and reload the whole image each time.
    static constexpr GLuint unknown=~0u;
    GLuint readFb=unknown,drawFb=unknown;
    int clipping=-1;
    GLint clip[4]={-1,-1,-1,-1};
    void framebuffer(GLenum point,GLuint id){
        bool read=point!=GL_DRAW_FRAMEBUFFER,draw=point!=GL_READ_FRAMEBUFFER;
        if((!read || readFb==id) && (!draw || drawFb==id)) return;
        glBindFramebuffer(point,id);
        if(read) readFb=id;
        if(draw) drawFb=id;
    }
    // Deleting a bound framebuffer makes GLES bind zero in its place.
    void deleted(GLuint id){
        if(readFb==id) readFb=0;
        if(drawFb==id) drawFb=0;
    }
    void unclip(){
        if(clipping!=0){glDisable(GL_SCISSOR_TEST);clipping=0;}
    }
    void scissor(GLint x,GLint y,GLint w,GLint h){
        if(clipping!=1){glEnable(GL_SCISSOR_TEST);clipping=1;}
        if(clip[0]!=x || clip[1]!=y || clip[2]!=w || clip[3]!=h){
            glScissor(x,y,w,h);
            clip[0]=x;clip[1]=y;clip[2]=w;clip[3]=h;
        }
    }
    void masks(int color,int a,int z){
        if(rgb!=color || alpha!=a){
            rgb=color;alpha=a;
            glColorMask(color,color,color,a);
        }
        if(depth!=z){depth=z;glDepthMask(z);}
    }
    void pipeline(int id,int faces,int color,int a,int z,int compare,int s,int d,int sa,int da){
        if(program!=id){program=id;glUseProgram(id);}
        if(cull!=faces){
            cull=faces;
            if(faces) glEnable(GL_CULL_FACE);else glDisable(GL_CULL_FACE);
        }
        masks(color,a,z);
        if(test!=compare){
            if(compare){
                if(test<=0) glEnable(GL_DEPTH_TEST);
                glDepthFunc(compare);
            }else glDisable(GL_DEPTH_TEST);
            test=compare;
        }
        if(s<0){
            if(src!=-1) glDisable(GL_BLEND);
        }else{
            if(src<0) glEnable(GL_BLEND);
            if(src!=s || dst!=d || srcA!=sa || dstA!=da)
                glBlendFuncSeparate(s,d,sa,da);
        }
        src=s;dst=d;srcA=sa;dstA=da;
    }
    // A shader reads its blocks in steps of 16 bytes, and Minecraft's often end in between, like the
    // 8 bytes for the sky in 26.4. Reading more than it was given may crash a driver. See GPU(buffer).
    static constexpr GLsizeiptr whole(GLsizeiptr bytes){return (bytes+15)/16*16;}
    void uniform(GLuint block,GLuint id,GLintptr offset,GLsizeiptr bytes){
        bytes=whole(bytes);
        if(block<24){
            auto& r=ranges[block];
            if(r.buffer==id && r.offset==offset && r.bytes==bytes) return;
            r={id,offset,bytes};
        }
        glBindBufferRange(GL_UNIFORM_BUFFER,block,id,offset,bytes);
    }
    void select(int slot){
        if(active!=slot){glActiveTexture(GL_TEXTURE0+slot);active=slot;}
    }
    void texture(int slot,GLenum target,GLuint id,GLuint sampler){
        if(unsigned(slot)>=16){
            select(slot);
            glBindTexture(target,id);
            glBindSampler(slot,sampler);
            return;
        }
        auto& u=units[slot];
        if(u.target!=target || u.texture!=id){
            select(slot);
            glBindTexture(target,id);
        }
        if(!u.target || u.sampler!=sampler) glBindSampler(slot,sampler);
        u={target,id,sampler};
    }
    void scratch(){
        // Texture creation and uploads use unit zero outside render passes.
        select(0);
        units[0]={};
    }
};
}
#include "terrain.h"
#include "packs.h"
#include "shadow.h"
static std::shared_mutex building;
static Terrain* builders=nullptr; // Where other threads leave sections they prepared.
namespace {
struct Context {
    DrawState state;
    VertexStream stream;
    FrameClock clock;
    Capabilities caps;
    Stream transient;
    BufferPool pool;
    Terrain terrain;
    Packs packs;
    EGLDisplay display=EGL_NO_DISPLAY;
    EGLContext context=EGL_NO_CONTEXT;
    EGLSurface surface=EGL_NO_SURFACE;
    EGLConfig config{};
    bool detached=false;
    int interval=-1; // Belongs to the surface, so replacing it resets this.
    // Immutable texture storage lets us reuse complete framebuffer combinations.
    // Keep a bounded cache per context, invalidated before texture names recycle.
    struct Target { GLuint fb=0,color=0,depth=0; GLint cm=0,dm=0; };
    Target targets[64]{};
    unsigned nextTarget=0;
    struct List{static constexpr GLuint STALE=~0u;GLuint texture=0,buffer=0;GLenum format=0;};
    std::array<List,16> lists{};
    unsigned nextList=0;
    // The driver may have moved what is in this buffer, or it is gone.
    void unlist(GLuint buffer){for(auto& l:lists) if(l.buffer==buffer && l.texture) l.buffer=List::STALE;}
    GLuint bindTarget(GLenum point,GLuint color,GLuint depth,GLint cm,GLint dm){
        for(const auto& t:targets){
            if(t.fb && t.color==color && t.depth==depth && t.cm==cm && t.dm==dm){
                state.framebuffer(point,t.fb);
                return t.fb;
            }
        }
        GLuint fb=0;
        drain();
        glGenFramebuffers(1,&fb);
        if(!fb) return 0;
        state.framebuffer(point,fb);
        if(color) glFramebufferTexture2D(point,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,color,cm);
        if(depth) glFramebufferTexture2D(point,GL_DEPTH_ATTACHMENT,GL_TEXTURE_2D,depth,dm);
        if(glCheckFramebufferStatus(point)!=GL_FRAMEBUFFER_COMPLETE || glGetError()){
            glDeleteFramebuffers(1,&fb);
            state.deleted(fb);
            return 0;
        }
        for(;;){
            // Never evict the other target of a copy that is being set up.
            auto& t=targets[nextTarget++%64];
            if(t.fb && (t.fb==state.readFb || t.fb==state.drawFb)) continue;
            if(t.fb) glDeleteFramebuffers(1,&t.fb);
            t={fb,color,depth,cm,dm};
            return fb;
        }
    }
    // Once per presented frame, or per pair of eyes.
    void endFrame(){
        clock.end();
        terrain.collect(clock);
        packs.collect(clock,terrain.sections);
        if(clock.now%256==0){
            pool.trim(clock);
            transient.trim(clock);
            terrain.trim();
        }
    }
    void forgetTexture(GLuint id){
        for(auto& t:targets) if(t.fb && (t.color==id || t.depth==id)){
            glDeleteFramebuffers(1,&t.fb);
            state.deleted(t.fb);
            t={};
        }
    }
    bool changeSurface(ANativeWindow* window){
        const EGLint size[]={EGL_WIDTH,16,EGL_HEIGHT,16,EGL_NONE};
        auto next=window ? eglCreateWindowSurface(display,config,window,nullptr)
                         : eglCreatePbufferSurface(display,config,size);
        if(!next) return false;
        if(!eglMakeCurrent(display,next,next,context)){
            eglDestroySurface(display,next);
            return false;
        }
        eglDestroySurface(display,surface);
        surface=next;
        interval=-1;
        detached=!window;
        waiting=false;
        return true;
    }
    bool waiting=false; // Started without a window. The next one that Android gives is taken in present.
    bool start(){
        display=eglGetDisplay(EGL_DEFAULT_DISPLAY);
        if(!display || !eglInitialize(display,nullptr,nullptr) || !eglBindAPI(EGL_OPENGL_ES_API)) return false;
        const EGLint attrs[]={EGL_SURFACE_TYPE,EGL_WINDOW_BIT|EGL_PBUFFER_BIT,EGL_RENDERABLE_TYPE,EGL_OPENGL_ES3_BIT,
            // Without sizes EGL sorts the shallowest format first, often RGB565.
            EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_ALPHA_SIZE,8,EGL_NONE};
        EGLint count=0;
        if(!eglChooseConfig(display,attrs,&config,1,&count) || count!=1) return false;
        const EGLint version[]={EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE};
        context=eglCreateContext(display,config,EGL_NO_CONTEXT,version);
        if(!context) return false;
        // Loading takes a while. Android may have hidden the window since, or made another one.
        std::lock_guard<std::mutex> lock(displayLock);
        if(!output) return false;
        if(replacement){
            ANativeWindow_release(output);
            output=replacement;replacement=nullptr;
            flatReplacement=false;
        }
        if(!flatHidden) surface=eglCreateWindowSurface(display,config,output,nullptr);
        if(!surface || !eglMakeCurrent(display,surface,surface,context)){
            if(surface) eglDestroySurface(display,surface);
            eglGetError();
            const EGLint size[]={EGL_WIDTH,16,EGL_HEIGHT,16,EGL_NONE};
            surface=eglCreatePbufferSurface(display,config,size);
            waiting=true;
        }
        return surface && (!waiting || eglMakeCurrent(display,surface,surface,context));
    }
    // Asking for errors after every call kept the driver busy hundreds of times per
    // frame. The headset asks during one frame in 64. The emulator tests always ask.
    bool checking() const {
#ifdef __aarch64__
        return clock.now%64==0;
#else
        return true;
#endif
    }
    static void drain(){while(glGetError()!=GL_NO_ERROR){}}
    GLenum error() const {return checking()?glGetError():GLenum(GL_NO_ERROR);}
    // Put back everything a mod may have changed and DrawState does not track.
    void settle(){
        if(foreignCode && checking()) drain(); // Not ours to report.
        if(!foreignState) return;
        foreignState=false;
        glDisable(GL_STENCIL_TEST);
        glDisable(GL_POLYGON_OFFSET_FILL);
        glDisable(GL_RASTERIZER_DISCARD);
        glFrontFace(GL_CCW);
        glCullFace(GL_BACK);
        glBlendEquation(GL_FUNC_ADD);
        glBindBuffer(GL_PIXEL_UNPACK_BUFFER,0);
        glBindBuffer(GL_PIXEL_PACK_BUFFER,0);
        for(GLenum name:{GL_UNPACK_ROW_LENGTH,GL_UNPACK_SKIP_ROWS,GL_UNPACK_SKIP_PIXELS,GL_UNPACK_IMAGE_HEIGHT,GL_UNPACK_SKIP_IMAGES,
            GL_PACK_ROW_LENGTH,GL_PACK_SKIP_ROWS,GL_PACK_SKIP_PIXELS}) glPixelStorei(name,0);
        glBindVertexArray(stream.vao);
        state={};
    }
    ~Context(){
        {std::unique_lock<std::shared_mutex> lock(building);builders=nullptr;}
        current=nullptr;
        if(!display) return;
        if(context && eglGetCurrentContext()==context)
            eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);
        if(context) eglDestroyContext(display,context);
        if(surface) eglDestroySurface(display,surface);
        eglTerminate(display);
    }
};
}
namespace {
// Draw a list of commands the cheapest way this driver has.
void drawMany(Context& c,GLenum mode,GLenum type,int bytes,const Terrain::Command* list,int n){
    auto& t=c.terrain;
    int use=t.indirect && n>=8?t.method<0?t.trials&1:t.method:0;
    auto start=std::chrono::steady_clock::now();
    if(use){
        GLuint id=0;
        GLintptr at=0;
        if(c.transient.push(c.caps,c.clock,list,n*sizeof(*list),4,id,at)){
            glBindBuffer(GL_DRAW_INDIRECT_BUFFER,id);
            c.caps.multiIndirect(mode,type,reinterpret_cast<const void*>(at),n,sizeof(*list));
            glBindBuffer(GL_DRAW_INDIRECT_BUFFER,0);
        }else use=0;
    }
    t.calls+=use?1:n;
    if(!use) for(int i=0;i<n;i++)
        c.caps.drawBase(mode,list[i].count,type,reinterpret_cast<const void*>(intptr_t(list[i].first)*bytes),list[i].base);
    if(t.indirect && t.method<0 && n>=8){
        double ns=std::chrono::duration<double,std::nano>(std::chrono::steady_clock::now()-start).count();
        // The first calls include one-time work in the driver.
        if(++t.trials>40){t.cost[use]+=ns;t.drawn[use]+=n;}
        if(t.trials>=440 && t.drawn[0] && t.drawn[1])
            t.method=t.cost[1]/t.drawn[1]<t.cost[0]/t.drawn[0];
    }
}
// Some drivers list indirect draws and then draw them wrongly. Draw two shapes from
// one command list and look at the picture before trusting it with the world.
bool testIndirect(Context& c){
    auto shader=[](GLenum type,const char* text){
        GLuint id=glCreateShader(type);
        glShaderSource(id,1,&text,nullptr);
        glCompileShader(id);
        return id;
    };
    GLuint vs=shader(GL_VERTEX_SHADER,"#version 310 es\nlayout(location=0) in vec4 a;void main(){gl_Position=vec4(a.xy,0.0,1.0);}");
    GLuint fs=shader(GL_FRAGMENT_SHADER,"#version 310 es\nprecision mediump float;out vec4 c;void main(){c=vec4(1.0);}");
    GLuint program=glCreateProgram(),texture=0,fb=0,buffers[2]{};
    glAttachShader(program,vs);glAttachShader(program,fs);glLinkProgram(program);
    glDeleteShader(vs);glDeleteShader(fs);
    glGenTextures(1,&texture);
    glBindTexture(GL_TEXTURE_2D,texture);
    glTexStorage2D(GL_TEXTURE_2D,1,GL_RGBA8,4,1);
    glGenFramebuffers(1,&fb);
    glBindFramebuffer(GL_FRAMEBUFFER,fb);
    glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,texture,0);
    glViewport(0,0,4,1);
    glDisable(GL_SCISSOR_TEST);glDisable(GL_CULL_FACE);glDisable(GL_DEPTH_TEST);glDisable(GL_BLEND);
    const float black[4]{};
    glClearBufferfv(GL_COLOR,0,black);
    // Each quad covers one pixel, the first and the third.
    const float points[]={0,0,0,0, -1,-1,0,0,-.5f,-1,0,0,-.5f,1,0,0,-1,1,0,0, 0,-1,0,0,.5f,-1,0,0,.5f,1,0,0,0,1,0,0};
    const GLushort index[]={0,0,0,0,1,2,2,3,0};
    glBindVertexArray(c.stream.vao);
    glGenBuffers(2,buffers);
    glBindBuffer(GL_ARRAY_BUFFER,buffers[0]);
    glBufferData(GL_ARRAY_BUFFER,sizeof(points),points,GL_STATIC_DRAW);
    glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,buffers[1]);
    glBufferData(GL_ELEMENT_ARRAY_BUFFER,sizeof(index),index,GL_STATIC_DRAW);
    GLuint vao=0;
    glGenVertexArrays(1,&vao);
    glBindVertexArray(vao);
    glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,buffers[1]);
    glEnableVertexAttribArray(0);
    glVertexAttribPointer(0,4,GL_FLOAT,GL_FALSE,16,nullptr);
    glUseProgram(program);
    const Terrain::Command list[]={{6,1,3,1,0},{6,1,3,5,0}};
    GLuint id=0;
    GLintptr at=0;
    unsigned char pixels[16]{};
    bool ok=c.transient.push(c.caps,c.clock,list,sizeof(list),4,id,at);
    if(ok){
        glBindBuffer(GL_DRAW_INDIRECT_BUFFER,id);
        c.caps.multiIndirect(GL_TRIANGLES,GL_UNSIGNED_SHORT,reinterpret_cast<const void*>(at),2,sizeof(*list));
        glBindBuffer(GL_DRAW_INDIRECT_BUFFER,0);
        glReadPixels(0,0,4,1,GL_RGBA,GL_UNSIGNED_BYTE,pixels);
        ok=pixels[0]==255 && !pixels[4] && pixels[8]==255 && !pixels[12];
    }
    ok=glGetError()==GL_NO_ERROR && ok;
    while(glGetError()!=GL_NO_ERROR){}
    glBindVertexArray(c.stream.vao);
    glBindBuffer(GL_ARRAY_BUFFER,0);
    glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,0);
    glUseProgram(0);
    glBindFramebuffer(GL_FRAMEBUFFER,0);
    glBindTexture(GL_TEXTURE_2D,0);
    glDeleteVertexArrays(1,&vao);
    glDeleteBuffers(2,buffers);
    glDeleteFramebuffers(1,&fb);
    glDeleteTextures(1,&texture);
    glDeleteProgram(program);
    return ok;
}
}
// For mods that hand over a whole list of draws, such as Sodium. See glbridge.cpp.
// For the note of a crash in the driver. It works on a frame long after the calls for it.
namespace {
struct Trace {int width=0,height=0;double swap=0;bool swapping=false;} trace;
}
int rendererNote(char* out,int room){
    if(!current) return 0;
    auto& t=current->terrain;
    int arenas=0;
    for(auto& a:t.arenas) arenas+=a && a->memory.id;
    const int n=std::snprintf(out,size_t(room),"Frame %llu, %d not finished, %s, window %dx%d, last one took %.1f ms to hand over\n"
        "%d shared buffers, %d lists, %zu sections, %llu land draws since the last look, program %d\n",
        (unsigned long long)current->clock.now,int(current->clock.fences.size()),trace.swapping?"handing over":"drawing",trace.width,trace.height,trace.swap,
        arenas,int(current->packs.packs.size()),t.sections.size(),(unsigned long long)t.calls,current->state.program);
    return n<0?0:n;
}
bool drawBatch(GLenum mode,const GLsizei* count,GLenum type,const void* const* first,GLsizei n,const GLint* base){
    if(!current || !current->terrain.indirect || current->terrain.method==0) return false;
    int bytes=type==GL_UNSIGNED_INT?4:type==GL_UNSIGNED_SHORT?2:1;
    static std::vector<Terrain::Command> list;
    list.clear();
    for(GLsizei i=0;i<n;i++) if(count[i]>0)
        list.push_back({GLuint(count[i]),1,GLuint(reinterpret_cast<uintptr_t>(first[i])/bytes),base[i],0});
    if(!list.empty()) drawMany(*current,mode,type,bytes,list.data(),int(list.size()));
    return true;
}
#define GPU(name) Java_dev_voxyquest_runtime_Gles_##name
namespace {
// The other eye, and the next frame while nothing changed, draw the same commands.
// They leave a block of margin, so moving half a block does not matter.
struct Ready {
    int id=0,part=-1;
    bool facing=false;
    float far=0;
    double x=0,y=0,z=0;
    GLuint index=0;
    int bytes=0;
    struct Part {int arena,from,n;};
    std::vector<Part> parts;
    // Which commands belong to one section, and where that is.
    std::vector<Terrain::Place> places;
    std::vector<Terrain::Command> commands;
    // Sections that draw from a list of packs.h, ordered by the buffers and the place in them.
    struct Packed {int arena,block;GLuint first,n;float x,y,z;int id=-1;bool filler=false;};
    std::vector<Packed> packed;
    unsigned sets=0; // Whose lists it uses, and how those were.
    uint64_t epoch[Packs::SETS]{};
    int left=0; // Lists that had to wait.
    uint64_t frame=0;
};
Ready lists[8];
// Nine numbers per draw: section, index buffer, index bytes, first index, count and
// the four values of its table entry. Ordered draws are transparent and keep their order.
// The id names this list, or is zero. Then the eye, in the world or relative to it like the table. A negative margin draws all sides.
// Part 0 is what needs no test for holes and part 1 the rest. Part -1 is everything. Beyond the
// far distance, in blocks, leaves have no holes. Zero means they always have. The last value
// is the whole matrix from positions relative to the eye to the screen, or null.
template<class Read> bool drawSections(Read read,jint size,jint id,jint mode,jint stride,jint block,bool ordered,
                                       double x,double y,double z,float margin,bool relative,int part,float far,const float* seen){
    constexpr int N=9;
    auto& t=current->terrain;
    auto& caps=current->caps;
    auto& packs=current->packs;
    const Terrain::View view(seen);
    const bool facing=margin>=0 && current->state.cull==1;
    const bool detail=far<=0 || margin<0; // Below zero keeps every section as it is, to compare.
    far=std::abs(far);
    auto select=[&](Terrain::Arena& a){
        GLuint table=t.table(caps,current->clock,a);
        if(!table) return false;
        current->stream.bind(a.memory.id,0);
        current->state.uniform(block,table,0,Terrain::SLOTS*sizeof(Terrain::Entry));
        return true;
    };
    static int next=0;
    auto draw=[&](Ready& r){
        const GLenum type=r.bytes==2?GL_UNSIGNED_SHORT:GL_UNSIGNED_INT;
        static std::vector<Terrain::Command> shown;
        uint64_t triangles=0;
        size_t place=0;
        const double ox=relative?0:x,oy=relative?0:y,oz=relative?0:z;
        size_t pack=0;
        for(auto& p:r.parts){
            if(!select(*t.arenas[p.arena])) return false;
            int block=-1;
            shown.clear();
            auto flush=[&]{
                if(!shown.empty()) drawMany(*current,mode,GL_UNSIGNED_INT,4,shown.data(),int(shown.size()));
                shown.clear();
            };
            // A small gap of sections out of view costs the GPU less than another call costs the
            // processor. So go on over it, if what lies in it is known.
            constexpr GLuint BRIDGE=1536;
            GLuint end=0,gap=0;
            for(;pack<r.packed.size() && r.packed[pack].arena==p.arena;pack++){
                const auto& s=r.packed[pack];
                const bool hidden=s.filler || !view.sees(float(s.x-ox),float(s.y-oy),float(s.z-oz));
                if(s.block!=block){
                    if(hidden) continue;
                    flush();
                    block=s.block;
                    glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,current->packs.blocks[block]->memory.id);
                }
                const bool next=!shown.empty() && s.first==end;
                if(hidden){
                    if(next){gap+=s.n;end+=s.n;}
                    continue;
                }
                if(next && gap<=BRIDGE){shown.back().count+=gap+s.n;triangles+=(gap+s.n)/3;}
                else{shown.push_back({s.n,1,s.first,0,0});triangles+=s.n/3;}
                gap=0;end=s.first+s.n;
            }
            flush();
            for(int at=p.from;at<p.from+p.n;place++){
                auto& s=r.places[place];
                if(view.sees(float(s.x-ox),float(s.y-oy),float(s.z-oz)))
                    shown.insert(shown.end(),r.commands.begin()+at,r.commands.begin()+s.to);
                at=s.to;
            }
            if(shown.empty()) continue;
            for(auto& c:shown) triangles+=c.count/3;
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,r.index);
            drawMany(*current,mode,type,r.bytes,shown.data(),int(shown.size()));
        }
        t.triangles[0]+=triangles;
        if(r.part==1) t.triangles[1]+=triangles;
        return true;
    };
    auto valid=[&](const Ready& r){
        for(int i=0;i<Packs::SETS;i++) if((r.sets>>i&1) && r.epoch[i]!=packs.epoch[i]) return false;
        return true;
    };
    if(id && !ordered) for(auto& r:lists)
        if(r.id==id && r.part==part && r.facing==facing && valid(r) && (!r.left || part==1 || r.frame==current->clock.now) && std::abs(r.far-far)<=far*.15f && (!facing || (!relative && std::abs(x-r.x)<.5 && std::abs(y-r.y)<.5 && std::abs(z-r.z)<.5))) return draw(r);
    static std::vector<jint> kept;
    kept.resize(size);
    if(!read(kept.data())) return false;
    const jint* all=kept.data();
    for(auto& a:t.arenas){a->commands.clear();a->places.clear();}
    // Part 1 has to use the same lists as part 0, so only the call before it makes new ones.
    const bool group=packs.on && !ordered && !relative && facing;
    static std::vector<int> used; // The lists of packs.h that are in this one.
    used.clear();
    const uint32_t turn=++packs.turns;
    int left=0;
    unsigned sets=0;
    auto whole=[&](const Terrain::Section& s,const jint* d){return s.sides.split && !d[3] && GLuint(d[4])==s.sides.first[Terrain::GROUPS]*6;};
    if(group && part!=1){
        packs.search++;
        packs.stand(x,y,z,margin,far,facing,detail);
        for(int i=0;i<size;i+=N){
            const jint* d=all+i;
            if(d[0]<0 || d[0]>=int(t.sections.size()) || t.sections[d[0]].arena<0) return false;
            auto& s=t.sections[d[0]];
            if(!whole(s,d)) continue;
            s.x=d[5];s.y=d[6];s.z=d[7];
            bool good=s.packed && s.fit && s.stood==packs.stands;
            if(s.packed && s.stood!=packs.stands){
                const float eye[3]={float(x-s.x),float(y-s.y),float(z-s.z)};
                good=Packs::fits(s,s.made,eye,packs.stood.margin+Packs::STEP,far,facing,detail);
                s.stood=packs.stands;
            }
            packs.ask(current->clock,t.sections,d[0],part==0?Packs::PARTS:Packs::WHOLE,good);
        }
        left=packs.work(caps,current->clock,t,part==0?Packs::PARTS:Packs::WHOLE,x,y,z,margin,far,facing,detail);
    }
    for(int i=0;i<size;i+=N){
        const jint* d=all+i;
        if(d[0]<0 || d[0]>=int(t.sections.size()) || t.sections[d[0]].arena<0) return false;
        auto& s=t.sections[d[0]];
        auto& a=*t.arenas[s.arena];
        Terrain::Entry next;
        std::memcpy(next.v,d+5,sizeof(next.v));
        if(a.table[s.slot]!=next){a.table[s.slot]=next;a.dirty=true;}
        if(ordered) continue;
        double where[3]={double(next.v[0]),double(next.v[1]),double(next.v[2])};
        if(relative) for(int k=0;k<3;k++){float v;std::memcpy(&v,next.v+k,4);where[k]=v;}
        struct Mark { // Runs however this section's turn ends.
            Terrain::Arena& a;const double* at;
            ~Mark(){
                int to=int(a.commands.size());
                if(to>(a.places.empty()?0:a.places.back().to)) a.places.push_back({to,at[0],at[1],at[2]});
            }
        } mark{a,where};
        const bool known=whole(s,d);
        if(part==0 && !(known && s.sides.looks)) continue;
        if(!known || (!facing && part<0)){
            a.commands.push_back({GLuint(d[4]),1,GLuint(d[3]),GLint(s.at/stride),0});
            continue;
        }
        float eye[3];
        if(relative){
            std::memcpy(eye,next.v,sizeof(eye));
            for(auto& v:eye) v=-v;
        }else{eye[0]=float(x-next.v[0]);eye[1]=float(y-next.v[1]);eye[2]=float(z-next.v[2]);}
        if(group && s.packed && (s.checked==packs.search?s.fit:Packs::fits(s,s.made,eye,margin,far,facing,detail))){
            auto& p=packs.packs[s.pack];
            sets|=1u<<Packs::set(p.key);
            s.listed=turn;
            if(p.listed!=turn){p.listed=turn;used.push_back(s.pack);}
            continue;
        }
        Packs::runs(s,Packs::state(s,eye,margin,far,facing,detail),part,[&](GLuint first,GLuint n,bool simple){
            // Counting from its own start keeps the indices inside what the game prepared.
            if(simple) a.commands.push_back({n*6,1,0,GLint(s.vertex+first*4),0});
            else a.commands.push_back({n*6,1,first*6,GLint(s.vertex),0});
        });
    }
    if(ordered){
        // Join neighbours that use the same buffers. One call keeps their order.
        static std::vector<Terrain::Command> run;
        run.clear();
        int arena=-1,bytes=0;
        GLuint index=0;
        auto flush=[&]{
            if(!run.empty()) drawMany(*current,mode,bytes==2?GL_UNSIGNED_SHORT:GL_UNSIGNED_INT,bytes,run.data(),int(run.size()));
            run.clear();
        };
        // Far water is flat, so its sections do not cover each other. Those in a row are drawn
        // one shared buffer after the other instead of changing buffers for each.
        static std::vector<std::vector<Terrain::Command>> flat;
        flat.resize(t.arenas.size());
        static std::vector<int> used;
        static std::vector<Ready::Packed> water;
        static std::vector<Terrain::Command> joined;
        const bool group=packs.on && !relative && margin>=0 && current->state.cull==1;
        int height=INT_MIN;
        // Only copies far away leave out what is under the surface, and only from above.
        auto above=[&](const Terrain::Section& s,const jint* d){return s.sides.far && y-d[6]>=16;};
        if(group){
            packs.search++;
            for(int i=0;i<size;i+=N){
                const jint* d=all+i;
                auto& s=t.sections[d[0]];
                if(!above(s,d)) continue;
                s.x=d[5];s.y=d[6];s.z=d[7];
                const float eye[3]={float(x-s.x),float(y-s.y),float(z-s.z)};
                packs.ask(current->clock,t.sections,d[0],Packs::WATER,s.packed && Packs::fitsWater(s,eye,margin,far,detail));
            }
            packs.work(caps,current->clock,t,Packs::WATER,x,y,z,margin,far,false,detail);
        }
        auto spread=[&]{
            height=INT_MIN;
            if(!water.empty()){
                flush();
                std::sort(water.begin(),water.end(),[](auto& a,auto& b){return a.arena!=b.arena?a.arena<b.arena:a.block!=b.block?a.block<b.block:a.first<b.first;});
                bool fine=true;
                for(size_t i=0;i<water.size() && fine;){
                    const auto& w=water[i];
                    if(w.arena!=arena){if(!(fine=select(*t.arenas[w.arena]))) break;arena=w.arena;}
                    glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,index=packs.blocks[w.block]->memory.id);
                    joined.clear();
                    const int a=w.arena,b=w.block;
                    for(;i<water.size() && water[i].arena==a && water[i].block==b;i++){
                        if(!joined.empty() && joined.back().first+joined.back().count==water[i].first) joined.back().count+=water[i].n;
                        else joined.push_back({water[i].n,1,water[i].first,0,0});
                    }
                    drawMany(*current,mode,GL_UNSIGNED_INT,4,joined.data(),int(joined.size()));
                }
                water.clear();
                if(!fine) return false;
            }
            if(used.empty()) return true;
            flush();
            if(t.quads.id!=index) glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,index=t.quads.id);
            bytes=2;
            bool fine=true;
            for(int a:used){
                if(fine && a!=arena && (fine=select(*t.arenas[a]))) arena=a;
                if(fine){run.swap(flat[a]);flush();}
                flat[a].clear();
            }
            used.clear();
            return fine;
        };
        for(int i=0;i<size;i+=N){
            const jint* d=all+i;
            float at[3];
            if(relative) std::memcpy(at,d+5,sizeof(at));
            else{at[0]=float(d[5]-x);at[1]=float(d[6]-y);at[2]=float(d[7]-z);}
            if(!view.sees(at[0],at[1],at[2])) continue;
            auto& s=t.sections[d[0]];
            float away=0;
            for(float v:at){float out=std::max({v,-16-v,0.f});away+=out*out;}
            if(group && above(s,d) && s.packed){
                const float eye[3]={-at[0],-at[1],-at[2]};
                if(s.checked==packs.search?s.fit:Packs::fitsWater(s,eye,margin,far,detail)){
                    // Close water keeps the order between lakes at different heights.
                    if(s.made.level<0){
                        if(height!=INT_MIN && height!=s.y && !spread()) return false;
                        height=s.y;
                    }
                    if(!s.count[0]) continue;
                    t.triangles[0]+=s.count[0]/3;
                    water.push_back({s.arena,packs.packs[s.pack].range.block,s.first[0],s.count[0],0,0,0});
                    continue;
                }
            }
            const int level=detail || at[1]>-16?-1:Terrain::level(s.sides,away,far);
            if(level>=0 && t.index(caps)){
                const auto* first=s.sides.lod[level];
                const GLuint n=first[Terrain::SIDES]-first[0];
                if(!n) continue;
                t.triangles[0]+=n*2;
                if(flat[s.arena].empty()) used.push_back(s.arena);
                flat[s.arena].push_back({n*6,1,0,GLint(s.at/stride+first[0]*4),0});
                continue;
            }
            if(!spread()) return false;
            t.triangles[0]+=d[4]/3;
            GLuint buffer=GLuint(d[1]),first=GLuint(d[3]);
            if(d[1]<0){ // Sorted indices in a shared buffer.
                int id=-1-d[1];
                if(id>=int(t.sections.size()) || t.sections[id].arena<0) return false;
                buffer=t.arenas[t.sections[id].arena]->memory.id;
                first+=GLuint(t.sections[id].at/d[2]);
            }
            if(s.arena!=arena || buffer!=index || d[2]!=bytes) flush();
            if(s.arena!=arena){
                if(!select(*t.arenas[s.arena])) return false;
                arena=s.arena;
            }
            if(buffer!=index) glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,index=buffer);
            bytes=d[2];
            run.push_back({GLuint(d[4]),1,first,GLint(s.at/stride),0});
        }
        if(!spread()) return false;
        flush();
        return true;
    }
    // Opaque draws share Minecraft's one index buffer.
    auto& r=lists[next++%8];
    r.id=id;r.part=part;r.far=far;r.facing=facing;r.x=x;r.y=y;r.z=z;
    r.index=GLuint(all[1]);r.bytes=all[2];
    r.parts.clear();r.commands.clear();r.places.clear();
    std::copy(std::begin(packs.epoch),std::end(packs.epoch),r.epoch);r.left=left;r.sets=sets;r.frame=current->clock.now;
    const int which=part==1;
    auto arenaOf=[&](int p){return int(packs.packs[p].key>>50&0xfff);};
    std::sort(used.begin(),used.end(),[&](int a,int b){
        const auto &p=packs.packs[a].range,&q=packs.packs[b].range;
        const int m=arenaOf(a),n=arenaOf(b);
        return m!=n?m<n:p.block!=q.block?p.block<q.block:p.first<q.first;
    });
    r.packed.clear();
    for(int u:used){
        // Its sections are in order. Those in between that the game did not list go in as well, so that
        // a call can go on over them. Not when one of them is drawn by itself in another shape, or is
        // gone and its place taken.
        const auto& p=packs.packs[u];
        size_t sure=r.packed.size(); // Up to the last section that is listed.
        bool any=false,known=true;
        for(int id:p.members){
            const auto& s=t.sections[id];
            const bool mine=s.arena>=0 && s.pack==u && s.packed;
            if(mine && s.listed==turn){
                if(!known || !any) r.packed.resize(sure);
                any=known=true;
                if(s.count[which]) r.packed.push_back({s.arena,p.range.block,s.first[which],s.count[which],float(s.x),float(s.y),float(s.z),id});
                sure=r.packed.size();
            }else if(!mine || (s.checked==packs.search && !s.fit)) known=false;
            else if(any && known && s.count[which]) r.packed.push_back({s.arena,p.range.block,s.first[which],s.count[which],0,0,0,id,true});
        }
        r.packed.resize(sure);
    }
    size_t pack=0;
    for(size_t i=0;i<t.arenas.size();i++){
        auto& list=t.arenas[i]->commands;
        const bool some=pack<r.packed.size() && r.packed[pack].arena==int(i);
        while(pack<r.packed.size() && r.packed[pack].arena==int(i)) pack++;
        if(list.empty() && !some) continue;
        r.parts.push_back({int(i),int(r.commands.size()),int(list.size())});
        r.commands.insert(r.commands.end(),list.begin(),list.end());
        const int from=r.parts.back().from;
        for(auto& p:t.arenas[i]->places) r.places.push_back({from+p.to,p.x,p.y,p.z});
    }
    return draw(r);
}
#ifndef NOTE
#ifdef __ANDROID__
#define NOTE(...) __android_log_print(ANDROID_LOG_INFO,"VoxyGL",__VA_ARGS__)
#else
#define NOTE(...) (std::fprintf(stderr,"VoxyGL " __VA_ARGS__),std::fputc('\n',stderr))
#endif
#endif
}
GLuint sectionGhost(GLenum target); // ghosts.h
GLuint sectionBuffer(GLuint id);
namespace {
#include "classic.h"
#include "shapes.h"
}
bool sectionWhole(){return classic.whole && !classic.paused;}
bool sectionData(GLenum target,GLsizeiptr size,const void* data){return classic.take(target,size,data);}
bool shapeData(GLenum target,GLsizeiptr size,const void* data,GLenum usage){return shapes.data(target,size,data,usage);}
void shapeFill(GLuint buffer,GLenum target){shapes.fill(buffer,target);}
void shapeOwn(GLuint buffer){if(!shapes.hollow.empty()) shapes.hollow.erase(buffer);}
bool shapeDraw(GLenum mode,GLsizei count,GLenum type,const void* at){return shapes.draw(mode,count,type,at);}
void sectionsGone(GLsizei n,const GLuint* ids){classic.gone(n,ids);shapes.gone(n,ids);}
// A mod deletes a texture of its own. The next one may get the same number.
void texturesGone(GLsizei n,const GLuint* ids){if(current && ids) for(GLsizei i=0;i<n;i++) if(ids[i]) current->forgetTexture(ids[i]);}
void sectionProgram(GLuint program,const std::string& vertex,const std::string& fragment){classic.program(program,vertex,fragment);}
extern "C" {
// Called wherever Minecraft calls glfwSwapInterval. Applied at the next present.
JNIEXPORT void JNICALL GPU(swapInterval)(JNIEnv*,jclass,jint frames){
    swapInterval.store(frames>0?1:0);
}
// Only the request bit crosses from the game JVM to ART.
JNIEXPORT void JNICALL GPU(requestVr)(JNIEnv*,jclass,jboolean enabled){
    vrRequest.store(enabled);
}
JNIEXPORT jboolean JNICALL Java_dev_voxyquest_runtime_RuntimeService_takeVrRequest(JNIEnv*,jclass){
    return vrRequest.exchange(false);
}
JNIEXPORT jint JNICALL Java_dev_voxyquest_runtime_RuntimeService_detachPreview(JNIEnv*,jclass,jint command){
    if(command) detachState.store(command>0?1:0);
    return detachState.load();
}
static JavaVM* audioVm=nullptr;
static jclass serviceClass=nullptr;
static jmethodID soundMethod=nullptr,mouseMethod=nullptr;
jmethodID clipboardMethod=nullptr,linkMethod=nullptr;
// Cross the VM boundary with a copied ASCII digest only. Never hold the
// display mutex while Android fetches an asset for a sound decoder.
JNIEXPORT jboolean JNICALL GPU(fetchSound)(JNIEnv* game,jclass,jstring name){
    if(!audioVm || !soundMethod || game->GetStringUTFLength(name)!=40) return false;
    auto value=game->GetStringUTFChars(name,nullptr);
    if(!value) return false;
    std::string hash(value);
    game->ReleaseStringUTFChars(name,value);
    JNIEnv* env=nullptr;
    bool attach=audioVm->GetEnv(reinterpret_cast<void**>(&env),JNI_VERSION_1_6)==JNI_EDETACHED;
    if(attach && attachNamed(audioVm,&env)!=JNI_OK) return false;
    if(!env) return false;
    auto digest=env->NewStringUTF(hash.c_str());
    bool ok=digest && env->CallStaticBooleanMethod(serviceClass,soundMethod,digest);
    if(env->ExceptionCheck()){env->ExceptionClear();ok=false;}
    if(digest) env->DeleteLocalRef(digest);
    if(attach) audioVm->DetachCurrentThread();
    return ok;
}
JNIEXPORT void JNICALL GPU(lockMouse)(JNIEnv*,jclass,jboolean locked){
    if(!audioVm || !mouseMethod) return;
    JNIEnv* env=nullptr;
    bool attach=audioVm->GetEnv(reinterpret_cast<void**>(&env),JNI_VERSION_1_6)==JNI_EDETACHED;
    if(attach && attachNamed(audioVm,&env)!=JNI_OK) return;
    if(!env) return;
    env->CallStaticVoidMethod(serviceClass,mouseMethod,locked);
    if(env->ExceptionCheck()) env->ExceptionClear();
    if(attach) audioVm->DetachCurrentThread();
}
// Text crosses between the two VMs as plain UTF-16, never as an object.
static std::u16string plain(JNIEnv* env,jstring text){
    std::u16string out;
    if(!text) return out;
    if(auto chars=env->GetStringChars(text,nullptr)){
        out.assign(reinterpret_cast<const char16_t*>(chars),env->GetStringLength(text));
        env->ReleaseStringChars(text,chars);
    }
    return out;
}
static jstring ask(JNIEnv* game,jmethodID method,jstring copy){
    if(!audioVm || !method) return nullptr;
    std::u16string text=plain(game,copy);
    bool found=false;
    JNIEnv* env=nullptr;
    bool attach=audioVm->GetEnv(reinterpret_cast<void**>(&env),JNI_VERSION_1_6)==JNI_EDETACHED;
    if(attach && attachNamed(audioVm,&env)!=JNI_OK) return nullptr;
    if(!env) return nullptr;
    auto sent=copy?env->NewString(reinterpret_cast<const jchar*>(text.data()),static_cast<jsize>(text.size())):nullptr;
    auto answer=env->ExceptionCheck()?nullptr:static_cast<jstring>(env->CallStaticObjectMethod(serviceClass,method,sent));
    if(env->ExceptionCheck()) env->ExceptionClear();
    else if(answer){found=true;text=plain(env,answer);}
    if(answer) env->DeleteLocalRef(answer);
    if(sent) env->DeleteLocalRef(sent);
    if(attach) audioVm->DetachCurrentThread();
    return found?game->NewString(reinterpret_cast<const jchar*>(text.data()),static_cast<jsize>(text.size())):nullptr;
}
JNIEXPORT jstring JNICALL GPU(clipboard)(JNIEnv* game,jclass,jstring copy){return ask(game,clipboardMethod,copy);}
JNIEXPORT void JNICALL GPU(browse)(JNIEnv* game,jclass,jstring address){ask(game,linkMethod,address);}
// Both on the render thread, for the exported log.
JNIEXPORT void JNICALL GPU(rested)(JNIEnv*,jclass,jlong nanos){flatPower.rest(nanos/1e6);}
JNIEXPORT void JNICALL GPU(scene)(JNIEnv* game,jclass,jstring name){
    if(auto text=game->GetStringUTFChars(name,nullptr)){
        flatPower.show(text);
        game->ReleaseStringUTFChars(name,text);
    }
}
JNIEXPORT jboolean JNICALL Java_dev_voxyquest_runtime_RuntimeService_bindDisplay(JNIEnv* env,jclass cls,jobject surface){
    std::lock_guard<std::mutex> guard(displayLock);
    if(!surface){
        flatHidden=true;
        if(replacement) ANativeWindow_release(replacement);
        replacement=nullptr;
        flatReplacement=false;
        return true;
    }
    flatHidden=false;
    if(!serviceClass){
        env->GetJavaVM(&audioVm);
        serviceClass=static_cast<jclass>(env->NewGlobalRef(cls));
        soundMethod=env->GetStaticMethodID(cls,"fetchSound","(Ljava/lang/String;)Z");
        mouseMethod=env->GetStaticMethodID(cls,"lockMouse","(Z)V");
        clipboardMethod=env->GetStaticMethodID(cls,"clipboard","(Ljava/lang/String;)Ljava/lang/String;");
        linkMethod=env->GetStaticMethodID(cls,"link","(Ljava/lang/String;)Ljava/lang/String;");
        if(!soundMethod || !mouseMethod || !clipboardMethod || !linkMethod) return false;
    }
    if(output){
        if(replacement) ANativeWindow_release(replacement);
        replacement=ANativeWindow_fromSurface(env,surface);
        flatReplacement=replacement!=nullptr;
        return replacement!=nullptr;
    }
    output=ANativeWindow_fromSurface(env,surface);
    return output!=nullptr;
}
// ART and OpenJDK share native state only. Never use a JNI object across VMs.
JNIEXPORT void JNICALL Java_dev_voxyquest_runtime_RuntimeService_enqueuePointer(JNIEnv*,jclass,jint action,jint x,jint y){
    // Android hands over the mouse and the keyboard on this thread. While a world loads, a dozen
    // others want the processor, and a move that waits for them comes frames too late.
    static const bool first=!setpriority(PRIO_PROCESS,gettid(),-8);
    (void)first;
    std::lock_guard<std::mutex> guard(inputLock);
    if(action==2 && !events.empty() && (events.back()>>24)==2) events.pop_back();
    // A locked mouse sends steps. Together they are one longer step. A hundred a second, while the
    // game stands still, would push out the release of a key, and the player would go on walking.
    if(action==11 && !events.empty() && (events.back()>>24)==11){
        const int dx=x+(events.back()>>12&4095)-4096,dy=y+(events.back()&4095)-4096;
        if(std::abs(dx)<2048 && std::abs(dy)<2048){events.back()=(11<<24)|((dx+2048)<<12)|(dy+2048);return;}
    }
    // The game stops reading while it loads. Shed movement and key repeats
    // first, because a lost release would leave a key or button held down.
    if(events.size()>=256 && (action==2 || action==5)) return;
    if(events.size()>=4096) events.pop_front();
    events.push_back((action<<24)|(x<<12)|y);
}
JNIEXPORT jint JNICALL GPU(nextPointer)(JNIEnv*,jclass){
    std::lock_guard<std::mutex> guard(inputLock);
    if(events.empty()) return -1;
    int event=events.front();
    events.pop_front();
    return event;
}
JNIEXPORT jboolean JNICALL GPU(present)(JNIEnv*,jclass,jint texture,jint w,jint h){
    if(current && detachState.load()==1){
        detachState.store(current->detached || current->changeSurface(nullptr)?2:-1);
    }
    // VR owns its own swapchains. Handle flat replacement only on the GL
    // thread, before touching a potentially disconnected BufferQueue.
    if(current && !current->detached && flatReplacement.exchange(false)){
        std::lock_guard<std::mutex> lock(displayLock);
        if(replacement){
            if((replacement!=output || current->waiting) && current->changeSurface(replacement)){
                ANativeWindow_release(output);
                output=replacement;
            }else ANativeWindow_release(replacement);
            replacement=nullptr;
        }
    }
#ifdef VOXY_BENCH
    if(current && benchWindowFrame(GLuint(texture),w,h)) return true;
#endif
    if(current && (current->detached || simulating)){flatPower.pause();return true;}
    if(flatHidden || (current && current->waiting)){
        flatPower.pause();
        std::this_thread::sleep_for(std::chrono::milliseconds(50));
        return true;
    }
    // The compositor may disconnect a surface before the Android callback.
    // Only tolerate transient window errors, never GL errors or context loss.
    static thread_local int missed=0;
    auto windowLost=[](){
        EGLint error=eglGetError();
        if(error!=EGL_BAD_SURFACE && error!=EGL_BAD_NATIVE_WINDOW) return false;
        if(++missed>40) return false;
        std::this_thread::sleep_for(std::chrono::milliseconds(25));
        return true;
    };
    EGLDisplay display=eglGetCurrentDisplay();
    EGLSurface surface=eglGetCurrentSurface(EGL_DRAW);
    EGLint width=0,height=0;
    if(!eglQuerySurface(display,surface,EGL_WIDTH,&width) ||
       !eglQuerySurface(display,surface,EGL_HEIGHT,&height)) return windowLost();
    if(!current) return false;
    current->settle();
    auto& state=current->state;
    flatPower.enter();
    if(!current->bindTarget(GL_READ_FRAMEBUFFER,texture,0,0,0)) return false;
    state.framebuffer(GL_DRAW_FRAMEBUFFER,0);
    state.unclip();
    glBlitFramebuffer(0,0,w,h,0,0,width,height,GL_COLOR_BUFFER_BIT,GL_LINEAR);
    // The window has alpha and the title panorama leaves zero there. The Quest
    // compositor would show those pixels as black, so make the window opaque.
    state.masks(0,1,state.depth);
    glClearColor(0,0,0,1);
    glClear(GL_COLOR_BUFFER_BIT);
    if(current->error()!=GL_NO_ERROR) return false;
    int interval=swapInterval.load();
    if(current->interval!=interval){
        eglSwapInterval(display,interval);
        current->interval=interval;
    }
    flatPower.finish(output,width,height,interval>0);
    trace.width=width;trace.height=height;trace.swapping=true;
    const auto handed=std::chrono::steady_clock::now();
    const bool shown=eglSwapBuffers(display,surface);
    trace.swap=std::chrono::duration<double,std::milli>(std::chrono::steady_clock::now()-handed).count();
    trace.swapping=false;
    if(!shown){flatPower.pause();return windowLost();}
    missed=0;
    current->endFrame();
    flatPower.begin();
    return true;
}
JNIEXPORT jlong JNICALL GPU(open)(JNIEnv*,jclass){
    auto ctx=std::make_unique<Context>();
    if(!ctx->start()) return 0;
    current=ctx.get();
    GLint minor=0;
    glGetIntegerv(GL_MINOR_VERSION,&minor);
    if(minor>=1) glGenVertexArrays(1,&ctx->stream.vao);
    ctx->caps.load();
    ctx->terrain.usable=ctx->stream.vao && ctx->caps.drawBase && ctx->caps.uniformBytes>=GLint(Terrain::SLOTS*sizeof(Terrain::Entry));
    {std::unique_lock<std::shared_mutex> lock(building);builders=ctx->terrain.usable?&ctx->terrain:nullptr;}
    ctx->terrain.indirect=ctx->terrain.usable && ctx->caps.multiIndirect && testIndirect(*ctx);
#ifdef VOXY_BENCH
    if(std::getenv("BENCH_DIRECT")) ctx->terrain.indirect=false; // As on a Quest 3S.
    if(std::getenv("BENCH_SINGLE")) ctx->packs.on=false;
#endif
    ctx->state={};
    return reinterpret_cast<jlong>(ctx.release());
}
JNIEXPORT void JNICALL GPU(destroy)(JNIEnv*,jclass,jlong ptr){delete reinterpret_cast<Context*>(ptr);}
JNIEXPORT jint JNICALL GPU(integer)(JNIEnv*,jclass,jint token){
    GLint value=0;
    glGetIntegerv(token,&value);
    return value;
}
JNIEXPORT jstring JNICALL GPU(string)(JNIEnv* env,jclass,jint token){
    auto s=glGetString(token);
    return s?env->NewStringUTF(reinterpret_cast<const char*>(s)):nullptr;
}
JNIEXPORT jint JNICALL GPU(buffer)(JNIEnv* env,jclass,jlong bytes,jobject data){
    if(bytes<=0 || bytes>std::numeric_limits<GLsizeiptr>::max()) return 0;
    auto src=data?env->GetDirectBufferAddress(data):nullptr;
    if(data && (!src || env->GetDirectBufferCapacity(data)<bytes)) return 0;
    if(current) current->settle();
    GLuint id=0;
    Context::drain();
    glGenBuffers(1,&id);
    glBindBuffer(GL_COPY_WRITE_BUFFER,id);
    const GLsizeiptr room=DrawState::whole(bytes);
    glBufferData(GL_COPY_WRITE_BUFFER,room,room==bytes?src:nullptr,GL_DYNAMIC_DRAW);
    if(room!=bytes && src) glBufferSubData(GL_COPY_WRITE_BUFFER,0,bytes,src);
    glBindBuffer(GL_COPY_WRITE_BUFFER,0);
    if(glGetError()==GL_NO_ERROR) return id;
    glDeleteBuffers(1,&id);
    return 0;
}
JNIEXPORT void JNICALL GPU(releaseBuffer)(JNIEnv*,jclass,jint id){
    GLuint name=id;
    for(auto& r:current->state.ranges) if(r.buffer==name) r={};
    current->unlist(name);
    glDeleteBuffers(1,&name);
}
JNIEXPORT jint JNICALL GPU(texture)(JNIEnv*,jclass,jint format,jint width,jint height,jint layers,jint levels,jboolean cube){
    if(current) current->settle();
    GLuint name=0;
    GLenum target=cube?GL_TEXTURE_CUBE_MAP:layers>1?GL_TEXTURE_2D_ARRAY:GL_TEXTURE_2D;
    Context::drain();
    glGenTextures(1,&name);
    current->state.scratch();
    glBindTexture(target,name);
    // Minecraft supplies a partial mip chain (e.g. 2048 through 128).
    // Explicitly bound sampling to allocated levels on GLES translators
    // that otherwise treat the block atlas as incomplete.
    glTexParameteri(target,GL_TEXTURE_MAX_LEVEL,levels-1);
    if(target==GL_TEXTURE_2D_ARRAY) glTexStorage3D(target,levels,format,width,height,layers);
    else glTexStorage2D(target,levels,format,width,height);
    glBindTexture(target,0);
    if(glGetError()==GL_NO_ERROR) return name;
    glDeleteTextures(1,&name);
    return 0;
}
JNIEXPORT void JNICALL GPU(releaseTexture)(JNIEnv*,jclass,jint id){
    GLuint name=id;
    if(current){
        current->forgetTexture(name);
        for(auto& u:current->state.units) if(u.texture==name) u={};
    }
    glDeleteTextures(1,&name);
}
// The clouds' shader reads its list of faces from a buffer on the desktop. ES 3.1 has no such
// thing, so the list is copied to a picture 1024 wide. It stays the same for many frames.
JNIEXPORT jint JNICALL GPU(faces)(JNIEnv*,jclass,jint buffer,jint bytes){
    constexpr GLsizei WIDTH=1024;
    static thread_local GLuint texture=0;
    static thread_local GLsizei height=0;
    if(!current || bytes<=0) return jint(texture);
    const GLsizei rows=(bytes+WIDTH-1)/WIDTH;
    current->state.scratch();
    if(rows>height){
        if(texture) GPU(releaseTexture)(nullptr,nullptr,jint(texture));
        height=(rows+63)/64*64;
        glGenTextures(1,&texture);
        glBindTexture(GL_TEXTURE_2D,texture);
        glTexStorage2D(GL_TEXTURE_2D,1,GL_R8I,WIDTH,height);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
    }else glBindTexture(GL_TEXTURE_2D,texture);
    GLint old=0;
    glGetIntegerv(GL_PIXEL_UNPACK_BUFFER_BINDING,&old);
    glBindBuffer(GL_PIXEL_UNPACK_BUFFER,buffer);
    glPixelStorei(GL_UNPACK_ALIGNMENT,1);
    if(const GLsizei full=bytes/WIDTH) glTexSubImage2D(GL_TEXTURE_2D,0,0,0,WIDTH,full,GL_RED_INTEGER,GL_BYTE,nullptr);
    if(const GLsizei rest=bytes%WIDTH) glTexSubImage2D(GL_TEXTURE_2D,0,0,bytes/WIDTH,rest,1,GL_RED_INTEGER,GL_BYTE,reinterpret_cast<const void*>(intptr_t(bytes-rest)));
    glPixelStorei(GL_UNPACK_ALIGNMENT,4);
    glBindBuffer(GL_PIXEL_UNPACK_BUFFER,old);
    glBindTexture(GL_TEXTURE_2D,0);
    return jint(texture);
}
// Mods hand long lists to their shaders in a buffer. Each keeps one texture that looks into it.
JNIEXPORT jint JNICALL GPU(list)(JNIEnv*,jclass,jint buffer,jint format){
    using Attach=void (GL_APIENTRY*)(GLenum,GLenum,GLuint);
    static const auto attach=[]{
        auto own=reinterpret_cast<Attach>(eglGetProcAddress("glTexBuffer"));
        return own?own:reinterpret_cast<Attach>(eglGetProcAddress("glTexBufferEXT"));
    }();
    if(!current || !attach) return 0;
    auto& lists=current->lists;
    Context::List* free=nullptr;
    for(auto& l:lists){
        if(l.texture && l.buffer==GLuint(buffer) && l.format==GLenum(format)) return jint(l.texture);
        if(!l.texture || l.buffer==Context::List::STALE) free=&l;
    }
    if(!free) free=&lists[current->nextList++%lists.size()];
    if(!free->texture) glGenTextures(1,&free->texture);
    current->state.scratch();
    glBindTexture(0x8c2a,free->texture);
    attach(0x8c2a,format,buffer);
    glBindTexture(0x8c2a,0);
    free->buffer=buffer;free->format=format;
    return jint(free->texture);
}
// Only on 16/17-unit devices using Vivecraft improved transparency.
// GPU-local copies before resource binding, with no pixel readback.
JNIEXPORT jboolean JNICALL GPU(packLayers)(JNIEnv*,jclass,jint array,jint w,jint h,jint a,jint b,jint c){
    if(current) current->settle();
    current->state.scratch();
    glBindTexture(GL_TEXTURE_2D_ARRAY,array);
    const jint ids[]={a,b,c};
    bool ok=true;
    for(int i=0;i<3;i++){
        if(!current->bindTarget(GL_READ_FRAMEBUFFER,ids[i],0,0,0)){ok=false;break;}
        glCopyTexSubImage3D(GL_TEXTURE_2D_ARRAY,0,0,0,i,0,0,w,h);
    }
    glBindTexture(GL_TEXTURE_2D_ARRAY,0);
    return current->error()==GL_NO_ERROR && ok;
}
JNIEXPORT jint JNICALL GPU(sampler)(JNIEnv*,jclass,jboolean u,jboolean v,jboolean min,jboolean mag,jfloat maxLod,jint anisotropy){
    GLuint name=0;
    Context::drain();
    glGenSamplers(1,&name);
    glSamplerParameteri(name,GL_TEXTURE_WRAP_S,u?GL_REPEAT:GL_CLAMP_TO_EDGE);
    glSamplerParameteri(name,GL_TEXTURE_WRAP_T,v?GL_REPEAT:GL_CLAMP_TO_EDGE);
    glSamplerParameteri(name,GL_TEXTURE_MAG_FILTER,mag?GL_LINEAR:GL_NEAREST);
    glSamplerParameteri(name,GL_TEXTURE_MIN_FILTER,maxLod<=0?(min?GL_LINEAR:GL_NEAREST):
                        (min?GL_LINEAR_MIPMAP_LINEAR:GL_NEAREST_MIPMAP_NEAREST));
    glSamplerParameterf(name,GL_TEXTURE_MAX_LOD,maxLod);
    if(anisotropy>1) glSamplerParameterf(name,0x84fe,static_cast<float>(anisotropy)); // GL_TEXTURE_MAX_ANISOTROPY_EXT
    if(glGetError()==GL_NO_ERROR) return name;
    glDeleteSamplers(1,&name);
    return 0;
}
JNIEXPORT void JNICALL GPU(releaseSampler)(JNIEnv*,jclass,jint id){
    GLuint name=id;
    for(auto& u:current->state.units) if(u.sampler==name) u={};
    glDeleteSamplers(1,&name);
}
JNIEXPORT jboolean JNICALL GPU(upload)(JNIEnv* env,jclass,jint id,jint layer,jint layers,jboolean cube,
        jint level,jint x,jint y,jint w,jint h,jint channels,jint stride,jobject data){
    if(w<1 || h<1 || stride<w || (channels!=1 && channels!=4) || !data) return false;
    auto bytes=env->GetDirectBufferCapacity(data);
    auto ptr=env->GetDirectBufferAddress(data);
    if(!ptr || bytes/channels < jlong(h-1)*stride+w) return false;
    GLenum target=cube?GL_TEXTURE_CUBE_MAP:layers>1?GL_TEXTURE_2D_ARRAY:GL_TEXTURE_2D;
    if(current) current->settle();
    GLenum format=channels==4?GL_RGBA:GL_RED;
    current->state.scratch();
    glBindTexture(target,id);
    glPixelStorei(GL_UNPACK_ALIGNMENT,1);
    glPixelStorei(GL_UNPACK_ROW_LENGTH,stride);
    if(target==GL_TEXTURE_2D_ARRAY)
        glTexSubImage3D(target,level,x,y,layer,w,h,1,format,GL_UNSIGNED_BYTE,ptr);
    else glTexSubImage2D(cube?GL_TEXTURE_CUBE_MAP_POSITIVE_X+layer:target,level,x,y,w,h,format,GL_UNSIGNED_BYTE,ptr);
    glPixelStorei(GL_UNPACK_ROW_LENGTH,0);
    glPixelStorei(GL_UNPACK_ALIGNMENT,4);
    glBindTexture(target,0);
    return current->error()==GL_NO_ERROR;
}
JNIEXPORT jboolean JNICALL GPU(write)(JNIEnv* env,jclass,jint id,jlong offset,jobject data){
    if(!data || offset<0) return false;
    auto ptr=env->GetDirectBufferAddress(data);
    auto size=env->GetDirectBufferCapacity(data);
    if(!ptr || size<=0) return false;
    if(current) current->settle();
    glBindBuffer(GL_COPY_WRITE_BUFFER,id);
    glBufferSubData(GL_COPY_WRITE_BUFFER,offset,size,ptr);
    // The driver may move changed contents, so bind their ranges again.
    if(current) for(auto& r:current->state.ranges) if(r.buffer==GLuint(id)) r={};
    if(current) current->unlist(id);
    return current->error()==GL_NO_ERROR;
}
// Replace a whole buffer. The new name exists before the old one is deleted, so
// they always differ. GLES keeps the old storage until its draws have finished.
JNIEXPORT jint JNICALL GPU(refill)(JNIEnv* env,jclass,jint old,jlong oldBytes,jlong bytes,jobject data){
    auto ptr=data?env->GetDirectBufferAddress(data):nullptr;
    auto size=data?env->GetDirectBufferCapacity(data):0;
    if(!current || !ptr || size<=0 || size>bytes) return 0;
    current->settle();
    GLsizeiptr room=BufferPool::rounded(bytes);
    GLuint name=old,id=current->pool.take(room,current->clock);
    bool fresh=!id;
    if(fresh) Context::drain();
    if(fresh) glGenBuffers(1,&id);
    glBindBuffer(GL_COPY_WRITE_BUFFER,id);
    if(fresh) glBufferData(GL_COPY_WRITE_BUFFER,room,nullptr,GL_DYNAMIC_DRAW);
    glBufferSubData(GL_COPY_WRITE_BUFFER,0,size,ptr);
    glBindBuffer(GL_COPY_WRITE_BUFFER,0);
    if(fresh && glGetError()!=GL_NO_ERROR){glDeleteBuffers(1,&id);return 0;}
    for(auto& r:current->state.ranges) if(r.buffer==name || r.buffer==id) r={};
    current->unlist(name);
    // Zero marks a buffer that did not come from the pool.
    if(oldBytes) current->pool.give(name,BufferPool::rounded(oldBytes),current->clock);
    else glDeleteBuffers(1,&name);
    return id;
}
JNIEXPORT void JNICALL GPU(sectionArea)(JNIEnv*,jclass,jint area){if(current) current->terrain.area=uint32_t(area);}
JNIEXPORT void JNICALL GPU(recycle)(JNIEnv*,jclass,jint id,jlong bytes){
    GLuint name=id;
    for(auto& r:current->state.ranges) if(r.buffer==name) r={};
    current->unlist(name);
    current->pool.give(name,BufferPool::rounded(bytes),current->clock);
}
// Returns a section number, or -1 when this data needs a buffer of its own.
JNIEXPORT jint JNICALL GPU(addSection)(JNIEnv* env,jclass,jobject data,jint stride,jint light,jint kind){
    auto ptr=data?static_cast<unsigned char*>(env->GetDirectBufferAddress(data)):nullptr;
    auto size=data?env->GetDirectBufferCapacity(data):0;
    if(!current || !ptr || size<=0 || stride<=0 || size%stride) return -1;
    return current->terrain.add(current->caps,ptr,size,stride,light,kind);
}
// The slow part of the above, on a thread that builds sections.
JNIEXPORT void JNICALL GPU(prepareSection)(JNIEnv* env,jclass,jobject data,jint stride,jint kind){
    auto ptr=static_cast<unsigned char*>(env->GetDirectBufferAddress(data));
    auto size=env->GetDirectBufferCapacity(data);
    std::shared_lock<std::shared_mutex> lock(building);
    if(builders && ptr && size>0) builders->prepare(ptr,size,stride,kind);
}
// Look at the block atlas before the first section that uses it.
JNIEXPORT void JNICALL GPU(blockAtlas)(JNIEnv*,jclass,jint texture){
    if(!current) return;
    GLint old=0,read=0,w=0,h=0;
    glGetIntegerv(GL_TEXTURE_BINDING_2D,&old);
    glGetIntegerv(GL_READ_FRAMEBUFFER_BINDING,&read);
    glBindTexture(GL_TEXTURE_2D,texture);
    glGetTexLevelParameteriv(GL_TEXTURE_2D,0,GL_TEXTURE_WIDTH,&w);
    glGetTexLevelParameteriv(GL_TEXTURE_2D,0,GL_TEXTURE_HEIGHT,&h);
    glBindTexture(GL_TEXTURE_2D,old);
    current->state={};
    current->terrain.atlas.read(current->state,texture,w,h);
    glBindFramebuffer(GL_READ_FRAMEBUFFER,read);
    current->state={};
}
JNIEXPORT void JNICALL GPU(atlas)(JNIEnv*,jclass,jint texture,jint w,jint h){
    if(current) current->terrain.atlas.read(current->state,texture,w,h);
}
JNIEXPORT void JNICALL GPU(removeSection)(JNIEnv*,jclass,jint id){
    if(current) current->terrain.remove(current->clock,id);
}
JNIEXPORT jint JNICALL GPU(copySection)(JNIEnv*,jclass,jint id,jlong size){
    auto& t=current->terrain;
    if(id<0 || id>=int(t.sections.size()) || t.sections[id].arena<0 || size>t.sections[id].bytes) return 0;
    auto& s=t.sections[id];
    GLuint name=0;
    Context::drain();
    glGenBuffers(1,&name);
    glBindBuffer(GL_COPY_WRITE_BUFFER,name);
    glBufferData(GL_COPY_WRITE_BUFFER,size,nullptr,GL_DYNAMIC_DRAW);
    glBindBuffer(GL_COPY_READ_BUFFER,t.arenas[s.arena]->memory.id);
    glCopyBufferSubData(GL_COPY_READ_BUFFER,GL_COPY_WRITE_BUFFER,s.at,0,size);
    glBindBuffer(GL_COPY_READ_BUFFER,0);
    glBindBuffer(GL_COPY_WRITE_BUFFER,0);
    if(glGetError()==GL_NO_ERROR) return name;
    glDeleteBuffers(1,&name);
    return 0;
}
JNIEXPORT jboolean JNICALL GPU(drawSections)(JNIEnv* env,jclass,jintArray data,jint size,jint id,jint mode,jint stride,jint block,jboolean ordered,
                                               jdouble x,jdouble y,jdouble z,jfloat margin,jboolean relative,jint part,jfloat far,jfloatArray seen){
    if(!current || size<=0 || size%9 || size>env->GetArrayLength(data)) return false;
    float matrix[16];
    if(seen) env->GetFloatArrayRegion(seen,0,16,matrix);
    return drawSections([&](jint* out){env->GetIntArrayRegion(data,0,size,out);return true;},
        size,id,mode,stride,block,ordered,x,y,z,margin,relative,part,far,seen?matrix:nullptr);
}
// Chunk sections of Minecraft versions that call OpenGL themselves, see classic.h.
JNIEXPORT jlong JNICALL GPU(sectionUpload)(JNIEnv*,jclass,jint kind){return classic.begin(kind);}
JNIEXPORT jboolean JNICALL GPU(shapesBegin)(JNIEnv*,jclass,jint part){return shapes.begin(part);}
JNIEXPORT jboolean JNICALL GPU(shapesEnd)(JNIEnv*,jclass){return shapes.end();}
JNIEXPORT jboolean JNICALL GPU(shapesReady)(JNIEnv*,jclass,jint part){return shapes.ready(part);}
JNIEXPORT jboolean JNICALL GPU(shapesReplay)(JNIEnv*,jclass,jint part){return shapes.replay(part);}
JNIEXPORT void JNICALL GPU(sectionsOff)(JNIEnv*,jclass){classic.stop();}
JNIEXPORT jboolean JNICALL GPU(classicSections)(JNIEnv* env,jclass,jintArray data,jint size,jint id,jboolean ordered,
                                                  jdouble x,jdouble y,jdouble z,jfloat pixels){
    if(!current || size<0 || size%9 || size>env->GetArrayLength(data)) return false;
    return classic.draw([&](jint* out){env->GetIntArrayRegion(data,0,size,out);return true;},size,id,ordered,x,y,z,pixels);
}
JNIEXPORT jboolean JNICALL GPU(copy)(JNIEnv*,jclass,jint src,jlong from,jint dst,jlong to,jlong bytes){
    if(current) current->settle();
    glBindBuffer(GL_COPY_READ_BUFFER,src);
    glBindBuffer(GL_COPY_WRITE_BUFFER,dst);
    glCopyBufferSubData(GL_COPY_READ_BUFFER,GL_COPY_WRITE_BUFFER,from,to,bytes);
    glBindBuffer(GL_COPY_READ_BUFFER,0);
    glBindBuffer(GL_COPY_WRITE_BUFFER,0);
    return current->error()==GL_NO_ERROR;
}
JNIEXPORT jobject JNICALL GPU(map)(JNIEnv* env,jclass,jint id,jlong offset,jlong bytes,jboolean read,jboolean write){
    glBindBuffer(GL_COPY_WRITE_BUFFER,id);
    // Minecraft fences its write-only ring buffers, as desktop GL also requires.
    // GLES forbids an unsynchronized map that reads.
    auto ptr=glMapBufferRange(GL_COPY_WRITE_BUFFER,offset,bytes,read?
        GL_MAP_READ_BIT|(write?GL_MAP_WRITE_BIT:0):GL_MAP_WRITE_BIT|GL_MAP_UNSYNCHRONIZED_BIT);
    glBindBuffer(GL_COPY_WRITE_BUFFER,0);
    if(!ptr) return nullptr;
    return env->NewDirectByteBuffer(ptr,bytes);
}
JNIEXPORT jboolean JNICALL GPU(unmap)(JNIEnv*,jclass,jint id){
    glBindBuffer(GL_COPY_WRITE_BUFFER,id);
    bool ok=glUnmapBuffer(GL_COPY_WRITE_BUFFER);
    glBindBuffer(GL_COPY_WRITE_BUFFER,0);
    return ok;
}
#include "flipbook.h"
// GLES reads colours only. Draws the four bytes of each depth into a picture and reads that.
static bool readDepth(GLuint texture,GLint level,GLuint buffer,GLintptr offset,GLint x,GLint y,GLint width,GLint height){
    static GLuint program=0,vao=0,sampler=0;
    static GLint place=-1;
    GLint oldProgram=0,oldVao=0,oldActive=0,oldTexture=0,oldSampler=0,oldRead=0,oldDraw=0,view[4]={},pack=0,alignment=0,row=0;
    glGetIntegerv(GL_CURRENT_PROGRAM,&oldProgram);glGetIntegerv(GL_VERTEX_ARRAY_BINDING,&oldVao);
    glGetIntegerv(GL_ACTIVE_TEXTURE,&oldActive);
    glActiveTexture(GL_TEXTURE0);
    glGetIntegerv(GL_TEXTURE_BINDING_2D,&oldTexture);glGetIntegerv(GL_SAMPLER_BINDING,&oldSampler);
    glGetIntegerv(GL_READ_FRAMEBUFFER_BINDING,&oldRead);glGetIntegerv(GL_DRAW_FRAMEBUFFER_BINDING,&oldDraw);
    glGetIntegerv(GL_VIEWPORT,view);
    glGetIntegerv(GL_PIXEL_PACK_BUFFER_BINDING,&pack);glGetIntegerv(GL_PACK_ALIGNMENT,&alignment);glGetIntegerv(GL_PACK_ROW_LENGTH,&row);
    const GLenum kinds[]={GL_SCISSOR_TEST,GL_DEPTH_TEST,GL_CULL_FACE,GL_BLEND,GL_STENCIL_TEST};
    GLboolean on[5],mask[4];
    for(int i=0;i<5;i++) on[i]=glIsEnabled(kinds[i]);
    glGetBooleanv(GL_COLOR_WRITEMASK,mask);
    if(!program){
        const char* source[]={R"(#version 310 es
void main(){gl_Position=vec4(float((gl_VertexID<<1)&2)*2.0-1.0,float(gl_VertexID&2)*2.0-1.0,0.0,1.0);})",R"(#version 310 es
precision highp float;
precision highp int;
uniform highp sampler2D depths;
uniform ivec3 place;
out vec4 bytes;
void main(){
    uint bits=floatBitsToUint(texelFetch(depths,ivec2(gl_FragCoord.xy)+place.xy,place.z).r);
    bytes=vec4(uvec4(bits,bits>>8,bits>>16,bits>>24)&255u)/255.0;
})"};
        program=glCreateProgram();
        for(int i=0;i<2;i++){
            GLuint shader=glCreateShader(i?GL_FRAGMENT_SHADER:GL_VERTEX_SHADER);
            glShaderSource(shader,1,&source[i],nullptr);
            glCompileShader(shader);
            glAttachShader(program,shader);
            glDeleteShader(shader);
        }
        glLinkProgram(program);
        GLint linked=0;
        glGetProgramiv(program,GL_LINK_STATUS,&linked);
        if(!linked){glDeleteProgram(program);program=0;}
        else{
            place=glGetUniformLocation(program,"place");
            glGenVertexArrays(1,&vao);
            glGenSamplers(1,&sampler);
            glSamplerParameteri(sampler,GL_TEXTURE_MIN_FILTER,GL_NEAREST_MIPMAP_NEAREST);
            glSamplerParameteri(sampler,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
        }
    }
    bool ok=program!=0;
    if(ok){
        GLuint picture=0,target=0;
        glGenTextures(1,&picture);
        glBindTexture(GL_TEXTURE_2D,picture);
        glTexStorage2D(GL_TEXTURE_2D,1,GL_RGBA8,width,height);
        glGenFramebuffers(1,&target);
        glBindFramebuffer(GL_FRAMEBUFFER,target);
        glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,picture,0);
        for(auto kind:kinds) glDisable(kind);
        glColorMask(GL_TRUE,GL_TRUE,GL_TRUE,GL_TRUE);
        glViewport(0,0,width,height);
        glUseProgram(program);
        glUniform3i(place,x,y,level);
        glBindVertexArray(vao);
        glBindTexture(GL_TEXTURE_2D,texture);
        glBindSampler(0,sampler);
        glDrawArrays(GL_TRIANGLES,0,3);
        glBindBuffer(GL_PIXEL_PACK_BUFFER,buffer);
        glPixelStorei(GL_PACK_ALIGNMENT,1);
        glPixelStorei(GL_PACK_ROW_LENGTH,0);
        glReadPixels(0,0,width,height,GL_RGBA,GL_UNSIGNED_BYTE,reinterpret_cast<void*>(offset));
        ok=glGetError()==GL_NO_ERROR;
        glPixelStorei(GL_PACK_ALIGNMENT,alignment);
        glPixelStorei(GL_PACK_ROW_LENGTH,row);
        glBindBuffer(GL_PIXEL_PACK_BUFFER,pack);
        glDeleteFramebuffers(1,&target);
        glDeleteTextures(1,&picture);
    }
    for(int i=0;i<5;i++) if(on[i]) glEnable(kinds[i]);else glDisable(kinds[i]);
    glColorMask(mask[0],mask[1],mask[2],mask[3]);
    glViewport(view[0],view[1],view[2],view[3]);
    glBindFramebuffer(GL_READ_FRAMEBUFFER,oldRead);glBindFramebuffer(GL_DRAW_FRAMEBUFFER,oldDraw);
    glBindSampler(0,oldSampler);glBindTexture(GL_TEXTURE_2D,oldTexture);
    glActiveTexture(oldActive);
    glBindVertexArray(oldVao);
    glUseProgram(oldProgram);
    return ok;
}
JNIEXPORT jboolean JNICALL GPU(readback)(JNIEnv*,jclass,jint texture,jint level,jint buffer,jlong offset,
                                         jint x,jint y,jint width,jint height){
    Context::drain();
    if(current) current->settle();
    if(current){
        GLint bound=0,depth=0;
        glGetIntegerv(GL_TEXTURE_BINDING_2D,&bound);
        glBindTexture(GL_TEXTURE_2D,texture);
        glGetTexLevelParameteriv(GL_TEXTURE_2D,level,GL_TEXTURE_DEPTH_SIZE,&depth);
        glBindTexture(GL_TEXTURE_2D,bound);
        if(depth) return readDepth(texture,level,buffer,offset,x,y,width,height);
    }
    GLint pack=0,alignment=0,row=0;
    glGetIntegerv(GL_PIXEL_PACK_BUFFER_BINDING,&pack);
    glGetIntegerv(GL_PACK_ALIGNMENT,&alignment);
    glGetIntegerv(GL_PACK_ROW_LENGTH,&row);
    bool ok=current && current->bindTarget(GL_READ_FRAMEBUFFER,texture,0,level,0);
    if(ok){
        glBindBuffer(GL_PIXEL_PACK_BUFFER,buffer);
        glPixelStorei(GL_PACK_ALIGNMENT,1);
        glPixelStorei(GL_PACK_ROW_LENGTH,0);
        glReadPixels(x,y,width,height,GL_RGBA,GL_UNSIGNED_BYTE,reinterpret_cast<void*>(offset));
        glPixelStorei(GL_PACK_ALIGNMENT,alignment);
        glPixelStorei(GL_PACK_ROW_LENGTH,row);
        glBindBuffer(GL_PIXEL_PACK_BUFFER,pack);
    }
    return ok && glGetError()==GL_NO_ERROR;
}
JNIEXPORT jboolean JNICALL GPU(readPixel)(JNIEnv* env,jclass,jint id,jobject dest){
    constexpr int w=1,h=1;
    auto ptr=env->GetDirectBufferAddress(dest);
    if(!ptr || w<1 || h<1 || env->GetDirectBufferCapacity(dest)/4<static_cast<jlong>(w)*h) return false;
    Context::drain();
    if(current) current->settle();
    bool ok=current && current->bindTarget(GL_READ_FRAMEBUFFER,id,0,0,0);
    if(ok) glReadPixels(0,0,w,h,GL_RGBA,GL_UNSIGNED_BYTE,ptr);
    return ok && glGetError()==GL_NO_ERROR;
}
JNIEXPORT jboolean JNICALL GPU(clear)(JNIEnv*,jclass,jint color,jint rgba,jint depth,jfloat value,
                                       jint x,jint y,jint width,jint height){
    if(!current) return false;
    current->settle();
    auto& state=current->state;
    // A waiting clear can run inside a pass that samples the texture. Go back to that pass.
    const DrawState old=state;
    if(!current->bindTarget(GL_DRAW_FRAMEBUFFER,color,depth,0,0)) return false;
    // A negative width clears everything, which lets tiled GPUs skip the load.
    if(width<0) state.unclip();else state.scissor(x,y,width,height);
    state.masks(1,1,1);
    if(color){
        GLfloat c[]={((rgba>>16)&255)/255.f,((rgba>>8)&255)/255.f,(rgba&255)/255.f,((rgba>>24)&255)/255.f};
        glClearBufferfv(GL_COLOR,0,c);
    }
    if(depth) glClearBufferfv(GL_DEPTH,0,&value);
    if(old.drawFb!=DrawState::unknown) state.framebuffer(GL_DRAW_FRAMEBUFFER,old.drawFb);
    if(old.rgb>=0) state.masks(old.rgb,old.alpha,old.depth);
    if(old.clipping==1) state.scissor(old.clip[0],old.clip[1],old.clip[2],old.clip[3]);
    else if(old.clipping==0) state.unclip();
    return current->error()==GL_NO_ERROR;
}
}

namespace {
bool checkStatus(JNIEnv* env,GLuint id,bool program,const char* label){
    GLint ok=0;
    if(program) glGetProgramiv(id,GL_LINK_STATUS,&ok);
    else glGetShaderiv(id,GL_COMPILE_STATUS,&ok);
    if(ok) return true;
    char log[2048]={};
    if(program) glGetProgramInfoLog(id,sizeof(log),nullptr,log);
    else glGetShaderInfoLog(id,sizeof(log),nullptr,log);
    env->ThrowNew(env->FindClass("java/lang/IllegalStateException"),(std::string(label)+log).c_str());
    return false;
}
bool attach(JNIEnv* env,GLuint program,GLenum type,jstring source){
    const char* text=env->GetStringUTFChars(source,nullptr);
    if(!text) return false;
    GLuint shader=glCreateShader(type);
    glShaderSource(shader,1,&text,nullptr);
    env->ReleaseStringUTFChars(source,text);
    glCompileShader(shader);
    bool ok=checkStatus(env,shader,false,type==GL_VERTEX_SHADER?"Vertex: ":"Fragment: ");
    if(ok) glAttachShader(program,shader);
    glDeleteShader(shader);
    return ok;
}
}
extern "C" JNIEXPORT jint JNICALL GPU(link)(JNIEnv* env,jclass,jstring vs,jstring fs,jobjectArray names){
    GLuint program=glCreateProgram();
    if(!program) return 0;
    if(attach(env,program,GL_VERTEX_SHADER,vs) && attach(env,program,GL_FRAGMENT_SHADER,fs)){
        jsize count=env->GetArrayLength(names);
        for(jsize i=0;i<count;++i){
            auto name=static_cast<jstring>(env->GetObjectArrayElement(names,i));
            if(!name) break;
            const char* p=env->GetStringUTFChars(name,nullptr);
            if(!p) break;
            glBindAttribLocation(program,i,p);
            env->ReleaseStringUTFChars(name,p);
            env->DeleteLocalRef(name);
        }
        if(!env->ExceptionCheck()){
            glProgramParameteri(program,GL_PROGRAM_BINARY_RETRIEVABLE_HINT,GL_TRUE);
            glLinkProgram(program);
            if(checkStatus(env,program,true,"Link: ")) return program;
        }
    }
    glDeleteProgram(program);
    return 0;
}
// Driver binaries are optional. A rejected cache entry always falls back
// to compiling the verified sources with the usual error reporting.
extern "C" JNIEXPORT jint JNICALL GPU(restoreProgram)(JNIEnv* env,jclass,jbyteArray data){
    jsize bytes=env->GetArrayLength(data);
    if(bytes<=4 || bytes>524288) return 0;
    auto src=env->GetByteArrayElements(data,nullptr);
    if(!src) return 0;
    GLenum format=0;
    std::memcpy(&format,src,4);
    Context::drain();
    GLuint id=glCreateProgram();
    if(id) glProgramBinary(id,format,src+4,bytes-4);
    env->ReleaseByteArrayElements(data,src,JNI_ABORT);
    GLint linked=0;
    if(id) glGetProgramiv(id,GL_LINK_STATUS,&linked);
    if(glGetError()==GL_NO_ERROR && linked) return id;
    if(id) glDeleteProgram(id);
    return 0;
}
extern "C" JNIEXPORT jbyteArray JNICALL GPU(storeProgram)(JNIEnv* env,jclass,jint id){
    GLint size=0;
    Context::drain();
    glGetProgramiv(id,GL_PROGRAM_BINARY_LENGTH,&size);
    if(glGetError()!=GL_NO_ERROR || size<=0 || size>524284) return nullptr;
    auto data=std::make_unique<jbyte[]>(size+4);
    GLenum format=0;
    GLsizei length=0;
    glGetProgramBinary(id,size,&length,&format,data.get()+4);
    if(glGetError()!=GL_NO_ERROR || length<=0 || length>size) return nullptr;
    std::memcpy(data.get(),&format,4);
    auto result=env->NewByteArray(length+4);
    if(result) env->SetByteArrayRegion(result,0,length+4,data.get());
    return result;
}
extern "C" JNIEXPORT void JNICALL GPU(releaseProgram)(JNIEnv*,jclass,jint id){
    if(current->state.program==id) current->state.program=-1;
    glDeleteProgram(id);
}

extern "C" {
JNIEXPORT jlong JNICALL GPU(fence)(JNIEnv*,jclass){
    return current?current->clock.promise():0;
}
JNIEXPORT jint JNICALL GPU(waitFence)(JNIEnv*,jclass,jlong sync,jlong timeout){
    return current?current->clock.await(uint64_t(sync)/2,timeout>0?uint64_t(timeout):0):GL_WAIT_FAILED;
}
JNIEXPORT void JNICALL GPU(deleteFence)(JNIEnv*,jclass,jlong){}
JNIEXPORT jboolean JNICALL GPU(blit)(JNIEnv*,jclass,jint src,jint dst,jint srcLevel,jint dstLevel,jint sx,jint sy,
                                      jint dx,jint dy,jint w,jint h,jboolean depth){
    if(!current) return false;
    current->settle();
    if(!current->bindTarget(GL_READ_FRAMEBUFFER,depth?0:src,depth?src:0,depth?0:srcLevel,depth?srcLevel:0) ||
       !current->bindTarget(GL_DRAW_FRAMEBUFFER,depth?0:dst,depth?dst:0,depth?0:dstLevel,depth?dstLevel:0)) return false;
    current->state.unclip();
    glBlitFramebuffer(sx,sy,sx+w,sy+h,dx,dy,dx+w,dy+h,
                      depth?GL_DEPTH_BUFFER_BIT:GL_COLOR_BUFFER_BIT,GL_NEAREST);
    return current->error()==GL_NO_ERROR;
}
}

extern "C" {
JNIEXPORT jint JNICALL GPU(beginPass)(JNIEnv*,jclass,jint color,jint depth,jint cm,jint dm,jint w,jint h,jboolean clear,jint rgba,jboolean clearDepth,jfloat z){
    if(!current) return 0;
    current->settle();
    GLuint fb=current->bindTarget(GL_DRAW_FRAMEBUFFER,color,depth,cm,dm);
    if(!fb) return 0;
    auto& state=current->state;
    if(state.width!=w || state.height!=h){
        glViewport(0,0,w,h);
        state.width=w;state.height=h;
    }
    state.unclip();
    if(clear || clearDepth) state.masks(1,1,1);
    if(clear){
        GLfloat c[]={((rgba>>16)&255)/255.f,((rgba>>8)&255)/255.f,(rgba&255)/255.f,((rgba>>24)&255)/255.f};
        glClearBufferfv(GL_COLOR,0,c);
    }
    if(clearDepth) glClearBufferfv(GL_DEPTH,0,&z);
    return fb;
}
// The next operation sets the target, scissor and masks it needs. Checking
// once per pass still reports a failed draw without a query for every draw.
JNIEXPORT jint JNICALL GPU(endPass)(JNIEnv*,jclass,jint){return current?current->error():glGetError();}
JNIEXPORT jstring JNICALL GPU(drawPath)(JNIEnv* env,jclass){
    char text[160]="no context";
    if(current){
        auto& t=current->terrain;
        int arenas=0;
        for(auto& a:t.arenas) arenas+=a->memory.id!=0;
        std::snprintf(text,sizeof(text),"%d shared buffers, %s, %s (%.0f and %.0f ns per draw)",arenas,
            current->caps.storage?"always mapped":"mapped per write",
            !t.usable?"separate draws":!t.indirect?current->caps.multiIndirect?"direct draws, the indirect test failed":"direct draws, no indirect ones offered":t.method<0?"still measuring":t.method?"indirect draws":"direct draws",
            t.drawn[0]?t.cost[0]/t.drawn[0]:0.,t.drawn[1]?t.cost[1]/t.drawn[1]:0.);
    }
    return env->NewStringUTF(text);
}
// The game will not read these again, or will replace every pixel. A tiled GPU then
// skips copying them between its tile memory and main memory.
JNIEXPORT void JNICALL GPU(discard)(JNIEnv*,jclass,jint color,jint depth,jboolean dropColor,jboolean dropDepth){
    if(!current) return;
    current->settle();
    if(!current->bindTarget(GL_DRAW_FRAMEBUFFER,color,depth,0,0)) return;
    GLenum list[2];
    int n=0;
    if(dropColor) list[n++]=GL_COLOR_ATTACHMENT0;
    if(dropDepth && depth) list[n++]=GL_DEPTH_ATTACHMENT;
    if(n) glInvalidateFramebuffer(GL_DRAW_FRAMEBUFFER,n,list);
}
JNIEXPORT void JNICALL GPU(scissor)(JNIEnv*,jclass,jint x,jint y,jint w,jint h){
    if(w<0) current->state.unclip();
    else current->state.scissor(x,y,w,h);
}
JNIEXPORT void JNICALL GPU(pipeline)(JNIEnv*,jclass,jint program,jboolean cull,jboolean rgb,jboolean alpha,
                                     jboolean depth,jint test,jint src,jint dst,jint srcA,jint dstA){
    current->state.pipeline(program,cull,rgb,alpha,depth,test,src,dst,srcA,dstA);
}
JNIEXPORT jint JNICALL GPU(location)(JNIEnv* env,jclass,jint program,jstring name,jboolean block){
    const char* text=env->GetStringUTFChars(name,nullptr);
    if(!text) return -1;
    GLint loc=block?static_cast<GLint>(glGetUniformBlockIndex(program,text)):glGetUniformLocation(program,text);
    env->ReleaseStringUTFChars(name,text);
    if(block && loc>=0) glUniformBlockBinding(program,loc,loc);
    return loc;
}
JNIEXPORT void JNICALL GPU(uniform)(JNIEnv*,jclass,jint block,jint buffer,jlong offset,jlong size){
    current->state.uniform(block,buffer,offset,size);
}
JNIEXPORT void JNICALL GPU(bind)(JNIEnv*,jclass,jint loc,jint slot,jint target,jint texture,jint sampler){
    current->state.texture(slot,target,texture,sampler<0?0:sampler);
    if(sampler<0) current->state.select(slot); // Below zero, a mod's own texture is about to set its filter.
    if(loc>=0) glUniform1i(loc,slot); // Negative when already assigned.
}
JNIEXPORT void JNICALL GPU(vertexStream)(JNIEnv* env,jclass,jint buffer,jint stride,jlong offset,jintArray layout){
    jint words[16*4]{};
    int size=env->GetArrayLength(layout);
    if(size>64 || size%4){
        env->ThrowNew(env->FindClass("java/lang/IllegalArgumentException"),"Invalid GLES vertex layout");
        return;
    }
    if(size) env->GetIntArrayRegion(layout,0,size,words);
    if(!env->ExceptionCheck()) current->stream.setup(buffer,stride,offset,words,size/4);
}
// Each command changes a vertex stream, binds a UBO range or draws indices.
constexpr int BATCH=384*6; // Same capacity as Pass.commands.
JNIEXPORT jint JNICALL GPU(indexedBatch)(JNIEnv* env,jclass,jintArray data,jint size){
    jint words[BATCH];
    if(!data || size<=0 || size>BATCH || size%6 || size>env->GetArrayLength(data)) return GL_INVALID_VALUE;
    env->GetIntArrayRegion(data,0,size,words);
    if(env->ExceptionCheck()) return GL_INVALID_VALUE;
    GLuint bound=0;
    for(int i=0;i<size;i+=6){
        const jint* cmd=words+i;
        GLuint id=cmd[1];
        if(cmd[0]==-2){
            current->stream.bind(id,0);
            continue;
        }
        if(cmd[0]==-1){
            current->state.uniform(cmd[2],id,cmd[3],cmd[4]);
            continue;
        }
        if(bound!=id){
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,id);
            bound=id;
        }
        auto offset=reinterpret_cast<const void*>(static_cast<intptr_t>(cmd[3])*cmd[2]);
        GLenum type=cmd[2]==2?GL_UNSIGNED_SHORT:GL_UNSIGNED_INT;
        if(cmd[5]==1) glDrawElements(cmd[0],cmd[4],type,offset);
        else glDrawElementsInstanced(cmd[0],cmd[4],type,offset,cmd[5]);
    }
    return current->error();
}
JNIEXPORT void JNICALL GPU(draw)(JNIEnv*,jclass,jint mode,jint index,jint bytes,jint first,jint count,jint instances){
    if(index){
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,index);
        glDrawElementsInstanced(mode,count,bytes==2?GL_UNSIGNED_SHORT:GL_UNSIGNED_INT,
            reinterpret_cast<const void*>(static_cast<intptr_t>(first)*bytes),instances);
    }else glDrawArrays(mode,first,count);
}
}

// Copies a finished Vivecraft eye. The headset and the simulated headset in the
// emulator share it, so the test sees the same picture as the player.
namespace {
struct EyeCopy {
    GLuint colorProgram=0,colorSampler=0,colorVao=0;
    // With write control the encoded colour is stored as is. This skips a pow()
    // decode in the shader and the matching hardware encode for every pixel.
    static constexpr GLenum SRGB_WRITE=0x8DB9; // GL_FRAMEBUFFER_SRGB_EXT
    bool rawColor=false;
    bool init(JNIEnv* env,bool srgb,bool plain=false){
        rawColor=srgb && hasExtension("GL_EXT_sRGB_write_control");
        // Minecraft's RGBA8 targets contain display-encoded RGB. OpenXR
        // consumes linear light, with automatic encoding on sRGB attachments.
        const char* vs=R"(#version 300 es
out highp vec2 uv;
void main(){
    uv=vec2(float((gl_VertexID<<1)&2),float(gl_VertexID&2));
    gl_Position=vec4(uv*2.0-1.0,0.0,1.0);
})";
        const char* fs=R"(#version 300 es
precision highp float;
in highp vec2 uv;
uniform highp sampler2D eye;
out vec4 color;
void main(){
    vec3 c=texture(eye,uv).rgb;
    vec3 linearRGB=mix(pow((c+0.055)/1.055,vec3(2.4)),c/12.92,lessThanEqual(c,vec3(0.04045)));
    color=vec4(linearRGB,1.0);
})";
        const char* rawFs=R"(#version 300 es
precision highp float;
in highp vec2 uv;
uniform highp sampler2D eye;
out vec4 color;
void main(){color=vec4(texture(eye,uv).rgb,1.0);}
)";
        if(rawColor || plain) fs=rawFs;
        colorProgram=glCreateProgram();
        if(!colorProgram) return false;
        for(int i=0;i<2;i++){
            GLuint shader=glCreateShader(i?GL_FRAGMENT_SHADER:GL_VERTEX_SHADER);
            glShaderSource(shader,1,i?&fs:&vs,nullptr);
            glCompileShader(shader);
            bool ok=checkStatus(env,shader,false,"Quest eye shader: ");
            if(ok) glAttachShader(colorProgram,shader);
            glDeleteShader(shader);
            if(!ok) return false;
        }
        glLinkProgram(colorProgram);
        if(!checkStatus(env,colorProgram,true,"Quest eye link: ")) return false;
        glGenVertexArrays(1,&colorVao);
        glGenSamplers(1,&colorSampler);
        glSamplerParameteri(colorSampler,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
        glSamplerParameteri(colorSampler,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
        glSamplerParameteri(colorSampler,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);
        glSamplerParameteri(colorSampler,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
        return colorVao && colorSampler;
    }
    void draw(GLuint texture,int w,int h){
        glDisable(GL_SCISSOR_TEST);
        glDisable(GL_DEPTH_TEST);
        glDisable(GL_CULL_FACE);
        glDisable(GL_BLEND);
        glDisable(GL_STENCIL_TEST);
        glColorMask(GL_TRUE,GL_TRUE,GL_TRUE,GL_TRUE);
        glViewport(0,0,w,h);
        glUseProgram(colorProgram);
        glBindVertexArray(colorVao);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D,texture);
        glBindSampler(0,colorSampler);
        // Every pixel is replaced, so do not load the old image.
        constexpr GLenum old=GL_COLOR_ATTACHMENT0;
        glInvalidateFramebuffer(GL_DRAW_FRAMEBUFFER,1,&old);
        if(rawColor) glDisable(SRGB_WRITE);
        glDrawArrays(GL_TRIANGLES,0,3);
        if(rawColor) glEnable(SRGB_WRITE);
        glBindSampler(0,0);
        glBindTexture(GL_TEXTURE_2D,0);
        glBindVertexArray(0);
        glUseProgram(0);
    }
    void close(){
        if(colorProgram) glDeleteProgram(colorProgram);
        if(colorSampler) glDeleteSamplers(1,&colorSampler);
        if(colorVao) glDeleteVertexArrays(1,&colorVao);
        colorProgram=colorSampler=colorVao=0;
    }
};
}
#ifdef VOXY_XR
#include "quest_xr.h"
#elif defined(VOXY_BENCH)
#include "../bench/bench_xr.h"
#else
#include "simulated_xr.h"
#endif

#define QUEST_GL(name) Java_dev_voxyquest_vivecraft_QuestGraphics_##name
extern "C" {
JNIEXPORT void JNICALL QUEST_GL(mipmap)(JNIEnv*,jclass,jint id){
    GLint previous;
    glGetIntegerv(GL_TEXTURE_BINDING_2D,&previous);
    glBindTexture(GL_TEXTURE_2D,id);
    glGenerateMipmap(GL_TEXTURE_2D);
    glBindTexture(GL_TEXTURE_2D,previous);
}
JNIEXPORT jint JNICALL QUEST_GL(error)(JNIEnv*,jclass){return glGetError();}
JNIEXPORT jboolean JNICALL QUEST_GL(isStencil)(JNIEnv*,jobject){return glIsEnabled(GL_STENCIL_TEST);}
JNIEXPORT void JNICALL QUEST_GL(setStencil)(JNIEnv*,jobject,jboolean on){
    if(on) glEnable(GL_STENCIL_TEST);else glDisable(GL_STENCIL_TEST);
}
JNIEXPORT void JNICALL QUEST_GL(flush)(JNIEnv*,jobject){glFlush();}
}
