# YouTube Music for Android

Problem ID: youtube-music-applet
Problem: Build an Android YouTube Music client with isolated accounts on Moksha
Spirit animal: 🐧 Penguin

Use the Kotlin applet at this root with the workspace MStack kit. See [site observations](../docs/site.md) and the [implementation plan](../docs/plan.md). Build with the local Moksha CLI, JDK 17 and Android SDK 37. Run applet prepare, check and build with the embedded runtime.

## Ownership

Only music.youtube.com supplies application data. Use a named browser per login. A profile number labels the local slot. It does not identify a Google owner or channel. The website handles sign-in, account selection and writes. Never persist credentials or replay actions. Clear native private state when proof expires.

## Evidence

The default Dev APK compiled, passed provider verification and opened the site on an emulator. One sign-in attempt terminated in the Chromium GPU process. A retry showed an Android responsiveness warning. Login and playback remain unverified.

### Emulator follow-up

At 03bda78 the default Dev build, provider checks and strict TypeScript compilation passed. Lint reported zero errors and eight warnings. On the dedicated Android 17 emulator, adding a second profile showed Finish sign-in. Cancelling removal preserved both profiles and switching back restored the first selection. Neither profile was authenticated.

Android Settings responded after a cold boot and the emulator reached the music host. The running graphics backend still reported the host translator. Chromium aborted in gl_version_info.cc with an empty version string. Disabling activity acceleration in a temporary Dev manifest did not resolve it. That change was discarded. Android Settings later stopped responding too.

Before concluding anything about the adapter, confirm stable WebView rendering and network access. Repeat Google sign-in and channel selection, then verify live rows, track changes, scrubber gestures and accessibility actions, headset controls, background silence and owner changes. No performance claim follows from this run.

### Signed-in emulator follow-up through 9626ba3

Moksha_Verify_API_37_3 on emulator-5554 booted with ANGLE SwiftShader and OpenGL ES 3.1. Android Settings responded and the host resolved after boot. Google sign-in succeeded in the profile browser. The signed-in session survived in-place Dev upgrades and a second cold boot with audio enabled. The second slot remained unsigned. Opening it removed the first profile's catalog and transport. Returning to the first slot restored Home.

Home and Podcasts populated. Search sometimes lost account proof while the website still showed the correct results. Reload Home restored the catalog. The app locks the previous results while it checks the account. The applet passed prepare, check, strict TypeScript compilation and the default embedded Dev build.

Podcasts opened a show, its episodes, an episode detail page and the official player. Returning showed duration, a seek bar, Audio, Video and Up next. The queue panel showed the selected item. Closing it restored the episode. The website required Start playback. Two T3 inputs did not dismiss it. Native Play reported that the website needed attention. The clock stayed at zero on both reads.

Before publication verify sustained playback, automatic transitions, queue edits, lyrics, audio and video continuity, Android controls, focus and interruption behavior. Exercise two authenticated Google accounts and channel changes. Recheck slow search loads, list stability and restoration. Exercise playlist and library actions and settings. No background entitlement, performance result or feature parity has been established.
