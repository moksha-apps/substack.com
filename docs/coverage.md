# Android coverage

Problem ID: applet-integration
Problem: Integrate and verify the three Android applets
Spirit animal: 🦦 Otter

See [site observations](site.md), [plan](plan.md) and [earlier device evidence](verification.md). Site means the action depends on the visible website and does not count as native coverage.

| Journey | Implementation | Samsung evidence and remaining acceptance |
| --- | --- | --- |
| Login and account proof | Site login, Java named profile and verified scope | Native For you appeared after closing the original build's sheet. Recheck after upgrade and loss of proof. |
| Home, inbox, saved, search and discovery | Native reader lists and filters, site continuation | Check realistic results, empty versus incomplete data and Back position. |
| Author, publication and subscriptions | Native supported profiles and tabs, website for external domains and management | Verify profile identity, paid boundaries and publication exits without changing subscriptions. |
| Long articles | Native blocks, typography, theme, progress, section selector and position restoration | Verify long headings, realistic offsets, recreation and missing blocks. Preserve the website exit for unsupported media and layouts. |
| Notes and replies | Native local composition and recovery, site handoff for publication | Verify a private synthetic draft only where no existing draft is at risk. Confirm cancellation and no automatic sends. |
| Comments, reactions and social actions | Visible discussion and private reply drafts. Site for submission, restack, save, react and follow | Verify changed targets and unknown outcomes without submitting. No native mutation parity claim. |
| Chat, activity, settings | Prompt before opening Chat or Activity. Partial native indexes, native linked posts and Notes after confirmation, website for conversations and missing rows | Opening an unread item may mark it read. Keep real messages, alerts and account changes untouched. |
| Writing and publishing | Five native private article slots per verified owner, with title, 60,000-character body, debounced saves and manual handoff. Website handles publishing. | Verify reopening a synthetic draft when empty. Server revision reconciliation and attachment recovery remain open. Never publish or replace an existing draft. |
| Podcast and video | Native foreground strip around website media, pause on stop and disconnect | Verify actual playback, seek, exit and interruption separately for inline media and visible site media. Background and lock-screen support unproven. |

## Samsung on c9714db

After the in-place upgrade, the reader returned to For you and then opened Inbox. Saved, History, Subscriptions and an article entry were visible. No account change or new sign-in was needed. These observations supersede the earlier emulator-only scope for these journeys.

On the same build a public astronomy search reached Top and Posts. A result opened with Back, Comments, Aa and Menu. Jump to section showed Beginning and End of available text. The latter reached Continue on Substack. The loaded portion contained no named headings. Verify title selection with a different post and repeat Back after a feed reorder.

## Samsung on 5a82884

The signed-in landing page opened the local article editor through Menu. Title, body, private copy notice, Select text, Open Substack and Close appeared. Verify that a private synthetic body survives reopening before relying on recovery. The next revision recognizes a heading wrapped in a single container and waits for a profile tab without reloading it. Check these against live content.

## Samsung on 679b855

The synthetic text entered locally on 5a82884 was present after the upgrade and reopening Menu → Local article draft. Closed the editor without opening the publishing site. Existing website drafts were untouched.

## Reader follow-up

Podcast lists now follow validated show and collection links. Native Resume is restricted to an already played local element on the same article and media source. Website controls handle first play. Test a changed source, Pause and a denied resume. The activity keeps its browser on keyboard, font scale and density changes. Check text sizing, active dialogs, playback and reading position on a device.

## Samsung on 1c15473

Search → Posts → Read article returned a native article with Back, Comments, Aa and Menu after the in-place upgrade. This checks routing. Section jumps, actual footnote targets, long reading position and interrupted media still need separate checks. Browser mute is independent of pause. A top document with no observed media cannot confirm silence. Check Menu → Restore browser sound after an interruption.

On 515818c Show more reads another 24 loaded rows up to the size or 120-row limit. Verify Back with a long loaded list and different search filters. It does not request additional content from a server. On e52093b the local article editor reports disk save results and warns about truncated input. Reopen an existing synthetic draft without changing or publishing it. Check that rotating with comments open retains the discussion and resizes its list.

Revision a9f70ef clears exposure to earlier site media after a proven main document replacement. Outside links can outlive that document, so they keep interruption protection. Muted player entry offers a direct sound confirmation. Article positions now start independently when following another article link. Check A → B → A as well as returning to a reordered list. The Android transfer exclusion applies on supported newer phones and remains unverified on Android 11.

## Samsung on 9e38775 and 95155a8

On 9e38775 the existing private article opened. Switching to the Music app and returning landed on For you, losing the open editor. c8bc522 records the interrupted editor type before the window loses proof. It requires the same owner to reopen it. 95155a8 also adds a subtitle and local preview. After upgrading in place, Menu → Local article draft → Preview on device showed Private preview. Back to editing returned to the editor. After the same switch to Music and back the editor was visible in two consecutive inspections. This verifies the dialog flow only. No content was changed, sent or transferred. No live publishing, purchase or recipient action was tested. Process recreation, a disk failure and an interrupted Note transfer need separate evidence.

