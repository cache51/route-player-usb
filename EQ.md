# Tune your headphones with Route Player USB 0.7.2

Use **Simple** to start with a headphone preset and adjust it by ear. Use **Advanced** to edit individual filters. For an unchanged USB stream, leave EQ off. You can still edit, import and save presets.

**USB Direct can send full-level sound.** Disconnect headphones, speakers and amplifiers during setup and checksum tests. Reduce the physical DAC volume before listening, changing presets or turning EQ off. Bypass can remove several decibels of attenuation at once.

## Keep settings for each DAC

The default EQ follows you across USB DACs. To keep separate settings, select **Remember EQ by DAC model** in the **USB Direct** dialog before tapping **Arm USB**. The first time you connect a new model, EQ starts bypassed. Open EQ after the silent check to adjust that model. Reconnecting it restores its settings. Saved named presets remain available on every model.

Route Player uses the USB vendor and product IDs for these settings. Some DACs report the same IDs with different names, including the Questyle M18i and Sigma in our test profiles. They share one working EQ profile. For different tunings, save a named preset for each and select it after switching.

## Start here

1. Tap **EQ** beside the gold Signal Path light. The button is gray when bypassed and gold when enabled. Both states open the editor. New installs open in Simple with EQ bypassed. The app remembers the previous power setting on updates.
2. Tap **AutoEq** to search, or use **Presets** for quick choices. You can edit and save while EQ stays off. The curve previews filter gain before preamp. It does not measure your headphones.
3. When ready, turn on the USB equalizer. Play a familiar track through Route Player USB from Roon, LMS or a local file. Leave other EQ off to avoid double processing. This editor affects USB Direct music only. It leaves the Android mixer and the Walkman’s internal output alone.
4. Use **Bass** for kick drums, **Voices** for the singer or **Treble** for cymbals. **Overall tone** goes from warmer to brighter. Try one small adjustment at a time. Tap a gold Simple value to reset just that control. Tap **Save** to give your tuning a name.

<p>
  <img src="docs/screenshots/EQ-phone.png" alt="Simple mode with a Dan Clark Audio E3 baseline" width="30%">
  <img src="docs/screenshots/EQ-library.png" alt="InEar models in the AutoEq browser" width="30%">
  <img src="docs/screenshots/EQ-saved.png" alt="Loading a saved E3 preset" width="30%">
</p>

## Browse AutoEq and keep your own settings

1. Open **EQ → AutoEq** in either mode. Choose All, Headphones, In-ear or Earbuds. Type a brand or model. Spaces and punctuation are optional, so “HD600” finds “HD 600”.
2. Select the correct model and hardware variant. Review the measurement source, filter count and preamp, then tap **Use baseline**. This changes only the active slot. If EQ was bypassed, it stays bypassed. If audio is playing with EQ on, lower your DAC volume first.
3. Make adjustments in Simple or Advanced. Tap **Save**, enter a name such as “E3 Listening” and choose **Save**. An existing name prompts before replacement. Use different names for different tunings.
4. Tap **My presets → name → Load** at any time. Saved copies include the full filter list, left/right assignments, preamp, headroom setting, tilt and original AutoEq baseline. The master power switch, editing mode and A/B matching remain independent of named presets.
5. **Restore baseline** brings back the exact AutoEq starting point you used, including after reopening a saved tuning. It leaves the named preset in My presets. To delete a copy, open it in My presets and choose Delete, then confirm.

