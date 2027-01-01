// Desktop OpenGL 3.3 entry points for mods, on top of the GLES context in gpu.cpp.
// LWJGL asks glProc for every function. Most exist in GLES with the same meaning.
// The rest are translated here. Calls that change state shared with the renderer
// set a flag, so gpu.cpp forgets what it cached before it draws again.
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <map>
#include <array>
#include <sstream>
#include <string>
#include <vector>
#include <dlfcn.h>
#include <jni.h>
#include <EGL/egl.h>
#include <GLES3/gl32.h>
#ifdef __ANDROID__
#include <android/log.h>
#define NOTE(...) __android_log_print(ANDROID_LOG_INFO,"VoxyGL",__VA_ARGS__)
#else
#define NOTE(...) (std::fprintf(stderr,"VoxyGL " __VA_ARGS__),std::fputc('\n',stderr))
#endif

#include "calls.h"
#include "shadow.h"
bool foreignState=false,foreignCode=false;
Shadow shadow;
#include "ghosts.h"
Ghosts ghosts;
GLuint sectionGhost(GLenum target){return ghosts.bound(target);}
GLuint sectionBuffer(GLuint id){return Ghosts::is(id)?ghosts.make(id):id;}
bool drawBatch(GLenum mode,const GLsizei* count,GLenum type,const void* const* first,GLsizei n,const GLint* base); // gpu.cpp
// Chunk sections go to the large shared buffers of terrain.h, see classic.h.
bool sectionData(GLenum target,GLsizeiptr size,const void* data);
bool sectionWhole();
void sectionsGone(GLsizei n,const GLuint* ids);
void texturesGone(GLsizei n,const GLuint* ids);
void sectionProgram(GLuint program,const std::string& vertex,const std::string& fragment);
namespace {
using Convert=char*(*)(const char*,int);
Convert converter=nullptr;
void* library(){
#ifdef __ANDROID__
    static void* lib=dlopen("libGLESv3.so",RTLD_NOW);
#else
    static void* lib=dlopen("libGLESv2.so.2",RTLD_NOW);
#endif
    return lib;
}
int version(){
    static int value=[]{
        GLint a=3,b=0;
        glGetIntegerv(GL_MAJOR_VERSION,&a);glGetIntegerv(GL_MINOR_VERSION,&b);
        return a*10+b;
    }();
    return value;
}
template<class T> T real(const char* name){return reinterpret_cast<T>(dlsym(library(),name));}

// Same call, same meaning. Only tell the renderer that shared state changed.
#define PASS(name,params,args) void name params { foreignState=true; ::name args; }
namespace shared {
void glActiveTexture(GLenum a){foreignState=true;shadow.unit=int(a-GL_TEXTURE0);::glActiveTexture(a);}
void glBindTexture(GLenum a,GLuint b){foreignState=true;if(a==GL_TEXTURE_2D && shadow.unit<4) shadow.state.textures[shadow.unit]=b;else shadow.stop("glBindTexture");::glBindTexture(a,b);}
PASS(glBindSampler,(GLuint a,GLuint b),(a,b))
void glBindFramebuffer(GLenum a,GLuint b){foreignState=true;if(a!=GL_READ_FRAMEBUFFER) shadow.framebuffer=b;::glBindFramebuffer(a,b);}
void glBindVertexArray(GLuint a){foreignState=true;a=ghosts.bindArray(a);shadow.bindArray(a);::glBindVertexArray(a);}
PASS(glBindBufferBase,(GLenum a,GLuint b,GLuint c),(a,b,c))
PASS(glBindBufferRange,(GLenum a,GLuint b,GLuint c,GLintptr d,GLsizeiptr e),(a,b,c,d,e))
void glUseProgram(GLuint a){foreignState=true;shadow.use(a);::glUseProgram(a);}
PASS(glViewport,(GLint a,GLint b,GLsizei c,GLsizei d),(a,b,c,d))
void glScissor(GLint a,GLint b,GLsizei c,GLsizei d){foreignState=true;shadow.stop("glScissor");::glScissor(a,b,c,d);}
void glColorMask(GLboolean a,GLboolean b,GLboolean c,GLboolean d){foreignState=true;auto& m=shadow.state.color;m[0]=a;m[1]=b;m[2]=c;m[3]=d;::glColorMask(a,b,c,d);}
void glDepthMask(GLboolean a){foreignState=true;shadow.state.mask=a;::glDepthMask(a);}
void glDepthFunc(GLenum a){foreignState=true;shadow.state.func=GLint(a);::glDepthFunc(a);}
void glCullFace(GLenum a){foreignState=true;shadow.stop("glCullFace");::glCullFace(a);}
PASS(glFrontFace,(GLenum a),(a))
void glBlendFunc(GLenum a,GLenum b){foreignState=true;auto& s=shadow.state;s.src=s.srcA=GLint(a);s.dst=s.dstA=GLint(b);::glBlendFunc(a,b);}
void glBlendFuncSeparate(GLenum a,GLenum b,GLenum c,GLenum d){foreignState=true;auto& s=shadow.state;s.src=GLint(a);s.dst=GLint(b);s.srcA=GLint(c);s.dstA=GLint(d);::glBlendFuncSeparate(a,b,c,d);}
void glBlendEquation(GLenum a){foreignState=true;shadow.state.equation=GLint(a);::glBlendEquation(a);}
void glBlendEquationSeparate(GLenum a,GLenum b){foreignState=true;shadow.state.equation=GLint(a);if(a!=b) shadow.stop("glBlendEquationSeparate");::glBlendEquationSeparate(a,b);}
PASS(glPixelStorei,(GLenum a,GLint b),(a,b))
void glPolygonOffset(GLfloat a,GLfloat b){foreignState=true;shadow.state.factor=a;shadow.state.units=b;::glPolygonOffset(a,b);}
void glDeleteTextures(GLsizei a,const GLuint* b){foreignState=true;texturesGone(a,b);::glDeleteTextures(a,b);}
PASS(glDeleteFramebuffers,(GLsizei a,const GLuint* b),(a,b))
void glDeleteProgram(GLuint a){foreignState=true;shadow.unlinked(a);::glDeleteProgram(a);}
void glDeleteBuffers(GLsizei a,const GLuint* b){
    foreignState=true;
    sectionsGone(a,b);
    for(GLsizei i=0;i<a;i++){
        GLuint id=b[i];
        if(Ghosts::is(id)){
            if(ghosts.vertex==id) ghosts.vertex=0;
            if(ghosts.element==id) ghosts.element=0;
            auto it=ghosts.buffers.find(id);
            if(it==ghosts.buffers.end()) continue;
            id=it->second;
            ghosts.buffers.erase(it);
        }
        shadow.sizes.erase(id);
        ::glDeleteBuffers(1,&id);
    }
}
void glGenBuffers(GLsizei n,GLuint* out){if(ghosts.making) ghosts.give(n,out);else ::glGenBuffers(n,out);}
void glGenVertexArrays(GLsizei n,GLuint* out){if(ghosts.making) ghosts.give(n,out);else ::glGenVertexArrays(n,out);}
}
// GLES has no switch for these. Enabling one would only leave an error behind.
bool known(GLenum cap){
    switch(cap){
        case GL_BLEND: case GL_CULL_FACE: case GL_DEPTH_TEST: case GL_DITHER: case GL_POLYGON_OFFSET_FILL:
        case GL_PRIMITIVE_RESTART_FIXED_INDEX: case GL_RASTERIZER_DISCARD: case GL_SAMPLE_ALPHA_TO_COVERAGE:
        case GL_SAMPLE_COVERAGE: case GL_SCISSOR_TEST: case GL_STENCIL_TEST: return true;
        case GL_SAMPLE_MASK: return version()>=31;
        case GL_SAMPLE_SHADING: case GL_DEBUG_OUTPUT: case GL_DEBUG_OUTPUT_SYNCHRONOUS: return version()>=32;
        default: return false;
    }
}
void noteCap(GLenum cap,GLboolean on){
    switch(cap){
        case GL_BLEND: shadow.state.blend=on;break;
        case GL_CULL_FACE: shadow.state.cull=on;break;
        case GL_DEPTH_TEST: shadow.state.test=on;break;
        case GL_POLYGON_OFFSET_FILL: shadow.state.offset=on;break;
        case GL_SCISSOR_TEST: if(on) shadow.stop("state");break; // It is off while noting.
        default: shadow.stop("state");
    }
}
void enable(GLenum cap){if(known(cap)){foreignState=true;noteCap(cap,1);glEnable(cap);}}
void disable(GLenum cap){if(known(cap)){foreignState=true;noteCap(cap,0);glDisable(cap);}}
GLboolean isEnabled(GLenum cap){return known(cap)?glIsEnabled(cap):GLboolean(0);}

const GLubyte* getString(GLenum name){
    switch(name){
        case GL_VERSION: return reinterpret_cast<const GLubyte*>("3.3.0 Voxy GLES");
        case GL_SHADING_LANGUAGE_VERSION: return reinterpret_cast<const GLubyte*>("3.30");
        case GL_EXTENSIONS: return nullptr; // Core profiles list them one at a time.
        default: return glGetString(name);
    }
}
// Only promise what works. A mod then picks its plain OpenGL 3.3 path.
constexpr const char* EXTENSIONS[]={"GL_ARB_vertex_array_object","GL_ARB_framebuffer_object","GL_ARB_sampler_objects",
    "GL_ARB_uniform_buffer_object","GL_ARB_map_buffer_range","GL_ARB_copy_buffer","GL_ARB_sync"};
const GLubyte* getStringi(GLenum name,GLuint i){
    if(name!=GL_EXTENSIONS || i>=sizeof(EXTENSIONS)/sizeof(*EXTENSIONS)) return nullptr;
    return reinterpret_cast<const GLubyte*>(EXTENSIONS[i]);
}
void getIntegerv(GLenum name,GLint* out){
    switch(name){
        case GL_MAJOR_VERSION: case GL_MINOR_VERSION: *out=3; return;
        case GL_NUM_EXTENSIONS: *out=sizeof(EXTENSIONS)/sizeof(*EXTENSIONS); return;
        case 0x9126: *out=1; return; // GL_CONTEXT_PROFILE_MASK, core.
        case 0x821e: *out=0; return; // GL_CONTEXT_FLAGS.
        case 0x0c01: glGetIntegerv(GL_DRAW_BUFFER0,out); return; // GL_DRAW_BUFFER.
        case 0x0b40: out[0]=out[1]=0x1b02; return; // GL_POLYGON_MODE, always filled.
        default: *out=0; glGetIntegerv(name,out);
    }
}

void bindBuffer(GLenum target,GLuint id){
    if(target==GL_PIXEL_UNPACK_BUFFER || target==GL_PIXEL_PACK_BUFFER) foreignState=true;
    id=ghosts.bindBuffer(target,id);
    shadow.bindBuffer(target,id);
    glBindBuffer(target,id);
}
// Default uniform values, which glsl.cpp leaves in comments. Set them after linking.
std::map<GLuint,std::vector<std::string>> defaults;
void keepDefaults(GLuint shader,const char* source){
    auto& kept=defaults[shader];
    kept.clear();
    std::istringstream lines(source);
    for(std::string line;std::getline(lines,line);)
        if(line.rfind("uniform ",0)==0 && line.find("; //=")!=std::string::npos) kept.push_back(line);
    if(kept.empty()) defaults.erase(shader);
}
void linkProgram(GLuint program){
    glLinkProgram(program);
    GLuint shaders[4]{};
    GLsizei count=0;
    glGetAttachedShaders(program,4,&count,shaders);
    GLint old=0,ok=0;
    glGetProgramiv(program,GL_LINK_STATUS,&ok);
    if(ok){
        shadow.linked(program);
        std::string text[2];
        for(int i=0;i<count;i++){
            GLint type=0,length=0;
            glGetShaderiv(shaders[i],GL_SHADER_TYPE,&type);
            glGetShaderiv(shaders[i],GL_SHADER_SOURCE_LENGTH,&length);
            auto& s=text[type==GL_FRAGMENT_SHADER];
            s.resize(std::max(length,1));
            glGetShaderSource(shaders[i],length,nullptr,s.data());
            s.resize(std::strlen(s.c_str()));
        }
        sectionProgram(program,text[0],text[1]);
    }
    if(!ok || defaults.empty()) return;
    glGetIntegerv(GL_CURRENT_PROGRAM,&old);
    glUseProgram(program);
    for(int i=0;i<count;i++){
        auto found=defaults.find(shaders[i]);
        if(found==defaults.end()) continue;
        for(auto& line:found->second){
            size_t end=line.find("; //="),name=line.rfind(' ',end-1)+1,type=line.rfind(' ',name-2)+1;
            GLint at=glGetUniformLocation(program,line.substr(name,end-name).c_str());
            std::string kind=line.substr(type,name-1-type),value=line.substr(end+5);
            if(at<0) continue;
            size_t open=value.find('(');
            if(open!=std::string::npos) value=value.substr(open+1);
            float v[4]{};
            int n=0;
            for(const char* p=value.c_str();n<4;n++){
                char* next=nullptr;
                if(!std::strncmp(p,"true",4)){v[n]=1;next=const_cast<char*>(p)+4;}
                else if(!std::strncmp(p,"false",5)) next=const_cast<char*>(p)+5;
                else v[n]=std::strtof(p,&next);
                if(next==p) break;
                p=next;
                while(*p && std::strchr("uf, )",*p)) p++;
            }
            if(n==1) v[1]=v[2]=v[3]=v[0]; // vec3(1.0) fills every part.
            const GLint w[]={GLint(v[0]),GLint(v[1]),GLint(v[2]),GLint(v[3])};
            if(kind=="float") glUniform1f(at,v[0]);
            else if(kind=="vec2") glUniform2fv(at,1,v);
            else if(kind=="vec3") glUniform3fv(at,1,v);
            else if(kind=="vec4") glUniform4fv(at,1,v);
            else if(kind=="int" || kind=="bool") glUniform1i(at,w[0]);
            else if(kind=="uint") glUniform1ui(at,GLuint(w[0]));
            else if(kind=="ivec2") glUniform2iv(at,1,w);
            else if(kind=="ivec3") glUniform3iv(at,1,w);
            else if(kind=="ivec4") glUniform4iv(at,1,w);
        }
    }
    glUseProgram(old);
}
void shaderSource(GLuint shader,GLsizei count,const GLchar* const* text,const GLint* length){
    std::string source;
    for(GLsizei i=0;i<count;i++){
        if(length && length[i]>=0) source.append(text[i],length[i]);
        else source.append(text[i]);
    }
    GLint type=0;
    glGetShaderiv(shader,GL_SHADER_TYPE,&type);
    char* converted=nullptr;
    if(source.find(" es")==std::string::npos || source.find(" es")>source.find('\n',source.find("#version"))){
        if(converter) converted=converter(source.c_str(),type==GL_FRAGMENT_SHADER);
    }
    // SwiftShader, the Android emulator's GLES 3.0 driver, takes a constant array outside
    // a function for a uniform that nobody sets. Make it an ordinary variable there.
    if(converted && *converted!='!' && version()<31){
        char* line=converted;
        while(line){
            const char* end=std::strchr(line,'\n');
            const char* list=std::strstr(line,"] = ");
            if(!std::strncmp(line,"const ",6) && list && (!end || list<end)) std::memset(line,' ',6);
            line=end?const_cast<char*>(end)+1:nullptr;
        }
    }
    if(type==GL_VERTEX_SHADER && converted && *converted!='!' && std::strstr(converted,"in ivec2 UV2;")
        && (std::strstr(converted,"uniform vec3 ChunkOffset;") || std::strstr(converted,"uniform vec3 ModelOffset;"))){
        // Shared section buffers keep the section's slot above the light value.
        std::string s=converted;
        for(size_t at=s.find("void main");(at=s.find("UV2",at))!=std::string::npos;at+=11) s.replace(at,3,"(UV2 & 255)");
        std::free(converted);
        converted=strdup(s.c_str());
    }
    const char* use=converted && *converted!='!'?converted:source.c_str();
    if(converted && *converted=='!') NOTE("Shader not converted: %.900s",converted+1);
    keepDefaults(shader,use);
    glShaderSource(shader,1,&use,nullptr);
    std::free(converted);
}
void bufferData(GLenum target,GLsizeiptr size,const void* data,GLenum usage){
    if(shadow.noting() && shapeData(target,size,data,usage)) return;
    if(const GLuint ghost=ghosts.bound(target)){
        if(sectionData(target,size,data) || (!size && !ghosts.real(ghost))) return;
        const GLuint real=ghosts.make(ghost);
        shadow.bindBuffer(target,real);
        shadow.sizes[real]=size;
        glBindBuffer(target,real);
        glBufferData(target,size,data,usage);
        return;
    }
    if(target==GL_ARRAY_BUFFER) shapeOwn(shadow.buffer);
    const GLuint name=shadow.bound(target);
    if(sectionData(target,size,data)){
        // The shared buffers have it. Nothing draws from this one then, so it only needs a call when
        // there is memory to give back, and never one for no memory at all.
        if(shadow.size(name)<=4) return;
        size=4;data=nullptr;
    }
    if(name) shadow.sizes[name]=size;
    glBufferData(target,size,data,usage);
}
void bufferSubData(GLenum target,GLintptr at,GLsizeiptr size,const void* data){
    if(!at && sectionData(target,size,data)) return;
    // 1.21.5 keeps the buffers that it fills again and again.
    if(shadow.noting()){
        if(at) shadow.stop("state");
        else if(shapeData(target,size,data,0)) return;
    }
    if(target==GL_ARRAY_BUFFER) shapeFill(shadow.buffer,target);
    // The buffer itself may be empty, because its last data went to the shared ones.
    if(!at && sectionWhole()){
        if(const GLuint name=shadow.bound(target)) shadow.sizes[name]=size;
        glBufferData(target,size,data,GL_STATIC_DRAW);
    }
    else glBufferSubData(target,at,size,data);
}
void bufferNote(){if(shadow.noting()) shadow.stop("bufferNote");}
void attribute(GLuint i,GLint size,GLenum type,bool normal,bool whole,GLsizei stride,const void* at){
    if(i>=16){shadow.stop("state");return;}
    auto& a=shadow.array->attributes[i];
    a={a.on,normal,whole,size,type,stride,reinterpret_cast<GLintptr>(at),shadow.buffer};
}
void enableAttrib(GLuint i);
void attribPointer(GLuint i,GLint size,GLenum type,GLboolean norm,GLsizei stride,const void* at);
void attribIPointer(GLuint i,GLint size,GLenum type,GLsizei stride,const void* at);
/** A section is drawn by itself, because its data could not go to the shared buffers. False when it has none. */
bool solid(){
    if(!ghosts.array) return true;
    auto it=ghosts.arrays.find(ghosts.array);
    if(it==ghosts.arrays.end()) return false;
    auto& a=it->second;
    if(a.real) return true;
    const GLuint vertex=ghosts.real(a.vertex),element=ghosts.real(a.element);
    if(!vertex || !element) return false; // It has no data of its own.
    // All sections have the same layout. The array that stands in for them has it.
    const auto layout=shadow.array->attributes;
    Shadow::Attribute from[16];
    std::memcpy(from,layout,sizeof(from));
    glGenVertexArrays(1,&a.real);
    if(!a.real) return false;
    glBindVertexArray(a.real);
    shadow.bindArray(a.real);
    glBindBuffer(GL_ARRAY_BUFFER,vertex);
    shadow.bindBuffer(GL_ARRAY_BUFFER,vertex);
    for(GLuint i=0;i<16;i++) if(from[i].on){
        const auto& f=from[i];
        enableAttrib(i);
        if(f.whole) attribIPointer(i,f.size,f.type,f.stride,reinterpret_cast<const void*>(f.at));
        else attribPointer(i,f.size,f.type,f.normal,f.stride,reinterpret_cast<const void*>(f.at));
    }
    glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,element);
    shadow.bindBuffer(GL_ELEMENT_ARRAY_BUFFER,element);
    return true;
}
void drawElements(GLenum mode,GLsizei count,GLenum type,const void* at){
    if(!solid()) return;
    shadow.draw={mode,count,type,reinterpret_cast<GLintptr>(at)};
    if(shadow.noting() && shapeDraw(mode,count,type,at)) return;
    glDrawElements(mode,count,type,at);
}
void drawArrays(GLenum mode,GLint first,GLsizei count){shadow.draw={mode,count,0,first};bufferNote();glDrawArrays(mode,first,count);}
void uniform1i(GLint at,GLint v){shadow.set(at,2,1,&v);glUniform1i(at,v);}
void uniform1f(GLint at,GLfloat v){shadow.set(at,1,1,&v);glUniform1f(at,v);}
#define UNIFORM(name,type,kind,size) void u##name(GLint at,GLsizei n,const type* v){shadow.set(at,kind,(size)*n,v);if(n>1) shadow.stop("UNIFORM");gl##name(at,n,v);}
UNIFORM(Uniform1fv,GLfloat,1,1) UNIFORM(Uniform2fv,GLfloat,1,2) UNIFORM(Uniform3fv,GLfloat,1,3) UNIFORM(Uniform4fv,GLfloat,1,4)
UNIFORM(Uniform1iv,GLint,2,1) UNIFORM(Uniform2iv,GLint,2,2) UNIFORM(Uniform3iv,GLint,2,3) UNIFORM(Uniform4iv,GLint,2,4)
#define MATRIX(name,size) void u##name(GLint at,GLsizei n,GLboolean flip,const GLfloat* v){shadow.set(at,3,(size)*n,v);if(n>1 || flip) shadow.stop("MATRIX");gl##name(at,n,flip,v);}
MATRIX(UniformMatrix2fv,4) MATRIX(UniformMatrix3fv,9) MATRIX(UniformMatrix4fv,16)
void bindFragDataLocation(GLuint,GLuint,const char*){} // One output is always zero in GLES.
void clearDepth(double v){glClearDepthf(float(v));}
void depthRange(double a,double b){glDepthRangef(float(a),float(b));}
void drawBuffer(GLenum mode){
    foreignState=true;
    GLint fb=0;
    glGetIntegerv(GL_DRAW_FRAMEBUFFER_BINDING,&fb);
    if(!fb) mode=mode?GL_BACK:GL_NONE;
    glDrawBuffers(1,&mode);
}
void* mapBuffer(GLenum target,GLenum access){
    GLint size=0;
    glGetBufferParameteriv(target,GL_BUFFER_SIZE,&size);
    GLbitfield bits=access==0x88b8?GL_MAP_READ_BIT:access==0x88b9?GL_MAP_WRITE_BIT:GL_MAP_READ_BIT|GL_MAP_WRITE_BIT;
    return glMapBufferRange(target,0,size,bits);
}
void getBufferSubData(GLenum target,GLintptr offset,GLsizeiptr size,void* out){
    if(size<=0) return;
    if(void* p=glMapBufferRange(target,offset,size,GL_MAP_READ_BIT)){
        std::memcpy(out,p,size);
        glUnmapBuffer(target);
    }
}
// GLES 3.2 adds a base vertex. Older contexts move every attribute instead, so remember
// the layout of each vertex array here. Some drivers do not report it back correctly.
struct Attribute{GLuint buffer=0;GLint size=4;GLenum type=GL_FLOAT;GLboolean norm=0,integer=0,on=0;GLsizei stride=0;intptr_t at=0;};
using Layout=std::array<Attribute,16>;
std::map<GLuint,Layout> layouts;
Layout& layout(){
    GLint vao=0;
    glGetIntegerv(GL_VERTEX_ARRAY_BINDING,&vao);
    return layouts[vao];
}
bool moves(){return version()<32;}
void setAttribute(GLuint i,GLint size,GLenum type,GLboolean norm,GLboolean integer,GLsizei stride,const void* at){
    if(!moves() || i>=16) return;
    GLint buffer=0;
    glGetIntegerv(GL_ARRAY_BUFFER_BINDING,&buffer);
    auto& a=layout()[i];
    a={GLuint(buffer),size,type,norm,integer,a.on,stride,reinterpret_cast<intptr_t>(at)};
}
void attribPointer(GLuint i,GLint size,GLenum type,GLboolean norm,GLsizei stride,const void* at){
    glVertexAttribPointer(i,size,type,norm,stride,at);
    attribute(i,size,type,norm,false,stride,at);
    setAttribute(i,size,type,norm,0,stride,at);
}
void attribIPointer(GLuint i,GLint size,GLenum type,GLsizei stride,const void* at){
    glVertexAttribIPointer(i,size,type,stride,at);
    attribute(i,size,type,false,true,stride,at);
    setAttribute(i,size,type,0,1,stride,at);
}
void enableAttrib(GLuint i){if(i<16) shadow.array->attributes[i].on=true;glEnableVertexAttribArray(i);if(moves() && i<16) layout()[i].on=1;}
void disableAttrib(GLuint i){if(i<16) shadow.array->attributes[i].on=false;glDisableVertexAttribArray(i);if(moves() && i<16) layout()[i].on=0;}
void deleteArrays(GLsizei n,const GLuint* ids){
    foreignState=true;
    for(GLsizei i=0;i<n;i++) if(GLuint id=ids[i]){
        if(Ghosts::is(id)){
            if(ghosts.array==id) shared::glBindVertexArray(0);
            auto it=ghosts.arrays.find(id);
            if(it==ghosts.arrays.end()) continue;
            id=it->second.real;
            ghosts.arrays.erase(it);
            if(!id) continue;
        }
        layouts.erase(id);
        if(shadow.arrayId==id) shadow.bindArray(0);
        shadow.arrays.erase(id);
        glDeleteVertexArrays(1,&id);
    }
}
void moveAttributes(const Layout& from,GLint base){
    for(GLuint i=0;i<16;i++){
        auto& a=from[i];
        if(!a.on || !a.stride) continue;
        glBindBuffer(GL_ARRAY_BUFFER,a.buffer);
        auto at=reinterpret_cast<const void*>(a.at+intptr_t(a.stride)*base);
        if(a.integer) glVertexAttribIPointer(i,a.size,a.type,a.stride,at);
        else glVertexAttribPointer(i,a.size,a.type,a.norm,a.stride,at);
    }
}
void multiDrawBase(GLenum mode,const GLsizei* count,GLenum type,const void* const* first,GLsizei n,const GLint* base){
    bufferNote();
    static const auto direct=moves()?nullptr:real<decltype(&glDrawElementsBaseVertex)>("glDrawElementsBaseVertex");
    if(direct){
        if(n>=8 && drawBatch(mode,count,type,first,n,base)) return;
        for(GLsizei i=0;i<n;i++) if(count[i]>0) direct(mode,count[i],type,first[i],base[i]);
        return;
    }
    GLint old=0,now=0;
    glGetIntegerv(GL_ARRAY_BUFFER_BINDING,&old);
    const auto& from=layout();
    for(GLsizei i=0;i<n;i++) if(count[i]>0){
        if(base[i]!=now) moveAttributes(from,now=base[i]);
        glDrawElements(mode,count[i],type,first[i]);
    }
    if(now) moveAttributes(from,0);
    glBindBuffer(GL_ARRAY_BUFFER,old);
}
void drawBase(GLenum mode,GLsizei count,GLenum type,const void* first,GLint base){
    multiDrawBase(mode,&count,type,&first,1,&base);
}
void multiDrawElements(GLenum mode,const GLsizei* count,GLenum type,const void* const* first,GLsizei n){
    bufferNote();
    for(GLsizei i=0;i<n;i++) if(count[i]>0) glDrawElements(mode,count[i],type,first[i]);
}
void multiDrawArrays(GLenum mode,const GLint* first,const GLsizei* count,GLsizei n){
    bufferNote();
    for(GLsizei i=0;i<n;i++) if(count[i]>0) glDrawArrays(mode,first[i],count[i]);
}
// Desktop code may pick any pair of formats. GLES wants matching ones.
// order holds where red, green, blue and alpha are in the desktop pixel.
struct Format{GLint internal;GLenum format,type;int order[4];bool swap;};
Format pick(GLint internal,GLenum format,GLenum type){
    Format f{internal,format,type,{0,1,2,3},false};
    bool bgra=format==0x80e1,reverse=type==0x8035; // GL_BGRA, UNSIGNED_INT_8_8_8_8.
    auto order=[&](int r,int g,int b,int a){f.swap=true;f.order[0]=r;f.order[1]=g;f.order[2]=b;f.order[3]=a;};
    if(bgra && reverse) order(1,2,3,0);
    else if(bgra) order(2,1,0,3);
    else if(reverse) order(3,2,1,0);
    if(bgra) f.format=GL_RGBA;
    if(reverse || type==0x8367) f.type=GL_UNSIGNED_BYTE; // Or 8_8_8_8_REV.
    if(f.type!=GL_UNSIGNED_BYTE) f.swap=false;
    switch(internal){
        case GL_RGBA: case 4: f.internal=GL_RGBA8; break;
        case GL_RGB: case 3: f.internal=GL_RGB8; break;
        case GL_RG: f.internal=GL_RG8; break;
        case GL_RED: case 1: f.internal=GL_R8; break;
        case GL_DEPTH_COMPONENT: case 0x81a7: // GL_DEPTH_COMPONENT32.
            f.internal=type==GL_FLOAT?GL_DEPTH_COMPONENT32F:type==GL_UNSIGNED_SHORT?GL_DEPTH_COMPONENT16:GL_DEPTH_COMPONENT24;
            break;
        case GL_DEPTH_STENCIL: f.internal=GL_DEPTH24_STENCIL8; break;
        case 0x805b: f.internal=GL_RGBA16F; break; // GL_RGBA16.
        default: break;
    }
    switch(f.internal){
        case GL_DEPTH_COMPONENT24: f.format=GL_DEPTH_COMPONENT;f.type=GL_UNSIGNED_INT;break;
        case GL_DEPTH_COMPONENT16: f.format=GL_DEPTH_COMPONENT;f.type=GL_UNSIGNED_SHORT;break;
        case GL_DEPTH_COMPONENT32F: f.format=GL_DEPTH_COMPONENT;f.type=GL_FLOAT;break;
        case GL_DEPTH24_STENCIL8: f.format=GL_DEPTH_STENCIL;f.type=GL_UNSIGNED_INT_24_8;break;
        case GL_RGBA16F: case GL_RGB16F: case GL_R11F_G11F_B10F: case GL_RGBA32F: case GL_RG16F: case GL_R16F:
            if(f.type!=GL_FLOAT && f.type!=GL_HALF_FLOAT && !f.swap) f.type=GL_FLOAT;
            break;
        default: break;
    }
    return f;
}
// Upload pixels in GLES order. They come from memory or the bound unpack buffer.
template<class Upload> void unpack(const Format& f,int w,int h,const void* data,Upload upload){
    GLint buffer=0,row=0,rows=0,pixels=0;
    glGetIntegerv(GL_PIXEL_UNPACK_BUFFER_BINDING,&buffer);
    if(!f.swap || w<1 || h<1 || (!data && !buffer)){upload(data);return;}
    glGetIntegerv(GL_UNPACK_ROW_LENGTH,&row);
    glGetIntegerv(GL_UNPACK_SKIP_ROWS,&rows);
    glGetIntegerv(GL_UNPACK_SKIP_PIXELS,&pixels);
    if(!row) row=w;
    size_t skip=(size_t(rows)*row+pixels)*4,size=(size_t(h-1)*row+w)*4;
    const unsigned char* from=nullptr;
    if(buffer) from=static_cast<const unsigned char*>(glMapBufferRange(GL_PIXEL_UNPACK_BUFFER,
        reinterpret_cast<intptr_t>(data)+skip,size,GL_MAP_READ_BIT));
    else from=static_cast<const unsigned char*>(data)+skip;
    if(!from) return;
    std::vector<unsigned char> copy(size_t(w)*h*4);
    for(int y=0;y<h;y++) for(int x=0;x<w;x++) for(int c=0;c<4;c++)
        copy[(size_t(y)*w+x)*4+c]=from[(size_t(y)*row+x)*4+f.order[c]];
    if(buffer){
        glUnmapBuffer(GL_PIXEL_UNPACK_BUFFER);
        glBindBuffer(GL_PIXEL_UNPACK_BUFFER,0);
    }
    for(GLenum name:{GL_UNPACK_ROW_LENGTH,GL_UNPACK_SKIP_ROWS,GL_UNPACK_SKIP_PIXELS}) glPixelStorei(name,0);
    upload(copy.data());
    glPixelStorei(GL_UNPACK_ROW_LENGTH,row==w?0:row);
    glPixelStorei(GL_UNPACK_SKIP_ROWS,rows);
    glPixelStorei(GL_UNPACK_SKIP_PIXELS,pixels);
    if(buffer) glBindBuffer(GL_PIXEL_UNPACK_BUFFER,buffer);
}
void texImage2D(GLenum target,GLint level,GLint internal,GLsizei w,GLsizei h,GLint border,GLenum format,GLenum type,const void* data){
    if(target==0x8064) return; // A proxy only asks whether the size fits.
    foreignState=true;
    auto f=pick(internal,format,type);
    // Minecraft's own textures have fixed storage. Fill it instead of replacing it.
    GLint fixed=0;
    if(target==GL_TEXTURE_2D) glGetTexParameteriv(target,GL_TEXTURE_IMMUTABLE_FORMAT,&fixed);
    unpack(f,w,h,data,[&](const void* pixels){
        if(fixed) glTexSubImage2D(target,level,0,0,w,h,f.format,f.type,pixels);
        else glTexImage2D(target,level,f.internal,w,h,border,f.format,f.type,pixels);
    });
}
void texSubImage2D(GLenum target,GLint level,GLint x,GLint y,GLsizei w,GLsizei h,GLenum format,GLenum type,const void* data){
    foreignState=true;
    auto f=pick(0,format,type);
    unpack(f,w,h,data,[&](const void* pixels){glTexSubImage2D(target,level,x,y,w,h,f.format,f.type,pixels);});
}
// Reads the bound read framebuffer into memory or the bound pack buffer.
void readPixels(GLint x,GLint y,GLsizei w,GLsizei h,GLenum format,GLenum type,void* out){
    auto f=pick(0,format,type);
    if(!f.swap || w<1 || h<1){glReadPixels(x,y,w,h,f.format,f.type,out);return;}
    GLint buffer=0,row=0,rows=0,skip=0;
    glGetIntegerv(GL_PIXEL_PACK_BUFFER_BINDING,&buffer);
    glGetIntegerv(GL_PACK_ROW_LENGTH,&row);
    glGetIntegerv(GL_PACK_SKIP_ROWS,&rows);
    glGetIntegerv(GL_PACK_SKIP_PIXELS,&skip);
    // Read a tight copy. The caller's row layout applies to its own memory only.
    glBindBuffer(GL_PIXEL_PACK_BUFFER,0);
    for(GLenum name:{GL_PACK_ROW_LENGTH,GL_PACK_SKIP_ROWS,GL_PACK_SKIP_PIXELS}) glPixelStorei(name,0);
    std::vector<unsigned char> pixels(size_t(w)*h*4);
    glReadPixels(x,y,w,h,GL_RGBA,GL_UNSIGNED_BYTE,pixels.data());
    glPixelStorei(GL_PACK_ROW_LENGTH,row);
    glPixelStorei(GL_PACK_SKIP_ROWS,rows);
    glPixelStorei(GL_PACK_SKIP_PIXELS,skip);
    const size_t stride=size_t(row>0?row:w)*4,first=rows*stride+skip*size_t(4);
    if(buffer){
        // Keep what lies between the rows.
        glBindBuffer(GL_PIXEL_PACK_BUFFER,buffer);
        out=glMapBufferRange(GL_PIXEL_PACK_BUFFER,reinterpret_cast<intptr_t>(out)+first,(h-1)*stride+w*size_t(4),GL_MAP_WRITE_BIT);
    }else if(out) out=static_cast<unsigned char*>(out)+first;
    if(!out) return;
    auto from=pixels.data();
    for(int line=0;line<h;line++){
        auto to=static_cast<unsigned char*>(out)+line*stride;
        for(int i=0;i<w;i++,to+=4,from+=4) for(int c=0;c<4;c++) to[f.order[c]]=from[c];
    }
    if(buffer) glUnmapBuffer(GL_PIXEL_PACK_BUFFER);
}
void getTexImage(GLenum target,GLint level,GLenum format,GLenum type,void* out){
    GLint texture=0,old=0,w=0,h=0;
    static const auto levels=version()>=31?real<decltype(&glGetTexLevelParameteriv)>("glGetTexLevelParameteriv"):nullptr;
    if(target!=GL_TEXTURE_2D || !levels) return;
    glGetIntegerv(GL_TEXTURE_BINDING_2D,&texture);
    levels(target,level,GL_TEXTURE_WIDTH,&w);
    levels(target,level,GL_TEXTURE_HEIGHT,&h);
    glGetIntegerv(GL_READ_FRAMEBUFFER_BINDING,&old);
    GLuint fb=0;
    glGenFramebuffers(1,&fb);
    glBindFramebuffer(GL_READ_FRAMEBUFFER,fb);
    glFramebufferTexture2D(GL_READ_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,texture,level);
    if(glCheckFramebufferStatus(GL_READ_FRAMEBUFFER)==GL_FRAMEBUFFER_COMPLETE) readPixels(0,0,w,h,format,type,out);
    glBindFramebuffer(GL_READ_FRAMEBUFFER,old);
    glDeleteFramebuffers(1,&fb);
}
bool parameter(GLenum name){return name!=0x8501 && name!=0x8191 && name!=0x884b;} // LOD bias, mipmaps, depth mode.
void texParameteri(GLenum t,GLenum n,GLint v){
    if(!parameter(n)) return;
    if(v==0x2900) v=GL_CLAMP_TO_EDGE; // GL_CLAMP.
    glTexParameteri(t,n,v);
}
void texParameterf(GLenum t,GLenum n,GLfloat v){if(parameter(n)) glTexParameterf(t,n,v);}
// A desktop knows more of these. They are only wishes, and an error here ends mods that look for one.
void hint(GLenum target,GLenum mode){if(target==GL_GENERATE_MIPMAP_HINT || target==GL_FRAGMENT_SHADER_DERIVATIVE_HINT) glHint(target,mode);}
intptr_t nothing(){return 0;}

