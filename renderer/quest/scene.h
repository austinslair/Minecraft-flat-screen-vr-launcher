#pragma once
#include "../stereo.h"
#include "atlas.h"
#include "timing.h"

namespace valley {
struct Batch {
    GLuint vao=0,buffer=0;
    GLsizei count=0;
    ~Batch(){glDeleteBuffers(1,&buffer); glDeleteVertexArrays(1,&vao);}
    void upload(const Mesh& mesh) {
        if(!vao) {
            glGenVertexArrays(1,&vao);
            glGenBuffers(1,&buffer);
            glBindVertexArray(vao);
            glBindBuffer(GL_ARRAY_BUFFER,buffer);
            glVertexAttribPointer(0,3,GL_FLOAT,GL_FALSE,sizeof(Vertex),nullptr);
            glVertexAttribPointer(1,4,GL_FLOAT,GL_FALSE,sizeof(Vertex),(void*)sizeof(Point));
            glEnableVertexAttribArray(0);
            glEnableVertexAttribArray(1);
        }
        glBindBuffer(GL_ARRAY_BUFFER,buffer);
        glBufferData(GL_ARRAY_BUFFER,mesh.size()*sizeof(Vertex),mesh.data(),GL_STATIC_DRAW);
        count=mesh.size();
    }
    void draw(GLenum mode=GL_TRIANGLES) const {
        glBindVertexArray(vao);
        glDrawArrays(mode,0,count);
    }
};
}

struct Scene {
    GLuint program=0,atlasId=0,panel=0;
    GLint origin,rotation,angles,seconds;
    valley::Batch terrain,water,glass,particles;
    struct Edge {valley::Batch land,river;};
    Edge edges[8];
    valley::Mesh landScratch,riverScratch;
    unsigned nextChunk=0;
    XrTime first=0,lastLoad=0;
    Timing timing;

