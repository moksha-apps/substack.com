# Substack tasks

Use the [product specification](SPEC.md) for scope. A check covers only the result described. App entries refer to behavior in the source. Host tests use sample data. Device observations apply to the builds checked. A website handoff leaves the action and its confirmation on Substack. See the [device checks](docs/verification.md) for earlier observations and their limits.

## 1. Sign-in and first use

- [x] ✅ On a Samsung phone with WebView, the Dev welcome screen offered "Sign in on substack.com" and "Look around first".
- [x] ✅ An earlier Dev check opened Explore as a guest, returned with Back and reached the email and password choices. An earlier emulator session completed the website email challenge.
- [x] ✅ The welcome screen pairs the horizon illustration with "Your letters, all in one place." The sign-in and guest buttons stay in the scrollable view.
- [x] ✅ The Dev APK at `0505ebb` contained byte-for-byte matches for the generated trust file, applet script and manifest. Its browser Reader script at `res/raw/moksha_reader.js` matched the platform source.
- [x] ✅ The app sends sign-in to Substack, offers Retry on failed loads and keeps Moksha Settings reachable during startup and recovery.
- [x] ✅ After account verification, the app offers a skippable choice of interests on Substack, discovery or phone alerts.
- [ ] Check code, password and email-link sign-in separately on the current build. Close the site, interrupt a challenge and reconnect after expiration.
- [ ] Check first-use suggestions and Skip with a new account.
- [ ] Verify the active GeckoView engine with a compatible companion installed.

## 2. Notes and Home

- [x] ✅ Home filters loaded items by Notes, Posts and hidden items. When the first item changes while the reader is farther down the list, the app offers Show before replacing the list.
- [x] ✅ The For you / Following button opens Substack with instructions to use its feed selector. Cards offer separate routes for a recognized writer, Note and attached article.
- [ ] Confirm the selected feed on return, distinguish chronological Following from recommendations, show suggested writers and mark the end of new items.
- [x] ✅ An earlier emulator check opened a Note and returned from its website options to the same detail.
- [x] ✅ Note replies stay with their parent when the page supplies a matching parent ID or nested comment container. Newest first sorts whole threads by the first reply. The app indents three levels and names the parent on deeper replies when the author is available.
- [x] ✅ Host tests cover both parent signals, deep replies, duplicate links, missing parents, conflicting signals, cycles and closed replies. The app offers private drafts for the original and eligible replies.
- [ ] Check which parent signals appear on live Notes. On Android, switch sort orders, check indentation and parent names and verify the destination and permission before replying manually.
- [x] ✅ Host tests cover visible poll choices, ambiguous or hidden choices and explicit reply restrictions. The app points to Substack for voting.
- [x] ✅ The app offers a preview and PNG export at the displayed resolution for a loaded public photo or attributed Note excerpt. It can share a Note link through Android.
- [ ] Check photo export and video Notes on Android. Verify poll eligibility, voting and results on Substack.
- [ ] Verify likes, restacks, reaction lists and private forwarding. Check follow, mute, block, report and the author's own Note options.
- [ ] Display an AI assessment only when Substack supplies one.

## 3. Explore and search

- [x] ✅ Host tests preserve the order of recognized topic links and reject late results after the query changes.
- [x] ✅ The keyboard and magnifier submit a Top search. The scrolling row also offers Posts, Publications, People and Podcasts. While a page is loaded, the app keeps up to eight recent terms in memory. Each term has a remove button and Clear removes the list.
- [x] ✅ The app filters Top to Notes and searches or sorts loaded Posts. It keeps separate in-memory positions for Top and Notes.
- [x] ✅ Android Layoutlib rendered the updated [Search screen](docs/screenshots/search.png) with a sample history in the Moksha theme.
- [x] ✅ Removing the last term or tapping Clear removes the Recent heading and its controls without resetting the search field. Host tests cover the history limit, duplicates, ordering, removal and clearing.
- [x] ✅ Search offers up to five distinct local matches from recent terms and names or titles on the loaded page. Choosing a suggestion fills the field without sending a query. The reader can edit it and choose where to search before submitting.
- [x] ✅ Host tests confirmed that prefix matches came first and case differences did not create duplicates. They also covered removal, clearing and no matches. Sample post and episode headlines matched. Excerpts, duration lines and Note bodies stayed out of the suggestions.
- [ ] On Android, check suggestions while typing and after changing accounts. Choose a suggestion, edit it and search in People or Posts.
- [ ] On Android, submit with the keyboard and magnifier, scroll to Podcasts, clear the field and remove recent terms. Check the last removal and Clear with a query still in the field. Check Back and focus at large text sizes in each theme.
- [ ] Verify all six result views retain position after filtering, paging, opening a result and returning. Check live topic lists and rankings.

