#pragma once
#include "usb_pcm.hpp"
#include <algorithm>
#include <atomic>
#include <cmath>
#include <cerrno>
#include <memory>
#include <new>
#include <pthread.h>
#include <sys/socket.h>
#include <unistd.h>

// REQ2 little endian. A bank belongs to exactly one of the socket reader,
// pending handoff, active renderer or fading renderer. Only the reader allocates
// after startup. Partial control messages never reach the PCM loop.
namespace peq {
struct Filter {
    uint64_t mask;
    double b0,b1,b2,a1,a2;
    bool valid() const {
        return mask>=1 && mask<=3 && std::abs(b0)<128 && std::abs(b1)<128 && std::abs(b2)<128 &&
                std::abs(a2)<1 && std::abs(a1)<1+a2;
    }
};
struct Header {
    uint32_t magic;
    int32_t count;
    double scale;
    bool valid() const {
        // A byte budget for corrupt frames, independent of any editor band count.
        return magic==0x32514552 && (count==-1 ? scale==1 :
            count>=0 && size_t(count)<=(16u<<20)/sizeof(Filter) && scale>0 && scale<=1);
    }
};
static_assert(sizeof(Header)==16 && sizeof(Filter)==48);

class Engine {
    struct Bank {
        struct State {double z1=0,z2=0;};
        Header cfg{0x32514552,-1,1};
        std::unique_ptr<Filter[]> coeff;
        std::unique_ptr<State[]> memory;
        std::atomic<bool> used{false};
        bool enabled() const {return cfg.count>=0;}
        double process(double x,unsigned ear){
            if(!enabled())return x;
            x*=cfg.scale;
            for(int32_t j=0;j<cfg.count;++j){
                const Filter &f=coeff[j];
                if(!(f.mask & (1u<<ear)))continue;
                State &z=memory[j*2+ear];
                double y=f.b0*x+z.z1;
                z.z1=f.b1*x-f.a1*y+z.z2;
                z.z2=f.b2*x-f.a2*y;
                x=y;
            }
            return x;
        }
    } banks[4];
    Bank *current=&banks[0], *previous=nullptr;
    std::atomic<Bank*> pending{nullptr};
    std::atomic<bool> failed{false}, stopping{false};
    pthread_t thread{};
    bool started=false;
    unsigned fade=0,remaining=0;
    int peer=-1;

    bool receive(void *dst,size_t n,bool live){
        auto *out=static_cast<uint8_t*>(dst);
        while(n && !stopping.load()){
            ssize_t got=recv(peer,out,n,0);
            if(got<0 && (errno==EINTR || (live && (errno==EAGAIN || errno==EWOULDBLOCK))))continue;
            if(got<=0)return false;
            out+=got;n-=size_t(got);
        }
        return !n;
    }
    bool load(Bank &b,const Header &h,bool live){
        if(!h.valid())return false;
        b.cfg=h;
        if(h.count<=0)return true;
        size_t n=size_t(h.count);
        b.coeff.reset(new(std::nothrow) Filter[n]);
        b.memory.reset(new(std::nothrow) Bank::State[n*2]());
        if(!b.coeff || !b.memory || !receive(b.coeff.get(),n*sizeof(Filter),live))return false;
        for(size_t i=0;i<n;i++)if(!b.coeff[i].valid())return false;
        return true;
    }
    void listen(){
        Header h;
        while(receive(&h,sizeof(h),true)){
            Bank *b=nullptr;
            // At most three banks are outstanding. Retry if the renderer
            // switched banks while this scan was in progress.
            while(!b && !stopping.load()){
                for(auto &candidate:banks)if(!candidate.used.exchange(true)){b=&candidate;break;}
                if(!b)usleep(100);
            }
            if(!b || !load(*b,h,true))break;
            Bank *superseded=pending.exchange(b);
            if(superseded)superseded->used.store(false);
        }
        failed.store(true);
    }
public:
    bool processed=false;
    uint64_t clipped=0;
    ~Engine(){
        if(started){
            stopping.store(true);
            shutdown(peer,SHUT_RD);
            pthread_join(thread,nullptr);
        }
    }
    bool start(int fd,unsigned rate){
        peer=fd;fade=rate/100;
        uint8_t hz[]={uint8_t(rate>>24),uint8_t(rate>>16),uint8_t(rate>>8),uint8_t(rate)};
        Header h;
        if(send(peer,hz,sizeof(hz),MSG_NOSIGNAL)!=sizeof(hz) ||
           !receive(&h,sizeof(h),false) || !load(*current,h,false))return false;
        current->used.store(true);
        started=pthread_create(&thread,nullptr,[](void *self)->void*{
            static_cast<Engine*>(self)->listen();return nullptr;
        },this)==0;
        return started;
    }
    bool update(){
        if(failed.load())return false;
        if(!started || !pending.load())return true;
        Bank *next=pending.exchange(nullptr);
        if(!next)return true;
        if(previous)previous->used.store(false);
        previous=current;current=next;
        // Fade toward processed sound only. A bypass frame switches straight
        // back to the original integer packer on the next unqueued buffer.
        remaining=current->enabled()?fade:0;
        if(!remaining){previous->used.store(false);previous=nullptr;}
        return true;
    }
#ifdef ROUTE_EQ_TEST
    bool waiting() const {return pending.load()!=nullptr || failed.load();}
#endif

    void write(uint8_t* dst,const uint8_t* src,size_t frames,unsigned bits,const uac::Profile &profile){
        const unsigned width=bits==16?2:4;
        const unsigned slot=profile.slot;
        if(!current->enabled() && !remaining){
            // The original packed-integer path. No gain, float conversion or dither.
            uac::pack(dst,src,frames,bits,slot);
            return;
        }
        processed=true;
        const double full=double(uint64_t(1)<<(profile.bits-1));
        for(size_t i=0;i<frames;++i){
            if(!remaining && !current->enabled()){
                uac::pack(dst,src,frames-i,bits,slot);
                return;
            }
            for(unsigned ear=0;ear<2;ear++,src+=width,dst+=slot){
                double x=width==2?int16_t(uac::u16(src))/32768.0:int32_t(uac::u32(src))/2147483648.0;
                double y=current->process(x,ear);
                if(remaining)y+=(previous->process(x,ear)-y)*double(remaining)/fade;
                if(!std::isfinite(y)){y=0;++clipped;}
                double scaled=std::round(y*full);
                if(scaled>=full || scaled< -full)++clipped;
                auto value=static_cast<int32_t>(std::clamp(scaled,-full,full-1));
                uint32_t packed=uint32_t(value)<<(slot*8-profile.bits);
                memcpy(dst,&packed,slot);
            }
            if(remaining && !--remaining){previous->used.store(false);previous=nullptr;}
        }
    }
};
}
