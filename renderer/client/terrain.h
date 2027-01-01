#pragma once
// Included once by gpu.cpp. Cheap streaming and terrain batching.
//
// Minecraft gives every chunk section its own vertex buffer and uniform range.
// At 16 chunks that is thousands of buffer and uniform changes per frame, and most
// of the frame's CPU time went to the driver. Here sections share a few large
// buffers. The spare high bytes of the light coordinates hold the section's slot,
// so its position comes from one table and all sections draw in one call.
#include <algorithm>
#include <cmath>
#include <map>
#include <mutex>
#include <shared_mutex>
#include <unordered_map>
#include <vector>

namespace {
bool hasExtension(const char* name){
    GLint n=0;
    glGetIntegerv(GL_NUM_EXTENSIONS,&n);
    for(GLint i=0;i<n;i++){
        auto text=reinterpret_cast<const char*>(glGetStringi(GL_EXTENSIONS,i));
        if(text && !std::strcmp(text,name)) return true;
    }
    return false;
}
// Counts finished GPU frames, so buffers are reused without waiting or guessing.
struct FrameClock {
    uint64_t now=1,done=0;
    std::deque<std::pair<uint64_t,GLsync>> fences;
    void poll(){
        while(!fences.empty()){
            auto status=glClientWaitSync(fences.front().second,0,0);
            if(status!=GL_ALREADY_SIGNALED && status!=GL_CONDITION_SATISFIED) break;
            done=fences.front().first;
            glDeleteSync(fences.front().second);
            fences.pop_front();
        }
    }
    void end(){
        // A driver that cannot make a fence only stops reuse until a later one.
        if(auto sync=glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE,0)) fences.emplace_back(now,sync);
        now++;asked=0;
        poll();
    }
    // The game asks for about twenty fences in each frame, and every one goes to the driver.
    // The one at the end of the frame tells the same a moment later.
    int asked=0;
    int64_t promise(){
        if(++asked>200) end(); // Nothing is shown, so no frame ends.
        return int64_t(now)*2+1; // Odd, unlike a pointer.
    }
    GLenum await(uint64_t frame,uint64_t nanos){
        if(frame<=done) return GL_ALREADY_SIGNALED;
        if(!nanos) return GL_TIMEOUT_EXPIRED;
        if(frame>=now) end();
        for(auto& f:fences) if(f.first>=frame) return glClientWaitSync(f.second,GL_SYNC_FLUSH_COMMANDS_BIT,nanos);
        return frame<=done?GL_ALREADY_SIGNALED:GL_TIMEOUT_EXPIRED;
    }
};
constexpr GLbitfield PERSISTENT=0x0040,COHERENT=0x0080; // GL_EXT_buffer_storage
using BufferStorage=void(*)(GLenum,GLsizeiptr,const void*,GLbitfield);
struct Capabilities {
    BufferStorage storage=nullptr;
    void (*multiIndirect)(GLenum,GLenum,const void*,GLsizei,GLsizei)=nullptr;
    void (*drawBase)(GLenum,GLsizei,GLenum,const void*,GLint)=nullptr;
    GLint uniformBytes=0,uniformAlign=256;
    void load(){
        GLint major=3,minor=0;
        glGetIntegerv(GL_MAJOR_VERSION,&major);glGetIntegerv(GL_MINOR_VERSION,&minor);
        int version=major*10+minor;
        auto find=[](const char* name){return eglGetProcAddress(name);};
        if(version>=31 && hasExtension("GL_EXT_buffer_storage"))
            storage=reinterpret_cast<BufferStorage>(find("glBufferStorageEXT"));
        if(version>=31 && hasExtension("GL_EXT_multi_draw_indirect"))
            multiIndirect=reinterpret_cast<decltype(multiIndirect)>(find("glMultiDrawElementsIndirectEXT"));
        if(version>=32) drawBase=reinterpret_cast<decltype(drawBase)>(find("glDrawElementsBaseVertex"));
        glGetIntegerv(GL_MAX_UNIFORM_BLOCK_SIZE,&uniformBytes);
        glGetIntegerv(GL_UNIFORM_BUFFER_OFFSET_ALIGNMENT,&uniformAlign);
        uniformAlign=std::max(uniformAlign,16);
    }
};
// A mapped buffer that stays mapped where the driver allows it.
struct Mapped {
    GLuint id=0;
    GLsizeiptr size=0;
    unsigned char* always=nullptr;
    bool create(const Capabilities& caps,GLsizeiptr bytes){
        while(glGetError()!=GL_NO_ERROR){}
        glGenBuffers(1,&id);
        glBindBuffer(GL_COPY_WRITE_BUFFER,id);
        size=bytes;
        if(caps.storage){
            constexpr GLbitfield bits=GL_MAP_WRITE_BIT|PERSISTENT|COHERENT;
            caps.storage(GL_COPY_WRITE_BUFFER,bytes,nullptr,bits);
            if(glGetError()==GL_NO_ERROR)
                always=static_cast<unsigned char*>(glMapBufferRange(GL_COPY_WRITE_BUFFER,0,bytes,bits));
            if(!always){
                while(glGetError()!=GL_NO_ERROR){}
                glDeleteBuffers(1,&id);
                glGenBuffers(1,&id);
                glBindBuffer(GL_COPY_WRITE_BUFFER,id);
            }
        }
        if(!always) glBufferData(GL_COPY_WRITE_BUFFER,bytes,nullptr,GL_DYNAMIC_DRAW);
        bool ok=glGetError()==GL_NO_ERROR;
        glBindBuffer(GL_COPY_WRITE_BUFFER,0);
        if(!ok) destroy();
        return ok;
    }
    // The caller only writes ranges that no unfinished frame reads.
    bool write(GLintptr at,const void* from,GLsizeiptr bytes){
        if(always){std::memcpy(always+at,from,bytes);return true;}
        glBindBuffer(GL_COPY_WRITE_BUFFER,id);
        auto to=glMapBufferRange(GL_COPY_WRITE_BUFFER,at,bytes,GL_MAP_WRITE_BIT|GL_MAP_UNSYNCHRONIZED_BIT|GL_MAP_INVALIDATE_RANGE_BIT);
        if(to) std::memcpy(to,from,bytes);
        bool ok=to && glUnmapBuffer(GL_COPY_WRITE_BUFFER);
        glBindBuffer(GL_COPY_WRITE_BUFFER,0);
        return ok;
    }
    void destroy(){
        if(id) glDeleteBuffers(1,&id); // Also ends a mapping.
        id=0;always=nullptr;size=0;
    }
};
// Short-lived data for draw calls. A block returns after its last frame finished.
struct Stream {
    static constexpr GLsizeiptr BLOCK=1<<20;
    Mapped block;
    GLsizeiptr used=0;
    struct Old {uint64_t frame;Mapped block;};
    std::deque<Old> old;
    bool push(const Capabilities& caps,const FrameClock& clock,const void* data,GLsizeiptr bytes,GLsizeiptr align,GLuint& id,GLintptr& at){
        if(bytes>BLOCK) return false;
        used=(used+align-1)/align*align;
        if(!block.id || used+bytes>BLOCK){
            if(block.id) old.push_back({clock.now,block});
            block={};used=0;
            if(!old.empty() && old.front().frame<=clock.done){block=old.front().block;old.pop_front();}
            else if(!block.create(caps,BLOCK)) return false;
        }
        if(!block.write(used,data,bytes)) return false;
        id=block.id;at=used;used+=bytes;
        return true;
    }
    void trim(const FrameClock& clock){
        // Keep a few spare blocks from the busiest moments, not all of them.
        while(old.size()>6 && old.front().frame<=clock.done){old.front().block.destroy();old.pop_front();}
    }
};
// The game rewrites some buffers before every draw. Recycle finished ones,
// because creating and freeing GPU memory each time is slow on the headset.
struct BufferPool {
    struct Spare {GLuint id;uint64_t frame;};
    std::map<GLsizeiptr,std::deque<Spare>> sizes;
    GLsizeiptr held=0;
    static constexpr GLsizeiptr LIMIT=32<<20;
    static GLsizeiptr rounded(GLsizeiptr bytes){
        GLsizeiptr size=1024;
        while(size<bytes) size*=2;
        return size;
    }
    GLuint take(GLsizeiptr size,const FrameClock& clock){
        auto found=sizes.find(size);
        if(found!=sizes.end() && !found->second.empty() && found->second.front().frame<=clock.done){
            GLuint id=found->second.front().id;
            found->second.pop_front();
            held-=size;
            return id;
        }
        return 0;
    }
    void give(GLuint id,GLsizeiptr size,const FrameClock& clock){
        if(held+size>LIMIT){glDeleteBuffers(1,&id);return;}
        sizes[size].push_back({id,clock.now});
        held+=size;
    }
    void trim(const FrameClock& clock){
        for(auto& [size,spares]:sizes)
            while(!spares.empty() && spares.front().frame+240<clock.now){
                glDeleteBuffers(1,&spares.front().id);
                spares.pop_front();
                held-=size;
            }
    }
};

