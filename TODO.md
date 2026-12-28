# YouTube Music tasks

The sections follow the [product specification](SPEC.md). Each section describes the current implementation. Checked items record evidence from the source, host checks, sample renders or device runs. Use synthetic accounts and content for changes. Dismiss sharing previews without sending.

## Evidence

- [x] ✅ TypeScript, 37 [adapter checks](tests/page.test.mjs) and four [JVM suites](tests/host.sh) passed. The signed default Dev APK matched the Reader resource at `res/raw/moksha_reader.js`, browser policy and two font notices. Run `node --test tests/page.test.mjs` and, after the Dev build, `sh tests/host.sh`.
- [x] ✅ At `0faced5`, Android Layoutlib rendered the welcome, guest and Search screens with sample data in Moksha theme. The welcome banner clips to its bounds. All nine labels across the two browse grids exceeded 4.5:1 contrast in those renders.
- [x] ✅ Earlier Samsung checks opened guest website results with the query intact, switched WebView to GeckoView and back in signed-out Moksha Settings, and retained Classic dark after relaunch.
- [x] ✅ The signed default Dev APK at `0faced5`, version code 0, installed in place on a Samsung SM-M307F. One cold `am start -W` reached the protected activity in the foreground with TotalTime 2361 ms. Android classified 17 of 38 frames as janky in the first 10 seconds. This was a debuggable build on a variable network. Android stopped the UI reader. This run establishes neither signed-in screen behavior nor playback.
- [x] ✅ At `975cdac`, the standard Search render on the host matched the previous image byte for byte. At 200% text size the New releases label wrapped and its tile grew to fit. The lowest contrast among the five visible labels was 8.63:1.
- [x] ✅ The Samsung SM-M307F accepted the Dev update at `975cdac` in place with the same signer and version code 0. The first cold launch after the update took 2354 ms to first display. Android classified 26 of 37 frames as janky in the first 10 seconds. This debuggable run on a variable network confirmed only that the protected activity reached the foreground. It did not verify playback.

See [earlier device results](docs/verification.md) for the specific revisions tested. A moving timer or selected queue entry cannot establish audible output.

## 1. Listeners and channels

The welcome banner clips its artwork to its own bounds. Settings sits above the scrollable profile and appearance choices. When signed out, the fixed footer offers sign-in and guest access. The applet stores separate browser profiles. Removing a profile erases its local sign-in and site data. Google sign-in, channel selection and onboarding run on the website.

- [x] ✅ Adapter checks require explicit sign-out and an unambiguous account menu. Host checks cover invalid and duplicate profiles, pending removal, selection after filtering and invalid library choices.
- [ ] Check both footer buttons, banner edges and scrolling to Classic dark at large text sizes. Open a guest destination and return to profiles.
- [ ] Verify first sign-in, skipping artist picks, choosing among multiple libraries and signing in again after expiry. The applet has no separate channel picker. Check pending sign-in and a channel change on the site.
- [ ] Add two profiles and switch accounts and channels. Confirm cancellation preserves playback, confirmation stops playback before saving browser data, and each library and its recommendations stay separate after restart.
- [ ] Check that Move up survives relaunch without changing the active profile or interrupting playback. Verify Reconnect, synthetic profile removal and failed storage writes. A failed save must not trigger deletion on restart.

## 2. Home and listening history

Home groups the first consecutive rows into a shelf when enough covers exist. It reads site filters and supplied play links. Holding a supported row or tapping its menu reveals links and options. Opening the catalog website stops playback. History supports filtering and sorting on the loaded page.

- [x] ✅ Adapter checks cover replaced shelves, repeated rows, stale menus and mood buttons. Rating reads require a matching watch link and one consistent pair of Like and Dislike controls. Before sharing, the applet verifies that the catalog and player belong to the same account and checks the live track. The shared link keeps only the watch ID.
- [ ] Compare shelf order and repeats with the site. Check Listen again, Quick picks, Play all, personal, discovery, new-release and replay mixes, albums and videos. Find a mix in Search. Start a track, a mix and shuffle where offered.
- [ ] Pull to refresh, cancel a short pull and go Back during reload. Change mood or select podcasts. Check repeated taps, replaced buttons and return to the original shelf.
- [ ] Verify artist, album and credit links, rating display and the selected row's website menu. Check hidden and stale controls and the playback warning. Preview song, episode, channel, mix and playlist links.
- [ ] On the website check Like, Dislike, Start mix, Play next versus append, saving to a playlist or library, eligible downloads and pinning to Listen again. Check feedback, Undo and effects on YouTube. Native edits need independent confirmation and recovery after an interrupted change.
- [ ] Find a prior play. Verify individual removal, pause and clear on the website. Keep watch history separate from search history.

## 3. Discovery and episodes

Guests open Charts, New releases, Moods and Podcasts on the website. The signed-in catalog can open these destinations in the applet. Country selection goes to the website. Explore, New releases, Moods and Podcasts offer Find on page and a choice of site order, A to Z or Z to A. Sorting stays within each section. Home and chart ranks keep their original order.

