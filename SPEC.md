# How YouTube Music works

Browse music and podcasts in four tabs. The website supplies the catalog, account state and media. The applet draws the lists, menus and player. For example, Search can open an album, show its tracks and put one in a local queue. Saving the album takes you to YouTube Music to make the change yourself.

**This build is silent.** A signed-in song press can run the website player muted for a brief check followed by a trial limited to 1.5 seconds. The website inside the applet also stays muted. The player has controls for longer listening, but this build cannot play through a song, advance automatically or play in the background. The [checklist](TODO.md) separates implemented screens, website steps, missing capabilities and device checks.

## Starting and changing accounts

Welcome offers Sign in with Google, guest access when available and Moksha Settings. Use another account appears when there is a choice. Each numbered account has its own browser storage. Only a previously explicit selection can reopen automatically. A lone slot without a selection still requires a choice. An opening screen distinguishes a slow browser, a failed open and an account that cannot load. Try again, choose another account or check the browser in Moksha Settings.

Google handles sign-in, consent, channel choice and any first-run artist picks on its own pages. Returning requires a fresh account check. Back from an unfinished sign-in can return to the previous account. A pending slot offers Continue signing in. If the session ends, private rows disappear. Retry the check or sign in again. There is no offline library to fall back on.

**Listen without an account** opens public Home, Explore, Search and supported lists. Guests choose again on a later launch. Private collections require sign-in. Filters can ask for sign-in and mood buttons can open the original page. A guest song press asks before opening the website. It never starts the applet's signed-in player.

Open the account switcher to choose a slot, add one, switch channel on the site, manage accounts or open Settings. A switch while playing asks first. Cancelling keeps the selection. Confirming ends the player and drops the current queue. A stored position belongs to its own account. The next account cannot use it.

In Manage accounts drag a row or use Move up and Move down. Options depend on whether the account is current, pending or inactive. Google account and channel controls open the website. Only the active, verified account offers removal. Confirming removes access on this phone and requests deletion of that slot's local data. An interrupted removal can leave data on disk while the slot stays excluded. It does not delete the Google account. If records are damaged, readable slots can still work, switching can be temporary and adding, reordering and removing are disabled. If the list cannot be read, retry. Clearing app storage would affect every slot.

## Moving around

Home, Explore, Search and Library share a bottom bar. The selection marker moves between tabs. Opening a detail slides it over the previous page. Back reveals the earlier list and scroll position when still available. The applet keeps up to three catalog pages ready for return. If a mood has no address and its page is gone, Back returns to the mood directory. Returning to a filtered Home starts again without the old mood. History keeps the tab it came from.

Scroll vertically through shelves and horizontally through covers and chips. Tap a title or cover for its destination. A linked artist or album has its own target. Hold a supported row or tap its dots for actions. Pull down at the top to refresh. Releasing a short pull lets it spring back. A bottom sheet scrolls first, then follows a downward pull at the top. Release to dismiss or let it settle back. Back or a tap outside closes the sheet. A closing layer stops taking actions. Back dismisses the foremost question, sheet, panel or page. An edge Back gesture previews the layer that would close. Cancelling returns it to place. At the root, Back can leave guest browsing, abandon an unfinished sign-in or put the app in the background.

A saved preference, a visible list and permission to act are separate. A returning page can show previously read rows for the verified owner while its controls wait for a fresh page match. If proof lapses, private text, images, menus and pending actions disappear at once. A matching return can restore the list and position. A different owner starts separately. The player also needs its own matching check. Pause stays available during uncertainty.

### Loading, filtering and recovery

