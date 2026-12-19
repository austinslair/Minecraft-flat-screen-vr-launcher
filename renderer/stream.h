#pragma once
#include "world.h"
#include <mutex>
#include <tuple>
#include <deque>

namespace voxy {
// One stream per world. Producers own the source only until offer returns.
// The GLES thread alone owns the resident set and calls drain.
class Stream {
public:
    struct Position {
        int x,y,z;
        bool operator<(const Position& p) const {
            return std::tie(x,y,z)<std::tie(p.x,p.y,p.z);
        }
        uint64_t id() const {
            return ((uint64_t(x)&0x3fffff)<<42) | ((uint64_t(z)&0x3fffff)<<20)
                | (uint64_t(y)&0xfffff);
        }
        int distance(Position p) const {
            return std::max({std::abs(x-p.x),std::abs(y-p.y),std::abs(z-p.z)});
        }
    };
private:
    struct Update { uint64_t revision; std::vector<unsigned char> data; };
    std::mutex lock;
    std::map<Position,Update> pending;
    struct State {uint64_t revision; bool loaded;};
    std::map<Position,State> resident;
    size_t loaded=0;
    size_t queued=0;
    size_t limit;
    Position center{};
    bool located=false;
    static constexpr int radius=5;
    // One FIFO per distance. Rebuild only on crossing a section boundary.
    std::array<std::deque<Position>,radius+1> ready;
public:
    explicit Stream(size_t budget=64u<<20):limit(budget){}
    // An empty update unloads a section. False means retry or request a rebuild.
    bool offer(Position pos,uint64_t revision,const void* src,size_t bytes,
               const void* cutout=nullptr,size_t extra=0){
        constexpr size_t maxSection=32u<<20;
        if(bytes%128 || extra%128 || extra>maxSection || bytes>maxSection-extra ||
           bytes+extra>limit || (bytes && !src) || (extra && !cutout) ||
           pos.x < -2097152 || pos.x>2097151 || pos.z < -2097152 ||
           pos.z>2097151 || pos.y < -524288 || pos.y>524287) return false;
        Update next{revision,{}};
        if(bytes+extra){
            {
                std::lock_guard<std::mutex> guard(lock);
                if(located && pos.distance(center)>radius) return false;
            }
            next.data.reserve(bytes+extra);
            auto append=[&](const void* source,size_t length){
                auto data=static_cast<const unsigned char*>(source);
                if(length) next.data.insert(next.data.end(),data,data+length);
            };
            append(src,bytes);
            append(cutout,extra);
            bytes+=extra;
        }
        std::lock_guard<std::mutex> guard(lock);
        if(located && pos.distance(center)>radius) return false;
        auto it=pending.find(pos);
        if(it!=pending.end() && it->second.revision>=revision) return true;
        size_t old=it==pending.end()?0:it->second.data.size();
        if(queued-old+bytes>limit || (it==pending.end() && pending.size()>=4096)) return false;
        if(located && it==pending.end()) ready[pos.distance(center)].push_back(pos);
        queued=queued-old+bytes;
        std::swap(pending[pos],next);
        return true;
    }
    size_t count() const {return loaded;}
    // Keep all GL operations outside the queue lock. A single oversized section
    // may exceed the byte target to avoid blocking the queue indefinitely.
    int drain(World& world,Position camera,size_t maxUpdates=8,size_t maxBytes=1u<<20){
        bool moved=false;
        {
            std::lock_guard<std::mutex> guard(lock);
            moved=!located || camera.distance(center)!=0;
            if(moved){
                center=camera;
                located=true;
                for(auto& bucket:ready) bucket.clear();
                for(auto i=pending.begin();i!=pending.end();){
                    int distance=i->first.distance(center);
                    if(distance>radius){
                        queued-=i->second.data.size();
                        i=pending.erase(i);
                    }else{
                        ready[distance].push_back(i->first);
                        ++i;
                    }
                }
            }
        }
        if(moved){
            for(auto it=resident.begin();it!=resident.end();){
                if(it->first.distance(camera)>radius){
                    if(it->second.loaded){world.remove(it->first.id()); --loaded;}
                    it=resident.erase(it);
                }else ++it;
            }
        }
        int applied=0;
        size_t used=0;
        for(size_t i=0;i<maxUpdates;i++){
            Position p;
            Update next{};
            {
                std::lock_guard<std::mutex> guard(lock);
                if(pending.empty()) break;
                auto bucket=std::find_if(ready.begin(),ready.end(),[](const auto& q){return !q.empty();});
                p=bucket->front();
                auto best=pending.find(p);
                if(used && used+best->second.data.size()>maxBytes) break;
                bucket->pop_front();
                next=std::move(best->second);
                queued-=next.data.size();
                pending.erase(best);
            }
            auto it=resident.find(p);
            if(it!=resident.end() && it->second.revision>=next.revision) continue;
            bool wasLoaded=it!=resident.end() && it->second.loaded;
            if(next.data.empty()){
                if(wasLoaded){world.remove(p.id()); --loaded;}
                resident[p]={next.revision,false};
            }else{
                if(!world.upload(p.id(),{16.f*p.x,16.f*p.y,16.f*p.z},
                                 next.data.data(),next.data.size())) return -1;
                resident[p]={next.revision,true};
                if(!wasLoaded) ++loaded;
                used+=next.data.size();
            }
            ++applied;
        }
        return applied;
    }
};
}
