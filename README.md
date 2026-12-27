# YouTube Music for Android

Build this Kotlin and Compose applet from the repository root with the local Moksha checkout at `9b560305300e90a76c2c223e0f62852c1a3db2ba` or a compatible revision. Older artifacts under the same SDK version can lack browser mute and renderer recovery. Run the platform setup and local build first. Point MOKSHA_HOME at the prepared checkout and use its CLI and matching Android artifacts together.

```sh
cli="$MOKSHA_HOME/cli/moksha/bin/moksha.mjs"
node "$cli" applet prepare .
node "$cli" applet check .
node "$cli" applet build .
```

Use the default Dev applet. Sign in on the visible website. Playback and catalog controls depend on verified website state. See [coverage and phone observations](docs/coverage.md) for known limits.
