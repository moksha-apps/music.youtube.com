# Android coverage

Problem ID: applet-integration
Problem: Integrate and verify the three Android applets
Spirit animal: 🦦 Otter

See [site observations](site.md) and [plan](plan.md). Site means a visible handoff, including interaction with player tabs. A handoff leaves native parity open.

| Journey | Implementation | Samsung verification and acceptance |
| --- | --- | --- |
| Google sign-in | Website then native owner and document checks | Web avatar visible on fd8dbd0 but native verification remained pending. On 62bf502 the native Home, Search, Moods, History and Library appeared after upgrade. Verify warm return and slow proof. |
| Home, Explore, moods, podcasts and history | Native catalog, website on unavailable routes | Check live rows and category taps against the selected destination. Restore the same row on Back. |
| Search, albums, artists and playlists | Native routes and bounded page turns | Check repeated terms, continuation and actual last page. Verify changed documents cannot overwrite a newer selection. |
| Library and subscriptions | Native collection links and lists. Management on site | Check saved state across a return. Leave changes at confirmation. |
| Queue, shuffle, repeat, autoplay | Native queue selection and supported toggles. Management on site | Require current playable occurrence and observed state change. Verify transition, duplicates, unavailable entries and editable queue boundaries. |
| Audio and video, seek and mini-player | Native controls around a separate website player | Verify sustained playback, seek, mode switch and minimized navigation. Confirm local output independently of the displayed position. |
| Lyrics and related | Site tabs reached from controls where available | Check absent lyrics, track changes and return to the same queue. Native text rendering remains open. |
| Interruptions and Android controls | Foreground media session and guarded pause. Background resume disabled | Verify headset, focus, automatic advance and delayed proof. Require matching scopes for playback and browse data. Check silence separately from metadata removal. |
| Uploads, settings and sharing | Native share chooser for watch, channel and podcast links. Website for other actions | Confirm route availability. No uploads, external sends or changes. |

## Samsung on 62bf502

Search for piano returned live items. One selection showed a 5:11 local media duration. The clock advanced from 0:18 to 0:55 across opening and closing Up next. Returning to Home stopped it at 1:07. Play resumed it, Library kept advancing to 1:27 and Home paused it again at 1:37. No independent acoustic check. The website showed No songs where the native collection showed Retry. Check both cases after the fix.

Three idle native Home samples over 5.26, 5.23 and 5.27 seconds reported 57.0, 26.8 and 26.6 app CPU ms/s, with PSS 205482, 204194 and 196381 KiB. The earlier sign-in samples measure a different screen.

## Samsung on 9081e60

Revision 096bb20 left the selected item at zero. After waiting for the verified item, the same result advanced from 0:05 in Search to 0:20 on Home, 0:37 in Library and 0:57 back on Home. Native Pause changed to Play at 1:14. This single successful journey does not establish uninterrupted sound, behavior on slower connections or automatic transitions.

## Samsung on 424d56a

The signed-in native piano search returned rows. After selecting a result, the 5:11 player reached 0:11, Up next showed the current item and seven more durations, then Library showed 0:55 and 1:10. Pause changed the action to Play at 1:17. No acoustic or hardware evidence. Check keyboard and accessibility activation in the visible player, Next after Pause and automatic advance separately.

## Samsung on 26b3ed1

Piano search and Play reached 0:03 of 5:11, then Home at 0:20, Library at 0:35 and Home at 0:46. Pause changed to Play at 0:52. This establishes a moving player across those tabs only. Recheck automatic advance during a move, Back while checking the account, account mismatches, transient verification failure and acoustic output. Main website visits still stop playback.

## Samsung on f15f2ff

Native piano search returned results. One item showed 0:04 of 5:11, Home 0:19, Library 0:36 and Home 0:51. Pause changed to Play at 0:58. This covers the single-item journey through verified navigation. A moving clock does not identify the physical output. No proof of automatic advance, playback during slow verification, headset events or audio focus recovery. The player keeps Pause available during navigation but requires fresh account proof before restoring other controls.

On a20dc3c the verified strip can reuse the current cover on screens at least 400 dp wide. No image when the current item is uncertain or an ad is showing. Recheck transitions, narrow screens and stale artwork.

## Samsung on a20dc3c

The same search reached the 5:11 item. Seven +30s taps in Controls moved the timer through 2:54 and 4:49. After closing Controls and choosing Home it showed another item at 0:09 of 3:14 without choosing Next. Pause held at 0:14. This supports a transition around navigation. The panel cannot time exactly when it happened or establish seamless audio.

On c54226e the public tab bar survives navigation. Main-only route changes enter a bounded player check. An interruption requests a browser mute before page pause. A fresh user playback request can restore player sound after verification. Check actual output, delayed proof and a route change while a new item loads. Showing the site and backgrounding are separate journeys.

## Foreground playback through d71aa49

