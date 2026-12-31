# YouTube Music delivery checklist

The [product guide](SPEC.md) describes what a press does today. The tables below compare the design with the implementation at `98cb425`. [Device evidence](docs/verification.md) ends at an earlier build.

**This version is silent on purpose.** [Trial.kt](src/main/java/applet/Trial.kt) sets `AUDIBLE` to false and `ALONE` to true. One deliberate press can start one muted run. The 1.5 second limit starts just before the confirmation request. The original page stays muted too. Guest listening hands off to that page. Android Home, switching apps and calls pause playback in silence. Returning never authorizes a restart.

## Due in priority order

### 1. Keep sound off until the stop conditions hold

- [x] ✅ [Transport.kt](src/main/java/applet/Transport.kt) and [page.ts](page.ts) limit a run to its verified occurrence. [Desk.kt](src/main/java/applet/Desk.kt) shows Loading after a press until the page gives a song ID. It borrows the pressed title and cover only for the same owner and ID. [MainActivity.kt](src/main/java/applet/MainActivity.kt) preserves the saved position and path when closing. If the site opened a different song and it was never saved before its run ended, the bar returns to the earlier saved song under its own name. Without a named record the bar can disappear.
- [ ] Verify both redirects on a phone. Press one song and let the page return another without a title. Expect Loading and no Play without an ID. For a named replacement choose Play this one. Close before and after saving it. Check the fallback above, then reopen a saved replacement at its own position. A failed start must preserve the earlier place. Repeat after process death and with an older unnamed record in [Kept.kt](src/main/java/applet/Kept.kt).
- [ ] Repeat the silent run on the final code. Confirm both initial mutes before navigation or video display. A refused mute must keep the affected page shut. Confirm one start, visible Stop before release, muted progress on one source, timely pause or closure and a settled bar. Try a fresh row after completion. No stuck Loading, stray Next, unexplained refusal, automatic successor or media focus. Check a queue addition and the Play it offer after Skip now. Neither may start a song without a deliberate press.
- [ ] Interrupt preparation, the pending reply and the run itself with Home, app switch, lock, a call, lost window focus, rotation, proof loss, an ad, an idle question, a seek and a replacement document, media element or source. Each must invalidate stale work. Check refusal, delay, cancellation, late success and concurrent close. A missed answer must block new starts until mute or closure is confirmed. Test the player both visible and hidden.
- [ ] ⚠️ A separate dialog can cover Stop while silence is uncertain. In [Shell.kt](src/main/java/applet/Shell.kt) and [Trial.kt](src/main/java/applet/Trial.kt), keep Stop reachable in the foremost window without account proof, or establish quiet before opening it. Verify the row takes only its own touches and disappears on confirmed closure. Check Pause through a stale player update.
- [ ] Before any audible trial, repeat the failure cases with the proposed sound change under simulation. The earlier alternate build lacked a clean result. Review the exact change, keep the one-song restrictions independent, and settle what the SDK can confirm about browser mute, late replies and actual output. Require fresh matching owners, current documents, one control and uninterrupted progress on the intended source. Arm a cutoff before the song ends and invalidate it on a change. Measure loss of permission to actual silence separately from the 250 ms command budget and 1.5 second run limit. Require an attended silent pass first. No timer, browser reply or system player count alone proves silence.

### 2. Protect accounts and restore the right page

