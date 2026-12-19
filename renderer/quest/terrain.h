#pragma once
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <vector>

namespace valley {
struct Point { float x,y,z; };
struct Vertex { Point p; float u,v,material,light; };
using Mesh = std::vector<Vertex>;
enum Material { Grass, Dirt, Stone, Sand, Bark, Leaf, Water, Glass, Spark, Panel };

inline uint32_t noise(int x, int z) {
    uint32_t a = uint32_t(x)*370248451u ^ uint32_t(z)*1327217885u;
    a = (a ^ (a >> 16))*2246822519u;
    return a ^ (a >> 13);
}

inline void quad(Mesh& m, Point p, Point a, Point b, Material mat, float light=1) {
    for (int i : {0,1,3,0,3,2}) {
        float u=i&1, v=i>>1;
        m.push_back({{p.x+u*a.x+v*b.x,p.y+u*a.y+v*b.y,p.z+u*a.z+v*b.z},u,v,float(mat),light});
    }
}

inline int height(int x,int z) {
    if (std::abs(x)<=3 && z>=-2 && z<=3) return 0;
    float river=std::abs(z+6.f+1.8f*std::sin(x*.31f));
    if (river<2.4f) return -2;
    if (river<3.7f) return -1;
    float ridge=std::max(0.f,std::hypot(float(x),float(z))-7.f);
    return int(ridge*(.31f+.17f*std::sin(x*.46f)+.14f*std::cos(z*.58f)));
}
inline bool tree(int x,int z) {
    return height(x,z)>=0 && ((x==-5 && z==-2) || (x==5 && z==-3) ||
        ((std::abs(x)>7 || std::abs(z)>9) && noise(x,z)%39==1));
}
// Bake directional shadows into the static terrain, away from the draw loop.
inline float sun(int x,int y,int z) {
    for(int i=1;i<=6;i++) {
        int a=x-i,b=z-i/2;
        if(height(a,b)>y+i) return .65f;
        for(int j=-1;j<=1;j++)
            if(tree(a,b+j) && height(a,b+j)+5>=y+i) return .62f;
    }
    return 1;
}
inline void block(Mesh& m,int x,int y,int z,Material top,Material side,bool solid) {
    float X=x,Y=y,Z=z;
    float l=solid?sun(x,y,z):1;
    quad(m,{X,Y,Z},{1,0,0},{0,0,1},top,l);
    if(!solid) quad(m,{X,Y-1,Z},{1,0,0},{0,0,1},side,.55f);
    for(int s : {-1,1}) {
        float k=s>0 ? 1 : 0;
        if(!solid || height(x+s,z)<y)
            quad(m,{X+k,Y-1,Z},{0,0,1},{0,1,0},side,l*(s>0?.59f:.87f));
        if(!solid || height(x,z+s)<y)
            quad(m,{X,Y-1,Z+k},{1,0,0},{0,1,0},side,l*(s>0?.72f:.83f));
    }
}

inline void chunk(Mesh& mesh,Mesh& water,int cx,int cz) {
    for(int x=cx*8;x<cx*8+8;x++) for(int z=cz*8;z<cz*8+8;z++) {
        int h=height(x,z);
        Material top=h<0?Sand:h>6?Stone:Grass;
        block(mesh,x,h,z,top,top==Grass?Dirt:top,true);
        int bottom=std::min({height(x+1,z),height(x-1,z),height(x,z+1),height(x,z-1)});
        for(int y=h-1;y>bottom;y--) block(mesh,x,y,z,Stone,Stone,true);
        if(h<-1) quad(water,{float(x),-1.12f,float(z)},{1,0,0},{0,0,1},Water);
        if(tree(x,z)) {
            for(int i=1;i<=3;i++) block(mesh,x,h+i,z,Bark,Bark,false);
            for(int i=-1;i<=1;i++) for(int j=-1;j<=1;j++)
                block(mesh,x+i,h+4,z+j,Leaf,Leaf,false);
            block(mesh,x,h+5,z,Leaf,Leaf,false);
        }
    }
}
}