## Samsung on 35f43a1

The existing local article reopened after an in-place upgrade. Switching to Music and back restored the editor with Private copy on this device, Preview on device and Close. No content was changed or sent.

The app queues reopening behind the previous save and checks the owner again. It records the editor kind before losing proof and retries restoration after checking an outstanding comments receipt. Article and Note limits share a warning. Outside link exposure clears only after a confirmed manual sound restore with no pending link. Still exercise a pending receipt, an unusually long paste, a failed save and a closed outside link on the phone. Avoid making a real post to exercise recovery.

## Samsung on 384d8de

The interrupted local editor returned after the upgrade and closed without editing. Search for astronomy, Posts and the first Read article opened the native reader with Comments, Aa and Menu. Jump to section offered Beginning and End of available text. Choosing End brought the continuation button into view. The article contained no intermediate headings. Find in article accepted a common word and closed. This confirms the entry path only. Verify a distinctive phrase, missing text, duplicate headings, an inserted block and rotation on a longer article. No comment, reaction or publication sent.

## Samsung on 04864e1

Search for weekly roundup, select Posts, then the first readable result. The section picker contained seven entries between Beginning and End. One immediate inspection did not confirm the jump. Repeating the second intermediate selection and checking after the window settled found that heading in the native article. Find accepted a common word. Next match returned to the same reader. The check did not measure pixel offsets or verify the highlight color.

Match restoration compares the paragraph type, text and occurrence on a live refresh. The phrase stays in memory during a redraw of the same page. Losing proof clears it. The editor recovery path now keeps the epoch on same-document pagination and records the interrupted editor on a failed read. The website offers explicit sound restoration on entry when muted. Rotation, account loss during a save, oversized text and muted site entry still need physical evidence.

## Samsung on f745551 and b592777

The reader and its dialogs request secure windows. Search disables saved view state, autofill and personalized keyboard learning. Verify screenshot behavior separately on a supported device. On f745551 the reader showed confirmation before entering Chat and Activity. Cancel returned to navigation each time. No conversation or notification was opened. Extracting thread and activity links remains unverified.

Settings initially showed Still waiting. On b592777 it offered Open Substack to review your settings instead. The website sheet opened, but the native directory did not receive recognized headings. The adapter reads a limited set of visible labels after owner verification and can scroll to a matched section. Neither the section jump nor a settings change was verified. Never infer a setting from an absent label.

## Consent checks on bc4280e

On the Samsung both Chat and Activity showed Cancel. Cancelling each returned to the signed-in feed. These routes are excluded from history and saved navigation. Automatic recovery chooses Home instead of loading either section again. Do not mark items read to test recovery. Confirmed Activity posts and Notes now target the native reader. Actual notification links and conversation contents remain unchecked.

## Samsung on fdcb5a6

A live article opened Comments. The first observation showed No visible comments yet. The list then populated and offered Draft reply on multiple rows. The first opened a private editor with Select text, Close and Review on site. Close returned to the discussion, then to the article. No reply text was entered, copied, sent or transferred.

Drafts use the verified owner, post and comment. Edits are limited to 5,000 characters and saved locally after 450 ms or when closing. The website review step checks the selected comment and current proof again. It never pre-fills the website. Verify save failure, interrupted writes, reopen, long comments and recipient changes separately. The temporary empty state can appear while comments are loading.

## Samsung on 5643f6d

A loaded discussion offered multiple private reply editors. The first empty field accepted synthetic text and displayed the local saved status. Closing and reopening restored it. Switching to another Dev app and returning restored the article. Reopening Comments and the same editor restored the same text again. No clipboard action, website transfer, or send. The synthetic sample is retained on the phone. The return hint and changed-comment warning were not independently observed.

One warmup down/up pair and three measured pairs on the native reader produced 14 missed deadlines in 306 frames, then 12 in 306 after switching apps and returning to the article. An earlier build missed 9 in 306 on a possibly different feed article. Verify on the same content before comparing revisions.

## Samsung on 0694ba7

The local article chooser identified the existing first draft as Untitled and four empty slots. The first opened in article editor 1 and closed without edits. A synthetic title and body in the empty second editor showed Local copy and both appeared in Private preview. Back to editing and Close returned to the feed. The chooser preserved slot 1, named slot 2 and showed three remaining empty slots.

Opening the named second slot restored both fields. Nothing was copied to the clipboard, transferred or sent. The private synthetic sample remains on the phone.

The first editor retains its original keys. Four additional slots have separate title, subtitle, body and cursor keys in the same verified owner’s store. The interruption hint records the selected index. The native editor does not publish. Verify storage failures, long content, process death and automatic reopening separately.

