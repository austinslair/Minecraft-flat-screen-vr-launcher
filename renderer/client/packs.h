#pragma once
// Included once by gpu.cpp. Fewer draw calls for the terrain.
//
// The headset's driver has no call that draws a whole list. At 16 chunks that meant thousands
// of single calls in every frame. Here the chunk sections of one area get their indices in a
// row in one buffer, so that all neighbours in view draw in one call. A list is made again only
// when its sections change or the player has walked on, a few in each frame. Until then a
// section draws by itself as before, so nothing depends on a list being ready.

namespace {
struct Packs {
    static constexpr GLsizeiptr BLOCK=8<<20;
    static constexpr GLuint ROOM=BLOCK/4,UNIT=384; // In indices.
    static constexpr int AREA=8,TALL=7;             // 256 blocks wide and 128 high. See Gles.area.
    static constexpr float EXTRA=8;                 // Walking this far leaves a list usable.
    using Section=Terrain::Section;
    using State=Terrain::State;
    // What a list holds: everything of its sections, the two parts of drawSections, or water
    // that is only a surface. From above such water covers none of itself, so it needs no order.
    enum Kind {WHOLE,PARTS,WATER};
    static constexpr int SETS=8; // Of each kind and layer. Lists of one are never in another.
    static int set(uint64_t key){return int(key>>62)*2+int(key>>49&1);}
    struct Range {int block=-1;GLuint first=0,room=0;};
    struct Block {Mapped memory;std::map<GLuint,GLuint> free;};
    struct Pack {
        uint64_t key=0;
        std::vector<int> members;
        Range range;
        uint64_t built=0,used=0,asked=0;
        GLuint debt=0;
        uint32_t listed=0; // Like the one of its sections.
    };
    struct Old {uint64_t frame;Range range;};
    std::vector<std::unique_ptr<Block>> blocks;
    std::vector<Pack> packs;
    std::vector<int> spare,due;
    std::unordered_map<uint64_t,int> places;
    std::deque<Old> old;
    std::vector<GLuint> indices;
    uint32_t search=0; // One for each time the sections of a frame were looked through.
    uint64_t epoch[SETS]{}; // Goes up when a list of that set was made again.
    bool on=true;
    // What fits a little further around the player as well need not be asked again at every step.
    static constexpr float STEP=1;
    struct Stand {double x=0,y=0,z=0;float margin=0,far=0;bool facing=false,detail=false;} stood;
    uint32_t stands=0,turns=0;
    void stand(double x,double y,double z,float margin,float far,bool facing,bool detail){
        auto& s=stood;
        const double a=x-s.x,b=y-s.y,c=z-s.z;
        // The eyes of one head are closer together than this allows, and see things the same size.
        if(stands && a*a+b*b+c*c<STEP*STEP && margin<=s.margin && margin>s.margin-1 && std::abs(far-s.far)<=s.far*.01f && facing==s.facing && detail==s.detail) return;
        s={x,y,z,margin+.25f,far,facing,detail}; // View bobbing changes it a little all the time.
        stands++;
    }

