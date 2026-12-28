# YouTube Music for Android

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