## 4. Subscription inbox

- [x] ✅ An earlier Samsung check opened a story and returned to Inbox with the same row visible.
- [x] ✅ Inbox separates All, Listen, Paid, Saved and History. The On phone button opens the local library. Cards use the available title, summary, date and writer or publication.
- [x] ✅ Host tests cover duplicate links, explicit paid and reading-time labels, and reading dates distinct from publication dates. History groups items by read date and labels missing dates.
- [x] ✅ The app searches loaded items, offers local read and archive controls and asks before marking the loaded list read. Host tests restore saved marks and enforce the 1,000-link limit per set.
- [x] ✅ My subscriptions opens the reader's Reads page. Plan management goes to Substack Settings.
- [ ] Check populated Paid, Saved and subscription lists, newest order, daily History groups, translated labels and missing metadata. Check current plan details. Verify local Undo separately from bulk read and archive on Substack.

## 5. Publications and reading

- [x] ✅ Host tests distinguish hosted publications from custom domains and check archive queries. The app offers the publication home and sharing. Hosted publications also get Archive, Search, About and subscription links in a separate session.
- [ ] Verify archive searches, custom domains, pinned and recent posts, Notes, month archives, audio, writers and recommendations. Check the return to the reader after a separate session.
- [ ] Distinguish following from subscribing. Verify gifts, free subscriptions, paid checkout, plan changes and cancellation on Substack. Confirm paid access before showing it.
- [x] ✅ The reader handles loaded headings, paragraphs, lists, code, recognized images and captions. It links to the site for unsupported embeds and stops at recognized paywalls.
- [x] ✅ The app offers text and spacing controls, progress, section jumps, find, same-page anchors, the original page, link copy and sharing.
- [ ] Check footnotes and return links, missing authors, recommendations, lead images, restricted bodies and narration.
- [x] ✅ External links use a separate browser sheet with a return label for the current section. The app includes the headline and publication host only when it recognizes the source and has a public text copy. Host tests cover missing headlines, long titles and control characters.
- [x] ✅ The WebView code collapses source details for external links and restores them on a reverse drag or a return to the top of the page.
- [ ] Check the source panel in WebView with public and restricted articles. Scroll both ways, try Reader view and return to the same paragraph. Check the fallback when a separate session is unavailable.
- [x] ✅ Host tests allow offline text only with a matching public marker and reject hidden or blocked text. The app offers a text file with the source link and excludes media and comments.
- [ ] Verify real public markers and the Android file picker. Check that paid, ambiguous and shortened articles stay out of exported files.
- [x] ✅ Selectable text offers copy, sharing with a source link and a quote image preview with PNG export.
- [ ] Verify quote export feedback and image sharing. Support quote restacks and check ordinary restacks, likes and reaction lists on the original.
- [x] ✅ The comment preview sorts threads, indents replies up to three levels and shows a parent name at that limit when available. It offers private drafts for eligible posts and identified comments.
- [ ] Verify nested comments, moderation, reply permissions, manual submission and duplicate checks on the full discussion.

## 6. Podcasts

