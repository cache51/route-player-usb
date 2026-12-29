# Route Player USB with Lyrion Music Server

Version **0.7.2** connects to Lyrion Music Server (formerly Logitech Media Server) over [SlimProto](https://lyrion.org/reference/slimproto-protocol/). Choose music in LMS or an LMS controller. The Android app acts as the player. No Roon account, Roon Server or root access is required.

Install the [0.7.2 APK](https://github.com/cache51/route-player-usb/releases/download/v0.7.2/Route-Player-0.7.2.apk) on Android 8 or newer, or [build this revision from source](README.md#build-from-source). The 0.7.2 release includes both Roon and LMS. It uses the same application ID and development signing certificate as the project's 0.5.1 APK.

## Connect a player

Put Android and LMS on the same trusted IPv4 subnet. Use the server's numeric address, for example `192.168.1.20`. Omit the protocol, port and path. The app connects to TCP 3483 and fetches audio from the same host on the port LMS supplies. No discovery or internet port forwarding is needed.

**Turn down the hardware volume first. USB Direct can send full-level audio. Disconnect headphones, speakers and amplifiers during setup.**

| Output | Android controls | Player in LMS |
| --- | --- | --- |
| External USB DAC | **USB Direct → LMS**, enter the address, then **Arm USB**. Connect the DAC, allow USB access and wait for the silent check to finish. | **Route Player USB** |
| Phone output | **Roon / LMS → LMS**, enter the address, then **Connect**. Check Android's media output before playing. | **Route Player** |
| Supported Sony Walkman wired output | Plug in wired headphones, keep them off your ears, then use **Roon / LMS → LMS** and **Connect**. | **Walkman Direct** |

1. In LMS select the player from the last column. Open **Settings → Player → Audio → Volume Control**, choose **Output level is fixed at 100%** and apply the change. Repeat for each output you use. Moving the variable volume slider to 100% will still block playback.
2. Start with a local stereo FLAC. Check the output and sample rate by tapping the gold **Signal Path** light beside EQ. For USB Direct, wait for the **USB** meter. Use a physical volume control for listening.
3. To switch servers, end the current zone. Reopen the connection dialog and choose the other server. The app remembers Roon and LMS separately. Leaving the address blank in **USB Direct** selects local playback.

**Changing just the DAC?** Leave the zone and USB Direct on. Plug in the next DAC, grant access if asked and wait for its name and **Ready**. Check the DAC volume before pressing Play in LMS. [Switch DACs](README.md#switch-dacs)

If the player is missing, check the IP, guest Wi-Fi isolation and access to the LMS control and streaming ports. If playback stops at 0:00, check the selected player's volume setting and USB permission. Route Player blocks variable gain and refuses USB playback until the DAC passes its check.

## What the output labels mean

- **USB** uses the app's USB driver. [Parametric EQ](EQ.md) works on this output. For a bit comparison, keep Route Player EQ off for the entire track and disable ReplayGain, processing, crossfade and resampling on the server. [Compare the source with the completed USB transfers](README.md#run-your-own-full-track-comparison). A rate display alone cannot establish a sample match.
- **SHARED** uses Android media output. Android can change the volume or resample. On an LG V35, G7 or V60, try this mode with the headphone jack. The app has no LG-specific Quad DAC controls. These phones and their analog outputs have not been tested.
- **DIRECT** is the existing guarded Walkman wired route. It was not exercised in this LMS test.

Use local stereo FLAC or PCM. Internet radio, third-party streaming plugins, synchronized groups and gapless transitions are outside the tested scope.

## LMS 9.1.1 test results

The following hardware-independent measurements are from [0.6.0-beta1](https://github.com/cache51/route-player-usb/releases/download/v0.6.0-beta1/LMS-verification.json).

A real [LMS 9.1.1 server](https://lyrion.org/downloads/) streamed three non-silent stereo files to the Android emulator over SlimProto and HTTP. Reference hashes came from an independent FFmpeg decode. The app hashed PCM submitted to Android's shared AAudio output. The 24-bit signal used 32-bit slots with the source in the high 24 bits.

| Source | Duration | Stereo frames | SHA-256 comparison | Reported underruns |
| --- | ---: | ---: | --- | ---: |
| 16-bit FLAC at 44.1 kHz | 10 s | 441,000 | Matched | 0 |
| 24-bit FLAC at 96 kHz | 6 s | 576,000 | Matched | 0 |
| 16-bit WAV at 48 kHz | 5 s | 240,000 | Matched | 0 |

Pause and resume preserved the 44.1 kHz track's checksum. A two-track queue advanced from 96 to 48 kHz. Stop and a mid-track switch to variable volume both interrupted playback. Starting with variable volume returned LMS to stopped. The USB player registered separately and refused a stream without a DAC. A separate Roon protocol fixture completed a silent stream with pause and resume.

These results cover the LMS stream through the app's handoff to Android. They leave Android mixing, a physical USB DAC and the headphone output unverified. The [host tests](README.md#run-the-host-tests) cover protocol responses, volume handling and separate player identities.
