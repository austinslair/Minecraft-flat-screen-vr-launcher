// What Minecraft before 1.21.8 and its mods last told OpenGL through glbridge.cpp.
// shapes.h needs it to draw the same shapes again for the second eye.
#pragma once
#include <GLES3/gl31.h>
#include <cstdint>
#include <cstring>
#include <unordered_map>
#include <vector>
struct Shadow {
    struct Attribute {
        bool on=false,normal=false,whole=false;
        GLint size=0;GLenum type=0;GLsizei stride=0;GLintptr at=0;GLuint buffer=0;
    };
    struct Array {Attribute attributes[16];GLuint element=0;};
    struct Value {
        uint8_t kind=0,size=0; // Kind 1 is float, 2 is int, 3 is a matrix. Size is in words.
        union {GLfloat f[16];GLint i[16];};
        Value():f{}{}
        bool operator==(const Value& v) const {return kind==v.kind && size==v.size && !std::memcmp(f,v.f,size*4);}
    };
    struct Program {GLint view=-1,projection=-1;uint32_t version=1;std::vector<Value> values;};
    struct State {
        GLboolean blend,cull,test,offset,mask,color[4];
        GLint src,dst,srcA,dstA,equation,func;
        GLfloat factor,units;
        GLuint textures[4];
    };
    std::unordered_map<GLuint,Array> arrays;
    std::unordered_map<GLuint,Program> programs;
    Array* array=nullptr;
    Program* program=nullptr;
    GLuint arrayId=0,programId=0,buffer=0,framebuffer=0;
    int unit=0;
    State state{};
    // How much memory each buffer was given. A crash note names it, see crash.h.
    std::unordered_map<GLuint,GLsizeiptr> sizes;
    struct Draw {GLenum mode;GLsizei count;GLenum type;GLintptr at;} draw{};
    GLsizeiptr size(GLuint id) const {auto it=sizes.find(id);return it==sizes.end()?-1:it->second;}
    GLuint bound(GLenum target) const {return target==GL_ARRAY_BUFFER?buffer:target==GL_ELEMENT_ARRAY_BUFFER?array->element:0;}
    // While both are set, whole draws are noted. Anything that cannot be sets broken.
    bool recording=false,broken=false;
    const char* why=nullptr; // The first thing that could not be noted.
    void stop(const char* reason){if(recording && !broken) why=reason;broken=true;}
    Shadow(){array=&arrays[0];}
    bool noting() const {return recording && !broken;}
    void bindArray(GLuint id){arrayId=id;array=&arrays[id];}
    void use(GLuint id){
        programId=id;
        auto it=programs.find(id);
        program=it==programs.end()?nullptr:&it->second;
    }
    void bindBuffer(GLenum target,GLuint id){
        if(target==GL_ARRAY_BUFFER) buffer=id;
        else if(target==GL_ELEMENT_ARRAY_BUFFER) array->element=id;
    }
    void linked(GLuint id){
        auto& p=programs[id];
        p={};
        p.view=glGetUniformLocation(id,"ModelViewMat");
        p.projection=glGetUniformLocation(id,"ProjMat");
        if(id==programId) program=&p;
    }
    void unlinked(GLuint id){
        if(id==programId) program=nullptr;
        programs.erase(id);
    }
    void set(GLint at,int kind,int size,const void* data){
        if(at<0) return;
        if(!program || size>16 || at>255){stop("uniform");return;}
        auto& all=program->values;
        if(int(all.size())<=at) all.resize(at+1);
        auto& v=all[at];
        if(v.kind==kind && v.size==size && !std::memcmp(v.f,data,size*4)) return;
        v.kind=uint8_t(kind);v.size=uint8_t(size);
        std::memcpy(v.f,data,size*4);
        program->version++;
    }
    static void put(GLint at,const Value& v){
        if(v.kind==1) switch(v.size){
            case 1:glUniform1fv(at,1,v.f);break;
            case 2:glUniform2fv(at,1,v.f);break;
            case 3:glUniform3fv(at,1,v.f);break;
            case 4:glUniform4fv(at,1,v.f);break;
        }else if(v.kind==2) switch(v.size){
            case 1:glUniform1iv(at,1,v.i);break;
            case 2:glUniform2iv(at,1,v.i);break;
            case 3:glUniform3iv(at,1,v.i);break;
            case 4:glUniform4iv(at,1,v.i);break;
        }else if(v.kind==3) switch(v.size){
            case 4:glUniformMatrix2fv(at,1,false,v.f);break;
            case 9:glUniformMatrix3fv(at,1,false,v.f);break;
            case 16:glUniformMatrix4fv(at,1,false,v.f);break;
        }
    }
    // Minecraft keeps this for the whole time that shapes are drawn, but may have set it earlier.
    void sync(){
        auto get=[](GLenum name){GLint v=0;glGetIntegerv(name,&v);return v;};
        state.blend=glIsEnabled(GL_BLEND);state.cull=glIsEnabled(GL_CULL_FACE);state.test=glIsEnabled(GL_DEPTH_TEST);
        state.offset=glIsEnabled(GL_POLYGON_OFFSET_FILL);
        glGetBooleanv(GL_DEPTH_WRITEMASK,&state.mask);glGetBooleanv(GL_COLOR_WRITEMASK,state.color);
        state.src=get(GL_BLEND_SRC_RGB);state.dst=get(GL_BLEND_DST_RGB);state.srcA=get(GL_BLEND_SRC_ALPHA);state.dstA=get(GL_BLEND_DST_ALPHA);
        state.equation=get(GL_BLEND_EQUATION_RGB);state.func=get(GL_DEPTH_FUNC);
        glGetFloatv(GL_POLYGON_OFFSET_FACTOR,&state.factor);glGetFloatv(GL_POLYGON_OFFSET_UNITS,&state.units);
        unit=get(GL_ACTIVE_TEXTURE)-GL_TEXTURE0;
        for(int i=0;i<4;i++){glActiveTexture(GL_TEXTURE0+i);state.textures[i]=GLuint(get(GL_TEXTURE_BINDING_2D));}
        glActiveTexture(GL_TEXTURE0+unit);
        use(GLuint(get(GL_CURRENT_PROGRAM)));
        bindArray(GLuint(get(GL_VERTEX_ARRAY_BINDING)));
        buffer=GLuint(get(GL_ARRAY_BUFFER_BINDING));
        framebuffer=GLuint(get(GL_DRAW_FRAMEBUFFER_BINDING));
        array->element=GLuint(get(GL_ELEMENT_ARRAY_BUFFER_BINDING));
    }
    static void apply(const State& s,const State* old){
        auto flag=[](GLenum cap,GLboolean on){(on?glEnable:glDisable)(cap);};
        if(!old || old->blend!=s.blend) flag(GL_BLEND,s.blend);
        if(!old || old->cull!=s.cull) flag(GL_CULL_FACE,s.cull);
        if(!old || old->test!=s.test) flag(GL_DEPTH_TEST,s.test);
        if(!old || old->offset!=s.offset) flag(GL_POLYGON_OFFSET_FILL,s.offset);
        if(!old || old->mask!=s.mask) glDepthMask(s.mask);
        if(!old || std::memcmp(old->color,s.color,4)) glColorMask(s.color[0],s.color[1],s.color[2],s.color[3]);
        if(!old || old->src!=s.src || old->dst!=s.dst || old->srcA!=s.srcA || old->dstA!=s.dstA) glBlendFuncSeparate(s.src,s.dst,s.srcA,s.dstA);
        if(!old || old->equation!=s.equation) glBlendEquation(s.equation);
        if(!old || old->func!=s.func) glDepthFunc(s.func);
        if(!old || old->factor!=s.factor || old->units!=s.units) glPolygonOffset(s.factor,s.units);
        for(int i=0;i<4;i++) if(!old || old->textures[i]!=s.textures[i]){
            glActiveTexture(GL_TEXTURE0+i);
            glBindTexture(GL_TEXTURE_2D,s.textures[i]);
        }
    }
};
extern Shadow shadow;
// In shapes.h. Both are only called while noting, and return true when they did the work.
bool shapeData(GLenum target,GLsizeiptr size,const void* data,GLenum usage);
void shapeFill(GLuint buffer,GLenum target); // The buffer gets data, but may never have had room for it.
void shapeOwn(GLuint buffer); // It gets its own memory now.
bool shapeDraw(GLenum mode,GLsizei count,GLenum type,const void* at);
