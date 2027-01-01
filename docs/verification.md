# Android verification

These results apply to the named builds and environments. A website visit establishes only what was visible on the site. Check [site behavior](site.md) for integration details and [open work](../TODO.md) before relying on a result.

## Phone checks on January 1, 2027

A Samsung SM-M307F on Android 11 ran the default Dev APK. In-place upgrades retained the account. The December design supplied the reference because the phone had no native Substack client. The protected reader stayed protected. These observations use the Android accessibility tree and frame counters. They do not certify visual spacing, video or audio quality.

| Revision | Observed on the phone |
| --- | --- |
| `e0bce29` | Home, Inbox and the first article loaded. Back returned to the same five visible Inbox entries. Search reached Posts and Notes. |
| `21128ad` | A cold launch offered sign-in before the existing account returned. |
| `6e5f745` | The initial screen hid sign-in during the account check, then showed signed-in Home. A live article offered Listen and Save. Back restored the five visible Inbox rows. |
| `3e3c604` | Two Home scrolls revealed three native Like actions. Tapping the first showed who could see a like. Cancel restored the original feed and count. No like was sent. |
| `614fb3b` | Share offered Copy link, Quote in a note, Send as message and Save as image. Send as message reached the local picker, then a retry state. Back returned Home. No recipient was selected. The Share snapshot also exposed covered Home controls. |
| `4aa85fc` | The Share sheet exposed nine nodes, with no covered Home, Like or Save controls. Search exposed its scopes and hid the feed. The first Back dismissed the keyboard. The next restored the same Home cards. A live Inbox article offered Listen, Save and Share. Its heart was labeled Like on Substack. Back restored all five visible Inbox rows. |
| `c73f6c6` | After a cold launch, the first Inbox article offered Save, Listen and Share. The Like label still pointed to Substack after a second read. Back restored five Inbox rows in order. Home reopened. |

### Frame timing

Each run began on settled Home. Open Inbox All, open the first story, go Back and return Home. The counts are differences in Android's cumulative `gfxinfo` counters around that journey. The counters were read without resetting them. The diagnostic setting was not recorded. The live content and network changed between runs. A visible row match does not establish a pixel offset.

| Dev revision | First run, janky frames / rendered | Repeat, janky frames / rendered |
| --- | ---: | ---: |
| `e0bce29` | 187 / 613 (30.5%) | No repeat |
| `6e5f745` | 198 / 630 (31.4%) | 207 / 670 (30.9%) |
| `35756a4` | 205 / 612 (33.5%) | 249 / 594 (41.9%) |
| `614fb3b` | 175 / 367 (47.7%) | 208 / 510 (40.8%) |
| `4aa85fc` | 181 / 358 (50.6%) | No repeat |
| `c73f6c6` | 173 / 397 (43.6%) | No repeat |

At `4aa85fc` the median was 16 ms and the 95th percentile was 97 ms. At `c73f6c6` they were 15 ms and 81 ms. Later runs drew fewer frames and a greater share were late. These measurements include browser work and animations. They do not measure time to the first live row or isolate a cause. The samples show no consistent speed improvement. Repeat the same journey after the changes to the page observer.

### Build checks and limits

At `c73f6c6`, default Dev prepare, check, build and Android lint passed with a local SDK export that includes replaceable reads and expandable linked discussions. Strict TypeScript passed against the installed declarations. The existing adapter suite passed 5 of 23 checks on both the original and updated code. The same 18 cases failed. The old fixtures lack the current navigation proof. Seven Java programs passed with assertions enabled. `EpisodeProgressTest` still stopped at line 17 on the known wording mismatch. No test files changed.

The Chat refresh, author-link routing, article header matching and rendering changes after `4aa85fc` need a new phone run. Verify resumed private replies, interrupted copies and two-account isolation with controlled drafts. Neither starting a website visit nor canceling a confirmation proves that a write works. No message, publication, purchase, follow or reaction was submitted during these checks.

## Phone check on December 30, 2026

The Dev build at `cb9f57d` installed in place. Android reported display in 1,450 ms. This measures the activity appearing, not first live text. Home, Inbox, Podcasts and Chat loaded while signed in. Chat asked before the first visit. No crash occurred during that walk.

One marked navigation element appeared outside content on Home, the owner's profile, Inbox, Podcasts and Chat. This confirms the menu shape on those pages. It does not establish that all profile tabs or actions worked. Activity, article, search and playback were not checked on this build. Neither the Rising strip nor its full board has a successful phone result for the new fallback.

## Earlier phone observations

An earlier welcome check reached guest Explore, returned with Back and opened the website sign-in choices. That check predates the final menu rule.

