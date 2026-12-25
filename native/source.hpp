#pragma once
#include <initializer_list>
#include <cstdint>
#include <cstdio>
#include <cstring>
#define DR_FLAC_IMPLEMENTATION
#include "vendor/dr_flac.h"
#define DR_WAV_IMPLEMENTATION
#include "vendor/dr_wav.h"

class Source {
    drflac *flac = nullptr;
    drwav wave{};
    bool wavOpen = false;
public:
    unsigned rate=0, bits=0, channels=0;
    uint64_t length=0;
    Source() = default;
    Source(const Source&)=delete;
    Source& operator=(const Source&)=delete;

    static bool supportedRate(unsigned hz) {
        for (unsigned n : {44100u,48000u,88200u,96000u,176400u,192000u,352800u,384000u})
            if (n==hz) return true;
        return false;
    }
    const char* codec() const { return flac?"FLAC":"WAV"; }
    bool damaged() const {return false;}
    unsigned frameBytes() const { return bits==16?4:8; }
    const char* open(const char *filename) {
        flac = drflac_open_file(filename,nullptr);
        if (flac) {
            rate=flac->sampleRate;
            length=flac->totalPCMFrameCount;
            bits=flac->bitsPerSample;
            channels=flac->channels;
        } else {
            wavOpen=drwav_init_file(&wave,filename,nullptr);
            if (!wavOpen || wave.translatedFormatTag != DR_WAVE_FORMAT_PCM)
                return "Choose a lossless FLAC or integer PCM WAV file.";
            rate=wave.sampleRate;
            length=wave.totalPCMFrameCount;
            bits=wave.bitsPerSample;
            channels=wave.channels;
            if (wave.fmt.blockAlign != channels*bits/8) return "Invalid WAV block size.";
        }
        if (channels!=2) return "This prototype needs two-channel stereo.";
        if (bits!=16 && bits!=24 && !(bits==32 && !flac)) return "Use a 16- or 24-bit FLAC, or a 16-, 24- or 32-bit integer WAV.";
        if (!supportedRate(rate)) return "This sample rate is outside the wired direct profile.";
        if (!length || length>uint64_t(rate)*24*3600) return "Missing or invalid track duration.";
        return nullptr;
    }

    bool seek(uint64_t frame) {
        if (frame>=length) return false;
        return flac ? drflac_seek_to_pcm_frame(flac,frame) : drwav_seek_to_pcm_frame(&wave,frame);
    }
    // Integer decode only. For PCM24 the signed sample occupies the upper 24
    // bits of the PCM32 container. No resampling, gain, float, dithering or DSP.
    size_t read(void* buffer, size_t frames) {
        if (bits==16) {
            auto *out=static_cast<int16_t*>(buffer);
            return flac ? drflac_read_pcm_frames_s16(flac,frames,out) :
                          drwav_read_pcm_frames_s16(&wave,frames,out);
        }
        auto *out=static_cast<int32_t*>(buffer);
        return flac ? drflac_read_pcm_frames_s32(flac,frames,out) :
                      drwav_read_pcm_frames_s32(&wave,frames,out);
    }
    ~Source() {
        if (flac) drflac_close(flac);
        if (wavOpen) drwav_uninit(&wave);
    }
};
