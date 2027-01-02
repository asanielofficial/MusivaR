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

## Tag editor
Song menu → **Edit tags…** edits title, artist, album, track number and cover art for MP3 (ID3v2.3/2.4), FLAC and Opus.
It needs "All files access" (Android asks once; the screen links you to the right Settings page).
Cover art can be picked from your phone, removed, and optionally applied to the whole album. Art is resized to 1200 px JPEG.
Files are rewritten to a temp file and swapped in, audio data is copied untouched. The writers are plain Java (`tags/`), tested against ffmpeg-made files.
ID3v2.2 tags (very old) are refused rather than damaged.

## Listening history
Play counts, last played and saved speed are keyed by **title + artist** (case, accents and extra spaces ignored), not by file name or path.
Two files with the same title+artist share one history. Editing a song's title/artist in the tag editor moves its history along.
Playlists still point at files. Existing path-based history is converted automatically the first time the library loads.
Backups: v2 files use the new key; v1 backups (paths) are still importable.

## Folders, settings, sleep timer, queue
- **Folders tab** is a tree: breadcrumb at the top, subfolders then songs, Back goes up a folder, search looks through everything below the current folder. "Play all" / "Shuffle" cover the whole folder tree.
- **Settings** has tabs (Appearance, Playback, Library, Backup, About): list options, start tab, play-count threshold, pause on unplug, queue restore, sleep-timer fade, tag-editor permission status.
- **Sleep timer** (clock button on Now playing): 5 min to 2 h, or end of the current song; fade-out (3-30 s) or hard stop.
- **Pitch readout**: cents and the frequency A4 (440 Hz) becomes, shown in the varispeed panel.
- **Queue**: per-song menu (play next, move up/down, remove), save the queue as a playlist, clear upcoming songs.
- **Luna**: bevels are two pixel-aligned mitered rings drawn over the content; title bar and tab bar are glossy; buttons, tabs, fields and checkboxes are bevelled.

## Update 2: smart lists, stats, M3U
- **Playlists tab** now starts with smart lists (Most played, Recently played, Never played, Saved speed, Recently added) and a Listening stats row.
- **Listening stats**: totals, bars for the last 14 days, top songs / artists / albums. Day-by-day data comes from a play log (`plays.log`) that starts with this version; totals use the existing counts. The log is included in backups.
- **M3U**: "Import M3U…" matches entries to your library by path, then file name, then the "Artist - Title" comment; the playlist is named after the file and the summary says how many weren't found. Each playlist row has an export button (.m3u with absolute paths).

## Update 3

- **Gapless playback** – ExoPlayer plays gapless by default, and it works with the varispeed chain.
- **Crossfade** – Settings → Playback → Song transitions (Off, 2–12 s). Off by default. Only automatic song changes crossfade; skip, seek and repeat-one never do. A second short-lived player plays the tail of the old song while the main player fades the next one in. Any problem cancels the fade and falls back to a normal song change.
- **Sleep timer** – fade and hard-stop options (Settings → Playback); its volume now goes through a shared mixer so it combines with crossfade. "End of song" mode doesn't crossfade.
- **Home-screen widget** – "MusivaR" widget: title, artist, previous / play-pause / next. Tap the text to open the app.

## Update 4

- **Effects** (Settings → Effects): 5-band equalizer with presets, bass boost (low shelf) and a Freeverb-style reverb (mix, room size, decay, damping, pre-delay, presets). They run after the varispeed stage on both players, so crossfades keep the effects. Everything is off by default and passes audio through untouched when off.
- **Favorites**: heart in Now playing and a menu item on every song; "Favorites" smart list under Playlists. Stored by title+artist like play history, and included in backups.
- **Multi-select**: long-press a song (or menu → Select), tap to add more. Bar: Next, Queue, ♥, Tags, All, ✕.
- **Batch tag editing**: set artist and/or album on all selected songs; history and favorites follow an artist change.
- **Duplicates** smart list: songs sharing a title and artist, with file paths shown.
- **Notification**: album cover on the lock screen / notification.
- **Startup**: the song list is cached and shown immediately while the library re-scans.

## Update 5

- **Effects dropdown** replaces the varispeed dropdown in Now playing: tabs for Varispeed, EQ (input gain, 5 bands, bass boost), Reverb and Output (Off / Limiter / Hard clip with ceiling and release).
- **Input gain** (-12…+12 dB) runs before the equalizer; the limiter (2 ms look-ahead) or hard clip runs after reverb.
- **Global by default**: varispeed and all effects apply to every song. "Each song remembers its own speed" (Effects → Varispeed tab, or Settings → Playback) is now opt-in and only affects varispeed.
- **Artist and album links** on Now playing. Several artists in one tag open a picker; Settings → Library → "Characters that separate artists" (default `;`).
- **Multiple queues**: tap the queue name at the top of the queue screen. New / switch / rename / delete; each queue keeps its songs and position.
- **Most played artists**: ranked list with each artist's share, scrollable, all-time / past year / 30 days / 7 days. Open it from Playlists → "Most played artists" or the Listening stats screen. Tap an artist to open them.

## Theming

The app follows `docs/theming/THEMING.md` with the values in `docs/theming/themes.json`: **Bevel**, **Gel** and **Glass** (formerly Windows Classic, Luna and Aero; old saved settings still load), each light and dark (Settings → Appearance; default Bevel, light). Components only read the 17 semantic tokens. `tools/gen_palettes.py` regenerates `ThemePalettes.kt` and `res/values/colors.xml` from the JSON; `Theme.kt` and `ThemePalettes.kt` are the only files with colour literals. The home-screen widget follows the theme too.

