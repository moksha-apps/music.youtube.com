# YouTube Music tasks

Use the matching sections of the [product specification](SPEC.md) for scope. An unmarked task can still need assessment.

## 1. Listeners and channels

- [ ] Sign in for the first time.
- [ ] ⚠️ Verify guest listening on the visible website. Native playback still requires matching signed-in owners.
- [ ] Sign in again after the session ends.
- [ ] Switch account or channel.
- [ ] Confirm Move up survives relaunch and leaves playback and the selected browser profile unchanged.
- [ ] Remove an account from this phone.

## 2. Home and listening history

- [ ] Play something from Home.
- [ ] Browse by mood.
- [ ] Listen to a mix.
- [ ] Line up a song.
- [ ] Like or dislike a song.
- [ ] Pin to Listen again.
- [ ] Save a song to a playlist.
- [ ] Share.
- [ ] Find something you played before.
- [ ] Remove one song from history.
- [ ] Pause or clear history.

## 3. Discovery and episodes

- [ ] See what's new.
- [ ] Check the charts for a country.
- [ ] Explore a mood or genre.
- [ ] Find and play a podcast episode.
- [ ] Save an episode for later.
- [ ] Act on an episode or show.

## 4. Finding music

- [ ] Search for music.
- [ ] Search only your library.
- [ ] Search by voice.
- [ ] Tidy recent searches.

## 5. Now playing

- [ ] Control playback.
- [ ] Watch the video.
- [ ] Listen to a podcast.
- [ ] Reorder or remove songs in the queue.
- [ ] Tune what plays next.
- [ ] Save the queue as a playlist.
- [ ] Clear the queue.
- [ ] Follow the lyrics and share a line.
- [ ] Read and write comments.
- [ ] Set a sleep timer.
- [ ] Change the quality of this song.
- [ ] Play on another device.
- [ ] See playback details.
- [ ] Deal with interrupted playback.

## 6. Artists and releases

- [ ] Explore an artist.
- [ ] Subscribe to an artist, or hide one.
- [ ] Save or act on an album.
- [ ] Look at a profile.

## 7. Library and offline listening

- [ ] Find something in your library.
- [ ] Create a playlist.
- [ ] Add songs to a playlist.
- [ ] Edit a playlist.
- [ ] Remove or move one song.
- [ ] Sort or search inside a playlist.
- [ ] Work on a playlist together.
- [ ] Act on a whole playlist.
- [ ] Delete a playlist.
- [ ] Download music.

## 8. Preferences and help

- [ ] Verify Moksha Settings on startup, signed out, on recovery and after returning from the website. Check WebView fallback without a matching browser provider.
- [ ] Switch between the default Moksha theme and Classic dark in Accounts. Check the saved choice after restart and the active player during a change.

- [ ] Verify the Android notifications, sound, storage and About links in Accounts. Check the help and privacy routes on the site.
- [ ] Change the default audio quality.
- [ ] Free up space.
- [ ] Import playlists from another service.
- [ ] Let a song or artist back in.
- [ ] Reshape recommendations.
- [ ] Update the applet when the site changes.

## Interaction details

- [ ] Expose recent queries and browse shortcuts before the keyboard.
- [ ] Offer radio-style mixes, Play all, pinned listening shortcuts and song credits from the appropriate rows.
- [ ] Show ad position, sponsor and the available skip action.
- [ ] Keep transport in place while browsing related music, lyrics, discussion and the queue.
- [ ] Protect the names and ordering of automatic playlists.
- [ ] Offer downloads only for eligible Premium content or owned uploads when supported.
- [ ] Explain when a change also affects YouTube.

## Listening preferences

- [ ] Set restricted mode, explicit labels, inclusion of YouTube likes and the remembered save destination.
- [ ] Choose mobile and Wi-Fi quality separately with 48, 128 and eligible 256 kbps modes.
- [ ] Configure autoplay, dynamic queue, connected devices, silence skipping, volume leveling, unplug pause and Android equalizer.
- [ ] Control download quality, Wi-Fi restriction, smart mixes, automatic episodes, used and free space and clearing downloads.
- [ ] Manage watch and search history separately. Import playlists, revisit feedback and excluded artists, choose languages and artists or reset recommendations.
- [ ] Set new release, podcast, mix and collaboration alerts, quiet hours and Android notification permissions.

## Recovery and decisions

- [ ] Keep controls reachable while buffering.
- [ ] Distinguish empty history, library, queue and downloads from network failure.
- [ ] Offer permitted downloads during outages, regional restrictions or session expiry and show retry, reconnect or update as appropriate.
- [ ] Choose a visible entry for voice and hum search.
- [ ] Confirm playlist collaboration, automatic lists, offline rights, ads, remote devices and error handling against the service.
- [ ] Verify background audio, screen-off behavior, interruptions and media notification controls in a build before claiming support.

## Remaining verification

- [ ] Switch between two authenticated accounts and channels, cancel a switch and restart. Check warm return, slow proof and a mismatch during playback against the [account deadlines](docs/site.md#playback-and-proof).
- [ ] Compare repeated searches, empty results and final pages with delayed documents. Verify Back restores the selected shelf and an old page cannot replace a newer result.
- [ ] Check music, video, mixes, radio, ads and denial separately. Confirm audible output across automatic advances, focus loss, Bluetooth changes, delayed headset commands and background return.
- [ ] Exercise queue duplicates across pages, unavailable items, reorder, shuffle, repeat and autoplay. Confirm the selected occurrence and compare the visible queue with the site.
- [ ] Check missing lyrics, Related and return to the current queue on a music track. Verify playlist changes on authorized fixtures and inspect sharing without sending.
- [ ] Repeat [queue and panel measurements](docs/verification.md) with the same warmup and distinguish app reopen time from panel latency.
