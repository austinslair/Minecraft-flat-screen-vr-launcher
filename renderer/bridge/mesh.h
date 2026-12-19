#pragma once
#include "../compat/desktop.h"
#include <array>

namespace voxy {
using Matrix = std::array<float,16>;
constexpr Matrix identity = {1,0,0,0, 0,1,0,0, 0,0,1,0, 0,0,0,1};

// Owns one POSITION_TEX_COLOR batch on one current GLES context.
struct Mesh {
    GLuint program=0, vao=0, texture=0, buffer=0, blocks[2]{};
    GLsizei count=0;
    compat::Quads indices;

    bool init(const char* vs,const char* fs,std::string& error) {
        program=compat::link(vs,fs,error);
        if(!program) return false;
        glGenVertexArrays(1,&vao);
        glBindVertexArray(vao);
        glGenBuffers(1,&buffer);
        glBindBuffer(GL_ARRAY_BUFFER,buffer);
        for(const char* name:{"Position","UV0","Color"}) {
            GLint loc=glGetAttribLocation(program,name);
            if(loc<0) {error=std::string("Missing attribute ")+name;return false;}
            const bool color=name[0]=='C';
            const bool uv=name[0]=='U';
            glVertexAttribPointer(loc,color?4:uv?2:3,color?GL_UNSIGNED_BYTE:GL_FLOAT,
                color,24,reinterpret_cast<void*>(uintptr_t(color?20:uv?12:0)));
            glEnableVertexAttribArray(loc);
        }
        glGenBuffers(2,blocks);
        for(int i=0;i<2;i++) {
            GLuint index=glGetUniformBlockIndex(program,i?"Projection":"DynamicTransforms");
            if(index==GL_INVALID_INDEX) {error="Missing transform block";return false;}
            glUniformBlockBinding(program,index,i);
            glBindBuffer(GL_UNIFORM_BUFFER,blocks[i]);
            glBufferData(GL_UNIFORM_BUFFER,i?64:160,nullptr,GL_DYNAMIC_DRAW);
        }
        glGenTextures(1,&texture);
        glUseProgram(program);
        glUniform1i(glGetUniformLocation(program,"Sampler0"),0);
        return glGetError()==GL_NO_ERROR;
    }

    bool upload(const void* vertices,size_t bytes,const void* rgba,int w,int h) {
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER,buffer);
        glBufferData(GL_ARRAY_BUFFER,bytes,vertices,GL_STATIC_DRAW);
        indices.bind(bytes/24);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D,texture);
        glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,w,h,0,GL_RGBA,GL_UNSIGNED_BYTE,rgba);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
        count=GLsizei(bytes/96*6);
        return glGetError()==GL_NO_ERROR;
    }

    void draw(const Matrix& view,const Matrix& projection) const {
        struct Transforms {Matrix view; float tint[4], offset[4]; Matrix uv;};
        static_assert(sizeof(Transforms)==160);
        Transforms data{view,{1,1,1,1},{},identity};
        glUseProgram(program);
        glBindBufferBase(GL_UNIFORM_BUFFER,0,blocks[0]);
        glBufferSubData(GL_UNIFORM_BUFFER,0,sizeof(data),&data);
        glBindBufferBase(GL_UNIFORM_BUFFER,1,blocks[1]);
        glBufferSubData(GL_UNIFORM_BUFFER,0,64,projection.data());
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D,texture);
        glBindVertexArray(vao);
        glDrawElements(GL_TRIANGLES,count,GL_UNSIGNED_INT,nullptr);
    }
    ~Mesh(){
        glDeleteBuffers(2,blocks);
        glDeleteBuffers(1,&buffer);
        glDeleteVertexArrays(1,&vao);
        glDeleteTextures(1,&texture);
        glDeleteProgram(program);
    }
};
inline thread_local Mesh* destination=nullptr;
}
