#include "../native/stream.hpp"
#include "../native/pipeline.hpp"
#include <cstdlib>
int main(int argc,char **argv) {
    Stream s(stdin);
    if(argc!=4 || !s.open(argv[1],atoi(argv[2]),atoi(argv[3]))) return 2;
    Pipeline<Stream> queue(s,0,64);
    uint64_t sent=0;
    while(const auto *slot=queue.next()){
        sent+=slot->frames;
        queue.confirm();
    }
    if(!queue.complete()) return 1;
    queue.report(sent,0,0);
}
