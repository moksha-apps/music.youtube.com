# Android verification

These results apply to the named builds and environments. A website visit establishes only what was visible on the site. Check [site behavior](site.md) for integration details and [open work](../TODO.md) before relying on a result.

## Current evidence

The final source at `98cb425` passed the default Dev build, applet check, 37 adapter tests and the host checks in the implementation run. Host simulations covered repeated presses, both redirect cases and the short muted run. They used substitute browsers and clocks. The final source review found the two redirect fixes in place. No phone run of that revision is recorded. The [outstanding checks](../TODO.md#due-in-priority-order) include real shutdown timing and Stop behind a dialog.

The [adapter checks](../tests/page.test.mjs) cover stale menus and panels, ambiguous actions, episode identity, explicit empty messages, reordered queue entries and late play replies after Pause. The [host checks](../tests/host.sh) exercise profile and Library preferences, media buttons, episode seeks, local queue order and Undo, suggestions and shelf order. A passing synthetic case does not establish that the live site still supplies that control.

### Phone observations on 29 and 30 December 2026

These are observations of earlier Dev builds. The current single-song restrictions supersede earlier playback behavior.

| Build | What happened | Limit or later change |
| --- | --- | --- |
| `5b9930e` | A missing explicit selection led to a chooser. Welcome then stayed visible despite a signed-in status. | The next observed build reached Home twice. |
| `e03f1ac` | Two cold opens reached Home. Tabs, New releases, album, Back and large text were visited. One song showed the expected title. In-app and media-key Pause worked. Leaving and returning did not restart it. | No ad, automatic next, headset hardware or timer check in that run. |
| `d6166e8` | A song started after about five seconds. In-app and notification Pause and Play held position. A five-minute timer paused playback. Automatic advance occurred on this older build. | Empty lists stalled. A changing Explore list could take the wrong tap. Transport buttons were unavailable and the expanded header failed to take taps. |
| `c3db018` | Empty Songs, Albums and Artists appeared. Three album pages failed to fill. Podcasts was still loading at seven seconds and the bar lost its title. | Browsing only. |
| `3f87832` | Cold launch took 2,525 ms. Two of three release visits showed songs, one and sixteen respectively. | Back changed tiles, New releases lost its place and Podcasts stayed blank for about seven to ten seconds. |
| `7e8e3ee` | Cold launch took 2,433 ms. Songs, Albums and All showed the expected rows. Back from an album restored the rows. | Silent browsing. This did not establish behavior for every filter or list length. |
| `db7b191` | Empty Library Albums, one-word Search, Songs, All and Back worked. Multiword queries reported Another page opened. A monitored press ran for about 1.45 seconds between the start and timeout markers. Monitoring detected no audible track or focus. | The bar stayed on Loading with Next and another press failed to start. The first attempt lacked monitoring. Only the repeated attempt supplied the timing. |

The later source decodes spaces separately from literal plus signs, closes the quiet player, suppresses Next, records how a press ends and checks identity before restoring metadata. The original cause of the failed second press remains uncertain. The updated behavior needs a phone check.

### Timing baseline

On `db7b191` cold launch took 2,684 ms. Android counted the following late frames during each observed interval. These counts include loading and navigation. They do not measure time to first live content.

| Journey | Late frames | Total frames |
| --- | ---: | ---: |
| Start | 59 | 264 |
| First scroll down | 43 | 235 |
| Scroll up | 68 | 164 |
| Explore | 63 | 236 |
| Library | 38 | 325 |
| Home | 28 | 192 |
| Search results | 106 | 326 |
| Select Songs | 178 | 183 |
| Long Songs scroll | 130 | 945 |

The later loading bars fade individually. No repeat measurement establishes the effect. Keep simulated timings separate from phone frames and actual silence.

## Earlier builds before the redesign

The remaining notes are historical. In particular, the former queue filter, website-only panels and dialog player describe the named builds. See the [current player](../SPEC.md#the-player) for today's controls.

### Welcome and Search before the redesign

At `0faced5` host renders used sample data for Welcome, guest browsing and Search. All nine measured browse labels exceeded a contrast ratio of 4.5 to 1. At `975cdac` the normal Search render matched the earlier image. At double text size New releases wrapped, the tile grew and the lowest measured contrast across five labels was 8.63 to 1. The [Welcome](screenshots/welcome.png) and [Search](screenshots/search.png) samples show the earlier interface.

Earlier phone checks preserved the guest query in a website visit, switched between WebView and GeckoView in signed-out Moksha Settings and retained Classic dark across relaunch. Cold starts at `0faced5` and `975cdac` reached the foreground in 2,361 and 2,354 ms. Android reported 17 of 38 and 26 of 37 frames late in the first ten seconds. Those runs did not establish signed-in behavior.

### Emulator

Through 9626ba3 the signed-in catalog survived upgrades. Search could lose proof while the site retained results. Reloading Home restored the catalog. On 1871b1e the player switched between Video and Audio and paused at 1:38. On 93986a6 the paused return restored verified Home after a player proof failure. The second browser slot was signed out, so these runs do not establish isolation between two authenticated accounts.

### Phone playback

On 555646b a paused seek moved the timer from 0:47 to 1:17. Up next opened and closed without restarting playback. On 26c4372 clearing an unmatched queue filter brought back Current item and Now playing. On 8abd4d8 repeated visits to Home, Library and Home showed 0:13, 0:27 and 0:41 before Pause at 0:46. The timers alone cannot establish audible output.

### Samsung queue on e3f80f8

Search and the first live group appeared by 9.4 and 12.3 seconds on the first launch after upgrade. The same 5:11 selection showed Home 0:11, Library 0:22 and Home 0:32. Pause held at 0:38. The native queue indicated the current entry. An unmatched query showed No matches on this page. Clear dismissed the keyboard and restored Current item and Now playing.

That build read up to 100 loaded entries around the current occurrence, retains absolute indices for repeated entries and checks a live occurrence token before action. The observed queue fit in one page. Page navigation, duplicates across pages and external reordering still need checks. The website controls continuation beyond loaded entries.

After one warmup, open to Current item took 11064, 12275 and 12171 ms and Close to Up next took 11781, 15253 and 12054 ms. The earlier 8abd4d8 medians were 10786 and 11697 ms. Panel measurements include device wake and possible app reopen. Android reported zero additional frames across most dialog intervals. Treat the higher medians as unresolved, with no useful frame comparison.

### Native player and queue

19f532c on the Samsung kept Search visible while the first result loaded. Native Pause then expansion showed 0:14 of 5:11. Resume, collapse, re-expansion and Pause showed 0:47 then 0:53. The Up next sheet went through 25, 25 and one entry. Previous and Current item returned to pages two and one. Closing the queue restored 0:53. No acoustic output, Android background or headset claim.

The visual review compared isolated fictional 1080 × 2257 renders on the phone. The baseline repeated Links and a Site tab. The first artwork shelf repeated tracks below it and made the website more prominent than the queue. d7716bb separated shelf entries, removed the Site tab, moved site controls into options and highlighted repeat and shuffle when the labels indicated a known state. Only Profile 1 and Add account appeared. The existing session was retained. Switching is unverified. The 99b190c preview at 145% text showed short titles getting cut off in the shelf.

### Scaled views, recovery and website access

The 145% sample on eaf6f6e showed both short titles in full. The selected item used level bars and the repeat-one indicator fit inside the arrows. An independent review passed the Home and playing views. 48b840b showed a slice of the next cover at 145% and the normal-size paused state used Play. The temporary render code was removed in 7587487. The live Samsung search on that build opened the native player at 0:07 of 5:11. Playback options, Close and Collapse were available.

7099a03 retained which player surface was requested, without retaining its private contents across proof changes. A checking surface permits Pause while the verified track is unavailable. Browser mute intent stays separate from provider confirmation. A paused selection moved from 0:05 to 0:35 with +30s. Android Back during an actual unplanned owner change, advertisement startup and a failed unmute still require verification.

Across four pairs after one warmup, median panel observation times for Library and Home changed from 6520.5 and 9352 ms on 7587487 to 6644 and 6966 ms on 7099a03. After removing continuous loading animation the number of measured frames fell from 1653 to 156, with 133 then 89 missed deadlines. The proportion of missed deadlines rose. One measured Home observation in each run lacked Play and Up next together. Do not infer audible output or smooth playback from this journey.

4b75676 decodes expanded covers separately from the shelf. It does not request a fabricated higher-resolution URL. Website-supplied thumbnails may still look soft. Loading guards now keep a Pause action and reserve the website option for an actual notice or advertisement.

### Website visits through 4b75676

| Entry | Reason |
| --- | --- |
| Accounts, sign-in, linked sign-in windows | The website proves the account and handles challenges and consent. Returning requires fresh proof. |
| Library and playlist management, detail options | The native catalog can open verified rows. Collection edits, playlist changes and service-specific menus still use the site. |
| Empty, unsupported or partially loaded lists | Reload and supported continuation stay native. The website action opens the current page for the remaining rows or an unsupported layout. |
| Website player in playback options or recovery | A particular media item may require interaction or present a control the adapter cannot verify. Slow startup alone keeps the native surface. |
| Lyrics, Related and site tabs | Open the available site tab with the current player. These panes have no native body. |
| Queue options and Manage queue | The applet can page, filter and select loaded occurrences. Reorder, edit and service actions need the actual menu. |
| Advertisement during player startup | The official player can appear automatically. The applet does not bypass the advertisement. |

At that revision the expanded player was a native dialog. A mode toggle requests the website's own audio or video operation. The cover is not a native video surface. Use the website player to see moving video. The catalog and player have separate mounts. A normal catalog tab change does not request either website window.

On 4b75676 the Samsung retained the session and opened native Home. Search returned the same result. Pause and expansion showed 0:03 of 5:11. Up next showed 25 entries, page 1 of 3, Find in queue and Current item. Close restored the expanded player at 0:03. No transfer, playlist edit or website action was requested. This does not verify acoustic output or the resolution of a live cover.
