#pragma once
#include "stereo.h"
#include <string>

namespace voxy {
// Owns the draw resources only. Create and destroy on the GLES thread.
class Menu {
    GLuint program=0, vao=0, sampler=0;
    GLint matrix=-1;
public:
    Menu()=default;
    Menu(const Menu&)=delete;
    Menu& operator=(const Menu&)=delete;
    ~Menu();
    bool init(std::string&);
    struct Frame {
        const Menu& menu;
        GLuint texture;
        int width, height;
    };
    // Borrow one resolved 2D game target for a complete Stereo::frame call.
    // The producer must finish issuing writes before drawing either eye.
    static bool draw(void*,unsigned,const XrView&,XrTime) noexcept;
};
}
