"""Check one uninterrupted Roon play against independent FLAC source and USB hashes."""
import argparse
import json
import pathlib


def capture(lines):
    """Bind results to a single arm, self-check and network stream. Ignore other plays."""
    events = []
    for line in lines:
        stamp, text = line.strip().split(" ", 1)
        events.append((int(stamp), text))
    # Never report success on a stale play if the newest attempt stopped early.
    def last(prefix):
        rows = [i for i, (_, text) in enumerate(events) if text.startswith(prefix)]
        if not rows:
            raise ValueError(f"Missing {prefix.strip()} event")
        return rows[-1]
    events = events[last("ARM "):]
    start = last("ZONE Transport s")
    if not (last("ATTACH 20b1:307c") < last("AUTHORIZED") < last("SILENCE_OK USBPROOF 44100 176400 ") < start
            and last("STATE Connected") < start):
        raise ValueError("Missing an ordered DAC preflight and Roon connection")
    vol = [text for _, text in events[:start] if text.startswith("ZONE Volume adjust=")]
    events = events[start:]
    end = last("DONE ")
    events = events[:end+1]
    if any(text.startswith(("UACFAULT", "ERROR ", "FAIL ", "STOP ", "SHARED ", "OPEN ", "HOLD ",
                            "ZONE Transport p", "ZONE Transport q", "ZONE Transport f", "ZONE Playback ",
                            "ZONE Stream IOException")) for _, text in events):
        raise ValueError("This play stopped, paused, changed route or reported a transfer fault")
    def one(prefix):
        found = [(stamp, text.split()) for stamp, text in events if text.startswith(prefix)]
        if len(found) != 1:
            raise ValueError(f"Expected one {prefix.strip()} event, found {len(found)}")
        return found[0]
    one("ZONE Stream request")
    one("CLAIM audio=0,1 ")
    _, info = one("INFO ")
    _, setup = one("UACTRACE ")
    _, clock = one("UACCLOCK ")
    begin, route = one("USB ")
    finish, stats = one("USBPROOF ")
    _, timing = one("UACTIMING ")
    timing = dict((k, int(v)) for k,v in (item.split("=") for item in timing[1:]))
    _, digest = one("SHA256 ")
    _, done = one("DONE ")
    return dict(fixedGain=bool(vol and vol[-1].startswith("ZONE Volume adjust=0 ")),
                timing=timing, source=info[1], rate=int(info[2]), bits=int(info[3]), declaredFrames=int(info[4]),
                profile=dict(item.split("=") for item in setup[1:]),
                beforeHz=int(clock[1]), requestedHz=int(clock[2]), startHz=int(clock[3]),
                activeHz=int(route[2]), containerBits=int(route[3]), route=int(route[4]),
                workerUid=int(route[6]), endHz=int(stats[1]), usbFrames=int(stats[2]),
                packets=int(stats[3]), feedback=int(stats[4]), rejectedFeedback=int(stats[5]),
                usbSha256=stats[6], sha256=digest[1], frames=int(done[1]), crc32=done[2],
                position=int(done[3]), rendererErrors=int(done[4]), elapsedMs=finish-begin)


def evaluate(ref, run):
    profile = dict(profile="20b1:307c", clock="41", selector="40", interface="1",
                   alt="2", out="01", feedback="81")
    wider = run["bits"] > 16 and ref["sourceBits"] == 16
    sha = ref["usbSha256"] if wider else ref["sha256"]
    crc = ref["usbCrc32"] if wider else ref["crc32"]
    duration = ref["frames"] / ref["rate"]
    return dict(
        independentNonSilentSource=(ref["channels"] == 2 and ref["nonZeroSamples"] > 0 and
            ref["ffmpegMatches"] and ref["flacMd5Verified"] and ref["usbBytes"] == 8*ref["frames"]),
        usbAudioInterface=(all(run["profile"].get(k) == v for k, v in profile.items()) and
            run["route"] == 2147483646 and run["containerBits"] == 32 and run["workerUid"] >= 10000),
        nativeRate=all(run[key] == ref["rate"] for key in ("rate","requestedHz","startHz","activeHz","endHz")),
        referenceLength=(run["declaredFrames"] in (0, ref["frames"]) and
            all(run[key] == ref["frames"] for key in ("frames","position","usbFrames"))),
        decodedPcm=(run["source"] in ("PCM","FLAC") and run["bits"] in (16,24,32) and
            run["bits"] >= ref["sourceBits"] and run["sha256"] == sha and run["crc32"] == crc),
        completedUsbPcm32=run["usbSha256"] == ref["usbSha256"],
        fixedGain=run["fixedGain"],
        clockFeedback=(run["feedback"] > 0 and run["rejectedFeedback"] == run["timing"]["ignoredBeforeAudio"]
                       and run["timing"]["rejectedDuringAudio"] == 0),
        queueMaintained=0 < run["timing"]["maxGapMs"] < run["timing"]["depthMs"] == 40,
        packetTiming=(abs(run["packets"]/8000 - duration) < duration*.02 + .5 and
            abs(run["elapsedMs"] - run["packets"]/8) < 500),
        rendererComplete=run["rendererErrors"] == 0)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("reference", type=pathlib.Path)
    parser.add_argument("events", type=pathlib.Path)
    args = parser.parse_args()
    ref = json.loads(args.reference.read_text())
    try:
        run = capture(args.events.read_text().splitlines())
        checks = evaluate(ref, run)
    except (IndexError, KeyError, ValueError) as e:
        print(json.dumps({"verified": False, "error": str(e)}, indent=2))
        return 1
    ok = all(checks.values())
    scope = ref.get("scope", "whole track")
    print(json.dumps(dict(verified=ok, scope=scope, wholeTrackVerified=ok and scope=="whole track",
                          referenceStartFrame=ref.get("startFrame",0), boundary="Host PCM payload in completed USB OUT transfers",
                          checks=checks, measured=run), indent=2))
    return 0 if ok else 1


if __name__ == "__main__":
    raise SystemExit(main())
