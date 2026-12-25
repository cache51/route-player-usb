#pragma once
#include "vendor/picosha2.h"
#include <condition_variable>
#include <mutex>
#include <thread>
#include <memory>
#include <zlib.h>

// One consumer, one producer. Each slot first holds decoded PCM, then the
// exact same bytes confirmed by write(). Only acknowledged slots enter the
// digest. No hashing, file I/O or network reads on the AudioTrack writer.
template<class Input>
class Pipeline {
public:
    static constexpr size_t block=8192, slots=96;
    struct Slot { alignas(16) uint8_t data[block*8]; size_t frames; };
private:
    Input &source;
    const size_t prefill;
    std::unique_ptr<Slot[]> ring{new Slot[slots]};
    uint64_t produced=0,accepted=0,hashed=0;
    bool cancel=false,finished=false,broken=false;
    std::mutex mutex;
    std::condition_variable signal;
    picosha2::hash256_one_by_one digest;
    uLong crc=crc32(0,nullptr,0);
    std::thread producer;
    void process(uint64_t cursor) {
        std::unique_lock<std::mutex> lock(mutex);
        for(;;){
            signal.wait(lock,[&]{return cancel || hashed<accepted || (!finished && produced-hashed<slots);});
            if(cancel)return;
            if(hashed<accepted) {
                Slot &slot=ring[hashed%slots];
                lock.unlock();
                size_t len=slot.frames*source.frameBytes();
                digest.process(slot.data,slot.data+len);
                crc=crc32(crc,slot.data,len);
                lock.lock();
                ++hashed;
            } else {
                Slot &slot=ring[produced%slots];
                lock.unlock();
                size_t n=source.read(slot.data,std::min<uint64_t>(source.length-cursor,block));
                slot.frames=n;
                cursor+=n;
                lock.lock();
                if(n)++produced;
                if(!n || cursor==source.length){
                    finished=true;
                    broken=source.damaged() || (!n && source.length!=UINT64_MAX);
                }
            }
            signal.notify_all();
        }
    }
public:
    Pipeline(Input &s,uint64_t offset,size_t lead):source(s),prefill(std::min(lead,slots)),producer([this,offset]{process(offset);}){}
    ~Pipeline(){
        {std::lock_guard<std::mutex> lock(mutex);cancel=true;}
        signal.notify_all();
        producer.join();
    }
    const Slot *next() {
        std::unique_lock<std::mutex> lock(mutex);
        signal.wait(lock,[&]{return finished || (accepted?produced>accepted:produced>=prefill);});
        return produced>accepted ? &ring[accepted%slots] : nullptr;
    }
    void confirm() {
        std::lock_guard<std::mutex> lock(mutex);
        ++accepted;
        signal.notify_all();
    }
    bool complete(){
        std::unique_lock<std::mutex> lock(mutex);
        signal.wait(lock,[&]{return hashed==accepted;});
        return !broken && accepted && accepted==produced && finished;
    }
    void report(uint64_t frames,uint32_t position,int underruns) {
        digest.finish();
        printf("SHA256 %s\n",picosha2::get_hash_hex_string(digest).c_str());
        printf("DONE %llu %08lx %u %d\n",(unsigned long long)frames,crc,position,underruns);
    }
};