- Placeholder shapes give way to rows or an explicit empty message. A selected chip alone does not prove that the answer changed. A filter gets eight seconds to produce a matching answer. The applet checks the selected marks and the rows together. It keeps the confirmed list apart from a pending choice.
- The catalog reads up to 50 entries at a time. Near the end it can read another part or ask the site for more. Later filtered parts must still belong to the marked list. A mixed part does not replace confirmed rows. **Load the rest** can request that same part again. If it remains mixed, refresh. The overall allowance for later rows is 30 seconds with up to 4.5 seconds per part.
- A refresh waits up to 1.5 seconds for the earlier entry count, capped at 20 entries. An explicit refresh can accept a shorter answer. A genuine empty answer or a notice can replace old content. A slow page gets a message after 12 seconds. Album identity has its own 12 second limit starting at the press.
- A failed lookup of the website name triggers the offline message. Checks get farther apart and stop after a few minutes. A successful lookup after failure retries the page. Retry remains available. A service error, an empty page, a regional restriction, an unexpected destination and an unrecognized layout have different messages. Try again or open the original page. For a changed site, check manually for a newer applet in Moksha.
- An original-page visit can open the item, its containing list or the website player. The person may need to reopen a menu there. Moksha provides the browser controls. The applet stops the native run and cancels its timer for a handoff. A failed initial mute can prevent the visit. Returning requires new checks.

## Home, actions and history

Home follows the site's shelf order. Listen again can show three or six covers with More. Quick picks, mixes, albums, videos and mood or podcast chips appear as supplied. More can open a longer shelf. Play all, Shuffle and Start mix require the corresponding destination. The applet does not substitute the first track for a mix.

Song options depend on the row. Queue actions change a temporary list. Artist, album and podcast links open details. Ratings, pinning, saving, removal and reporting open the relevant website page. The website owns all account changes and any confirmation or Undo it offers. A missing or changed menu can leave only the original-page option.

Credits show the song title and group names by role. A name opens an artist only if it matches one unique artist link for that song. Share offers Copy link, the Android share chooser and a QR code that can be shown or hidden. For the current song a start-time choice includes the reported position. Supported Android versions can save a cover picture to Pictures. A missing share target or failed save produces a message.

History groups the loaded plays by date. Open search to narrow them, clear the field to restore the list, or open a row's options. An empty history offers a way to find music. Individual removal and pausing or clearing watch history use the website. Search history and the applet's Recent list are separate.

## Explore and podcasts

Explore offers New releases, Charts, Moods and genres, and Podcasts. New releases groups albums, singles and EPs, and videos where the site identifies them. Charts shows the supplied rankings. Choosing a country can show a list here and requires the site's own chooser to finish. Mood buttons can replace a directory with shelves without changing the address. Back reopens the directory.

Podcast topics come from shelves. Open a show for its description and episodes. Search, change newest or oldest order and hide played episodes where available. Progress labels distinguish played, in progress and unplayed when the page gives enough information. An empty show and a filtered list with no remaining episodes have different messages.

Episode detail shows available dates, progress, remaining time, description and chapters. Expand the text or choose a chapter to request its starting time. Play or resume needs a matching watch link. The episode menu can queue or share the item. Saving for later, marking it played and changing a subscription require the site. There is no automatic episode download.

## Search

Search starts with a field, up to six recent phrases and four Explore shortcuts before the keyboard opens. The session holds at most twelve distinct recent phrases. Tap one to run it, use its cross to forget it or confirm Clear to empty the local list. Signed-in listeners can reach YouTube's search history through Settings.

Typing matches recent phrases, visible catalog material and Library pages already seen. No query goes to YouTube Music on each keystroke. Tap a phrase to submit it or use its arrow to put it in the field for editing. A direct result opens its page or requests playback. Clear empties the field. Android voice typing can return text for review after the account check. Cancellation, no speech, a missing recognizer or blocked access leaves typing available. The applet has no microphone or hum search.

Choose YouTube Music or Library when signed in. Local Library suggestions cover up to 400 eligible entries per visited Library page. Submitting a Library search loads the public search first and hides its results while waiting for the site's Library scope. The 12 second wait for that scope starts when the public page answers. If unavailable, switch to public results. A link to Library alone cannot supply the answer.

