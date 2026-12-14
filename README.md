# Pocket Drums v12 — Electronic Drum Studio

Logo: `app/src/main/res/drawable/ic_launcher_foreground.xml` (app icon) and `logo.svg` (standalone). In-app mark: `LogoMark` in MainActivity.kt.

Synthesized drum pad app (Kotlin, Jetpack Compose). No audio files, every sound is generated in code.

## Build an installable APK

**Option A: Android Studio (easiest)**
1. File > Open > select this folder, wait for Gradle sync.
2. Build > Build Bundle(s) / APK(s) > Build APK(s).
3. APK: `app/build/outputs/apk/debug/app-debug.apk`

**Option B: command line** (JDK 17 + Android SDK installed)
```
./gradlew assembleDebug
```

**Option C: no setup, GitHub Actions**
Push this folder to a GitHub repo. The workflow in `.github/workflows/build-apk.yml`
builds it; download `PocketDrums-debug-apk` from the run's Artifacts.

## Install on your phone
Copy `app-debug.apk` to the phone, open it, and allow "install unknown apps" when asked.
(The debug APK is signed automatically, so it installs as is.)

## Use as a MIDI controller (FL Studio)
1. Plug the phone into the PC by USB.
2. On the phone, set USB mode to **MIDI** (notification "Charging via USB").
3. FL Studio: Options > MIDI Settings > Input > select the Android device > Enable.
4. Load FPC (or any drum plugin). Pads send General MIDI notes on channel 10:
   Kick 36, Snare 38, Low Snare 40, Floor 41, Closed HH 42, Tom 48, Open HH 46, Crash 49, Ride 51, Splash 55, Crash 2 57.
   The second kick (right) also sends 36 and the second open hi-hat (right) also sends 46.

## Edit the kit layout
Tap **LAYOUT** in the top bar. The kit shrinks to make room for the editor panel and every pad gets an outline.
- **Move:** touch a pad and drag it.
- **Resize:** pinch a pad with two fingers, or use the Size slider.
- **Remove:** select a pad and tap *Remove this pad* (it can be brought back from *Add pad > Restore*).
- **Add:** *Add pad* creates a new pad of any type (kick, snares, toms, hats, cymbals) in the emptiest spot.
  Added snares get their own rim zone too. Up to 40 pads.
- **Reset layout:** back to the factory kit (added pads are deleted, sounds are kept).
Everything is saved automatically. Pads are silent while the editor is open. Added pads send the General MIDI
note for their type (same notes as the factory pads) and appear in the Sounds and Mixer menus.

## Look (colors and labels)
Tap **LOOK** in the top bar. The kit shrinks to the left of the panel so you can watch the changes live.
- **Kit themes:** one tap recolors every pad and the stage (Classic, Neon, Ocean, Sunset, Forest, Mono, Candy).
  *Classic* brings back the original colors and keeps your custom labels.
- **Per pad:** tap a pad on the kit (or a chip) and change its **Rim** and **Drum head** color (cymbals have a band color).
  Pick a swatch or drag the Hue / Saturation / Brightness bars.
- **Label:** rename the text painted on the pad (max 12 characters) or switch it off. Text turns dark on light drum heads.
- **Pictures:** every pad can show a picture instead of the painted drum.
  - *Picture kit > Import kit* loads a `.realdrum` kit (or a `.zip` that contains one, like IV_OF_SPADES.zip). Each drum and cymbal
    gets its own picture and the kit's background replaces the stage. Only the pictures are used, not the sounds in the pack.
  - *Pad > Choose picture* puts any photo on the selected pad (centre-cropped to a square). *Crop to circle* clips it to the pad.
  - *Remove pictures* / *Remove* go back to the painted look.
- **Stage:** spotlight glow and mat color, or a *Background picture* of your own.
- **Reset this pad's look** / **Reset all looks** go back to the factory colors. Layout and sounds are not touched.
Everything is saved automatically. Pads you add in the layout editor can be restyled too, and *Reset layout* keeps your colors.

## Mixer (volume knobs)
Tap **MIXER** in the top bar. There is one knob per drum/cymbal plus a MASTER knob.
Drag a knob up/down to change its volume live; tap it to hear the pad. Levels are saved,
and they also scale the MIDI velocity sent to FL Studio.

## Dynamics, ghost notes and accents
Open the gear icon, then **Dynamics** (its own panel, separate from Sounds).
- **Curve:** reshapes how hard you must tap for loud hits (harder / linear / easier).
- **Darker tone for soft hits:** soft hits crossfade to a duller, shorter version of the sound, like a real drum.
  Turn it off to get plain volume changes only.
