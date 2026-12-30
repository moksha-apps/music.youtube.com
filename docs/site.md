# YouTube Music interaction map

Problem ID: youtube-music-applet
Problem: Build an Android YouTube Music client with isolated accounts on Moksha
Spirit animal: 🐧 Penguin

## Evidence and limits

The first sections describe the current [adapter](../page.ts) and [Android client](../src/main/java/applet/). The [website inventory](#find-something-to-play) records earlier narrow, signed-in website visits. A label proves only that a choice was visible. Region, membership, language, rollout and channel state can change the result. The [device notes](verification.md) identify the builds tried.

## Playback and proof

[The manifest](../moksha.json) starts the catalog in main and opens player on demand. A browser slot records a local choice. It cannot prove who owns a document. On music.youtube.com, `principal` checks the site's signed-in flag and the structure of its account marker. Explicit sign-out permits the guest path. Missing, ambiguous or changing evidence withdraws private data. A digest identifies the scope and a new proof distinguishes a new check. Whether that marker separates all channel changes remains unverified.

[MainActivity.kt](../src/main/java/applet/MainActivity.kt) can reuse a known document key. Otherwise it allows six seconds to obtain the old key, then up to 15 seconds to see a different uncached key after loading. Individual observations have a 2.3 second bound. Retry delays are 200 ms before navigation and 80 ms after it. For an exact catalog visit, replacement and checking the destination share a 20 second budget. The applet checks the route and owner or guest state again at 150 ms intervals. A changed address alone cannot establish arrival.

The player requires matching scopes and current documents. During a catalog change the player guard withdraws private player details and allows Pause. It allows up to 4.5 seconds between owner matches and 25.5 seconds overall. Repeated loss signals do not renew the guard. A mismatch ends playback. These limits do not authorize showing private rows during a gap.

[Trial.kt](../src/main/java/applet/Trial.kt) keeps both pages muted. [Transport.kt](../src/main/java/applet/Transport.kt) treats a press as one request with a 90 second outer limit. A slow start, missing identity and an unanswered command have distinct limits. The start reply gets 12 seconds. A nameless wait can expire after 15 seconds. Neither deadline measures playback duration. The applet checks the same press, owner, document, occurrence, media element and source. A seek or source change invalidates earlier progress. A page can identify the song before it supplies a title. Only the same ID can borrow the pressed metadata.

After a second of muted media progress the applet checks Stop placement and both owners. It sets the 1.5 second deadline before sending confirmation. The applet compares its held state at 100 ms intervals. It does not fetch a fresh document on every comparison. The page has a separate timer. Scheduling delays can affect both. Loss of window focus also cancels preparation. A call, ad, idle prompt, changed source, missing Stop or uncertain proof can end a run. A system media count can include other apps. A browser mute acknowledgement, elapsed wall time, media progress and acoustic output answer different questions.

Mute has a 250 ms reply budget. The applet asks for pause and checks quiet separately. A failed check can force the player out of the window and close its browser. Pending closes share a result. A late reply cannot authorize a new song. A separate dialog can still obscure Stop. See the [open checks](../TODO.md#due-in-priority-order).

## Catalog identity and changes

On 29 December 2026 a public release link used `/browse/MPREb_…` and the album declared a canonical `/playlist?list=OLAK5uy_…` address. Phone observations also included the playlist address. Other observed address shapes include `/browse/VLPL…` and `/playlist?list=PL…`, and a channel path and its handle. Matching prefixes or titles alone cannot establish that two pages are the same.

The adapter accepts an explicit album list or one unambiguous list named for the original album. It can read a canonical link before the rewrite or the canonical metadata in the served browse answer for that exact album. A rewritten page cannot vouch for its own origin. The owner, route and header must agree. A song must belong to a song shelf and name the list in its watch link. A conflicting song ID, a carousel or an unrelated recommendation cannot supply a track. Later batches and retained rows still need the right list. Failure can leave out tracks or produce the album error after the original 12 second allowance.

At `3f87832` a signed-in phone opened a single and a 16-track album. The observation did not identify which evidence passed. The served answer format was seen on other public pages. The album's own embedded canonical field, live header actions and every track link remain unconfirmed.

On 30 December 2026 two wide Search transitions, Songs and Albums, showed the chip marks and rows on one list object. An early selected chip could precede the replacement answer. [Model.kt](../src/main/java/applet/Model.kt) and the adapter require matching marks and membership in the marked list for filtered rows. The list can grow. A later mixed part is passed over, while earlier confirmed rows remain. A manual retry requests that part again. These observations do not cover narrow layouts, every Home chip, empty transitions or recycled rows. Search addresses can use `+` for a space. An encoded `%2B` remains a plus.

At phone width the site showed transport actions in `ytmusic-player-controls`. The adapter also inspects the compact bar. A duplicated, hidden, covered or disabled button cannot stand in for one reachable action. An ad skip needs a current eligible target. A disabled Lyrics tab is an expected shape with no live confirmation. The site can separate a notice title and its subtext. The reader checks message and background promo renderers, including empty Library notices. More than two visible music links without readable rows for eight seconds can produce the changed-site message. A regional message depends on the site's wording.

## Account changes

[Gate.kt](../src/main/java/applet/Gate.kt) has an empty set of enabled account effects. The adapter also has an empty `settingsAims` set. Service settings therefore open on the original page even though a section reader exists. The native quality sheet has no verified site reader. [Ledger.kt](../src/main/java/applet/Ledger.kt) keeps older unresolved changes available for inspection. Putting one aside leaves it unconfirmed.

[Operation.kt](../src/main/java/applet/Operation.kt) binds a menu to one page, owner and item. It allows nine seconds to prepare the opener and up to 30 seconds to recover matching proof for cleanup. A reused label cannot authorize another target. A catalog menu can be dismissed or the page reloaded. The player never receives Escape because the player itself handles that key. An original-page visit may require finding the item and menu again.

Before proposing a native write, observe one action at a time without submitting anything. Record only the shape and whether it matches. The following are evidence to seek, not confirmed website contracts.

| Action | Evidence needed on the live control and any confirmation |
| --- | --- |
| Create or edit | Form ownership, destination playlist, initial songs, privacy, collaboration state and direction of the final action. |
| Save, move, remove or delete | Playlist identity, membership, song and occurrence identity for duplicates, selected insertion point and exact target of confirmation. |
| Save a queue | Ordered song identities, including repeats, and whether the site includes only its own queue. |
| Rate, subscribe, pin, save or hide | Target song, release or channel, current state and requested direction. A count or a translated title is insufficient. |
| History and preferences | Exact history scope, setting identity, selected value, choices and effect of confirmation. Verify the Settings destination before enabling navigation. |
| Player menus | Queue occurrence across audio and video, page boundaries, quality choices, autoplay state and whether a menu survives handoff. |

Review the observation before enabling any action. A later authorized change needs a fresh postcondition for that same target. Never resend after a lost answer. No endpoint values or private page data belong here.

## Find something to play

* Home starts with a horizontal strip. Podcasts sits beside activity and mood filters including commute, sleep, workout and focus. Song mixes has Play all. Rows can show several linked artists, play counts and a second release link. A title, its artist and its overflow are separate targets. Carousels mix watch and playlist links. Section captions change. Use the current heading and preserve the source order, including repeated tracks in different shelves.
* At narrow width Guide reveals Home, Explore, Library, Upgrade and saved shortcuts including Episodes for Later. The magnifier expands a search field. A query submitted with Enter reached /search. A search exposed community and featured playlists, artists, songs, albums, videos, profiles, episodes and podcasts. A song can link to both watch and channel. Filtering by the first link loses collaborators. Ignore hidden rows retained by client navigation. A missing shelf while the page loads does not establish an empty result.
* Explore has four large buttons. /new_releases showed a featured release, Albums & singles and Music videos. The albums shelf links to /new_releases/albums. An album can use /browse/ while artist links use /channel/ and can resolve to a handle. /charts showed a country selector, Video charts, Languages and Top artists. Keep chart rank separate from the media key. /moods_and_genres separates Moods & moments from Genres. Labels span activities, regions, languages and decades. Use the destination supplied by the site.
* /podcasts separates popular shows from popular episodes, then topic shelves. Show cards include playlist and channel destinations. Episode cards include watch, podcast and playlist destinations. Opening a show landed on /playlist with Share and Action menu. Distinguish a show from a music playlist by its surrounding renderer and labels. Preserve progress and explicit episode order.
* Artist detail exposed Shuffle, Mix, Subscribe with a count, Action menu, Top songs, Singles & EPs, Videos, Playlists and Fans might also like. Keep Mix separate from playing the first track. Subscriber counts are display text. A successful subscription needs a changed button on this artist.
* /library offered Playlists, Songs, Albums, Artists, Profiles and Podcasts. Keep profiles in the library separate from Google sign-in slots. The avatar menu contains History and Upload music. Uploaded music is a distinct source. Never infer an upload from a matching catalog title.

## Account and settings

Open the avatar button in the top bar. The menu includes channel creation, upgrade, Switch account, Sign out, Upload music, History, Settings, policies, Help and Send feedback. The narrow Settings dialog replaces its category list with the chosen panel. Back returns to the list. Dismiss exits the dialog. Inspected all eight panels without changing values.

| Panel | Controls and implications |
| --- | --- |
| General | Restricted Mode can change which songs appear. |
| Playback | Audio quality, Dynamic queue and Continue listening on connected devices. Queue membership can change independently of native taps. |
| Downloads | Clear downloads. Its presence does not grant offline rights. |
| Privacy & data | Manage, clear or pause watch history, clear or pause search history, manage feedback and import playlists. These can affect other devices. |
| Channel settings | Photo and details on YouTube, sharing On repeat and personal mix, public playlists and videos. |
| Recommendations | Pick music languages and artists. |
| Language & location | Separate location and language selectors. Labels cannot be stable identifiers. |
| About | Terms and privacy links. |

## Playback and changes

A podcast watch link expanded the player. The episode exposed Audio and Video, full screen, speed, 10-second rewind, 30-second forward, Next, Up next, Details, Comments and Related. The visit included Pause. Minimizing returned to /podcasts. The same compact Play and skip-forward controls persisted on Explore and an album. A single page can contain two visible copies of transport buttons. Use the active media element for state. Never dispatch a toggle to every match.

Album detail offered Save to library and Action menu. Track rows offered Like, Dislike and Action menu. At narrow width the first row could be covered. Scrolling a different row into view exposed Start mix, Play next, Add to queue, Save to library, Download, Save to playlist, Go to artist, View song credits, Share and Pin to Listen again. Play next and append have different insertion points. Do not deduplicate queue entries by song ID.

Save to playlist opened an empty collection with New playlist. That opened a second dialog with Title, Description, Privacy, Collaborate, Cancel and Create. Dismiss one layer at a time. On return check the selected playlist and membership before offering another save. A lost reply is not permission to create a duplicate.

## Identity and navigation probes

Switch account displayed selectable rows, Add account and Sign out. History reached /history. An improbable search still returned rows. Use an explicit empty message. The signed-in page exposed LOGGED_IN and a DATASYNC_ID matching two numeric components separated by a double pipe with an optional second value. Cross-channel stability remains unproven.

## Episode and queue follow-up

In the signed-in browser, the first podcast show on /podcasts linked to a playlist. Its episode titles linked to /podcast/<id>. That detail page had watch links whose v parameter matched the episode ID. Choose a visible, same-origin link with that match. A different link near the title can lead to the publisher or a related episode.

The expanded episode player showed Audio and Video. Both were buttons under ytmusic-av-toggle. Audio used .song-button. Selecting it changed aria-pressed to true and cleared that state on .video-button. The episode player exposed rewind and fast-forward where the music controls normally appear. Hidden previous and next buttons remained in the document. Check layout, disabled state and visible copies before dispatch.

Up next used ytmusic-player-queue-item. The selected row carried the selected attribute. Child elements supplied .song-title, .byline and .duration. Keep source order and repeated entries. Do not infer that a partial DOM contains the whole station. Player controls and the queue are independent of the library.

On Android a direct episode watch visit can show only Start playback. Duration and queue metadata were available even while playback had never started. Require elapsed time to advance before treating the visit as a playback pass.

## Library and playlist follow-up

The website used /library/playlists, /library/songs, /library/albums, /library/artists, /library/podcasts and /library/profiles. Inside Artists, Subscriptions opened /library/subscriptions. Inside Podcasts, Channels opened /library/podcast_channels. Clear filters returned to the library. The chip anchors carried selection state but lacked usable href values. These paths came from observing the address after selection.

On the emulator, New playlist opened a dialog. Privacy initially read Public. The Public and Unlisted choices required a channel. Private said only the owner could view the playlist. Verify the privacy button again after typing. The title and description fields, switch and footer can move when the keyboard opens. Read a new snapshot for each action. After creation the website navigated to playlist detail. Edit playlist reopened the fields. Verify the changed description on detail after Save.

A playlist with zero tracks can still show several playable suggestions. Only rows inside ytmusic-playlist-shelf-renderer count as entries. The header action menu and the individual track menu are different controls. The track menu exposed Play next, Add to queue, Remove from playlist and Share. Removal showed Undo. Verify the track count again after returning. The native playlist screen now groups separate suggestions outside the saved list.

The queue on an episode may have one selected item. A menu button can have dimensions while its computed visibility is hidden. Do not offer a native action based on geometry alone. Verify queue entry identity again before each gesture. The official player provides the Up next tab when per-item controls are unavailable.

## Discovery, paging and minimized playback

The signed-in Moods & genres page exposed 49 navigation buttons in this session. A button such as Chill held text inside a button element without an anchor. Clicking it replaced the category list with playlist shelves. The page could keep /moods_and_genres during that replacement. Identify the live button and the document, then watch the rows. Reopening the directory on Back restored the category buttons.

The episode player retained a same-origin watch link in the player title after minimizing to /podcasts. Its v parameter matched the expanded episode. Use the player link where available and fall back to a watch address. Neither ID establishes ownership. Keep Pause accessible if the item is changing. Do not retain song metadata or seek and skip actions during an ad.

A long catalog can contain more than a hundred rendered entries. The native list reads 50 at a time plus any detail header. Page changes require the same account, route, document and current batch. A site continuation and another batch already in the document are separate cases. Keep a website link when completion is unknown.
