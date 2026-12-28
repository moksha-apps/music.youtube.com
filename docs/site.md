# YouTube Music interaction map

Problem ID: youtube-music-applet
Problem: Build an Android YouTube Music client with isolated accounts on Moksha
Spirit animal: 🐧 Penguin

## Evidence and limits

Observed in the signed-in T3 website at narrow width. Inventory labels describe available choices. A menu item alone proves neither permission nor success. Treat region, subscription, language, rollout and channel status as variables. Never commit a captured response or use a personal recommendation as a fixture.

## Playback and proof

Only music.youtube.com supplies applet data. A named browser slot identifies a local profile. Verify the active Google owner and channel separately. Require matching catalog and player scopes, the current document and a playable row before enabling native transport. A new document blocks playback until a deliberate site gesture or a native request for the verified item. Cancel that request on exit.

During navigation, hide private metadata and keep Pause available. Require another player match within 4.5 seconds of the last one. Stop immediately on a confirmed mismatch. Refresh the public document before retrying an inconclusive player check. Allow 21 seconds for document replacement plus 4.5 seconds for proof. The first private row has its own deadline. A slow row cannot extend the account deadline. Reuse the fresh document key within the same navigation.

A main website visit can change the account, so stop playback before opening it. Keep focus loss, browser mute and observed pause distinct. Recheck both contexts before restoring private browsing and controls.

## Find something to play

* Home starts with a horizontal strip. Podcasts sits beside activity and mood filters including commute, sleep, workout and focus. Song mixes has Play all. Rows can show several linked artists, play counts and a second release link. A title, its artist and its overflow are separate targets. Carousels mix watch and playlist links. Section captions change. Use the current heading and preserve the source order, including repeated tracks in different shelves.
* At narrow width Guide reveals Home, Explore, Library, Upgrade and saved shortcuts including Episodes for Later. The magnifier expands a search field. A query submitted with Enter reached /search. The piano query exposed community and featured playlists, artists, songs, albums, videos, profiles, episodes and podcasts. A song can link to both watch and channel. Filtering by the first link loses collaborators. Ignore hidden rows retained by client navigation. A missing shelf while the page loads does not establish an empty result.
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

A podcast watch link expanded the player. The episode exposed Audio and Video, full screen, speed, 10-second rewind, 30-second forward, Next, Up next, Details, Comments and Related. I paused it. Minimizing returned to /podcasts. The same compact Play and skip-forward controls persisted on Explore and an album. A single page can contain two visible copies of transport buttons. Use the active media element for state. Never dispatch a toggle to every match.

Album detail offered Save to library and Action menu. Track rows offered Like, Dislike and Action menu. At narrow width the first row could be covered. Scrolling a different row into view exposed Start mix, Play next, Add to queue, Save to library, Download, Save to playlist, Go to artist, View song credits, Share and Pin to Listen again. Play next and append have different insertion points. Do not deduplicate queue entries by song ID.

Save to playlist opened an empty collection with New playlist. That opened a second dialog with Title, Description, Privacy, Collaborate, Cancel and Create. Dismiss one layer at a time. On return check the selected playlist and membership before offering another save. A lost reply is not permission to create a duplicate.

## Identity and navigation probes

Switch account displayed selectable rows, Add account and Sign out. History reached /history. An improbable search still returned rows. Use an explicit empty message. The signed-in page exposed LOGGED_IN and a DATASYNC_ID matching two numeric components separated by a double pipe with an optional second value. Cross-channel stability remains unproven.

## Episode and queue follow-up

In the signed-in T3 browser, the first podcast show on /podcasts linked to a playlist. Its episode titles linked to /podcast/<id>. That detail page had watch links whose v parameter matched the episode ID. Choose a visible, same-origin link with that match. A different link near the title can lead to the publisher or a related episode.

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
