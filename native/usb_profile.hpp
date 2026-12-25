#pragma once
#include <cstddef>
#include <cstdint>

namespace uac {
inline unsigned u16(const uint8_t *p){return unsigned(p[0]) | (unsigned(p[1])<<8);}
inline unsigned u24(const uint8_t *p){return u16(p) | (unsigned(p[2])<<16);}
inline uint32_t u32(const uint8_t *p){return u16(p) | (uint32_t(u16(p+2))<<16);}

// An alternate setting is indivisible. In particular a RAW/DSD alternate
// must never borrow a PCM format or feedback endpoint from a neighbour.
struct Profile {
    unsigned vendor=0,product=0,config=0,version=0,control=0,stream=0,alt=0;
    unsigned slot=0,bits=0,out=0,maxPacket=0,sync=0,feedback=0,fbBytes=0;
    unsigned base=0,ticks=0,clock=0,selector=0,controls=0;
    bool rateControl=false;
    unsigned pins=0;
    uint8_t sources[256]{},flags[256]{};
    bool selectPin(unsigned pin){
        if(!pin || pin>pins || !(flags[sources[pin]]&1))return false;
        clock=sources[pin];controls=flags[clock];
        return true;
    }
};
enum class Match { invalid, unsupported, precision, rate, ok };

inline bool linkControl(Profile &p,const uint8_t *begin,const uint8_t *end,unsigned terminal){
    // Use the Audio Function's IAD when present. With no association,
    // require an unambiguous streaming terminal in an AudioControl interface.
    int first=-1,last=-1;
    for(auto d=begin;d<end;d+=*d){
        if(d[1]==11 && *d>=8 && d[2]<=p.stream && p.stream<unsigned(d[2]+d[3])){
            if(d[4]!=1 || first>=0)return false;
            first=d[2];last=first+d[3];
        }
    }
    int ac=-1,owner=-1;
    unsigned source=0;
    bool linked=false;
    for(auto d=begin;d<end;d+=*d){
        if(d[1]==4){
            ac=d[3]==0 && d[5]==1 && d[6]==1 && d[7]==(p.version==2?32:0) &&
                (first<0 || (d[2]>=first && d[2]<last))?d[2]:-1;
            linked=p.version==2;
        }
        if(ac<0 || d[1]!=36 || *d<4)continue;
        if(p.version==1 && d[2]==1 && *d>=8 && 8+d[7]<=*d){
            for(unsigned j=0;j<d[7];j++)if(d[8+j]==p.stream)linked=true;
        }
        if(!linked || d[2]!=2 || d[3]!=terminal || *d<(p.version==2?17:12) ||
           u16(d+4)!=0x0101 || d[p.version==2?8:7]!=2)continue;
        if(owner>=0)return false;
        owner=ac;source=d[7];
    }
    if(owner<0 || unsigned(owner)==p.stream)return false;
    p.control=owner;
    if(p.version==1)return true;
    if(!source)return false;
    bool active=false;
    for(auto d=begin;d<end;d+=*d){
        if(d[1]==4)active=d[2]==owner && !d[3] && d[5]==1 && d[6]==1 && d[7]==32;
        if(!active || d[1]!=36 || *d<8 || !d[3])continue;
        if(d[2]==10)p.flags[d[3]]=d[5];
        if(d[2]==11 && d[3]==source && d[4] && 7+d[4]<=*d){
            p.selector=source;p.pins=d[4];
            for(unsigned j=1;j<=p.pins;j++)p.sources[j]=d[4+j];
        }
    }
    if(p.selector){
        if(p.pins==1)return p.selectPin(1);
        for(unsigned j=1;j<=p.pins;j++)if(p.flags[p.sources[j]]&1)return true;
        return false;
    }
    p.clock=source;p.controls=p.flags[source];
    return (p.controls&1)!=0;
}

inline Match alternate(Profile &p,const uint8_t *it,const uint8_t *limit,
                       const uint8_t *begin,const uint8_t *end,unsigned hz,unsigned bits){
    p.stream=it[2];p.alt=it[3];p.version=it[7]==32?2:1;
    unsigned terminal=0,synchAddress=0,eps=0;
    bool feedbackUsage=false,rateOK=true,fixed=false,atOut=false;
    for(auto d=it+*it;d<limit;d+=*d){
        const unsigned len=*d;
        if(d[1]==36 && len>=3 && d[2]==1){
            if(terminal)return Match::unsupported;
            if(p.version==2){
                if(len<16 || !d[3] || d[5]!=1 || u32(d+6)!=1 || d[10]!=2)return Match::unsupported;
            }else if(len<7 || !d[3] || u16(d+5)!=1)return Match::unsupported;
            terminal=d[3];
        }else if(d[1]==36 && len>=3 && d[2]==2){
            if(p.slot || len<6 || d[3]!=1 || !d[4])return Match::unsupported;
            if(p.version==2){p.slot=d[4];p.bits=d[5];}
            else {
                if(len<8 || d[4]!=2)return Match::unsupported;
                p.slot=d[5];p.bits=d[6];
                unsigned count=d[7];
                if(len<8+3*(count?count:2))return Match::unsupported;
                fixed=count==1 || (!count && u24(d+8)==u24(d+11));
                rateOK=!count && u24(d+8)<=hz && hz<=u24(d+11);
                for(unsigned j=0;j<count;j++)if(u24(d+8+3*j)==hz)rateOK=true;
            }
        }else if(d[1]==5){
            if(len<7 || (d[3]&3)!=1 || !(d[2]&15) || (d[2]&0x70))return Match::unsupported;
            ++eps;
            atOut=!(d[2]&128);
            if(atOut){
                if(p.out || (d[3]&0x30) || !d[6] || d[6]>4 || (p.base==1000 && d[6]!=1))return Match::unsupported;
                p.out=d[2];p.sync=(d[3]>>2)&3;p.maxPacket=u16(d+4);
                p.ticks=p.base>>(d[6]-1);
                if(len>=9)synchAddress=d[8];
            }else{
                if(p.feedback || !d[6] || d[6]>16)return Match::unsupported;
                p.feedback=d[2];p.fbBytes=u16(d+4);feedbackUsage=(d[3]&0x30)==16;
            }
        }else if(atOut && p.version==1 && d[1]==37 && len>=7 && d[2]==1){
            p.rateControl=d[3]&1;
        }
    }
    if(!terminal || !p.out || !p.sync || eps!=it[4] || p.slot<2 || p.slot>4 ||
       p.bits<16 || p.bits>8*p.slot || !p.maxPacket || p.maxPacket>(p.base==1000?1023:1024))
        return Match::unsupported;
    if(p.sync==1){
        if(!p.feedback || (p.fbBytes!=3 && p.fbBytes!=4) ||
           (synchAddress && synchAddress!=p.feedback) ||
           (!feedbackUsage && !(p.version==1 && synchAddress==p.feedback)))return Match::unsupported;
    }else if(p.feedback)return Match::unsupported;
    if(p.version==1 && !fixed && !p.rateControl)return Match::unsupported;
    if(!linkControl(p,begin,end,terminal))return Match::unsupported;
    if(bits>p.bits)return Match::precision;
    if(!rateOK || (hz+p.ticks-1)/p.ticks*2*p.slot>p.maxPacket)return Match::rate;
    return Match::ok;
}

inline Match choose(Profile &best,const uint8_t *raw,size_t size,unsigned config,unsigned speed,
                    unsigned hz,unsigned bits){
    if(size<27 || raw[0]!=18 || raw[1]!=1 || !config || (speed!=2 && speed!=3) ||
       !hz || hz>768000 || (bits!=16 && bits!=24 && bits!=32))return Match::invalid;
    const auto stop=raw+size;
    for(auto cfg=raw+18;cfg<stop;){
        if(stop-cfg<9 || *cfg!=9 || cfg[1]!=2 || u16(cfg+2)<9 || u16(cfg+2)>size_t(stop-cfg))
            return Match::invalid;
        const auto end=cfg+u16(cfg+2);
        if(cfg[5]!=config){cfg=end;continue;}
        const auto begin=cfg+9;
        bool idle[256]{};
        for(auto d=begin;d<end;d+=*d){
            if(end-d<2 || *d<2 || *d>end-d || d[1]==2)return Match::invalid;
            if(d[1]!=4)continue;
            if(*d<9)return Match::invalid;
            if(!d[3] && !d[4] && d[5]==1 && d[6]==2)idle[d[2]]=true;
        }
        Match result=Match::unsupported;
        for(auto it=begin;it<end;){
            auto next=it+*it;
            while(next<end && next[1]!=4)next+=*next;
            if(it[1]==4 && it[3] && idle[it[2]] && it[5]==1 && it[6]==2 && (it[7]==0 || it[7]==32)){
                Profile p;
                p.vendor=u16(raw+8);p.product=u16(raw+10);p.config=config;p.base=speed==2?1000:8000;
                Match m=alternate(p,it,next,begin,end,hz,bits);
                if(m==Match::ok && (result!=Match::ok || p.bits>best.bits ||
                   (p.bits==best.bits && p.slot>best.slot)))best=p;
                if(m>result)result=m;
            }
            it=next;
        }
        return result;
    }
    return Match::invalid;
}
}