    void stream(){
        // Replace just one outer chunk per step. Inner terrain never moves.
        int i=nextChunk%8;
        int z=(nextChunk/8)%2?-4:-3;
        landScratch.clear();
        riverScratch.clear();
        valley::chunk(landScratch,riverScratch,i-4,z);
        edges[i].land.upload(landScratch);
        edges[i].river.upload(riverScratch);
        ++nextChunk;
    }
    void build(){
        using namespace valley;
        Mesh solid,liquid,pane,dust;
        for(int x=-3;x<3;x++) for(int z=-2;z<3;z++) chunk(solid,liquid,x,z);
        for(float x : {-2.55f,-1.23f,1.38f,3.13f}) {
            float z=x<0?-2.63f:-3.63f;
            quad(solid,{x,-1.1f,z},{.09f,0,0},{0,3.5f,0},Bark);
        }
        quad(solid,{1.3f,1,-3.6f},{2,0,0},{0,1.6f,0},Panel);
        quad(pane,{-2.6f,.8f,-2.6f},{1.5f,0,0},{0,1.7f,0},Glass);
        for(int i=0;i<120;i++) {
            float x=int(noise(i,8)%240)*.05f-6;
            float z=-1-int(noise(i,3)%180)*.05f;
            dust.push_back({{x,(i%35)*.1f,z},0,0,Spark,1});
        }
        terrain.upload(solid);
        water.upload(liquid);
        glass.upload(pane);
        particles.upload(dust);
        for(int i=0;i<8;i++) stream();
    }
    bool init(){
        program=glCreateProgram();
        auto add=[&](GLenum stage,const char* src){
            GLuint s=glCreateShader(stage);
            glShaderSource(s,1,&src,nullptr);
            glCompileShader(s);
            glAttachShader(program,s);
            glDeleteShader(s);
        };
        add(GL_VERTEX_SHADER,R"(#version 300 es
        layout(location=0) in vec3 position;
        layout(location=1) in vec4 attributes;
        uniform vec3 origin;
        uniform vec4 rotation,angles;
        uniform float seconds;
        out vec4 tex;
        out float fog;
        void main(){
            tex=attributes;
            vec3 p=position;
            if(tex.z==8.){
                p.y=mod(p.y+seconds*.18,3.5);
                p.x+=sin(seconds+p.z)*.23;
                tex.w=.6+.4*sin(3.*seconds+p.x*6.);
            }
            p=p*.65-vec3(0,1.52,0)-origin;
            fog=smoothstep(7.,16.,length(p));
            vec3 q=-rotation.xyz;
            vec3 v=p+2.*cross(q,cross(q,p)+rotation.w*p);
            float w=-v.z;
            vec2 xy=(2.*v.xy-w*(angles.zw+angles.xy))/(angles.zw-angles.xy);
            const float n=.045, f=48.;
            gl_Position=vec4(xy,((f+n)*w-2.*f*n)/(f-n),w);
            gl_PointSize=clamp(28./max(w,.1),2.,15.);
        })");
        add(GL_FRAGMENT_SHADER,R"(#version 300 es
        precision highp float;
        uniform highp sampler2DArray atlas;
        uniform sampler2D panel;
        uniform float seconds;
        in vec4 tex;
        in float fog;
        out vec4 pixel;
        void main(){
            vec2 uv=tex.xy;
            if(tex.z==6.) uv+=vec2(seconds*.07,seconds*.024);
            vec4 c=tex.z==9.?texture(panel,uv):texture(atlas,vec3(uv,tex.z));
            if(tex.z==5. && c.a<.48) discard;
            if(tex.z==8.) c.a=tex.w;
            pixel=vec4(mix(c.rgb*tex.w,vec3(.60,.80,.91),fog),c.a);
        })");
        glLinkProgram(program);
        GLint ok;
        glGetProgramiv(program,GL_LINK_STATUS,&ok);
        if(!ok) return false;
        glUseProgram(program);
        origin=glGetUniformLocation(program,"origin");
        rotation=glGetUniformLocation(program,"rotation");
        angles=glGetUniformLocation(program,"angles");
        seconds=glGetUniformLocation(program,"seconds");
        glUniform1i(glGetUniformLocation(program,"atlas"),0);
        glUniform1i(glGetUniformLocation(program,"panel"),1);
        glActiveTexture(GL_TEXTURE0);
        atlasId=valley::atlas();
        glGenTextures(1,&panel);
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D,panel);
        glTexStorage2D(GL_TEXTURE_2D,1,GL_RGBA8,40,32);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_NEAREST);
        results(0,0);
        timing.init();
        build();
        return glGetError()==GL_NO_ERROR;
    }
    void results(int hz,int fps){
        glActiveTexture(GL_TEXTURE1);
        glBindTexture(GL_TEXTURE_2D,panel);
        valley::board(hz,fps,timing.cpu(),timing.gpu());
        timing.reset();
    }
    ~Scene(){
        glDeleteTextures(1,&panel);
        glDeleteTextures(1,&atlasId);
        glDeleteProgram(program);
    }
    static bool draw(void* data,unsigned eye,const XrView& v,XrTime time) noexcept {
        auto& s=*static_cast<Scene*>(data);
        if(!eye) {
            s.timing.begin();
            if(!s.first) s.first=s.lastLoad=time;
            if(time-s.lastLoad>=500000000) {s.stream(); s.lastLoad=time;}
        }
        auto p=v.pose.position;
        auto q=v.pose.orientation;
        auto f=v.fov;
        glUseProgram(s.program);
        glUniform3f(s.origin,p.x,p.y,p.z);
        glUniform4f(s.rotation,q.x,q.y,q.z,q.w);
        glUniform4f(s.angles,tanf(f.angleLeft),tanf(f.angleDown),tanf(f.angleRight),tanf(f.angleUp));
        glUniform1f(s.seconds,float((time-s.first)*1e-9));
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D_ARRAY,s.atlasId);
        constexpr GLfloat sky[]={.60f,.80f,.91f,1};
        glClearBufferfv(GL_COLOR,0,sky);
        glDisable(GL_BLEND);
        glEnable(GL_DEPTH_TEST);
        s.terrain.draw();
        for(auto& edge:s.edges) edge.land.draw();
        glEnable(GL_BLEND);
        glBlendFuncSeparate(GL_SRC_ALPHA,GL_ONE_MINUS_SRC_ALPHA,GL_ONE,GL_ONE_MINUS_SRC_ALPHA);
        glDepthMask(GL_FALSE);
        s.water.draw();
        for(auto& edge:s.edges) edge.river.draw();
        s.glass.draw();
        s.particles.draw(GL_POINTS);
        glDepthMask(GL_TRUE);
        glDisable(GL_BLEND);
        glDisable(GL_DEPTH_TEST);
        if(eye) s.timing.end();
        return true;
    }
};
