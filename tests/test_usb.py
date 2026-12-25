import pathlib
import subprocess
import tempfile
import unittest

class UsbDriver(unittest.TestCase):
    def test_hardware_profile_rates_clock_and_payload(self):
        with tempfile.TemporaryDirectory() as tmp:
            binary = str(pathlib.Path(tmp) / "usb_pcm")
            subprocess.run(["c++", "-Wall", "-Werror", "-std=c++17", "tests/usb_pcm.cpp", "-o", binary], check=True)
            subprocess.run([binary], check=True)

    def test_network_conversion_and_packet_boundaries(self):
        import hashlib
        with tempfile.TemporaryDirectory() as tmp:
            binary = str(pathlib.Path(tmp) / "usb_pipeline")
            subprocess.run(["c++", "-O2", "-std=c++17", "-pthread", "tests/usb_pipeline.cpp", "-lz", "-o", binary], check=True)
            for width,rate in [(2,44100),(3,96000),(4,192000)]:
                # Non-musical integer vectors span all signed amplitudes, uneven final packet.
                frames = 131119
                words = [(i * 7919 + 0x8001) % (1 << (8*width)) for i in range(2*frames)]
                big = b"".join(n.to_bytes(width,"big") for n in words)
                for slot in range(width,5):
                    usb = b"".join((n << (8*(slot-width))).to_bytes(slot,"little") for n in words)
                    result = subprocess.check_output([binary, "be", str(rate), str(8*width), str(slot)],
                                                     input=big, timeout=8)
                    expected = hashlib.sha256(usb).hexdigest()
                    self.assertIn(f"PAYLOAD {frames} {expected}".encode(), result)
                    self.assertIn(f"DONE {frames} ".encode(), result)
