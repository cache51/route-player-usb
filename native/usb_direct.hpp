#pragma once
#include "usb_pcm.hpp"
#include "peq.hpp"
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
// Each OUT request covers 4 ms. Keep network music queued in the USB
// controller while Android briefly suspends the app during task switches.
constexpr unsigned packets=32,baseDepth=10,depth=64,fbDepth=4;
struct Request {
    alignas(usbdevfs_urb) uint8_t storage[sizeof(usbdevfs_urb)+packets*sizeof(usbdevfs_iso_packet_desc)]{};
    alignas(8) uint8_t bytes[packets*1024]{};
    bool pending=false;
    size_t samples=0;
    uint64_t sequence=0;
    usbdevfs_urb* urb(){return reinterpret_cast<usbdevfs_urb*>(storage);}
    void prepare(const Profile &p,bool feedback) {
        memset(storage,0,sizeof(storage));
        samples=0;
        auto *u=urb();
        u->type=USBDEVFS_URB_TYPE_ISO;
        u->endpoint=feedback?p.feedback:p.out;
        u->flags=USBDEVFS_URB_ISO_ASAP;
        u->buffer=bytes;
        u->number_of_packets=feedback?4:p.ticks/250;
        u->usercontext=this;
        if(feedback){
            for(int i=0;i<4;i++)u->iso_frame_desc[i].length=p.fbBytes;
            u->buffer_length=4*p.fbBytes;
        }
    }
};
struct Device {
    int bus=-1,peer=-1;
    bool streaming=false;
    Profile p;
    unsigned oldRate=0,fixedRate=0,selected=0;
    bool changed=false;
    std::unique_ptr<Request[]> requests{new Request[depth+fbDepth]};
    bool receive(void *p,size_t n){
        return recv(peer,p,n,MSG_WAITALL)==ssize_t(n);
    }
    // Android opens the DAC after the user's USB permission dialog. A local
    // socket hands the authorized FD to this app's own renderer only.
    int connectApp(unsigned hz,unsigned bits){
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
        uint8_t size[2];
        if(!receive(size,2) || u16(size)<27)return error("Missing USB descriptors.");
        std::unique_ptr<uint8_t[]> desc(new uint8_t[u16(size)]);
        if(!receive(desc.get(),u16(size)))return error("Incomplete USB descriptors.");
        int speed=ioctl(bus,USBDEVFS_GET_SPEED,0);
        if(speed!=2 && speed!=3)return error("Cannot use this USB bus speed.",speed);
        uint8_t config=0;
        if(transfer(0x80,8,0,0,&config,1)!=1 || !config)
            return error("Cannot determine active USB configuration.");
        switch(choose(p,desc.get(),u16(size),config,speed,hz,bits)){
            case Match::invalid:return error("Invalid or incomplete USB audio descriptors.");
            case Match::unsupported:return error("No compatible stereo PCM output. Check USB audio mode and feedback support.");
            case Match::precision:return error("DAC cannot preserve the source bit depth.",bits);
            case Match::rate:return error("DAC did not advertise capacity for this rate.",hz);
            case Match::ok:break;
        }
        // Android claims exactly the selected pair, after parsing the active configuration.
        uint8_t claim[]={config,uint8_t(p.control),uint8_t(p.stream),uint8_t(p.alt)},result=0;
        if(send(peer,claim,sizeof(claim),MSG_NOSIGNAL)!=sizeof(claim) || !receive(&result,1) || result!=1)
            return error("Cannot claim DAC audio interfaces. Close other USB apps.",result);
        return 0;
    }
    int transfer(uint8_t type,uint8_t req,uint16_t value,uint16_t index,void* buf,uint16_t length){
        usbdevfs_ctrltransfer ctl{};
        ctl.bRequestType=type;ctl.bRequest=req;ctl.wValue=value;ctl.wIndex=index;
        ctl.wLength=length;ctl.data=buf;ctl.timeout=750;
        int n=ioctl(bus,USBDEVFS_CONTROL,&ctl);
        return n<0?-errno:n;
    }
    int ctrl(bool read,uint8_t req,unsigned entity,unsigned selector,void* buf,uint16_t length){
        return transfer(read?0xa1:0x21,req,selector<<8,(entity<<8)|p.control,buf,length);
    }
    bool setAlternate(unsigned number){
        usbdevfs_setinterface alt{p.stream,number};
        return ioctl(bus,USBDEVFS_SETINTERFACE,&alt)==0;
    }
    unsigned getClock(){
        uint32_t hz=0;
        if(p.version==1){
            if(!p.rateControl)return fixedRate;
            return transfer(0xa2,0x81,0x100,p.out,&hz,3)==3?hz:0;
        }
        return ctrl(true,1,p.clock,1,&hz,4)==4?hz:0;
    }
    bool setClock(uint32_t hz){
        if(p.version==1)return p.rateControl && transfer(0x22,1,0x100,p.out,&hz,3)==3;
        return (p.controls&3)==3 && ctrl(false,1,p.clock,1,&hz,4)==4;
    }
    bool validClock(){
        if(p.version==1 || !(p.controls&4))return true;
        uint8_t valid=0;
        return ctrl(true,1,p.clock,2,&valid,1)==1 && valid==1;
    }
    bool selectorOK(bool initial){
        if(!p.selector)return true;
        uint8_t pin=0;
        if(ctrl(true,1,p.selector,1,&pin,1)!=1){
            // A single physical input has no alternative routing.
            if(p.pins!=1)return false;
            pin=1;
        }
        if(initial)selected=pin;
        return pin==selected && p.selectPin(pin);
    }
    int configure(unsigned hz,unsigned bits){
        if(connectApp(hz,bits))return 1;
        if(!setAlternate(0))return error("USB interface reset failed.",errno);
        if(!selectorOK(true))return error("Unsupported or unreadable USB clock selection.");
        printf("UACTRACE profile=%04x:%04x clock=%u selector=%u interface=%u alt=%u out=%02x feedback=%02x speed=%u "
               "uac=%u config=%u control=%u bits=%u slot=%u maxPacket=%u ticks=%u sync=%u rateMode=%s\n",
               p.vendor,p.product,p.clock,p.selector,p.stream,p.alt,p.out,p.feedback,p.base==1000?2u:3u,
               p.version,p.config,p.control,p.bits,p.slot,p.maxPacket,p.ticks,p.sync,
               p.version==2?"clock":p.rateControl?"endpoint":"fixed");
        if(p.version==2){
            uint8_t ranges[2+12*128]{};
            // Some DACs require exactly the size reported by a two-byte RANGE probe.
            // Others only implement the full request. Keep both paths bounded.
            int n=ctrl(true,2,p.clock,1,ranges,2);
            unsigned count=n==2?u16(ranges):0;
            if(count>128)return error("Too many USB clock ranges.");
            n=ctrl(true,2,p.clock,1,ranges,count?2+12*count:2+12*64);
            if(n<2 && (p.controls&3)==3)return error("USB clock range unavailable.",n);
            if(n>=2){
                if(!u16(ranges) || size_t(n)<2+u16(ranges)*12)return error("Invalid clock range response.");
                for(unsigned i=0;i<u16(ranges);i++){
                    auto *row=ranges+2+12*i;
                    printf("UACRATE %u %u %u\n",u32(row),u32(row+4),u32(row+8));
                }
                if(!permits(ranges,n,hz))return error("DAC did not advertise this rate.",hz);
            }
        }else{
            // UAC1 sampling frequency is addressed to the active data endpoint.
            if(!setAlternate(p.alt))return error("Cannot select USB Audio 1 PCM alternate.",errno);
            streaming=true;
            if(!p.rateControl)fixedRate=hz;
        }
        oldRate=getClock();
        if(oldRate!=hz){
            if(p.version==2 && !oldRate)return error("USB clock read failed.");
            if(p.version==2 && (p.controls&3)!=3)return error("DAC did not advertise a writable clock at this rate.",hz);
            if(!setClock(hz))return error("USB sample rate set failed.",hz);
            changed=true;
        }
        for(int i=0;i<40 && !stopping;i++){
            if(getClock()==hz && validClock())break;
            usleep(10000);
        }
        if(!streaming && !setAlternate(p.alt))return error("Cannot select USB PCM alternate.",errno);
        streaming=true;
        unsigned current=getClock();
        printf("UACCLOCK %u %u %u\n",oldRate,hz,current);
        if(current!=hz || !validClock() || !selectorOK(false))return error("DAC clock did not lock.",hz);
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
            if(changed && oldRate && p.version==1)setClock(oldRate);
            if(streaming)setAlternate(0);
            Request *r=nullptr;
            while(reap(r)==0){}
            if(changed && oldRate && p.version==2)setClock(oldRate);
            close(bus);
        }
        if(peer>=0)close(peer);
    }
};
}

