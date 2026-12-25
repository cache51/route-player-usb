#pragma once
#include <dlfcn.h>
#include <cstdint>
#include <cstdlib>
#include <cstdio>
#include <cstring>
#include <unistd.h>
#include <sys/system_properties.h>

// Typed binding to the platform AudioTrack client shipped on this specific R build.
// Keep this ABI in a separate process. No private struct offsets, injected code,
// privileged services, system changes or direct access to sound device nodes.
class WiredTrack {
    using Status = int32_t;
    using Track = void*;
    using Callback = void (*)(int, void*, void*);
    using Set = Status(*)(Track, int, uint32_t, uint32_t, uint32_t, size_t, uint32_t, Callback,
                         void*, int32_t, const void*, bool, int32_t, int, const void*, uid_t, pid_t,
                         const void*, bool, float, int32_t);
    using Ref = void(*)(Track, const void*);
    using Get = int32_t(*)(Track);
    using ReadFlag = bool(*)(Track);
    using Void = void(*)(Track);
    using Write = ssize_t(*)(Track, const void*, size_t, bool);
    using Position = Status(*)(Track, uint32_t*);
    using OutputRate = Status(*)(int, uint32_t*);
    void *client = nullptr, *utils = nullptr;
    Track obj = nullptr;
    Ref release = nullptr;
    Void halt = nullptr, pauseTrack = nullptr, flushTrack = nullptr;
    Get startTrack = nullptr, getOutput = nullptr, getDevice = nullptr;
    Get underruns = nullptr;
    Write send = nullptr;
    ReadFlag direct = nullptr;
    Position position = nullptr;
    OutputRate samplingRate = nullptr;
    bool started = false;
    template<class T>
    static T symbol(void *lib, const char *name) {
        return reinterpret_cast<T>(dlsym(lib,name));
    }

    static bool property(const char *name, const char *expect) {
        char value[PROP_VALUE_MAX]{};
        return __system_property_get(name,value)>0 && !strcmp(value,expect);
    }
public:
    WiredTrack() = default;
    WiredTrack(const WiredTrack&) = delete;
    WiredTrack& operator=(const WiredTrack&) = delete;
    static bool supported() {
        return sizeof(void*)==8 && property("ro.product.model","NW-WM1ZM2") &&
            property("ro.build.version.sdk","30") && property("ro.build.display.id","1.09.00");
    }

    int open(uint32_t hz, bool wide) {
        if (!supported() || obj) return -1001;
        client=dlopen("libaudioclient.so",RTLD_NOW | RTLD_LOCAL);
        if (!client) { fprintf(stderr,"Audio client unavailable: %s\n",dlerror()); return -1002; }
        utils=dlopen("libutils.so",RTLD_NOW | RTLD_LOCAL);
        if (!utils) return -1003;
        auto ctor=symbol<Void>(client,"_ZN7android10AudioTrackC1Ev");
        auto retain=symbol<Ref>(utils,"_ZNK7android7RefBase9incStrongEPKv");
        release=symbol<Ref>(utils,"_ZNK7android7RefBase9decStrongEPKv");
        auto set=symbol<Set>(client,"_ZN7android10AudioTrack3setE19audio_stream_type_tj14audio_format_tjm20audio_output_flags_tPFviPvS4_ES4_iRKNS_2spINS_7IMemoryEEEb15audio_session_tNS0_13transfer_typeEPK20audio_offload_info_tjiPK18audio_attributes_tbfi");
        startTrack=symbol<Get>(client,"_ZN7android10AudioTrack5startEv");
        halt=symbol<Void>(client,"_ZN7android10AudioTrack4stopEv");
        pauseTrack=symbol<Void>(client,"_ZN7android10AudioTrack5pauseEv");
        flushTrack=symbol<Void>(client,"_ZN7android10AudioTrack5flushEv");
        send=symbol<Write>(client,"_ZN7android10AudioTrack5writeEPKvmb");
        underruns=symbol<Get>(client,"_ZNK7android10AudioTrack16getUnderrunCountEv");
        position=symbol<Position>(client,"_ZN7android10AudioTrack11getPositionEPj");
        direct=symbol<ReadFlag>(client,"_ZNK7android10AudioTrack8isDirectEv");
        getOutput=symbol<Get>(client,"_ZNK7android10AudioTrack9getOutputEv");
        getDevice=symbol<Get>(client,"_ZN7android10AudioTrack17getRoutedDeviceIdEv");
        samplingRate=symbol<OutputRate>(client,"_ZN7android11AudioSystem15getSamplingRateEiPj");
        if (!(ctor && retain && release && set && startTrack && halt && pauseTrack && flushTrack
              && send && underruns && position && direct && getOutput && getDevice && samplingRate)) return -1004;
        // The platform constructs and destroys the opaque object through RefBase.
        // Reserve extra space instead of duplicating private Android class layout.
        auto alloc=symbol<void*(*)(size_t)>(client,"_Znwm");
        if (!alloc) return -1005;
        obj=alloc(65536);
        if (!obj) return -1006;
        ctor(obj);
        retain(obj,this);
        void *emptyMemory=nullptr; // empty sp<IMemory> for TRANSFER_SYNC
        constexpr uint32_t music=3, stereo=3, pcm16=1, pcm32=3, outputDirect=1, sync=3;
        size_t frames=32768;
        while (frames<hz/2) frames*=2;
        int result=set(obj,music,hz,wide?pcm32:pcm16,stereo,frames,outputDirect,nullptr,nullptr,0,
                       &emptyMemory,false,0,sync,nullptr,getuid(),getpid(),nullptr,true,1.0f,0);
        if (result) return result;
        if (!direct(obj) || outputHz()!=hz) return -1007;
        return 0;
    }
    int underrunCount() const { return underruns(obj); }
    int start() {
        int result=startTrack(obj);
        started=result==0;
        return result;
    }
    void hold() {if (started) pauseTrack(obj);}
    int handle() const { return getOutput(obj); }
    int device() const { return getDevice(obj); }
    bool isDirect() const { return direct(obj); }
    uint32_t outputHz() const {
        uint32_t rate=0;
        return samplingRate(handle(),&rate)==0 ? rate : 0;
    }
    uint32_t frames() const {
        uint32_t n=0;
        return position(obj,&n)==0?n:0;
    }
    ssize_t write(const void *data,size_t size) { return send(obj,data,size,false); }
    void stop(bool discard) {
        if (!started) return;
        if (discard) {pauseTrack(obj); flushTrack(obj);}
        halt(obj);
        started=false;
    }
    ~WiredTrack() {
        if (obj) {
            stop(true);
            release(obj,this);
        }
        // The helper has one track per process. Keep Android's binder libraries
        // loaded through exit so worker threads never execute in unloaded code.
    }
};