On c54226e the 5:11 music item moved from 0:01 to Home 0:14, Library 0:33 and Home 0:45. Pause held at 0:53. On e052550 the corresponding positions were 0:00, 0:12, 0:25, 0:38 and 0:44. That build's catalog update filter could miss recovery after an owner check. Removed it on d71aa49. The single opaque foreground remains.

On d71aa49, the same music item reached Home 0:11, Library 0:25 and Home 0:35. Pause held at 0:42. The paused player remained available across one warm-up and four measured Library and Home pairs. Library reached Listening history and Home showed a playable group. The median tap-to-inspection samples were 6249 ms and 8957.5 ms. The earlier c54226e medians were 5767.5 and 8945 ms. The panel and network are part of those samples. Missed frame deadlines remain high.

After switching apps and returning at 0:42, Controls and Open player showed a choice to restore browser sound. Restore and open reached the website. Back returned to the same paused position. Native Play advanced to 0:49 and Pause held at 0:54. This verifies the explicit restore flow and playback state only. Sound, Bluetooth, audio focus, lock screen controls and a deliberately delayed account check still need independent evidence. A covered catalog still requests pause. A failed pause blocks a new item only if that document was exposed and its browser mute is unconfirmed.

## Samsung on ed85001

The 5:11 result reached Home 0:12, Library 0:23 and Home 0:35 before pausing at 0:42. Opening the player, switching to another app and returning brought back the paused native strip at 0:42 instead of leaving a muted website in front. The main Site visit offered Keep muted and Restore sound on return. Restore sound left the site open. Opening Search on that site and backing out of the keyboard and sheet restored native Home followed by playable groups. This verifies the route and interruption paths for these visits. A website redirect can still prevent a requested route from matching. Check artist handles, delayed verification, mood clicks and hardware disconnects separately.

Four paused pairs after warm-up reached the native Library controls and the live Home group. Library uses a static link as its endpoint. Its median of 6632.5 ms does not measure loading saved music. Home took 9671 ms including panel overhead. Both are slower than the original sample. There is no conclusion about the cause or about audible playback.

## Samsung on d486320

The same 5:11 item advanced from 0:00 through Home 0:12, Library 0:25 and Home 0:37. Pause held at 0:42. The first four measured navigation pairs after a warm-up reached both screens with Play and Up next. Medians were 6328 ms for native Library controls and 8581.5 ms for Home with a playable group. The original c54226e medians were 5767.5 ms and 8945 ms. Six measured pairs gave medians of 6498 and 7675 ms. On the last Home visit playable content appeared before both paused controls were observed. The next check found the paused position unchanged. Frame deadlines and Library performance remain open.

The app now begins the owner digest during document observation. A document key alone never unlocks the catalog. The player proof gap stays bounded at 4.5 seconds. An unplug requests a fresh owner check before restoring the paused strip. A category reset after leaving Moods is disclosed. A physical disconnect and the category reset still need verification.

## Samsung on 1abd1ed

Home displayed Links on playable rows. Expanding the first showed Share link. No recipient was selected and the Android chooser remains unverified. The chooser accepts only a canonical watch, channel or podcast address after a fresh owner check. Playlist links, tracking parameters, queue context and search terms stay out of the share payload.

Library → Playlists showed Filter page. A synthetic unmatched term displayed Show all and Clear filter. Clear filter accepted a tap. This is a local title and subtitle filter over the loaded page. Verify a positive match with duplicates and the next page separately. No saved items were changed.

## Samsung on 555646b

After one warmup pair, four Library and Home pairs reached the static collection controls and live Home play rows without an active player. Library missed 20 deadlines in 86 frames. Home missed 32 in 108. Earlier 1abd1ed measured 23 in 90 and 35 in 121 respectively. High variability and panel overhead prevent a speed claim.

Home → Links → Share link opened a system overlay. The panel could not identify its contents. Back returned to the expanded row without sending. Library → Playlists → Filter page showed Show all for one letter and a playlist row for another after clearing the first filter. No playlist modification. Check scroll restoration with enough entries to span multiple screens.

## Queue and playback on Samsung through 8abd4d8

On 555646b, a paused seek moved from 0:47 to 1:17. Opening and closing Up next kept playback paused. On fe48dd0 and 26c4372, an unmatched queue filter returned no rows. Clearing it restored Current item and Now playing. On 26c4372 the keyboard closed. A physical headset pause racing a queue selection still needs verification.

With the same 5:11 selection, Home, Library, Home and Pause showed 0:12, 0:25, 0:36 and 0:44 on 26c4372 and 0:13, 0:27, 0:41 and 0:46 on 8abd4d8. These clocks do not confirm audible output.

After one warmup pair and four measured pairs, the first checks showed paused controls 5 of 8 times on 26c4372 and 7 of 8 times on 8abd4d8. Library and Home medians changed from 6683 and 6639 ms to 6732.5 and 8352.5 ms. Frame deadline misses rose from 75 of 211 to 96 of 227. Library measures native controls. Home includes live groups. Both include panel latency. Session reuse has no demonstrated speed benefit.

## Samsung queue on e3f80f8

