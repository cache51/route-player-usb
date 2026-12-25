"""Collect the latest Route Player run on each attached device. Read-only on Android."""
import datetime
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys

from verify_usb import capture, evaluate

ROOT = Path(__file__).resolve().parents[1]
RUNS = ROOT / "reports" / "usb-runs"
MODELS = {"NW_WM1ZM2": "NW-WM1ZM2", "SM_F966U1": "SM-F966U1"}
LOG = "/sdcard/Android/data/dev.routelab.direct/files/usb-events.log"


def inspect_log(raw, reference):
    if reference.get("scope", "whole track") != "whole track" or reference.get("startFrame", 0):
        raise ValueError("Choose a whole-file reference.")
    lines = raw.splitlines()
    latest = max((i for i, line in enumerate(lines) if " ARM v" in line), default=0)
    lines = lines[latest:]
    starts = [line.partition(" ")[0] for line in lines if " ZONE Transport s" in line]
    info = {"wholeTrackVerified": False, "lastStartMs": starts[-1] if starts else None,
            "boundary": "Music PCM in completed host USB OUT transfers"}
    try:
        run = capture(lines)
        checks = evaluate(reference, run)
        info.update(wholeTrackVerified=all(checks.values()), measured=run, checks=checks)
    except (IndexError, KeyError, ValueError) as exc:
        info["reason"] = str(exc)
        info["recentEvents"] = lines[-5:]
    return info


def targets(devices):
    for line in devices.splitlines():
        fields = line.split()
        if len(fields) < 2 or fields[1] != "device":
            continue
        attrs = dict(item.split(":",1) for item in fields[2:] if ":" in item)
        model = MODELS.get(attrs.get("model"))
        tid = attrs.get("transport_id", "")
        if model and tid.isdecimal():
            yield tid, model


def read_adb(adb, *args):
    result = subprocess.run([adb, *args], stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                            encoding="utf-8", errors="replace", timeout=20, check=False)
    if result.returncode:
        raise RuntimeError(result.stderr.strip() or result.stdout.strip() or "USB connection lost.")
    return result.stdout


def store_run(folder, model, text, ref, label):
    report = inspect_log(text, ref)
    report.update(device=model, referenceName=label, reference=ref,
                  logSha256=hashlib.sha256(text.encode()).hexdigest())
    stamp = datetime.datetime.now().strftime("%Y%m%d-%H%M%S-%f")
    dest = folder / model / stamp
    dest.mkdir(parents=True, exist_ok=False)
    (dest / "events.log").write_text(text, encoding="utf-8")
    (dest / "result.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    return report, dest


def describe(report):
    print("PASS — full track matched" if report["wholeTrackVerified"] else "NO FULL MATCH")
    stamp = report.get("lastStartMs")
    if stamp and stamp.isdigit():
        server = report.get("measured", {}).get("server", "SlimProto")
        print(server, "play started", datetime.datetime.fromtimestamp(int(stamp)/1000).isoformat(sep=" ", timespec="seconds"))
    if "reason" in report:
        print(report["reason"])
        print("Check USB Direct, the selected server player and the last playback before trying again.")
        for line in report["recentEvents"]:
            print(" ", line)
        return
    run = report["measured"]
    ref = report["reference"]
    if run["profile"].get("rateMode") == "fixed":
        print(f"Fixed USB descriptor rate      {run['startHz']:,} Hz")
    else:
        print(f"USB clock at start and finish   {run['startHz']:,} Hz / {run['endHz']:,} Hz")
    print(f"Music frames completed         {run['usbFrames']:,} of {ref['frames']:,}")
    print(f"USB PCM{run['containerBits']} SHA-256              " + run["usbSha256"])
    failed = [k for k, ok in report["checks"].items() if not ok]
    if failed:
        print("Checks to review — " + ", ".join(failed))
        if not report["checks"]["referenceLength"]:
            print("Use the exact local track from 0:00 to the end without seeking, then reconnect.")
        if not report["checks"]["fixedGain"]:
            print("Choose fixed output for the USB player in LMS or Fixed Volume in Roon.")


def main():
    sdk = Path(os.environ.get("ANDROID_HOME", str(Path.home() / "Library/Android/sdk")))
    adb = sdk / "platform-tools/adb"
    if not adb.is_file():
        adb = shutil.which("adb")
    if not adb:
        raise RuntimeError("Android SDK platform-tools not found.")
    from usb_reference import usb_reference
    if len(sys.argv) != 2 or not Path(sys.argv[1]).is_file():
        raise ValueError("Supply the original local stereo FLAC as the only argument.")
    label = Path(sys.argv[1]).name
    ref = usb_reference(str(Path(sys.argv[1]).resolve()))
    print("Route Player   /   USB Direct")
    print("Reference —", label)
    print(f"{ref['rate']:,} Hz  ·  {ref['sourceBits']}-bit  ·  {ref['frames']:,} stereo frames")
    print("This checks the last saved play on each connected device. Check the start time.")
    connected = list(targets(read_adb(adb, "devices", "-l")))
    if not connected:
        print("Connect the unlocked Samsung or Walkman to this computer and allow USB debugging, then run again.")
        return 2
    success = True
    for tid, model in connected:
        print("\n" + model)
        try:
            def device(*args):
                return read_adb(adb, "-t", tid, *args)
            if device("shell", "getprop", "ro.product.model").strip() != model:
                raise RuntimeError("Device changed during collection. Reconnect and try again.")
            text = device("exec-out", "cat", LOG)
            if not text.strip() or " ARM v" not in text:
                raise RuntimeError("No Route Player USB session found. Run USB Direct first.")
            report, dest = store_run(RUNS, model, text, ref, label)
            describe(report)
            print("Saved", dest)
            success &= report["wholeTrackVerified"]
        except (OSError, RuntimeError, subprocess.TimeoutExpired, ValueError) as exc:
            print("Could not collect a complete result.", exc)
            success = False
    print("\nVerification ends at completed USB transfers on the host. DAC internals are unmeasured.")
    return 0 if success else 1


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (OSError, RuntimeError, ValueError, subprocess.TimeoutExpired) as exc:
        print("Unable to check the run.", exc)
        sys.exit(2)