// Which parts of the block atlas have holes. The game draws grass, logs and leaves with one
// shader that may leave out pixels, and a tiled GPU cannot skip hidden pixels for such a
// shader. So quads without any hole are found here and drawn without that test.
struct Atlas {
    int w=0,h=0;
    int version=0;
    std::mutex used; // Builder threads look here too.
    std::vector<bool> opaque;
    struct Sprite {bool solid=false,leaf=false;};
    std::unordered_map<uint64_t,Sprite> sprites;
    void read(DrawState& state,GLuint texture,int width,int height){
        std::lock_guard<std::mutex> lock(used);
        version++;
        w=h=0;
        sprites.clear();
        if(width<1 || height<1 || width>8192 || height>8192) return;
        GLuint fb=0,before=state.readFb;
        glGenFramebuffers(1,&fb);
        state.framebuffer(GL_READ_FRAMEBUFFER,fb);
        glFramebufferTexture2D(GL_READ_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,texture,0);
        bool ok=glCheckFramebufferStatus(GL_READ_FRAMEBUFFER)==GL_FRAMEBUFFER_COMPLETE;
        if(ok){
            opaque.assign(size_t(width)*height,false);
            std::vector<unsigned char> rows(size_t(width)*4*64);
            for(int y=0;y<height;y+=64){
                int n=std::min(64,height-y);
                glReadPixels(0,y,width,n,GL_RGBA,GL_UNSIGNED_BYTE,rows.data());
                for(size_t i=0,at=size_t(y)*width;i<size_t(width)*n;i++) opaque[at+i]=rows[i*4+3]==255;
            }
        }
        state.framebuffer(GL_READ_FRAMEBUFFER,before==DrawState::unknown?0:before);
        glDeleteFramebuffers(1,&fb);
        state.deleted(fb);
        if(ok){w=width;h=height;}
    }
    // The part of the atlas a quad shows.
    Sprite* find(const unsigned char* quad,int stride){
        float lowU=2,lowV=2,highU=-1,highV=-1;
        for(int i=0;i<4;i++){
            float uv[2];
            std::memcpy(uv,quad+i*stride+16,sizeof(uv));
            lowU=std::min(lowU,uv[0]);highU=std::max(highU,uv[0]);
            lowV=std::min(lowV,uv[1]);highV=std::max(highV,uv[1]);
        }
        if(!(lowU>=0 && lowV>=0 && highU<=1 && highV<=1)) return nullptr;
        int x=int(std::lround(lowU*w)),y=int(std::lround(lowV*h)),r=int(std::lround(highU*w)),b=int(std::lround(highV*h));
        uint64_t key=uint64_t(x)|uint64_t(y)<<16|uint64_t(r)<<32|uint64_t(b)<<48;
        auto [it,fresh]=sprites.try_emplace(key);
        if(fresh){
            bool solid=r>x && b>y;
            for(int j=y;j<b && solid;j++) for(int i=x;i<r && solid;i++) solid=opaque[size_t(j)*w+i];
            it->second.solid=solid;
        }
        return &it->second;
    }
};

