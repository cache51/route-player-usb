#pragma once
#include <aaudio/AAudio.h>
#include <android/api-level.h>
#include <algorithm>
#include <type_traits>

// Shared mode follows Android media policy. The stream's sample rate is the
// application input to that policy, never evidence about the hardware clock.
struct SharedTrack {
    AAudioStream* audio=nullptr;
    bool floating=false;
    ~SharedTrack() {
        if (audio) {
            AAudioStream_requestStop(audio);
            AAudioStream_close(audio);
        }
    }
    bool open(unsigned hz, aaudio_format_t format) {
        AAudioStreamBuilder* b=nullptr;
        if (AAudio_createStreamBuilder(&b)!=AAUDIO_OK) return false;
        AAudioStreamBuilder_setDirection(b,AAUDIO_DIRECTION_OUTPUT);
        AAudioStreamBuilder_setSharingMode(b,AAUDIO_SHARING_MODE_SHARED);
        AAudioStreamBuilder_setChannelCount(b,2);
        AAudioStreamBuilder_setSampleRate(b,hz);
        AAudioStreamBuilder_setFormat(b,format);
        AAudioStreamBuilder_setBufferCapacityInFrames(b,hz/5);
        auto result=AAudioStreamBuilder_openStream(b,&audio);
        AAudioStreamBuilder_delete(b);
        if (result!=AAUDIO_OK) {audio=nullptr;return false;}
        if (AAudioStream_getChannelCount(audio)!=2 || AAudioStream_getFormat(audio)!=format ||
            AAudioStream_getSampleRate(audio)!=int(hz) ||
            AAudioStream_getSharingMode(audio)!=AAUDIO_SHARING_MODE_SHARED) {
            AAudioStream_close(audio);
            audio=nullptr;
            return false;
        }
        floating=format==AAUDIO_FORMAT_PCM_FLOAT;
        AAudioStream_setBufferSizeInFrames(audio,AAudioStream_getBufferCapacityInFrames(audio));
        return true;
    }
    bool prepare(unsigned hz,unsigned bits) {
        if (bits==16) return open(hz,AAUDIO_FORMAT_PCM_I16);
        if (android_get_device_api_level()>=31 && open(hz,AAUDIO_FORMAT_PCM_I32)) return true;
        return open(hz,AAUDIO_FORMAT_PCM_FLOAT);
    }
};

// Convert before Pipeline hashes the bytes. Float32 represents PCM24 exactly,
// but cannot preserve every low bit of a 32-bit integer source.
template<class Input> struct AndroidSource {
    Input &input;
    bool floating;
    uint64_t length;
    unsigned frameBytes() const {return input.frameBytes();}
    bool damaged() const {return input.damaged();}
    size_t read(void* dst,size_t n) {
        size_t got=input.read(dst,n);
        if (floating) {
            auto* p=static_cast<uint8_t*>(dst);
            for(size_t i=0;i<got*2;++i,p+=4) {
                int32_t value;
                memcpy(&value,p,4);
                float f=float(value)*0x1p-31f;
                memcpy(p,&f,4);
            }
        }
        return got;
    }
};

template<class Input>
static int playShared(Input &s,uint64_t offset,int route) {
    constexpr bool network=std::is_same<Input,Stream>::value;
    SharedTrack track;
    if(!track.prepare(s.rate,s.bits)) return error("Android cannot open this rate or sample format.");
    AndroidSource<Input> source{s,track.floating,s.length};
    Pipeline<AndroidSource<Input>> pipeline(source,offset,network?(s.rate+8191)/8192:3);
    auto *a=track.audio;
    int device=0;
    bool started=false;
    int64_t last=0,progress=millis();
    uint64_t sent=0;
    auto current=[&]() {
        return uint64_t(std::max<int64_t>(0,AAudioStream_getFramesRead(a)));
    };
    auto start=[&]() {
        if(stopping || AAudioStream_requestStart(a)!=AAUDIO_OK) return false;
        for(int i=0;i<50 && !AAudioStream_getDeviceId(a);++i) usleep(5000);
        device=AAudioStream_getDeviceId(a);
        if(device<0 || AAudioStream_getState(a)==AAUDIO_STREAM_STATE_DISCONNECTED) return false;
        printf("SHARED 0 %u %u %d %d %d %d %s\n",s.rate,s.frameBytes()*4,route,getpid(),getuid(),
               device,track.floating?"Float32":s.bits==16?"PCM16":"PCM32");
        progress=millis();
        started=true;
        return true;
    };
    auto service=[&]() {
        if(network && paused && !stopping) {
            if(started && AAudioStream_requestPause(a)!=AAUDIO_OK) return false;
            printf("HOLD %llu\n",(unsigned long long)current());
            while(paused && !stopping) usleep(5000);
            if(stopping) return false;
            if(started && AAudioStream_requestStart(a)!=AAUDIO_OK) return false;
            printf("RESUMED %llu\n",(unsigned long long)current());
            progress=millis();
        }
        if (!started) return !stopping;
        if (stopping || AAudioStream_getState(a)==AAUDIO_STREAM_STATE_DISCONNECTED) return false;
        int nowDevice=AAudioStream_getDeviceId(a);
        if(device && nowDevice && nowDevice!=device) return false;
        if(!device && nowDevice>0) device=nowDevice;
        if(millis()-last>=150) {
            auto head=std::min(sent,current());
            printf("TIME %llu %llu\n",(unsigned long long)(offset+head),(unsigned long long)head);
            last=millis();
        }
        return true;
    };
    while(auto *slot=pipeline.next()) {
        size_t pos=0;
        while(pos<slot->frames) {
            if(!service()) return error("Android output changed or stopped.");
            auto n=AAudioStream_write(a,slot->data+pos*s.frameBytes(),slot->frames-pos,0);
            if(n<0) return error("Android audio write failed.",n);
            if(n==0) {
                if(!started && !start()) return error("Android playback could not start.");
                if(millis()-progress>4000) return error("Android output stalled.");
                usleep(1500);
            } else {
                pos+=n;
                sent+=n;
                progress=millis();
            }
        }
        pipeline.confirm();
    }
    if(!pipeline.complete()) return error("Incomplete audio stream.");
    if(!started && !start()) return error("Android playback could not start.");
    // A final partial mixer burst otherwise runs dry even on a full write.
    // Keep the queue supplied while the last source frames reach the read
    // head. Drain padding is deliberately excluded from sent and the hash.
    alignas(16) uint8_t silence[8192*8]{};
    auto head=current();
    progress=millis();
    while(head<sent) {
        if(!service()) return error("Android output changed during drain.");
        if(AAudioStream_write(a,silence,8192,0)<0) return error("Android drain failed.");
        usleep(2500);
        auto next=current();
        if(next!=head) {head=next;progress=millis();}
        if(millis()-progress>4000) return error("Android playback position stalled.");
    }
    pipeline.report(sent,uint32_t(head),AAudioStream_getXRunCount(a));
    return 0;
}
