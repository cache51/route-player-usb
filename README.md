<a href="https://cache51.github.io/route-player-usb/?from=readme"><img src="docs/assets/route-player.svg" width="76" alt="Route Player USB website"></a>

# Route Player USB · Roon playback on Android

<a href="https://github.com/cache51/route-player-usb/releases/download/v0.7.2/Route-Player-0.7.2.apk"><img src="docs/assets/download-apk.svg" width="224" height="56" alt="Download APK"></a>
<a href="https://paypal.me/NChan778"><img src="docs/assets/buy-me-a-coffee.svg" width="224" height="56" alt="Buy me a coffee"></a>

[Stable release 0.7.2](https://github.com/cache51/route-player-usb/releases/tag/v0.7.2) · Android 8.0+ · 6.5 MB · [Changelog](CHANGELOG.md)

**One APK supports both Roon and Lyrion Music Server (LMS).** [Set up Roon](#set-up-roon-playback) · [Set up LMS](LMS.md) · [Tune your headphones](EQ.md) · [Background playback](#background-playback)

**Use an Android phone or a Sony Walkman as a Roon zone for an external USB DAC.** Route Player receives audio from Roon Server over your local network. Its built-in USB audio driver sends integer PCM directly to a supported DAC, bypassing the Android mixer without root.

[Website and quick start](https://cache51.github.io/route-player-usb/?from=readme) · [Verify bit-perfect playback](#verify-bit-perfect-playback) · [Build from source](#build-from-source) · [MIT license](LICENSE)

> [!WARNING]
> **USB Direct can send full-level audio.** Disconnect headphones, speakers and downstream amplifiers during setup and verification. Before listening, stop playback and turn down your DAC or amplifier using its physical volume control. Android volume keys and Roon's slider cannot be relied on to reduce the level.

> [!IMPORTANT]
> **New in 0.7.2** · [Switch USB DACs](#switch-dacs) without setting up your Roon or LMS zone again. The name under the meter changes with the DAC. Allow access if Android asks, wait for **Ready**, then press **Play**.

**Buy me a coffee** is an optional, one-time [PayPal contribution](https://paypal.me/NChan778). Choose any amount to help me test more USB DACs and maintain the app. Every feature stays free. You can also [join for free on Patreon](https://www.patreon.com/RoutePlayerUSB).

## Watch the 30-second demo

Roon streams “Signal in Gold” to a Samsung Galaxy Z Fold7 running Route Player USB 0.5.1. A Questyle M18i receives the music over USB at the original 48 kHz. **All 1,440,000 stereo frames matched** in the phone’s completed USB transfers.

https://github.com/user-attachments/assets/7dcd33d5-78df-4988-b1cc-99ff0afc2ba8

[Watch with captions](https://cache51.github.io/route-player-usb/#demo) · [Open the MP4](https://cache51.github.io/route-player-usb/assets/route-player-usb.mp4) · [How the comparison works](#verify-bit-perfect-playback)

## Screenshots

### One zone, two DACs

<p align="center">
  <a href="docs/screenshots/dac-m18i.png"><img src="docs/screenshots/dac-m18i.png" width="30%" alt="Questyle M18i named under the 48 kHz USB meter"></a>
  <a href="docs/screenshots/dac-waiting.png"><img src="docs/screenshots/dac-waiting.png" width="30%" alt="USB output stopped while the Roon zone stays connected and waits for a DAC"></a>
  <a href="docs/screenshots/dac-sigma.png"><img src="docs/screenshots/dac-sigma.png" width="30%" alt="Questyle Sigma named under the meter and the same Roon zone ready for Play"></a>
</p>

**M18i playing → Waiting for a DAC → Sigma ready.** Unplugging stops the stream. USB Direct stays on, and audio stays off the phone speaker. These are captures of the 0.7.2 release APK on an emulator with simulated DAC and Roon states. See [Roon switching results on physical DACs](VERIFICATION.md#roon-dac-switching).

### First-time setup

<p align="center">
  <a href="docs/screenshots/home.png"><img src="docs/screenshots/home.png" width="30%" alt="Route Player home screen with USB Direct below the playback controls"></a>
  <a href="docs/screenshots/arm.png"><img src="docs/screenshots/arm.png" width="30%" alt="USB Direct dialog with the Roon Server IPv4 field and Arm USB button"></a>
  <a href="docs/screenshots/zone.png"><img src="docs/screenshots/zone.png" width="30%" alt="Route Player USB waiting for the external DAC"></a>
</p>

**1. Tap USB Direct** · **2. Enter your Roon Server address** · **3. Connect your DAC**

The last screen shows local setup with the server field blank. Tap a screenshot to enlarge it.

## Signal Path

<p align="center">
  <a href="docs/screenshots/signal-path.png"><img src="docs/screenshots/signal-path.png" width="30%" alt="USB Direct setup with the bypassed EQ stage expanded"></a>
  <a href="docs/screenshots/signal-path-sony.png"><img src="docs/screenshots/signal-path-sony.png" width="30%" alt="Walkman Direct details on a Sony NW-WM1ZM2"></a>
  <a href="docs/screenshots/EQ-phone.png"><img src="docs/screenshots/EQ-phone.png" width="30%" alt="Parametric EQ in bypass with a headphone preset ready to edit"></a>
</p>

Tap the **gold light** beside EQ, then tap a stage to expand it. The panel follows playback. The examples show USB setup on an emulator, the internal wired route on a physical Walkman and the EQ editor on an emulator.

| Indicator | What it tells you |
| --- | --- |
| Gold light | Opens Signal Path, even when idle. Look here for the incoming format, sample rate, USB slot width and audio class when available. |
| Gray EQ | The header reflects the saved bypass switch. In Signal Path, the gray stage means EQ is bypassed or unavailable on this route. You can still edit presets. |
| Gold EQ | EQ is enabled for USB music. Processing can change samples. Turn the DAC volume down before switching EQ off. |
| Green check and **Verified** | The decoded audio and completed USB payload matched a supplied full-track reference. The result belongs to that play only. |

**Diagnostics** includes the app build, device, last silent rate test and available transfer details. A matching sample rate or a passed silent check alone cannot establish bit-perfect music playback.

## Parametric EQ

<p>
  <img src="docs/screenshots/EQ-phone.png" width="30%" alt="Simple EQ controls with the E3 preset">
  <img src="docs/screenshots/EQ-channels.png" width="30%" alt="Advanced EQ with a left-channel peak selected">
  <img src="docs/screenshots/EQ-library.png" width="30%" alt="AutoEq search with four InEar ProPhile 8 options">
</p>

1. Tap **EQ** beside the gold light. New installations start with EQ bypassed. You can preview a curve and save a preset while bypassed.
2. Choose **AutoEq** to search 6,033 offline profiles or **Presets** for the Dan Clark Audio E3 and all four InEar ProPhile 8 switch combinations. Use **Import** for GraphWorks Equalizer APO text.
3. Use **Simple** to adjust bass, voices, treble and overall tone. **Advanced** adds independent channel controls, tilt, preamp, automatic headroom and parametric filters with no fixed band count. Active capacity depends on the device and sample rate.
4. Tap **Save** to name a tuning. Retrieve it in **My presets**. **Restore baseline** brings back your original AutoEq profile. Reduce the DAC volume before switching EQ on or off.

EQ applies to USB Direct music from Roon, LMS and local files. The Android shared and internal Walkman paths are unchanged. Roon’s Signal Path cannot show downstream EQ applied by Route Player. The screenshots above show the 0.7.1 editor on an Android emulator.

[EQ guide and import formats](EQ.md) · [M18i test results](VERIFICATION.md#sha-256-results)

## How it works

```text
Roon Remote ── controls ──▶ Roon Server
                                │
                          Wi-Fi / SlimProto
                                ▼
                    Route Player on Android
                     decode → integer PCM
                       optional USB EQ
                                │
                       USB Direct / UAC1 or UAC2
                                ▼
                          External DAC
```

Choose music in Roon on your computer, tablet, or the Android device itself. The Android device runs Route Player as a receiver. Roon Server streams to that receiver using its [Squeezebox compatibility feature](https://help.roonlabs.com/portal/en/kb/articles/squeezebox-setup). Roon Remote can run on a separate device. You do not need the Roon app on the USB host.

This is an independent, experimental software endpoint. Roon does not officially support software Squeezebox implementations. There is no RAAT integration, Roon Ready certification, ARC support, synchronized multiroom playback or gapless guarantee.

## Compatibility

| Component | Support in 0.7.2 |
| --- | --- |
| Android host | Android 8.0 or newer, with [USB host mode](https://developer.android.com/develop/connectivity/usb/host) for USB Direct. Both the OS and hardware must allow access to the DAC. |
| Devices used for playback | Samsung Galaxy Z Fold7 (`SM-F966U1`) and Sony Walkman `NW-WM1ZM2`. Other Android hosts are unverified. |
| External DAC | USB Audio Class 1 or 2 stereo PCM outputs on full-speed or high-speed USB. Route Player reads the active configuration and chooses a compatible audio interface without a vendor or product allowlist. |
| Roon stream | Stereo FLAC or integer PCM. The endpoint advertises up to 192 kHz. Roon Server may convert unsupported sources. |
| USB format | Stereo, signed little-endian PCM in 16-, packed 24- or 32-bit containers. Gain stays fixed with EQ off. Narrower samples are left-aligned with zero-filled low bits. |
| Local files | Stereo FLAC at 16 or 24 bits and integer PCM WAV at 16, 24 or 32 bits. |
| PCM rates accepted by the renderer | 44.1, 48, 88.2, 96, 176.4, 192, 352.8 and 384 kHz, subject to the DAC and input path. The last two are intended for local playback. |
| Outside the current scope | Native DSD, DoP, MQA decoding, multichannel playback, vendor-specific streaming, implicit feedback, USB Audio 3 and high-bandwidth endpoints requiring multiple transactions per microframe. |

### Tested DAC switching

The **Questyle M18i**, **GR2**, **iBasso DC-Elite** and **Questyle Sigma Pro** each passed on both the Samsung Galaxy Z Fold7 and Sony Walkman NW-WM1ZM2. In [all eight 0.7.2 tests](VERIFICATION.md#roon-dac-switching), the displayed DAC name updated and the same Roon zone stayed connected. After a swap, wait for **Ready** and press **Play**.

### DAC profiles

The parser tests use USB descriptors captured on Android. A matching profile shows which PCM interface the driver would select. Live playback also requires Android USB permission, working clock controls and successful data transfers.

| Captured device | USB ID | Preferred PCM setting | Maximum packet size |
| --- | --- | --- | --- |
| [Questyle Sigma](tests/fixtures/dac-20b1-307c.hex) | `20b1:307c` | Interface 1, alternate 2, PCM32 | 776 bytes |
| [Questyle M18i](tests/fixtures/dac-m18i.hex) | `20b1:307c` | Interface 1, alternate 1, PCM32 | 392 bytes |
| [iFi iDSD GR 2](tests/fixtures/dac-gr2.hex) | `20b1:3008` | Interface 1, alternate 1, PCM32 | 784 bytes |

**Hardware checks in 0.5.0** — On a Samsung Galaxy Z Fold7, the iFi iDSD GR 2 and Questyle M18i each completed a four-second 44.1 kHz, 16-bit silent FLAC over USB PCM32. Each delivered 176,400 stereo frames with matching source and USB silence checksums and zero underruns. The Sigma profile passed the descriptor tests. The [0.5.1 demo](#watch-the-30-second-demo) adds a full-track music check at 48 kHz on the M18i. The 0.5.0 GR 2 result covers the silent check only.

The two devices sharing an ID use different settings. Route Player checks the format, terminal, endpoint directions, capacity and synchronization mode for each setting. Asynchronous outputs require explicit feedback. Adaptive and synchronous outputs use the nominal sample cadence. A UAC2 clock must expose a readable source, either directly or through one selector. A fixed-rate UAC1 output without a frequency control uses its single advertised rate. In that case the log records `rateMode=fixed` and the rate is inferred from the descriptor.

The driver selects the widest supported precision that fits the track. If the DAC cannot accept the rate or all source bits, playback stops. With EQ off, there is no automatic resampling, loss of precision or fallback to the Android mixer while USB Direct is armed.

You can look up the DAC's vendor and product IDs in the USB hardware information on a computer. On Linux, use `lsusb`. On macOS, open **System Information → USB**. Product names alone can be ambiguous.

## Use Lyrion Music Server (LMS)

Choose **USB Direct → LMS** for an external DAC or **Roon / LMS → LMS** for the phone output. No Roon account is needed. See [LMS setup and test results](LMS.md) for the fixed-volume setting and output limits.

## Set up Roon playback

### 1. Install the app

1. Download [Route-Player-0.7.2.apk](https://github.com/cache51/route-player-usb/releases/download/v0.7.2/Route-Player-0.7.2.apk) from the GitHub release or [build it from source](#build-from-source). The release includes [SHA-256 checksums](https://github.com/cache51/route-player-usb/releases/download/v0.7.2/SHA256SUMS). The application ID is `dev.routelab.direct`.
2. Open the APK on Android and follow the installation prompt. If you enable installation from this file source, you can turn that permission off after installation.
3. Launch **Route Player**. Seeing **Silent reference** and 44.1 kHz initially is normal. The initial selection contains four seconds of silence.

**Upgrading** · Version 0.7.2 (build 26) uses the same development signing certificate as 0.7.1. If you tried the earlier 0.7.2 build 25, install this APK to get the DAC name display. Install it over your current copy to retain saved presets and settings. A differently signed build cannot update it in place. The new version appears under **Signal Path → Diagnostics**.

Scroll below the player controls for **Check for updates** and **Buy me a coffee**. Both are optional. [Release source](https://github.com/cache51/route-player-usb/tree/v0.7.2) · [Earlier releases](https://github.com/cache51/route-player-usb/releases)

### 2. Prepare Roon Server

1. Put the Android device and Roon Server on the same trusted IPv4 subnet. Avoid guest networks that isolate devices from one another.
2. In Roon, open **Settings → General** and note the server's IPv4 address. Use the server address, even if you control it from a different computer or phone.
3. Under **Settings → Setup**, enable **Squeezebox Support**. If another Logitech Media Server is competing for players, see [Roon's setup guide](https://help.roonlabs.com/portal/en/kb/articles/squeezebox-setup).

### 3. Connect Android to the DAC

1. Pause other music apps and disconnect downstream audio equipment.
2. In Route Player, tap **USB Direct** and select **Roon**. Enter the server's IPv4 address and tap **Arm USB**. Leaving the address blank selects local playback.
3. Connect the DAC to the Android device using a USB data cable. Approve USB access for **Route Player**. Connect one USB audio output at a time. Select USB audio mode on the DAC if it has an input selector.
4. Wait for the four-second silence check at 44.1 kHz. If the DAC reports this rate is unavailable, the app retries the check at 48 kHz. It verifies the selected rate, feedback where required, completed transfers and silence checksums before allowing music. Wait for **Ready** or the connected receiver message.

You can arm the zone before connecting the DAC. While the screen shows **Waiting for USB DAC**, you can set up the zone in Roon. Playback becomes available once the DAC passes the check.

**Walkman owners** should leave Sony's built-in [USB-DAC input mode](https://helpguide.sony.net/dmp/nwwm1m2/v1/en/contents/TP1000460962.html) off. For this setup the Walkman hosts an external DAC and sends audio out through USB.

<details>
<summary>See Route Player on a physical Sony NW-WM1ZM2</summary>

<p><img src="docs/screenshots/walkman.png" width="270" alt="Sony NW-WM1ZM2 running Route Player with its headphone jack unplugged and the gold Signal Path light next to EQ"></p>

The initial headphone prompt applies to the Walkman’s internal wired route. Scroll down if necessary and tap <strong>USB Direct</strong> to start the external DAC path.
</details>

### 4. Enable and select the USB zone

1. In Roon, open **Settings → Audio**. Scroll to **Squeezebox** and find **Route Player USB** at the Android device's address.
2. Click **Enable**. Give the zone a memorable name. If you have two devices, configure one at a time and use names such as **Phone USB** and **Walkman USB**.
3. Open the zone's **Device setup** and choose **Fixed volume**. Save the change.
4. Select the newly enabled zone in Roon's output picker. The built-in Android zone, **Walkman Direct** and the USB endpoint are separate paths.

For a sample-for-sample comparison, use these settings on the selected USB zone.

| Setting | Value |
| --- | --- |
| Route Player USB equalizer | Off for the entire track |
| Volume control | Fixed volume |
| Volume leveling | Off |
| Crossfade | 0 seconds |
| MUSE headroom, sample-rate conversion, EQ, crossfeed and other filters | Disabled |
| Resync delay | 0 ms for the checksum test |
| Roon Radio, repeat and automatic continuation | Off for the single-track test |

### 5. Start playback

Play a local stereo FLAC from Roon. Route Player should show a **green USB meter**, an advancing time counter and the source rate, for example **44.1 kHz · PCM32**. Compare that rate with the DAC display if it has one.

A 16-bit source in a 32-bit USB container is expected. For example, `0x1234` becomes `0x12340000`. The original sample value is preserved at the same relative amplitude. Neither the green meter nor matching rate indicators alone establish sample equality.

- Control play, pause and track selection in Roon. Tap the gold light in Route Player to inspect **Signal Path**.
- **End zone** disconnects the receiver. A checked DAC can then be used for local files.
- **End USB Direct** closes the USB session. Check the default output before playing anything else. On a phone it may be the speaker.
- To change DACs, leave the zone and USB Direct on. Follow [Switch DACs](#switch-dacs).
- End the receiver when finished to avoid keeping the device awake unnecessarily.

### Switch DACs

Leave **USB Direct** on. Pause music and turn down the new DAC before switching. Unplug the old DAC and connect the new one. The active Roon or LMS zone stays connected while the app waits. Local files work too.

1. Allow USB access if Android asks. If Android offers **Always** for Route Player, choosing it can save a prompt next time. A [temporary Android grant](https://developer.android.com/reference/android/hardware/usb/UsbManager#requestPermission(android.hardware.usb.UsbDevice,%20android.app.PendingIntent)) expires on unplug.
2. Wait for **Ready**. Every attachment gets a fresh silent check. If you declined access or the check failed, tap [**Retry USB**](docs/screenshots/dac-retry.png) with the DAC still connected.
3. Check the hardware volume and EQ, then press **Play** in your controller or Route Player. Unplugging stops the current stream and clears its verification result. USB Direct never redirects that stream to the speaker.

The line under the meter shows the host and the name reported by the connected DAC, for example **NW-WM1ZM2 / Questyle M18i**. Missing or generic names fall back to USB IDs.

Route Player remembers successful models locally by USB vendor and product ID. DACs with the same IDs share a model entry, including EQ settings and eight-rate test results. This applies to the Questyle M18i and Sigma in our test profiles. Their reported names can still differ. No serial number is saved. A familiar model still needs Android access.

EQ stays shared unless you enable **Remember EQ by DAC model** when arming USB. In that mode, each new model starts with EQ bypassed. Returning models restore their own EQ settings. Named presets remain available across models.

**End USB Direct** finishes the session. Start a new session after ending it or if Android closes the service.

## Background playback

Once the USB meter turns green, you can switch apps or turn off the screen. Leave the Route Player service running. **Keep USB music playing during notifications** is on by default. You can still hear alerts on the phone. Turn the switch off if you prefer music to pause for these alerts.

Calls, alarms and another app starting media can still interrupt playback. Route Player resumes a temporary hold when Android returns audio focus, unless you paused or stopped the stream. If another player takes permanent focus, press Play in Roon or LMS to restart.

On Samsung phones, USB Direct plays a separate silent Android track during active playback so the system can recognize the session. The music still goes straight to the DAC. If switching apps interrupts playback, check **Settings → Apps → Route Player → Battery → Allow background usage → Unrestricted**. This may increase battery use.

Network playback queues up to 256 ms of USB audio where supported. Longer stalls can still cause a gap. Route Player waits for fresh feedback from asynchronous DACs before resuming and reports underruns. A play with an underrun cannot pass the uninterrupted playback check.

## Verify bit-perfect playback

Roon's Signal Path describes what the server sends. A DAC's display can confirm its selected rate. The included verifier answers a more specific question. **Did all decoded music samples, in order, match the original file all the way to the Android host's completed USB output buffers?**

The driver checks each USB output packet's completion status and actual byte count. It computes one SHA-256 digest for the decoded stream and a second for the music bytes in completed USB buffers. Startup silence and final packet padding are excluded. The verifier compares both representations with independent FLAC and FFmpeg decodes of your original file.

### Compare a track on Android

1. Use an original, non-silent stereo FLAC (16 or 24 bit). On a computer with Python 3, FLAC and FFmpeg, run this command from the [source checkout](https://github.com/cache51/route-player-usb/tree/v0.7.2).

   ```sh
   python3 tools/usb_reference.py "/path/to/original.flac" > reference.json
   ```

2. Copy `reference.json` to the Android device before connecting the DAC. Keep the DAC outputs disconnected for testing. Disable Route Player EQ, server DSP, leveling and crossfade. Use fixed gain.
3. Play the same complete track through **USB Direct** without seeking. Queue just that track so the next play cannot replace its result.
4. With the DAC still connected, tap the gold light, choose **Compare reference…** and open the JSON file. The app compares locally. A match shows **Verified**. Open **View test record** for the hashes.

The comparison needs a completed transfer without EQ or underruns. A silent check or an excerpt cannot qualify. It compares sample data at the Android USB host. For additional checks on clock feedback, gain and timing, use the desktop verifier below.

### Recorded hardware tests

**Full-track results for the 0.7.0 EQ release** · On the Galaxy Z Fold7 and Sony NW-WM1ZM2 with the Questyle M18i, all 1,440,000 stereo frames of a 16-bit, 48 kHz FLAC matched with EQ off. With EQ on, each processed stream matched its expected filter output with zero clipped samples. The hardware tests used 0.7.0-beta1. The native libraries in stable 0.7.0 are byte-identical. [Read the method and SHA-256 results](VERIFICATION.md#sha-256-results).

**Full-track result in 0.5.1** — On the Galaxy Z Fold7 and Questyle M18i, the original 16-bit, 48 kHz stereo FLAC matched the decoded audio. The M18i used 32-bit slots, so the independent reference placed the source bits in the high 16 bits and zero-filled the low 16. The reference and the completed USB audio bytes had the same SHA-256 digest, `595e366d5e0e84e4b74c3d67b4ad9ed7f48aa391a6e4a2688dbaeaac93746b42`. All 11 checks passed. The MP4 uses an AAC soundtrack made from the source music. The comparison used the original FLAC.

**Earlier playback checks** — USB playback was reported working on both the Samsung and the Walkman before 0.5.0. On the Samsung, a 44.1 kHz, 16-bit excerpt matched for all 519,204 stereo frames (11.773 seconds), including 4,153,632 bytes of USB PCM32. A separate 24-bit/96 kHz stream confirmed rate switching. The excerpt establishes a match only for that section.

**Where the evidence ends** — USB completion is a host-side observation. It cannot verify the DAC's internal processing, its analog output or Sony's S-Master HX signal path. This project does not use a USB protocol analyzer or digital loopback.

### Run your own full-track comparison

Use a local, non-silent stereo FLAC with a valid STREAMINFO MD5 and a known frame count. You need the exact same file on the verification computer and in Roon or LMS. A streaming-service edition with the same title may have different samples.

1. Use the verifier from the same source revision as your app. Install Python 3.9+, `flac`, `metaflac`, `ffmpeg` and Android platform-tools (`adb`).
2. Select the USB zone. Confirm **USB Direct · EQ bypassed** before starting. Any active EQ during a play disqualifies it, including a flat EQ. Play **one track from 0:00 to the end**, without seeking, pausing, changing DSP or starting another track. Use a queue you can change. Wait for **Stream complete**.
3. Unplug the DAC and reconnect the Android device to the computer. Unlock the device and authorize USB debugging on a trusted computer for log retrieval. Run `adb devices -l` to confirm the connection.
4. In the repository root run the following command for the Samsung or Walkman models listed above.

```sh
python3 tools/usb_compare_devices.py "/path/to/original.flac"
```

On macOS you can also run **Verify USB Direct.command** and drag the original FLAC into its prompt. The script reads the latest session from each supported connected device and saves separate, timestamped results under `reports/usb-runs/`. Check the displayed playback start time. Repeat the same procedure with the same DAC and file on your second device.

For any other host, or to inspect the steps individually, use the manual method. With several devices connected, substitute `adb -s SERIAL` for `adb` in the retrieval command.

```sh
mkdir -p reports/manual
python3 tools/usb_reference.py "/path/to/original.flac" > reports/manual/reference.json
adb exec-out cat /sdcard/Android/data/dev.routelab.direct/files/usb-events.log > reports/manual/events.log
python3 tools/verify_usb.py reports/manual/reference.json reports/manual/events.log
```

Look for **PASS — full track matched** or `"wholeTrackVerified": true`. The verifier checks the preflight and server stream, gain, frame count, input and USB hashes, device profile, clock, feedback and transfer timing. A missing or interrupted stream cannot pass. Disable USB debugging afterwards if you no longer need it.

## Other playback modes

| Goal | How to start | What to expect |
| --- | --- | --- |
| Local playback on the external DAC | **USB Direct** → clear the server field → **Arm USB** → allow access → **Open file** | Direct PCM output after the silence check. The app stages a single file up to 2 GiB in its private cache. |
| Roon to the Walkman's headphone jack | Leave USB Direct off, connect wired headphones and tap **Roon / LMS → Roon** | **Walkman Direct** on the NW-WM1ZM2 running Android 11, firmware 1.09.00, ARM64. Uses an experimental, firmware-specific AudioTrack interface. |
| Roon to a regular Android media output | Leave USB Direct off and tap **Roon / LMS → Roon** on an ordinary Android phone | **Route Player** follows the Android media route. Shared AAudio can mix or resample audio. |
| Local playback through the default route | **Open file** → **Play** | The meter shows **DIRECT** for the guarded Sony route or **SHARED** for Android media. |
| Silent rate sweep | End any active zone. For USB Direct, clear the server field, arm USB, wait for **Ready** and tap **Test 8 rates** | Replaces the local selection with silent tests. **Signal Path → Diagnostics** shows the last completed sweep. A rate sweep cannot verify music samples. |

## Troubleshooting

| Symptom | What to check |
| --- | --- |
| USB zone missing in Roon | Enter the correct Roon Server IPv4 address in **USB Direct**. Confirm Squeezebox Support, then look under **Settings → Audio** before checking the zone picker. Enable the device once. |
| Zone visible but playback never begins | Check the phone for the USB permission prompt or an error in the silence check. Confirm the USB zone has Fixed volume. |
| Stuck waiting for a DAC | Check USB audio mode, USB host support, a data-capable cable and adequate DAC power. Close other apps that may hold the device. |
| Descriptor mismatch or clock rejected | Check the version under **Signal Path → Diagnostics**. Upgrade from 0.4.1. If a DAC rejects a format, try a stereo PCM file at a rate the DAC supports. Record the model and USB identifiers before filing an issue. |
| Meter says SHARED or DIRECT | Stop the current zone and start **USB Direct**. Select the Squeezebox USB zone in Roon and look for **USB** on the meter. |
| USB playback stops | After unplugging, [connect the next DAC](#switch-dacs), wait for Ready and press Play. If another app took audio focus, pause that app and press Play in your controller. See [background playback](#background-playback). |
| Checksum fails | Confirm EQ was off for the whole play. Check for resampling, DSP, volume leveling, a different master, a seek, a partial play or a second track in the log. A rate match by itself is insufficient. |

## Privacy and network use

The [website](https://cache51.github.io/route-player-usb/?from=readme#download) counts each browser once when the page becomes visible. It saves a random ID and the first link source in local storage. The counter keeps a hash of the ID, a source category and any verified versions. It does not store IP addresses, full URLs or browsing history. Hosting providers may process network metadata.

**Download & count once** is optional. The browser checks the APK size and SHA-256 before sending a one-use receipt with its ID and source. Receipts expire after 15 minutes and are deleted on use or during cleanup. Each version counts once per browser. For website conversion, a browser with any verified version counts once across all versions. These figures estimate browser activity. Separate profiles or cleared storage can add counts.

Use **Exclude this browser** on the website to opt out and remove visits and verified transfers linked to the current ID. The site also skips counting when Do Not Track or Global Privacy Control is enabled. The APK button above and direct GitHub downloads bypass the website counter. GitHub reports separate totals that include repeats. The Android app does not contact the counter.

**Check for updates** requests the latest public release metadata from GitHub only when tapped. It sends no playback data, device identifier or installed version. The comparison happens locally. There is no automatic download or installation. Both 0.7.0 APKs share one browser count per profile. The optional support link opens the website. PayPal and Patreon receive visits only if you choose their links.

AutoEq search works locally. Opening the catalog can refresh its recommendation list from GitHub once a day. Selecting a profile can request that model’s filter file. A manual refresh can also trigger requests. GitHub receives the requested paths. Search text, custom presets and saved names stay on the device. [Offline use and backups](EQ.md#browse-autoeq-and-keep-your-own-settings).

Use a trusted LAN. SlimProto control and the HTTP audio stream are unencrypted. The app connects to the chosen server on TCP port 3483 and a stream port provided by that server. It saves the last server address and a random local player identity for each zone type. It needs no Roon account credentials, microphone, root privileges or broad storage access.

The app uses a foreground playback service and wake lock. It records USB session timestamps, audio formats, transport events, counters and hashes in its app-specific files directory. Network audio is streamed through a private pipe. The verifier's local reports can contain file names and device details. Review and redact logs before sharing. Keep personal music, server addresses, device serial numbers and keys out of issues.

## Build from source

The tested build host is macOS with JDK 17, Android SDK Platform 34, Build Tools 34.0.0 and NDK 28.2.13676358. The build script also selects the Linux x86-64 NDK toolchain on Linux. That host path has not been tested on hardware. The Gradle 8.14.4 wrapper is included.

```sh
git clone https://github.com/cache51/route-player-usb.git
cd route-player-usb
export ANDROID_HOME="$HOME/Library/Android/sdk"   # adjust for your SDK
export JAVA_HOME=$(/usr/libexec/java_home -v 17) # macOS
"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" \
  "platforms;android-34" "build-tools;34.0.0" "ndk;28.2.13676358" "platform-tools"
./gradlew :app:assembleRelease :app:lintRelease
```

The APK is written to `app/build/outputs/apk/release/app-release.apk`. It includes arm64-v8a, armeabi-v7a, x86 and x86_64. The release build is non-debuggable and uses the developer's local SDK debug keystore for sideloading. No signing keys are in this repository. Use your own managed signing configuration for production distribution.

The offline catalog is checked in. Building the app requires no AutoEq download. To regenerate it, check out the [recorded AutoEq revision](app/src/main/assets/autoeq/SOURCE.txt) and run `python3 tools/bundle_autoeq.py /path/to/AutoEq`. Review the resulting assets and run the host tests before packaging.

### Run the host tests

Use a C++17 compiler, zlib development headers, a JDK 17 toolchain, Python 3.9+, FLAC tools and FFmpeg.

```sh
python3 -m unittest discover -s tests -v
```

Tests cover EQ processing and integer bypass, preset import and persistence, decoding and seeking, HTTP framing, stream conversion, three captured DAC profiles, synthetic USB Audio 1 settings, clock feedback, PCM widths and packet boundaries and negative controls for the verifier. The verification tests use synthetic protocol events. They do not play audio or prove hardware compatibility.

## Driver implementation

- [USB session and permission](app/src/main/java/dev/routelab/direct/UsbRoute.java) — Android opens the authorized USB device. The app hands the file descriptor to its own native renderer using a local socket with a peer UID check.
- [USB transport](native/usb_direct.hpp) — the renderer configures the selected clock or UAC1 endpoint, queues isochronous USBFS transfers and checks packet completion.
- [Descriptor selection](native/usb_profile.hpp) — matches stereo PCM settings to their audio function and clock, excludes raw DSD and selects the output and feedback endpoints.
- [PCM packing and packet timing](native/usb_pcm.hpp) — asynchronous feedback adjusts packet boundaries without interpolating sample values. The driver rejects an unsupported profile before streaming.
- [Roon receiver](app/src/main/java/dev/routelab/direct/SlimClient.java) — handles SlimProto control, HTTP stream framing and fixed-gain checks.
- [Parametric EQ](native/peq.hpp) and [preset handling](app/src/main/java/dev/routelab/direct/Peq.java) support USB Direct processing with a separate bypass path.
- [Verification](tools/verify_usb.py) — compares recorded measurements with the independent reference and reports each check separately.

When proposing another DAC profile, include sanitized descriptors, the DAC model, firmware version and clock behavior. Match the terminal, alternate setting, channel count, sample layout and feedback endpoint. A vendor/product ID alone cannot describe a safe route.

## License

Original Route Player code and documentation are available under the [MIT License](LICENSE). See [third-party notices](THIRD_PARTY_NOTICES.md) for AutoEq data, decoder, hashing, runtime and build-tool licenses. This independent project is unaffiliated with Roon, Sony and Samsung.