struct Terrain {
    static constexpr GLsizeiptr ARENA=8<<20; // Large ones take long to create.
    static constexpr int SLOTS=4096,UNIT=256; // Slots fit one 64 KB uniform range.
    struct Command {GLuint count,instances,first;GLint base;GLuint reserved;};
    struct Entry {
        jint v[4]{};
        bool operator!=(const Entry& e) const {return v[0]!=e.v[0] || v[1]!=e.v[1] || v[2]!=e.v[2] || v[3]!=e.v[3];}
    };
    struct Place {int to;double x,y,z;};
    struct Arena {
        Mapped memory;
        std::map<GLsizeiptr,GLsizeiptr> free; // Offset to length.
        std::vector<Entry> table;
        std::vector<int> slots; // Unused ones.
        int top=0,live=0;
        GLsizeiptr left=0;
        int kind=0; // 0 opaque, 1 transparent, 2 the sorted indices of transparent ones.
        bool dirty=true;
        // Finished frames release older copies, so a change never waits for the GPU.
        struct Copy {Mapped memory;uint64_t used=0;};
        std::vector<Copy> copies;
        size_t copy=0;
        std::vector<Command> commands;
        std::vector<Place> places; // Where each section's commands end.
    };
    // Half the faces of a section point away from the player. The GPU used to transform
    // them all before it dropped them. So faces are stored by direction, and a draw leaves
    // out directions that nobody can see. The order lets the usual choices join up.
    enum Side {WEST,NORTH,UP,ANY,SOUTH,EAST,DOWN,SIDES};
    // Within each direction come quads without holes and then the outside of leaves. After all
    // directions follow the faces between two leaf blocks, and last everything else with holes.
    // From far away leaves need no holes, and then nothing between them can show.
    enum Look {SOLID,LEAF,INNER,HOLES};
    // Two simpler copies for far away. In the first, equal faces side by side become one, up to two
    // blocks wide, which keeps every shape. The second also moves every corner to a grid of two
    // blocks. Most faces then collapse to nothing, and the ones that are left grow to close the gap.
    // All sections use the same grid, so neighbours still meet. Heights only go down, so where the
    // detail changes the closer section covers the step.
    static constexpr int LODS=2;
    static constexpr int GROUPS=4*SIDES;
    static constexpr int group(int side,int look){return look<=LEAF?side*2+look:SIDES*look+side;}
    static constexpr int sideOf(int g){return g<2*SIDES?g/2:g%SIDES;}
    static constexpr int lookOf(int g){return g<2*SIDES?g%2:g/SIDES;}
    struct Sides {
        GLuint first[GROUPS+1]{}; // Quads.
        float edge[SIDES]{};      // The outermost plane against the direction the side faces.
        bool split=false,looks=false;
        // Simpler copies for far away, after everything else.
        GLuint lod[LODS][SIDES+1]{};
        bool far=false;
    };
    Atlas atlas;
    Atlas* pixels=&atlas; // A builder thread looks at the one of the renderer.
    // Which of a section's faces to draw from where the player is.
    struct State {int8_t level=-1;bool distant=false;uint8_t sides=0;};
    struct Section {
        int arena=-1,slot=0;GLsizeiptr at=0,bytes=0;Sides sides{};
        GLuint vertex=0; // The first one, in the shared buffer.
        // Its part of a list in packs.h.
        int x=0,y=0,z=0,pack=-1;
        bool packed=false,fit=false,layer=false;
        uint32_t checked=0; // The search that found out whether it fits.
        uint32_t stood=0;   // And where the player stood then, see Packs::stand.
        uint32_t listed=0;  // The last list of drawSections that has it.
        int order=0;        // Place in the list.
        State made;
        uint64_t shown=0;
        GLuint first[2]{},count[2]{};
    };
    std::vector<std::unique_ptr<Arena>> arenas;
    std::vector<Section> sections;
    std::vector<int> spare;
    struct Freed {uint64_t frame;Section section;};
    std::deque<Freed> freed;
    uint32_t area=0; // Of the sections added next.
    std::unordered_map<uint64_t,int> homes;
    std::vector<unsigned char> scratch;
    // Drivers differ in which call costs less, so time both on real frames.
    double cost[2]{};
    long drawn[2]{};
    int method=-1; // 0 loops, 1 is indirect, -1 still measures.
    int trials=0;
    bool usable=false,indirect=false,lods=true;
    uint64_t triangles[2]{}; // For the log: all, and the ones that may have holes.
    uint64_t calls=0;        // And how often the driver was asked to draw them.