Results can include a correction, a top result with separate actions, type chips, grouped rows and Show all. Types depend on the site, including songs, videos, artists, albums, playlists, profiles, podcasts and episodes. Choose All to reopen the full search. An empty answer offers Change search. Back returns to the earlier page. A space and a literal plus sign remain distinct.

## Artist, album, profile and playlist pages

Artist pages show available reach, biography, top songs, releases, videos, performances, playlists and similar artists. More can open all songs or a discography with release chips. Shuffle and Mix use supplied links. Subscribe, hide and pin go to the website. A channel link can open YouTube or a browser.

An album must identify its own list before tracks appear. Related covers stay separate. Track numbers, explicit labels, plays, duration, other editions and credits depend on the page. Profiles show public lists and linked artists. The absence of a Subscribe button cannot prove that a profile is yours. Manage privacy or edit through the service.

Library offers playlists, songs, albums, artists, podcasts and profiles, plus subscriptions and podcast channels where available. Profiles here are public pages, separate from local sign-ins. The mixed view and playlists can switch between list and grid. The account remembers the collection, order and layout. Unreadable choices stay untouched and new selections can last only for this visit. Placeholders stand in until restoration finishes.

A to Z and Z to A sort loaded rows. The local order stays selected until changed. The site's default can read Recent activity or Site order. The label alone cannot confirm chronology. Recently saved, Recently played and other service orders need the original chooser. Empty views offer discovery or retry. Podcasts includes shortcuts for Episodes for later and New episodes.

Open a playlist, mix or album to search within loaded tracks. The matching count changes as you type. Clear restores the list. Playlist order choices include manual, title and artist for this visit. Newest and oldest added use the site. Empty playlists keep Play and Shuffle disabled and separate suggestions from members. Liked music and other automatic lists have fewer actions. New playlist, Add songs, editing details or visibility, collaboration, moving or removing a member and deletion all finish on the website. No local editor retains an unsaved playlist draft.

## The player

### From a press to a stopped bar

1. A press requests a song in a separate player while the catalog stays available. Account checking can show **Checking your account**. While the page has yet to identify the song, the bar shows **Loading**. A missing ID allows Pause only. A title and cover from the press can fill gaps only for that owner and song.
2. The player checks the document, owner, occurrence and media source. It looks for a second of muted media progress before confirmation. A slow start can show a delay message. A refused start, a missing answer, the same song still open, an unexpected song and an ad have separate explanations. Where offered, Start it, Go on with it or Play this one requires another deliberate choice.
3. Before confirmation the applet replaces the mini-player with **Playing without sound** and Stop, or puts Stop below the expanded player. Stop here requests a pause. The applet starts its 1.5 second clock before sending confirmation. The page also schedules a stop. On timeout, loss of focus, a call, a changed source or proof, or the site's idle prompt, the run ends. The applet requests mute and pause, then closes the player if needed. Uncertain silence blocks another start and can leave Stop available for another attempt.
4. After shutdown a named saved song waits with Play. A stopped card cannot expand until a player opens. The saved record can include position, duration, path, title, artist and cover address. Older entries without a name have no card. A matching press fills missing details without replacing an existing path or position. If a different song opened and closed before being saved, the earlier saved song returns under its own name. With no named record there is no bar.
5. Android Home, switching apps and calls leave the player silent. When Android stops the activity, the applet clears temporary catalog memory, including typed words and recent searches, and cancels timers. Returning can recover a paused position after proof. The player's full Stop action also forgets the saved place and local additions. Collapsing the player does neither.

### Controls and panels

Tap the live mini-player to expand it. The cover moves into the dark player. Drag down or use Close to collapse it. A partial drag settles according to distance and speed. Horizontal artwork swipes depend on available skips. This build suppresses Next and Previous, automatic queue starts, automatic repeat, headset starts and notification playback. A displayed shuffle or repeat state describes the site. It cannot override the trial.

