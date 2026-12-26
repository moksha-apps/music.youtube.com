# Android implementation plan

Problem ID: youtube-music-applet
Problem: Build an Android YouTube Music client with isolated accounts on Moksha
Spirit animal: 🐧 Penguin

Use the [site inventory](site.md). Target music.youtube.com at the repository root. Build the default embedded Kotlin Dev app with the workspace CLI. Keep the starter's versions. No private endpoints, copied credentials, stream extraction or synthetic background permission.

## 1. Prove login and continuity

Build the unchanged starter. Replace the demo with a mounted Compose foreground and an explicit website visit. Open a fresh named Session per Google login using a persisted random 16-byte handle. Keep only numbered aliases outside proof. Flush sign-in promptly. Use the visible Google flow and the site's profile picker. Reject an unsupported profile. Before switching, close overlays, cancel old jobs, stop playback and close the old session. Guard async completions by generation. Lock private rows until verifyAccount and accountScope agree. Require a site-owned stable owner signal and invalidate it on loss or change. Test A, B, A, a delayed response, Back during sign-in and process restart.

## 2. Build browsing around the player

Keep the official player mounted across routes. Start with direct website interaction for playback and mutations. Add a separate browsing context for native data when both contexts can prove the same owner. Project bounded visible rows into keyed feeds. Keep title, subtitle, artwork, source heading and validated relative destination. Use compact rows for songs and larger square covers for releases. Leave space for a persistent mini player above Home, Explore and Library. Give Search its own field and Back stack. Use large touch targets, high contrast, scalable labels, TalkBack descriptions and scroll restoration. Cancel detached thumbnails and bound the decoded cache by owner and bytes.

Follow the inventory through moods, charts, releases, podcasts, artist, album, playlist, history and library. Keep a visible website path for unsupported renderers, settings, uploads, profile selection and sharing. Show loading, offline retry, empty and unavailable separately. Test narrow width, long titles, large font, missing covers and rotation.

## 3. Transport and writes

Read actual media events and the active item. Rebind on automatic advance. Keep ads and protected video in the site. Synchronize play, pause, seek, volume, queue, previous, next, repeat, shuffle and autoplay with observed state. Preserve duplicate queue positions. Expose lyrics or episode details and Related according to the current tabs. Check time and queue after Audio or Video changes. Allow one Android media session owner. Prefer existing browser integration if reliable. Verify focus loss, headset disconnect, lock screen, Bluetooth and resumption. Pause on stop unless explicit permission is established. Never resume after a manual pause or owner change.

Keep likes, saves, subscriptions and playlist changes in the visible site until owner-bound commands with receipts are verified. Re-read the target after writes. Never retry an uncertain submission. Test a disposable playlist and cancellation. Leave existing content intact.

## 4. Acceptance

On the assigned emulator inspect each journey, Back and interruptions. Compare repeated scroll and player journeys using frame timing and time to first content separately. Check applet validation, TypeScript and the default build before each code commit. Record unsupported cases. Request Opus code review and recheck fixes. Have Astra assess MStack implications. Publish only verified changes against develop.
