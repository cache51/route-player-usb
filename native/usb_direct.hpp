#pragma once
#include "usb_pcm.hpp"
#include <algorithm>
#include <array>
#include <limits>
#include <poll.h>
#include <sys/ioctl.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <linux/usbdevice_fs.h>

namespace uac {
constexpr int route=INT32_MAX-1;
constexpr unsigned packets=32,depth=10,fbDepth=4;
struct Request {
    alignas(usbdevfs_urb) uint8_t storage[sizeof(usbdevfs_urb)+packets*sizeof(usbdevfs_iso_packet_desc)]{};
    alignas(8) uint8_t bytes[packets*776]{};
    bool pending=false;
    size_t samples=0;
    uint64_t sequence=0;
    usbdevfs_urb* urb(){return reinterpret_cast<usbdevfs_urb*>(storage);}
    void prepare(bool feedback) {
        memset(storage,0,sizeof(storage));
        samples=0;
        auto *u=urb();
        u->type=USBDEVFS_URB_TYPE_ISO;
        u->endpoint=feedback?0x81:1;
        u->flags=USBDEVFS_URB_ISO_ASAP;
        u->buffer=bytes;
        u->number_of_packets=feedback?4:packets;
        u->usercontext=this;
        if(feedback){
            for(int i=0;i<4;i++)u->iso_frame_desc[i].length=4;
            u->buffer_length=16;
        }
    }
};
struct Device {
    int bus=-1,peer=-1;
    bool streaming=false;
    unsigned oldRate=0;
    std::unique_ptr<Request[]> requests{new Request[depth+fbDepth]};
    bool receive(void *p,size_t n){
        return recv(peer,p,n,MSG_WAITALL)==ssize_t(n);
    }
    // Android opens the DAC after the user's USB permission dialog. A local
    // socket hands the authorized FD to this app's own renderer only.
    int connectApp(){
        const char* token=getenv("ROUTE_PLAYER_PORT");
        if(!token || strlen(token)>90)return error("USB session unavailable.");
        sockaddr_un a{};
        a.sun_family=AF_UNIX;
        size_t len=strlen(token);
        memcpy(a.sun_path+1,token,len);
        peer=socket(AF_UNIX,SOCK_STREAM|SOCK_CLOEXEC,0);
        if(peer<0 || connect(peer,reinterpret_cast<sockaddr*>(&a),offsetof(sockaddr_un,sun_path)+1+len))
            return error("USB handoff unavailable.",errno);
        struct ucred cred{};
        socklen_t sz=sizeof(cred);
        if(getsockopt(peer,SOL_SOCKET,SO_PEERCRED,&cred,&sz) || cred.uid!=getuid())return error("USB owner changed.");
        timeval tv{6,0};
        setsockopt(peer,SOL_SOCKET,SO_RCVTIMEO,&tv,sizeof(tv));
        alignas(cmsghdr) char ancillary[CMSG_SPACE(sizeof(int))]{};
        uint8_t marker=0;
        iovec io{&marker,1}; msghdr msg{};
        msg.msg_iov=&io;msg.msg_iovlen=1;msg.msg_control=ancillary;msg.msg_controllen=sizeof(ancillary);
        if(recvmsg(peer,&msg,MSG_CMSG_CLOEXEC)!=1)return error("Cannot open USB audio interfaces.",errno);
        if(marker!=1)return error("USB permission or interface claim failed.",marker);
        auto *c=CMSG_FIRSTHDR(&msg);
        if(!c || c->cmsg_level!=SOL_SOCKET || c->cmsg_type!=SCM_RIGHTS || c->cmsg_len!=CMSG_LEN(sizeof(int)))
            return error("Missing USB handle.");
        memcpy(&bus,CMSG_DATA(c),sizeof(bus));
        uint8_t size[2];uint8_t desc[4096];
        if(!receive(size,2) || u16(size)>sizeof(desc) || !receive(desc,u16(size)) || !supported(desc,u16(size)))
            return error("USB descriptor mismatch. No audio sent.");
        int speed=ioctl(bus,USBDEVFS_GET_SPEED,0);
        if(speed>0 && speed<3)return error("USB high speed required.",speed);
        printf("UACTRACE profile=20b1:307c clock=41 selector=40 interface=1 alt=2 out=01 feedback=81 speed=%d\n",speed);
        return 0;
    }
    int ctrl(bool read,uint8_t req,uint8_t entity,uint8_t selector,void* buf,uint16_t length){
        usbdevfs_ctrltransfer ctl{};
        ctl.bRequestType=read?0xa1:0x21;
        ctl.bRequest=req;ctl.wValue=uint16_t(selector)<<8;
        ctl.wIndex=uint16_t(entity)<<8;
        ctl.wLength=length;ctl.data=buf;ctl.timeout=750;
        int n=ioctl(bus,USBDEVFS_CONTROL,&ctl);
        return n<0?-errno:n;
    }
    bool setAlternate(unsigned number){
        usbdevfs_setinterface alt{1,number};
        return ioctl(bus,USBDEVFS_SETINTERFACE,&alt)==0;
    }
    unsigned getClock(){
        uint32_t hz=0;
        return ctrl(true,1,41,1,&hz,4)==4?hz:0;
    }
    int configure(unsigned hz){
        if(connectApp())return 1;
        if(!setAlternate(0))return error("USB interface reset failed.",errno);
        uint8_t pin=0;
        int n=ctrl(true,1,40,1,&pin,1);
        if(n!=1 || pin!=1)return error("Cannot verify USB clock selector.",n);
        uint8_t ranges[2+12*64]{};
        n=ctrl(true,2,41,1,ranges,sizeof(ranges));
        if(n<2)return error("USB clock range unavailable.",n);
        if(u16(ranges)>64 || !u16(ranges) || size_t(n)<2+u16(ranges)*12)return error("Invalid clock range response.");
        for(unsigned i=0;i<u16(ranges);i++){
            auto *row=ranges+2+12*i;
            printf("UACRATE %u %u %u\n",u32(row),u32(row+4),u32(row+8));
        }
        if(!permits(ranges,n,hz))return error("DAC did not advertise this rate.",hz);
        oldRate=getClock();
        if(!oldRate)return error("USB clock read failed.");
        if(oldRate!=hz && (n=ctrl(false,1,41,1,&hz,4))!=4)return error("USB clock set failed.",n);
        uint8_t valid=0;
        for(int i=0;i<40 && !stopping;i++){
            if(getClock()==hz && ctrl(true,1,41,2,&valid,1)==1 && valid==1)break;
            usleep(10000);
        }
        if(!valid || getClock()!=hz)return error("DAC clock did not lock.",hz);
        if(!setAlternate(2))return error("Cannot select the PCM32 alternate.",errno);
        streaming=true;
        unsigned current=getClock();
        printf("UACCLOCK %u %u %u\n",oldRate,hz,current);
        if(current!=hz)return error("USB clock changed during setup.",current);
        return 0;
    }
    int submit(Request& r){
        auto *u=r.urb();
        if(ioctl(bus,USBDEVFS_SUBMITURB,u)<0)return -errno;
        r.pending=true;
        return 0;
    }
    int reap(Request*& result){
        usbdevfs_urb* done=nullptr;
        if(ioctl(bus,USBDEVFS_REAPURBNDELAY,&done)<0)return -errno;
        for(unsigned i=0;i<depth+fbDepth;i++){
            auto &r=requests[i];
            if(done==r.urb() && r.pending){ r.pending=false; result=&r; return 0; }
        }
        return -EPROTO;
    }
    ~Device(){
        if(bus>=0){
            for(unsigned i=0;i<depth+fbDepth;i++)if(requests[i].pending)
                ioctl(bus,USBDEVFS_DISCARDURB,requests[i].urb());
            if(streaming)setAlternate(0);
            Request *r=nullptr;
            while(reap(r)==0){}
            if(oldRate && getClock()!=oldRate)ctrl(false,1,41,1,&oldRate,4);
            close(bus);
        }
        if(peer>=0)close(peer);
    }
};
}