Tap or drag the timeline to seek when duration and controls are available. Release commits the drag. Cancelling abandons it. Episodes replace song skips with 15 second jumps. The speed control snaps to offered rates between 0.5 and 2 times normal and has a reset. Sleep offers Off, 5, 15, 30, 45 or 60 minutes and the approximate end of this song. Timers need the foreground player. The trial ends too soon to demonstrate a full timed session.

Song and Video request the site's modes. A supported picture appears inside the player. If it cannot be placed there, open the original player. Tap the video to enter full screen. Tap again there to hide or show controls. Full screen changes the orientation. Leaving restores the previous axis until the phone turns to match. A flat phone can hold that axis indefinitely. Quality and captions use the site. Android sound output does not establish a Cast session.

An ad replaces ordinary metadata and seek actions with available sponsor, visit and skip information. A countdown alone cannot enable Skip. An unavailable song waits and offers Skip now. The trial suppresses the countdown and its Stay button. In the longer playback path, Stay applies only to that failure in the current player. Skip now can offer a waiting addition. Press Play it to request that song. No countdown starts a successor here. A site question about continued listening ends the run without an automatic answer.

Open a panel below the compact controls. Tap its header or go Back to return to the player. A panel can show loading, an empty explanation, a failure with an original-page option or the current item's content.

- **Up next** shows the source, current occurrence, local additions and loaded website rows in pages of 25 site entries. Play next inserts ahead of local additions. Add to queue appends to those additions, before the site's queue. Up to 100 additions can wait. Adding while idle starts nothing and there is no queue view until a player opens. Idle additions do not survive closing the app.
- Use earlier and later page controls, open options or hold a movable row for selection. Drag a handle or use Move up and Move down within a group. Remove selected entries, shuffle what follows, undo eligible edits or restore YouTube Music's order. Repeated songs have separate places. A changed queue can invalidate an edit. Clear asks first and affects the local plan only. It neither erases the service queue nor guarantees silence. A deliberate press on an added row can request a new run. Autoplay and saving the queue open the site with its own order. Tuning depends on supplied chips. Find songs opens Search.
- **Lyrics** shows plain lines when available. If the site marks a current line, the applet highlights and follows it. Dragging pauses the follow behavior. Follow the song restores it. Plain text has no active line, and tapping a lyric cannot seek. A disabled tab or empty answer can explain missing lyrics. Share a line starts with the current or first visible line. Choose up to five lines, tap to adjust the selection and preview them over the darkened cover. Share a temporary picture or explicitly save a separate copy to the gallery where supported. Each share gets its own file. Startup or another share can remove temporary copies older than an hour.
- **Details** can replace Lyrics for episodes and show notes and time links. **Comments** supports reading, copying and opening linked profiles. Sorting, liking, writing, replying and reporting happen on the website. **Related** opens supplied suggestions.
- **Stats for nerds** can display and copy the reported state, position, buffer, picture dimensions, speed and volume. A moving clock or a website volume value cannot tell you what the phone emitted.

## Settings and help

The signed-in menu offers Channel and Music Premium. The service category reader has no approved Settings destination yet, so use Open original page. Available rows depend on the live menu. General restrictions, quality, privacy and data, feedback, imports, recommendations, music languages, alerts and location are service choices. Use the original settings page to change them. Unknown values do not mean Off. **Changes to check** appears for unresolved actions from earlier builds. Inspect the site or choose Put aside. The entry still says Not confirmed. The applet never sends the change again.

About identifies the applet as independent of Google. Appearance saves Moksha or Classic dark on this phone. Alarm and timers links the current sleep timer with Android alarms, timers and sound settings. Help offers reload and sign-in checks, the original page, Android notifications, app information and storage, and Moksha Settings. About shows the available version or development label, terms, privacy and open source licences. Copy details for support copies version information and the phone model. It does not send a report.
