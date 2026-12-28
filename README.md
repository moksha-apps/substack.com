# Substack for Android

This applet uses Java Views and a TypeScript page adapter. It requires a Moksha Java SDK with named browser profiles and Session.setAudioMuted. Use the CLI and local Android artifacts from Moksha `9b560305300e90a76c2c223e0f62852c1a3db2ba` or a compatible checkout. Older exports under the same version can lack browser mute and renderer recovery. Rebuild the local platform and check the installed API before building.

```sh
moksha applet kit api --target java --json
moksha applet prepare .
moksha applet check .
moksha applet build .
```

Use the default Dev APK. Open the website to sign in. Close the site to return to the reader. Each of the two account slots has its own browser profile. A slot number is a local label. It does not identify the signed-in person. Reading preferences apply to both slots.

The [website guide](docs/site.md) separates observed controls from unverified actions. See [SPEC.md](SPEC.md) for intent and [TODO.md](TODO.md) for remaining work. The [verification guide](docs/verification.md) lists device checks and gaps.

After sign-in, use Home for Notes and stories, Inbox for subscriptions and saved items, and Search for people, publications, podcasts and posts. Use Aa in the reader to change the text size, line spacing or theme. Comments shows a preview. Start a private reply from a loaded comment. Reopen the same comment to recover it. Use the full thread to send a reply. Playback starts with a tap on the visible website player. When the site reports a seekable episode, the native foreground controls include a position slider, pause and 15-second jumps.

The article editor has five private draft slots per verified account and a local preview. Copy manually to publish on the website. The Note editor keeps one local working copy per verified account. Review transfers text into an empty website editor. Only the person using Substack can press Post. Check Drafts on the website if the transfer is uncertain.

The applet shows a bounded selection of available content. Open Substack for the full article, unsupported embeds, further results, relationship changes, reactions, messages, settings and publishing. A link marked separate session opens outside the main browser profile. It may require a separate sign-in.

When leaving the app after opening media or a website, or when headphones disconnect, the reader requests a local browser mute and separately tries to pause visible media. Use Menu → Restore browser sound to unmute. This may reveal audio still playing in an embedded player. A mute does not verify that playback stopped.

Lists show up to 24 items at first. Show more requests another 24 from the same document after checking the account again, up to 120 items or the document size limit. Use the site for rows it has not loaded. Search history stays in the current activity and is excluded from Android saved state.

## Source map

[The manifest](moksha.json) identifies the browser context. [The adapter](page.ts) publishes bounded reader data to [Java Views](src/main/java/applet/). Keep drafts in the proven owner's local storage. See the [contribution guide](CONTRIBUTING.md) and [agent instructions](AGENTS.md).
