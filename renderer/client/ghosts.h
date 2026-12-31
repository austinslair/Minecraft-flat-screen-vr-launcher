#pragma once
// Minecraft until 1.21.4 makes a vertex array and two buffers for each of the five layers of every
// chunk section around the player, also where there is only air. At 16 chunks that is 130,000 arrays
// and 260,000 buffers. The headset's driver stops giving out names long before, and what the game
// draws next has none. The data of sections goes to the shared buffers of terrain.h anyway. So their
// names are only numbers here, and the driver hears of one when data has to go there after all.
// Included once by glbridge.cpp.
struct Ghosts {
    static constexpr GLuint FIRST=0x40000000;
    static bool is(GLuint id){return id>=FIRST && id<0x80000000u;}
    struct Array {GLuint vertex=0,element=0,real=0;};
    bool making=false;
    GLuint next=FIRST;
    GLuint array=0,vertex=0,element=0; // What the game has bound, if it is one of these.
    // Stand in for those that are not real, so that nothing else changes when the game sets them up.
    GLuint scratch=0,spare[2]{};
    std::unordered_map<GLuint,Array> arrays; // Only the ones that were given data.
    std::unordered_map<GLuint,GLuint> buffers;
    void give(GLsizei n,GLuint* out){
        for(GLsizei i=0;i<n;i++){
            out[i]=next++;
            if(next>=0x60000000) next=FIRST; // The rest belongs to Gles.sectionName.
        }
    }
    GLuint bound(GLenum target) const {return target==GL_ARRAY_BUFFER?vertex:target==GL_ELEMENT_ARRAY_BUFFER?element:0;}
    GLuint real(GLuint id) const {
        if(!is(id)) return id;
        auto it=buffers.find(id);
        return it==buffers.end()?0:it->second;
    }
    GLuint make(GLuint id){
        auto& b=buffers[id];
        if(!b) glGenBuffers(1,&b);
        return b;
    }
    /** Returns the vertex array for the driver. */
    GLuint bindArray(GLuint id){
        element=0;
        array=is(id)?id:0;
        if(!array) return id;
        auto it=arrays.find(id);
        if(it!=arrays.end() && it->second.real) return it->second.real;
        if(!scratch) glGenVertexArrays(1,&scratch);
        return scratch;
    }
    /** Returns the buffer for the driver. */
    GLuint bindBuffer(GLenum target,GLuint id){
        const bool index=target==GL_ELEMENT_ARRAY_BUFFER;
        if(!index && target!=GL_ARRAY_BUFFER) return real(id);
        (index?element:vertex)=is(id)?id:0;
        if(array && id) (index?arrays[array].element:arrays[array].vertex)=id;
        if(GLuint known=real(id)) return known;
        if(!is(id)) return id;
        auto& s=spare[index];
        if(!s) glGenBuffers(1,&s);
        return s;
    }
};