On pages with episode rows, filter by Unplayed, In progress or Played when those states appear. Newest first uses supplied calendar dates and leaves undated episodes at the end. Filters cover the loaded page and exclude playlist suggestions. A missing progress label stays unknown unless the site explicitly offers Resume. The applet passes the supplied resume link to the player without calculating a position from rounded time left.

- [x] ✅ Adapter checks tie progress to the episode and chapter timestamps to the current track and time. They reject contradictory labels, conflicting dates and ambiguous or unrelated resume links. JVM checks cover episode filters, equal dates, repeated entries and missing data.
- [ ] Check sorting and filtering in Explore, new albums, singles and videos, moods and genres. Confirm that shelf actions stay with the section and that Back closes the order choices. Verify chart ranks and country changes. Compare popular shows, episodes and topic shelves with the site.
- [ ] Check show cadence, notifications, newest and unplayed episodes. Identify missing fields and actions in the show view.
- [ ] Check show pages for episode links, progress labels, absolute dates and resume links. Verify filters across pages, the episode description, played status, time left and Save for later. Confirm the player actually resumes at the supplied position. Jump to a chapter in Details. Reject another episode's timestamps and jumps outside the duration.

## 4. Finding music

Signed-in Search keeps up to 12 phrases in this session. Forget and Clear affect this list only. Browse tiles and recent phrases have button roles. Forget is a separate button. As the listener types, Search suggests up to five titles and linked credits on the current verified page. It ranks exact and prefix matches first and excludes phrases already visible in the recent list. The applet sends the query only on submission. The microphone requests Android speech recognition. Library and Uploads scopes require matching website links.

- [x] ✅ Adapter checks reject conflicting scope links and distinguish an explicit empty result from a failure. JVM checks cover accent and case matching, reordered words, duplicate phrases, replacement pages and the five-result limit.
- [ ] Check recent queries and shortcuts before keyboard focus. Try a live suggestion with the keyboard open and confirm it disappears on account change. Verify TalkBack button names and focus order for guest tiles, rerunning a query and Forget. Check Clear and website history separately.
- [ ] Confirm the applet rechecks the account before showing a voice query for review. Test cancellation and unavailable speech recognition. Assess service suggestions beyond loaded titles and whether hum search is available.
- [ ] Compare catalog, Library and Uploads results. Verify filters for songs, videos, artists, albums, community and featured playlists, profiles, podcasts and episodes.
- [ ] Repeat queries with delayed results, empty results and final pages. Check Back restores the shelf and stale pages cannot replace newer results.

## 5. Now playing

The mini-player and expanded player use a separate website player. Controls require matching catalog and player accounts. The applet keeps Pause reachable during recovery. Moving video, quality, captions, rating changes and item menus use the website player.

- [x] ✅ Host checks cover buffering, late play replies after Pause, media errors, ad restrictions, current menu targets, episode speed, seek limits and Android media button choices.
- [ ] Verify audible music, radio, mixes, video and episodes while browsing and after automatic advances. Expand and collapse without restarting. Swipe down to collapse and across artwork with previous or next available.
- [ ] Check seek, previous, play, pause, next, shuffle, repeat including one song, volume and mute. Switch between audio and video. Check full screen, quality and captions on the website.
- [ ] Check episode speed and 15-second jumps in place of song skips. Verify timer expiry, continued timing during catalog navigation and cancellation on Stop or a website visit.
- [ ] Verify ad position, sponsor and countdown. Allow Skip only for one live eligible button. Reject stale taps after the ad changes. Hide track controls and private song details during ads.
- [ ] Compare playback details with speed, duration, buffering and video dimensions. Do not infer bitrate. Check service support for reporting and output device selection. Neither has a dedicated applet control.

### Up next

The applet pages through 25 loaded entries at a time. Plan order lets the listener move or remove playable entries on one page, clear the plan and undo the last edit. Each play requires a tap. The service retains its queue and autoplay. The applet reads the source, tuning and autoplay when present. Save queue opens a site dialog for review.

- [x] ✅ JVM checks cover moves, removal, clearing and one-step Undo. Synthetic checks distinguish repeated songs, reject reordered queues and stale buttons, confirm selection by occurrence and leave the save dialog unsubmitted.
- [ ] Check duplicates across pages, unavailable entries, search, Clear and Current item. Compare the selected occurrence with the visible website queue after shuffle, repeat and automatic advance.
- [ ] Reopen a plan, undo an edit and use Play first or Play next. Check a changed queue invalidates the plan. Confirm a timeout never repeats a play request.
- [ ] Check the source, selected tuning and autoplay. Verify popularity, discovery, depth, energy and decade options on the website. Check Save queue opens the right dialog and refuses stale or missing controls. Verify reorder, removal and clearing on the website. Native service edits still need precise targets and confirmation.

### Lyrics, Comments, Details and Related

The applet reads identifiable player panels and offers the website when content is missing. Comments are read-only in the applet. Lyrics follow a line only when the site marks it active.