- [x] ✅ Podcasts separates For You, Latest, Saved and History. The app offers show and collection links and sorts loaded episodes by date.
- [x] ✅ On earlier Samsung builds, tapping Play on a website video advanced both clocks. Native pause, resume, seeking and 15-second jumps changed the displayed position. Done returned to the article.
- [x] ✅ Host tests bind speed and caption controls to a previously played source. The app offers active caption cues and a foreground pause timer.
- [x] ✅ Episode cards offer Share and Queue. The phone queue supports opening, moving and removing episodes. Listen and the queue offer Play all. Listen totals recognized durations.
- [x] ✅ Host tests reject ambiguous durations and unsuitable players. The sequence advances on a matching end event and stops on an owner, route or source change or an expired timer.
- [x] ✅ Episode rows show the last reported position on this phone. The app keeps up to 100 positions per verified account and hides a position if the listed duration differs from the player's duration by more than two seconds.
- [x] ✅ Host tests restored saved positions, rejected mismatched sources and dropped the oldest entry at capacity. Only a matching end event marked an episode finished. Replay replaced that mark.
- [x] ✅ Minimize and Expand move the controls between the article and the same mounted website player. The app checks the account and playback key before switching views. It sends no play or seek request during the switch.
- [x] ✅ A host check with simulated callbacks covered both directions, repeated taps, stale replies and placement failures. An adapter test confirmed that polling left playback and position alone.
- [ ] On Android, minimize and expand during playback and while paused. Check the clock, audible output, timer, queue, Done, Back and source changes. Confirm progress after reopening the list and switching accounts.
- [ ] Support transcript following beyond active caption cues.
- [ ] Check episode actions, audio-only playback, manual start, continuous play, speed, timer, captions and stop on Android.
- [ ] Test player placement, background restrictions, screen lock, full-screen rotation, focus loss and headphone removal. Verify silence and pause separately.
- [ ] Add episode downloads, automatic Wi-Fi downloads and cleanup. Keep downloaded audio separate from exported articles, phone saves and temporary images.

## 7. Saved on this phone

- [x] ✅ The phone library stores up to 500 excerpts of 4,000 characters each and 48 categories per verified owner. It stores the save time, link and author when available. Video stays on the site.
- [x] ✅ Save offers a five-second category prompt when enabled. Holding Save opens categories immediately. Browse supports search, date order, category filters and bulk changes. Back leaves selection first.
- [x] ✅ Each item can have one searchable private note of up to 1,000 characters and several categories. The app offers six colors, rename, reorder and deletion.
- [x] ✅ Host tests reject duplicate category names regardless of case, preserve items when a category is deleted and reopen notes, category preferences and the episode queue.
- [x] ✅ The app offers an import category or Uncategorized and an optional launch prompt. It copies up to eight loaded website excerpts per frame and counts new, duplicate, unavailable and over-capacity items separately.
- [x] ✅ Completion and Stop request a local save when there are additions. A host test reopens a partial copy and repeats the import without duplicating links or losing existing notes.
- [ ] On Android, check the launch prompt, stop between batches and resume across pages of a populated Saved list. Verify that the website list stays unchanged.
- [x] ✅ The app offers HTML, CSV and backup export with a choice to omit notes. Restore asks before merging. Host tests cover omitted notes, invalid backups and repeat merges that preserve existing notes.
- [x] ✅ Removal and clearing prompts explain which local data will be erased. Clearing the library leaves website saves and exported files alone. Uninstalling also removes local drafts.
- [ ] Test selection, Undo, sorting, the file picker, interrupted writes and backup restore at capacity. Keep an excerpt and its notes readable when the original disappears.

## 8. Conversations

- [x] ✅ The app asks before opening Chat or Activity because the site may mark items read. On an earlier Samsung build, cancelling either prompt returned to the reader.
- [x] ✅ Chat searches loaded titles and filters All, Direct, Subscriber and Unread. Host tests cover recognized thread links, duplicates and clearing rows when account proof changes.
- [x] ✅ The app keeps a private draft for each recognized thread and verified owner. It checks the account before opening the thread for manual copying and sending.
- [x] ✅ New message and Requests open Substack with instructions for finding the controls.
- [ ] Check a populated inbox, publication and direct chat labels, subscriber destinations and who can start a thread. Verify requests, recipients and delivery on the site.
- [ ] Check attachments, reactions, replies, ownership of older messages and deletion of the sender's own messages. Offer voice recording only when the site and browser support the microphone.
- [ ] Verify chat alerts, subscriber participation, mute and leave controls.

