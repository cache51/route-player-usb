#pragma once
#include <cstddef>
#include <cstdint>
#include <cstring>

#include "usb_profile.hpp"

namespace uac {
inline bool permits(const uint8_t *data,size_t size,uint32_t hz){
    if(size<2 || u16(data)==0 || u16(data)>(size-2)/12)return false;
    for(unsigned i=0;i<u16(data);++i){
        auto *r=data+2+i*12;
        auto lo=u32(r), hi=u32(r+4), step=u32(r+8);
        if(lo<=hz && hi>=hz && (!step || (hz-lo)%step==0))return true;
    }
    return false;
}
// Stereo integer PCM. No software volume or rate conversion. 24-bit input
// has already been left aligned by the file/stream decoder.
inline void pack(uint8_t *dst,const uint8_t *src,size_t frames,unsigned bits,unsigned slot=4){
    const unsigned width=bits==16?2:4;
    if(width==slot){memcpy(dst,src,frames*2*slot);return;}
    for(size_t i=0;i<2*frames;++i){
        if(width<slot){
            memset(dst,0,slot-width);
            memcpy(dst+slot-width,src,width);
        }else{
            // Only the unused low byte of left-aligned 24-bit input can be removed.
            memcpy(dst,src+width-slot,slot);
        }
        dst+=slot;src+=width;
    }
}
class PacketClock {
    const unsigned rate,ticks,base;
    uint64_t increment,phase=0;
public:
    unsigned reports=0,rejected=0;
    explicit PacketClock(unsigned hz,unsigned packetsPerSecond=8000,unsigned busBase=8000)
        :rate(hz),ticks(packetsPerSecond),base(busBase),increment(uint64_t(hz)<<16){}
    bool accept(uint32_t raw,unsigned bytes=4){
        // 10.14 per full-speed frame, or 16.16 per bus (micro)frame.
        // Keep a common denominator even if bInterval spans multiple ticks.
        uint64_t measured=uint64_t(raw)*(bytes==3?4000:base);
        uint64_t nominal=uint64_t(rate)<<16;
        if(measured<nominal-nominal/50 || measured>nominal+nominal/50){++rejected;return false;}
        increment=measured;
        ++reports;
        return true;
    }
    unsigned next(){
        phase+=increment;
        const uint64_t scale=uint64_t(ticks)<<16;
        unsigned n=phase/scale;
        phase%=scale;
        return n;
    }
};
}
