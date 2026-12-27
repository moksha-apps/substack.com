# Android verification log

Problem ID: substack-android

Problem: Build a Substack Android client on Moksha

Spirit animal: 🐦 Bird

This log covers the earlier T3 browser and emulator checks. See [Android coverage](coverage.md) for subsequent Samsung phone verification.

## Initial checks on the earlier emulator

The signed-in results below supersede these early observations.

| Journey | Evidence | Remaining check |
| --- | --- | --- |
| Build and upgrade | Both generated starters built. Java Dev installed over the original prototype with the same package ID. | The replacement Android 17 emulator installed and launched Java revision 8cead4b. Repeat the signed-in journey once Android responds. |
| Sign in | Account 1 opened the official site. The password form accepted input and responded with an email link prompt. Returning showed the reader. | Complete sign-in and confirm private rows appear only after proof. |
| Switch profiles | The Android menu exposed Switch to account 2. The tap was dispatched. Device snapshots timed out. | Verify both directions, relaunch, expired proof and late article and image delivery. |
| Home and search | Browser showed distinct post and Note keys. | Check Android row selection, loading, empty, recovery and scroll position. |
| Long reads | One free article matched on its publication host and both main-site reader routes. | Check Java spans, embeds, lists, links, partial access, long articles and orientation. |
| Library and media | Browser exposed the podcast card route, saved and activity empty states. | Check Android audio focus, interruption, fullscreen, resume, seeking and queue. |
| Writing and social | Browser exposed composers and menus. No public content was sent. | Verify drafts, reactions, replies, messaging and publishing roles. |
| Appearance | Java implements three palettes and adjustable text. | Review all three on Android with large fonts, screen reader and keyboard. |
| Performance | No frame or live-content timings recorded. | Measure a reproducible feed to article to Back journey. |

The applet uses website handoffs for account settings, messages, publishing, interactions, unsupported media and access checks. A website handoff does not establish native coverage or successful completion.

## Clean emulator follow-up

The replacement AVD used two virtual cores and 2 GiB of RAM. T3 listed four distinct booted Android emulators at once. The assigned device installed the Java Dev APK and displayed the native Substack header, navigation and website retry prompt. Android recorded a Pixel Launcher timeout before the app process started. A System UI timeout dialog later blocked interaction. The T3 snapshot helper timed out again after a retry. No shared ADB restart was attempted.

The current reader reassembles ordered records from one revision. TypeScript, applet checks and the Dev build passed. An authenticated article spanning multiple records still needs a device check. The earlier password prompt and switch attempt occurred on the previous AVD.

## Signed-in Android follow-up

The assigned Android 17 emulator responded to input. The activity, window, input, phone, connectivity and Wi-Fi services responded. Android had a default network and reached Substack. The thread reused its assigned emulator. Shared ADB stayed up.

* Account 1 completed the website email challenge. The session survived several matching-signature Dev APK upgrades. Account 2 showed the signed-out prompt with no private feed. Returning to account 1 restored the feed. This is one verified account and one empty slot. Two authenticated accounts, forced expiration and delayed updates during a switch remain unverified.
* On the old build, closing the site sometimes left the reader asking for sign-in. On 74cd9ce, opening a Note showed its native detail. Opening the interaction sheet and returning restored the detail. Rechecking the existing document avoids repeated reloads during proof changes. The site still handles replies, likes and restacks.
* Search showed Top and Posts. Posts opened an article with a native header, selectable paragraphs and a link to the original. The appearance menu changed the paper to white, dark gray and warm cream in the three themes. Relaxed spacing was selectable. Back restored Posts. Exact scroll position after a reordered response is unverified.
* On 6389043, Podcasts opened an episode with video. A direct tap in the visible player started playback. The native Pause control stopped the displayed time at 11 seconds. Two consecutive reads matched. Forward moved it to 26 seconds and rewind restored 11 seconds. Done restored the article. The earlier automatic start fell back to the website. The current flow requires a direct gesture. Audio-only playback, focus interruption, fullscreen, ads, automatic advance and playback after screen lock remain unverified.

