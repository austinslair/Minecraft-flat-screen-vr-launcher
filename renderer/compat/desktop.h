#pragma once
#include <GLES3/gl3.h>
#include <algorithm>
#include <cstdint>
#include <string>
#include <string_view>
#include <vector>

namespace voxy::compat {

// Only the common vertex/fragment subset of desktop GLSL. No rewriting
// unknown extensions or emulation of unsupported stages.
inline std::string toES(std::string_view src) {
    auto end = src.find('\n');
    if (end == src.npos) return {};
    auto version = src.substr(0,end);
    if (!version.empty() && version.back() == '\r') version.remove_suffix(1);
    if (version != "#version 150" && version != "#version 150 core" &&
        version != "#version 330" && version != "#version 330 core") return {};
    std::string out = "#version 300 es\nprecision highp float;\nprecision highp int;\n"
                      "precision highp sampler2D;\nprecision highp sampler2DArray;\n#line 2\n";
    out.append(src.substr(end+1));
    return out;
}

inline GLuint link(const char* vertex, const char* fragment, std::string& error) {
    error.clear();
    GLuint program = glCreateProgram();
    if (!program) { error="Could not allocate shader program"; return 0; }
    auto attach = [&](GLenum stage, const char* input) {
        auto translated = toES(input);
        if (translated.empty()) { error="Unsupported desktop GLSL version"; return false; }
        GLuint shader = glCreateShader(stage);
        if (!shader) { error="Could not allocate shader"; return false; }
        const char* source = translated.c_str();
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

// Packed BGRA uploads with a byte stride. Do not mutate the caller's buffer.
inline bool unpackBGRA(const uint8_t* src, size_t bytes, size_t stride, size_t width,
                       size_t height, std::vector<uint8_t>& rgba) {
    if (!src || !width || !height || width > stride/4 || bytes < width*4 ||
        height-1 > (bytes-width*4)/stride) return false;
    rgba.resize(width*height*4);
    for (size_t y=0;y<height;++y) {
        for (size_t x=0;x<width;++x) {
            const uint8_t* p=src+y*stride+x*4;
            uint8_t* dst=rgba.data()+(y*width+x)*4;
            dst[0]=p[2]; dst[1]=p[1]; dst[2]=p[0]; dst[3]=p[3];
        }
    }
    return true;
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
