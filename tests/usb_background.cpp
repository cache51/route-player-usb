// Run on Linux or with the Android NDK. Only the controller and the clock
// are simulated. No phone, USB permission, DAC or audio output is needed.
// c++ -std=c++17 -O2 -Inative tests/usb_background.cpp -lz -pthread -o /tmp/usb_background
#include "stream.hpp"
#include "pipeline.hpp"
#include <cerrno>
#include <cassert>
#include <deque>
#include <unistd.h>
#include <vector>

static bool stopping=false,paused=false;
static int64_t nowMs=0;
static int64_t millis(){return nowMs;}
static int error(const char *what,int code=0){
    printf("ERROR %s (%d)\n",what,code);
    return 1;
}
#include "usb_direct.hpp"

// One short app switch after 600 ms of normal output. Pending OUT requests
// run to completion in hardware while the renderer is unscheduled.
static unsigned delayMs,capacity;
static int64_t starvedMs;
enum class Fault {none,shortPacket,lostFeedback,wrongClock};
static Fault fault;
static bool audioFirst;
static size_t received;
static uint32_t sample(unsigned i){return (i*7919u+123u)<<8;}
struct Controller {
    using Request=uac::Request;
    struct Event {int64_t due; Request *r;};
    std::deque<Event> out,feedback;
    std::unique_ptr<Request[]> requests{new Request[uac::depth+uac::fbDepth]};
    uac::Profile p;
    int bus=-1;
    int64_t until=0;
    bool switched=false;
    int configure(unsigned rate,unsigned bits){
        assert(rate==96000 && bits==24);
        p.ticks=p.base=8000;p.out=1;p.feedback=129;p.fbBytes=p.slot=4;p.maxPacket=392;
        return 0;
    }
    unsigned getClock(){return switched && fault==Fault::wrongClock?48000:96000;}
    bool validClock(){return true;}
    bool selectorOK(bool){return true;}
    int submit(Request &r){
        if(r.urb()->endpoint==p.feedback){
            int64_t end=feedback.empty()?nowMs:std::max(nowMs,feedback.back().due);
            feedback.push_back({end+4,&r});
            return 0;
        }
        if(out.size()>=capacity)return -ENOSPC;
        if(nowMs>until)starvedMs+=nowMs-until;
        until=std::max(until,nowMs)+4;
        out.push_back({until,&r});
        return 0;
    }
    int reap(Request *&r){
        assert(!out.empty());
        bool fb=feedback.front().due<out.front().due ||
                (!audioFirst && feedback.front().due==out.front().due);
        auto &events=fb?feedback:out;
        auto next=events.front();
        events.pop_front();
        if(!switched && next.due>600){
            switched=true;
            nowMs+=delayMs;
        }
        nowMs=std::max(nowMs,next.due);
        r=next.r;
        auto *u=r->urb();
        for(int i=0;i<u->number_of_packets;i++){
            auto &d=u->iso_frame_desc[i];
            d.actual_length=d.length;
            if(fb){
                uint32_t word=12u<<16;
                memcpy(r->bytes+4*i,&word,4);
                if(switched && fault==Fault::lostFeedback && next.due>600+delayMs)d.actual_length=0;
            }
        }
        if(!fb){
            if(switched && fault==Fault::shortPacket)--u->iso_frame_desc[0].actual_length;
            for(size_t i=0;i<2*r->samples;i++){
                uint32_t actual;
                memcpy(&actual,r->bytes+4*i,4);
                assert(actual==sample(received));
                ++received;
            }
        }
        return 0;
    }
};
static void run(unsigned gap,unsigned limit,Fault problem=Fault::none,bool outFirst=false){
    delayMs=gap;capacity=limit;fault=problem;audioFirst=outFirst;
    nowMs=starvedMs=received=0;
    std::vector<uint8_t> raw(96000*2*2*3);
    for(size_t i=0;i<raw.size()/3;i++){
        uint32_t word=sample(i)>>8;
        memcpy(raw.data()+3*i,&word,3);
    }
    FILE *file=fmemopen(raw.data(),raw.size(),"rb");
    assert(file);
    Stream input(file);
    assert(input.open("le",96000,24));
    int status=playUsb<Stream,Controller>(input,0,uac::route);
    fclose(file);
    if(fault!=Fault::none){assert(status!=0);return;}
    assert(!status && received==raw.size()/3);
    assert(starvedMs==std::max<int64_t>(0,int64_t(gap)-4*limit));
    printf("PASS delay=%u capacity=%u starved=%lld samples=%zu\n",gap,limit,(long long)starvedMs,received);
}
int main(){
    setbuf(stdout,nullptr);
    run(171,64);
    run(171,48);
    run(171,10);
    run(312,64);
    run(1495,64,Fault::none,true);
    run(1495,64);
    run(171,64,Fault::shortPacket);
    run(1495,64,Fault::lostFeedback,true);
    run(1495,64,Fault::wrongClock,true);
}
