# Contributing to Substack for Android

Start a focused branch from `origin/develop`. Read the relevant [spec](SPEC.md) and [open tasks](TODO.md). Follow the [build guide](README.md) from this repository root for app changes.

For app changes, follow the [device checklist](TODO.md) and compare the [recorded checks](docs/verification.md) for the relevant build. Open a story from Inbox and check Back, type settings and reading position. Verify a synthetic draft stays private when the account changes. Chat and Activity visits can change read status. Stop before submitting anything.

For adapter work, run `node --test test/page.test.mjs` with a Node runtime that supports TypeScript stripping. Compare failures with the documented fixture gap. Keep the owner check strict. The two known Java progress assertions also await approval. Record new failures separately.

Use synthetic data. Keep account details and private captures out of Git. For documentation, check links and commands. Run `git diff --check`. Describe the old behavior, the change and the verified result in the commit body following the [project instructions](AGENTS.md). Open pull requests against `develop` and identify untested cases.
