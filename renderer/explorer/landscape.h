#pragma once
#include "../stream.h"
#include <fstream>

namespace voxy {
class Landscape {
    static constexpr int span=48, height=384;
    std::vector<uint8_t> cells;
    int surface[span][span]{};
    struct Vertex {
        float x,y,z;
        uint8_t r,g,b,a;
        float u,v;
        int16_t light,sky;
        uint32_t normal;
    };
    static_assert(sizeof(Vertex)==32);
    uint8_t at(int x,int y,int z) const {
        if(x<0||x>=span||z<0||z>=span||y<0||y>=height) return 0;
        return cells[(z*span+x)*height+y];
    }
    static void face(std::vector<Vertex>& out,int x,int y,int z,int side,int tile){
        constexpr int corners[][4]={{0,4,6,2},{5,1,3,7},{0,1,5,4},{6,7,3,2},{1,0,2,3},{4,5,7,6}};
        constexpr uint8_t tint[][3]={{0,0,0},{125,190,84},{255,255,255},{255,255,255},{255,255,255},{64,159,244}};
        constexpr int16_t shade[]={186,186,132,240,208,208};
        for(int i=0;i<4;i++){
            int k=corners[side][i];
            float u=((tile-1)*16+((i==1||i==2)?15.5f:.5f))/80.f;
            float v=i<2?.96875f:.03125f;
            out.push_back({float(x+(k&1)),float(y+((k>>1)&1)),float(z+(k>>2)),
                tint[tile][0],tint[tile][1],tint[tile][2],255,u,v,0,shade[side],0});
        }
    }
public:
    bool load(const std::string& file){
        cells.resize(span*span*height);
        std::ifstream in(file,std::ios::binary);
        if(!in.read(reinterpret_cast<char*>(cells.data()),cells.size()) || in.peek()!=EOF) return false;
        for(int z=0;z<span;z++) for(int x=0;x<span;x++){
            int top=-1;
            for(int y=0;y<height;y++){
                int tile=at(x,y,z);
                if(tile>5) return false;
                if(tile) top=y;
            }
            if(top<0) return false;
            surface[z][x]=top+1;
        }
        return true;
    }
    float floorAt(float x,float z) const {
        return float(surface[std::clamp(int(z),0,47)][std::clamp(int(x),0,47)]);
    }
    bool build(Stream& stream){
        constexpr int d[][3]={{-1,0,0},{1,0,0},{0,-1,0},{0,1,0},{0,0,-1},{0,0,1}};
        std::vector<Vertex> mesh;
        // One-time generation. Suppress artificial cut faces along the perimeter.
        for(int sz=0;sz<3;sz++) for(int sx=0;sx<3;sx++) for(int sy=0;sy<24;sy++){
            mesh.clear();
            for(int z=sz*16;z<sz*16+16;z++) for(int x=sx*16;x<sx*16+16;x++){
                for(int y=sy*16;y<sy*16+16 && y<surface[z][x];y++){
                    int tile=at(x,y,z);
                    if(!tile) continue;
                    for(int f=0;f<6;f++){
                        int a=x+d[f][0], b=y+d[f][1], c=z+d[f][2];
                        if(a<0||a>=span||c<0||c>=span||b<0||at(a,b,c)) continue;
                        face(mesh,x%16,y%16,z%16,f,tile==1 && f!=3 ? 2:tile);
                    }
                }
            }
            if(!mesh.empty() && !stream.offer({sx,sy,sz},1,mesh.data(),mesh.size()*sizeof(Vertex))) return false;
        }
        return true;
    }
};
}