Show more now changes only the bounded reading subscription while the original page is proven. The native reader keeps the current anchor and discards callbacks for older requests. The app now checks decoded chat and activity paths case-insensitively with repeated slashes collapsed before offering the read warning. Test cancellation without opening real conversations.

## Reader and podcast follow-up

With 3cdd7e5 on the Samsung, native Home scrolling down and up by 36% over 560 ms after one excluded warmup pair took 308 frames across three pairs, with 76 janky frames and 11 missed deadlines. The earlier 0694ba7 sample had 72 janky frames and 12 misses in 306. The intermediate bae4c36 sample had 115 and 14 in 307, followed by 76 and 10 in 306. Live feed content varies. Removed the extra card reuse because it showed no consistent improvement and could leave stale dimensions after a redraw. The continuation button now restores pending and retry labels when rebuilt.

Menu → Podcasts opened Latest, Saved and History and several shows. The first show had multiple Open episode rows. The first opened a native article. Open video required Restore and open, then showed the official player at 0:00 of 34:28 with Done, 15-second jumps and Paused. Done returned to the article. The initial check did not start playback.

On b56d1e6 the first episode had changed to a 26:34 video. Website Play led to 0:14 on both clocks. A website Pause tap did not produce an observed pause. The clocks reached 0:37. Native Pause showed Resume and both clocks stopped at 0:49. Native +15s moved both to 1:04. Native −15s returned both to 0:49. The position slider appeared after playback began. No acoustic or background claim.

## Media and presentation

On 7e915a9 the first Open video showed only native controls in the Device panel. Done and reopening exposed website Play. Native Pause stopped at 0:16 of 13:27, then +15s and −15s moved to 0:31 and 0:16. Tapping the middle of Episode position showed 6:44. Resume advanced to 7:02 and Pause stopped at 7:14. Done returned to the article. Both clocks matched. The later 4a2e09c fixed a configuration-change cast and fractional end seek found in review. Recheck those separately.

Compared 1080 × 2257 Samsung renders of fictional content with the same Java view components. The baseline clipped a second item. After 929dbc1 the reader put the title before access information, showed an author action and returned to the same Posts search results. On c394996 the separate search window accepted “weekly roundup” and opened Posts directly. The top result opened a reader and Back restored the term, category and visible matches. A short synthetic story hid progress. The updated feed fit four examples. A dark sample at 145% text on 99e1d5b exposed tight spacing between the timestamp and discussion cue. These examples do not verify every live photo, theme, system font scale or screen reader.

## Reader follow-up

bd0df95 separated the timestamp and discussion marks and scaled paragraph spacing. An independent visual review passed both enlarged dark views. ab6b8a5 rendered the light feed and story at normal size. The missing source on the last fictional item is intentional. The adapter requires an unambiguous profile for bylines. The temporary layout export was removed in 906a5ae.

On 906a5ae the phone loaded Home, Inbox and the selected story. The Back button returned to Inbox with the same article still visible. Listen, Saved and History appeared again. This checks a visible row, not a pixel offset. No messages, subscriptions or posts were sent.

On bd0df95 six 36% feed gestures at 560 ms after a warmup pair produced 76 janky frames and five missed deadlines in 210. On 906a5ae they produced 48 and eight in 210. The live lists change. The earlier 3cdd7e5 sample had 308 frames with the same requested duration. Do not infer that the redesign reduced scrolling cost.

Native reading covers the loaded body, section links, find, type settings, reading position and comment previews. Chat and activity need deliberate website visits because reading can change status. Posting, reactions, restacks, follows, subscriptions, settings changes, full discussions, external publications, additional rows and embedded playback still depend on the site. A reply may be stranded when its original comment is unavailable. Check disk failure and recovery before relying on a local copy.

## Final reader follow-up

a47f073 restored the Note action from Inbox, made player placement failure a native retry, and limited downloads to one per active source and size. 728162d checks Note saves before transfer and lets the writer copy local text during a pending transfer. ec31054 covers malformed and failed lookups, keeps the compose request through discussion recovery and delivers the first eligible article figure as a lead image. An eligible source needs to be a public CDN image in the visible article body before the paywall boundary. The image opens the original on the site when tapped.

On ec31054 the Inbox Note action opened the private editor. Close returned to Home. No text was edited, transferred or posted. A lead image in a real article, a pending receipt and a storage failure were not independently reproduced.

Reader ec31054 used the same Samsung Home journey after closing the private Note editor. The six gestures after warmup produced 55 janky frames out of 210 (26.2%, +7 frames or +14.6% from 906a5ae) and six deadline misses (2.9%, −2 or −25%). Two slow UI frames, no slow uploads. Jank by gesture was 5, 5, 2, 6, 4, 33. One miss per gesture. Decoding scaled images and sharing active requests are resource bounds. The samples do not establish a scrolling win. The last upward movement on each of these two runs caused the largest jank count.
