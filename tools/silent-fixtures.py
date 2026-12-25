"""All-zero FLAC transport tests only. Requires the Xiph flac utility."""
from pathlib import Path
import subprocess
import sys

directory = Path(sys.argv[1])
directory.mkdir(exist_ok=True,parents=True)
for hz in (44100,48000,88200,96000,176400,192000,352800,384000):
    bits = 16 if hz in [44100,48000] else 24
    file = directory / f"{hz}.flac"
    raw = bytes(hz*bits//8*2*4)
    flags = ["--silent","--force-raw-format","--endian=little","--sign=signed"]
    subprocess.run(["flac",*flags,"--channels=2",f"--bps={bits}",f"--sample-rate={hz}",
        f"--input-size={len(raw)}","--no-padding","-o",str(file),"-"],check=True,input=raw)
    assert raw == subprocess.check_output(["flac",*flags,"-d","-c",str(file)])