## 9. Activity

- [x] ✅ The app uses explicit unread markers for the badge and groups new and earlier events. It filters All, Replies, Restacks, Likes and Followers.
- [x] ✅ Host tests cover mentions in Replies, grouping likes by target and read status, and counting likes against the page limit before grouping.
- [x] ✅ The app asks before opening an original item and offers a link to Android notification settings.
- [ ] Check populated lists, translated labels, destinations, badge updates and actual alert delivery.

## 10. Writing and publishing

- [x] ✅ Write a Note saves one private working copy per verified account while typing. Review on Substack attempts to fill an empty editor and leaves Post to the writer.
- [x] ✅ Host tests stop the transfer at review and cover occupied editors, a changed owner, expiration and a duplicate receipt.
- [ ] Test save failure and a lost transfer reply on Android. Keep the text and check the site for an existing draft before retrying.
- [x] ✅ Create opens the Substack home page for studio tools, polls, reply audiences and schedules. Publication setup opens site settings.
- [ ] Check Note photos, video, emoji, links, polls, reply permissions, editing, site drafts, scheduling, cancellation and posting. Verify publication setup, recording, podcasts and live video separately.
- [x] ✅ The app lists up to five private article drafts per verified account, newest edit first. Each has a title, subtitle, body of up to 60,000 characters and up to five saved versions. Restore asks before replacing the current text.
- [x] ✅ Search includes the title, subtitle, visible body and email text. Host tests cover older drafts, matching, word counts and reading time without formatting marks or link addresses.
- [x] ✅ Web, Phone and Email previews support current and saved text, three heading levels, bold, italics, quotes, bullets, code and inactive link labels. Only Email shows the saved header and footer.
- [x] ✅ An earlier Samsung check restored two article drafts independently.
- [x] ✅ The article editor waits for the local save before opening Substack. Writers copy the article manually.
- [ ] On Android, filter drafts, compare counts across previews, return to the cursor and restore a version with different email text. Check large text, an interrupted save, account switching and return from article settings.
- [ ] Check coauthors, formatting, media, polls, templates, paywalls and subscription and share buttons in the publication editor.
- [ ] Check description, address, cover, section, tags, comments, audience, delivery, schedule and test email. Confirm recipient count before sending and publication before offering a published link or sharing to Notes.

## 11. People

- [x] ✅ Profile tabs offer Activity, Posts, Reads, Replies and Likes. Readers can filter loaded rows and share a profile. Full profile opens Substack for additional options.
- [x] ✅ The verified owner's profile offers Article drafts beside Posts. The picker checks the account again before reading local drafts. Host tests cover a matching profile with no posts, a different writer, a pending tab and an account change.
- [ ] On Android, open and close the picker from the owner's profile. Check that the shortcut stays off other profiles and that losing account proof hides private text.
- [ ] Check privacy, post search and reading lists on the reader's own profile and another writer's profile. Verify editing, followers, following and messages on Substack.
- [ ] Verify follow, unfollow, mute, block and reversal with populated lists. Keep paid subscription controls distinct from following a writer.

## 12. Settings

- [x] ✅ Local search matches setting names and keywords without loading the site. Host tests cover case and word order. Account, content and privacy terms can lead to Settings on Substack.
- [x] ✅ After account verification the app lists recognized website headings. Host tests cover hidden and duplicate headings and opening a section on request.
- [ ] Check keyboard access, no matches, clearing a query, opening the intended site section and losing account proof while settings are visible.
- [ ] Verify that credentials, devices, account deletion, deletion of all Notes, cookies, payments, publication administration and connected apps stay on Substack. Check that private podcast feed addresses stay hidden.
- [x] ✅ The app shows the size of its in-memory image cache and offers Clear cache when it contains images.
- [ ] Clear the cache during loading on Android. Confirm visible images remain, requests finish and drafts, saves and exported files stay intact.
- [x] ✅ About explains local storage and site actions, displays the version or Development build and links to Terms. Sign out on Substack opens the site with instructions.
- [x] ✅ Check site examines the current page without reloading it. It reports what the reader recognizes on that page and offers the original on Substack.
- [x] ✅ Host tests distinguish readable content, an explicit empty list, loading, an unknown or unrecognized layout, missing account proof, unsupported filters and a different route. The result contains only a status.
- [ ] Check the dialog on Android while offline, during a timeout and after leaving the page. Compare the result with live content and website changes.
- [x] ✅ The Dev APK defines `LicenseNoticesKt` in DEX. Its three Zen Maru Gothic weights, IBM Plex Mono and both Open Font License files match the source files byte for byte.
- [ ] On Android, open both notices offline in Moksha Settings and scroll to the end of each. Verify About, version, Terms and the return to the signed-out reader after website sign-out.