template<class Input,class UsbDevice=uac::Device>
static int playUsb(Input &s,uint64_t offset,int route){
    using namespace uac;
    constexpr bool network=std::is_same<Input,Stream>::value;
    Pipeline<Input> pipeline(s,offset,network?(s.rate*3+8191)/8192:6);
    auto *slot=pipeline.next();
    if(!slot || stopping)return error("No audio received.");
    UsbDevice usb;
    if(usb.configure(s.rate,s.bits))return 1;
    peq::Engine eq;
    if constexpr(std::is_same_v<UsbDevice,uac::Device>){
        if(getenv("ROUTE_PLAYER_EQ") && !eq.start(usb.peer,s.rate))
            return error("USB EQ settings unavailable.");
    }
    const auto &profile=usb.p;
    const unsigned bytes=2*profile.slot,perRequest=profile.ticks/250;
    constexpr unsigned target=network?depth:baseDepth;
    PacketClock clock(s.rate,profile.ticks,profile.base);
    picosha2::hash256_one_by_one payload;
    size_t cursor=0;
    uint64_t queued=0,completed=0,sent=0,retired=0;
    int64_t last=millis(),lastFeedback=last,lastEvent=last;
    bool opened=false,held=false,finished=false;
    uint64_t feedbackEpoch=0;
    int64_t recoveringSince=0;
    unsigned warmupRejected=0,stable=0,underruns=0;
    int64_t peakGap=0,nextProgress=last+30000;
    auto queue=[&](Request &r,bool prime){
        if(!prime && !held && !eq.update())return error("USB EQ connection lost.");
        r.prepare(profile,false);
        auto *urb=r.urb();
        r.sequence=queued;
        for(unsigned i=0;i<perRequest;i++){
            unsigned frames=clock.next();
            if(!frames || frames*bytes>profile.maxPacket)return error("Invalid USB packet length.");
            auto *dst=r.bytes+urb->buffer_length;
            unsigned used=0;
            if(!prime && !held){
                while(slot && used<frames){
                    size_t n=std::min<size_t>(frames-used,slot->frames-cursor);
                    eq.write(dst+used*bytes,slot->data+cursor*s.frameBytes(),n,s.bits,profile);
                    used+=n;cursor+=n;r.samples+=n;sent+=n;
                    if(cursor==slot->frames){
                        pipeline.confirm();
                        cursor=0;
                        slot=pipeline.next();
                        if(!slot)finished=true;
                    }
                }
            }
            if(used<frames)memset(dst+used*bytes,0,(frames-used)*bytes);
            urb->iso_frame_desc[i].length=frames*bytes;
            urb->buffer_length+=frames*bytes;
        }
        int status=usb.submit(r);
        if(!status)++queued;
        return status;
    };
    for(unsigned i=depth;profile.feedback && i<depth+fbDepth;i++){
        auto &r=usb.requests[i]; r.prepare(profile,true);
        int rc=usb.submit(r);
        if(rc)return error("USB feedback endpoint unavailable.",rc);
    }
    for(unsigned i=0;i<target;i++){
        int rc=queue(usb.requests[i],true);
        if(!rc)continue;
        // Some controllers limit outstanding transfers. Only accept a
        // smaller queue while priming with silence, never drop music.
        if(i>=baseDepth && (rc==-ENOSPC || rc==-ENOMEM || rc==-EAGAIN || rc==-ENOBUFS))break;
        return rc<0?error("USB audio submission failed.",rc):1;
    }
    const unsigned depthMs=1000*queued*perRequest/profile.ticks;
    if(network)printf("UACPROGRESS 0 0 0 0 depthMs=%u\n",depthMs);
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
        bool fb=urb->endpoint==profile.feedback;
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
            if(fb && d.actual_length>d.length)return error("Invalid feedback packet length.");
            // After a freeze, outstanding feedback can predate the entire
            // stall. Only requests sent since wakeup can re-lock the clock.
            if(fb && r->sequence==feedbackEpoch && (d.actual_length==3 || d.actual_length==4)){
                auto *report=r->bytes+i*profile.fbBytes;
                uint32_t word=d.actual_length==3?u24(report):u32(report);
                if(clock.accept(word,d.actual_length)){lastFeedback=millis();++stable;}
                else {
                    stable=0;
                    if(!opened)++warmupRejected;
                    if(clock.rejected<=3 || opened)printf("UACFEEDBACK %s rejected=%u\n",opened?"stream":"warmup",word);
                }
            }
        }
        if(fb){
            r->prepare(profile,true);
            r->sequence=feedbackEpoch;
            if((rc=usb.submit(*r)))return error("USB feedback resubmit failed.",rc);
            continue;
        }
        int64_t now=millis();
        peakGap=std::max(peakGap,now-last);
        if(now-last>=int64_t(depthMs)){
            if(!network || !opened)return error("USB scheduling gap exceeded queue depth.",int(now-last));
            // A late wakeup alone doesn't invalidate a completed transfer.
            // Refill in sequence using ISO_ASAP. Keep the control session,
            // but never certify an uninterrupted play after a possible gap.
            ++underruns;
            if(profile.feedback && !finished && !recoveringSince){
                ++feedbackEpoch;
                stable=0;
                recoveringSince=now;
            }
            printf("UACPROGRESS %llu %u %u %lld gapMs=%lld depthMs=%u underruns=%u\n",
                (unsigned long long)retired,clock.reports,clock.rejected-warmupRejected,
                (long long)peakGap,(long long)(now-last),depthMs,underruns);
        }
        last=now;
        if(!opened && now-lastEvent>1000)return error("USB clock not stable.");
        if(recoveringSince){
            if(now-recoveringSince>350)return error("USB feedback did not recover.");
            if(stable>=4){
                if(usb.getClock()!=s.rate || !usb.validClock() || !usb.selectorOK(false))
                    return error("DAC rate changed during recovery.");
                printf("UACPROGRESS %llu %u %u %lld feedbackRestoredMs=%lld\n",
                    (unsigned long long)retired,clock.reports,clock.rejected-warmupRejected,
                    (long long)peakGap,(long long)(now-recoveringSince));
                recoveringSince=0;
            }
        }else if(profile.feedback && now-lastFeedback>350 && !finished)
            return error("No valid asynchronous USB feedback.");
        if(r->sequence!=completed++)return error("Out-of-order USB completion.");
        if(r->samples){
            payload.process(r->bytes,r->bytes+r->samples*bytes);
            retired+=r->samples;
        }
        if(!opened && (!profile.feedback || stable>=4)){
            opened=true;
            printf("USB 1 %u %u %d %d %d\n",s.rate,profile.slot*8,route,getpid(),getuid());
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
        if(!finished){
            // Keep the endpoint active with silence until new feedback is
            // stable. Do not consume or duplicate any source samples.
            int status=queue(*r,!opened || recoveringSince!=0);
            if(status)return status<0?error("USB audio submission failed.",status):1;
        }
    }
    if(stopping)return 1;
    if(!opened || !finished || !retired || retired!=sent || !pipeline.complete())
        return error("Incomplete USB delivery.");
    unsigned actual=usb.getClock();
    if(actual!=s.rate || !usb.validClock() || !usb.selectorOK(false))return error("DAC rate changed.",actual);
    printf("UACTIMING maxGapMs=%lld depthMs=%u ignoredBeforeAudio=%u rejectedDuringAudio=%u targetMs=%u\n",
        (long long)peakGap,depthMs,warmupRejected,clock.rejected-warmupRejected,1000*target*perRequest/profile.ticks);
    payload.finish();
    if(eq.processed)printf("UACPROGRESS peqClippedSamples=%llu\n",(unsigned long long)eq.clipped);
    printf("%s %u %llu %llu %u %u %s\n",eq.processed?"USBDSP":"USBPROOF",actual,(unsigned long long)retired,
        (unsigned long long)completed*perRequest,clock.reports,clock.rejected,
        picosha2::get_hash_hex_string(payload).c_str());
    pipeline.report(sent,uint32_t(retired),underruns);
    return 0;
}