- **GHOST button** (bottom left of the kit): while held, every hit is a quiet ghost note (level is adjustable).
  **ACCENT** forces a full-force hit. Hold one with a thumb and play with the other fingers.
- Velocity also goes out over MIDI, and recorded takes keep it, so ghost notes play back and reach FL Studio.
- A live meter at the top of the Dynamics panel shows the velocity (0-127) of your last hit, so you can tune the settings while tapping pads.

## Roll
Keep a finger on a pad and it rolls. Open the gear icon, then **Roll**, to set the hold time before it starts, the speed,
whether it builds up, stays steady or fades out, a "natural feel" option (uneven timing and volume), and which
pads roll (snares, toms, kicks, hi-hats, cymbals). The ROLL button on the left edge turns rolling on and off.
GHOST and ACCENT now sit in a slim column on the left edge, so they no longer cover any pads.

## 3D cymbals
Cymbals tilt away from where you hit them and swing back with a damped wobble, with moving light across the metal
and shimmer rings from the strike point. Harder hits move more; crashes move most, the ride less, closed hi-hat
barely. Closing the hi-hat stops an open hi-hat from swinging. Switch it off under Settings > Look ("3D cymbal motion").

## Side buttons
GHOST, ACCENT and ROLL live in a slim column next to the kit. Under **Settings > Side buttons** you can hide the whole
column, show or hide each button, move it to the left or right edge, and make the buttons smaller.
The Dynamics and Roll menus are opened from Settings (gear icon), which keeps the top bar uncluttered.

## Low-latency drum engine
All pads play through one low-latency audio stream with a small software mixer (about 4 ms blocks), at the
phone's native sample rate. Earlier versions used many separate AudioTracks, and Android only gives a few of
those the fast path, so some pads played late, especially while a backing track was running. The mixer also
adjusts its own buffer if the phone glitches. Replaying a recording over a backing track now compensates for
the difference between the song's and the drums' output delay. Bluetooth headphones still add their own delay.

## Custom WAV sounds
Open the sound menu (the menu icon), pick a pad, and tap **Load WAV**. Any PCM/float .wav works
(8/16/24/32-bit, mono or stereo, any sample rate; the first 8 seconds are used). The sound is
copied into the app, so it stays after you delete the original file. Pitch, Decay (shortens),
Tone and Volume still work on the loaded sound. **Use synth** (or Reset) goes back to the built-in sound.

## Backing track (MP3) and Bluetooth
Tap **Track**, then **Load MP3** (MP3/AAC/OGG/FLAC/WAV all work; it is copied into the app and streamed, not loaded into memory).
- **Play** starts the song together with your recorded drums, or just the song if nothing is recorded.
- **Rec** starts the song too, so you drum along; the song's first sound is time zero for the recording.
- **Bluetooth:** while a Bluetooth output is connected an inaudible keep-alive stream stops the headphones from sleeping,
  so the first hit is no longer swallowed or late. Recorded hits are shifted back by the output delay so they line up with
  the song on playback; fine-tune with the **Bluetooth sync** slider. Live playing over Bluetooth still has the
  headphones' own 100-250 ms delay, which only wired/USB audio removes.

## PocketDrums v12 — Studio workspace

The Studio button in the top bar opens the new workspace:
- **16-step sequencer:** choose a pad, toggle any of 16 steps, and play/stop the loop. It follows the metronome BPM.
- **Kit presets:** save the current SharedPreferences settings to a named JSON preset in app storage. Loading restores the saved preference values; restart the app to reinitialize all screens and audio state. Custom WAV sample files and imported image assets are stored separately and are not bundled into a preset.
- **MIDI export:** export the recorded event timeline as a Standard MIDI File (type 0), preserving timing and velocity, with selectable MIDI channel. Channel 10 is the General MIDI drum default.
- **WAV export:** export a mono 44.1 kHz / 16-bit synthesized drum rendering of the recorded hit timeline. This is a synthesized preview mix, not a bounce of the exact loaded WAV samples or backing track.
- **Recording tools:** overdub mode, undo last recorded hit, and 1/16-note quantization.
- **Master effects:** lightweight global room/reverb and delay sends in the low-latency mixer.
- **MIDI channel:** select channels 1–16 for live MIDI output; the existing General MIDI pad note map is retained.

The original kit editor, pad sounds, mixer, backing track, dynamics, rolls, metronome, and visual customization remain in place.
