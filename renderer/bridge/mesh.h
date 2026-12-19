#pragma once
#include "../compat/desktop.h"
#include <array>

namespace voxy {
using Matrix = std::array<float,16>;
constexpr Matrix identity = {1,0,0,0, 0,1,0,0, 0,0,1,0, 0,0,0,1};

enum class Format : int { Textured=24, Block=32 };
struct Mesh {
    GLuint program=0, vao=0, texture=0, buffer=0, blocks[2]{};
    GLsizei count=0;
    GLsizei stride=0;
    compat::Quads indices;

    bool init(const char* vs,const char* fs,std::string& error, Format format=Format::Textured) {
        stride=static_cast<int>(format);
        program=compat::link(vs,fs,error);
        if(!program) return false;
        glGenVertexArrays(1,&vao);
        glBindVertexArray(vao);
        glGenBuffers(1,&buffer);
        glBindBuffer(GL_ARRAY_BUFFER,buffer);
        auto bind=[&](const char* name,int size,GLenum type,uintptr_t offset){
            GLint loc=glGetAttribLocation(program,name);
            if(loc<0) {error=std::string("Missing attribute ")+name;return false;}
            auto ptr=reinterpret_cast<void*>(offset);
            if(type==GL_SHORT) glVertexAttribIPointer(loc,size,type,stride,ptr);
            else glVertexAttribPointer(loc,size,type,type!=GL_FLOAT,stride,ptr);
            glEnableVertexAttribArray(loc);
            return true;
        };
        bool block=format==Format::Block;
        if(!bind("Position",3,GL_FLOAT,0) || !bind("UV0",2,GL_FLOAT,block?16:12) ||
           !bind("Color",4,GL_UNSIGNED_BYTE,block?12:20)) return false;
        if(block && (!bind("UV2",2,GL_SHORT,24) || !bind("Normal",3,GL_BYTE,28))) return false;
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
        if(!stride || !bytes || bytes%(4*stride)) return false;
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER,buffer);
        glBufferData(GL_ARRAY_BUFFER,bytes,vertices,GL_STATIC_DRAW);
        indices.bind(bytes/stride);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D,texture);
        glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,w,h,0,GL_RGBA,GL_UNSIGNED_BYTE,rgba);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
        count=GLsizei(bytes/(4*stride)*6);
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
