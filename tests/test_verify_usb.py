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

    def test_background_usb_queue(self):
        run = capture(self.lines)
        for depth, gap, clean in ((256,171,True), (180,171,True), (168,171,False),
                                  (256,256,False), (260,171,False), (254,171,False),
                                  (36,9,False), (40,40,False)):
            with self.subTest(depth=depth, gap=gap):
                timing = dict(run["timing"], depthMs=depth, targetMs=256, maxGapMs=gap)
                self.assertEqual(evaluate(self.ref, dict(run, timing=timing))["queueMaintained"], clean)
        legacy = dict(run["timing"], depthMs=256, maxGapMs=171)
        self.assertFalse(evaluate(self.ref, dict(run, timing=legacy))["queueMaintained"])

    def test_lms_and_roon_volume_evidence(self):
        for server in ("LMS", "Roon"):
            with self.subTest(server=server):
                lines = [s.replace("STATE Connected", "STATE Connected · Route Player USB in " + server)
                         for s in self.lines]
                run = capture(lines)
                self.assertEqual(run["server"], server)
                self.assertTrue(all(evaluate(self.ref, run).values()))
                gain_first = lines[:1] + [lines[2], lines[1]] + lines[3:]
                self.assertTrue(capture(gain_first)["fixedGain"])
                # Gain reported on an earlier connection cannot establish the new player's settings.
                reconnected = lines[:3] + [lines[1]] + lines[3:]
                self.assertFalse(capture(reconnected)["fixedGain"])
                altered = lines[:-1] + ["2055 ZONE Volume adjust=1 L=65536 R=65536", lines[-1]]
                self.assertFalse(evaluate(self.ref, capture(altered))["fixedGain"])
        self.assertEqual(capture(self.lines)["server"], "SlimProto")

    def test_descriptor_selected_outputs(self):
        run = capture(self.lines)
        gr = dict(run["profile"], profile="20b1:3008", uac="2", config="1", control="0", bits="32",
                  slot="4", maxPacket="784", ticks="8000", sync="1", rateMode="clock", alt="1")
        self.assertTrue(all(evaluate(self.ref,dict(run,profile=gr)).values()))
        for k,v in (("bits","15"),("out","81"),("feedback","00"),("ticks","0"),("slot","2"),
                    ("control","1"),("maxPacket","32"),("alt","0"),("clock","0"),("uac","3")):
            self.assertFalse(all(evaluate(self.ref,dict(run,profile=dict(gr,**{k:v}))).values()))
        # Full-speed adaptive endpoint, no feedback URBs, narrower USB containers.
        for width in [16,24]:
            uac1 = dict(gr,uac="1",control="2",interface="3",clock="0",selector="0",sync="2",feedback="00",
                        speed="2",ticks="1000",slot=str(width//8),bits=str(width),rateMode="endpoint")
            digest = self.ref["sha256" if width==16 else "usb24Sha256"]
            stream = dict(run,profile=uac1,feedback=0,rejectedFeedback=0,packets=1040,containerBits=width,
                          timing=dict(run["timing"],ignoredBeforeAudio=0),usbSha256=digest)
            self.assertTrue(all(evaluate(self.ref,stream).values()))
            self.assertFalse(all(evaluate(self.ref,dict(stream,usbSha256=self.ref["usbSha256"])).values()))
        with self.assertRaises(ValueError):
            capture([line.replace("ATTACH 20b1:307c","ATTACH 20b1:3008") for line in self.lines])
        with self.assertRaises(ValueError):
            capture([line.replace("audio=0,1","audio=0,3") for line in self.lines])
        self.assertTrue(capture([line.replace("44100 176400","48000 192000") for line in self.lines]))

    def test_packed_24_reference(self):
        raw = b"".join(((i*7919) & 0xffffff).to_bytes(3,"little") for i in range(88200))
        path = self.base / "vector24.flac"
        subprocess.run(["flac", "-s", "--force-raw-format", "--endian=little",
                        "--sign=signed", "--channels=2", "--bps=24", "--sample-rate=44100",
                        f"--input-size={len(raw)}", "-o", str(path), "-"], input=raw, check=True)
        self.assertEqual(usb_reference(str(path))["usb24Sha256"],hashlib.sha256(raw).hexdigest())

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
