#define ROUTE_EQ_TEST
#include "../native/peq.hpp"
#include <cassert>
#include <cstdio>
#include <cstdlib>
#include <unistd.h>
#include <vector>

static void sendBytes(int fd,const void *data,size_t bytes){
    assert(send(fd,data,bytes,0)==ssize_t(bytes));
}

int main(int argc,char **argv){
    assert(argc==3);
    unsigned rate=std::atoi(argv[1]);
    auto input=fopen(argv[2],"rb");assert(input);
    auto readFrame=[&](int expected){
        peq::Header h;
        assert(fread(&h,sizeof(h),1,input)==1 && h.valid() && h.count==expected);
        size_t n=sizeof(peq::Filter)*std::max(0,h.count);
        std::vector<uint8_t> bytes(sizeof(h)+n);
        memcpy(bytes.data(),&h,sizeof(h));
        if(n)assert(fread(bytes.data()+sizeof(h),n,1,input)==1);
        return bytes;
    };
    auto off=readFrame(-1),cut=readFrame(1),warm=readFrame(10),many=readFrame(42),e3=readFrame(10);
    assert(fgetc(input)==EOF);fclose(input);
    for(unsigned bits:{16u,24u,32u})for(unsigned slot=bits/8;slot<=4;slot++){
        int s[2];assert(!socketpair(AF_UNIX,SOCK_STREAM,0,s));
        sendBytes(s[0],off.data(),off.size());
        {
        peq::Engine eq;
        assert(eq.start(s[1],rate));
        auto apply=[&]{
            for(int i=0;i<2000 && !eq.waiting();i++)usleep(1000);
            assert(eq.waiting());return eq.update();
        };
        uint8_t hz[4];assert(read(s[0],hz,4)==4);
        assert(unsigned(hz[0]<<24|hz[1]<<16|hz[2]<<8|hz[3])==rate);
        uac::Profile profile;
        profile.bits=8*slot;profile.slot=slot;
        const unsigned frames=rate/10,width=bits==16?2:4;
        std::vector<uint8_t> pcm(frames*2*width),dst(frames*2*slot),ref(dst.size());
        // Every bypass byte must equal an independent integer conversion.
        for(unsigned i=0;i<frames*2;i++){
            uint32_t raw=(i*2654435761u+32768u)&(0xffffffffu>>(32-bits));
            uint32_t a=raw<<(8*width-bits),b=raw<<(8*slot-bits);
            memcpy(pcm.data()+width*i,&a,width);memcpy(ref.data()+slot*i,&b,slot);
        }
        auto write=[&]{eq.write(dst.data(),pcm.data(),frames,bits,profile);};
        write();assert(dst==ref && !eq.processed);
        sendBytes(s[0],cut.data(),23);assert(eq.update());write();assert(dst==ref && !eq.processed);
        sendBytes(s[0],cut.data()+23,cut.size()-23);
        assert(apply());
        constexpr double pi=3.141592653589793;
        for(unsigned i=0;i<frames;i++){
            int sample=int(8000*std::sin(2*pi*1000*i/rate));
            uint32_t word=uint32_t(sample)<<(width*8-16);
            for(int ch=0;ch<2;ch++)memcpy(pcm.data()+(2*i+ch)*width,&word,width);
        }
        write();assert(eq.processed);
        double energy[2]{};
        for(unsigned i=frames/2;i<frames;i++)for(int ch=0;ch<2;ch++){
            uint32_t word=0;memcpy(&word,dst.data()+(2*i+ch)*slot,slot);
            double x=int32_t(word<<(32-8*slot))/2147483648.0;
            if(ch)assert(std::abs(x-8000*std::sin(2*pi*1000*i/rate)/32768)<.000031);
            energy[ch]+=x*x;
        }
        assert(std::abs(10*std::log10(energy[0]/energy[1])+6)<.005);
        for(auto *frame:{&warm,&e3,&many}){
            sendBytes(s[0],frame->data(),frame->size());assert(apply());write();
            assert(eq.clipped==0);
        }
        double left=0,right=0;
        for(unsigned i=frames/2;i<frames;i++){
            uint32_t l=0,r=0;
            memcpy(&l,dst.data()+2*i*slot,slot);memcpy(&r,dst.data()+(2*i+1)*slot,slot);
            left+=std::pow(double(int32_t(l<<(32-8*slot))),2);
            right+=std::pow(double(int32_t(r<<(32-8*slot))),2);
        }
        assert(std::abs(10*std::log10(left/right)+6)<.01);
        sendBytes(s[0],off.data(),off.size());assert(apply());write();
        uac::pack(ref.data(),pcm.data(),frames,bits,slot);
        assert(dst==ref && eq.processed); // The track remains ineligible even after bypass.
        auto bad=cut;double unstable=1;
        memcpy(bad.data()+bad.size()-sizeof(double),&unstable,sizeof(double));
        sendBytes(s[0],bad.data(),bad.size());assert(!apply());
        }
        close(s[0]);close(s[1]);
    }
}