- [ ] Exercise [Accounts.kt](src/main/java/applet/Accounts.kt), [Preferences.kt](src/main/java/applet/Preferences.kt) and MainActivity with no choice, one unselected slot, pending sign-in, failed Continue, cancellation, expiry, two verified slots and a channel change. Expect no inferred selection. Check reorder after restart, active-only removal, interruption after exclusion, unreadable records, slow and failed saves, recreation and rollback. Never revive a removed slot or erase another slot. Measure time to first usable page separately from storage time.
- [ ] Inspect every frame on proof loss, including outgoing pictures, menus, sheets, typed text, messages, shares and delayed keyboard or voice results. Private content must disappear immediately. Only the same verified owner can recover the earlier rows and place. Test browser return, failed popup dismissal and replaced questions. No delayed tap, Back, save or menu command may affect a new target.
- [ ] Check [Model.kt](src/main/java/applet/Model.kt) and [CatalogMemory.kt](src/main/java/applet/CatalogMemory.kt) on singles, long albums and mismatched redirects. Require the correct list and tracks within the original 12 second budget or an explicit fallback. Back must restore the same New releases tiles and offset. Check Podcasts with and without saved shows, both episode shortcuts and empty Library categories. Changing a loading view must preserve other saved choices.
- [ ] Repeat multiword searches with a real keyboard, spaces, literal plus signs, punctuation and different scripts. Check suggestions, corrections, Library scope, All and Back. The public answer must never fill Library results. Try a slow or missing scope, empty results, changing filters, lists beyond 50 rows and a site that recycles visible rows. Retry a mixed part with Load the rest. Require the same part exactly once or a clear recovery path. Check refresh when the result shrinks, empties or changes order.

### 3. Finish interaction and device checks

- [ ] Repeat the [phone journeys](docs/verification.md) on the same build and device conditions. Measure first display, first live rows, first scroll both ways, tab changes, Songs selection and long scroll separately. Compare late frames with the earlier counts. The loading bar change has no measured improvement yet.
- [ ] Test feed swipes, covers, tabs and buttons with one to three retained pages, before, during and after sheets, questions, messages, the player and Stop. Check a cancelled drag, an interrupted cover swipe, edge Back across windows, keyboard dismissal, reduced motion, both appearances, screen reader labels, large text and narrow layouts. Check full screen on a flat phone, both axes and rotation lock.
- [ ] Compare shelf order, repeated links, credits, history, release types, chart choices, show progress, chapters, artist sections and profile links against the current page. Check guest paths, explicit empty answers, regional notices, offline retries and changed layouts. Verify the dimmed Lyrics tab, five-line preview, private image expiry and gallery failure. Dismiss external share previews without sending.
- [ ] Check [UpNext.kt](src/main/java/applet/UpNext.kt) with duplicates across pages, a move interrupted by an ad, changed order, failed additions, Undo, selection and stale Clear. Preserve the right occurrence or decline the edit. Check unavailable songs and Skip now. With longer playback enabled, check Stay, a cancelled countdown and a paused successor after blank media. Verify ad labels and Skip against the actual control.
- [ ] Once longer playback is supported, verify time-based sleep across track changes separately from End of this song with late duration, seek and speed changes. Confirm cancellation on exit or site entry. Check stale notification actions, headset buttons, replacement sessions, audio and video transitions and automatic progression separately. None qualifies as working from an earlier timer observation.

### 4. Website handoffs and external blockers

