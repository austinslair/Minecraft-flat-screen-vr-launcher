#pragma once
#include "../compat/desktop.h"
#include <cassert>

inline void checkDesktopInputs(){
    using namespace voxy::compat;
    const uint8_t bgra[]={1,2,3,4,9,9,9,9,5,6,7,8};
    std::vector<uint8_t> pixels;
    assert(unpackBGRA(bgra,sizeof(bgra),8,1,2,pixels));
    assert((pixels==std::vector<uint8_t>{3,2,1,4,7,6,5,8}));
    assert(!unpackBGRA(bgra,11,8,1,2,pixels));
    assert(!unpackBGRA(bgra,12,0,1,1,pixels));
    assert(!unpackBGRA(bgra,12,4,SIZE_MAX,1,pixels));

    std::string error;
    assert(!link("#version 460\nvoid main(){}","",error));
    assert(!error.empty());
    auto program=link("#version 150\r\nin vec4 Position; void main(){gl_Position=Position;}",
                      "#version 150\nout vec4 color; void main(){color=vec4(1.);}",error);
    assert(program && error.empty());
    glDeleteProgram(program);
    GLuint vao;
    glGenVertexArrays(1,&vao);
    glBindVertexArray(vao);
    Quads quads;
    quads.bind(4);
    quads.bind(8);
    quads.bind(4);
    assert(quads.capacity==8);
    const GLuint expected[]={0,1,2,0,2,3,4,5,6,4,6,7};
    auto data=static_cast<const GLuint*>(glMapBufferRange(GL_ELEMENT_ARRAY_BUFFER,0,sizeof(expected),GL_MAP_READ_BIT));
    assert(data && std::equal(expected,expected+12,data));
    assert(glUnmapBuffer(GL_ELEMENT_ARRAY_BUFFER));
    glDeleteVertexArrays(1,&vao);
    assert(glGetError()==GL_NO_ERROR);
}
