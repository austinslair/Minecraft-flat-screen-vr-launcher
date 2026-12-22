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
        now++;
        poll();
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
    std::vector<bool> opaque;
    struct Sprite {bool solid=false,leaf=false;};
    std::unordered_map<uint64_t,Sprite> sprites;
    void read(DrawState& state,GLuint texture,int width,int height){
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
    static constexpr int GROUPS=4*SIDES;
    static constexpr int group(int side,int look){return look<=LEAF?side*2+look:SIDES*look+side;}
    static constexpr int sideOf(int g){return g<2*SIDES?g/2:g%SIDES;}
    static constexpr int lookOf(int g){return g<2*SIDES?g%2:g/SIDES;}
    struct Sides {
        GLuint first[GROUPS+1]{}; // Quads.
        float edge[SIDES]{};      // The outermost plane against the direction the side faces.
        bool split=false,looks=false;
    };
    Atlas atlas;
    struct Section {int arena=-1,slot=0;GLsizeiptr at=0,bytes=0;Sides sides{};};
    std::vector<std::unique_ptr<Arena>> arenas;
    std::vector<Section> sections;
    std::vector<int> spare;
    struct Freed {uint64_t frame;Section section;};
    std::deque<Freed> freed;
    std::vector<unsigned char> scratch;
    // Drivers differ in which call costs less, so time both on real frames.
    double cost[2]{};
    long drawn[2]{};
    int method=-1; // 0 loops, 1 is indirect, -1 still measures.
    int trials=0;
    bool usable=false,indirect=false;
    uint64_t triangles[2]{}; // For the log: all, and the ones that may have holes.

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
    // Copies the quads into scratch, sorted by side. Within one side the order stays.
    void sort(const unsigned char* data,GLsizeiptr bytes,int stride,bool holes,Sides& out){
        const GLsizeiptr quad=stride*4,n=bytes/quad;
        static std::vector<unsigned char> which;
        which.resize(n);
        bool seen[SIDES]{};
        holes=holes && atlas.w;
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
    }
    // Finds quads with holes, and the ones of leaves. Two leaf blocks side by side each draw the
    // face between them. Of all blocks with holes only leaves also do so above each other.
    void looks(const unsigned char* data,GLsizeiptr n,int stride,unsigned char* which){
        struct Face {uint32_t stamp=0;int quad[2];};
        static std::vector<Face> faces(3*17*17*17);
        static uint32_t stamp=0;
        if(!++stamp){for(auto& f:faces) f.stamp=0;stamp=1;}
        struct Holey {int quad,face,front;Atlas::Sprite* sprite;};
        static std::vector<Holey> list;
        static std::vector<Atlas::Sprite*> sprites;
        list.clear();
        sprites.assign(n,nullptr);
        for(GLsizeiptr i=0;i<n;i++){
            const auto* quad=data+i*stride*4;
            auto* sprite=atlas.find(quad,stride);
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
            if(rest) a.free.emplace(s.at+bytes,rest);
            if(a.slots.empty()) s.slot=a.top++;
            else{s.slot=a.slots.back();a.slots.pop_back();}
            a.live++;
            return true;
        }
        return false;
    }
    int add(const Capabilities& caps,const unsigned char* data,GLsizeiptr bytes,int stride,int light,int kind){
        const bool holes=kind==3;
        if(holes) kind=0; // It may share buffers with other opaque sections.
        GLsizeiptr room=(bytes+UNIT-1)/UNIT*UNIT;
        if(!usable || room>ARENA) return -1;
        Section s;
        int found=-1;
        for(size_t i=0;i<arenas.size() && found<0;i++) if(place(*arenas[i],kind,room,s)) found=int(i);
        if(found<0){
            size_t i=0;
            while(i<arenas.size() && arenas[i]->memory.id) i++;
            if(i==arenas.size()) arenas.push_back(std::make_unique<Arena>());
            auto& a=*arenas[i];
            a=Arena{};
            if(!a.memory.create(caps,ARENA)) return -1;
            a.free.emplace(0,ARENA);
            a.table.resize(SLOTS);
            a.kind=kind; // Transparent sections draw in order. Keep them together.
            if(!place(a,kind,room,s)) return -1;
            found=int(i);
        }
        s.arena=found;
        // Prepare in normal memory. Mapped GPU memory is slow to read and to write in pieces.
        scratch.resize(bytes);
        if(kind==0 && light>=12 && bytes%(stride*4)==0) sort(data,bytes,stride,holes,s.sides);
        else std::memcpy(scratch.data(),data,bytes);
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
