# Android verification log

Problem ID: substack-android

Problem: Build a Substack Android client on Moksha

Spirit animal: 🐦 Bird

This log distinguishes observations in T3 from results on the assigned Android emulator. No physical phone was used.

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