struct Entry{const char* name;void* call;};
#define OWN(name,call) {name,reinterpret_cast<void*>(&call)}
#define SHARED(name) {#name,reinterpret_cast<void*>(&shared::name)}
const Entry TABLE[]={
    SHARED(glActiveTexture),SHARED(glBindTexture),SHARED(glBindSampler),SHARED(glBindFramebuffer),SHARED(glBindVertexArray),
    SHARED(glBindBufferBase),SHARED(glBindBufferRange),SHARED(glUseProgram),SHARED(glViewport),SHARED(glScissor),
    SHARED(glColorMask),SHARED(glDepthMask),SHARED(glDepthFunc),SHARED(glCullFace),SHARED(glFrontFace),SHARED(glBlendFunc),
    SHARED(glBlendFuncSeparate),SHARED(glBlendEquation),SHARED(glBlendEquationSeparate),SHARED(glDeleteTextures),
    SHARED(glDeleteFramebuffers),SHARED(glDeleteProgram),SHARED(glDeleteBuffers),SHARED(glGenBuffers),SHARED(glGenVertexArrays),SHARED(glPixelStorei),SHARED(glPolygonOffset),OWN("glBindBuffer",bindBuffer),
    OWN("glEnable",enable),OWN("glDisable",disable),OWN("glIsEnabled",isEnabled),
    OWN("glGetString",getString),OWN("glGetStringi",getStringi),OWN("glGetIntegerv",getIntegerv),
    OWN("glDrawElements",drawElements),OWN("glDrawArrays",drawArrays),OWN("glUniform1i",uniform1i),OWN("glUniform1f",uniform1f),
    OWN("glUniform1fv",uUniform1fv),OWN("glUniform2fv",uUniform2fv),OWN("glUniform3fv",uUniform3fv),OWN("glUniform4fv",uUniform4fv),
    OWN("glUniform1iv",uUniform1iv),OWN("glUniform2iv",uUniform2iv),OWN("glUniform3iv",uUniform3iv),OWN("glUniform4iv",uUniform4iv),
    OWN("glUniformMatrix2fv",uUniformMatrix2fv),OWN("glUniformMatrix3fv",uUniformMatrix3fv),OWN("glUniformMatrix4fv",uUniformMatrix4fv),
    OWN("glBufferData",bufferData),OWN("glBufferSubData",bufferSubData),OWN("glShaderSource",shaderSource),OWN("glLinkProgram",linkProgram),OWN("glBindFragDataLocation",bindFragDataLocation),
    OWN("glClearDepth",clearDepth),OWN("glDepthRange",depthRange),OWN("glDrawBuffer",drawBuffer),
    OWN("glMapBuffer",mapBuffer),OWN("glGetBufferSubData",getBufferSubData),
    OWN("glVertexAttribPointer",attribPointer),OWN("glVertexAttribIPointer",attribIPointer),
    OWN("glEnableVertexAttribArray",enableAttrib),OWN("glDisableVertexAttribArray",disableAttrib),OWN("glDeleteVertexArrays",deleteArrays),
    OWN("glDrawElementsBaseVertex",drawBase),OWN("glMultiDrawElementsBaseVertex",multiDrawBase),
    OWN("glMultiDrawElements",multiDrawElements),OWN("glMultiDrawArrays",multiDrawArrays),
    OWN("glTexImage2D",texImage2D),OWN("glTexSubImage2D",texSubImage2D),OWN("glGetTexImage",getTexImage),OWN("glReadPixels",readPixels),
    OWN("glHint",hint),
    OWN("glTexParameteri",texParameteri),OWN("glTexParameterf",texParameterf)
};
}
// Minecraft before 1.21.5 remembers the GL state itself. Keep it across our own drawing.
struct Kept{
    static constexpr GLenum CAPS[]={GL_BLEND,GL_CULL_FACE,GL_DEPTH_TEST,GL_SCISSOR_TEST,GL_STENCIL_TEST,GL_POLYGON_OFFSET_FILL};
    static constexpr GLenum STORES[]={GL_UNPACK_ROW_LENGTH,GL_UNPACK_SKIP_ROWS,GL_UNPACK_SKIP_PIXELS,GL_UNPACK_ALIGNMENT,
        GL_PACK_ROW_LENGTH,GL_PACK_SKIP_ROWS,GL_PACK_SKIP_PIXELS,GL_PACK_ALIGNMENT};
    static constexpr int UNITS=4;
    GLboolean caps[6],color[4],depth;
    GLint draw,read,viewport[4],scissor[4],blend[4],equation[2],func,program,vao,array,unpack,pack,unit,texture[UNITS],sampler[UNITS],stores[8];
    GLfloat clear[4],clearDepth;
    void save(){
        auto get=[](GLenum name){GLint v=0;glGetIntegerv(name,&v);return v;};
        for(int i=0;i<6;i++) caps[i]=glIsEnabled(CAPS[i]);
        for(int i=0;i<8;i++) stores[i]=get(STORES[i]);
        glGetBooleanv(GL_COLOR_WRITEMASK,color);glGetBooleanv(GL_DEPTH_WRITEMASK,&depth);
        draw=get(GL_DRAW_FRAMEBUFFER_BINDING);read=get(GL_READ_FRAMEBUFFER_BINDING);
        glGetIntegerv(GL_VIEWPORT,viewport);glGetIntegerv(GL_SCISSOR_BOX,scissor);
        blend[0]=get(GL_BLEND_SRC_RGB);blend[1]=get(GL_BLEND_DST_RGB);blend[2]=get(GL_BLEND_SRC_ALPHA);blend[3]=get(GL_BLEND_DST_ALPHA);
        equation[0]=get(GL_BLEND_EQUATION_RGB);equation[1]=get(GL_BLEND_EQUATION_ALPHA);
        func=get(GL_DEPTH_FUNC);program=get(GL_CURRENT_PROGRAM);vao=get(GL_VERTEX_ARRAY_BINDING);array=get(GL_ARRAY_BUFFER_BINDING);
        unpack=get(GL_PIXEL_UNPACK_BUFFER_BINDING);pack=get(GL_PIXEL_PACK_BUFFER_BINDING);
        glGetFloatv(GL_COLOR_CLEAR_VALUE,clear);glGetFloatv(GL_DEPTH_CLEAR_VALUE,&clearDepth);
        unit=get(GL_ACTIVE_TEXTURE);
        for(int i=0;i<UNITS;i++){
            glActiveTexture(GL_TEXTURE0+i);
            texture[i]=get(GL_TEXTURE_BINDING_2D);sampler[i]=get(GL_SAMPLER_BINDING);
        }
        glActiveTexture(unit);
    }
    void restore(){
        for(int i=0;i<6;i++) (caps[i]?glEnable:glDisable)(CAPS[i]);
        for(int i=0;i<8;i++) glPixelStorei(STORES[i],stores[i]);
        glColorMask(color[0],color[1],color[2],color[3]);glDepthMask(depth);
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER,draw);glBindFramebuffer(GL_READ_FRAMEBUFFER,read);
        glViewport(viewport[0],viewport[1],viewport[2],viewport[3]);glScissor(scissor[0],scissor[1],scissor[2],scissor[3]);
        glBlendFuncSeparate(blend[0],blend[1],blend[2],blend[3]);glBlendEquationSeparate(equation[0],equation[1]);
        glDepthFunc(func);glUseProgram(program);glBindVertexArray(vao);glBindBuffer(GL_ARRAY_BUFFER,array);
        glBindBuffer(GL_PIXEL_UNPACK_BUFFER,unpack);glBindBuffer(GL_PIXEL_PACK_BUFFER,pack);
        glClearColor(clear[0],clear[1],clear[2],clear[3]);glClearDepthf(clearDepth);
        for(int i=0;i<UNITS;i++){
            glActiveTexture(GL_TEXTURE0+i);
            glBindTexture(GL_TEXTURE_2D,texture[i]);glBindSampler(i,sampler[i]);
        }
        glActiveTexture(unit);
        foreignState=true;
    }
};
std::vector<Kept> kept;
int rendererNote(char* out,int room); // gpu.cpp
/** For crash.h: what Minecraft last asked of the driver. It may have crashed in the middle of that. */
extern "C" JNIEXPORT int voxyGraphics(char* out,int room){
    int n=0;
    auto say=[&](const char* format,auto... args){if(n<room) n+=std::snprintf(out+n,size_t(room-n),format,args...);};
    n=std::min(room,rendererNote(out,room));
    say("Last graphics call %s, before it %s\n",calls::name(voxyCalls.last),calls::name(voxyCalls.before));
    const auto& d=shadow.draw;
    say("Last draw: mode %u, count %d, type 0x%x, at %ld\n",d.mode,d.count,d.type,long(d.at));
    say("Program %u, vertex array %u, buffer %u of %ld, framebuffer %u%s\n",shadow.programId,shadow.arrayId,shadow.buffer,long(shadow.size(shadow.buffer)),
        shadow.framebuffer,shadow.recording?", noting shapes":"");
    if(!shadow.array) return n;
    say("Indices in %u of %ld\n",shadow.array->element,long(shadow.size(shadow.array->element)));
    for(int i=0;i<16;i++){
        const auto& a=shadow.array->attributes[i];
        if(a.on) say("  %d: %d of 0x%x, every %d from %ld, in %u of %ld\n",i,a.size,a.type,a.stride,long(a.at),a.buffer,long(shadow.size(a.buffer)));
    }
    return n;
}
extern "C" {
// Pairs of true, then false. A VR frame nests them.
JNIEXPORT void JNICALL Java_dev_voxyquest_runtime_Gles_keepState(JNIEnv*,jclass,jboolean save){
    if(save){kept.emplace_back();kept.back().save();}
    else if(!kept.empty()){kept.back().restore();kept.pop_back();}
}
JNIEXPORT void JNICALL Java_dev_voxyquest_runtime_Gles_makeNames(JNIEnv*,jclass,jboolean making){ghosts.making=making;}
JNIEXPORT void JNICALL Java_dev_voxyquest_runtime_Gles_setConverter(JNIEnv*,jclass,jlong call){
    converter=reinterpret_cast<Convert>(call);
    foreignCode=true;
    while(glGetError()!=GL_NO_ERROR){} // LWJGL takes an old error for a missing context.
}
JNIEXPORT jlong JNICALL Java_dev_voxyquest_runtime_Gles_glProc(JNIEnv* env,jclass,jstring name){
    auto text=env->GetStringUTFChars(name,nullptr);
    if(!text) return 0;
    void* found=nullptr;
    for(auto& e:TABLE) if(!std::strcmp(e.name,text)){found=e.call;break;}
    if(!found) found=dlsym(library(),text);
    // A core function that GLES lacks does nothing. LWJGL would stop the game instead.
    if(!found) found=reinterpret_cast<void*>(&nothing);
    found=calls::follow(text,found);
    env->ReleaseStringUTFChars(name,text);
    return reinterpret_cast<jlong>(found);
}
}
