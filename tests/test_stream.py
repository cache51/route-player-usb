import hashlib, subprocess, unittest, tempfile, pathlib

class Receiver(unittest.TestCase):
    def test_framing(self):
        with tempfile.TemporaryDirectory() as work:
            subprocess.run(['javac','-d',work,'app/src/main/java/dev/routelab/direct/SlimClient.java','tests/Protocol.java'],check=True)
            subprocess.run(['java','-ea','-cp',work,'dev.routelab.direct.Protocol'],check=True)
    def test_pipeline(self):
        with tempfile.TemporaryDirectory() as work:
            exe=str(pathlib.Path(work)/'pipe')
            subprocess.run(['c++','-O2','-std=c++17','-pthread','tests/pipe.cpp','-lz','-o',exe],check=True)
            for width in (2,3,4):
                samples=[(k*30011)%(1<<(width*8)) for k in range(420016)]
                native=b''.join(s.to_bytes(width,'little') for s in samples)
                expected=native if width!=3 else b''.join(b'\0'+s.to_bytes(3,'little') for s in samples)
                digest=hashlib.sha256(expected).hexdigest().encode()
                cases={'be':b''.join(s.to_bytes(width,'big') for s in samples),'le':native}
                if width!=4:
                    cases['flac']=subprocess.check_output(['flac','-sc','--force-raw-format','--endian=little','--sign=signed',
                                '--channels=2','--sample-rate=96000',f'--bps={width*8}','--no-seektable','-'],input=native)
                for fmt,blob in cases.items():
                    with self.subTest(width=width,fmt=fmt):
                        result=subprocess.check_output([exe,fmt,'96000',str(width*8)],input=blob,timeout=8)
                        self.assertIn(digest,result)
                        self.assertIn(b'DONE 210008 ',result)
                for v in [b'',native[:-1]]:
                    self.assertNotEqual(subprocess.run([exe,'be','96000',str(width*8)],input=v,timeout=8).returncode,0)
