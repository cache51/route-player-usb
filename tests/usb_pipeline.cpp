// Host-only test. Run the app decoder and packetizer without opening any audio device.
#include "../native/stream.hpp"
#include "../native/pipeline.hpp"
#include "../native/usb_pcm.hpp"
#include <cassert>
#include <cstdlib>
int main(int argc,char **argv){
    Stream input(stdin);
    if(argc!=5 || !input.open(argv[1],atoi(argv[2]),atoi(argv[3])))return 2;
    unsigned slotBytes=atoi(argv[4]);
    assert(slotBytes*8>=input.bits && slotBytes<=4);
    const unsigned bpf=slotBytes*2;
    Pipeline<Stream> pipeline(input,0,16);
    uac::PacketClock clock(input.rate);
    picosha2::hash256_one_by_one output;
    uint64_t frames=0,packets=0;
    auto *slot=pipeline.next();
    size_t offset=0;
    uint8_t bytes[776];
    const uint32_t nominal=((uint64_t(input.rate)<<16)+4000)/8000;
    while(slot){
        // Small changes in clock feedback should affect only the packet boundaries.
        if(!(packets%8))assert(clock.accept(nominal+((packets%16)?31:-31)));
        auto target=clock.next();
        assert(target && target*bpf<=sizeof(bytes));
        size_t used=0;
        while(slot && used<target){
            size_t count=std::min<size_t>(target-used,slot->frames-offset);
            uac::pack(bytes+used*bpf,slot->data+offset*input.frameBytes(),count,input.bits,slotBytes);
            used+=count;
            offset+=count;
            if(offset==slot->frames){pipeline.confirm();offset=0;slot=pipeline.next();}
        }
        output.process(bytes,bytes+bpf*used);
        frames+=used;
        ++packets;
    }
    if(!pipeline.complete())return 3;
    output.finish();
    printf("PAYLOAD %llu %s\n",(unsigned long long)frames,picosha2::get_hash_hex_string(output).c_str());
    pipeline.report(frames,frames,0);
}