template<class Input>
static int playUsb(Input &s,uint64_t offset,int route){
    using namespace uac;
    constexpr bool network=std::is_same<Input,Stream>::value;
    Pipeline<Input> pipeline(s,offset,network?(s.rate*3+8191)/8192:6);
    auto *slot=pipeline.next();
    if(!slot || stopping)return error("No audio received.");
    Device usb;
    if(usb.configure(s.rate))return 1;
    PacketClock clock(s.rate);
    picosha2::hash256_one_by_one payload;
    size_t cursor=0;
    uint64_t queued=0,completed=0,sent=0,retired=0;
    int64_t last=millis(),lastFeedback=last,lastEvent=last;
    bool opened=false,held=false,finished=false;
    unsigned warmupRejected=0,stable=0;
    int64_t peakGap=0,nextProgress=last+30000;
    auto queue=[&](Request &r,bool prime){
        r.prepare(false);
        auto *urb=r.urb();
        r.sequence=queued++;
        for(unsigned i=0;i<packets;i++){
            unsigned frames=clock.next();
            if(!frames || frames*8>776)return error("Invalid USB packet length.");
            auto *dst=r.bytes+urb->buffer_length;
            unsigned used=0;
            if(!prime && !held){
                while(slot && used<frames){
                    size_t n=std::min<size_t>(frames-used,slot->frames-cursor);
                    pack(dst+used*8,slot->data+cursor*s.frameBytes(),n,s.bits);
                    used+=n;cursor+=n;r.samples+=n;sent+=n;
                    if(cursor==slot->frames){
                        pipeline.confirm();
                        cursor=0;
                        slot=pipeline.next();
                        if(!slot)finished=true;
                    }
                }
            }
            if(used<frames)memset(dst+used*8,0,(frames-used)*8);
            urb->iso_frame_desc[i].length=frames*8;
            urb->buffer_length+=frames*8;
        }
        int status=usb.submit(r);
        return status?error("USB audio submission failed.",status):0;
    };
    for(unsigned i=depth;i<depth+fbDepth;i++){
        auto &r=usb.requests[i]; r.prepare(true);
        int rc=usb.submit(r);
        if(rc)return error("USB feedback endpoint unavailable.",rc);
    }
    for(unsigned i=0;i<depth;i++)if(queue(usb.requests[i],true))return 1;
    while(!stopping && completed<queued){
        Request *r=nullptr;
        int rc=usb.reap(r);
        if(rc==-EAGAIN || rc==-EINTR){
            if(millis()-last>1200)return error("USB completion timeout.");
            pollfd p{usb.bus,POLLOUT,0};
            if(poll(&p,1,10)<0 && errno!=EINTR)return error("USB poll failed.",errno);
            continue;
        }
        if(rc || !r)return error("USB device lost.",rc);
        auto *urb=r->urb();
        bool fb=urb->endpoint==0x81;
        if(urb->status || urb->error_count){
            printf("UACFAULT endpoint=%u status=%d errors=%d\n",urb->endpoint,urb->status,urb->error_count);
            return error("USB isochronous transfer failed.",urb->status);
        }
        for(int i=0;i<urb->number_of_packets;i++){
            auto &d=urb->iso_frame_desc[i];
            if(d.status || (!fb && d.actual_length!=d.length)){
                printf("UACFAULT endpoint=%u packet=%d requested=%u actual=%u status=%d\n",
                       urb->endpoint,i,d.length,d.actual_length,int(d.status));
                return error("Short or failed USB packet.",int(d.status));
            }
            if(fb && d.actual_length==4){
                uint32_t word=u32(r->bytes+i*4);
                if(clock.accept(word)){lastFeedback=millis();++stable;}
                else {
                    stable=0;
                    if(!opened)++warmupRejected;
                    if(clock.rejected<=3 || opened)printf("UACFEEDBACK %s rejected=%u\n",opened?"stream":"warmup",word);
                }
            }
        }
        if(fb){
            r->prepare(true);
            if((rc=usb.submit(*r)))return error("USB feedback resubmit failed.",rc);
            continue;
        }
        int64_t now=millis();
        peakGap=std::max(peakGap,now-last);
        if(now-last>int64_t(depth*packets/8))return error("USB scheduling gap exceeded queue depth.",int(now-last));
        last=now;
        if(!opened && now-lastEvent>1000)return error("USB clock not stable.");
        if(now-lastFeedback>350)return error("No valid asynchronous USB feedback.");
        if(r->sequence!=completed++)return error("Out-of-order USB completion.");
        if(r->samples){
            payload.process(r->bytes,r->bytes+r->samples*8);
            retired+=r->samples;
        }
        if(!opened && stable>=4){
            opened=true;
            printf("USB 1 %u 32 %d %d %d\n",s.rate,route,getpid(),getuid());
        }
        if(network && opened && held!=bool(paused)){
            held=paused;
            printf("%s %llu\n",held?"HOLD":"RESUMED",(unsigned long long)retired);
        }
        if(opened && now>=nextProgress){
            printf("UACPROGRESS %llu %u %u %lld\n",(unsigned long long)retired,clock.reports,clock.rejected-warmupRejected,(long long)peakGap);
            nextProgress=now+30000;
        }
        if(opened && now-lastEvent>=180){
            printf("TIME %llu %llu\n",(unsigned long long)(offset+retired),(unsigned long long)retired);
            lastEvent=now;
        }
        if(!finished && queue(*r,!opened))return 1;
    }
    if(stopping)return 1;
    if(!opened || !finished || !retired || retired!=sent || !pipeline.complete())
        return error("Incomplete USB delivery.");
    unsigned actual=usb.getClock();
    if(actual!=s.rate)return error("DAC rate changed.",actual);
    printf("UACTIMING maxGapMs=%lld depthMs=%u ignoredBeforeAudio=%u rejectedDuringAudio=%u\n",
        (long long)peakGap,depth*packets/8,warmupRejected,clock.rejected-warmupRejected);
    payload.finish();
    printf("USBPROOF %u %llu %llu %u %u %s\n",actual,(unsigned long long)retired,
        (unsigned long long)completed*packets,clock.reports,clock.rejected,
        picosha2::get_hash_hex_string(payload).c_str());
    pipeline.report(sent,uint32_t(retired),0);
    return 0;
}