## Update 6: downloads (yt-dlp)
- Bundled yt-dlp + ffmpeg (youtubedl-android 0.18.1). Download audio from a link, a playlist/album, or a search (`ytsearch10:`). Works with YouTube / YT Music, SoundCloud, Bandcamp and other yt-dlp sites.
- Download icon in the top bar opens the screen: look up, tick what you want, optionally use the playlist title as album, then queue. A foreground service shows progress; jobs can be cancelled or retried.
- Sharing a link from another app to MusivaR opens the screen and looks it up.
- Tags (title, artist, album, track, cover) come from yt-dlp info and are written with the existing opus/mp3/flac tag writers. Finished files are scanned and the library refreshes.
- Settings > Downloads: format (Opus/MP3/FLAC), MP3 quality, cover options, folder (default `Music/MusivaR`; needs all-files access, otherwise it falls back to the app's own Music folder), yt-dlp update (stable/nightly).
- Notes: arm64-v8a only (APK grows by tens of MB), the first lookup unpacks yt-dlp, native libs are stored extracted. Downloading may breach a site's terms; only download what you may.

## Importing Musicolet history
Musicolet backups are Blowfish (ECB) encrypted with a fixed key; once decrypted they are SQLite/JSON. A converted file (`musicolet-import.json`) is a normal MusivaR backup (v2) whose stats use `title`/`artist` instead of a key, plus `favoriteSongs` and playlists. Import it from Settings > Backup > Import. Counts and last-played merge (higher wins); Musicolet has no per-play timestamps, so day-by-day stats start fresh.

## Update 7
- **Album artist** tag (ID3 `TPE2`, Vorbis `ALBUMARTIST`) in the tag editor and the batch editor. The Albums tab is sorted (and lettered) by album artist, then album, and shows the album artist under each title. The library cache format changed, so the first launch rescans once.
- **Select whole albums, artists and folders:** long-press a row in Albums, Artists or Folders, tap more to add. The bar offers Play, Shuffle, Next, Queue, Tags (batch edit every song inside), All and ✕.
- **Updating over the previous install:** all builds are now signed with the committed `app/musivar.keystore` and `versionCode` follows the CI run number. The key is public in the repo, so it only guarantees update continuity; it is not a security key. Builds from before this change were signed with a random CI key, so install this one **once after uninstalling the old one** (export a backup first: Settings > Backup). After that, installs update in place.

## Update 8
- **Playlists tab** now has two sub-tabs under the search bar. *Playlists*: Favorites at the top (star icon), the other smart lists (sparkle), then your playlists, with + New and Import M3U. *Stats*: Listening stats, Most played artists, Most played, Recently played and Never played.
- **Color setting** (from the updated Classic-Look): Settings > Appearance now has Mode, Theme and Color (Default, Teal, Green, Purple, Red, Orange, Graphite). Color recolours selection, selected text, waveform, title bars, borders and, in Luna and Aero, button outlines and title buttons (Aero also its hover). Backgrounds and normal text stay as the theme has them. Implemented in `ui/Theme.kt` (`withColour`), values in `docs/theming/themes.json` (regenerated with `tools/gen_palettes.py`). The home-screen widget follows the same palette. Not adopted: loadable theme files (needs a file format UI).

## Update 9: yt-dlp reliability
- yt-dlp is refreshed automatically every 3 days (channel from Settings > Downloads) before a lookup or download, and once more, followed by a retry, when a call fails. An outdated yt-dlp is the usual cause of YouTube failures. Cancelling does not trigger a retry.
- A download no longer fails when only an extra (thumbnail conversion, info file) errors but the audio file arrived.
- Errors now show yt-dlp's own `ERROR:` lines (up to 10 lines) with a hint for sign-in, network and extraction problems.

## Update 10: better download search
- **Search on:** YouTube, YouTube Music or SoundCloud (pasted links still work for any yt-dlp site), 10/25/50 results, and a "Newest uploads first" option for YouTube search. Choices are remembered.
- **Narrow results:** a filter box (title/uploader, accent-insensitive), length filter (any, up to 10 min, over 10 min for full albums) and sorting by relevance, title, uploader, shortest, longest or most viewed. Results show uploader, length and view count.
- Selection is by link, so changing filters or sorting keeps what you ticked; "All shown" ticks only what is visible. Playlists still download in their original order.

## Update 11: yt-dlp update and 403 fixes
- **Update yt-dlp** failed with "collection contains no element matching the predicate": the code could not find the library's update-channel constant and fell back to a call that does not exist. It now takes the channel type from the library's own method signature and finds the stable/nightly value however Kotlin exposes it; if it still can't, the message lists the names it found.
- **HTTP 403 on download:** that automatic update had been failing silently, leaving an old yt-dlp. Besides fixing the update, a 403 now retries with other YouTube player clients (`tv,android_vr`, then `ios`, then `mweb,web_embedded`), and downloads retry network errors 5 times.

## Update 12
- **Genres:** genre tag (ID3 `TCON`, Vorbis `GENRE`) in the tag editor and batch editor, a new **Genres** tab after Artists (select genres like albums; songs without a genre are listed last), and genre is searchable in Songs. The library cache format changed, so the first launch rescans. Start-tab setting gained "Genres".
- **Now Playing menu (⋮):** Add to playlist…, Edit tags…, and an A-B loop (set start, set end, clear; markers on the seek bar, cleared on a new song). The loop runs while the player screen is open.
- **Seek bar:** 48 dp touch target, tap to jump or drag, thicker track and bigger thumb while dragging.
- **Queue:** long-press the handle at the left of a row and drag to reorder.
- **Theme consistency:** dialogs use themed buttons, the name field and spinners use the theme, the tag editor's "whole album" box is the themed toggle, dividers use the theme's shade.
- **Contrast:** where a theme's text falls below 4.5:1 (selected text, title bar text) the background is darkened slightly, or the text turns black, so text stays readable. Other colours follow the spec.

## Update 13
- **Shuffled queue:** with shuffle on, the queue screen lists songs in the order they will play (numbered by position); with it off, the normal order. Dragging, Move up/down and Play next in shuffle mode edit the shuffle order (the underlying queue is unchanged). "Clear upcoming songs" clears what follows the current song in the order shown. A manual shuffle order lasts until shuffle is toggled again or the queue is rebuilt.
- **Queue drag:** other rows slide aside live as you drag, with a short buzz on pickup. It does not auto-scroll at the edges yet, so drag in steps or use Move up/down for long moves.
- **Album art:** tap the cover on Now Playing for a full-screen view with a **Save image** button (JPEG in Pictures/MusivaR). Hold the cover to pick an image and replace it, for this song only or the whole album.

## Update 14: online tag matching and year/disc tags
- **Match online (MusicBrainz + Cover Art Archive):** select albums, artists or folders and press **Match**, or open *Edit tags* and press **Match album online…**. For each album, MusivaR searches MusicBrainz by album + artist (both editable), you pick the release, then it pairs each song with a release track by title, track number and length. Nothing is written until you press **Write**.
- **Review screen:** per-field checkboxes (Title, Artist, Album, Album artist, Track, Disc, Genre, Year, Cover) and per-song checkboxes, with a before → after line for each change. Songs with a weak or no match start unticked. Genre is the release's top-voted MusicBrainz genre. Listening history and favorites follow if title/artist change.
- MusicBrainz allows about one request per second, so lookups are deliberately paced; a busy server is retried a few times. Cover art comes from the Cover Art Archive at up to 1200 px when the release has a front image. Needs internet and "All files access" (same as tag editing). Discogs is not included yet.
- **Year and disc tags:** read and written in the tag editor (ID3 `TYER`/`TDRC`, `TPOS`; Vorbis/Opus `DATE`, `DISCNUMBER`), and a Year field in the batch editor. Albums and album lists sort by disc then track. New sort modes **Year (newest)** and **Year (oldest)**; album rows show the year. The library cache format changed, so the first launch rescans.

## Update 15
- **Queue drag auto-scroll:** holding a dragged row near the top or bottom edge of the queue scrolls the list (faster the closer to the edge) while the row stays under your finger.
- **Discogs in Match online:** a Source switch (MusicBrainz / Discogs) on the search step, remembered between uses. Discogs needs your own personal token (discogs.com/settings/developers > Generate token), pasted in Settings > Library > Online tag matching. Discogs genre uses its more specific "style" first (e.g. Indie Rock), then its broad genre. Discogs search results don't show track counts, and artist names lose Discogs' "(2)" disambiguation suffix. Cover art is the release's primary image when Discogs allows the download.
- **Fix a match by hand:** in the review list, tap any song to choose which release track it should use, or "No match" to leave it alone. If the track was already used by another song, that song becomes unmatched.
- **Wrong-release warning:** the review screen warns in red when fewer than half the songs matched or the track counts differ a lot.

## Update 16: library tidy tools and smart queue
- **Build fix:** Update 15's queue auto-scroll failed to compile (missing `scrollBy` import); fixed.
- **Playlists > Tidy** (third sub-tab): lists of songs missing tags with counts: No album, No artist, No album artist, No year, No genre, plus Duplicates (moved here). Open one and use the selection bar's **Tags** or **Match** buttons to fix them. **Match incomplete albums online** collects every named album that lacks a year, genre or album artist and walks through them one by one in Match online (Skip album available, nothing is written without your review). Cover art is not checked, because that would mean opening every file.
- **Daily mix** (Playlists tab): 100 songs, about 40% favorites and most played, 40% familiar songs not heard in 2 weeks, 20% never played. It stays the same for the day and changes the next day; play counts weight the picks. **Rediscover**: songs played 3+ times but not in the last 3 months, most played first.
- **Add similar songs to queue** (Now Playing ⋮ menu): adds up to 40 songs after the current one, chosen by same artist, genre, album artist, era and album, with a boost for favorites and often-played songs and a little randomness. Songs need artist or genre tags to be found, so fill those in first.

## Update 17: sleep timer and silent-song fixes
- **Sleep timer:**
  - *End of this song* fade: if you skipped after the fade had started, the volume stayed turned down for the rest of the next song. The volume is now restored whenever you are outside the fade window, and skipping makes the timer wait for the end of the new song.
  - *End of this song* now also stops reliably when the song ends by repeat or by moving on by itself, and cancels itself if the queue is cleared or the last song ends.
  - The countdown and its fade are unchanged.
- **Next song silent until pause/play:** the cause could not be reproduced without the device, so this update closes every place in the code that could leave the sound off, and adds a log to find it if it happens again:
  - The crossfade and sleep-timer volumes are forced back to full whenever no fade is running (an interrupted fade could previously leave the volume down).
  - The varispeed and effects stages replace NaN/infinite samples with silence and clear their filters, so one bad sample can no longer silence everything after it.
  - **Settings > About > Copy playback log** copies a log of the last ~400 events (song changes, volume, speed, errors, underruns, sleep timer and crossfade steps). It lives in memory only. If a song starts silent again, press that button right away and send me the text.

## Update 18: Material You (flat) theme
- New theme **Material You (flat)** in Settings > Appearance > Theme, with light and dark modes. On Android 12 and newer its colours come from your wallpaper (dynamic colour); on older versions it uses Material's standard purple palette. The Color setting overrides the accent (highlights, sliders, checkboxes) if you pick one other than Default.
- Flat means no bevels, outlines or gradients: surfaces are told apart by tone only. Buttons are filled pills, the default button is filled with the accent, tabs are pills, the bottom bar is a navigation bar with a rounded highlight on the current tab, sliders and the seek bar have round thumbs, checkboxes are rounded, search and text fields are rounded outlines, and panels, menus and dialogs have rounded corners.
- The home-screen widget follows the theme too. Dynamic colours change when the wallpaper does after the app is reopened.

## Update 19: six widgets
Long-press the home screen > Widgets > MusivaR. All of them follow the app theme (including Material You and dark mode) with rounded cards that match the theme, and update as the music changes. Resize them: they show less when small.
- **MusivaR Bar** (4x1, shrinks to 2x1): cover, title, artist, previous / play / next and a progress line. Tap the cover or text to open Now Playing.
- **MusivaR Player** (4x2): larger cover, title/artist/album, progress bar with elapsed and remaining time, shuffle, previous, play, next, repeat, a favorite heart and a speed readout when the speed is not 1.0.
- **MusivaR Cover** (2x2): the cover fills the widget with the title and controls over a fade. Tap the cover to open Now Playing.
- **MusivaR Up next** (4x3, scrollable): the next songs in play order (so it follows shuffle), with covers; the playing one is highlighted. Tap a song to jump to it.
- **MusivaR Varispeed** (4x2): speed and pitch in semitones with -1, -0.1, reset, +0.1 and +1 buttons. It changes the live speed like the in-app control and saves it per song if that setting is on.
- **MusivaR Quick start** (4x1): Shuffle all, Daily mix, Favorites (these open the app and start playing) and Resume/Pause.
The progress lines tick once a second only while music is playing and the screen is on, so they don't use battery otherwise. Widgets already on your home screen (the old bar) keep working.

## Update 20: Spotify links (spotDL-style, on top of yt-dlp)

MusivaR cannot run [spotDL](https://github.com/spotDL/spotify-downloader) itself (it is a Python program), so this is a native
re-implementation of the same idea. Paste a Spotify **track, album or playlist** link (or share it into the app) on the download screen.

1. **Song list and tags** come from Spotify. With your own Client ID and Secret (Settings → Downloads → Spotify links; free at
   developer.spotify.com/dashboard) the Web API is used. Without keys, the public embed page is read instead; that is less reliable
   and may show only the first part of a long playlist. If the API refuses, the public page is the fallback.
2. **Audio** is never taken from Spotify. When a song's turn comes, it is searched on YouTube Music (then YouTube) with yt-dlp and the
   best candidate is picked by title, artist and length (live/remix/cover/etc. uploads are penalised). A doubtful match is flagged in the job.
3. **Tagging**: title, artists, album, album artist, track and disc number, year and the Spotify cover art are written to the file
   (the YouTube thumbnail is used if the cover can't be fetched). Genre isn't tagged. Playlist tracks read from the public page lack album data.

Not supported: artist pages, Spotify-made playlists via the API, and the Spotify lyrics/sync features of spotDL.

## Update 21: folder organization, saved download queue, deeper searches

- **Artist / Album folders** (Settings → Downloads → Folder, on by default): files go to `Artist/Album/NN Title`, `Artist/Title` when there is no album, and straight into the download folder when there is no artist. The album artist (Spotify downloads) names the folder so compilations stay together.
- **Saved queue**: the download queue is written to disk after every change and survives closing the app or a crash. Waiting and interrupted downloads come back **paused** (turn on "Resume the download queue on app start" to continue automatically).
- **Pause / resume**: per download and for the whole queue (Pause all, Resume all, Cancel waiting). yt-dlp can't be suspended, so a paused running download starts over when resumed.
- **Bigger searches**: search result counts go up to 1000, and a "Search deeper" button re-runs the search with the next size. Playlist links (YouTube, and Spotify with API keys) already list every track; the downloads list is built to handle 1000+ rows.

## Update 22

- Hearting or un-hearting a song in the app now refreshes the widgets right away.
- The sleep timer dialog has **+5 min** and **+15 min** buttons to extend a running countdown.

## Update 23: synced lyrics

- A lyrics button on Now playing swaps the cover for the lyrics. Timed (LRC) lyrics highlight and scroll with playback and a tap on a line jumps there; plain lyrics just scroll. ±0.5 s nudges the timing for a song.
- Lyrics are read from `Song.lrc` (or `Song.txt`) next to the file, else from the app's own storage.
- **Download lyrics** fetches them from [LRCLIB](https://lrclib.net) (free, no account), preferring timed lyrics, by title, artist, album and length. They are saved as `Song.lrc` next to the song when that folder is writable, so other players can use them too. Settings → Library → Lyrics can fetch missing lyrics automatically when the view opens (off by default).
- Lyrics embedded inside the audio tags aren't read yet.

## Update 24: widget album art fix

Covers decoded at up to ~1000 px made the widget update too big for the launcher, which dropped the whole update (no art). Widget art is now scaled to 360 px, a failed update retries without art (and is noted in the playback log), a song whose art failed to load is retried on the next redraw instead of being remembered as artless, and widgets refresh when cover art is changed in a file.

## Update 25: Search tab (YouTube Music streaming)

A new **Search** tab searches YouTube Music with yt-dlp. Filters: Songs, Albums, Playlists, Videos, and **Saved**.

- **Play** streams the song straight into the player (varispeed, effects, queue, widgets, sleep timer all work). The stream address is looked up just before playback and expires after a few hours, so it is fetched again when needed. Albums and playlists play from the first track; tapping a result opens it to play, add or download single tracks.
- **+ (add to library)** saves the song (or every track of an album or playlist) in the app's own list (the **Saved** filter). Saved songs get their artist, album and cover filled in once they have been looked up or played.
- **Download** queues the song in the normal download queue (so pause/resume, the Artist/Album folders and tagging all apply). Title, artist, album, track number (for albums) and the square cover are kept in the file's tags. When it finishes, the Saved entry plays from the file instead of streaming, and favorites and play history, which are keyed by title and artist, carry over to the downloaded file.

Limits: streamed songs are not in the Songs tab or in playlists (they live under Search → Saved), the saved queue is not restored for streamed songs after a restart, and YouTube sometimes refuses a stream (the app retries with other clients). Streaming needs a connection.

## Update 26

- **Streamed songs survive a restart**: the saved queue now keeps YouTube Music songs (with their title, artist and album) and restores them paused like any other.
- **Play next / Add to queue** for songs in the Search tab (⋮ on a song, saved or not).
- **Download on Wi-Fi only** (Settings → Downloads): waiting downloads are held, shown as "Waiting for Wi-Fi", until the connection is unmetered.
- **Search** can be chosen as the start tab.

## Update 27

Search tab: recent searches (tap to repeat, clearable) on the empty page, and the **Saved** list has a filter box plus Play all, Shuffle, and "Download not downloaded" (queues every saved song that is still streaming-only).

## Update 28: queue reorder fix

Dragging a song to a new place in the queue slid it back. The drop position was read from a value captured before the drag began, so the move was ignored; it is now read from the live drag state when you let go.

## Update 29

The queue has a search box (title, artist, album). Rows keep their real position numbers while filtered, tapping a match clears the search and scrolls to that song in the full queue without playing it, and reordering is switched off while a search is active.

## Update 30

- **Play next / Add to queue now work while shuffled**: songs added "next" play right after the current one in the shuffle order, and "add to queue" goes to the end of what plays (before, ExoPlayer scattered them at random places). This covers the library lists, Search tab and "more like this".
- **Shuffle reshuffles every time it is switched on** (app and widget): a fresh random order with the playing song first. Before, the old order was reused.
- **Tag editor for single songs**: "Match this song online…" (the whole album is a separate button). A single song can be looked up by **song title** (every release it appears on, MusicBrainz or Discogs), so it works with no album tag. The review has **Cover only** and **All fields** buttons; songs without a paired track can still get just the cover. The wrong-release warning no longer fires just because a release has more tracks than the one song you matched.
- **Choose folder…** next to the download folder setting opens the system folder picker (writing there still needs All files access).

## Update 31

Input gain (-12 to +12 dB, applied before the equalizer) was only in the EQ tab of the Now playing effects panel; it is now also on the Varispeed tab, with a button to set it back to 0. It is the same setting in both places.

## Update 32

Spotify downloads: **Other match** on a waiting, paused, failed or cancelled download shows the top YouTube candidates (title, uploader, length) so you can choose the right upload by hand; the chosen one is downloaded with the Spotify tags and cover.

## Update 33: playlist import

Search tab → **Import**: paste a Spotify or YouTube / YouTube Music playlist or album link, or choose a CSV file (an Exportify export works for Spotify, and the same kind of file exists for Apple Music, Deezer and Tidal playlists; any CSV with a header row containing Track Name / Title and Artist Name / Artist, optionally Album and Duration, is understood). Songs land in **Saved** under the playlist's name, with filter chips per import. YouTube playlists import instantly. Spotify and CSV songs have no YouTube address, so each is found on YouTube Music one at a time (a few seconds each; keep the app open, cancel any time); songs it can't find are listed. Imported Spotify songs keep Spotify's cover, album and year, and downloading them writes those tags.

## Update 34: sleep timer and volume boost

The sleep timer dialog can now stop at **the end of this song, this album or the queue** (album = the last song before the album name changes; queue = the last song in the current play order, shuffle included), or **at a time of day** (a time picker; if the time has passed it means tomorrow). Minute presets and +5 / +15 are unchanged, and the fade-out still applies. The Now Playing label shows what the timer is waiting for.

**Input gain** now goes up to **+24 dB** (was +12) in both the effects panel and Now Playing, so quiet recordings can be boosted well past 100%. Turn the output stage to *limiter* (Effects → Output) to keep boosted peaks from clipping.

## Update 35: better lyrics

In the lyrics view, **Other…** (or **Choose…** when a song has none) searches **LRCLIB and KuGou** and lists every match with its artist, source, length and whether it is timed; tap one to use it. KuGou helps a lot with Asian-language and less common songs. **Edit** (or **Write**) opens the lyrics as text so you can fix lines or paste your own, plain or LRC with `[mm:ss.xx]` stamps; saving an empty box removes them. Edited and chosen lyrics are saved the same way as downloaded ones (a `.lrc` next to the song, or in the app's storage). The old Re-download button is replaced by Other…, which gives you the choice.

## Update 36: skips and "Your year"

**Listening stats** now has a **Your 2026** section (pick another year with the chips once you have more than one): plays, different songs, how many were new to you, estimated listening time, song / artist / album of the year, busiest month and day, and your longest streak of consecutive days. It is built from the play history the app has logged, so it fills in from when day-by-day history began.

The app now also remembers **skips**: moving to another song before the current one counted as played. **Most skipped** lists the songs you skip most; tap to play them. Skip history starts from this update and isn't part of backups yet.

## Update 37: saved online songs in the Songs tab and playlists

Songs you saved from the Search tab (and not yet downloaded) now appear in the **Songs** tab next to your files, with their cover, and have the usual ⋮ menu: play next, add to queue, **add to playlist**, favourite, select. Playlists can hold them, play them (streaming, or from the file once downloaded), and "Save queue as playlist" now keeps streamed songs too. Once a song is downloaded it is just a normal file in the library, and playlist entries for it keep working from the downloaded file. Not included: online songs don't appear in Albums / Artists / Folders, can't have their tags edited (download them first), and are left out of exported .m3u playlists.

## Update 38: ReplayGain

**Effects → Volume levelling (ReplayGain)** evens out loudness between songs using the ReplayGain tags already in your files (MP3, FLAC, Ogg and M4A; tag them with foobar2000, rsgain, MP3Gain and similar). Choose **Track** (each song levelled) or **Album** (an album keeps its own dynamics; songs without album gain use track gain). A **pre-amp** shifts everything, and **No tags** sets the gain for files without tags. A boost never clips: with the output stage off, the gain is capped by the tagged peak, and the limiter is used automatically whenever a boost is applied. The panel shows what is applied to the current song. Streamed songs have no tags, so they get the "No tags" gain. The levelling is shared with the crossfade player, so during a crossfade both songs use the incoming song's gain.

## Update 39: ReplayGain scanning

Effects → Volume levelling now has **Scan library**. It decodes your songs in the background and measures their loudness (EBU R128 / ITU BS.1770 integrated loudness, K-weighted and gated), then stores the gain needed to reach the ReplayGain reference of -18 LUFS, plus the sample peak. Tags in the file always win; scan results fill in songs that have none (the status line says when a song is levelled from a scan). Results are saved, so a later scan only does new songs. It takes roughly a second or two per song and keeps going while the app is open; **Stop scan** keeps what is done, **Clear scan** forgets everything. The scan does not write anything to your files.

## Update 40: queue extras

In the queue: **Undo** appears for a few seconds after you remove songs (one song, several, or Clear upcoming) and puts them back where they were. A song's ⋮ menu has **Select**; tap more rows to build a selection, then **Remove**, **Never play**, **All** or ✕. **Never play this song** blocks a song (matched by title + artist like play counts): it is taken out of the queue and skipped whenever the queue reaches it afterwards, even if you tap it or press next. Manage the list under **Settings → Blocked songs** (**Allow** brings a song back).

## Update 41: Why this song, and swipe gestures

**Why this song?** (Now Playing ⋮ menu, and each row's menu in the queue) lists plain facts about a song: its place in the queue and whether shuffle put it there, whether it follows the previous song in album order or shares an artist, how often and how recently you played it, whether you usually play it at this time of day, how often you skipped it, and whether it is a favourite or blocked.

**Swipe to remove:** swipe a queue row sideways far enough and it is removed (with Undo). **Swipe to skip:** swipe the cover (or lyrics) in Now Playing left for next and right for previous; turn it off under Settings → Now Playing → Swipe to skip.

## Update 42: sorting everywhere, online songs in the library, offline mode

**Sorting:** Songs, Albums, Artists, Genres, Folders and Playlists each have a sort button beside the search box. Pick a field (date added, length, artist, album, year, most / last played, number of songs, file size, format... only the ones that make sense for that tab) and tap the active field again to flip ascending / descending. Each tab remembers its own choice. Unknown values (a missing year, say) always go last, and the A–Z strip only shows when the list really runs A to Z. Album, artist, genre and smart-list pages (such as Favorites) have a **Sort** button too, with "Default order" to go back; playlists keep the order you gave them.

**Online songs in the library:** songs saved from the Search tab and not downloaded now appear in Songs, Albums, Artists, Genres, Favorites and playlists, not only in Songs. In **Folders** they sit under a virtual **Online music** folder with a subfolder per artist (nothing is created on your storage). The Search tab's rows have a heart to favourite saved songs, and Saved songs now remember the date they were saved (older ones have no date and sort last by date).

**Offline mode** (Settings → Library): hides saved online songs, the Search tab, the download button, the download settings and the lyrics download buttons. Nothing is deleted; turn it off and they come back. The Search tab icon is now a globe.

## Update 43: sort info under each entry

When a list is sorted by something that isn't already on the row, a small accent-coloured line under each entry shows that value: the date added, length, year, play count, last played (date and time), file size, format, or track number for songs; and for albums, artists, folders and playlists the newest date added, total length, year, number of songs, total plays or last played. Sorting by title, artist or album adds nothing, since those are already shown.

## Update 44: themes follow the updated Classic-Look

The theme names and ids now match the updated Classic-Look spec: **Bevel** (was Classic), **Gel** (was Luna) and **Glass** (was Aero). A theme you already chose keeps working (saved `classic`, `luna` and `aero` ids map to the new ones). `docs/theming/THEMING.md` and `themes.json` are the new spec copies and the palettes were regenerated from them. The newer screens now use the themed controls too: the lyrics chooser and editor (themed buttons and text box), Why this song, the queue's selection and undo bars (raised panels) and the sort-info line (theme selection colour).

## Update 45: queue restore fix

Fixed the queue not coming back after a restart. Since the online songs joined the library (Update 42) the restore could run while the list held only saved online songs, so it loaded a cut-down queue, or none, before your own songs had loaded. It now waits for the device's songs (with a short fallback for libraries that are online-only).

## Update 46: search more sites

The Search tab and the Download music screen now have a **site drop-down** (replacing the source buttons): **YT Music**, **YouTube**, **SoundCloud** and **Bandcamp**. In the Search tab the chosen site is remembered and decides which result kinds appear (YT Music: Songs, Albums, Playlists, Videos; YouTube: Songs, Playlists; SoundCloud: Songs; Bandcamp: Songs, Albums). Songs from SoundCloud and Bandcamp can be played, added to the library, favourited and downloaded like YouTube ones. In Download music the drop-down picks where typed searches go; pasted links from any site yt-dlp supports are still detected automatically. Bandcamp search reads Bandcamp's public search page, so it may need a fix if Bandcamp changes it.

## Update 47: silent-song watchdog

Another attempt at "the next song plays but is silent until I interact". A watchdog now checks once a second: if the player says it is playing, nothing is fading the volume, and no sound has left the audio chain for 5 seconds, it restarts the audio output at the same position (what pausing or seeking does by hand), once per song. It also puts the volume back to full if it finds it stuck low with no fade running. Each song change and each rescue is written to the playback log (**Settings > About > Copy playback log**). If a song is still silent after this, copy the log right away and send it; if the log shows no "watchdog" line, the silence is happening after the app's audio stage (the system audio output), which narrows the cause.

The APK is now named `MusivaR-<version>.apk` (for example `MusivaR-0.6.120.apk`) in the release and the build artifact.

## Update 48: import Musicolet backups directly

Settings → Backup → **Import backup** now accepts a Musicolet backup `.zip` as it is. The app decrypts it, then merges play counts and last-played times (by title + artist), favorite songs and playlists (matched to your files by path) the same way as a normal MusivaR backup: higher counts win and existing playlists are left alone.

## Update 49: make the whole UI yours

**Theming follows the latest Classic-Look.** `docs/theming/THEMING.md` and `themes.json` are the new copies, including the *Effects* section. Gel and Glass now draw the gloss on buttons, the 1 px top highlight, the title-bar sheen (Glass: two diagonal reflections), the window gradient and the Glass window sheen. A pressed or switched-on button gets the glow ring (touch has no hover).

**Your own themes** (Settings → Appearance → Your themes): New theme, Duplicate, Delete, Import file and Export. A theme starts from Bevel, Gel or Glass and can override the accent, any of the 17 colours (separately for light and dark) and the effects (corner radius, gloss, top highlight, glow, title-bar sheen, window sheen, window gradient). The editor has a colour picker (hue, saturation, brightness, hex) and everything previews live in the whole app. Themes are stored in `themes.json` in the Classic-Look theme-file format, so theme files can be shared with other Classic-Look apps; a file with an unknown token or a bad value is refused whole, with the reason. (`titleRadius` is kept in files but not used, because the top bars are full screen.)

**Layout and density:**
- Tabs: reorder (↑ ↓), switch off any you don't use, pick the start tab.
- Typeface: default, serif or monospace; list spacing: compact, normal or roomy (next to the existing text size, art size and mini player options).
- Now Playing: cover size (60 to 100%), and show or hide the lyrics button, sleep timer button, shuffle and repeat, the speed and effects panel and the elapsed/total time.

## Update 50: selection and background looks (Classic-Look update)

Follows the two new upstream commits (selection and background looks, effects now fifteen). Gel and Glass now draw selections as the spec describes: a lighter-top / darker-bottom gradient, outline, top rim and (Glass) gloss. This is used for the active bottom tab, the filled part of sliders and seek bars and tabs. The front tab is lightened toward the top with a 4 px selection bar, back tabs are shaded, lists and fields get the inner top shadow (`fieldShade`, stronger on dark), and checkbox ticks use a darker selection colour. The theme editor has sliders for the new strengths; `inactiveSelection` is kept in theme files but not used, since touch has no unfocused selection. `docs/theming` holds the updated spec copies.

## Update 51: select anywhere, queue lengths, time toggle, new queues

- **Hold to select** now works in online search results (search, album/playlist pages and Saved) as well as the song lists, album/artist/genre/playlist/folder lists and the queue. A bar shows how many are selected and their total length, with Play, Next, Queue, Add, Download (Remove in Saved) and All.
- **Queue:** every row shows the song length; the title bar shows the whole queue's length, and while you select rows it shows "N selected · total time". Holding a row selects it.
- **Now Playing:** tap either time counter to switch the right one between the song's total length and the time left (-2:10). The choice is remembered.
- **New queue by default:** starting a playlist, album, folder, song from a list, an online result, a smart list or a widget button while something is queued now opens a new queue and leaves the old one in your queues list (the newest 8 automatic queues are kept). Settings → Playback → "Starting a playlist, album or song while a queue is active" can change it to replacing the queue or asking each time. Tapping another song of the list that is already the queue just jumps to it.

## Update 52
- **Smart playlists with rules**: Playlists → "+ Smart playlist". Pick "all" or "any" of your rules (title, artist, album, genre, folder, year, play count, length, days since added, days since last played, favorite, saved speed), an order (including a random order that stays the same each day) and an optional maximum. They stay up to date as your library and listening change; edit or delete them from the Playlists list.
- Polish: reviewed the new-queue logic (automatic queues are pruned oldest-first and never the one you just left).
- **Info replaces "Why this song?"** (Now Playing menu and queue rows): shows title, artist, album, file name and full path; tap the path to jump to its folder in the Files tab.
- **File management**: Files tab has "+ Folder" and a ⋮ menu on each folder (rename, move, delete; empty folders show up too). Song menus gain Rename file, Move to… and Delete…; selection bars have a Files button (move/delete many). Playlists follow moved/renamed files, lyrics (.lrc) sidecars go with them, and the library rescans afterwards.
- **Transfer stats**: song menu → "Transfer stats…" → pick the target song → Move or Copy. Play count, last played, saved speed, favorite and play history are merged into the target (counts add up when both already have stats).
- **File converter** (Opus or FLAC, using the ffmpeg bundled with the downloader): song menu → Convert…, the Files button on any selection, or a folder's ⋮ menu (whole folder, subfolders included). Quality presets plus Advanced (exact bitrate, sample rate, channels, 16-bit FLAC). Tags are kept (FLAC keeps the cover too); playlists follow to the new file. "Delete originals afterwards" defaults from Settings → Library → File converter (on by default); originals are only deleted after their own conversion succeeded.
- Converter: cover art now carries over to Opus too (as a Vorbis picture tag; a folder `cover.jpg`/`folder.jpg` is used when the song has no embedded cover, for FLAC as well). If the converted file reads as a different title/artist, play count, last played, saved speed, favorite and play history move (or copy, when originals are kept) to the new tags; normally the same tags mean the same stats automatically.
- **Info everywhere**: every song's ⋮ menu (all lists, folders, playlists, smart lists, search) now has Info with tags, length, date added, play count, last played, saved speed, favorite, file name and path (tap to show in Files). Online results and saved online songs have Info too (uploader, length, link, download status).
- Converter: the progress dialog has "Run in background" (also what tapping outside it does). Conversion now runs in a foreground service with a progress notification and a "Conversion finished" notification at the end.
- Theming: dialogs and menus now follow the Classic-Look spec for each style: dialogs are a raised `face` window with the window gradient/sheen and the 5 px `title1` (glass: `title2`) stripe, menus use `face` (bevel) or `window` (gel, glass) with the raised edge. The converter progress bar is a themed sunken track with the selection fill. Material You keeps the stock Material look.
- Theming (bevel, gel, glass): ticked rows (songs, groups, folders, queue, online results) use the full selection look with `selectionText` instead of a flat tint; menu entries take the selection look while pressed; row icon buttons are flat toolbar buttons that press in; progress bars are the spec's sunken trough with 8 px selection blocks (also in Downloads); separators are etched grooves.

## Update 53 — widgets
- **Looks**: widget backgrounds are drawn from the theme like the app: Bevel gets the two-ring raised edge, Gel and Glass the window gradient (Glass its sheen) and outline, all with the title stripe on taller widgets. Settings → Widgets sets card opacity and corner radius. Layouts hide rows that don't fit when resized small.
- **Seek and time**: the progress line of the Bar and Big widgets is tappable (20 tap zones across the song). Tapping the right-hand time in Big switches between time left and total length, shared with Now Playing.
- **Buttons**: Big gets a sleep-timer button (starts your default sleep time, tap again to cancel).
- **Queue widget**: shows the active queue's name, song count, total time and time left, each row's length, and a ✕ to remove a song.
- **Speed widget**: a second row with ±0.5 st, ±0.01 st and snap-to-nearest-semitone.
- **New widgets**: Mini (round cover with play/pause, 1x1) and Stats (plays today and in the last 7 days, top artist and song of the week).
- **Resizing**: widget icons, buttons, covers and text now scale with the widget's size (about 55% to 135%); on Android 12+ the buttons themselves resize, on older versions the icons shrink inside their buttons.
- **Quick Settings tile**: add "MusivaR" from the tile editor. Pressing it opens MusivaR (Now Playing when a song is loaded); it shows as on while music plays, with the song title as its subtitle.

## Update 54 — in-app updater
- Settings → Updates: current version, **Check for updates**, download with progress, **Install**, and "What changed" (the commit message of the build, taken from the release notes).
- A quiet check when the app opens (at most every 6 hours, off in offline mode, can be switched off). It only shows a dialog when a newer build exists; **Skip this version** silences that build.
- Downloads the APK from the rolling `latest` release, checks it is MusivaR and really newer, then installs through Android's package installer (same signing key, so data is kept). First time, Android asks to allow MusivaR to install apps.
- The repository is private, so a read-only fine-grained GitHub token (Contents: Read-only) is pasted in Settings → Updates. The token is only sent to GitHub's API (not to the file host it redirects to). With a public repo no token is needed.

## Update 55 — visual theming, saturated looks, queue multi-select, play counts in Info
- **Theme gallery:** Settings → Appearance shows every look as a live mini-preview; tap to apply. Families: Bevel, Gel, Glass, Flat and Mine.
- **28 ready-made looks** (mid-90s colour schemes, glossy candy desktops, translucent glass), plus more saturated classic Bevel/Gel/Glass and accent colours (ten now).
- **Deeper drawing:** banded Gel title bars, a colour wash at the top of Glass windows, light along the bottom of very glossy buttons.
- **Easier editor:** "Customise this theme" copies any look; one-tap Finish presets, grouped colour tiles, and a colour picker with a colour square, hue strip and quick colours.
- **Queues:** Select (or long-press) several queues to delete or merge them.
- **Info** shows the play count and last play for queue items and online rows too.

## Update 56 — Listen together
- Start a session from the Now Playing menu (or Settings), share the 8-character room code, and others join and play in step on their own phones.
- **Both routes, picked automatically:** direct over the same Wi-Fi when the host is found there, otherwise through a free public MQTT broker. Messages are encrypted with a key derived from the room code. Only song names, lengths and positions are sent, never audio.
- **Songs:** each phone uses its own copy (matched by title and artist), else streams it from online search.
- **Control:** the host decides; a switch lets everyone control. The **shared queue** is on by default: listeners add songs with the usual Play / Add to queue actions.
- Listeners follow the host's varispeed, with small speed nudges for drift and a delay setting for Bluetooth headphones. Their own queue is restored on leaving.

## Update 57 — Cover search and a new Tidy screen
- **Cover art from SoundCloud or Bandcamp:** pick from a grid of results, or paste a track, album or picture link. Available from Match online, Edit tags ("Find online…") and Tidy.
- **Tidy** (Playlists → Tidy) now lists problem albums: filter by what is missing (including **No cover**), search any album or song, open one to match it, find a cover or edit tags, and compare duplicate copies side by side.

## Update 58 — Scrobbling
- **ListenBrainz and Last.fm** (Settings → Playback → Scrobbling). A song is sent once half of it, or 4 minutes, has been heard (measured in song time, so varispeed doesn't change it). "Now playing" is sent too.
- Listens made offline are stored and sent later.
- ListenBrainz needs your user token. Last.fm needs your own free API key and secret, then approval in the browser; your password is never typed into the app.

## Update 59 — Discord Rich Presence
- **Settings → Playback → Discord → Show what I'm playing** (off by default): song, artist and a countdown that follows varispeed, shown as "Listening" on your profile. Needs the Discord app on the same phone, signed in; there is no sign-in in MusivaR.
- Album art is looked up on MusicBrainz / Cover Art Archive (can be turned off).
- Uses Discord's official Social SDK. Building: CI downloads it from a private repository with the `DISCORD_SDK_TOKEN` secret; without it the app builds without this feature.

## Update 60 — Discord troubleshooting
- Settings → Playback → Discord → **Show details** lists what Discord presence is doing, with a Copy button.
- The status line now says when Discord isn't installed or is too old to accept presence.