- [ ] Keep account writes on the website by design. [Gate.kt](src/main/java/applet/Gate.kt) enables none. Observe and review exact markup **one action at a time** before considering a native change. Require a unique target, direction, confirmation and visible outcome for that account, including repeated songs, duplicates and lost replies. Never retry an uncertain write. See the [evidence checklist](docs/site.md#account-changes).
- [ ] Site and account state determine onboarding, channel choice, eligible plans, imports, collaboration, comments, captions and which controls exist. Verify each destination with an eligible session. Keep authentication, billing and consent on the service. A visible label cannot establish permission.
- [ ] Platform work needs a supported Cast session, offline rights and media storage, a microphone path for hum recognition, reliable interruption signals or an update entry point before the corresponding blocked screens can work. Android output settings, dictation and manual updates remain available separately.

## Waiting for the developer

- [ ] Choose the starting version. No version follows from the manifest revision or an installed build.
- [ ] Decide what may remain visible during a sign-in re-check. Private content disappears immediately under the current rules. No grace period applies.
- [ ] Deferred choices include remembering guest access across launches and keeping a queue across account switches. Both currently start fresh.

## Design coverage

The 154 screens include 5 done, 22 missing only Cast, 77 otherwise partial, 30 website handoffs and 20 blocked. The 61 flows include 7 done, 25 partial, 21 handoffs and 8 blocked. Screen 5.35 is partial because the one-song limit suppresses the idle question. Flow 4.4 is partial because clearing Recent leaves website history intact.

Done means implemented for the stated input. Phone verification is tracked above. Cast means the screen otherwise matches the design. Partial names the remaining difference. Site means the person finishes there. Blocked means a required capability or reliable signal is missing even if a fallback exists. Screen numbers restart in each section. Flow numbers follow the design. The player limits apply throughout, including screens marked Cast.

### 1 Start and accounts

[Welcome.kt](src/main/java/applet/Welcome.kt) · [Accounts.kt](src/main/java/applet/Accounts.kt) · [Preferences.kt](src/main/java/applet/Preferences.kt) · [MainActivity.kt](src/main/java/applet/MainActivity.kt)

| Screen | Status | Scope or remaining difference |
| --- | --- | --- |
| 01 Welcome | Site | Sign in opens the site. Guest access and Moksha Settings are here. |
| 02 Google sign-in page | Blocked | Google owns the form, consent and challenges. |
| 03 Choose a channel | Blocked | The site decides which channels exist and shows the chooser. |
| 04 Pick artists you like | Blocked | Only eligible first visits get the site's artist picker. |
| 05 Signed-out home | Partial | Public shelves vary. No guaranteed weekly list. |
| 06 Session ended | Partial | Reconnect is available. No offline collection. |
| 07 Account switcher | Partial | Numbered local slots replace personal details. |
| 08 Switch while playing | Partial | The question names the destination. Switching discards the queue. |
| 09 Manage accounts | Partial | Drag or move slots. No account pictures or design switches. |
| 10 Account options | Partial | Continue, switch or visit Google. Removal needs current proof. |
| 11 Remove account | Partial | Only the active verified slot can be removed. |

| Flow | Status | Scope or remaining difference |
| --- | --- | --- |
| 1.1 Sign in for the first time | Site | Google handles consent, channel choice and optional artist picks. |
| 1.2 Listen without an account | Site | Browse public pages here. Listening goes to the website. |
| 1.3 Sign in again after the session ends | Partial | Reconnect and recheck. There is no offline list while waiting. |
| 1.4 Switch account or channel | Partial | Confirm a numbered account. Switching drops the queue. Channels use the site. |
| 1.5 Manage or reorder accounts | Partial | Reorder by drag or move buttons. Names and management switches differ. |
| 1.6 Remove an account from this phone | Partial | Confirm only for the current verified slot. |

### 2 Home, actions and history

[Home.kt](src/main/java/applet/Home.kt) · [Rows.kt](src/main/java/applet/Rows.kt) · [Menus.kt](src/main/java/applet/Menus.kt) · [Share.kt](src/main/java/applet/Share.kt) · [Library.kt](src/main/java/applet/Library.kt)

| Screen | Status | Scope or remaining difference |
| --- | --- | --- |
| 01 Home | Partial | Quick picks can offer More without a Play all target. |
| 02 Further down Home | Cast | Scroll through the shelves the site supplies. |
| 03 A mood chosen | Cast | Select a chip and wait for matching rows. |
| 04 Listen again | Partial | No reliable pin badge. |
| 05 Mixed for you | Cast | Open the supplied mix links. |
| 06 A mix | Partial | Search and play controls exist. Save opens the site. No download. |
| 07 Song menu | Partial | Hold or open options. Site choices vary. No download. |
| 08 Playing next | Partial | A local addition waits if the player is idle. |
| 09 Added to queue | Partial | Append goes after local additions, ahead of the site's list. |
| 10 Liked | Site | Rate on the song page. |
| 11 Disliked | Site | Change the rating on the site. |
| 12 Pinned to Listen again | Site | Pin or unpin on the site. |
| 13 Song credits | Cast | Roles precede names. Only unique artist matches link out. |
| 14 Share | Partial | Copy, send or display a QR code. The subtitle omits the song prefix. |
| 15 Save to playlist | Site | Choose the destination on the site. |
| 16 Saved | Site | Check membership there before leaving. |
| 17 Already in the playlist | Site | The site handles duplicates. |
| 18 History | Cast | Group plays by the supplied dates. |
| 19 Search history | Cast | Filter loaded history and retain the originating tab. |
| 20 Song in history | Partial | Removal opens the original page. |
| 21 Removed | Site | Check the entry and any Undo on the site. |
| 22 History options | Partial | Pause and Clear lead to service settings. |
| 23 Pause history | Site | Confirm the scope on the site. |
| 24 Clear history | Site | Confirm deletion on the site. |
| 25 No history | ✅ Done | An empty history offers discovery. |
| 26 Loading | Cast | Loading bars stand in for rows. |
| 27 Offline | Partial | Retry is available. No offline collection. |
| 28 Couldn't load | Partial | Retry or open the page. No downloads fallback. |
| 29 Not in this country | Partial | The notice depends on regional wording. No local playback. |

| Flow | Status | Scope or remaining difference |
| --- | --- | --- |
| 2.1 Play something from Home | Partial | Press a verified item for one short muted run. |
| 2.2 Browse by mood | Partial | Choose a mood. Returning to filtered Home starts over. |
| 2.3 Listen to a mix | Partial | Open and search the mix. Save on the site. No downloads or sustained play. |
| 2.4 Line up a song | Partial | Play next and append affect the temporary group before the site queue. |
| 2.5 Like or dislike a song | Site | Choose the direction and check the result there. |
| 2.6 Pin to Listen again | Site | Check the pin on the site. |
| 2.7 Save a song to a playlist | Site | Choose a playlist and resolve duplicates there. |
| 2.8 Share | ✅ Done | Copy, send or show the link, with position for the current song. |
| 2.9 Find something you played before | ✅ Done | Browse dates and narrow the loaded history. |
| 2.10 Remove one song from history | Site | Remove the exact entry on the original page. |
| 2.11 Pause or clear history | Site | Choose watch history and confirm the scope there. |

### 3 Explore and podcasts

[Explore.kt](src/main/java/applet/Explore.kt) · [Episodes.kt](src/main/java/applet/Episodes.kt) · [EpisodePage.kt](src/main/java/applet/EpisodePage.kt)

| Screen | Status | Scope or remaining difference |
| --- | --- | --- |
| 01 Explore | Cast | Open the four discovery destinations and supplied shelves. |
| 02 New releases | Cast | Release types depend on the site's labels. |
| 03 Charts | Partial | Ranked rows lack change arrows. |
| 04 Choose a country | Partial | Choose here, finish on the site. |
| 05 Moods and genres | Cast | Open the live category buttons. |
| 06 One mood | Cast | Browse the resulting shelves. |
| 07 Podcasts | Partial | Topic chips follow shelves. The site controls their order. |
| 08 Show | Partial | Episode filters are local. No notification bell. |
| 09 Episode | Partial | Read details. Saving opens the site. |
| 10 Episode menu | Partial | Queue and site actions depend on the episode. No download. |
| 11 Episode saved | Site | Verify Save for later there. |
| 12 Show menu | Partial | No automatic downloads or reliable whole-show queue. |

| Flow | Status | Scope or remaining difference |
| --- | --- | --- |
| 3.1 See what's new | ✅ Done | Browse releases by the types the page identifies. |
| 3.2 Check the charts for a country | Site | Inspect countries here. Complete the change on the chart page. |
| 3.3 Explore a mood or genre | ✅ Done | Choose a mood, open its shelves and return to the directory. |
| 3.4 Find and play a podcast episode | Partial | Open a show and episode. Only a short muted run is possible. |
| 3.5 Save an episode for later | Site | Check Episodes for later on the site. |
| 3.6 Act on an episode or show | Partial | Queue locally. Mark and save there. No automatic downloads. |

### 4 Search

[SearchPage.kt](src/main/java/applet/SearchPage.kt) · [CatalogMemory.kt](src/main/java/applet/CatalogMemory.kt) · [Model.kt](src/main/java/applet/Model.kt)

| Screen | Status | Scope or remaining difference |
| --- | --- | --- |
| 01 Search | Cast | Recent phrases and browse shortcuts precede typing. |
| 02 Typing | Partial | Local suggestions replace live completion. |
| 03 Voice and hum | Blocked | Android dictation only. No microphone or hum recognizer here. |
| 04 Results | Partial | Best-match actions depend on the page. |
| 05 One type of result | Cast | Use its type chips and return to All. |
| 06 Search your library | Partial | Suggestions cover seen rows. Submitted searches need the site's Library scope. |
| 07 Clear recent | Partial | Confirmation clears local phrases only. |
| 08 Searching | ✅ Done | Placeholder rows and chips show the pending search. |
| 09 No results | ✅ Done | An empty answer offers another search. |
| 10 Microphone is off | Partial | Type instead replaces the microphone permission shortcut. |

| Flow | Status | Scope or remaining difference |
| --- | --- | --- |
| 4.1 Search for music | ✅ Done | Submit a phrase, filter the results and reopen All. |
| 4.2 Search only your library | Partial | Local suggestions are incomplete. Wait for the site's Library result. |
| 4.3 Search by voice | Blocked | Android can return words. No live microphone or hum screen here. |
| 4.4 Tidy recent searches | Partial | Remove one phrase or clear this session. Account history is separate. |

### 5 Player

[Player.kt](src/main/java/applet/Player.kt) · [Transport.kt](src/main/java/applet/Transport.kt) · [UpNext.kt](src/main/java/applet/UpNext.kt) · [Panels.kt](src/main/java/applet/Panels.kt) · [PlayerSheets.kt](src/main/java/applet/PlayerSheets.kt) · [FullScreen.kt](src/main/java/applet/FullScreen.kt)

| Screen | Status | Scope or remaining difference |
| --- | --- | --- |
| 01 Playing a song | Partial | The controls follow the verified song. Thumbs open the site. |
| 02 Paused | Partial | A saved song waits for Play. Thumbs remain site actions. |
| 03 Buffering | Partial | Pause remains available while the page catches up. |
| 04 Video | Partial | The website supplies the picture. No sustained playback. |
| 05 Video, full screen | Partial | Quality and captions need the player on the site. |
| 06 Playing an episode | Partial | Jump controls and speed depend on the media. |
| 07 During an ad | Partial | Controls follow the ad. No ordinary song actions during it. |
| 08 Repeat one song | Partial | Repeat state can display. No automatic replay. |
| 09 Up next | Partial | Autoplay opens the site. Local additions come first. |
| 10 Tuned mix | Partial | Only supplied tuning chips work. Autoplay stays on the site. |
| 11 Queue options | Partial | Local shuffle, select and clear. No download. |
| 12 Select in queue | Partial | Saving uses the site's queue. |
| 13 Save the queue | Site | Choose the playlist in the website player. |
| 14 Clear queue | Partial | Clear affects the local order only. |
| 15 Queue ends here | Partial | Find songs here. Autoplay belongs to the site. |
| 16 Lyrics | Partial | Only a site-marked line can be followed. No line seek. |
| 17 Share a line | ✅ Done | Choose up to five lines and share or save the picture. |
| 18 No lyrics | Partial | A dimmed tab needs live confirmation. |
| 19 Comments | Partial | Read here. Interactions use the website. |
| 20 Sort comments | Blocked | The signed-in sort controls lack verified targets. |
| 21 Write a comment | Blocked | No verified composer or reply target. |
| 22 Comment menu | Partial | Copy or view a profile here. Report on the site. |
| 23 Related | ✅ Done | Open supplied recommendations. |
| 24 Player menu | Partial | No download or verified native quality selector. |
| 25 Sleep timer | Cast | Choose minutes or the approximate end of the song. |
| 26 Sleep timer running | Cast | The foreground countdown ends with the player. |
| 27 Playback speed | Cast | Choose a speed or reset to normal. |
| 28 Quality | Site | Use player settings. No native quality reader. |
| 29 Captions | Blocked | No verified caption choices. Use the original player. |
| 30 Stats for nerds | Partial | Copy available values. Codec and loudness are absent. |
| 31 Play on another device | Blocked | Android output settings cannot pair a Cast receiver. |
| 32 Playing on a device | Blocked | No Cast session or remote transport. |
| 33 Android media notification | Partial | No rating button. The trial disables media controls. |
| 34 Song unavailable | Partial | General reason only. No automatic successor. |
| 35 Still listening? | Partial | The site must ask. The trial ends instead of offering Keep playing. |
| 36 Playing somewhere else | Blocked | No reliable signal for another active device. |
| 37 Background play blocked | Blocked | No reliable diagnosis of a system restriction. |

| Flow | Status | Scope or remaining difference |
| --- | --- | --- |
| 5.1 Control playback | Partial | Seek and pause depend on live media. No sound or automatic advance. |
| 5.2 Watch the video | Partial | Switch mode where offered. Captions use the site. The run stays short. |
| 5.3 Listen to a podcast | Partial | Use episode jumps and speed during a limited run. |
| 5.4 Reorder or remove songs in the queue | Partial | Drag within a group or remove locally. Site order stays intact. |
| 5.5 Tune what plays next | Partial | Use supplied mix chips. The trial cannot demonstrate the next song. |
| 5.6 Save the queue as a playlist | Site | The site saves its own queue, without local edits. |
| 5.7 Clear the queue | Partial | Confirm against the displayed order. The website keeps its queue. |
| 5.8 Follow the lyrics and share a line | Partial | Share a picture. Follow needs a marked line and jumping lacks timestamps. |
| 5.9 Read and write comments | Blocked | Read, copy and open profiles. The signed-in writing and sorting controls need evidence. |
| 5.10 Set a sleep timer | Partial | Set a foreground timer. The short trial ends before the shortest interval. |
| 5.11 Change the quality of this song | Site | Choose quality in the original player. |
| 5.12 Play on another device | Blocked | Android output selection lacks Cast pairing and control. |
| 5.13 See playback details | Partial | Copy reported stats. No verified codec, loudness or tab visibility. |
| 5.14 Deal with interrupted playback | Blocked | Unavailable and idle states exist. Other-device and battery diagnoses lack signals. |

### 6 Artists, albums and profiles

[Artist.kt](src/main/java/applet/Artist.kt) · [Detail.kt](src/main/java/applet/Detail.kt)

| Screen | Status | Scope or remaining difference |
| --- | --- | --- |
| 01 Artist | Partial | Subscription opens the site. |
| 02 Artist menu | Partial | Hide and pin use the site. Channel links leave the applet. |
| 03 All songs | Cast | Follow the artist's More link. |
| 04 Albums and singles | Cast | Chips depend on the supplied discography links. |
| 05 Album | Partial | Only confirmed album tracks appear. No download. |
| 06 Saved to library | Site | Confirm the save in the service. |
| 07 Album menu | Partial | Queue and share where available. No download. |
| 08 Your profile | Partial | A missing Subscribe button cannot prove ownership for editing. |
| 09 Someone else's profile | Cast | Follow available public playlists and artist links. |

| Flow | Status | Scope or remaining difference |
| --- | --- | --- |
| 6.1 Explore an artist | ✅ Done | Open songs, release lists and linked artist sections. |
| 6.2 Subscribe to an artist, or hide one | Site | Use the artist's site controls for both changes. |
| 6.3 Save or act on an album | Site | Browse tracks and share locally. Save on the album page. |
| 6.4 Look at a profile | ✅ Done | Read public lists and follow privacy links where available. |

### 7 Library and playlists

[Library.kt](src/main/java/applet/Library.kt) · [Detail.kt](src/main/java/applet/Detail.kt) · [QueuePlan.kt](src/main/java/applet/QueuePlan.kt)

| Screen | Status | Scope or remaining difference |
| --- | --- | --- |
| 01 Library | Partial | Type filters work. Downloads are absent. |
| 02 Library as a grid | Partial | Grid choice covers mixed lists and playlists. |
| 03 Sort | Partial | Local alphabetical orders cover loaded rows. Date orders need the site. |
| 04 Songs | Partial | The default is Site order. Shuffle depends on a target. |
| 05 Albums | Cast | Open confirmed album links. |
| 06 Artists | Partial | Counts depend on supplied labels. |
| 07 Podcasts | Partial | Episode shortcuts use known routes. Saved shows still need a live check. |
| 08 Profiles | Partial | Counts depend on the site. |
| 09 Empty library | Partial | Explore music is available. No import shortcut. |
| 10 Your playlist | Partial | Search loaded songs. Edits use the site. No download. |
| 11 Liked music | Partial | Protected automatic list. No download. |
| 12 Search in a playlist | Cast | Filter songs and see the matching count. |
| 13 Sort songs | Partial | Title and artist are local. Date orders use the site. |
| 14 Playlist menu | Partial | No download. Management uses the site. |
| 15 Auto playlist menu | Partial | Use site Save to playlist to copy. No download. |
| 16 Edit playlist | Site | Edit the fields on the site. |
| 17 Who can see it | Site | Choose visibility on the site. |
| 18 Leave without saving | Site | The website owns the draft and discard prompt. |
| 19 Work on it together | Blocked | No verified invite or collaborator controls. |
| 20 Add songs | Site | Find and add songs in the website editor. |
| 21 New playlist | Site | The website owns creation and confirmation. |
| 22 Empty playlist | Cast | Play and Shuffle are disabled. Suggestions stay separate. |
| 23 Delete playlist | Site | Check the playlist and confirm there. |
| 24 Song in your playlist | Partial | Move and remove open the site. |
| 25 Song removed | Site | Check removal and any Undo there. |
| 26 Downloads | Blocked | No authorized offline collection. |
| 27 Download | Blocked | No download or progress route. |
| 28 Downloads need Premium | Blocked | No native eligibility check. |
| 29 No downloads | Blocked | No offline storage to inspect. |
| 30 Plans | Blocked | Billing and plan choices belong to the service. |

| Flow | Status | Scope or remaining difference |
| --- | --- | --- |
| 7.1 Find something in your library | Partial | Choose a type and layout. Full date sorting needs the site. |
| 7.2 Create a playlist | Site | Set title, description and privacy and confirm there. |
| 7.3 Add songs to a playlist | Site | Select tracks in the editor on the site. |
| 7.4 Edit a playlist | Site | Edit details, order and privacy there. |
| 7.5 Remove or move one song | Site | Choose the exact repeated occurrence there. |
| 7.6 Sort or search inside a playlist | Partial | Search and sort loaded tracks. Date ordering uses the site. |
| 7.7 Work on a playlist together | Blocked | The site must expose eligibility, collaborators and invite controls. |
| 7.8 Act on a whole playlist | Partial | Queue loaded songs locally. Management uses the site. No pin or download guarantee. |
| 7.9 Delete a playlist | Site | Check the target and confirm on the site. |
| 7.10 Download music | Blocked | No permitted media storage or offline playback route. |

### 8 Settings

[Settings.kt](src/main/java/applet/Settings.kt) · [Ledger.kt](src/main/java/applet/Ledger.kt) · [Desk.kt](src/main/java/applet/Desk.kt)

| Screen | Status | Scope or remaining difference |
| --- | --- | --- |
| 01 Settings | Partial | No personal details or Downloads section. |
| 02 General | Site | Use the service's general settings. |
| 03 Playback | Site | Use service playback preferences. |
| 04 Audio quality | Site | Choose the default quality there. |
| 05 Downloads | Blocked | No local download preferences. |
| 06 Clear downloads | Blocked | No downloaded files to clear. |
| 07 Privacy and data | Site | Use the site's data controls. |
| 08 Manage feedback | Site | Review exclusions on the site. |
| 09 Import playlists | Blocked | No verified import workflow for an eligible account. |
| 10 Recommendations | Site | Change recommendations there. |
| 11 Music languages | Site | Choose languages there. |
| 12 Notifications | Site | Service alerts open there. Help links to Android notifications. |
| 13 Language and location | Site | Use the site's selectors. |
| 14 About | Partial | Browser policies and Moksha licences open separately. |
| 15 Original page | Partial | Moksha supplies the browser bar, reload and Done. |
| 16 Applet needs an update | Partial | Retry is local. Updates require Moksha. |

| Flow | Status | Scope or remaining difference |
| --- | --- | --- |
| 8.1 Change the default audio quality | Site | Choose network and quality on the site if offered. |
| 8.2 Free up space | Blocked | No download store to manage. |
| 8.3 Import playlists from another service | Blocked | The service must offer import for this account. |
| 8.4 Let a song or artist back in | Site | Review feedback and restore excluded items there. |
| 8.5 Reshape recommendations | Site | Choose languages and artists on the site. |
| 8.6 Update the applet when the site changes | Partial | Retry or visit the site. Check for an update in Moksha separately. |