The app includes [6,033 recommended AutoEq profiles](https://github.com/jaakkopasanen/AutoEq/blob/7ae0f56d53074872b028649617a22bbb4232feb7/results/README.md) for offline use, comprising 2,062 headphones, 3,860 in-ear models and 111 earbuds. This count includes variants. Search is local. When the library opens, it checks the public recommendation list on GitHub if the last successful refresh is more than a day old. Choosing a model checks for the latest filter file unless a recent copy is cached. **Refresh** checks the list immediately and checks the selected model again when you choose it.

GitHub receives requests for the index and the chosen preset path. Your typed searches, saved names and custom EQ settings stay on the device. The library falls back to the cached or bundled preset when GitHub is unavailable. Newly listed models need internet for the first download. A refresh never replaces a working slot or a named tuning. Select a model again to try a new version.

Saved settings survive normal app updates. Clearing app data or uninstalling removes them. To keep a separate copy, load a preset and use **⋮ → Export text**. The text contains the tuned EQ, without the private reset snapshot.

## Headphone shortcuts in Presets

- **Dan Clark Audio E3** uses [AutoEq from oratory1990 measurements](https://github.com/jaakkopasanen/AutoEq/tree/master/results/oratory1990/over-ear/Dan%20Clark%20Audio%20E3). It includes ten filters and a −1.0 dB preamp.
- **InEar ProPhile 8** uses four matching [AutoEq presets from crinacle measurements](https://github.com/jaakkopasanen/AutoEq/tree/master/results/crinacle/711%20in-ear). Choose the switches already set on both earpieces. The app cannot detect their positions. Switch 1 controls treble and switch 2 controls bass. Up means on. See the [InEar manual](https://api.inear.de/user/pages/04.support/03.downloads/02._group/04._downloads/User%20manual%20ProPhile%208%20Series_2023.pdf#page=36).

| Choose | 1 · Treble | 2 · Bass | Supplied preamp |
| --- | --- | --- | --- |
| Both off | Down | Down | −6.2 dB |
| Bass only | Down | Up | −3.5 dB |
| Treble only | Up | Down | −6.2 dB |
| Both on | Up | Up | −3.5 dB |

The built-in headphone presets start with **Auto headroom** on. This preserves the published filters and supplies extra attenuation where needed. For example, at 48 kHz the Both off profile uses about −8 dB of total trim. The Preamp field keeps its original −6.2 dB. Turn Auto headroom off in Advanced to use only the supplied preamp, with some risk of clipping.

The ProPhile 8 shortcut keeps a consistent measurement source across all four switch combinations. The searchable catalog follows AutoEq’s recommendation, which uses oratory1990 for the unqualified ProPhile-8 entry. These shortcuts work offline without an account. The [bundled text files](app/src/main/assets/presets) credit each source.

<img src="docs/screenshots/EQ-switches.png" alt="ProPhile 8 switch options" width="240">

## Advanced controls

<img src="docs/screenshots/EQ-unfolded.png" alt="Advanced EQ with graph and filter controls side by side" width="480">

- **Simple and Advanced share one sound.** Switching views preserves the filters. Simple adds its controls on top of imported filters, so a Simple value of zero can accompany a nonflat curve. Simple slider adjustments turn on automatic headroom.
- **+ Band** adds a zero-gain peak. **Remove** deletes the selected band. One band always remains. Use **All bands** or the arrows to choose any band. The graph shows up to ten draggable handles at a time and includes every active filter in its curve.
- Tap a value for exact entry. Choose peak, low shelf or high shelf and Stereo, Left or Right. A higher Q narrows a peak. The idle preview uses 48 kHz. During USB Direct playback the filters follow the incoming rate without resampling.
- **Tilt** is the same control as Overall tone. It uses a 633 Hz pivot and 0.01 dB/octave steps from −2 to +2. Choose Full range, Bass + treble or Mids only. The tilt uses a series of shelf filters.
- **Auto headroom** estimates the largest boost and reduces the level. Transients may still clip. **Level match A / B** estimates relative loudness and attenuates the louder preset. Use a Neutral slot with EQ on to compare at similar levels.
- **Undo** and **Redo** work in the active slot. Switching slots clears the editing history. Use the menu to lock controls, copy between slots or export a preset.

## Import GraphWorks text

Export a parametric EQ as Equalizer APO-style text in [GraphWorks](https://graph.headphones.com/eq). In Route Player, tap **Import**, then **Open file** or **Paste text**. Review the count, filters and preamp, then choose **Import**. Cancel leaves your current settings alone. The import replaces only the active slot and leaves the master EQ switch unchanged.

Supported settings include PK/PEQ, LS/LSC, HS/HSC, on/off states, global preamp, and stereo or separate left/right channels. The limits are 20–20,000 Hz, ±24 dB, Q 0.1–100 and preamp −60 to 0 dB. Use UTF-8 text up to 1 MiB. There is no fixed editor band count. Real-time capacity depends on phone speed, track rate and active filters.

[GraphWorks can export tilt as standard shelves](https://graph.headphones.com/eq/changelog). Keep those filters and start the additional Tilt control at zero. Route Player exports the shelves and adds comments so it can restore its own dial on reimport. Exports include the automatic preamp when enabled and omit temporary A/B level matching. Unsupported settings reject the whole import. Links, graph measurements, PDFs and convolution WAVs are outside this text importer.

## Verify bypass

Switch EQ off before starting the file. **USB Direct · EQ bypassed** uses the original integer PCM packer. No filters, preamp, tilt or matching apply. Previously queued audio may still play briefly. For a clean comparison, restart the track and keep EQ off throughout. Use fixed server volume and disable upstream DSP, leveling, resampling and crossfade.

EQ on changes samples and makes the play ineligible for a bit-perfect result, even if you bypass later. See the [full-track comparison guide](README.md#run-your-own-full-track-comparison). Use the [verifier from this release](tools/verify_usb.py). USB transfer comparisons end at the host and cannot verify processing inside the DAC.

[See the M18i test results for the Galaxy Z Fold7 and Sony NW-WM1ZM2](VERIFICATION.md). Screenshots show the 0.7.1 editor on an Android emulator.

## If something sounds wrong

| Symptom | Try this |
| --- | --- |
| The curve changes but the sound stays the same | Check that you selected the USB zone and that EQ is on. Bypass lets you edit silently. |
| The sound is quieter than expected | Inspect Preamp, Auto headroom and A/B matching in Advanced. Lower your DAC volume before reducing attenuation. |
| The import fails | Select the parametric text export. Check the filter types, preamp and parameter ranges above. Your existing slot is preserved on failure. |
| Playback stutters with a long preset | Disable unused bands or reduce the number of active filters. Try the same file with EQ bypassed to isolate processing load. |
| A downloaded profile changed | Use **Restore baseline** on a tuning saved from AutoEq to recover the version you started with. |
