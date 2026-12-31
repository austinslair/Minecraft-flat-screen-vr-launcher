// Chunk sections of Minecraft before 1.21.8, which draws each one with its own buffer and
// several OpenGL calls. Their data goes to the shared buffers of terrain.h instead, and a
// whole layer is drawn at once with the shader that Minecraft has set up for it.
// QuestSections.java finds the sections. Part of gpu.cpp.
struct Classic {
    struct Held {int section=-1;GLsizeiptr bytes=0;GLenum target=0;};
    std::unordered_map<GLuint,Held> held; // By the buffer that would have the data.
    std::vector<GLsizeiptr> sizes; // By section.
    // The eye whose chunks were drawn last.
    struct Eye {GLfloat view[16]{},projection[16]{};double at[3]{};uint64_t frame=~0ull;GLuint target=0;} eye;
    int kind=0;       // What is being uploaded, plus one.
    jlong made=0;
    bool off=false;
    bool whole=false; // A section's upload, which may be larger than its last one was here.
    bool paused=false; // What comes now is shared by everything, although a section asked for it.
    int remember(const Held& h){
        if(int(sizes.size())<=h.section) sizes.resize(h.section+1);
        sizes[h.section]=h.bytes;
        return h.section;
    }
    jlong begin(jint next){
        if(next<0){paused=next==-1;return 0;}
        jlong done=made;
        made=0;
        whole=next!=0;
        kind=off || !current || !current->terrain.usable?0:next;
        return done;
    }
    /** Takes the data of the buffer that is bound there. False leaves it to that buffer. */
    bool take(GLenum target,GLsizeiptr size,const void* data){
        const bool index=target==GL_ELEMENT_ARRAY_BUFFER;
        if(!kind || paused || !data || size<=0 || (!index && target!=GL_ARRAY_BUFFER)) return false;
        GLint name=GLint(sectionGhost(target));
        if(!name) glGetIntegerv(index?GL_ELEMENT_ARRAY_BUFFER_BINDING:GL_ARRAY_BUFFER_BINDING,&name);
        auto& t=current->terrain;
        auto* bytes=static_cast<const unsigned char*>(data);
        const int id=!name || (!index && size%128)?-1:index?t.add(current->caps,bytes,size,1,-1,2):t.add(current->caps,bytes,size,32,24,kind-1);
        drop(name);
        if(id<0){made|=index?jlong(0xffffffff00000000ull):jlong(0xffffffff);return false;} // Its own buffer has it.
        remember(held[name]={id,size,target});
        made|=jlong(id+1)<<(index?32:0);
        return true;
    }
    void drop(GLuint name){
        auto it=held.find(name);
        if(it==held.end()) return;
        current->terrain.remove(current->clock,it->second.section);
        held.erase(it);
    }
    void gone(GLsizei n,const GLuint* ids){
        if(!held.empty()) for(GLsizei i=0;i<n;i++) drop(ids[i]);
    }
    /** Gives every section its own buffer back, for a shader that cannot read the shared ones. */
    void stop(){
        if(off) return;
        off=true;kind=0;
        NOTE("Chunk sections use their own buffers");
        auto& t=current->terrain;
        for(auto& [ghost,h]:held){
            auto& s=t.sections[h.section];
            const GLuint name=sectionBuffer(ghost); // Now it needs a real one.
            glBindBuffer(GL_COPY_WRITE_BUFFER,name);
            glBufferData(GL_COPY_WRITE_BUFFER,h.bytes,nullptr,GL_STATIC_DRAW);
            shadow.sizes[name]=h.bytes;
            glBindBuffer(GL_COPY_READ_BUFFER,t.arenas[s.arena]->memory.id);
            glCopyBufferSubData(GL_COPY_READ_BUFFER,GL_COPY_WRITE_BUFFER,s.at,0,h.bytes);
            t.remove(current->clock,h.section);
        }
        glBindBuffer(GL_COPY_READ_BUFFER,0);
        glBindBuffer(GL_COPY_WRITE_BUFFER,0);
        held.clear();
    }

