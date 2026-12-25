"""Verify the production decoder with non-musical integer test vectors, never rendered."""
from pathlib import Path
import subprocess
import tempfile
import unittest
import wave

class Samples(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory()
        cls.root = Path(cls.tmp.name)
        cls.decode = str(cls.root/'decoder')
        subprocess.run(['c++','-std=c++17','-O2','tests/decode.cpp','-o',cls.decode], check=True)

    @classmethod
    def tearDownClass(cls):
        cls.tmp.cleanup()

    def test_pcm_values_and_seek(self):
        for rate in [44100,48000,88200,96000,176400,192000,352800,384000]:
            for width in (2,3,4):
                mask=(1<<(8*width))-1
                values=[0,1,mask,mask>>1,(mask>>1)+1,0]
                values.extend((j*1000003)&mask for j in range(20500))
                raw=b''.join(x.to_bytes(width,'little') for x in values)
                expected=raw if width!=3 else b''.join(b'\0'+raw[i:i+3] for i in range(0,len(raw),3))
                f=self.root/'data.wav'
                with wave.open(str(f),'wb') as w:
                    w.setparams((2,width,rate,0,'NONE','NONE'))
                    w.writeframes(raw)
                files=[f]
                if width!=4:
                    files.append(self.root/'data.flac')
                    subprocess.run(['flac','-sf','--no-padding','-o',str(files[1]),str(f)],check=True)
                for path in files:
                    with self.subTest(rate=rate, bits=width*8, format=path.suffix):
                        self.assertEqual(expected,subprocess.check_output([self.decode,str(path)]))
                        self.assertEqual(expected[4793*(4 if width==2 else 8):],
                            subprocess.check_output([self.decode,str(path),'4793']))

    def test_rejections(self):
        for channels,rate in [(1,44100),(2,32000),(6,96000)]:
            with wave.open(str(self.root/'bad.wav'),'wb') as w:
                w.setparams((channels,2,rate,0,'NONE','NONE'))
                w.writeframes(bytes(512*channels))
            self.assertEqual(2,subprocess.run([self.decode,str(self.root/'bad.wav')]).returncode)
