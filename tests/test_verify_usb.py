"""Synthetic protocol tests. No captured device logs or music files are used."""
import hashlib
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "tools"))
from usb_compare_devices import inspect_log, store_run, targets
from usb_reference import usb_reference
from verify_usb import capture, evaluate


def transfer(ref):
    """Construct one second of simulated host events for parser regression tests."""
    messages = [
        "ARM v0.4.1", "STATE Connected", "ZONE Volume adjust=0 L=65536 R=65536",
        "ATTACH 20b1:307c", "AUTHORIZED", "SILENCE_OK USBPROOF 44100 176400 test",
        "ZONE Transport s", "ZONE Stream request", "INFO FLAC 44100 16 0",
        "CLAIM audio=0,1 descriptorBytes=596",
        "UACTRACE profile=20b1:307c clock=41 selector=40 interface=1 alt=2 out=01 feedback=81 speed=3",
        "UACCLOCK 48000 44100 44100", "USB 1 44100 32 2147483646 1234 10001",
        "UACTIMING maxGapMs=6 depthMs=40 ignoredBeforeAudio=2 rejectedDuringAudio=0",
        f"USBPROOF 44100 44100 8320 1040 2 {ref['usbSha256']}",
        f"SHA256 {ref['sha256']}", f"DONE 44100 {ref['crc32']} 44100 0",
    ]
    return [f"{1000+i+(1040 if i>12 else 0)} {msg}" for i, msg in enumerate(messages)]


class UsbEvidence(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.base = Path(tmp.name)
        path = self.base / "vector.flac"
        # Integer test data for two independent decoders. Never played.
        raw = b"".join(((i*7919) & 65535).to_bytes(2,"little") for i in range(88200))
        subprocess.run(["flac", "-s", "--force-raw-format", "--endian=little",
                        "--sign=signed", "--channels=2", "--bps=16", "--sample-rate=44100",
                        f"--input-size={len(raw)}", "-o", str(path), "-"], input=raw, check=True)
        self.ref = usb_reference(str(path))
        self.assertEqual(self.ref["sha256"], hashlib.sha256(raw).hexdigest())
        self.lines = transfer(self.ref)

    def test_whole_track_and_negative_controls(self):
        run = capture(self.lines)
        self.assertTrue(all(evaluate(self.ref, run).values()))
        for key, value in (("usbFrames", 44099), ("sha256", "0"*64), ("usbSha256", "0"*64),
                           ("rate", 48000), ("startHz", 192000), ("endHz", 48000),
                           ("workerUid", 0), ("fixedGain", False), ("feedback", 0),
                           ("rendererErrors", 1), ("packets", 32), ("elapsedMs", 1),
                           ("profile", dict(run["profile"], alt="3")),
                           ("timing", dict(run["timing"], rejectedDuringAudio=1)),
                           ("timing", dict(run["timing"], maxGapMs=44))):
            with self.subTest(key=key, value=value):
                self.assertFalse(all(evaluate(self.ref, dict(run, **{key:value})).values()))
        for event in ("UACFAULT endpoint=1", "SHARED 1", "HOLD 32", "ZONE Transport q"):
            with self.subTest(event=event), self.assertRaises(ValueError):
                capture(self.lines[:-1] + ["2055 " + event, self.lines[-1]])
        for cut in (6, -1):
            with self.assertRaises(ValueError):
                capture(self.lines[:cut])

    def test_freshness_and_device_separation(self):
        raw = "\n".join(self.lines)
        for event in ("ARM v0.4.1", "ZONE Transport s"):
            self.assertFalse(inspect_log(raw + "\n3000 " + event, self.ref)["wholeTrackVerified"])
        with self.assertRaises(ValueError):
            inspect_log(raw, dict(self.ref, scope="excerpt"))
        devices = list(targets("a device model:NW_WM1ZM2 transport_id:1\n"
                               "b device model:SM_F966U1 transport_id:2\n"
                               "c unauthorized model:SM_F966U1 transport_id:3\n"
                               "d device model:other transport_id:4"))
        self.assertEqual(devices, [("1", "NW-WM1ZM2"), ("2", "SM-F966U1")])
        for _, model in devices:
            record, folder = store_run(self.base, model, raw, self.ref, "test")
            self.assertEqual(folder.parent.name, model)
            self.assertEqual((folder / "events.log").read_text(), raw)
            self.assertEqual(json.loads((folder / "result.json").read_text()), record)
            self.assertTrue(record["wholeTrackVerified"])