- [x] ✅ Adapter checks cover stale panels, ambiguous comment tabs and the active lyric line.
- [ ] Check fixed playback controls in each panel and Up next. Verify missing tabs, static lyrics, manual scrolling, Follow and line sharing. Play a Related item and return to its queue.
- [ ] Check comments load for the right item. Verify sorting, liking, writing and replies on the website with synthetic content.

## 6. Artists and releases

Detail pages use supplied descriptions, linked credits, numbered rows and play, shuffle or mix links. Subscription, recommendation and profile changes remain on the website.

- [ ] Compare artist reach, songs, releases, performances, videos, playlists, similar acts and biography with the website. Check missing actions and distinguish a mix from playing the first song.
- [ ] Verify subscription and exclusion controls, feedback and effects on YouTube. Check album saving, track numbers, plays, explicit labels, durations, alternate versions and related releases.
- [ ] Check public playlists and top artists on profiles. Verify profile editing and privacy routes on the website.

## 7. Library and offline listening

The applet stores collection, sort order and list or grid choice per profile and account scope. Text filters apply to one loaded page. The Sort button lists site order, A to Z and Z to A. Playlist search and sort exclude suggestions. The applet can open New playlist and Edit playlist dialogs. The website handles submission and membership changes.

- [x] ✅ Adapter checks require explicit empty notices, separate playlist and track menus and reject edit launchers for automatic lists. JVM checks preserve headers, suggestions, section boundaries and repeated titles in both sort directions.
- [ ] Check playlists, songs, albums, artists, podcasts and profiles after relaunch and Reset library view. Verify filters across collection and page changes, channel isolation and preference removal when forgetting a profile.
- [ ] Keep Liked music, Episodes for later and New episodes distinct. Verify names and order remain protected. Test empty playlists with suggestions, title sorting, search, sharing and stale or missing menus.
- [ ] Use a synthetic playlist to check creation, privacy, channel requirements, cancellation, rename, collaboration and deletion. Verify adding, moving and removing tracks and returning to the updated list.
- [ ] Establish offline rights for eligible Premium content and owned uploads. The applet has no offline store. Verify what remains playable during outages, regional restrictions and expired sessions before offering downloads.

## 8. Preferences and help

Moksha theme is the default. Classic dark is optional. The expanded player stays dark in both. The illustrated browse tiles can grow with wrapped labels and keep the dark background behind the text. Both themes use Zen Maru Gothic for text and IBM Plex Mono for counts and times. Moksha Settings is available before sign-in. Android handles alarm, timer, notification, sound and app storage shortcuts.

- [x] ✅ Both font licenses ship with the applet. About and help includes the version or development label, independence notice and guidance for reporting problems without private details. Its Moksha Settings button opens the panel that lists the offline licenses.
- [ ] Open Moksha Settings from About and help and read both font notices to the end under Licenses while offline. Verify the website routes to support, terms and privacy. The standalone SDK exposes no applet update check.
- [ ] Check large text, mixed scripts and contrast in both themes on a phone. Check tile wrapping on the phone, switch themes during playback and restore Moksha theme.
- [ ] Check unavailable browser fallback and authenticated website return in WebView and shared GeckoView. Verify Android shortcuts and missing handlers.
- [ ] Check website account and Settings entry, channel management, Premium, Family Center, language, chart location and Google data. Verify fresh account checks on return.

### Listening preferences

Check which of these choices the website and Android offer before adding applet controls.

- [ ] Verify restricted mode, explicit labels, inclusion of YouTube likes and remembered save destination. Explain effects on other YouTube clients before a change.
- [ ] Check separate mobile and Wi-Fi quality, including 48, 128 and eligible 256 kbps modes. Verify autoplay, dynamic queue, connected devices, silence skipping, volume leveling, unplug pause and Android equalizer access.
- [ ] Check download quality, Wi-Fi restriction, smart mixes, automatic episodes, used and free space and clearing downloads.
- [ ] Verify playlist import, feedback, restoring excluded artists, language and artist choices and recommendation reset.
- [ ] Check new release, podcast, mix and collaboration alerts, quiet hours and Android notification permissions.

## Recovery and performance

- [ ] Check warm return, slow sign-in and an account mismatch during playback against the [account deadlines](docs/site.md#playback-and-proof). Hide private content during checks. Verify Pause during startup, buffering and recovery. After a media error check that only Pause, Stop and website access remain.
- [ ] Distinguish empty history, library, queue and downloads from network failure or denial. Require an explicit site notice for an empty queue. Verify retry, reconnect and update guidance for each recoverable case.
- [ ] Check the foreground media notification, headset buttons and episode jumps before and after Android 13. Failed playback, ads and account changes must retire old commands. Check delayed commands, audio focus loss, unplugging and Bluetooth changes.
- [ ] Verify leaving the app or locking the screen silences playback and retires the notification. Check return to a paused item. Background and screen-off listening still need service permission and device verification.
- [ ] Measure live catalog refresh with a changed row, a replaced shelf and cached artwork. Repeat the [queue and panel measurements](docs/verification.md) with the same warmup. Separate reopen time, first live content, panel latency and frame timing. Host measurements exclude browser layout and Android rendering.
