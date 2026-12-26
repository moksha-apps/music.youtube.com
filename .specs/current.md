# YouTube Music for Android

Problem ID: youtube-music-applet
Problem: Build an Android YouTube Music client with isolated accounts on Moksha
Spirit animal: 🐧 Penguin

Use the Kotlin applet at this root with the workspace MStack kit. See [site observations](../docs/site.md) and the [implementation plan](../docs/plan.md). Build with the local Moksha CLI, JDK 17 and Android SDK 37. Run applet prepare, check and build with the embedded runtime.

## Ownership

Only music.youtube.com supplies application data. Use a named browser per login. A profile number labels the local slot. It does not identify a Google owner or channel. The website handles sign-in, account selection and writes. Never persist credentials or replay actions. Clear native private state when proof expires.

## Evidence

The default Dev APK compiled, passed provider verification and opened the site on an emulator. One sign-in attempt terminated in the Chromium GPU process. A retry showed an Android responsiveness warning. Login and playback remain unverified.
