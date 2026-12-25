#include "../native/usb_pcm.hpp"
#include <cassert>
#include <cstdio>
#include <vector>
using Bytes=std::vector<uint8_t>;
using uac::Match;
static uac::Profile p;
static Match parse(const Bytes &v,unsigned hz=44100,unsigned bits=16,unsigned speed=3,unsigned cfg=1){
    return choose(p,v.data(),v.size(),cfg,speed,hz,bits);
}
static Bytes load(const char *name){
    FILE *f=fopen(name,"r");
    assert(f);
    Bytes data;
    unsigned word;
    while(fscanf(f,"%x",&word)==1)data.push_back(word);
    fclose(f);
    return data;
}
static void hardware(){
    auto sigma=load("tests/fixtures/dac-20b1-307c.hex");
    auto gr=load("tests/fixtures/dac-gr2.hex");
    auto m18=load("tests/fixtures/dac-m18i.hex");
    for(auto *v:{&sigma,&gr,&m18}){
        size_t end=18+uac::u16(v->data()+20);
        for(size_t i=0;i<end;i++)assert(choose(p,v->data(),i,1,3,44100,16)!=Match::ok);
        for(unsigned hz:{44100,48000,88200,96000,176400,192000,352800,384000}){
            for(unsigned bits:{16,24,32}){
                assert(parse(*v,hz,bits)==Match::ok);
                assert(p.vendor==0x20b1 && p.version==2 && p.control==0 && p.stream==1);
                assert(p.clock==41 && p.selector==40 && p.out==1 && p.feedback==129);
                assert(p.slot==4 && p.bits==32 && p.ticks==8000 && p.sync==1);
                assert(p.alt==(v==&sigma?2:1));
                assert(p.maxPacket==(v==&gr?784:v==&m18?392:776));
                assert(p.product==(v==&gr?0x3008:0x307c));
            }
        }
        assert(parse(*v,44100,16,3,9)==Match::invalid);
    }
    assert(parse(m18,768000)==Match::rate);
    // Reject raw DSD even when it has the largest packet and bit depth.
    gr[140]=0;gr[143]=128;
    assert(parse(gr,96000,24)==Match::ok && p.alt==2 && p.slot==3);
    assert(parse(gr,96000,32)==Match::precision);
    gr[193]=0;
    assert(parse(gr)==Match::ok && p.alt==3 && p.slot==2);
    gr[246]=0;
    assert(parse(gr)==Match::unsupported);
    // Composite device, non-XMOS ID, direct source, other interfaces and endpoints.
    gr=load("tests/fixtures/dac-gr2.hex");
    gr[8]=9;gr[10]=7;gr[29]=4;gr[37]=4;gr[118]=5;gr[127]=5;
    gr[76]=41;gr[158]=3;gr[162]=3;gr[173]=0x85;
    assert(parse(gr)==Match::ok && p.control==4 && p.stream==5 && p.clock==41 && p.selector==0);
    assert(p.out==3 && p.feedback==0x85 && p.ticks==2000);
    gr[173]=5;
    assert(parse(gr)==Match::unsupported);
    gr[173]=0x85;gr[76]=72;
    assert(parse(gr)==Match::unsupported);
    for(size_t i=0;i<gr.size();++i){
        auto temp=gr;temp[i]=0;parse(temp);
        temp[i]=255;parse(temp);
    }
}
static void uac1(){
    Bytes v={
        18,1,0,2,0,0,0,64,1,2,3,4,0,0,0,0,0,1,
        9,2,0,0,2,1,0,128,20,
        9,4,2,0,0,1,1,0,0, 9,36,1,0,1,21,0,1,3,
        12,36,2,7,1,1,0,2,3,0,0,0,
        9,4,3,0,0,1,2,0,0, 9,4,3,1,1,1,2,0,0,
        7,36,1,7,1,1,0,
        14,36,2,1,2,2,16,2,68,172,0,128,187,0,
        9,5,3,9,200,0,1,0,0, 7,37,1,1,0,0,0
    };
    v[20]=v.size()-18;
    assert(parse(v,44100,16,2)==Match::ok && p.sync==2 && !p.feedback && p.rateControl && p.ticks==1000);
    assert(parse(v,48000,24,2)==Match::precision);
    assert(parse(v,88200,16,2)==Match::rate);
    v[89]=0; // Continuous frequency range
    assert(parse(v,46000,16,2)==Match::ok);
    v[99]=13;
    assert(parse(v,48000,16,2)==Match::ok && p.sync==3);
    v[99]=5;v[104]=132;v[70]=2;
    assert(parse(v,44100,16,2)!=Match::ok);
    v.insert(v.end(),{9,5,132,1,3,0,1,4,0});v[20]=v.size()-18;
    assert(parse(v,44100,16,2)==Match::ok && p.feedback==132 && p.fbBytes==3);
    v[108]=0;
    assert(parse(v,44100,16,2)==Match::unsupported);
    v[90]=128;v[91]=187;
    assert(parse(v,44100,16,2)==Match::rate);
    assert(parse(v,48000,16,2)==Match::ok && !p.rateControl);
}
int main(){
    hardware();
    uac1();
    uint8_t ranges[]={2,0,68,172,0,0,68,172,0,0,0,0,0,0,
                           128,187,0,0,0,238,2,0,128,187,0,0};
    assert(uac::permits(ranges,sizeof(ranges),44100));
    assert(uac::permits(ranges,sizeof(ranges),96000));
    assert(!uac::permits(ranges,sizeof(ranges),88200));
    assert(!uac::permits(ranges,sizeof(ranges)-1,44100));
    for(unsigned hz:{44100,48000,88200,96000,176400,192000}){
        uac::PacketClock clock(hz);
        assert(!clock.accept(0) && !clock.accept(0xffffffff));
        assert(clock.accept(((uint64_t(hz)<<16)+4000)/8000));
        int total=0;
        for(int i=0;i<8000;i++)total+=clock.next();
        assert(total>=int(hz)-1 && total<=int(hz)+1);
    }
    for(unsigned ticks:{1000,2000,4000,8000}){
        uac::PacketClock nominal(44100,ticks,8000);
        unsigned frames=0;
        for(unsigned i=0;i<ticks;i++)frames+=nominal.next();
        assert(frames==44100);
        assert(nominal.accept(6u<<16)==false);
        uac::PacketClock hs(48000,ticks,8000);
        assert(hs.accept(6u<<16) && hs.next()==48000/ticks);
    }
    uac::PacketClock fs(48000,1000,1000);
    assert(fs.accept(48u<<14,3) && fs.next()==48);
    uint8_t src[]={0,128,255,127,0,0,255,255,2,0,1,128}, dst[24]={};
    uac::pack(dst,src,3,16);
    for(int i=0;i<6;i++)assert(uac::u32(dst+4*i)==uint32_t(uac::u16(src+2*i))<<16);
    uac::pack(dst,src,3,16,3);
    for(int i=0;i<6;i++)assert(uac::u24(dst+3*i)==uac::u16(src+2*i)<<8);
    uac::pack(dst,src,3,16,2);
    assert(!memcmp(dst,src,12));
    uac::pack(dst,src,1,24,3);
    assert(!memcmp(dst,src+1,3) && !memcmp(dst+3,src+5,3));
    for(int bits:{24,32}){
        uac::pack(dst,src,1,bits);
        assert(!memcmp(src,dst,8));
    }
}
