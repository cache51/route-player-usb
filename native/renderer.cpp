#include "stream.hpp"
#include "track.hpp"
#include "pipeline.hpp"
#include <ctime>
#include <cerrno>
#include <csignal>
#include <pthread.h>
#include <sys/prctl.h>
#include <sys/resource.h>
#include <zlib.h>

static volatile sig_atomic_t stopping=0,paused=0;
static void transport(int sig){paused=(sig==SIGUSR1);}
static void cancelled(int) { stopping=1; }

static int64_t millis() {
    timespec t{};
    clock_gettime(CLOCK_MONOTONIC,&t);
    return t.tv_sec*1000+t.tv_nsec/1000000;
}

static int error(const char *detail, int code=0) {
    printf("ERROR %s",detail);
    if (code) printf(" (%d)",code);
    printf("\n");
    return 1;
}

#include "shared.hpp"
#include "usb_direct.hpp"

template<class Input>
static int play(Input &s, uint64_t offset, int wiredId) {
    if (offset && !s.seek(offset)) return error("Seek failed.");
    if (wiredId==uac::route) return playUsb(s,offset,wiredId);
    if (wiredId<=0) return error("Connect wired headphones.");
    // The portable path never opens a private platform library. A mismatch
    // between Android and native detection must never silently switch routes.
    if (wiredId==INT32_MAX) return playShared(s,offset,wiredId);
    WiredTrack track;
    int status=track.open(s.rate,s.bits!=16);
    if (status) return error("Direct output unavailable. Pause other players and check the jack.",status);
    int handle=track.handle();
    auto correct=[&]() {
        return track.isDirect() && track.device()==wiredId && track.handle()==handle && track.outputHz()==s.rate;
    };
    // Allow three seconds of queued network audio for the initial Sony burst.
    constexpr bool network=std::is_same<Input,Stream>::value;
    size_t lead=network ? (s.rate*3+8191)/8192 : 6;
    Pipeline<Input> pipeline(s,offset,lead);
    const unsigned bpf=s.frameBytes();

    uint64_t sent=0;
    int64_t start=0,last=0,good=0;
    // Prime the PCM ring before starting. The Sony HAL consumes large bursts
    // even when the nominal period is only a few milliseconds.
    auto begin=[&]() {
        if (stopping || track.start()!=0) return false;
        for (int i=0; i<20 && track.device()==0; ++i) usleep(5000);
        if (!correct()) return false;
        start=millis();
        last=start-500;
        good=start;
        printf("OPEN %d %u %u %d %d %d\n",handle,s.rate,s.frameBytes()*4,wiredId,getpid(),getuid());
        return true;
    };
    auto checkPause=[&] {
        if(!network || !paused || stopping) return true;
        int64_t at=millis();
        if(start) track.hold();
        printf("HOLD %u\n",track.frames());
        while(paused && !stopping) usleep(5000);
        if(stopping) return false;
        if(start) {
            if(track.start()!=0 || !correct())return false;
            printf("RESUMED %u\n",track.frames());
            start+=millis()-at;
            good=millis();
            last=good-500;
        }
        return true;
    };
    while (const auto *slot=pipeline.next()) {
        auto buffer=slot->data;
        size_t bytes=slot->frames*bpf, pos=0;
        while (pos<bytes) {
            if (stopping) return 0;
            if (!checkPause()) return error("Cannot resume direct output.");
            int64_t now=millis();
            if (start && now-good>2500) return error("Wired output stopped responding.");
            if (start && now-last>=150) {
                if (!correct()) return error("Output changed. Playback stopped.");
                auto elapsed=uint64_t(now-start)*s.rate/1000;
                printf("TIME %llu %u\n",(unsigned long long)(offset+(elapsed<sent?elapsed:sent)),track.frames());
                last=now;
            }
            ssize_t wrote=track.write(buffer+pos,bytes-pos);
            if (wrote==-EAGAIN || wrote==0) {
                if (!start && !begin()) return error("Wired route or rate unavailable.");
                usleep(1000);
                continue;
            }
            if (wrote<0 || size_t(wrote)>bytes-pos || wrote%bpf!=0)
                return error("Direct write failed.",int(wrote));
            pos+=wrote;
            sent+=wrote/bpf;
            good=now;
        }
        pipeline.confirm();
    }
    if (!pipeline.complete()) return error("Incomplete audio stream.");
    if (!start && !begin()) return error("Could not start the wired route.");
    // The offload path queues a large burst downstream. Avoid cutting off the tail.
    // Continue presenting silence after the last source frame while the device drains.
    const int64_t duration=int64_t(sent*1000/s.rate);
    const size_t chunk=8192;
    alignas(16) uint8_t buffer[chunk*8]{};
    int64_t until=millis()+3600;
    while (millis()<start+duration+160 && millis()<until) {
        int64_t before=start;
        if (!checkPause()) return error("Cannot resume direct output.");
        until+=start-before;
        if (stopping) return 0;
        int64_t now=millis();
        if (start && now-last>=150) {
            if (!correct()) return error("Wired route lost during drain.");
            auto elapsed=uint64_t(now-start)*s.rate/1000;
            printf("TIME %llu %u\n",(unsigned long long)(offset+(elapsed<sent?elapsed:sent)),track.frames());
            last=now;
        }
        auto n=track.write(buffer,chunk*bpf);
        if (n<0 && n!=-EAGAIN) return error("Drain failed.",int(n));
        if (n<=0) usleep(1000);
    }
    if (!correct() || !track.frames()) return error("No confirmed direct playback position.");
    pipeline.report(sent,track.frames(),track.underrunCount());
    track.stop(false);
    return 0;
}

int main(int argc,char** argv) {
    setbuf(stdout,nullptr);
    signal(SIGTERM,cancelled);
    const auto parent=getppid();
    prctl(PR_SET_PDEATHSIG,SIGTERM);
    if (parent!=getppid() || parent==1) return 1;
    if (argc==6 && !strcmp(argv[1],"stream")) {
        signal(SIGUSR1,transport);
        signal(SIGUSR2,transport);
        // The Android app process may have blocked SIGUSR1 for its runtime.
        // This exec child is native. Deliver transport events to its writer.
        sigset_t commands;
        sigemptyset(&commands);
        sigaddset(&commands,SIGUSR1);
        sigaddset(&commands,SIGUSR2);
        if(pthread_sigmask(SIG_UNBLOCK,&commands,nullptr))return error("Transport initialization failed.");
        Stream stream(stdin);
        if (!stream.open(argv[2],atoi(argv[3]),atoi(argv[4]))) return error("Unsupported stream.");
        printf("INFO %s %u %u %llu\n",stream.codec(),stream.rate,stream.bits,
               (unsigned long long)(stream.length==UINT64_MAX?0:stream.length));
        return play(stream,0,atoi(argv[5]));
    }
    if (argc!=3 && argc!=5) return error("Invalid parameters.");
    Source input;
    if (const char* why=input.open(argv[2])) return error(why);
    printf("INFO %s %u %u %llu\n",input.codec(),input.rate,input.bits,(unsigned long long)input.length);
    if (!strcmp(argv[1],"inspect")) return 0;
    if (argc!=5 || strcmp(argv[1],"play")) return error("Invalid mode.");
    return play(input,strtoull(argv[3],nullptr,10),atoi(argv[4]));
}
