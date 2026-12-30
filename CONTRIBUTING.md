# Contributing to YouTube Music for Android

Start a focused branch from `origin/develop`. Read the relevant [spec](SPEC.md) and [open tasks](TODO.md). Follow the [build guide](README.md) from this repository root for app changes.

Use the matching platform checkout for the CLI and Android artifacts. Run `node --test tests/page.test.mjs` from the applet root. After the default Dev build, set `JAVA_HOME` and `MOKSHA_HOME` as described in the [build guide](README.md#build-the-applet) and run `sh tests/host.sh`.

For player changes check the [silent run limits](docs/site.md#playback-and-proof). Check the selected occurrence, Pause during a proof gap, a reachable Stop and the saved bar after shutdown. Report device observations separately from host results. A timer alone cannot establish sound or silence.

Use synthetic data. Keep account details and private captures out of Git. For documentation, check links and commands. Run `git diff --check`. Describe the old behavior, the change and the verified result in the commit body following the [project instructions](AGENTS.md). Open pull requests against `develop` and identify untested cases.
