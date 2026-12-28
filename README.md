# Substack for Android

Save an excerpt from a newsletter, add a private note and find it later by searching for your own words. The Moksha applet keeps this library on your phone, separate from your saves on Substack.

<p align="center">
  <a href="docs/screenshots/welcome.png"><img src="docs/screenshots/welcome.png" width="220" alt="Welcome screen with a sunset illustration and choices to sign in or look around first"></a>
  <a href="docs/screenshots/reading.png"><img src="docs/screenshots/reading.png" width="220" alt="The reader shows a sample article about a walk to the bakery, with Save, Comments and Aa controls"></a>
  <a href="docs/screenshots/search.png"><img src="docs/screenshots/search.png" width="220" alt="Search field above a scrolling row of filters and recent searches with individual remove buttons"></a>
</p>

*Android Layoutlib rendered these app screens in the Moksha theme with sample content. Tap an image to see it at full size.*

Choose **Look around first** to open Explore as a guest. To read your subscriptions, choose **Sign in on substack.com**. Close the website to return to the reader.

## Read and save a story

1. Open **Inbox** for subscriptions or **Home** for Notes and stories. To find a writer, open **Search** on Home, enter a name and tap **People** in the scrolling row.
2. Open a story. Tap **Aa** to adjust text size and line spacing or switch between Moksha, Classic Light and Classic Dark. For a long article, open the menu and choose **Jump to section** or **Find in article**.
3. Tap **Save** to keep up to 4,000 characters and the original link. Hold **Save** to choose categories right away.
4. Open **Saved on this phone** in the menu. Choose the excerpt, then **Edit** and **Private note**. Enter a phrase like "weekend walks" and tap **Save**. Later, search the phone library for that phrase to find the story.

Under **Recent** in Search, tap the × beside a term to remove it or **Clear** to remove all recent searches.

## Write privately

On Home, open **Create** and choose **Article drafts**. You can search up to five drafts per account. Tap **Keep version** before a rewrite. Open **Versions** to preview or restore one of the last five saved versions. **Preview** shows Web, Email and Phone layouts. The email header and footer appear only in Email.

Article drafts stay on this phone. To continue on Substack, use **Select text** and copy the article body. Tap **Next**, then **Open Substack**. Paste the text into your publication editor and review formatting, audience and delivery before publishing. Uninstalling the app removes local drafts and the phone library.

For a short post, choose **Write a Note** in the Create menu. The app keeps one working copy per account. **Review on Substack** copies the text into an empty website editor. You decide whether to press **Post**. If the transfer is uncertain, check Drafts on Substack before trying again.

## Comments and audio

Open **Comments** for a preview. Draft a reply privately and reopen the same comment to return to it. Use the full thread on Substack to send the reply.

Tap the website player to start an episode. When the site reports that you can seek, the app offers a position slider, pause and 15-second jumps while it's open.

When you leave the app after opening media or a website, or when headphones disconnect, the reader asks the browser to mute and tries to pause visible media. An embedded player may keep playing while muted. Choose **Restore browser sound** in the menu to unmute.

## What opens on Substack

Use **Open Substack** in the menu for the full article, unsupported embeds, more results, reactions, messages, settings and publishing. You also manage follows and subscriptions on the website. Links marked **separate session** open outside your main browser profile and may require another sign-in.

## For developers

This applet uses Java Views and a TypeScript page adapter. It requires a Moksha Java SDK with named browser profiles and Session.setAudioMuted. Use the CLI and local Android artifacts from Moksha `9b560305300e90a76c2c223e0f62852c1a3db2ba` or a compatible checkout. Older exports under the same version can lack browser mute and renderer recovery. Rebuild the local platform and check the installed API before building.

```sh
moksha applet kit api --target java --json
moksha applet prepare .
moksha applet check .
moksha applet build .
```

Use the default Dev APK. Each of the two account slots has its own browser profile. A slot number is a local label and does not identify the signed-in person. Reading preferences apply to both slots.

Lists show up to 24 items at first. **Show more** checks the account again and requests another 24 items from the same document, up to 120 items or the document size limit. Open the website for items it has yet to load. The applet keeps recent searches in the current activity and excludes them from Android saved state.

The [website guide](docs/site.md) separates observed controls from unverified actions. See the [product specification](SPEC.md) for scope, the [task list](TODO.md) for remaining work and the [verification guide](docs/verification.md) for device checks and gaps.

### Source map

[The manifest](moksha.json) identifies the browser context. [The adapter](page.ts) publishes bounded reader data to [Java Views](src/main/java/applet/). Keep drafts in the verified owner's local storage. See the [contribution guide](CONTRIBUTING.md) and [agent instructions](AGENTS.md).
