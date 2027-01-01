# Substack for Android

Save an excerpt from a newsletter, add a private note and find it later by searching for your own words. The Moksha applet keeps this library on your phone, separate from your saves on Substack.

<p align="center">
  <a href="docs/screenshots/welcome.png"><img src="docs/screenshots/welcome.png" width="220" alt="Welcome screen with a sunset illustration and choices to sign in or look around first"></a>
  <a href="docs/screenshots/reading.png"><img src="docs/screenshots/reading.png" width="220" alt="The reader shows a sample article about a walk to the bakery, with Save, Comments and Aa controls"></a>
  <a href="docs/screenshots/search.png"><img src="docs/screenshots/search.png" width="220" alt="Search field above a scrolling row of filters and recent searches with individual remove buttons"></a>
</p>

*Android Layoutlib rendered these app screens in the Moksha theme with sample content. Tap an image to see it at full size.*

Choose **Look around first** for Substack's Explore page or **Sign in on substack.com** for your subscriptions. Finish sign-in on the website and close it. If the reader cannot confirm the account, return to Home and try again. The two account slots use separate browser profiles.

## Read and save a story

1. Choose Home for Notes and stories or Inbox for subscription posts. Use Search on Home to explore topics or find posts, publications, people and podcast shows. A query goes to Substack. Remove individual recent terms or clear the list.
2. Open a story. Use the text control for size, spacing and theme. The post menu offers **Contents** and **Find in post**. Back returns to the previous list.
3. Tap **Save** for a local bookmark with the link and up to 4,000 characters. Hold **Save** to choose categories. Use **Keep offline** separately when available.
4. Open **You**, then **Saved and categories**. Add a private note and search for its words later. Hold a row to select several. The Saved tab in Inbox shows the website's list. Read and archive marks made in the applet stay local.

Without a confirmed account, the reader hides notes, categories and private titles. Only copies with public access recorded can open offline without that check. Back up the library through Saved settings before removing the applet. A web page or CSV is for reading. Choose a full backup to restore the list. Exported files and pictures can outlive the applet.

## Like a Note or post

Tap the heart on a feed card, Note, reply or post. When the applet can identify the item's own Like button and state, check the item and choose **Like** or **Remove like**. Other people can see a like. A heart labeled **Like on Substack** opens the original so you can decide there. A warning on the heart means the applet could not confirm the change. Tap it to check the result. Reviewing the warning never sends a second request. If the phone cannot read an earlier Like record, choose **Check on Substack** to inspect the original. The warning stays on this phone.

## Write privately

Choose **Create** on Home. For a Note, type text, use the emoji grid or plan a photo, poll, reply audience and time. **Copy and open** copies the words to the clipboard. Paste them yourself, add any attachments and choices again and review the result on Substack. The applet never presses Post.

For an article, use **Older versions** and **Keep this version** before a rewrite. Each account can keep five local articles with five saved versions apiece. Preview Web, Phone and Email. A divider appears as a rule in preview and as three hyphens in the draft. Use **Copy the text**, open Substack and choose Create, then Article there. Paste, check formatting and pictures, then review audience and delivery. Return to **You** and **Drafts** to resume local work. A library backup does not preserve drafts.

## Conversations and playback

Chat and Activity each ask once per owner before opening because the visit can mark items read. Choose **New message** to search existing conversations. If Chat is slow, names can appear while you search. **Check Chat again** reloads the list and can mark messages read. From a Note or post, **Send as message** opens the same chooser. Select a chat and review a private draft with the link. If a draft already exists, choose whether to add the link. New recipients and delivery still use the website.

In a message, reply or comment, choose **Review**. Check the recipient, original text and your draft. **Copy and open chat** or **Copy and open Substack** puts your words on the clipboard. Paste and send them yourself. If you return, **Check** shows the earlier words and lets you reopen the conversation without copying again. Choose **I checked the conversation** only after looking for your message. Your draft stays on this phone.

Use **You**, **Drafts**, then **Replies** to search messages and replies by text or recipient. **Continue in conversation** checks the original before reopening the editor. If an earlier Note draft lacks an address, its words are still available here. Open the original Note to keep writing. Deleting text leaves an unresolved delivery warning on the original until you review it.

Open **Podcasts** for the podcast inbox. **Find an episode** also leads there. An obsolete podcast landing page restores to Home. Press Play on an eligible public recording. Minimize keeps the episode available across tabs. Stop ends it. Use the full player to scrub, jump 15 seconds, set speed or sleep, and manage Up next. Download eligible episodes for offline listening. Leaving the applet or turning off the screen pauses playback. Press Play again to resume.

When you open an outside link from an article, the original post stays at the bottom on supported browsers. Tap the title or pull up on the grip to see comments. Scrolling gives the page more room. Back or a downward pull closes the discussion first. In **Reading and playback**, turn on **Open outside articles in Reader view** to try your reading size on supported links. If the browser can't extract an article, the original page stays open. A browser without this support still offers a return bar.

The main browser stays muted. If it cannot confirm mute, its page stays closed. For paid recordings and video, **Open on Substack** offers a separate session that can require sign-in. The phone's reading voice and the native public episode player work independently of browser audio.

## What leaves the reader

Substack handles confirmed Like requests, other reactions, follows, subscription changes, messages, account changes and publishing. Closing the website can reload the reader and does not confirm a change. A separate session can require sign-in again. Saving a picture puts it in Pictures on Android 10 and later or opens the file picker on Android 8 and 9. Sharing gives the chosen recipient access to a copy.

## For developers

This applet uses Java Views and a TypeScript page adapter. It requires a Moksha Java SDK with named browser profiles, `Session.setAudioMuted` and `LatestRead` with `submit`, `withdraw` and `close`. The linked article bar needs `ExpandableLinkPanel.isExpanded` and the five-argument `Session.openLink` with the initial Reader size. Use the CLI and local Android artifacts from a matching Moksha checkout. The SDK version is unchanged. Older exports with the same number can lack replaceable reads, browser mute or renderer recovery. Rebuild the local platform and check the installed API before building.

```sh
moksha applet kit api --target java --json
moksha applet prepare .
moksha applet check .
moksha applet build .
```

Use the default Dev APK. Each of the two account slots has its own browser profile. A slot number is a local label and does not identify the signed-in person. Reading preferences apply to both slots.

Where the adapter offers continuation, the initial request covers 24 rows. **Show more** rechecks the account and expands the request in steps of 24 up to 120 rows, subject to the document size limit. Open the website for items it has yet to load. The applet keeps recent searches in the current activity and excludes them from Android saved state.

The [website guide](docs/site.md) separates observed controls from unverified actions. See the [product specification](SPEC.md) for scope, the [task list](TODO.md) for remaining work and the [verification guide](docs/verification.md) for device checks and gaps.

### Source map

[The manifest](moksha.json) identifies the browser context. [The adapter](page.ts) publishes bounded reader data to [Java Views](src/main/java/applet/). Keep drafts in the verified owner's local storage. See the [contribution guide](CONTRIBUTING.md) and [agent instructions](AGENTS.md).
