# YouTube Music for Android

Problem ID: youtube-music-applet
Problem: Build an Android YouTube Music client with isolated accounts on Moksha
Spirit animal: 🐧 Penguin

Use the Kotlin applet at this root with the workspace MStack kit. See [site observations](../docs/site.md) and the [implementation plan](../docs/plan.md). Build with the local Moksha CLI, JDK 17 and Android SDK 37. Run applet prepare, check and build with the embedded runtime.

## Ownership

Only music.youtube.com supplies application data. Use a named browser per login. A profile number labels the local slot. It does not identify a Google owner or channel. The website handles sign-in, account selection and writes. Never persist credentials or replay actions. Clear native private state when proof expires.

## Evidence

The default Dev APK compiled, passed provider verification and opened the site on an emulator. One sign-in attempt terminated in the Chromium GPU process. A retry showed an Android responsiveness warning. Login and playback were unverified at that point.

### Emulator follow-up

At 03bda78 the default Dev build, provider checks and strict TypeScript compilation passed. Lint reported zero errors and eight warnings. On the dedicated Android 17 emulator, adding a second profile showed Finish sign-in. Cancelling removal preserved both profiles and switching back restored the first selection. Neither profile was authenticated.

Android Settings responded after a cold boot and the emulator reached the music host. The running graphics backend still reported the host translator. Chromium aborted in gl_version_info.cc with an empty version string. Disabling activity acceleration in a temporary Dev manifest did not resolve it. That change was discarded. Android Settings later stopped responding too.

Before concluding anything about the adapter, confirm stable WebView rendering and network access. Repeat Google sign-in and channel selection, then verify live rows, track changes, scrubber gestures and accessibility actions, headset controls, background silence and owner changes. No performance claim follows from this run.

### Signed-in emulator follow-up through 9626ba3

Moksha_Verify_API_37_3 on emulator-5554 booted with ANGLE SwiftShader and OpenGL ES 3.1. Android Settings responded and the host resolved after boot. Google sign-in succeeded in the profile browser. The signed-in session survived in-place Dev upgrades and a second cold boot with audio enabled. The second slot remained unsigned. Opening it removed the first profile's catalog and transport. Returning to the first slot restored Home.

Home and Podcasts populated. Search sometimes lost account proof while the website still showed the correct results. Reload Home restored the catalog. The app locks the previous results while it checks the account. The applet passed prepare, check, strict TypeScript compilation and the default embedded Dev build.

Podcasts opened a show, its episodes, an episode detail page and the official player. Returning showed duration, a seek bar, Audio, Video and Up next. The queue panel showed the selected item. Closing it restored the episode. The website required Start playback. Two T3 inputs did not dismiss it. Native Play reported that the website needed attention. The clock stayed at zero on both reads.

Before publication verify sustained playback, automatic transitions, queue edits, lyrics, audio and video continuity, Android controls, focus and interruption behavior. Exercise two authenticated Google accounts and channel changes. Recheck slow search loads, list stability and restoration. Exercise playlist and library actions and settings. No background entitlement, performance result or feature parity has been established.

### Playback review and retest through 1871b1e

The earlier Start playback result changed after 5445a60. Place the mounted player in PICTURE before loading the requested watch page. Observe the private player state before deciding whether to open the official player. In the session with audio enabled, playback advanced from 0:07 to 0:18 without a prompt tap. Native Pause held at 0:20. Seeking while paused reached 14:50. A later run resumed an already played episode through the site's media element.

On the next build, the signed-in Podcasts to show to episode journey reached the same player. Explore showed a Pause action during navigation. After the account check exceeded the 4.5 second grace period, Explore kept the paused episode at 1:07. Resume advanced to 1:16 and Pause held at 1:17. This preserves the item but interrupts playback on slow page loads.

On 1871b1e Android accessibility reported Video checked at 1:09, Audio checked at 1:23 and Video checked again at 1:36. Pause held at 1:38. Open player showed the site controls, including Up next and Related. Return to applet restored the paused native controls at 1:38. These observations cover position and selected mode. They do not establish decoded picture quality, audible output or gapless playback.

The follow-up review also identified audio without controls on interrupted visits, Pause coupled to the watch URL, and uncontrolled playback while main proof was pending. The app now requests silence again when returning from an interrupted player visit. Pause does not require the prior watch ID. A temporary Android session offers Pause without private metadata until the player rebinds. Recheck interruption, item transition and media-button paths on the emulator. The last default build passed prepare, applet check, strict TypeScript and APK verification. Android lint reported zero errors and eight warnings.

### Android background and return through 5b7f44b

Leaving for Android Settings during playback originally removed the mini player. Capturing the verified owner in onPause preserved the information needed to check the same owner after the runtime stopped its account readers. The applet clears the live controls on stop. It checks for a paused player and matching fresh owner proofs before restoring the controls. Play still needs a deliberate tap.

On the assigned emulator an episode advanced from 1:25 to 1:36. After switching to Android Settings and returning, the applet showed Play at 1:38. After an explicit tap it advanced to 1:48. Pause held it at 1:49. This checks foreground restoration only. It does not measure audible output while the app is hidden or prove music playback in the background.

The second profile had no catalog or player from the first profile. Google requested human verification during sign-in. Two authenticated accounts and channel switching still need a separate check.

### Library and transport through 9c47cd4

On the dedicated emulator, Library exposed eight native collections and history. Podcast channels loaded a live row. Android Back restored Library. The official playlist editor created a private test playlist and saved an edited description. The native Library and Playlists lists both showed the playlist. Adding one suggested item raised the track count from zero to one. The native page separated the saved item from other suggestions. Removing only that item restored zero tracks. The empty private playlist remains. Returning from the website now refreshes the native playlist collection.

The native playback panel on a podcast exposed Details, Comments and Related. Player volume went from 100% to 90%. Mute and Unmute changed the observed state. The level was restored to 100%. A forward jump changed 1:57 to 2:27 and rewind changed it to 2:17. Related opened the correct site tab and preserved position. An initial queue action failed because its page button was hidden. The corrected panel omitted the unavailable action. Manage queue on site opened Up next and returned to the paused episode.

Build checks passed with zero Android lint errors and eight warnings. No evidence yet for a multi-item queue transition, shuffle, repeat, autoplay, music lyrics, Bluetooth or a second signed-in account. Profile 2 returned to Finish sign-in after the Google prompt disappeared.

### Discovery and playback review through 93986a6

Charts and New releases returned native items on the emulator. The initial Moods screen missed all buttons. After the fix Chill showed playlist rows and Android Back returned to the category list. Listening history showed episode detail entries. The podcast collection reached the third page and returned to the first with two Previous page actions. This confirms paging past 100 rendered entries. A longer library playlist that requires a website continuation still needs verification.

The minimized website episode continued playing, but a return to native controls failed account proof. With the recovery change, the paused case restored a newly verified Home and explained why the player stopped. Continuity on this route remains unresolved. The source now gives ads and unknown items a pause-only Android session. No ad or headset test has confirmed it. The proposed hidden audio and video queue counterpart issue remains unconfirmed. Preserve genuine repeated entries.

Profile 2 still showed Finish sign-in, with no rows or player from Profile 1. The Google sign-in flow presented its human-verification prompt again. No challenge was submitted.

## Physical phone

The signed-in Samsung reached native results and a moving player across repeated tab changes. See [Android coverage](../docs/coverage.md) for the exact build and remaining proof, transition and audio checks.
