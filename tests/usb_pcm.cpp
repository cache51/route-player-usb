#include "../native/usb_pcm.hpp"
#include <cassert>
#include <cstdio>
#include <vector>
int main(){
    std::vector<uint8_t> data;
    unsigned word;
    while(scanf("%x",&word)==1)data.push_back(word);
    assert(data.size()==596 && uac::supported(data.data(),data.size()));
    for(size_t n=0;n<307;n++) assert(!uac::supported(data.data(),n));
    for(unsigned pos:{8,10,18,53,66,163,175,190,194,209}){
        data[pos]^=1;
        assert(!uac::supported(data.data(),data.size()));
        data[pos]^=1;
    }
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
    uint8_t src[]={0,128,255,127,0,0,255,255,2,0,1,128}, dst[24]={};
    uac::pack(dst,src,3,16);
    for(int i=0;i<6;i++)assert(uac::u32(dst+4*i)==uint32_t(uac::u16(src+2*i))<<16);
    for(int bits:{24,32}){
        uac::pack(dst,src,1,bits);
        assert(!memcmp(src,dst,8));
    }
}
