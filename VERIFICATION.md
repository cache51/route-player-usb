# Route Player USB hardware tests

## Roon DAC switching

**All eight combinations passed** with [Route Player USB 0.7.2 (build 26)](https://github.com/cache51/route-player-usb/releases/tag/v0.7.2). The project maintainer tested each physical DAC on both Android devices. In every case, [switching DACs](README.md#switch-dacs) updated the name under the meter and kept the same Roon zone connected without repeating USB Direct setup.

| USB DAC | Samsung Galaxy Z Fold7 | Sony Walkman NW-WM1ZM2 |
| --- | :---: | :---: |
| Questyle M18i | Pass | Pass |
| GR2 | Pass | Pass |
| iBasso DC-Elite | Pass | Pass |
| Questyle Sigma Pro | Pass | Pass |

Unplugging the DAC stops playback. After connecting the next DAC, allow USB access if Android asks, wait for **Ready** and press **Play**. These manual checks covered switching and connectivity. The full-track sample comparison below used an earlier build and the M18i only.

**Additional checks** · The APK retrieved from each device matched the release file byte for byte. The [screenshots](README.md#one-zone-two-dacs) show a simulated M18i-to-Sigma switch on an emulator. Automated tests exercised permission denial, stale callbacks, matching USB IDs and Roon/LMS stream interruption.

## Roon → Route Player USB → Questyle M18i

**Both devices passed the full-track bit-perfect comparison with EQ off.** With EQ enabled, the output of each device also matched a separate rendering of its selected filters. The two devices used different treble settings, which explains the different processed hashes.

**Hardware test** · Route Player USB 0.7.0-beta1 (build 21), December 26, 2026

**Previous release** · [0.7.1 (build 24)](https://github.com/cache51/route-player-usb/releases/tag/v0.7.1) adds [on-device comparison](README.md#compare-a-track-on-android). Build 24 was installed and its interface checked on both devices. Its comparison logic passed a replay of the recorded hashes on an Android emulator. The four native libraries and 18 bundled assets match the previous 0.7.0 release byte for byte. No new physical DAC run was performed for 0.7.1.

**Previous release** · [0.7.0 (build 22)](https://github.com/cache51/route-player-usb/releases/tag/v0.7.0) was built after these plays. The four native libraries and all bundled assets in the two APKs matched byte for byte. The stable build updates Android version metadata, the EQ help version and the SlimProto firmware label. The physical playback results below apply to build 21.

| Device | EQ on | EQ off | Clipped samples with EQ | Renderer errors across both plays |
| --- | --- | --- | ---: | ---: |
| Samsung Galaxy Z Fold7 | Matches Gentle warmth | Exact USB match | 0 | 0 |
| Sony NW-WM1ZM2 | Matches Gentle warmth | Exact USB match | 0 | 0 |

## What was tested

The original 30-second stereo FLAC “Signal in Gold” played from ROCK through each Route Player USB Squeezebox zone twice, first with EQ enabled and then with EQ bypassed. Both zones used fixed volume, zero crossfade and no volume leveling. The source was 16-bit PCM at 48 kHz. The M18i used USB Audio Class 2 at 48 kHz with 32-bit slots. The analog outputs were disconnected.

Each play delivered all 1,440,000 stereo frames. The audio clock matched at the start and end, with no rejected feedback during the music. The two EQ-on plays reported zero clipped samples. No other sample rate or DAC was tested in this run.

## How the comparison works

FLAC and FFmpeg independently decoded the source. Each 16-bit sample was left-aligned in a 32-bit slot, with zeros in the low bits. The reference covers all 11,520,000 music payload bytes. The driver hashed the music bytes in completed USB OUT transfers, excluding startup silence. Both EQ-off hashes exactly matched that reference. This verifies delivery at the host USB boundary. Internal DAC processing and analog conversion are beyond the measurement.

With EQ on, both devices used Bass +1.5 dB, Voices +0.5 dB, zero tilt and −2 dB of automatic trim. Treble was −0.6 dB on the Fold and −1.0 dB on the Walkman. The expected output was rendered separately on the Mac using the beta’s filter coefficients. Each processed result matched its expected SHA-256. Roon’s Lossless indicator describes the stream before Route Player applies local EQ.

## SHA-256 results

| Data | SHA-256 |
| --- | --- |
| Original decoded PCM and all four decoder outputs | `fa4e44c58b0cbdf2cd43e0b18d5a6de2907b82ece6f760e3c11567bf00e5f79b` |
| Expected USB payload and both bypassed plays | `595e366d5e0e84e4b74c3d67b4ad9ed7f48aa391a6e4a2688dbaeaac93746b42` |
| Fold7 EQ on, expected and measured | `f77914d98e7f470fcaf255c05451d01042694bb1190c2aec60bb55e71b8de941` |
| WM1ZM2 EQ on, expected and measured | `f93349d0b5e179572115812322f574a246e83b3adb8721b26cb37d291b3a4b22` |

## Software checks

The signed stable APK passed the Android emulator editor and control tests, including 72 changes across eight sample rates, bypass and disconnect. All 17 host tests passed.

The [host tests](tests/) exercise the integer bypass path, active filters, channel isolation, format changes and rejection of a bit-perfect result when EQ was active. They also test saving and restoring all 6,033 offline AutoEq entries. Import tests use generated Equalizer APO text and the bundled profiles. Compatibility with every GraphWorks export variant has not been established.

For your own setup, [run the full-track comparison](README.md#run-your-own-full-track-comparison) with the original FLAC and your device log. Keep the DAC outputs disconnected during the test. [EQ guide](EQ.md) · [LMS test scope](LMS.md#lms-911-test-results)
