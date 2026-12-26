# Route Player USB changelog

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
