# MusivaR

Local Android music player with a classic coupled speed + pitch control (varispeed). No time-stretching, no grains.

## How the pitch shift works

`audio/VarispeedAudioProcessor.kt` is plain sample-rate conversion (windowed-sinc, 16 taps per side, Blackman window).
Reading the audio at `rate` input frames per output frame changes speed and pitch by exactly the same factor,
like a turntable. When rate > 1 the kernel is stretched to low-pass first, so nothing aliases.
Range is -12 to +12 semitones (0.5x to 2x). It replaces ExoPlayer's Sonic-based speed handling through a custom
`AudioProcessorChain` (`audio/VarispeedAudio.kt`), so the player's "speed" value is the single varispeed rate.

## Features

- Library from MediaStore with a bottom tab bar: Songs (search + 6 sorts, incl. Most played), Albums, Artists, Folders, Playlists
- A–Z fast-scroll strip on long song, album and artist lists
- Queue view, play next, add to queue, shuffle, repeat, background playback, notification / lock screen / Bluetooth controls
- Compact player with no scrolling; varispeed is a dropdown under the transport controls: slider in semitones, -1 st / -10 c / 0 / +10 c / +1 st buttons, optional snap
- Themes (Settings gear): Material You, Classic, or Luna (Windows XP look: beveled panels, gradient buttons, blue title bar and tab bar, glossy tube sliders, round play orb); light/dark/system, accent color picker with hex, Luna palettes (Blue, Olive, Silver). Accent colors are auto-adjusted so they stay readable
- Rate is remembered per song (or one global setting if you turn on "keep across songs")
- Play counts + last played, stored by file path. A play counts after min(30 s, half the song)
- Playlists
- Resumes the last queue, song and position on restart (loaded paused)
- Cover art in lists and the player (embedded art, or cover.jpg / folder.jpg in the song's folder)
- JSON export / import of play counts, saved rates and playlists (Settings gear)

## Build

Easiest: push this folder to a GitHub repo. The "Build APK" workflow (`.github/workflows/build.yml`) runs the unit tests and uploads `MusivaR-debug-apk` as an artifact on the Actions tab. Install the APK on your phone (allow installs from your browser or file manager).

Open the `Varispeed` folder in Android Studio (Ladybug or newer) and let Gradle sync, then run on a device (Android 8.0+).
If Studio asks about the Gradle wrapper, accept the suggested version (8.9) or run `gradle wrapper` once.

Unit test for the resampler (pitch, length, unity transparency): `./gradlew :app:testDebugUnitTest`

## Not included yet

Importing Musicolet's backup, tag editing, EQ, lyrics, widgets, Android Auto.
Gapless is whatever ExoPlayer provides.
