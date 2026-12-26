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
