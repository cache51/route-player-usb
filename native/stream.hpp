#pragma once
#include "source.hpp"

// Read from a private pipe fed by the app's network client. Never accept a
// filename, URL, decoder command, or arbitrary format from the server.
class Stream {
    FILE *file;
    drflac *decoder=nullptr;
    uint64_t cursor=0;
    bool big=false;
    static size_t pull(void *opaque,void *out,size_t n) {
        auto &s=*static_cast<Stream*>(opaque);
        size_t got=fread(out,1,n,s.file);
        s.cursor+=got;
        return got;
    }
    static drflac_bool32 skip(void *opaque,int offset,drflac_seek_origin whence) {
        auto &s=*static_cast<Stream*>(opaque);
        if (offset<0 || whence==DRFLAC_SEEK_END) return DRFLAC_FALSE;
        uint64_t pos=uint64_t(offset)+(whence==DRFLAC_SEEK_CUR?s.cursor:0);
        if (pos<s.cursor || pos-s.cursor>32*1024*1024) return DRFLAC_FALSE;
        uint8_t tmp[4096];
        while (pos>s.cursor) {
            size_t n=pos-s.cursor;
            if (n>sizeof(tmp)) n=sizeof(tmp);
            if (pull(opaque,tmp,n)!=n) return DRFLAC_FALSE;
        }
        return DRFLAC_TRUE;
    }
public:
    unsigned rate=0,bits=0;
    uint64_t length=UINT64_MAX;
    bool failed=false;
    explicit Stream(FILE *f):file(f) {}
    ~Stream(){ if(decoder) drflac_close(decoder); }
    bool damaged() const {return failed || ferror(file);}
    unsigned frameBytes() const {return bits==16?4:8;}
    bool seek(uint64_t){return false;}
    const char *codec() const {return decoder?"FLAC":"PCM";}
    bool open(const char* format,unsigned hz,unsigned depth) {
        if (!strcmp(format,"flac")) {
            decoder=drflac_open(pull,skip,nullptr,this,nullptr);
            if (!decoder || decoder->channels!=2) return false;
            rate=decoder->sampleRate;
            bits=decoder->bitsPerSample;
            if (decoder->totalPCMFrameCount) length=decoder->totalPCMFrameCount;
        } else {
            big=!strcmp(format,"be");
            if (!big && strcmp(format,"le")) return false;
            rate=hz;
            bits=depth;
        }
        return Source::supportedRate(rate) && (bits==16 || bits==24 || (!decoder && bits==32));
    }
    size_t read(void *dst,size_t frames) {
        if (decoder) {
            if (bits==16) return drflac_read_pcm_frames_s16(decoder,frames,static_cast<int16_t*>(dst));
            return drflac_read_pcm_frames_s32(decoder,frames,static_cast<int32_t*>(dst));
        }
        auto out=static_cast<uint8_t*>(dst);
        unsigned width=bits/8, stride=frameBytes()/2;
        size_t bytes=fread(out,1,frames*2*width,file);
        if (bytes%(width*2) || ferror(file)) {failed=true; return 0;}
        // Expand from the end to avoid overwriting the next packed sample.
        for(size_t i=bytes/width;i>0;--i) {
            auto sample=out+(i-1)*width;
            auto target=out+(i-1)*stride;
            uint8_t copy[4]{};
            for(unsigned j=0;j<width;++j) copy[stride-width+j]=sample[big?width-j-1:j];
            memcpy(target,copy,stride);
        }
        return bytes/(width*2);
    }
};
