"""Calculate independent input and USB PCM fingerprints without persisting music."""
from reference import reference
import hashlib
import json
import subprocess
import argparse
import zlib


def usb_reference(path, tail_frames=None):
    ref = reference(path)
    offset = 0
    if tail_frames is not None:
        if not 0 < tail_frames < ref["frames"] or ref["sourceBits"] != 16:
            raise ValueError("Tail comparison requires a shorter excerpt of a stereo 16-bit file")
        offset = ref["frames"] - tail_frames
        ref.update(scope="excerpt", trackFrames=ref["frames"], startFrame=offset,
                   frames=tail_frames, bytes=tail_frames*4)
    sha = hashlib.sha256()
    packed = hashlib.sha256()
    count = crc = 0
    decode = ["flac", "-sdc", "--force-raw-format", "--endian=little", "--sign=signed", f"--skip={offset}", path]
    filtered = ["-af", f"atrim=start_sample={offset}"] if offset else []
    narrow = hashlib.sha256()
    source_crc = nonzero = 0
    with subprocess.Popen(decode, stdout=subprocess.PIPE) as original, subprocess.Popen(["ffmpeg", "-nostdin", "-v", "error", "-i", path, "-map", "0:a:0",
                           *filtered, "-f", "s32le", "-"], stdout=subprocess.PIPE) as pcm:
        while block := pcm.stdout.read(256 * 1024):
            raw = original.stdout.read(len(block) // 8 * (ref["sourceBits"]//4))
            if ref["sourceBits"] == 16:
                converted = bytearray(len(block))
                converted[2::4], converted[3::4] = raw[0::2], raw[1::2]
                if converted != block:
                    raise ValueError("FLAC PCM16 widening differs from FFmpeg PCM32")
                narrow.update(raw)
                source_crc = zlib.crc32(raw, source_crc)
                nonzero += sum(n != 0 for n in memoryview(raw).cast("h"))
            pcm24 = bytearray(len(block)//4*3)
            for i in range(3):
                pcm24[i::3] = block[i+1::4]
            if ref["sourceBits"] == 24 and raw != pcm24:
                raise ValueError("FLAC PCM24 differs from FFmpeg")
            packed.update(pcm24)
            sha.update(block)
            crc = zlib.crc32(block, crc)
            count += len(block)
        if original.stdout.read(1) or original.wait() or pcm.wait() or count != ref["frames"] * 8:
            raise ValueError("Incomplete PCM32 decode")
    if tail_frames:
        ref.update(sha256=narrow.hexdigest(), crc32=f"{source_crc:08x}", nonZeroSamples=nonzero)
    ref.update(usbBytes=count, usb24Sha256=packed.hexdigest(), usbSha256=sha.hexdigest(), usbCrc32=f"{crc:08x}")
    return ref


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("file")
    parser.add_argument("--tail-frames", type=int, help="Only compare this many frames from the end of a 16-bit file")
    args = parser.parse_args()
    print(json.dumps(usb_reference(args.file, args.tail_frames), indent=2))
