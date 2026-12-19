#pragma once
#include <GLES3/gl3.h>
#include <algorithm>
#include <cstdint>
#include <string>
#include <string_view>
#include <vector>

namespace voxy::compat {

inline GLuint linkES(const char* vertex, const char* fragment, std::string& error) {
    error.clear();
    GLuint program = glCreateProgram();
    if (!program) { error="Could not allocate shader program"; return 0; }
    auto attach = [&](GLenum stage, const char* input) {
        std::string_view translated(input);
        if (translated.empty()) { error="Unsupported desktop GLSL version"; return false; }
        GLuint shader = glCreateShader(stage);
        if (!shader) { error="Could not allocate shader"; return false; }
        const char* source = input;
        glShaderSource(shader,1,&source,nullptr);
        glCompileShader(shader);
        GLint ok=0;
        glGetShaderiv(shader,GL_COMPILE_STATUS,&ok);
        if (ok) glAttachShader(program,shader);
        else {
            char message[1024]{};
            glGetShaderInfoLog(shader,sizeof(message),nullptr,message);
            error = stage==GL_VERTEX_SHADER ? "Vertex: " : "Fragment: ";
            error += message;
        }
        glDeleteShader(shader);
        return ok!=0;
    };
    if (attach(GL_VERTEX_SHADER,vertex) && attach(GL_FRAGMENT_SHADER,fragment)) {
        glLinkProgram(program);
        GLint ok=0;
        glGetProgramiv(program,GL_LINK_STATUS,&ok);
        if (ok) return program;
        char message[1024]{};
        glGetProgramInfoLog(program,sizeof(message),nullptr,message);
        error = std::string("Link: ")+message;
    }
    glDeleteProgram(program);
    return 0;
}

// One shared index buffer for clockwise or counterclockwise quad streams.
// Offsets follow the original consecutive four-vertex winding.
struct Quads {
    GLuint id=0;
    size_t capacity=0;
    Quads()=default;
    Quads(const Quads&)=delete;
    Quads& operator=(const Quads&)=delete;
    ~Quads() { if(id) glDeleteBuffers(1,&id); }
    void bind(size_t vertices) {
        if(!id) glGenBuffers(1,&id);
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER,id);
        if(vertices<=capacity) return;
        capacity=vertices;
        std::vector<GLuint> indices;
        indices.reserve(vertices/4*6);
        for(size_t i=0;i+3<vertices;i+=4)
            for(unsigned offset:{0,1,2,0,2,3}) indices.push_back(GLuint(i+offset));
        glBufferData(GL_ELEMENT_ARRAY_BUFFER,indices.size()*sizeof(GLuint),indices.data(),GL_STATIC_DRAW);
    }
};
}
