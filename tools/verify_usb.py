"""Check one uninterrupted Roon or LMS play against independent FLAC source and USB hashes."""
import argparse
import json
import pathlib
import re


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
    attached = last("ATTACH ")
    device = events[attached][1].split()[1]
    preflight = last("SILENCE_OK USBPROOF ")
    connected = last("STATE Connected")
    connection = events[connected][1]
    server = next((name for name in ("LMS", "Roon") if connection.endswith(" in " + name)), "SlimProto")
    rate, frames = map(int, events[preflight][1].split()[2:4])
    if not (rate in (44100, 48000) and frames == rate*4 and
            attached < last("AUTHORIZED") < preflight < start
            and connected < start):
        raise ValueError("Missing an ordered DAC preflight and server connection")
    # The first gain can reach the audit log before the main thread posts
    # Connected. For a reconnect require fresh evidence after the new status.
    reconnect = any(text.startswith("STATE Connected") for _, text in events[:connected])
    vol = [text for _, text in events[connected if reconnect else 0:start]
           if text.startswith("ZONE Volume adjust=")]
    events = events[start:]
    end = last("DONE ")
    events = events[:end+1]
    if any(text.startswith("USBDSP ") for _, text in events):
        raise ValueError("Parametric EQ processed this track. Turn EQ off and restart from the beginning.")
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
    _, claim = one("CLAIM audio=")
    _, info = one("INFO ")
    _, setup = one("UACTRACE ")
    profile = dict(item.split("=") for item in setup[1:])
    expected = f"audio={profile.get('control', '0')},{profile['interface']}"
    if claim[1] != expected or profile['profile'] != device:
        raise ValueError("Attached DAC or claimed USB interfaces changed")
    _, clock = one("UACCLOCK ")
    begin, route = one("USB ")
    finish, stats = one("USBPROOF ")
    _, timing = one("UACTIMING ")
    timing = dict((k, int(v)) for k,v in (item.split("=") for item in timing[1:]))
    _, digest = one("SHA256 ")
    _, done = one("DONE ")
    gains = vol[-1:] + [text for _, text in events if text.startswith("ZONE Volume adjust=")]
    return dict(server=server, fixedGain=bool(vol) and all(v.startswith("ZONE Volume adjust=0 ") for v in gains),
                timing=timing, source=info[1], rate=int(info[2]), bits=int(info[3]), declaredFrames=int(info[4]),
                profile=profile,
                beforeHz=int(clock[1]), requestedHz=int(clock[2]), startHz=int(clock[3]),
                activeHz=int(route[2]), containerBits=int(route[3]), route=int(route[4]),
                workerUid=int(route[6]), endHz=int(stats[1]), usbFrames=int(stats[2]),
                packets=int(stats[3]), feedback=int(stats[4]), rejectedFeedback=int(stats[5]),
                usbSha256=stats[6], sha256=digest[1], frames=int(done[1]), crc32=done[2],
                position=int(done[3]), rendererErrors=int(done[4]), elapsedMs=finish-begin)


def compatible(run):
    p = run["profile"]
    if "uac" not in p:
        # Historical logs only identify the original PCM32 alternate.
        legacy = dict(profile="20b1:307c", clock="41", selector="40", interface="1",
                      alt="2", out="01", feedback="81", speed="3")
        return run["containerBits"] == 32 and all(p.get(k) == v for k,v in legacy.items())
    out, fb = int(p["out"],16), int(p["feedback"],16)
    slot, precision, ticks = int(p["slot"]), int(p["bits"]), int(p["ticks"])
    async_out = p["sync"] == "1"
    clock = (p["uac"] == "2" and p["rateMode"] == "clock" and 1 <= int(p["clock"]) <= 255
             or p["uac"] == "1" and p["rateMode"] in ("fixed","endpoint") and p["clock"] == "0")
    return (bool(re.fullmatch(r"[0-9a-f]{4}:[0-9a-f]{4}", p["profile"])) and clock
            and 1 <= int(p["config"]) <= 255 and 1 <= int(p["alt"]) <= 255
            and 0 <= int(p["interface"]) <= 255 and 0 <= int(p["control"]) <= 255
            and p["control"] != p["interface"] and 1 <= out <= 15
            and (async_out and 129 <= fb <= 143 or p["sync"] in ("2","3") and fb == 0)
            and slot in (2,3,4) and run["containerBits"] == slot*8
            and run["bits"] <= precision <= slot*8
            and (p["speed"] == "3" and ticks in (1000,2000,4000,8000)
                 or p["speed"] == "2" and ticks == 1000)
            and ((run["rate"]+ticks-1)//ticks)*slot*2 <= int(p["maxPacket"]) <= 1024)


def evaluate(ref, run):
    p = run["profile"]
    ticks = int(p.get("ticks", 8000))
    feedback_required = p.get("sync","1") == "1"
    usb_digest = {16:ref["sha256"], 24:ref.get("usb24Sha256"), 32:ref["usbSha256"]}.get(run["containerBits"])
    wider = run["bits"] > 16 and ref["sourceBits"] == 16
    sha = ref["usbSha256"] if wider else ref["sha256"]
    crc = ref["usbCrc32"] if wider else ref["crc32"]
    duration = ref["frames"] / ref["rate"]
    # Legacy renderers always primed ten 4 ms requests. New network streams
    # report the depth actually admitted by the controller, up to 64 requests.
    timing = run["timing"]
    depth, target = timing["depthMs"], timing.get("targetMs", 40)
    return dict(
        independentNonSilentSource=(ref["channels"] == 2 and ref["nonZeroSamples"] > 0 and
            ref["ffmpegMatches"] and ref["flacMd5Verified"] and ref["usbBytes"] == 8*ref["frames"]),
        usbAudioInterface=(compatible(run) and
            run["route"] == 2147483646 and run["workerUid"] >= 10000),
        nativeRate=all(run[key] == ref["rate"] for key in ("rate","requestedHz","startHz","activeHz","endHz")),
        referenceLength=(run["declaredFrames"] in (0, ref["frames"]) and
            all(run[key] == ref["frames"] for key in ("frames","position","usbFrames"))),
        decodedPcm=(run["source"] in ("PCM","FLAC") and run["bits"] in (16,24,32) and
            run["bits"] >= ref["sourceBits"] and run["sha256"] == sha and run["crc32"] == crc),
        completedUsbPcm=usb_digest is not None and run["usbSha256"] == usb_digest,
        fixedGain=run["fixedGain"],
        clockFeedback=((run["feedback"] > 0 if feedback_required else run["feedback"] == run["rejectedFeedback"] == 0) and run["rejectedFeedback"] == run["timing"]["ignoredBeforeAudio"]
                       and run["timing"]["rejectedDuringAudio"] == 0),
        queueMaintained=(target in (40, 256) and 40 <= depth <= target and depth % 4 == 0
                         and 0 < timing["maxGapMs"] < depth),
        packetTiming=(ticks > 0 and abs(run["packets"]/ticks - duration) < duration*.02 + .5 and
            abs(run["elapsedMs"] - run["packets"]*1000/ticks) < 500),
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
