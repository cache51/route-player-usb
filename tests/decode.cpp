#include "../native/source.hpp"
// Host-only byte test. Never opens an audio device.
int main(int argc,char** argv) {
    Source s;
    if (argc<2 || s.open(argv[1])) return 2;
    if (argc>2 && !s.seek(strtoull(argv[2],nullptr,10))) return 3;
    alignas(16) uint8_t buffer[8192];
    size_t n;
    while ((n=s.read(buffer,1024))) {
        if (fwrite(buffer,s.frameBytes(),n,stdout)!=n) return 4;
    }
}
