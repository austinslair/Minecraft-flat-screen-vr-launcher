#pragma once
#include "terrain.h"
#include "../compat/desktop.h"
#include <GLES3/gl3.h>
#include <array>
#include <cstdio>

namespace valley {
struct Pixel { uint8_t r,g,b,a; };
inline GLuint atlas() {
    constexpr Pixel palette[]={{103,169,79,255},{141,90,60,255},{135,144,157,255},
        {233,202,141,255},{116,71,47,255},{37,122,77,255},{33,163,204,166},
        {144,221,235,66},{255,232,110,255}};
    Pixel pixels[Panel][16][16];
    for(int m=0;m<Panel;m++) for(int y=0;y<16;y++) for(int x=0;x<16;x++){
        Pixel p=palette[m];
        auto seed=noise(x+19*m,y);
        int d=int(seed%33)-16;
        if(m==Bark) d+=int(noise(x,3)%40)-20;
        if(m==Leaf && seed%5==0) p.a=0;
        if(m==Glass) {
            d=0;
            if(!x || !y || x==15 || y==15 || x+y==8) p.a=195;
        }
        auto tint=[&](int c){return uint8_t(std::clamp(c+d,0,255));};
        pixels[m][y][x]={tint(p.b),tint(p.g),tint(p.r),p.a};
    }
    std::vector<uint8_t> rgba;
    if(!voxy::compat::unpackBGRA(reinterpret_cast<const uint8_t*>(pixels),
        sizeof(pixels),16*4,16,Panel*16,rgba)) return 0;
    GLuint id;
    glGenTextures(1,&id);
    glBindTexture(GL_TEXTURE_2D_ARRAY,id);
    glTexStorage3D(GL_TEXTURE_2D_ARRAY,5,GL_RGBA8,16,16,Panel);
    glTexSubImage3D(GL_TEXTURE_2D_ARRAY,0,0,0,0,16,16,Panel,GL_RGBA,GL_UNSIGNED_BYTE,rgba.data());
    glGenerateMipmap(GL_TEXTURE_2D_ARRAY);
    glTexParameteri(GL_TEXTURE_2D_ARRAY,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
    glTexParameteri(GL_TEXTURE_2D_ARRAY,GL_TEXTURE_MIN_FILTER,GL_LINEAR_MIPMAP_LINEAR);
    return id;
}

// Five-row bitmap lettering for the world-space results board.
inline void board(int hz,int fps,int cpu,int gpu,int gap) {
    constexpr char chars[]="0123456789HZFPSCUG-.A";
    constexpr int glyph[]={0x7B6F,0x2C97,0x73E7,0x73CF,0x5BC9,0x79CF,0x79EF,0x7249,0x7BEF,0x7BCF,
        0x5BED,0x72A7,0x79A4,0x7BE4,0x79CF,0x7927,0x5B6F,0x796F,0x01C0,0x0002,0x2BED};
    char rows[5][32];
    if(hz) std::snprintf(rows[0],32,"HZ  %3d",hz); else std::snprintf(rows[0],32,"HZ   --");
    std::snprintf(rows[1],32,"FPS %3d",fps);
    std::snprintf(rows[2],32,"CPU %2d.%d",cpu/10,cpu%10);
    if(gpu<0) std::snprintf(rows[3],32,"GPU  --");
    else std::snprintf(rows[3],32,"GPU %2d.%d",gpu/10,gpu%10);
    std::snprintf(rows[4],32,"GAP %2d.%d",gap/10,gap%10);
    Pixel data[40][40];
    for(auto& line:data) for(auto& p:line) p={15,38,41,255};
    for(int r=0;r<5;r++) for(int i=0;i<10 && rows[r][i];i++)
        for(int k=0;chars[k];k++) if(chars[k]==rows[r][i])
            for(int j=0;j<15;j++) if(glyph[k]&(1<<(14-j)))
                data[37-8*r-j/3][1+4*i+j%3]=i<3?Pixel{105,223,184,255}:Pixel{255,237,195,255};
    glTexSubImage2D(GL_TEXTURE_2D,0,0,0,40,40,GL_RGBA,GL_UNSIGNED_BYTE,data);
}
}
