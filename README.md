# YouTube Music for Android

Keep the mini-player in reach while you browse for the next song or podcast. In **Up next**, you can try a different listening order without rearranging your YouTube Music queue.

Choose **Listen without an account** to search or browse Charts, New releases, Moods and Podcasts. Guest results and playback open on music.youtube.com. Sign in on the website to use your library and the applet's player.

<p>
  <a href="docs/screenshots/welcome.png"><img src="docs/screenshots/welcome.png" width="46%" alt="Welcome screen with appearance choices, sign-in and guest listening"></a>
  <a href="docs/screenshots/search.png"><img src="docs/screenshots/search.png" width="46%" alt="Search screen with recent queries and shortcuts to Charts, New releases, Moods, Podcasts and History"></a>
</p>

Android Layoutlib rendered these screens with the applet's production components, the default Moksha theme and sample data. Tap either image for a larger view.

## Try it after signing in

- **Repeat a search.** Open Search and tap a phrase under **Recent in this session**. Tap the cross beside a phrase to forget it, or **Clear** to remove the session list. Your website search history stays intact.
- **Plan a listening order.** Open **Up next** and tap **Plan order**. Move or remove playable entries on the current page. Use **Undo** to reverse an edit. Tap the play button beside an entry when you want to hear it. YouTube Music still controls autoplay.
- **Pick up a podcast.** Jump back 15 seconds in a seekable episode. Open **Playback options** to change speed or set a 15-minute sleep timer. Stopping playback or opening the website cancels the timer.

Keep the applet in the foreground while listening. YouTube Music supplies the audio and decides which items and controls are available. Opening the catalog on the website stops playback.

In **Appearance**, choose **Moksha theme** or **Classic dark**. The applet remembers your choice. The expanded player stays dark in both themes.

## Build the applet

Build this Kotlin and Compose applet from the repository root with the local Moksha checkout at `9b560305300e90a76c2c223e0f62852c1a3db2ba` or a compatible revision. Older artifacts under the same SDK version can lack browser mute and renderer recovery. Run the platform setup and local build first. Point MOKSHA_HOME at the prepared checkout and use its CLI and matching Android artifacts together.

```sh
cli="$MOKSHA_HOME/cli/moksha/bin/moksha.mjs"
node "$cli" applet prepare .
node "$cli" applet check .
node "$cli" applet build .
```

Use the default Dev applet. Sign in on the visible website. Playback and catalog controls depend on verified website state. See [verification](docs/verification.md) for known limits.

## Find the code

[The adapter](page.ts) reads the catalog and the separate player declared in [the manifest](moksha.json). [Kotlin screens](src/main/java/applet/) render browsing, the mini-player and Up next. A website player visit supplies moving video. Follow the [account and playback rules](docs/site.md#playback-and-proof) when returning to native controls.

See the [spec](SPEC.md), [tasks](TODO.md), [contribution guide](CONTRIBUTING.md) and [agent instructions](AGENTS.md).

The bundled fonts carry their own licenses. See [Zen Maru Gothic](src/main/assets/licenses/zenmarugothic-OFL.txt) and [IBM Plex Mono](src/main/assets/licenses/ibmplexmono-OFL.txt).