    static Side side(const unsigned char* quad,int stride,float& plane){
        float p[4][3];
        for(int i=0;i<4;i++) std::memcpy(p[i],quad+i*stride,sizeof(p[i]));
        for(int axis=0;axis<3;axis++){
            plane=p[0][axis];
            if(p[1][axis]!=plane || p[2][axis]!=plane || p[3][axis]!=plane) continue;
            // Which way its corners run around decides what the GPU calls the front.
            int u=(axis+1)%3,v=(axis+2)%3;
            float turn=(p[2][u]-p[0][u])*(p[3][v]-p[1][v])-(p[2][v]-p[0][v])*(p[3][u]-p[1][u]);
            if(!(turn!=0)) return ANY;
            constexpr Side sides[3][2]={{WEST,EAST},{DOWN,UP},{NORTH,SOUTH}};
            return sides[axis][turn>0];
        }
        return ANY; // Plants and other slanted faces.
    }
    // Whether these faces look the same: the texture, and nearly the same color and light at every corner.
    static bool alike(const unsigned char* const* quads,int n,int stride,int slack){
        float middle[2]{};
        int low[5]={255,255,255,255,255},high[5]{};
        for(int q=0;q<n;q++){
            float uv[2]{};
            for(int c=0;c<4;c++){
                const auto* v=quads[q]+c*stride;
                float at[2];
                std::memcpy(at,v+16,sizeof(at));
                uv[0]+=at[0];uv[1]+=at[1];
                const int look[5]={v[12],v[13],v[14],v[24],v[26]};
                for(int i=0;i<5;i++){low[i]=std::min(low[i],look[i]);high[i]=std::max(high[i],look[i]);}
            }
            if(!q){middle[0]=uv[0];middle[1]=uv[1];}
            else if(std::abs(uv[0]-middle[0])>1e-5f || std::abs(uv[1]-middle[1])>1e-5f) return false;
        }
        for(int i=0;i<5;i++) if(high[i]-low[i]>slack*(i<3?1:2)) return false;
        return true;
    }
    // Appends the simpler copies to scratch, which holds the n quads that count here first.
    void simplify(GLsizeiptr quads,GLsizeiptr n,int stride,bool water,Sides& out){
        const GLsizeiptr quad=stride*4;
        static thread_local std::vector<unsigned char> moved,next[SIDES];
        struct Cell {uint32_t stamp=0;int quad=0;};
        static thread_local std::vector<Cell> cells(SIDES*17*256);
        static thread_local uint32_t stamp=0;
        static thread_local std::vector<int> whole;
        GLuint total=GLuint(quads);
        for(int level=0;level<LODS;level++){
            const int grid=1<<level,across=16/grid;
            if(!++stamp){for(auto& c:cells) c.stamp=0;stamp=1;}
            for(auto& list:next) list.clear();
            whole.clear();
            moved.assign(scratch.begin(),scratch.begin()+n*quad);
            for(GLsizeiptr i=0;i<n;i++){
                auto* data=moved.data()+i*quad;
                float p[4][3],low[3]={99,99,99},high[3]={-99,-99,-99};
                for(int c=0;c<4;c++){
                    std::memcpy(p[c],data+c*stride,sizeof(p[c]));
                    for(int a=0;a<3;a++){
                        if(level && (!water || a!=1)) p[c][a]=std::floor(p[c][a]/grid)*grid;
                        low[a]=std::min(low[a],p[c][a]);high[a]=std::max(high[a],p[c][a]);
                    }
                    std::memcpy(data+c*stride,p[c],sizeof(p[c]));
                }
                const int thin=(high[0]==low[0])+(high[1]==low[1])+(high[2]==low[2]);
                if(thin>1) continue;
                float plane=0;
                const Side s=side(data,stride,plane);
                const int axis=s==WEST || s==EAST?0:s==UP || s==DOWN?1:2,u=(axis+1)%3,v=(axis+2)%3;
                if(s!=ANY && low[u]>=0 && low[v]>=0 && high[u]<=16 && high[v]<=16 && plane>=0 && plane<=16 &&
                   high[u]-low[u]==grid && high[v]-low[v]==grid && std::fmod(low[u],float(grid))==0 && std::fmod(low[v],float(grid))==0){
                    // Water lies a little below the block's top.
                    const int at=((s*17+int(plane))*across+int(low[u])/grid)*across+int(low[v])/grid;
                    if(cells[at].stamp!=stamp){
                        cells[at]={stamp,int(i)};
                        whole.push_back(at);
                        continue;
                    }
                }
                next[water?UP:s].insert(next[water?UP:s].end(),data,data+quad);
            }
            const int slack=level?28:12;
            for(int at:whole){
                if(cells[at].stamp!=stamp) continue; // Already part of another.
                const int cv=at%across,cu=at/across%across,s=at/(across*across)/17;
                // Pairs start on even places, so that all sections join the same way.
                const int from=at-(cu&1)*across-(cv&1);
                const unsigned char* found[4]{};
                for(int k=0;k<4;k++){auto& c=cells[from+(k>>1)*across+(k&1)];if(c.stamp==stamp) found[k]=moved.data()+c.quad*quad;}
                const int me=(cu&1)*2+(cv&1);
                float base=0,other=0;
                std::memcpy(&base,found[me]+(s==UP || s==DOWN?4:s==WEST || s==EAST?0:8),4);
                auto flat=[&](int k){
                    if(!found[k]) return false;
                    std::memcpy(&other,found[k]+(s==UP || s==DOWN?4:s==WEST || s==EAST?0:8),4);
                    return other==base;
                };
                int take=1<<me;
                if(flat(0) && flat(1) && flat(2) && flat(3) && alike(found,4,stride,slack)) take=15;
                else for(int k:{me^1,me^2}) if(flat(k)){
                    const unsigned char* two[2]={found[me],found[k]};
                    if(alike(two,2,stride,slack)){take|=1<<k;break;}
                }
                const int axis=s==WEST || s==EAST?0:s==UP || s==DOWN?1:2,u=(axis+1)%3,v=(axis+2)%3;
                float lowU=99,highU=-99,lowV=99,highV=-99;
                float place[4][2]{};
                for(int k=0;k<4;k++) if(take>>k&1){
                    place[k][0]=99;place[k][1]=99;
                    for(int c=0;c<4;c++){
                        float p[3];
                        std::memcpy(p,found[k]+c*stride,sizeof(p));
                        place[k][0]=std::min(place[k][0],p[u]);place[k][1]=std::min(place[k][1],p[v]);
                    }
                    lowU=std::min(lowU,place[k][0]);highU=std::max(highU,place[k][0]+grid);
                    lowV=std::min(lowV,place[k][1]);highV=std::max(highV,place[k][1]+grid);
                    cells[from+(k>>1)*across+(k&1)].stamp=0;
                }
                unsigned char made[256];
                std::memcpy(made,found[me],quad);
                if(take!=1<<me) for(int c=0;c<4;c++){
                    float p[3];
                    std::memcpy(p,made+c*stride,sizeof(p));
                    const bool farU=p[u]>place[me][0],farV=p[v]>place[me][1];
                    p[u]=farU?highU:lowU;p[v]=farV?highV:lowV;
                    std::memcpy(made+c*stride,p,sizeof(p));
                    // Color and light come from the face that had this corner.
                    for(int k=0;k<4;k++) if((take>>k&1) && place[k][0]+(farU?grid:0)==p[u] && place[k][1]+(farV?grid:0)==p[v])
                        for(int d=0;d<4;d++){
                            float q[3];
                            std::memcpy(q,found[k]+d*stride,sizeof(q));
                            if(q[u]!=p[u] || q[v]!=p[v]) continue;
                            std::memcpy(made+c*stride+12,found[k]+d*stride+12,4);
                            std::memcpy(made+c*stride+24,found[k]+d*stride+24,4);
                        }
                }
                auto& list=next[water?UP:s];
                list.insert(list.end(),made,made+quad);
            }
            for(int s=0;s<SIDES;s++){
                out.lod[level][s]=total;
                total+=GLuint(next[s].size()/quad);
                scratch.insert(scratch.end(),next[s].begin(),next[s].end());
            }
            out.lod[level][SIDES]=total;
        }
        out.far=true;
    }
    // Far water is only its surface, seen from above. Sections with anything else that is
    // transparent, such as glass or a waterfall, always keep all of it.
    void surface(const unsigned char* data,GLsizeiptr bytes,int stride,Sides& out){
        const GLsizeiptr quad=stride*4,n=bytes/quad;
        scratch.resize(bytes);
        GLsizeiptr tops=0;
        for(GLsizeiptr i=0;i<n;i++){
            float p[4][3],low[3]={99,99,99},high[3]={-99,-99,-99};
            for(int c=0;c<4;c++){
                std::memcpy(p[c],data+i*quad+c*stride,sizeof(p[c]));
                for(int a=0;a<3;a++){low[a]=std::min(low[a],p[c][a]);high[a]=std::max(high[a],p[c][a]);}
            }
            for(int a=0;a<3;a+=2) if(low[a]!=std::floor(low[a]) || high[a]-low[a]!=1) return;
            const float turn=(p[2][2]-p[0][2])*(p[3][0]-p[1][0])-(p[2][0]-p[0][0])*(p[3][2]-p[1][2]);
            if(turn>0) std::memcpy(scratch.data()+tops++*quad,data+i*quad,quad);
            else if(!(turn<0)) return;
        }
        scratch.resize(tops*quad);
        simplify(tops,tops,stride,true,out);
        // The surface was only needed to make the copies. In the buffer all of the quads come first.
        std::vector<unsigned char> made(scratch.begin()+tops*quad,scratch.end());
        scratch.assign(data,data+bytes);
        scratch.insert(scratch.end(),made.begin(),made.end());
        for(auto& level:out.lod) for(auto& at:level) at+=GLuint(n-tops);
    }
    // Copies the quads into scratch, sorted by side. Within one side the order stays.
    void sort(const unsigned char* data,GLsizeiptr bytes,int stride,bool cutout,Sides& out){
        bool holes=cutout;
        const GLsizeiptr quad=stride*4,n=bytes/quad;
        static thread_local std::vector<unsigned char> which;
        which.resize(n);
        bool seen[SIDES]{};
        holes=holes && pixels->w;
        for(GLsizeiptr i=0;i<n;i++){
            float plane=0;
            Side s=side(data+i*quad,stride,plane);
            which[i]=static_cast<unsigned char>(group(s,SOLID));
            bool high=s==EAST || s==UP || s==SOUTH;
            if(!seen[s]){seen[s]=true;out.edge[s]=plane;}
            else out.edge[s]=high?std::min(out.edge[s],plane):std::max(out.edge[s],plane);
        }
        if(holes) looks(data,n,stride,which.data());
        GLuint count[GROUPS]{},next[GROUPS];
        for(GLsizeiptr i=0;i<n;i++) count[which[i]]++;
        for(int g=0;g<GROUPS;g++){next[g]=out.first[g];out.first[g+1]=out.first[g]+count[g];}
        for(GLsizeiptr i=0;i<n;i++) std::memcpy(scratch.data()+next[which[i]]++*quad,data+i*quad,quad);
        out.split=true;
        out.looks=holes;
        // Leaves between other leaves and everything with holes follow the first 2*SIDES groups.
        if(lods && (holes || !cutout)) simplify(n,out.first[2*SIDES],stride,false,out);
    }
    // Finds quads with holes, and the ones of leaves. Two leaf blocks side by side each draw the
    // face between them. Of all blocks with holes only leaves also do so above each other.
    void looks(const unsigned char* data,GLsizeiptr n,int stride,unsigned char* which){
        struct Face {uint32_t stamp=0;int quad[2];};
        static thread_local std::vector<Face> faces(3*17*17*17);
        static thread_local uint32_t stamp=0;
        if(!++stamp){for(auto& f:faces) f.stamp=0;stamp=1;}
        struct Holey {int quad,face,front;Atlas::Sprite* sprite;};
        static thread_local std::vector<Holey> list;
        static thread_local std::vector<Atlas::Sprite*> sprites;
        list.clear();
        sprites.assign(n,nullptr);
        std::lock_guard<std::mutex> lock(pixels->used);
        for(GLsizeiptr i=0;i<n;i++){
            const auto* quad=data+i*stride*4;
            auto* sprite=pixels->find(quad,stride);
            bool faint=false;
            for(int k=0;k<4;k++) faint=faint || quad[k*stride+15]!=255;
            if(sprite && sprite->solid && !faint) continue;
            const int side=sideOf(which[i]);
            which[i]=static_cast<unsigned char>(group(side,HOLES));
            sprites[i]=sprite;
            if(!sprite || faint || side==ANY) continue;
            // A whole side of a block, right on the grid.
            float low[3]={99,99,99},high[3]={-99,-99,-99};
            for(int k=0;k<4;k++){
                float p[3];
                std::memcpy(p,quad+k*stride,sizeof(p));
                for(int a=0;a<3;a++){low[a]=std::min(low[a],p[a]);high[a]=std::max(high[a],p[a]);}
            }
            const int axis=side==WEST || side==EAST?0:side==UP || side==DOWN?1:2;
            bool whole=true;
            for(int a=0;a<3;a++) whole=whole && low[a]>=0 && high[a]<=16 && low[a]==std::floor(low[a]) && high[a]-low[a]==(a==axis?0:1);
            if(!whole) continue;
            const int face=((axis*17+int(low[0]))*17+int(low[1]))*17+int(low[2]);
            const int front=side==EAST || side==UP || side==SOUTH;
            auto& f=faces[face];
            if(f.stamp!=stamp){f.stamp=stamp;f.quad[0]=f.quad[1]=-1;}
            f.quad[front]=int(i);
            list.push_back({int(i),face,front,sprite});
        }
        for(auto& q:list){
            const int other=faces[q.face].quad[!q.front];
            if(q.face>=17*17*17 && q.face<2*17*17*17 && other>=0 && sprites[other]==q.sprite) q.sprite->leaf=true;
        }
        for(auto& q:list) if(q.sprite->leaf){
            const int other=faces[q.face].quad[!q.front];
            const bool inside=other>=0 && sprites[other] && sprites[other]->leaf;
            which[q.quad]=static_cast<unsigned char>(group(sideOf(which[q.quad]),inside?INNER:LEAF));
        }
    }
    /** Which copy to draw, or -1 for the real one. A block covers 11 pixels at the distance far. */
    static int level(const Sides& s,float away,float far){
        if(!s.far || !(far>0)) return -1;
        return away>far*far*16?1:away>far*far*2.25f?0:-1;
    }
    // Where the player's eye is inside a section, and how far off that may be.
    static bool visible(const Sides& s,int side,const float (&eye)[3],float margin){
        switch(side){
            case WEST:return eye[0]-margin<s.edge[side];
            case EAST:return eye[0]+margin>s.edge[side];
            case DOWN:return eye[1]-margin<s.edge[side];
            case UP:return eye[1]+margin>s.edge[side];
            case NORTH:return eye[2]-margin<s.edge[side];
            case SOUTH:return eye[2]+margin>s.edge[side];
            default:return true;
        }
    }
    // The four sides of what one eye sees. The game lists sections for a wider view that
    // fits both eyes, and the GPU would transform all of those before it dropped them.
    struct View {
        bool on=false;
        float side[4][4];
        explicit View(const float* m){ // Columns, and positions are relative to the eye.
            if(!m) return;
            on=true;
            for(int i=0;i<4;i++) for(int c=0;c<4;c++) side[i][c]=m[c*4+3]+(i%2?-1:1)*m[c*4+i/2];
        }
        // A block of margin, as some models reach outside their section.
        bool sees(float x,float y,float z) const {
            if(on) for(auto& p:side){
                float most=p[3]+p[0]*(x+(p[0]>0?17:-1))+p[1]*(y+(p[1]>0?17:-1))+p[2]*(z+(p[2]>0?17:-1));
                if(most<0) return false;
            }
            return true;
        }
    };
    void release(const Section& s){
        auto& a=*arenas[s.arena];
        auto [it,_]=a.free.emplace(s.at,s.bytes);
        auto next=std::next(it);
        if(next!=a.free.end() && it->first+it->second==next->first){it->second+=next->second;a.free.erase(next);}
        if(it!=a.free.begin()){
            auto before=std::prev(it);
            if(before->first+before->second==it->first){before->second+=it->second;a.free.erase(it);}
        }
        a.slots.push_back(s.slot);
        a.left+=s.bytes;
        a.live--;
    }
    void collect(const FrameClock& clock){
        while(!freed.empty() && freed.front().frame<=clock.done){release(freed.front().section);freed.pop_front();}
    }
    void trim(){
        // Give memory back after leaving an area, but keep one empty arena ready.
        int empty=0;
        for(auto& a:arenas) if(a && a->memory.id && !a->live && ++empty>1){
            a->memory.destroy();
            for(auto& c:a->copies) c.memory.destroy();
            *a=Arena{};
        }
    }
    bool place(Arena& a,int kind,GLsizeiptr bytes,Section& s){
        if(!a.memory.id || a.kind!=kind || (a.slots.empty() && a.top>=SLOTS)) return false;
        for(auto it=a.free.begin();it!=a.free.end();++it) if(it->second>=bytes){
            s.at=it->first;s.bytes=bytes;
            GLsizeiptr rest=it->second-bytes;
            a.free.erase(it);
            a.left-=bytes;
            if(rest) a.free.emplace(s.at+bytes,rest);
            if(a.slots.empty()) s.slot=a.top++;
            else{s.slot=a.slots.back();a.slots.pop_back();}
            a.live++;
            return true;
        }
        return false;
    }
    // Sorting and simplifying a section takes longer than everything else about it. The threads
    // that build sections do that as well, and the renderer finds the result by its content.
    struct Ready {uint64_t hash,age;GLsizeiptr bytes;int kind,atlas;std::vector<unsigned char> data;Sides sides;};
    std::mutex readyUsed;
    std::vector<Ready> ready;
    uint64_t readyAge=0;
    static uint64_t hash(const unsigned char* data,GLsizeiptr bytes){
        uint64_t h[4]={1,2,3,4};
        GLsizeiptr i=0;
        for(;i+32<=bytes;i+=32) for(int k=0;k<4;k++){
            uint64_t v;
            std::memcpy(&v,data+i+k*8,8);
            h[k]=(h[k]^v)*0x9E3779B97F4A7C15ull;
            h[k]^=h[k]>>29;
        }
        for(;i<bytes;i++) h[0]=(h[0]^data[i])*0x100000001B3ull;
        for(int k=1;k<4;k++) h[0]=(h[0]^h[k])*0x9E3779B97F4A7C15ull,h[0]^=h[0]>>32;
        return h[0];
    }
    /** On a builder thread. */
    void prepare(const unsigned char* data,GLsizeiptr bytes,int stride,int kind){
        if(!usable || bytes>ARENA || bytes%(stride*4)) return;
        int version;
        {
            std::lock_guard<std::mutex> lock(atlas.used);
            if(kind==3 && !atlas.w) return;
            version=atlas.version;
        }
        static thread_local Terrain mine;
        mine.pixels=&atlas;mine.lods=lods;
        Ready r{hash(data,bytes),0,bytes,kind,version,{},{}};
        mine.shape(data,bytes,stride,kind,r.sides);
        r.data=mine.scratch;
        std::lock_guard<std::mutex> lock(readyUsed);
        r.age=++readyAge;
        // Some are never asked for, because the section changed again.
        if(ready.size()>=192){
            auto old=std::min_element(ready.begin(),ready.end(),[](auto& a,auto& b){return a.age<b.age;});
            *old=std::move(r);
        }else ready.push_back(std::move(r));
    }
    bool prepared(const unsigned char* data,GLsizeiptr bytes,int kind,Sides& out){
        int version;
        {std::lock_guard<std::mutex> lock(atlas.used);version=atlas.version;}
        std::lock_guard<std::mutex> lock(readyUsed);
        uint64_t h=0;
        for(auto& r:ready) if(r.bytes==bytes && r.kind==kind && r.atlas==version){
            if(!h) h=hash(data,bytes);
            if(r.hash!=h) continue;
            scratch=std::move(r.data);out=r.sides;
            if(&r!=&ready.back()) r=std::move(ready.back());
            ready.pop_back();
            return true;
        }
        return false;
    }
    // Prepare in normal memory. Mapped GPU memory is slow to read and to write in pieces.
    void shape(const unsigned char* data,GLsizeiptr bytes,int stride,int kind,Sides& out){
        scratch.resize(bytes);
        if(kind!=1) sort(data,bytes,stride,kind==3,out);
        else{
            if(lods) surface(data,bytes,stride,out);
            if(!out.far) scratch.assign(data,data+bytes);
        }
    }
    int add(const Capabilities& caps,const unsigned char* data,GLsizeiptr bytes,int stride,int light,int kind){
        if(!usable || bytes>ARENA) return -1;
        Section s;
        if(kind==2 || light<12 || bytes%(stride*4)) scratch.assign(data,data+bytes);
        else if(!prepared(data,bytes,kind,s.sides)) shape(data,bytes,stride,kind,s.sides);
        s.layer=area>>31;
        if(kind==3) kind=0; // It may share buffers with other opaque sections.
        bytes=GLsizeiptr(scratch.size());
        // Draws name their first vertex, so the vertices must fit in evenly.
        const GLsizeiptr unit=light>=0 && UNIT%stride?UNIT*stride/4:UNIT;
        GLsizeiptr room=(bytes+unit-1)/unit*unit;
        if(room>ARENA) return -1;
        int found=-1;
        // Neighbours go to the same buffer. Then a few calls draw them all, see packs.h.
        int* home=nullptr;
        if(area){
            if(homes.size()>8192) homes.clear();
            home=&homes.try_emplace(uint64_t(area)<<2|unsigned(kind),-1).first->second;
            if(*home>=0 && place(*arenas[*home],kind,room,s)) found=*home;
            else{
                int most=-1;
                for(size_t i=0;i<arenas.size();i++) if(arenas[i]->memory.id && arenas[i]->kind==kind && arenas[i]->left>=ARENA/8 && (most<0 || arenas[i]->left>arenas[most]->left)) most=int(i);
                if(most>=0 && place(*arenas[most],kind,room,s)) found=most;
            }
        }
        if(!home) for(size_t i=0;i<arenas.size() && found<0;i++) if(place(*arenas[i],kind,room,s)) found=int(i);
        if(found<0){
            size_t i=0;
            while(i<arenas.size() && arenas[i]->memory.id) i++;
            if(i==arenas.size()) arenas.push_back(std::make_unique<Arena>());
            auto& a=*arenas[i];
            a=Arena{};
            if(!a.memory.create(caps,ARENA)) return -1;
            a.left=ARENA;
            a.free.emplace(0,ARENA);
            a.table.resize(SLOTS);
            a.kind=kind; // Transparent sections draw in order. Keep them together.
            if(!place(a,kind,room,s)) return -1;
            found=int(i);
        }
        s.arena=found;
        if(home) *home=found;
        s.vertex=GLuint(s.at/stride);
        // Index data has no light, and so no place for a slot.
        if(light>=0) for(auto* p=scratch.data()+light;p+4<=scratch.data()+bytes;p+=stride){
            p[1]=static_cast<unsigned char>(s.slot);
            p[3]=static_cast<unsigned char>(s.slot>>8);
        }
        auto& a=*arenas[found];
        if(!a.memory.write(s.at,scratch.data(),bytes)){release(s);return -1;}
        int id;
        if(spare.empty()){id=int(sections.size());sections.push_back(s);}
        else{id=spare.back();spare.pop_back();sections[id]=s;}
        return id;
    }
    void remove(const FrameClock& clock,int id){
        if(id<0 || id>=int(sections.size()) || sections[id].arena<0) return;
        freed.push_back({clock.now,sections[id]});
        sections[id].arena=-1;
        spare.push_back(id);
    }
    // Two triangles for each quad in order. The surface of a section has at most 64 quads per layer.
    Mapped quads;
    bool index(const Capabilities& caps){
        if(quads.id) return true;
        std::vector<GLushort> list;
        for(int q=0;q<16384;q++) for(int c:{0,1,2,2,3,0}) list.push_back(GLushort(q*4+c));
        const GLsizeiptr bytes=GLsizeiptr(list.size()*2);
        return quads.create(caps,bytes) && quads.write(0,list.data(),bytes);
    }
    GLuint table(const Capabilities& caps,const FrameClock& clock,Arena& a){
        if(a.dirty || a.copies.empty()){
            size_t i=0;
            while(i<a.copies.size() && a.copies[i].used>clock.done) i++;
            if(i==a.copies.size()){
                Arena::Copy fresh;
                if(!fresh.memory.create(caps,SLOTS*sizeof(Entry))) return 0;
                a.copies.push_back(fresh);
            }
            if(!a.copies[i].memory.write(0,a.table.data(),a.top*sizeof(Entry))) return 0;
            a.copy=i;
            a.dirty=false;
        }
        auto& c=a.copies[a.copy];
        c.used=clock.now;
        return c.memory.id;
    }
};
}