Search and the first live group appeared by 9.4 and 12.3 seconds on the first launch after upgrade. The same 5:11 selection showed Home 0:11, Library 0:22 and Home 0:32. Pause held at 0:38. The native queue indicated the current entry. An unmatched query showed No matches on this page. Clear dismissed the keyboard and restored Current item and Now playing.

The adapter reads up to 100 loaded entries around the current occurrence, retains absolute indices for repeated entries and checks a live occurrence token before action. The observed queue fit in one page. Page navigation, duplicates across pages and external reordering still need checks. The website controls continuation beyond loaded entries.

After one warmup, open to Current item took 11064, 12275 and 12171 ms and Close to Up next took 11781, 15253 and 12054 ms. The earlier 8abd4d8 medians were 10786 and 11697 ms. Panel measurements include device wake and possible app reopen. Android reported zero additional frames across most dialog intervals. Treat the higher medians as unresolved, with no useful frame comparison.

## Samsung on 0c5d795

The playing selection showed 0:03 of 5:11 on Search, 0:16 on Home, 0:33 in Library and 0:46 on Home. Pause showed 0:52. Up next reported 51 loaded entries, one marked Now playing. The queue still needs a same-track ad and a transient refresh interruption. The private feed now controls retirement. A failed control disables occurrence actions until a successful refresh. Untitled entries keep their positions with no available actions. An item change intentionally resets page and filter to follow its new station.

## Native player and queue

19f532c on the Samsung kept Search visible while the first piano result loaded. Native Pause then expansion showed 0:14 of 5:11. Resume, collapse, re-expansion and Pause showed 0:47 then 0:53. The Up next sheet went through 25, 25 and one entry. Previous and Current item returned to pages two and one. Closing the queue restored 0:53. No acoustic output, Android background or headset claim.

The visual review compared isolated fictional 1080 × 2257 renders on the phone. The baseline repeated Links and a Site tab. The first artwork shelf repeated tracks below it and made the website more prominent than the queue. d7716bb separated shelf entries, removed the Site tab, moved site controls into options and highlighted repeat and shuffle when the labels indicated a known state. Only Profile 1 and Add account appeared. The existing session was retained. Switching is unverified. The 99b190c preview at 145% text showed short titles getting cut off in the shelf.

## Scaled views, recovery and website access

The 145% sample on eaf6f6e showed both short titles in full. The selected item used level bars and the repeat-one indicator fit inside the arrows. An independent review passed the Home and playing views. 48b840b showed a slice of the next cover at 145% and the normal-size paused state used Play. The temporary render code was removed in 7587487. The live Samsung search on that build opened the native player at 0:07 of 5:11. Playback options, Close and Collapse were available.

7099a03 retained which player surface was requested, without retaining its private contents across proof changes. A checking surface permits Pause while the verified track is unavailable. Browser mute intent stays separate from provider confirmation. A paused selection moved from 0:05 to 0:35 with +30s. Android Back during an actual unplanned owner change, advertisement startup and a failed unmute still require verification.

Across four pairs after one warmup, median panel observation times for Library and Home changed from 6520.5 and 9352 ms on 7587487 to 6644 and 6966 ms on 7099a03. After removing continuous loading animation the number of measured frames fell from 1653 to 156, with 133 then 89 missed deadlines. The proportion of missed deadlines rose. One measured Home observation in each run lacked Play and Up next together. Do not infer audible output or smooth playback from this journey.

4b75676 decodes expanded covers separately from the shelf. It does not request a fabricated higher-resolution URL. Website-supplied thumbnails may still look soft. Loading guards now keep a Pause action and reserve the website option for an actual notice or advertisement.

## Where the website appears

| Entry | Reason |
| --- | --- |
| Accounts, sign-in, linked sign-in windows | The website proves the account and handles challenges and consent. Returning requires fresh proof. |
| Library and playlist management, detail options | The native catalog can open verified rows. Collection edits, playlist changes and service-specific menus still use the site. |
| Empty, unsupported or partially loaded lists | Reload and supported continuation stay native. The website action opens the current page for the remaining rows or an unsupported layout. |
| Website player in playback options or recovery | A particular media item may require interaction or present a control the adapter cannot verify. Slow startup alone keeps the native surface. |
| Lyrics, Related and site tabs | Open the available site tab with the current player. These panes have no native body. |
| Queue options and Manage queue | The applet can page, filter and select loaded occurrences. Reorder, edit and service actions need the actual menu. |
| Advertisement during player startup | The official player can appear automatically. The applet does not bypass the advertisement. |

The expanded player is a native dialog. A mode toggle requests the website's own audio or video operation. The cover is not a native video surface. Use the website player to see moving video. The catalog and player have separate mounts. A normal catalog tab change does not request either website window.

On 4b75676 the Samsung retained the session and opened native Home. Search returned the same piano result. Pause and expansion showed 0:03 of 5:11. Up next showed 25 entries, page 1 of 3, Find in queue and Current item. Close restored the expanded player at 0:03. No transfer, playlist edit or website action was requested. This does not verify acoustic output or the resolution of a live cover.
