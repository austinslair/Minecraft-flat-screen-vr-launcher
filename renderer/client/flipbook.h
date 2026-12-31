// Moving pictures of an atlas, see Flipbook.java. Part of gpu.cpp.
JNIEXPORT jint JNICALL GPU(flipbookPage)(JNIEnv*,jclass,jint side,jint levels){
    if(!current) return 0;
    GLint old=0;
    GLuint id=0;
    glGetIntegerv(GL_TEXTURE_BINDING_2D,&old);
    for(int i=0;i<16 && glGetError()!=GL_NO_ERROR;i++);
    glGenTextures(1,&id);
    glBindTexture(GL_TEXTURE_2D,id);
    glTexStorage2D(GL_TEXTURE_2D,levels,GL_RGBA8,side,side);
    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST_MIPMAP_NEAREST);
    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
    bool ok=glGetError()==GL_NO_ERROR;
    glBindTexture(GL_TEXTURE_2D,old);
    if(ok) return GLint(id);
    glDeleteTextures(1,&id);
    return 0;
}
struct Flipbook {
    GLuint program=0,vao=0,buffer=0,target=0;
    GLint level=-1,size=-1;
    bool broken=false;
    bool ready(){
        if(program || broken) return program;
        const char* source[]={R"(#version 310 es
precision highp float;
precision highp int;
layout(location=0) in ivec4 place; // On the atlas: x, y, width and height.
layout(location=1) in ivec4 frames;
layout(location=2) in float share;
uniform ivec2 size;
uniform int level;
flat out ivec4 from;
flat out float mixed;
void main(){
    ivec2 corner=ivec2(gl_VertexID&1,gl_VertexID>>1);
    ivec2 at=place.xy>>level;
    gl_Position=vec4(vec2(at+corner*(place.zw>>level))/vec2(size)*2.0-1.0,0.0,1.0);
    from=(frames>>level)-at.xyxy;
    mixed=share;
})",R"(#version 310 es
precision highp float;
precision highp int;
uniform highp sampler2D pages;
uniform int level;
flat in ivec4 from;
flat in float mixed;
out vec4 color;
void main(){
    ivec2 at=ivec2(gl_FragCoord.xy);
    vec4 a=texelFetch(pages,at+from.xy,level);
    if(mixed<1.0){
        vec3 b=texelFetch(pages,at+from.zw,level).rgb;
        // Whole numbers, as the game counts them.
        a.rgb=floor((a.rgb*mixed+b*(1.0-mixed))*255.0+0.002)/255.0;
    }
    color=a;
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
        if(!linked){glDeleteProgram(program);program=0;broken=true;return false;}
        level=glGetUniformLocation(program,"level");
        size=glGetUniformLocation(program,"size");
        GLint array=0;
        glGetIntegerv(GL_ARRAY_BUFFER_BINDING,&array);
        glGenVertexArrays(1,&vao);
        glGenBuffers(1,&buffer);
        glGenFramebuffers(1,&target);
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER,buffer);
        for(GLuint i=0;i<3;i++){
            glEnableVertexAttribArray(i);
            glVertexAttribDivisor(i,1);
            if(i<2) glVertexAttribIPointer(i,4,GL_INT,36,reinterpret_cast<void*>(uintptr_t(i*16)));
            else glVertexAttribPointer(i,1,GL_FLOAT,GL_FALSE,36,reinterpret_cast<void*>(uintptr_t(32)));
        }
        glBindBuffer(GL_ARRAY_BUFFER,array);
        return true;
    }
    bool paint(GLuint atlas,GLuint page,int levels,const jint* data,int count){
        GLint oldProgram=0,oldVao=0,oldActive=0,oldTexture=0,oldSampler=0,oldRead=0,oldDraw=0,oldArray=0,view[4]={};
        glGetIntegerv(GL_CURRENT_PROGRAM,&oldProgram);glGetIntegerv(GL_VERTEX_ARRAY_BINDING,&oldVao);
        glGetIntegerv(GL_ACTIVE_TEXTURE,&oldActive);
        glActiveTexture(GL_TEXTURE0);
        glGetIntegerv(GL_TEXTURE_BINDING_2D,&oldTexture);glGetIntegerv(GL_SAMPLER_BINDING,&oldSampler);
        glGetIntegerv(GL_READ_FRAMEBUFFER_BINDING,&oldRead);glGetIntegerv(GL_DRAW_FRAMEBUFFER_BINDING,&oldDraw);
        glGetIntegerv(GL_ARRAY_BUFFER_BINDING,&oldArray);
        glGetIntegerv(GL_VIEWPORT,view);
        const GLenum kinds[]={GL_SCISSOR_TEST,GL_DEPTH_TEST,GL_CULL_FACE,GL_BLEND,GL_STENCIL_TEST};
        GLboolean on[5],mask[4];
        for(int i=0;i<5;i++) on[i]=glIsEnabled(kinds[i]);
        glGetBooleanv(GL_COLOR_WRITEMASK,mask);
        for(int i=0;i<16 && glGetError()!=GL_NO_ERROR;i++);
        bool ok=ready();
        if(ok){
            GLint wide=0,high=0;
            glBindTexture(GL_TEXTURE_2D,atlas);
            glGetTexLevelParameteriv(GL_TEXTURE_2D,0,GL_TEXTURE_WIDTH,&wide);
            glGetTexLevelParameteriv(GL_TEXTURE_2D,0,GL_TEXTURE_HEIGHT,&high);
            for(auto kind:kinds) glDisable(kind);
            glColorMask(GL_TRUE,GL_TRUE,GL_TRUE,GL_TRUE);
            glBindVertexArray(vao);
            glBindBuffer(GL_ARRAY_BUFFER,buffer);
            glBufferData(GL_ARRAY_BUFFER,count*36,data,GL_STREAM_DRAW);
            glUseProgram(program);
            glBindSampler(0,0);
            glBindTexture(GL_TEXTURE_2D,page);
            glBindFramebuffer(GL_FRAMEBUFFER,target);
            for(int i=0;i<levels && ok;i++){
                GLint w=std::max(1,wide>>i),h=std::max(1,high>>i);
                glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,atlas,i);
                ok=glCheckFramebufferStatus(GL_FRAMEBUFFER)==GL_FRAMEBUFFER_COMPLETE;
                if(!ok) break;
                glViewport(0,0,w,h);
                glUniform1i(level,i);
                glUniform2i(size,w,h);
                glDrawArraysInstanced(GL_TRIANGLE_STRIP,0,4,count);
            }
            glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,0,0);
            ok=ok && glGetError()==GL_NO_ERROR;
        }
        for(int i=0;i<5;i++) if(on[i]) glEnable(kinds[i]);
        glColorMask(mask[0],mask[1],mask[2],mask[3]);
        glViewport(view[0],view[1],view[2],view[3]);
        glBindFramebuffer(GL_READ_FRAMEBUFFER,oldRead);glBindFramebuffer(GL_DRAW_FRAMEBUFFER,oldDraw);
        glBindBuffer(GL_ARRAY_BUFFER,oldArray);
        glBindSampler(0,oldSampler);glBindTexture(GL_TEXTURE_2D,oldTexture);
        glActiveTexture(oldActive);
        glBindVertexArray(oldVao);
        glUseProgram(oldProgram);
        return ok;
    }
};
static Flipbook flipbooks;
JNIEXPORT jboolean JNICALL GPU(flipbook)(JNIEnv* env,jclass,jint atlas,jint page,jint levels,jintArray data,jint count){
    if(!current || count<=0 || count*9>env->GetArrayLength(data)) return false;
    static std::vector<jint> words;
    words.resize(count*9);
    env->GetIntArrayRegion(data,0,count*9,words.data());
    return flipbooks.paint(atlas,page,levels,words.data(),count);
}