| Build | Observed result | Remaining limit |
| --- | --- | --- |
| `0505ebb` | A Dev upgrade opened the protected activity in 1,311 ms. Android counted 37 janky frames in 49 during the first ten seconds. | The earlier `25edf24` run took 1,278 ms with 31 janky frames in 41. Network and content varied. |
| `5f01981` | Home, Explore, charts, Inbox, an article, comments, a Note thread, profile, search, Podcasts, You, Saved, Drafts, subscriptions and Settings opened. | Website settings stopped at an email check. No proof of settings changes. |
| `fe1a998` | A free episode reached the website without audible playback in 20 seconds. | This predates the current native audio path. |
| `b32e37b` | Back from Podcasts returned Home. Entry had 98 late frames in 173 and Back had 58 in 59. | The header briefly lost its controls. Repeat with comparable content. |
| `6e9c33f` | A free episode started after about 12 seconds. Pause and jumps worked. | Changing tabs stopped it. |
| `a05991d` | A local Note was saved, listed and deleted. One downloaded episode played offline. | These checks did not exercise damaged storage or a second signed-in owner. |
| `209bf11` | Start, scrolling, Inbox, Podcasts and empty Paid loaded. | No populated Paid evidence. |
| `3a46a84` | Public search worked. A free episode sounded within seven seconds and continued through three tab changes. | Podcasts once showed an earlier list with retry. |
| `35aa402` | Three searches, a quote image saved to Pictures, both boards, playback across tabs, Stop and silent return worked. | One slow start did not repeat. The first topic tab failed after a site redirect. |
| `498af85` | A topic's first tab and Bestsellers opened. A public episode sounded within eight seconds, survived two tab changes and stayed paused on return. | Rising failed in the strip and board. The empty queue covered the playing row. Find an episode reached an advertising page. |

Source changes address the Rising, queue and navigation failures on `498af85`. Repeat those exact paths. On that build Android counted 142 late frames in 339 scrolling down, 42 in 412 scrolling up, 93 in 111 entering Inbox and 50 in 104 entering Podcasts. The final build has no equivalent frame sample.

## Host checks and outstanding tests

Source review covered the failed Bestsellers return, the stricter menu rule and hidden topic cards. Host samples covered absent and conflicting menus, both observed profile shapes and returning to a failed list. Layout renders used synthetic data. They cannot establish live account proof, audible output or touch behavior.

The checked-in adapter suite has 5 passes and 18 failures across 23 cases. A prior run with only the mock navigation corrected passed all 23. That result predates the January changes. The Java progress test stops at line 17. Source comparison also shows a stale expectation at line 27. See [the decisions and device checklist](../TODO.md). No test changes are included here.

## Historical checks

The entries below describe older reader versions, including browser playback and editor transfer paths that are no longer active. For current behavior see the [product guide](../SPEC.md).

### Android 17 emulator

* Account 1 completed the website email challenge. The session survived several matching-signature Dev APK upgrades. Account 2 showed the signed-out prompt with no private feed. Returning to account 1 restored the feed. This is one verified account and one empty slot. Two authenticated accounts, forced expiration and delayed updates during a switch remain unverified.
* On the old build, closing the site sometimes left the reader asking for sign-in. On 74cd9ce, opening a Note showed its native detail. Opening the interaction sheet and returning restored the detail. Rechecking the existing document avoids repeated reloads during proof changes. The site still handles replies, likes and restacks.
* Search showed Top and Posts. Posts opened an article with a native header, selectable paragraphs and a link to the original. The appearance menu changed the paper to white, dark gray and warm cream in the three themes. Relaxed spacing was selectable. Back restored Posts. Exact scroll position after a reordered response is unverified.
* On 6389043, Podcasts opened an episode with video. A direct tap in the visible player started playback. The native Pause control stopped the displayed time at 11 seconds. Two consecutive reads matched. Forward moved it to 26 seconds and rewind restored 11 seconds. Done restored the article. The earlier automatic start fell back to the website. That build required a direct gesture. Audio-only playback, focus interruption, fullscreen, ads, automatic advance and playback after screen lock remain unverified.

#### Frame observations

The default Dev build ran on the assigned emulator with no additional profiling or compilation step. Android graphics counters included the embedded renderer. The measured article opened through Posts. One open on 74cd9ce added 43 frames and 15 janky frames. This count does not measure time to first text.

For scrolling, reset the applet graphics counters and swipe up and down 890 pixels each over 520 ms, with one second after each swipe. One run on 74cd9ce had 8 janky frames out of 46 and a 95th percentile of 57 ms. The first run on d537c3a had 10 of 17 and 600 ms. Two warm repeats had 2 of 71 and 5 of 71, each at 44 ms. The worse first result and variable emulator load prevent a speedup claim. Repeat with equal cold and warm samples before drawing a conclusion.