## Interaction and library details

- [x] ✅ The app keeps two separate browser profiles and shows one reader at a time. An earlier emulator check switched between one signed-in slot and one empty slot and restored the first feed.
- [ ] Check two signed-in owners, delayed updates, lost proof and interrupted profile deletion. Verify isolation of drafts, history, reading positions and private lists.
- [x] ✅ The app offers Undo for hiding Home items, changing local Inbox marks and removing phone saves. Removing category membership keeps the saved item. Private notes stay in the phone library unless included in an export.
- [ ] Check relationship Undo on Substack. Verify that dismissing checkout or the publication editor leaves payment and publication unconfirmed and preserves unsent work.
- [ ] Decide whether categories need drag handles in addition to Move up and Move down.

## Preferences

- [x] ✅ Moksha is the default. The app remembers Moksha, Classic Light or Classic Dark, text size, line spacing and screen wake across slots. Category prompts and defaults belong to the verified owner's library.
- [x] ✅ The Moksha theme uses Zen Maru Gothic for interface text and IBM Plex Mono for small labels. Classic Light and Classic Dark use system fonts. Article paragraphs use a serif face in all three themes.
- [x] ✅ A local switch hides grouped like totals and loaded comment and reply counts. It leaves website privacy settings alone.
- [ ] On Android, switch themes and counts, reopen Activity and a discussion, then restart and verify the choices. Check playback speed and captions across episodes.
- [ ] Check publication alerts, replies, mentions, likes, restacks, followers, messages, subscriber chats and quiet hours. Verify email digest and opt-out independently of phone alerts.
- [ ] Check interests, explicit content filters, Home formats, video network policy, read and like visibility, AI training preferences and permitted message senders on Substack.

## Recovery and decisions

- [ ] Distinguish slow, offline, failed and genuinely empty feeds, search results, subscription lists, audio, chat, activity, profiles and saved libraries. Check partial lists, paging and repeated queries.
- [ ] Check inaccessible publications, missing authors, expired sessions and changed pages. Clear stale private rows and keep unsent work available to the original owner.
- [x] ✅ An earlier Samsung check saved and reopened a private reply without submitting it.
- [ ] Handle a missing original comment. Decide when the app can check automatically for an existing reply. Require confirmation before retrying any uncertain submission.

## Remaining verification

- [x] ✅ On a Samsung phone, the signed Dev v0 update at `0505ebb` installed in place and opened the protected activity. One cold start after the update measured 1,311 ms with Android `am start -W`. Android counted 37 janky frames out of 49 in the first 10 seconds. The earlier run at `25edf24` measured 1,278 ms and 31 janky frames out of 41. Both builds were debuggable and network conditions varied. These single runs establish no performance trend and do not verify visible content or playback.
- [x] ✅ Android Layoutlib rendered the [welcome screen](docs/screenshots/welcome.png) and [article](docs/screenshots/reading.png) with sample content in the Moksha theme.
- [ ] Check welcome artwork, the greeting, large text and screen reader navigation in all themes on Android. Compare Moksha's bundled fonts, the Classic system fonts and the article's serif text.
- [ ] Reorder a feed and reopen a long article with missing blocks or a lead image. Compare exact reading offsets and Back to the original Inbox row.
- [ ] Repeat the [reader frame measurements](docs/verification.md#final-reader-follow-up) with comparable content. Report deadline misses separately from time to first text.
