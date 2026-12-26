import pathlib
import subprocess
import tempfile
import unittest

class ParametricEq(unittest.TestCase):
    def test_usb_render_and_integer_bypass(self):
        with tempfile.TemporaryDirectory() as out:
            renderer = str(pathlib.Path(out) / 'peq_audio')
            subprocess.run(['javac', '-d', out, 'app/src/main/java/dev/routelab/direct/Peq.java',
                            'tests/PeqChecks.java'], check=True)
            subprocess.run(['java', '-ea', '-cp', out, 'dev.routelab.direct.PeqChecks', out], check=True)
            subprocess.run(['c++', '-O2', '-std=c++17', '-Wall', '-Werror', 'tests/peq_audio.cpp',
                            '-o', renderer], check=True)
            for rate in (44100, 48000, 88200, 96000, 176400, 192000, 352800, 384000):
                with self.subTest(rate=rate):
                    subprocess.run([renderer, str(rate), f'{out}/{rate}.bin'], check=True, timeout=10)

    def test_processed_play_is_ineligible_even_when_flat(self):
        import sys
        sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1] / 'tools'))
        from verify_usb import capture
        lines = ['0 ARM v0.7.0-beta1', '1 ATTACH 1234:5678', '2 AUTHORIZED',
                 '3 SILENCE_OK USBPROOF 44100 176400 test', '4 STATE Connected in Roon',
                 '5 ZONE Transport s', '6 USBDSP 44100 44100 8320 1040 2 abc', '7 DONE 44100 abc 44100 0']
        with self.assertRaisesRegex(ValueError, 'Parametric EQ'):
            capture(lines)