    // The state a section draws in from here. Extra widens what counts as visible.
    static State state(const Section& s,const float (&eye)[3],float margin,float far,bool facing,bool detail,float extra=0){
        State now;
        float away=0;
        if(far>0 && margin>=0) for(float v:eye){float out=std::max({-v,v-16,0.f});away+=out*out;}
        now.level=int8_t(detail?-1:Terrain::level(s.sides,away,far));
        now.distant=far>0 && margin>=0 && away>far*far;
        const float room=margin+extra+(now.level>=0?4:0);
        for(int side=0;side<Terrain::SIDES;side++) if(!facing || Terrain::visible(s.sides,side,eye,room)) now.sides|=uint8_t(1<<side);
        return now;
    }
    // Whether a list made for one state still shows everything. It may be a little finer than
    // needed, but never coarser. So lists are made as if their sections were that much closer.
    static constexpr float FINER=1.12f;
    static bool fits(const Section& s,const State& made,const float (&eye)[3],float margin,float far,bool facing,bool detail){
        const State near=state(s,eye,margin,far*FINER*FINER,facing,detail),wide=state(s,eye,margin,far,facing,detail);
        if(made.level<near.level || made.level>wide.level) return false;
        if(made.distant!=near.distant && made.distant!=wide.distant) return false;
        const uint8_t need=near.sides|wide.sides;
        return (need&~made.sides)==0;
    }
    static bool fitsWater(const Section& s,const float (&eye)[3],float margin,float far,bool detail){
        return s.made.level>=state(s,eye,margin,far*FINER*FINER,false,detail).level && s.made.level<=state(s,eye,margin,far,false,detail).level;
    }
    template<class Emit> static void surface(const Section& s,const State& now,Emit emit){
        const auto* first=s.sides.lod[std::max<int>(now.level,0)];
        // The real one, which has the sides seen from below as well, comes before the copies.
        if(now.level<0) emit(0,first[0],false);
        else if(first[0]!=first[Terrain::SIDES]) emit(first[0],first[Terrain::SIDES]-first[0],true);
    }
    // Calls emit(first quad, quads, simpler copy) for what one part of a section draws.
    template<class Emit> static void runs(const Section& s,const State& now,int part,Emit emit){
        const bool divided=part>=0 && s.sides.looks;
        if(part==0 && !divided) return;
        auto shown=[&](int side){return (now.sides>>side&1)!=0;};
        if(now.level>=0){
            const auto* first=s.sides.lod[now.level];
            if(part<=0) for(int side=0,from=-1;side<=Terrain::SIDES;side++){
                if(side<Terrain::SIDES && first[side]==first[side+1]) continue;
                const bool draw=side<Terrain::SIDES && shown(side);
                if(draw && from<0) from=side;
                if(draw || from<0) continue;
                emit(first[from],first[side]-first[from],true);
                from=-1;
            }
            // Plants stay until they are about as small as the simplest copy's blocks.
            if(now.level>0 || !s.sides.looks || part==0) return;
        }
        for(int g=0,from=-1;g<=Terrain::GROUPS;g++){
            const bool end=g==Terrain::GROUPS;
            if(!end && s.sides.first[g]==s.sides.first[g+1]) continue;
            bool draw=!end && shown(Terrain::sideOf(g));
            if(draw && divided){
                const int look=Terrain::lookOf(g);
                if(now.level>=0) draw=look==Terrain::HOLES;
                else draw=look==Terrain::SOLID?part==0:look==Terrain::LEAF?part==(now.distant?0:1):
                     look==Terrain::INNER?part==1 && !now.distant:part==1;
            }
            if(draw && from<0) from=g;
            if(draw || from<0) continue;
            const GLuint first=s.sides.first[from],n=s.sides.first[g]-first;
            if(n) emit(first,n,false);
            from=-1;
        }
    }
    void release(const Range& r){
        auto& free=blocks[r.block]->free;
        auto [it,_]=free.emplace(r.first,r.room);
        auto next=std::next(it);
        if(next!=free.end() && it->first+it->second==next->first){it->second+=next->second;free.erase(next);}
        if(it!=free.begin()){
            auto before=std::prev(it);
            if(before->first+before->second==it->first){before->second+=it->second;free.erase(it);}
        }
    }
    void drop(Pack& p,const FrameClock& clock){
        if(p.range.block>=0) old.push_back({clock.now,p.range});
        p.range={};
    }
    // Once per frame.
    void collect(const FrameClock& clock,std::vector<Section>& sections){
        while(!old.empty() && old.front().frame<=clock.done){release(old.front().range);old.pop_front();}
        if(clock.now%256) return;
        for(size_t i=0;i<packs.size();i++){
            auto& p=packs[i];
            if(p.members.empty() || p.used+600>clock.now) continue;
            for(int m:p.members) if(sections[m].pack==int(i)){sections[m].pack=-1;sections[m].packed=false;}
            drop(p,clock);
            places.erase(p.key);
            epoch[set(p.key)]++;
            p=Pack{};
            spare.push_back(int(i));
        }
        // An unused block goes back, but keep one ready.
        int empty=0;
        for(auto& b:blocks) if(b->memory.id && b->free.size()==1 && b->free.begin()->second==ROOM && ++empty>1){b->memory.destroy();b->free.clear();}
    }
    Range take(const Capabilities& caps,GLuint n){
        const GLuint room=(n+UNIT-1)/UNIT*UNIT;
        if(room>ROOM) return {};
        for(size_t i=0;i<blocks.size();i++) for(auto it=blocks[i]->free.begin();it!=blocks[i]->free.end();++it) if(it->second>=room){
            Range r{int(i),it->first,room};
            const GLuint rest=it->second-room;
            blocks[i]->free.erase(it);
            if(rest) blocks[i]->free.emplace(r.first+room,rest);
            return r;
        }
        size_t i=0;
        while(i<blocks.size() && blocks[i]->memory.id) i++;
        if(i==blocks.size()) blocks.push_back(std::make_unique<Block>());
        if(!blocks[i]->memory.create(caps,BLOCK)) return {};
        blocks[i]->free.clear();
        if(room<ROOM) blocks[i]->free.emplace(room,ROOM-room);
        return {int(i),0,room};
    }
    // Neighbours next to each other, so that the edge of the view cuts a list into few pieces.
    static uint32_t order(const Section& s){
        uint32_t out=uint32_t(s.y>>4&7)<<8; // What is under the ground is mostly out of view together.
        for(int b=0;b<4;b++) out|=(s.x>>(4+b)&1u)<<(2*b)|(s.z>>(4+b)&1u)<<(2*b+1);
        return out;
    }
    // Finds the list of a section, and notes what a new one would save.
    void ask(const FrameClock& clock,std::vector<Section>& sections,int id,Kind kind,bool good){
        auto& s=sections[id];
        s.shown=clock.now;s.fit=good;s.checked=search;
        if(s.pack<0){
            const uint64_t key=uint64_t(uint32_t(s.x>>AREA)&0x1fffff)|uint64_t(uint32_t(s.z>>AREA)&0x1fffff)<<21|
                uint64_t(uint32_t(s.y>>TALL)&0x7f)<<42|uint64_t(s.layer)<<49|uint64_t(s.arena&0xfff)<<50|uint64_t(kind)<<62;
            auto [it,fresh]=places.try_emplace(key,-1);
            if(fresh){
                if(spare.empty()){it->second=int(packs.size());packs.emplace_back();}
                else{it->second=spare.back();spare.pop_back();}
                packs[it->second].key=key;
            }
            s.pack=it->second;
            packs[s.pack].members.push_back(id);
        }
        auto& p=packs[s.pack];
        p.used=clock.now;
        if(good) return;
        if(p.asked!=clock.now || !p.debt){
            if(p.asked!=clock.now) p.debt=0;
            p.asked=clock.now;
            if(!p.debt) due.push_back(s.pack);
        }
        p.debt++;
    }
    bool make(const Capabilities& caps,const FrameClock& clock,Terrain& t,int index,Kind kind,
              double x,double y,double z,float margin,float far,bool facing,bool detail){
        auto& p=packs[index];
        auto& sections=t.sections;
        auto keep=[&](int m){
            auto& s=sections[m];
            if(s.arena<0 || s.pack!=index) return false;
            if(s.shown+300>clock.now) return true;
            s.pack=-1;s.packed=false; // Not in view for long. It comes back when it is.
            return false;
        };
        std::sort(p.members.begin(),p.members.end());
        p.members.erase(std::unique(p.members.begin(),p.members.end()),p.members.end());
        p.members.erase(std::remove_if(p.members.begin(),p.members.end(),[&](int m){return !keep(m);}),p.members.end());
        std::sort(p.members.begin(),p.members.end(),[&](int a,int b){return order(sections[a])<order(sections[b]);});
        drop(p,clock);
        epoch[set(p.key)]++;
        p.built=clock.now;p.debt=0;
        indices.clear();
        for(int part=0;part<(kind==PARTS?2:1);part++) for(int m:p.members){
            auto& s=sections[m];
            if(!part){
                const float eye[3]={float(x-s.x),float(y-s.y),float(z-s.z)};
                s.made=state(s,eye,margin,far*FINER,facing,detail,EXTRA);
            }
            s.first[part]=GLuint(indices.size());
            auto emit=[&](GLuint first,GLuint n,bool){
                size_t at=indices.size();
                indices.resize(at+size_t(n)*6);
                GLuint* to=indices.data()+at;
                GLuint v=s.vertex+first*4;
                for(GLuint q=0;q<n;q++,v+=4,to+=6){to[0]=v;to[1]=v+1;to[2]=v+2;to[3]=v+2;to[4]=v+3;to[5]=v;}
            };
            if(kind==WATER) surface(s,s.made,emit);
            else runs(s,s.made,kind==PARTS?part:-1,emit);
            s.count[part]=GLuint(indices.size())-s.first[part];
        }
        bool ok=true;
        if(!indices.empty()){
            p.range=take(caps,GLuint(indices.size()));
            ok=p.range.block>=0 && blocks[p.range.block]->memory.write(GLintptr(p.range.first)*4,indices.data(),GLsizeiptr(indices.size()*4));
        }
        int place=0;
        for(int m:p.members){
            auto& s=sections[m];
            s.packed=ok;s.order=place++;
            s.fit=ok;s.stood=stands;
            for(auto& f:s.first) f+=p.range.first;
        }
        if(!ok) on=false; // No memory left. Everything goes on drawing by itself.
        return ok;
    }
    // Makes the lists again that save the most, for at most half a millisecond.
    // Returns how many are left.
    int work(const Capabilities& caps,const FrameClock& clock,Terrain& t,Kind kind,
             double x,double y,double z,float margin,float far,bool facing,bool detail){
        std::sort(due.begin(),due.end(),[&](int a,int b){return packs[a].debt>packs[b].debt;});
        const auto start=std::chrono::steady_clock::now();
        int left=0;
        for(int i:due){
            const auto& p=packs[i];
            // Sections come into view one after the other when the head turns. Wait for a few.
            if((p.built && p.built+8>clock.now) || std::chrono::steady_clock::now()-start>std::chrono::microseconds(500)){left++;continue;}
            if(!make(caps,clock,t,i,kind,x,y,z,margin,far,facing,detail)) break;
        }
        due.clear();
        return left;
    }
};
}