Inbox opened a publication card. Paid, Saved and podcast lists showed empty states. These checks did not cover a populated paid library. On 497fa33 the author's Reads links indicated a separate session.

### Samsung account and draft checks

On 679b855 a local article draft survived an in-place upgrade. On bc4280e cancelling Chat and Activity returned to the reader. On 5643f6d a synthetic private reply showed local saved status and reopened. On 0694ba7 the second article slot restored both fields independently of the first. No submission was necessary.

### Reader and podcast follow-up

With 3cdd7e5 on the Samsung, native Home scrolling down and up by 36% over 560 ms after one excluded warmup pair took 308 frames across three pairs, with 76 janky frames and 11 missed deadlines. The earlier 0694ba7 sample had 72 janky frames and 12 misses in 306. The intermediate bae4c36 sample had 115 and 14 in 307, followed by 76 and 10 in 306. Live feed content varies. Removed the extra card reuse because it showed no consistent improvement and could leave stale dimensions after a redraw. The continuation button on that build restored pending and retry labels when rebuilt.

Menu → Podcasts opened Latest, Saved and History and several shows. The first show had multiple Open episode rows. The first opened a native article. Open video required Restore and open, then showed the official player at 0:00 of 34:28 with Done, 15-second jumps and Paused. Done returned to the article. The initial check did not start playback.

On b56d1e6 the first episode had changed to a 26:34 video. Website Play led to 0:14 on both clocks. A website Pause tap did not produce an observed pause. The clocks reached 0:37. Native Pause showed Resume and both clocks stopped at 0:49. Native +15s moved both to 1:04. Native −15s returned both to 0:49. The position slider appeared after playback began. No acoustic or background claim.

### Media and presentation

On 7e915a9 the first Open video showed only native controls in the Device panel. Done and reopening exposed website Play. Native Pause stopped at 0:16 of 13:27, then +15s and −15s moved to 0:31 and 0:16. Tapping the middle of Episode position showed 6:44. Resume advanced to 7:02 and Pause stopped at 7:14. Done returned to the article. Both clocks matched. The later 4a2e09c fixed a configuration-change cast and fractional end seek found in review. Recheck those separately.

Compared 1080 × 2257 Samsung renders of fictional content with the same Java view components. The baseline clipped a second item. After 929dbc1 the reader put the title before access information, showed an author action and returned to the same Posts search results. On c394996 the separate search window accepted “weekly roundup” and opened Posts directly. The top result opened a reader and Back restored the term, category and visible matches. A short synthetic story hid progress. The updated feed fit four examples. A dark sample at 145% text on 99e1d5b exposed tight spacing between the timestamp and discussion cue. These examples do not verify every live photo, theme, system font scale or screen reader.

### Reader follow-up

bd0df95 separated the timestamp and discussion marks and scaled paragraph spacing. An independent visual review passed both enlarged dark views. ab6b8a5 rendered the light feed and story at normal size. The missing source on the last fictional item is intentional. The adapter requires an unambiguous profile for bylines. The temporary layout export was removed in 906a5ae.

On 906a5ae the phone loaded Home, Inbox and the selected story. The Back button returned to Inbox with the same article still visible. Listen, Saved and History appeared again. This checks a visible row, not a pixel offset. No messages, subscriptions or posts were sent.

On bd0df95 six 36% feed gestures at 560 ms after a warmup pair produced 76 janky frames and five missed deadlines in 210. On 906a5ae they produced 48 and eight in 210. The live lists change. The earlier 3cdd7e5 sample had 308 frames with the same requested duration. Do not infer that the redesign reduced scrolling cost.

### Final reader follow-up

a47f073 restored the Note action from Inbox, made player placement failure a native retry, and limited downloads to one per active source and size. 728162d checks Note saves before transfer and lets the writer copy local text during a pending transfer. ec31054 covers malformed and failed lookups, keeps the compose request through discussion recovery and delivers the first eligible article figure as a lead image. An eligible source needs to be a public CDN image in the visible article body before the paywall boundary. The image opens the original on the site when tapped.

On ec31054 the Inbox Note action opened the private editor. Close returned to Home. No text was edited, transferred or posted. A lead image in a real article, a pending receipt and a storage failure were not independently reproduced.

Reader ec31054 used the same Samsung Home journey after closing the private Note editor. The six gestures after warmup produced 55 janky frames out of 210 (26.2%, +7 frames or +14.6% from 906a5ae) and six deadline misses (2.9%, −2 or −25%). Two slow UI frames, no slow uploads. Jank by gesture was 5, 5, 2, 6, 4, 33. One miss per gesture. Decoding scaled images and sharing active requests are resource bounds. The samples do not establish a scrolling win. The last upward movement on each of these two runs caused the largest jank count.
