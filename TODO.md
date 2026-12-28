# YouTube Music tasks

Use the matching sections of the [product specification](SPEC.md) for scope. An unmarked task can still need assessment.

## 1. Listeners and channels

- [x] ✅ The signed-out welcome clips the orbit banner to its own bounds. Settings sits above the scrollable account and appearance controls. Sign in and guest listening share the fixed footer.
- [ ] Check the banner edge, both footer buttons and scrolling to Classic dark at large font sizes on a phone.
- [ ] Sign in for the first time.
- [x] ✅ A signed-out guest search on Samsung opened website results with the query intact.
- [ ] Check guest discovery, website return and account switching. Native playback requires matching signed-in owners.
- [ ] Sign in again after the session ends.
- [ ] Verify cancelling a switch keeps playback active and confirming stops it before profile flush. Check pending sign-in and channel selection on the website.
- [ ] Confirm Move up survives relaunch and leaves playback and the selected browser profile unchanged.
- [x] ✅ Host preference checks cover invalid and duplicate profiles, pending removal, selection after filtering and invalid library choices.
- [ ] Check removal of a synthetic local profile, storage failure and Reconnect. Confirm a failed save does not trigger deletion on relaunch.

## 2. Home and listening history

- [ ] Play something from Home.
- [ ] Verify pull to refresh, cancelling a short pull and Back during a reload.
- [ ] Verify the site’s Home filters and mood directory. Check a changed button, selection, repeated tap and return from a mood.
- [ ] Listen to a mix.
- [ ] Line up a song.
- [x] ✅ The player reads ratings only from a matching watch link and a unique pair of visible Like and Dislike controls. Synthetic checks reject conflicting states and stale items.
- [ ] Check rating visibility and the website player on a signed-in account. Leave changes on the website until independent confirmation and interrupted-write recovery are available.
- [ ] Pin to Listen again.
- [ ] Verify that long press and overflow open the selected occurrence’s website menu. Check stale rows, hidden controls and the playback warning.
- [ ] Save a song to a playlist.
- [x] ✅ Sharing the current item checks both owners and the live player. The link contains only the watch ID. Host checks cover ads, failures, stale items and extra parameters.
- [ ] Check the share preview for the current item, channels, episodes, mixes and playlists on a phone. Dismiss without sending.
- [ ] Find something you played before.
- [ ] Remove one song from history.
- [ ] Pause or clear history.

## 3. Discovery and episodes

- [ ] See what's new.
- [ ] Check chart ranks and the country selector on the visible website.
- [ ] Explore a mood or genre.
- [ ] Check episode progress labels and chapter jumps in Details. Reject timestamps for other episodes or outside the playable duration.
- [ ] Save an episode for later.
- [ ] Act on an episode or show.

## 4. Finding music

- [x] ✅ Guest discovery and recent searches expose button roles. Forget remains a separate action.
- [ ] Check TalkBack focus order, search and Forget on a phone.
- [ ] Search for music.
- [ ] ⚠️ Check the Library and Uploads search tabs when YouTube Music supplies matching links. The local library filter covers one page at a time. Verify it follows collection and page changes.
- [ ] Verify Android speech recognition, cancellation and unavailable recognition. Confirm the result appears for review after renewed profile proof.
- [ ] Verify deleting a single recent search and clearing this session. Website history stays separate.

## 5. Now playing

- [ ] Verify horizontal artwork swipes with available previous and next controls. Swipe down to collapse without restarting playback.
- [ ] Watch the video.
- [ ] Verify podcast speed, time left and 15-second jumps on an episode with seekable duration. Check that advertisements disable these controls.
- [x] ✅ Up next offers a session plan for playable entries on one loaded page. Move, remove, clear and undo affect that plan only. Play first and Play next each request one website occurrence on a tap.
- [x] ✅ Synthetic checks distinguish duplicate songs, reject changed order and stale controls, and require the requested occurrence for selection feedback.
- [ ] Verify plan playback, closing and reopening Up next, changed queues and unconfirmed selection on a phone. Check audible output separately from selection.
- [ ] Check reorder and removal on the website. Native edits to the service queue still need an exact target and independent confirmation.
- [ ] Verify the queue source, selected filter and autoplay when visible in Up next. Change tuning and autoplay in the website player.
- [ ] Verify the Save queue handoff opens a dialog for the selected queue and leaves submission on the website. Check stale entries and missing controls.
- [ ] Verify clearing the service queue on the website. Clearing a session plan leaves that queue intact.
- [ ] Verify active lyric highlighting, scroll to stop following, resume and share a line without sending. Static lyrics have no time data.
- [ ] ⚠️ Check reading comments in the native player. Verify sorting, writing and replies on the visible site using synthetic content.
- [ ] Verify the sleep timer expires during playback, persists across catalog navigation and cancels on Stop or website handoff.
- [ ] Check the video settings and current item menus. Verify quality and captions through the site player without inferring bitrate from dimensions.
- [ ] Play on another device.
- [ ] Compare playback details with observed speed, buffering, duration and video dimensions.
- [ ] Deal with interrupted playback.

## 6. Artists and releases

- [ ] Verify the artist description, site-supplied Play, Mix or Shuffle links and numbered release rows. Check missing actions and an alternate version.
- [ ] Subscribe to an artist, or hide one.
- [ ] Save or act on an album.
- [ ] Look at a profile.

## 7. Library and offline listening

