"""Compare two independent FLAC decoders and generate Android integer PCM fingerprints."""
import hashlib, json, subprocess, sys, zlib

def reference(file):
    data=subprocess.check_output(['metaflac','--show-sample-rate','--show-bps','--show-channels',
                                  '--show-total-samples','--show-md5sum',str(file)],text=True).split()
    hz,bits,ch,n=map(int,data[:4])
    if ch!=2 or bits not in (16,24) or n==0: raise ValueError("Expected a stereo 16/24 bit FLAC with known length")
    container=16 if bits==16 else 32
    md5=hashlib.md5()
    sha=hashlib.sha256()
    words=crc=total=0
    with subprocess.Popen(['flac','-sdc','--force-raw-format','--endian=little','--sign=signed',str(file)],
                          stdout=subprocess.PIPE) as original, \
         subprocess.Popen(['ffmpeg','-nostdin','-v','error','-i',str(file),'-map','0:a:0','-f',f's{container}le','-'],
                          stdout=subprocess.PIPE) as second:
        while True:
            chunk=original.stdout.read(6*65536)
            if not chunk: break
            md5.update(chunk)
            if bits==24:
                pcm=bytearray(len(chunk)//3*4)
                for i in range(3): pcm[1+i::4]=chunk[i::3]
            else: pcm=chunk
            if pcm!=second.stdout.read(len(pcm)): raise ValueError('Independent decoder mismatch')
            words+=sum(x!=0 for x in memoryview(pcm).cast('h' if bits==16 else 'i'))
            total+=len(pcm)
            sha.update(pcm)
            crc=zlib.crc32(pcm,crc)
        if second.stdout.read(1) or original.wait()!=0 or second.wait()!=0: raise ValueError('FLAC decode error')
    if data[-1] not in ('0'*32,md5.hexdigest()): raise ValueError('STREAMINFO MD5 mismatch')
    if total!=n*2*(container//8) or not words: raise ValueError('Short or silent decode')
    return dict(rate=hz,sourceBits=bits,containerBits=container,frames=n,channels=ch,
                nonZeroSamples=words,bytes=total,flacMd5Verified=md5.hexdigest()==data[-1],
                ffmpegMatches=True,sha256=sha.hexdigest(),crc32=f'{crc:08x}')
if __name__=='__main__': print(json.dumps(reference(sys.argv[1]),indent=2))