    // The same shaders, but each vertex finds its section's place in a table.
    struct Program {
        struct Value {GLint from,to[2];GLenum type;GLint n;std::array<GLfloat,16> last[2];bool set[2]{};};
        GLuint id[2]{}; // As it is, and without the test for holes.
        GLint block[2],part[2],view=-1,projection=-1;
        std::vector<Value> values;
    };
    std::unordered_map<GLuint,Program> programs;
    static std::string word(const std::string& s,const std::string& find,const std::string& next){
        auto name=[](char c){return std::isalnum(static_cast<unsigned char>(c)) || c=='_';};
        std::string out;
        size_t at=0;
        for(size_t i;(i=s.find(find,at))!=std::string::npos;at=i+find.size()){
            const bool whole=(!i || !name(s[i-1])) && (i+find.size()>=s.size() || !name(s[i+find.size()]));
            out.append(s,at,i-at).append(whole?next:find);
        }
        return out.append(s,at,std::string::npos);
    }
    static GLuint link(const std::string& vertex,const std::string& fragment){
        GLuint id=glCreateProgram();
        const std::string* text[2]={&vertex,&fragment};
        for(int i=0;i<2;i++){
            GLuint shader=glCreateShader(i?GL_FRAGMENT_SHADER:GL_VERTEX_SHADER);
            const char* source=text[i]->c_str();
            glShaderSource(shader,1,&source,nullptr);
            glCompileShader(shader);
            glAttachShader(id,shader);
            glDeleteShader(shader);
        }
        const char* names[]={"Position","Color","UV0","UV2","Normal"};
        for(int i=0;i<5;i++) glBindAttribLocation(id,i,names[i]);
        glLinkProgram(id);
        GLint ok=0;
        glGetProgramiv(id,GL_LINK_STATUS,&ok);
        if(!ok){
            char log[600]{};
            glGetProgramInfoLog(id,sizeof(log),nullptr,log);
            NOTE("Chunk shader: %s",log);
            glDeleteProgram(id);
            return 0;
        }
        glUniformBlockBinding(id,glGetUniformBlockIndex(id,"VoxySections"),BLOCK);
        return id;
    }
    static constexpr GLuint BLOCK=1;
    void program(GLuint id,const std::string& vertex,const std::string& fragment){
        auto before=programs.find(id);
        if(before!=programs.end()){
            for(GLuint p:before->second.id) if(p) glDeleteProgram(p);
            programs.erase(before);
        }
        if(off || !current || !current->terrain.usable) return;
        const size_t main=vertex.find("void main"),open=vertex.find('{',main);
        if(main==std::string::npos || open==std::string::npos || vertex.find("in ivec2 UV2;")==std::string::npos) return;
        std::string name;
        for(const char* n:{"ChunkOffset","ModelOffset"}) if(vertex.find(std::string("uniform vec3 ")+n+";")<main) name=n;
        if(name.empty()) return;
        std::string head=word(vertex.substr(0,main),"uniform vec3 "+name,"uniform ivec3 voxyBlock;\nuniform vec3 voxyPart");
        if(head.find(name)!=std::string::npos) return; // A helper reads it as well.
        const std::string made=head+"layout(std140) uniform VoxySections { ivec4 VoxySection["+std::to_string(Terrain::SLOTS)+"]; };\nvoid main() {\n"
            "    ivec4 voxySlot = VoxySection[((UV2.x >> 8) & 255) | (((UV2.y >> 8) & 15) << 8)];\n"
            "    vec3 voxyOffset = vec3(voxySlot.xyz - voxyBlock) - voxyPart;\n"
            +word(word(vertex.substr(open+1),"UV2","(UV2 & 255)"),name,"voxyOffset");
        Program p;
        if(!(p.id[0]=link(made,fragment))) return;
        const size_t entry=fragment.find("void main");
        if(entry!=std::string::npos && fragment.find("discard",entry)!=std::string::npos && fragment.find("out vec4 fragColor;")<entry){
            // Distant leaves also use it. Their holes must not make the picture itself see-through.
            std::string full=word(fragment,"discard","{}");
            full=word(full,"main","voxyMain")+"\nvoid main(){voxyMain();fragColor.a=1.0;}\n";
            p.id[1]=link(made,full);
        }
        GLint count=0;
        glGetProgramiv(id,GL_ACTIVE_UNIFORMS,&count);
        for(GLint i=0;i<count;i++){
            char text[128]{};
            Program::Value v;
            glGetActiveUniform(id,i,sizeof(text),nullptr,&v.n,&v.type,text);
            v.from=glGetUniformLocation(id,text);
            if(v.from<0 || v.n!=1 || name==text) continue;
            for(int k=0;k<2;k++) v.to[k]=p.id[k]?glGetUniformLocation(p.id[k],text):-1;
            if(!std::strcmp(text,"ModelViewMat")) p.view=v.from;
            if(!std::strcmp(text,"ProjMat")) p.projection=v.from;
            p.values.push_back(v);
        }
        for(int k=0;k<2;k++) if(p.id[k]){
            p.block[k]=glGetUniformLocation(p.id[k],"voxyBlock");
            p.part[k]=glGetUniformLocation(p.id[k],"voxyPart");
        }
        if(p.view>=0 && p.projection>=0) programs.emplace(id,std::move(p));
    }
    static void copy(GLuint from,Program& p,int k){
        glUseProgram(p.id[k]);
        for(auto& v:p.values) if(v.to[k]>=0){
            std::array<GLfloat,16> now{};
            GLint whole[4]{};
            int floats=0;
            switch(v.type){
                case GL_FLOAT:floats=1;break;
                case GL_FLOAT_VEC2:floats=2;break;
                case GL_FLOAT_VEC3:floats=3;break;
                case GL_FLOAT_VEC4:floats=4;break;
                case GL_FLOAT_MAT4:floats=16;break;
            }
            if(floats) glGetUniformfv(from,v.from,now.data());
            else{glGetUniformiv(from,v.from,whole);std::memcpy(now.data(),whole,sizeof(whole));}
            if(v.set[k] && !std::memcmp(now.data(),v.last[k].data(),sizeof(now))) continue;
            v.last[k]=now;v.set[k]=true;
            switch(floats){
                case 1:glUniform1f(v.to[k],now[0]);break;
                case 2:glUniform2fv(v.to[k],1,now.data());break;
                case 3:glUniform3fv(v.to[k],1,now.data());break;
                case 4:glUniform4fv(v.to[k],1,now.data());break;
                case 16:glUniformMatrix4fv(v.to[k],1,false,now.data());break;
                default:glUniform1i(v.to[k],whole[0]); // A texture unit, or the shape of the fog.
            }
        }
    }
    Mapped wide; // Like Terrain::quads, for sections with more corners than a short can count.
    int wideQuads=0;
    bool widen(int quads){
        if(quads<=wideQuads) return true;
        quads=std::max(quads,32768)*5/4;
        std::vector<GLuint> list;
        list.reserve(quads*6);
        for(int q=0;q<quads;q++) for(int c:{0,1,2,2,3,0}) list.push_back(GLuint(q*4+c));
        wide.destroy();
        wideQuads=0;
        for(auto& r:lists) r.id=0;
        const GLsizeiptr bytes=GLsizeiptr(list.size()*4);
        if(!wide.create(current->caps,bytes) || !wide.write(0,list.data(),bytes)) return false;
        wideQuads=quads;
        return true;
    }
    /** Also remembers the eye. For each section: its vertices, its own indices plus one or zero, three unused, and its block. */
    template<class Read> bool draw(Read read,jint size,jint id,bool ordered,double x,double y,double z,float pixels){
        GLint program=0;
        glGetIntegerv(GL_CURRENT_PROGRAM,&program);
        auto found=programs.find(program);
        if(off || found==programs.end()) return false;
        auto& p=found->second;
        glGetUniformfv(program,p.view,eye.view);
        glGetUniformfv(program,p.projection,eye.projection);
        eye.at[0]=x;eye.at[1]=y;eye.at[2]=z;eye.frame=current->clock.now;
        GLint target=0;
        glGetIntegerv(GL_DRAW_FRAMEBUFFER_BINDING,&target);
        eye.target=GLuint(target);
        if(!size) return true;
        const auto& view=eye.view;
        const auto& projection=eye.projection;
        auto& t=current->terrain;
        if(!t.index(current->caps)) return false;
        auto complete=[&](jint* d){
            if(!read(d)) return false;
            const int n=int(t.sections.size());
            int most=0;
            for(int i=0;i<size;i+=9){
                if(d[i]<0 || d[i]>=n || d[i]>=int(sizes.size()) || d[i+1]>int(sizes.size())) return false;
                most=std::max(most,int(sizes[d[i]]/128));
            }
            const bool large=most>16384;
            if(large && !widen(most)) return false;
            for(int i=0;i<size;i+=9){
                const int count=int(sizes[d[i]]/128)*6;
                d[i+4]=count;d[i+3]=0;
                if(d[i+1]>0){
                    const int own=d[i+1]-1;
                    d[i+2]=sizes[own]>=GLsizeiptr(count)*4?4:2;
                    d[i+4]=std::min(count,int(sizes[own]/d[i+2]));
                    d[i+1]=-1-own;
                }else{d[i+1]=GLint(large?wide.id:t.quads.id);d[i+2]=large?4:2;}
            }
            return true;
        };
        GLfloat both[16];
        for(int c=0;c<4;c++) for(int r=0;r<4;r++){
            both[c*4+r]=0;
            for(int k=0;k<4;k++) both[c*4+r]+=projection[k*4+r]*view[c*4+k];
        }
        // View bobbing and the headset's own offsets are smaller than the block of margin.
        const float moved=std::abs(view[12])+std::abs(view[13])+std::abs(view[14]);
        const float margin=moved<16?1+moved:-1;
        GLint vao=0,array=0,port[4]{};
        glGetIntegerv(GL_VERTEX_ARRAY_BINDING,&vao);
        glGetIntegerv(GL_ARRAY_BUFFER_BINDING,&array);
        glGetIntegerv(GL_VIEWPORT,port);
        const float zoom=std::abs(projection[5]);
        const float far=pixels && zoom>.1f && zoom<100?zoom*port[3]/2/pixels:0;
        current->state={};
        current->state.cull=glIsEnabled(GL_CULL_FACE);
        static const jint layout[]={3,GL_FLOAT,0,0, 4,GL_UNSIGNED_BYTE,1,12, 2,GL_FLOAT,0,16, 2,GL_SHORT,0,24, 3,GL_BYTE,1,28};
        const double at[3]={x,y,z};
        auto pass=[&](int which,int part){
            copy(program,p,which);
            GLint block[3];
            GLfloat rest[3];
            for(int i=0;i<3;i++){block[i]=GLint(std::floor(at[i]));rest[i]=GLfloat(at[i]-block[i]);}
            glUniform3iv(p.block[which],1,block);
            glUniform3fv(p.part[which],1,rest);
            current->stream.setup(0,32,0,layout,5);
            return drawSections(complete,size,id,GL_TRIANGLES,32,BLOCK,ordered,x,y,z,margin,false,part,far,margin<0?nullptr:both);
        };
        // What has no holes goes first and hides what is behind it.
        const bool drawn=p.id[1] && !ordered?pass(1,0) && pass(0,1):pass(0,-1);
        glUseProgram(program);
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER,array);
        current->state={};
        foreignState=true;
        return drawn;
    }
};
Classic classic;