- [ ] Verify collection, layout and order after relaunch and Reset library view. Check channel isolation and removal of preferences when forgetting a profile.
- [ ] Check the New playlist website dialog. Verify privacy, channel eligibility, cancellation and the resulting list using a synthetic account.
- [ ] Add songs to a playlist.
- [ ] Verify the Edit playlist website dialog only for eligible playlists. Check stale buttons and automatic lists.
- [ ] Remove or move one song.
- [ ] Verify title sorting and search within the loaded playlist page. Exclude suggestions from search and leave the saved order intact.
- [ ] Work on a playlist together.
- [ ] Verify the playlist header menu opens separately from a track menu. Check automatic playlists and the fallback when no menu is visible.
- [ ] Delete a playlist.
- [ ] ⚠️ Verify entitlement and offline playback for Premium content and owned uploads. The applet has no verified offline store.

## 8. Preferences and help

- [x] ✅ The signed-out startup screen exposes Moksha Settings and the Dev APK contains the matching browser policy.
- [x] ✅ On Samsung, selecting GeckoView in Moksha Settings reopened the activity with GeckoView selected. Switching back restored WebView.
- [ ] Check unavailable-engine fallback and authenticated website return in both browsers.
- [x] ✅ The signed-out applet defaults to Moksha theme. Classic dark remained selected after a full relaunch.
- [x] ✅ Moksha and Classic dark use Zen Maru Gothic for text and IBM Plex Mono for counts and times. Both font licenses ship in the APK. The expanded player keeps its dark palette in both themes.
- [ ] Check mixed scripts, large text and contrast on a phone. Switch themes during playback and return to Moksha theme.

- [ ] Check Android alarms, timers, notifications, sound and storage, including missing handlers. Verify Settings and the account menu open the right website surface and return under fresh proof.
- [ ] Change the default audio quality.
- [ ] Free up space.
- [ ] Import playlists from another service.
- [ ] Let a song or artist back in.
- [ ] Reshape recommendations.
- [ ] Update the applet when the site changes.

## Interaction details

- [ ] Check that the Search tab shows recent queries and browse shortcuts before keyboard focus. Verify local suggestions and result section filters.
- [ ] Verify shelf Play all and Mix using the supplied watch and playlist destination. Check pinning and credits in the selected item menu on the site.
- [ ] Verify ad attribution and countdown when shown. Confirm Skip appears only with a unique live site button and stale controls cannot skip a later ad.
- [ ] Check fixed transport in Up next, Lyrics, Comments, Details and Related. Verify the visible website fallback if the active tab has no identifiable panel.
- [ ] Protect the names and ordering of automatic playlists.
- [ ] Explain when a change also affects YouTube.

## Listening preferences

- [ ] Verify restricted mode, explicit labels, YouTube likes and the save destination on the website. Check the effect on the library and other YouTube clients before offering native changes.
- [ ] Choose mobile and Wi-Fi quality separately with 48, 128 and eligible 256 kbps modes.
- [ ] Configure autoplay, dynamic queue, connected devices, silence skipping, volume leveling, unplug pause and Android equalizer.
- [ ] Control download quality, Wi-Fi restriction, smart mixes, automatic episodes, used and free space and clearing downloads.
- [ ] Manage watch and search history separately. Import playlists, revisit feedback and excluded artists, choose languages and artists or reset recommendations.
- [ ] Set new release, podcast, mix and collaboration alerts, quiet hours and Android notification permissions.

## Recovery and decisions

- [ ] Verify fixed playback controls during buffering and Pause during startup. Trigger a media error and check that only Pause, Stop and the website player remain available.
- [ ] Check explicit empty history and library notices on the device. Verify empty queues require an explicit site notice and distinguish empty downloads from network failure.
- [ ] Offer permitted downloads during outages, regional restrictions or session expiry and show retry, reconnect or update as appropriate.
- [ ] Determine whether the service offers hum search. The microphone currently starts Android speech recognition only.
- [ ] Confirm playlist collaboration, automatic lists, offline rights, ads, remote devices and error handling against the service.
- [x] ✅ Host checks cover button selection, buffering, 15-second jumps and suppression during ads and errors. Run `sh tests/host.sh` after the default Dev build.
- [ ] Check the foreground media notification, headset buttons and podcast jumps on Android before and after Android 13. Verify failed playback, ads and account changes retire the old controls.
- [ ] Check that locking the screen or leaving the app stops playback and removes the notification. Background and screen-off playback need service permission and device verification.

## Remaining verification

- [x] ✅ Synthetic adapter checks cover sign-out, account menus, search scopes, empty notices, playlist dialogs, repeated entries across pages, player tabs, queue targets, ads, episode chapters, speed and seek guards. Run `node --test tests/page.test.mjs`.
- [ ] Measure catalog refresh on a live device with a changing row, a fully replaced shelf and cached artwork. Host checks exclude browser layout and Android rendering.

- [ ] Switch between two authenticated accounts and channels, cancel a switch and restart. Check warm return, slow proof and a mismatch during playback against the [account deadlines](docs/site.md#playback-and-proof).
- [ ] Compare repeated searches, empty results and final pages with delayed documents. Verify Back restores the selected shelf and an old page cannot replace a newer result.
- [ ] Check music, video, mixes, radio, ads and denial separately. Confirm audible output across automatic advances, focus loss, Bluetooth changes, delayed headset commands and background return.
- [ ] Exercise queue duplicates across pages, unavailable items, reorder, shuffle, repeat and autoplay. Confirm the selected occurrence and compare the visible queue with the site.
- [ ] Check missing lyrics, Related and return to the current queue on a music track. Verify playlist changes on authorized fixtures and inspect sharing without sending.
- [ ] Repeat [queue and panel measurements](docs/verification.md) with the same warmup and distinguish app reopen time from panel latency.
