#pragma once
#include <cstddef>
#include <cstdint>
#include <cstring>

// Deliberately support the measured XMOS UAC2 layout only. Never select the
// vendor, firmware-update or raw (DSD) alternate even on a VID/PID match.
namespace uac {
inline unsigned u16(const uint8_t *p){return unsigned(p[0]) | (unsigned(p[1])<<8);}
inline uint32_t u32(const uint8_t *p){return u16(p) | (uint32_t(u16(p+2))<<16);}
inline bool supported(const uint8_t *p,size_t n) {
    if(n<27 || p[0]!=18 || p[1]!=1 || u16(p+8)!=0x20b1 || u16(p+10)!=0x307c ||
       p[18]!=9 || p[19]!=2 || p[23]!=1 || u16(p+20)>n-18) return false;
    size_t end=18+u16(p+20);
    bool control=false,stream=false;
    bool source=false,selector=false,terminal=false,pcm=false,format=false,out=false,feedback=false;
    for(size_t off=18;off<end;){
        const uint8_t *d=p+off;
        if (end-off<2 || d[0]<2 || d[0]>end-off) return false;
        unsigned len=d[0];
        if(d[1]==4){
            if(len<9)return false;
            control=d[2]==0 && d[3]==0 && d[5]==1 && d[6]==1 && d[7]==32;
            stream=d[2]==1 && d[3]==2 && d[4]==2 && d[5]==1 && d[6]==2 && d[7]==32;
        }
        if(control && d[1]==36 && len>=8){
            if(d[2]==10 && d[3]==41 && (d[5]&3)==3)source=true;
            if(d[2]==11 && d[3]==40 && d[4]==1 && d[5]==41)selector=true;
            if(d[2]==2 && len>=17 && d[3]==2 && u16(d+4)==0x101 && d[7]==40 && d[8]==2)terminal=true;
        }
        if(stream && d[1]==36 && len>=6){
            if(d[2]==1 && len>=16 && d[3]==2 && d[5]==1 && u32(d+6)==1 && d[10]==2)pcm=true;
            if(d[2]==2 && d[3]==1 && d[4]==4 && d[5]==32)format=true;
        }
        if(stream && d[1]==5 && len>=7){
            if(d[2]==1 && d[3]==5 && u16(d+4)==776 && d[6]==1)out=true;
            if(d[2]==129 && d[3]==17 && u16(d+4)==4 && d[6]==4)feedback=true;
        }
        off+=len;
    }
    return source && selector && terminal && pcm && format && out && feedback;
}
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
inline void pack(uint8_t *dst,const uint8_t *src,size_t frames,unsigned bits){
    if(bits!=16){memcpy(dst,src,frames*8);return;}
    for(size_t i=0;i<2*frames;++i){
        dst[0]=dst[1]=0;
        dst[2]=src[0];dst[3]=src[1];
        dst+=4;src+=2;
    }
}
class PacketClock {
    const uint32_t nominal;
    uint32_t value,phase=0;
public:
    unsigned reports=0,rejected=0;
    explicit PacketClock(unsigned hz):nominal(((uint64_t(hz)<<16)+4000)/8000),value(nominal){}
    bool accept(uint32_t raw){
        // HS USB Audio reports 16.16 frames per 125-us microframe.
        if(raw<nominal-nominal/50 || raw>nominal+nominal/50){++rejected;return false;}
        value=raw;
        ++reports;
        return true;
    }
    unsigned next(){
        phase+=value;
        unsigned n=phase>>16;
        phase&=65535;
        return n;
    }
};
}