### Frame observations

The default Dev build ran on the assigned emulator with no additional profiling or compilation step. Android graphics counters included the embedded renderer. The measured article opened through Posts. One open on 74cd9ce added 43 frames and 15 janky frames. This count does not measure time to first text.

For scrolling, reset the applet graphics counters and swipe up and down 890 pixels each over 520 ms, with one second after each swipe. One run on 74cd9ce had 8 janky frames out of 46 and a 95th percentile of 57 ms. The first run on d537c3a had 10 of 17 and 600 ms. Two warm repeats had 2 of 71 and 5 of 71, each at 44 ms. The worse first result and variable emulator load prevent a speedup claim. Repeat with equal cold and warm samples before drawing a conclusion.


## Follow-up through ce8d121

The assigned emulator ran Android 17. Boot, foreground activity, window, input, telephony, connectivity and Wi-Fi checks succeeded. The default network reached Substack. TypeScript strict checking, prepare, check and the default Java Dev build passed. The installed and incoming signer digests matched before each upgrade.

* Inbox opened an article from a publication card. Paid, Saved, podcast Latest and podcast Saved displayed their respective empty states. A populated paid library was unavailable.
* In the foreground video player two forward taps moved 1 minute 9 seconds to 1 minute 39 seconds. Two backward taps restored the original position. Pause and seek controls stayed above system navigation. After Home, Android reported no active playback for the applet. Returning restored the article. Audio-only controls, calls, Bluetooth, fullscreen, lock screen and automatic advance remain open.
* Chat exposed All, Direct, Subscriber Chats and Unread on the website. The new message recipient dialog opened and closed without sending. Activity exposed All, Replies and Restacks. These are website journeys. Delivery, live events and unread synchronization remain unverified.
* The native Note editor stores one local draft up to 3,000 UTF-16 units per verified scope. The empty account slot had no editor or draft. Returning to the first account restored the working copy. Single-line and multiline review opened the populated website composer. The multiline sample retained a blank paragraph and a dash. Cancel and Save left two test drafts on the website. The local Review button stayed disabled until editing. No Note was published.
* The reader opened 27 visible article comments and replies. View all or reply opened the website. Closing it restored the article. The same discussion displayed 27 entries after the cancellation and recovery changes. No reply was submitted.
* People, Publications and Podcasts each showed native results for the same query. People opened a profile with Activity, Posts, Replies and Likes. Posts opened an article. Back returned to Posts, then to the People results. Replies and Likes were explored in the browser. Their native contents still need comparison.
* Browser Save changed to Unsave. The reverse action restored Save. This check only covers the website. Reactions, restacks, follow changes, publication subscriptions, editor attachments, scheduled publishing and account settings changes remain unverified.

Opus confirmed the earlier paragraph, repeated review and repeat transfer fixes through 6206eaa. The follow-up preserves hard breaks within a paragraph, checks for a receipt before reviewing a cancellation, serializes two pending recoveries and distinguishes an empty discussion. No forced pre-grant cancellation, simultaneous pending receipts or process death during review was reproduced. Proof loss in a second signed-in account remains untested.

## Profile and article follow-up

On 497fa33, an author's Reads tab showed publication links marked as separate sessions. Replies and Likes each showed discussion links. Exact result order and completeness were not compared. Repeating the agreed account check showed a sign-in prompt without private rows in slot 2. Returning to slot 1 restored the feed and the local four-line Note with its empty line. Review stayed disabled. The developer chose this check because only one account was available.

On 7b719d8, Menu and Jump to section opened the picker. End of available text reached Continue on Substack. Beginning restored the article header. A jump to a named heading still needs a sample with section headings. Share link opened the Android chooser. Back restored the article. No destination was selected. The default Dev build, strict adapter check, applet prepare and check passed before the matching-signature upgrade.
