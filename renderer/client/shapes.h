// Mobs, chests, items and particles for Minecraft before 1.21.8. Building their shapes takes
// the game longer than all of the rest, and it did so for each eye. The first eye's draws are
// noted here with everything they need, and drawn again from where the other eye is.
// QuestShapes.java decides when. Part of gpu.cpp.
struct Shapes {
    struct Note {
        GLuint program,vertex,index;
        GLintptr at,first;
        GLenum mode,type;
        GLsizei count,stride;
        int layout,values;
        Shadow::State state;
    };
    struct Layout {int n=0;jint words[64]{};bool operator==(const Layout& l) const {return n==l.n && !std::memcmp(words,l.words,sizeof(words));}};
    struct Part {
        std::vector<Note> notes;
        std::vector<std::vector<Shadow::Value>> values;
        std::vector<Mapped> blocks; // Vertices and indices, written once.
        size_t block=0;
        GLsizeiptr used=0;
        uint64_t frame=0;
        Classic::Eye eye;
        bool complete=false;
    };
    // The headset may still read what the last few frames drew.
    static constexpr int PARTS=2,SETS=4;
    static constexpr GLsizeiptr BLOCK=1<<22;
    Part parts[PARTS][SETS];
    int now[PARTS]{},recording=-1;
    std::vector<Layout> layouts;
    struct Mirror {GLuint id;GLintptr at;GLsizeiptr bytes;};
    std::unordered_map<GLuint,Mirror> mirrors;
    std::unordered_map<GLuint,std::pair<uint32_t,int>> versions;
    std::unordered_map<GLuint,GLsizeiptr> hollow; // Buffers whose own memory was never made, and how large it should be.
    std::unordered_map<GLuint,int> fills;
    bool begin(int part){
        shadow.recording=shadow.broken=false;shadow.why=nullptr;
        if(!current || !current->stream.vao || classic.off || classic.eye.frame!=current->clock.now) return false;
        int next=-1;
        for(int i=1;i<SETS && next<0;i++) if(parts[part][(now[part]+i)%SETS].frame<=current->clock.done) next=(now[part]+i)%SETS;
        if(next<0) return false;
        now[part]=next;
        auto& p=parts[part][next];
        p.notes.clear();p.values.clear();
        p.block=0;p.used=0;p.complete=false;p.frame=current->clock.now;p.eye=classic.eye;
        mirrors.clear();versions.clear();
        shadow.sync();
        if(glIsEnabled(GL_SCISSOR_TEST)) return false;
        shadow.recording=true;
        recording=part;
        return true;
    }
    bool end(){
        if(!shadow.recording) return false;
        shadow.recording=false;
        static const char* told=nullptr;
        if(shadow.broken && shadow.why && told!=shadow.why) NOTE("Shapes are built for each eye: %s",told=shadow.why);
        return parts[recording][now[recording]].complete=!shadow.broken;
    }
    bool push(Part& p,const void* data,GLsizeiptr bytes,GLuint& id,GLintptr& at){
        p.used=(p.used+15)/16*16;
        while(p.block<p.blocks.size() && p.used+bytes>p.blocks[p.block].size){p.block++;p.used=0;}
        if(p.block==p.blocks.size()){
            Mapped fresh;
            if(!fresh.create(current->caps,std::max(BLOCK,bytes))) return false;
            p.blocks.push_back(fresh);
            p.used=0;
        }
        if(!p.blocks[p.block].write(p.used,data,bytes)) return false;
        id=p.blocks[p.block].id;at=p.used;
        p.used+=bytes;
        return true;
    }
    /** Keeps what Minecraft builds for one draw. What stays for longer has its own buffer already. */
    bool data(GLenum target,GLsizeiptr size,const void* from,GLenum usage){
        if((target!=GL_ARRAY_BUFFER && target!=GL_ELEMENT_ARRAY_BUFFER) || !from || size<=0) return false;
        const bool index=target==GL_ELEMENT_ARRAY_BUFFER;
        const GLuint name=index?shadow.array->element:shadow.buffer;
        Mirror m{0,0,size};
        if(!name || !push(parts[recording][now[recording]],from,size,m.id,m.at)){shadow.stop("memory");return false;}
        mirrors[name]=m;
        // Later draws may use the same indices without giving them again.
        if(index) return false;
        // Minecraft 1.19 calls the one buffer it fills again for every draw static. A real one
        // gets its data once, and is drawn in later frames too.
        if(usage==GL_STATIC_DRAW && ++fills[name]<8) return false;
        // Without a usage only the contents are new, and the buffer has its memory already.
        if(usage){hollow[name]=size;shadow.sizes[name]=-2;}
        return true;
    }
    void fill(GLuint name,GLenum target){
        if(hollow.empty()) return;
        auto it=hollow.find(name);
        if(it==hollow.end()) return;
        glBufferData(target,it->second,nullptr,GL_STREAM_DRAW);
        shadow.sizes[name]=it->second;
        hollow.erase(it);
    }
    void gone(GLsizei n,const GLuint* ids){
        if(!hollow.empty()) for(GLsizei i=0;i<n;i++) hollow.erase(ids[i]);
        if(!fills.empty()) for(GLsizei i=0;i<n;i++) fills.erase(ids[i]);
    }
    // Gives a buffer its data after all, for a draw that cannot be noted.
    void restore(GLuint name){
        auto it=mirrors.find(name);
        if(it==mirrors.end()) return;
        glBindBuffer(GL_COPY_READ_BUFFER,it->second.id);
        glBindBuffer(GL_COPY_WRITE_BUFFER,name);
        auto empty=hollow.find(name);
        glBufferData(GL_COPY_WRITE_BUFFER,empty==hollow.end()?it->second.bytes:std::max(empty->second,it->second.bytes),nullptr,GL_DYNAMIC_DRAW);
        shadow.sizes[name]=empty==hollow.end()?it->second.bytes:std::max(empty->second,it->second.bytes);
        if(empty!=hollow.end()) hollow.erase(empty);
        glCopyBufferSubData(GL_COPY_READ_BUFFER,GL_COPY_WRITE_BUFFER,it->second.at,0,it->second.bytes);
        glBindBuffer(GL_COPY_READ_BUFFER,0);
        glBindBuffer(GL_COPY_WRITE_BUFFER,0);
        mirrors.erase(it);
    }
    bool give(const char* why){
        shadow.stop(why);
        for(auto& a:shadow.array->attributes) if(a.on) restore(a.buffer);
        restore(shadow.array->element);
        return false;
    }
    bool draw(GLenum mode,GLsizei count,GLenum type,const void* at){
        auto& a=*shadow.array;
        if(!shadow.program) return give("program");
        if(!a.element) return give("indices");
        if(shadow.framebuffer!=parts[recording][now[recording]].eye.target) return give("target");
        Layout l;
        while(l.n<16 && a.attributes[l.n].on) l.n++;
        for(int i=l.n;i<16;i++) if(a.attributes[i].on) return give("holes in the attributes");
        if(!l.n) return give("attributes");
        const auto& first=a.attributes[0];
        for(int i=0;i<l.n;i++){
            auto& t=a.attributes[i];
            if(t.buffer!=first.buffer || !t.buffer || t.stride!=first.stride || !t.stride || (!t.whole && !t.normal && t.type!=GL_FLOAT)) return give("attributes in several buffers");
            const jint words[]={t.size,jint(t.type),t.normal,jint(t.at)};
            std::memcpy(l.words+i*4,words,sizeof(words));
        }
        Note n{};
        n.program=shadow.programId;n.mode=mode;n.type=type;n.count=count;n.stride=first.stride;n.state=shadow.state;
        auto from=[&](GLuint name,GLuint& id,GLintptr& offset){
            auto it=mirrors.find(name);
            id=it==mirrors.end()?name:it->second.id;
            offset=it==mirrors.end()?0:it->second.at;
        };
        from(first.buffer,n.vertex,n.at);
        from(a.element,n.index,n.first);
        n.first+=reinterpret_cast<intptr_t>(at);
        for(n.layout=0;n.layout<int(layouts.size()) && !(layouts[n.layout]==l);n.layout++);
        if(n.layout==int(layouts.size())) layouts.push_back(l);
        auto& p=parts[recording][now[recording]];
        auto& seen=versions[n.program];
        if(seen.first!=shadow.program->version){
            seen={shadow.program->version,int(p.values.size())};
            p.values.push_back(shadow.program->values);
        }
        n.values=seen.second;
        p.notes.push_back(n);
        submit(n);
        glBindVertexArray(shadow.arrayId);
        return true;
    }
    void submit(const Note& n){
        auto& l=layouts[n.layout];
        current->stream.setup(n.vertex,n.stride,n.at,l.words,l.n);
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,n.index);
        glDrawElements(n.mode,n.count,n.type,reinterpret_cast<const void*>(n.first));
    }
    static void multiply(const GLfloat* a,const GLfloat* b,GLfloat* out){
        for(int c=0;c<4;c++) for(int r=0;r<4;r++){
            float sum=0;
            for(int k=0;k<4;k++) sum+=a[k*4+r]*b[c*4+k];
            out[c*4+r]=sum;
        }
    }
    bool ready(int part){return part>=0 && part<PARTS && parts[part][now[part]].complete;}
    /** Draws a part again, seen by the eye whose chunks were drawn last. */
    bool replay(int part){
        if(!ready(part) || classic.eye.frame!=current->clock.now) return false;
        auto& p=parts[part][now[part]];
        p.frame=current->clock.now;
        if(p.notes.empty()) return true;
        const auto& eye=classic.eye;
        // Back out of the old eye's view, over to the new eye, and into its view. The first is
        // a rotation, perhaps with a small move, so its inverse is simple.
        GLfloat back[16]{},over[16]{},some[16],move[16];
        for(int r=0;r<3;r++) for(int c=0;c<3;c++) back[c*4+r]=p.eye.view[r*4+c];
        back[15]=1;
        for(int r=0;r<3;r++) for(int k=0;k<3;k++) back[12+r]-=back[k*4+r]*p.eye.view[12+k];
        for(int i=0;i<4;i++) over[i*5]=1;
        for(int i=0;i<3;i++) over[12+i]=GLfloat(p.eye.at[i]-eye.at[i]);
        multiply(over,back,some);
        multiply(eye.view,some,move);
        shadow.sync();
        const auto kept=shadow.state;
        const GLuint array=shadow.arrayId,program=shadow.programId,buffer=shadow.buffer;
        const int unit=shadow.unit;
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER,eye.target);
        const Shadow::State* last=nullptr;
        struct Loaded {std::vector<Shadow::Value> now,old;int values=-1;};
        std::unordered_map<GLuint,Loaded> loaded;
        Loaded* load=nullptr;
        GLuint used=0;
        for(auto& n:p.notes){
            auto known=shadow.programs.find(n.program);
            if(known==shadow.programs.end()) continue; // Resources were read again since.
            if(!load || used!=n.program){
                glUseProgram(used=n.program);
                auto [it,fresh]=loaded.try_emplace(n.program);
                load=&it->second;
                if(fresh) load->now=load->old=known->second.values;
            }
            if(load->values!=n.values){
                auto& next=p.values[n.values];
                if(load->now.size()<next.size()) load->now.resize(next.size());
                for(size_t i=0;i<next.size();i++){
                    if(!next[i].kind) continue;
                    Shadow::Value v=next[i];
                    if(GLint(i)==known->second.view && v.kind==3 && v.size==16){
                        GLfloat own[16];
                        std::memcpy(own,v.f,sizeof(own));
                        multiply(move,own,v.f);
                    }else if(GLint(i)==known->second.projection && v.kind==3 && v.size==16 && !std::memcmp(v.f,p.eye.projection,sizeof(v.f)))
                        std::memcpy(v.f,eye.projection,sizeof(v.f));
                    if(load->now[i]==v) continue;
                    load->now[i]=v;
                    Shadow::put(GLint(i),v);
                }
                load->values=n.values;
            }
            Shadow::apply(n.state,last);
            last=&n.state;
            submit(n);
        }
        // Minecraft remembers what it told each program and every switch.
        for(auto& [id,l]:loaded){
            glUseProgram(id);
            for(size_t i=0;i<l.old.size();i++) if(l.old[i].kind && !(l.old[i]==l.now[i])) Shadow::put(GLint(i),l.old[i]);
        }
        Shadow::apply(kept,last);
        glActiveTexture(GL_TEXTURE0+unit);
        glUseProgram(program);
        glBindVertexArray(array);
        glBindBuffer(GL_ARRAY_BUFFER,buffer);
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER,shadow.framebuffer);
        foreignState=true;
        return true;
    }
};
Shapes shapes;
