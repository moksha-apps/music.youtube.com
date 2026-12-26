# Android implementation plan

Problem ID: youtube-music-applet
Problem: Build an Android YouTube Music client with isolated accounts on Moksha
Spirit animal: 🐧 Penguin

Use the [site inventory](site.md). Target music.youtube.com at the repository root. Build the default embedded Kotlin Dev app with the workspace CLI. Keep the starter's versions. No private endpoints, copied credentials, stream extraction or synthetic background permission.

## 1. Prove login and continuity

Build the unchanged starter. Replace the demo with a mounted Compose foreground and an explicit website visit. Open a fresh named Session per Google login using a persisted random 16-byte handle. Keep only numbered aliases outside proof. Flush sign-in promptly. Use the visible Google flow and the site's profile picker. Reject an unsupported profile. Before switching, close overlays, cancel old jobs, stop playback and close the old session. Guard async completions by generation. Lock private rows until a fresh accountScope returns a non-null key. Require a site-owned stable owner signal and invalidate it on loss or change. Test A, B, A, a delayed response, Back during sign-in and process restart.

## 2. Build browsing around the player

Keep the official player mounted across routes. Start with direct website interaction for playback and mutations. Add a separate browsing context for native data when both contexts can prove the same owner. Project bounded visible rows into keyed feeds. Keep title, subtitle, artwork, source heading and validated relative destination. Use compact rows for songs and larger square covers for releases. Leave space for a persistent mini player above Home, Explore and Library. Give Search its own field and Back stack. Use large touch targets, high contrast, scalable labels, TalkBack descriptions and scroll restoration. Cancel detached thumbnails and bound the decoded cache by owner and bytes.

Follow the inventory through moods, charts, releases, podcasts, artist, album, playlist, history and library. Keep a visible website path for unsupported renderers, settings, uploads, profile selection and sharing. Show loading, offline retry, empty and unavailable separately. Test narrow width, long titles, large font, missing covers and rotation.

## 3. Transport and writes

Read actual media events and the active item. Rebind on automatic advance. Keep ads and protected video in the site. Synchronize play, pause, seek, volume, queue, previous, next, repeat, shuffle and autoplay with observed state. Preserve duplicate queue positions. Expose lyrics or episode details and Related according to the current tabs. Check time and queue after Audio or Video changes. Allow one Android media session owner. The applet owns MediaSession after checking browser focus behavior. Verify focus loss, headset disconnect, lock screen, Bluetooth and resumption. Pause on stop unless explicit permission is established. Never resume after a manual pause or owner change.

Keep likes, saves, subscriptions and playlist changes in the visible site until owner-bound commands with receipts are verified. Re-read the target after writes. Never retry an uncertain submission. Test a disposable playlist and cancellation. Leave existing content intact.

## 4. Acceptance

On the assigned emulator inspect each journey, Back and interruptions. Compare repeated scroll and player journeys using frame timing and time to first content separately. Check applet validation, TypeScript and the default build before each code commit. Record unsupported cases. Request Opus code review and recheck fixes. Have Astra assess MStack implications. Publish only verified changes against develop.

## Review decisions governing the steps above

Both Opus reviews identified missing gates. Apply these before expanding native controls.

1. In moksha.json declare main and lazy player with private feeds and the same principal reader. In page.ts check exact origin and LOGGED_IN. Digest the complete validated DATASYNC_ID locally. Return null during uncertainty and false on confirmed logout. Compare reload, restart, two logins and two channels when available. Do not create a channel to test this.
2. In MainActivity keep pending, active and deleting slots. Activate after proof and a flush request. A flush cannot guarantee persistence. Cancelled login stays pending. A slot labels a browser, never a person. Treat a changed identity as a new scope. Keep every private cache, draft and receipt scoped. On approved removal block the slot, erase scoped data and retry removeProfile at process start before opening any session.
3. Mount main first for login. Mount player separately when needed. Require equal current scopes. A website visit via showWebsite locks native data in both. After identity-sensitive visits replace stale documents and require new proof. On any mismatch or proof loss invalidate both generations, pause and clear rows, artwork, accessibility nodes and media metadata. Check stale callbacks after A to B to A and recents after backgrounding.
4. Only a new play request navigates player. Keep browsing and fallback loads on main. Mount player with autoplay enabled only for deliberate native transport. Use PICTURE while laid out for native control, TOUCH for ads and site input, COVERED after confirmed pause. A failed operation requires observation. Bind controls to generation, scope and item. Test cold start and auto advance before native queue work.
5. Retain the activity across rotation, resize, theme and font changes. On process restart restore a neutral route paused. Back dismisses overlays, collapses the player, pops navigation then leaves. Include buffering, unavailable, crash and adjustable seek states.
6. On stop, noisy output or focus loss block pending starts and explicitly pause. Check silence within a deadline. Release media controls on stop or invalidation. Test delayed headset Play. The runtime suspends WebView and drops proof. Background service and lock-screen resume require verified entitlement and a platform lifecycle design. Keep them disabled pending both gates.
