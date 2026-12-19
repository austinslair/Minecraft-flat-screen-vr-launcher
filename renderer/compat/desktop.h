#pragma once
#include "../gpu.h"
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
    return linkES(toES(vertex).c_str(),toES(fragment).c_str(),error);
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

}
