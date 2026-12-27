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
| Uploads, settings and sharing | Site-dependent | Confirm route availability. No uploads, external sends or changes. |

## Samsung on 62bf502

Search for piano returned live items. One selection showed a 5:11 local media duration. The clock advanced from 0:18 to 0:55 across opening and closing Up next. Returning to Home stopped it at 1:07. Play resumed it, Library kept advancing to 1:27 and Home paused it again at 1:37. No independent acoustic check. The website showed No songs where the native collection showed Retry. Check both cases after the fix.

Three idle native Home samples over 5.26, 5.23 and 5.27 seconds reported 57.0, 26.8 and 26.6 app CPU ms/s, with PSS 205482, 204194 and 196381 KiB. The earlier sign-in samples measure a different screen.

## Samsung on 9081e60

Revision 096bb20 left the selected item at zero. After waiting for the verified item, the same result advanced from 0:05 in Search to 0:20 on Home, 0:37 in Library and 0:57 back on Home. Native Pause changed to Play at 1:14. This single successful journey does not establish uninterrupted sound, behavior on slower connections or automatic transitions.

## Samsung on 424d56a

The signed-in native piano search returned rows. After selecting a result, the 5:11 player reached 0:11, Up next showed the current item and seven more durations, then Library showed 0:55 and 1:10. Pause changed the action to Play at 1:17. No acoustic or hardware evidence. Check keyboard and accessibility activation in the visible player, Next after Pause and automatic advance separately.

## Samsung on 26b3ed1

Piano search and Play reached 0:03 of 5:11, then Home at 0:20, Library at 0:35 and Home at 0:46. Pause changed to Play at 0:52. This establishes a moving player across those tabs only. Recheck automatic advance during a move, Back while checking the account, account mismatches, transient verification failure and acoustic output. Main website visits still stop playback.
