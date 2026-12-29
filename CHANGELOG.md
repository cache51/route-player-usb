# Route Player USB changelog

## 0.7.2

Released December 29, 2026 (UTC) · [Download APK](https://github.com/cache51/route-player-usb/releases/download/v0.7.2/Route-Player-0.7.2.apk) · [Release notes](https://github.com/cache51/route-player-usb/releases/tag/v0.7.2) · [Compare with 0.7.1](https://github.com/cache51/route-player-usb/compare/v0.7.1...v0.7.2)

### Switch USB DACs

- Keep the same Roon or LMS zone when switching DACs. USB Direct also stays on with local files. Unplugging stops the stream and clears the previous checksum. The phone speaker stays silent.
- See the connected DAC’s reported name under the meter, beside the Android host. If the name is missing or generic, the app shows USB identifiers.
- Every connection gets a fresh silent check. Android can request permission again. Use **Retry USB** after a denial or failed check without unplugging. Wait for **Ready** and press **Play** to resume.
- Optionally enable **Remember EQ by DAC model**. A new model starts with EQ off in this mode. Shared EQ remains the default. EQ profiles and eight-rate test history use the USB vendor and product ID pair, so DACs with matching IDs share them.

[See the switching sequence](README.md#one-zone-two-dacs) · [Setup and permissions](README.md#switch-dacs) · [SHA-256 checksums](https://github.com/cache51/route-player-usb/releases/download/v0.7.2/SHA256SUMS)

### Installation and testing

Build 26 installs over the official 0.7.1 APK and the earlier 0.7.2 test build. Simulated DAC swaps, permission handling and Roon/LMS control tests passed.

[All eight physical DAC switching tests](VERIFICATION.md#roon-dac-switching) passed on the Galaxy Z Fold7 and Sony NW-WM1ZM2. With the Questyle M18i, GR2, iBasso DC-Elite and Questyle Sigma Pro, the displayed name updated and Roon stayed connected. The [M18i sample comparisons](VERIFICATION.md#sha-256-results) used an earlier build.

## 0.7.1

Released December 28, 2026 (UTC) · [Download APK](https://github.com/cache51/route-player-usb/releases/download/v0.7.1/Route-Player-0.7.1.apk) · [Release notes](https://github.com/cache51/route-player-usb/releases/tag/v0.7.1) · [Compare with 0.7.0](https://github.com/cache51/route-player-usb/compare/v0.7.0...v0.7.1)

### Signal Path and EQ

- Tap the gold light beside EQ to inspect the source, player, EQ and output. Expand any stage for details. The panel adapts to small Walkman screens and unfolded phones.
- USB output shows the reported DAC name, sample rate, slot width and USB Audio Class when available. Diagnostics retains the version, silent tests and transfer hashes.
- Gray indicates bypass. Gold indicates enabled EQ. The EQ shortcut stays usable in either state.

### Full-track comparison

- After a completed USB Direct play with EQ bypassed, select **Compare reference…** and open the original FLAC’s [reference JSON](README.md#compare-a-track-on-android). A green check indicates a match for the decoded samples and completed USB payload. The check ends at the USB host.
- Build 24 updates the official 0.7.0 APKs in place. The native audio binaries and bundled assets are unchanged. UI checks ran on a Galaxy Z Fold7 and Sony NW-WM1ZM2. [Hardware results](VERIFICATION.md) retain the original test dates and versions.

## 0.7.0

Released December 26, 2026 (UTC) · [GitHub release and APK](https://github.com/cache51/route-player-usb/releases/tag/v0.7.0) · [Compare with 0.6.0](https://github.com/cache51/route-player-usb/compare/v0.6.0...v0.7.0)

### APK refresh · r2

- Added **Check for updates** and **Buy me a coffee** below the playback controls. Checks run only when requested, compare stable versions on GitHub and leave installation to the listener.
- Both APKs report 0.7.0 (build 22). The [r2 APK](https://github.com/cache51/route-player-usb/releases/download/v0.7.0/Route-Player-0.7.0-r2.apk) uses the same signing certificate, native audio libraries and presets. The original file and checksum remain available. [Source for r2](https://github.com/cache51/route-player-usb/tree/63633bcd93c8e1076be89cdd8abd1c0663c0ae48).
- The website and README link to optional one-time PayPal contributions and free Patreon membership.

### Added

- Optional [parametric EQ](EQ.md) for USB Direct playback from Roon, LMS and local files. New installs start with EQ off.
- Simple mode for bass, voices, treble and overall tone. Advanced mode adds peak and shelf filters, per-channel controls, a draggable curve, preamp, automatic headroom and tilt with three ranges. The editor has no fixed band count.
- [GraphWorks text import](EQ.md#import-graphworks-text) with preview and validation, Equalizer APO text export, named presets, A/B comparison, undo and redo.
- An offline library of 6,033 AutoEq profiles with optional online updates. Save a personal tuning and restore its original baseline. Shortcuts cover the Dan Clark Audio E3 and all four InEar ProPhile 8 switch combinations.

### Playback and verification

- Turning EQ off bypasses all local processing. The USB verifier rejects tracks processed by EQ, even if you turn it off before the end. Restart playback with EQ off for a bit-perfect check.
- [M18i hardware results](VERIFICATION.md) cover full 16-bit, 48 kHz Roon plays on a Galaxy Z Fold7 and Sony NW-WM1ZM2 with 0.7.0-beta1. Both bypassed tracks matched at the USB host. Both EQ plays matched their expected processed output with zero clipped samples. The stable APK uses the same native libraries.
- Build 22 updates 0.6.0 and 0.7.0-beta1 in place with the same development signing certificate. A previous EQ power setting can carry over. Lower the physical DAC volume before changing presets or switching to bypass.

## 0.6.0

Released December 26, 2026 (UTC) · [GitHub release and APK](https://github.com/cache51/route-player-usb/releases/tag/v0.6.0) · [Compare with 0.5.1](https://github.com/cache51/route-player-usb/compare/v0.5.1...v0.6.0)

### Added

- **Lyrion Music Server (LMS)** joins Roon in the same Android app. Choose LMS in the connection dialog to play over SlimProto without a Roon account. Route Player remembers each server’s address and player identity separately. [Set up LMS](LMS.md)
- **Keep USB music playing during notifications** is on by default. Ordinary alerts can still sound on the phone while music continues through the DAC. Turn the switch off if you prefer the music to pause.

### Improved

- **Samsung background playback.** A separate silent Android track helps Samsung phones recognize active playback when you switch apps. USB Direct still sends the music straight to the DAC. [Check background settings](README.md#background-playback)
- **Recovery after network stalls.** Route Player can queue up to 256 ms of USB audio on supported devices. After a longer stall, it waits for fresh timing feedback from asynchronous DACs before resuming. A buffer underrun still fails the uninterrupted playback check.

### Upgrading and playback limits

- Install 0.6.0 over 0.5.1 or a 0.6.0 beta to keep your settings. The APK uses the same application ID and development signing certificate.
- Calls, alarms and other media can still interrupt playback. Route Player resumes after a temporary interruption when Android returns audio focus, unless you paused or stopped the stream.
- [LMS 9.1.1 tests](LMS.md#lms-911-test-results) matched the source samples at the point where Route Player handed them to Android. Playback through a physical USB DAC with LMS remains unverified.

For earlier versions, see the [GitHub release history](https://github.com/cache51/route-player-usb/releases).
