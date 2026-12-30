# YouTube Music for Android

Browse Home, Explore, Search and Library. Open a release, read episode notes or share a song link. **This build is silent on purpose.** A signed-in press can start one muted song. After checking progress, the applet limits the trial to 1.5 seconds. Neither the applet nor its embedded website offers audible listening in this build.

## Start here

Choose **Sign in with Google** to use the website's sign-in page. Choose an account if asked. The applet remembers an explicit account selection. Only the active verified account can be removed here. If account storage cannot be read, retry. Clearing storage would affect every account on this phone.

**Listen without an account** lets you browse public shelves, search and open lists. Guest listening and some mood choices open the site after a question. Filters can require sign-in. Guest mode lasts for this visit.

## Try it

- Open **Search**. Typing uses local suggestions until you submit a query. A direct song suggestion can start the silent player. **Recent** holds phrases for this session. Remove one or confirm **Clear** to forget them here. YouTube history stays intact.
- Choose **Library** in Search. The public page loads first, with its results hidden until the Library side answers or you choose public results. In Library, alphabetical sorting covers loaded rows. If saved choices cannot be read, a new order or layout lasts only for now. Use **Load the rest** when a list stops early.
- Hold a song or tap its dots. **Play next** and **Add to queue** put songs before the website queue. Idle additions wait in memory and disappear when the app closes. In **Up next**, drag eligible rows within their group or use **Queue options**. Clear changes only the local plan. This build never starts another song by itself.
- After a press, **Loading** waits for the page to identify the song. The trial's **Stop** row pauses it. The player's full Stop also clears the saved place and local additions. A named saved song can return paused. Older positions without titles have no card.
- Open **Settings** for Appearance, Android alarms and timers, Help and About. **Moksha** and **Classic dark** share a dark player. Account changes such as likes, playlist edits and subscriptions finish on the website. Check for applet updates manually in Moksha.

Android Home, another app or a call interrupts playback. A return is silent. Leaving clears temporary search state. Sleep timers need the foreground player and end on exit or website handoff. The silent run ends before a minutes-long timer can expire.

## Build the applet

Build this Kotlin and Compose applet from the repository root with the local Moksha checkout at `9b560305300e90a76c2c223e0f62852c1a3db2ba` or a compatible revision. Older artifacts under the same SDK version can lack browser mute and renderer recovery. Use JDK 17 and an Android SDK with the platform in [the build configuration](build.gradle.kts). In the platform checkout run `npm run setup` on first use and `npm run build:local` after setup or SDK changes. Point MOKSHA_HOME at the prepared checkout and use its CLI and matching Android artifacts together.

```sh
cli="$MOKSHA_HOME/cli/moksha/bin/moksha.mjs"
node "$cli" applet prepare .
node "$cli" applet check .
node "$cli" applet build .
```

Use the default Dev applet. Sign in on the visible website. Playback and catalog controls depend on verified website state. See [verification](docs/verification.md) for known limits.

## Find the code

[The adapter](page.ts) reads the catalog and the separate player declared in [the manifest](moksha.json). [Kotlin screens](src/main/java/applet/) render browsing, the mini-player and Up next. The website can supply video inside the expanded player. Follow the [account and playback rules](docs/site.md#playback-and-proof) when returning to native controls.

See the [spec](SPEC.md), [tasks](TODO.md), [contribution guide](CONTRIBUTING.md) and [agent instructions](AGENTS.md).

The bundled fonts carry their own licenses. See [Zen Maru Gothic](src/main/assets/licenses/zenmarugothic-OFL.txt) and [IBM Plex Mono](src/main/assets/licenses/ibmplexmono-OFL.txt).
