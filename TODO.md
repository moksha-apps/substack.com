# Substack delivery and open work

The [product guide](SPEC.md) describes the current applet. This checklist compares it with the 398 screens and 120 flows in the December design. For example, the reader can play a public recording, but the full playback journey also includes video and paid audio. Screen 06/18 is done while flow 6.3 is partial.

| Scope | Done | Partial | Handoff | Blocked | Total |
| --- | ---: | ---: | ---: | ---: | ---: |
| Screens | 169 | 126 | 12 | 91 | 398 |
| Flows | 42 | 48 | 3 | 27 | 120 |

Each entry counts once. Done means the design's main behavior exists in source. Wording, layout and extra controls can differ. Partial identifies a missing part. Handoff means the reader reaches the website for the action. Blocked means the applet cannot provide the designed state, even where the website offers an alternative. These are implementation estimates. They do not certify every layout, website response or device journey. See [device evidence](docs/verification.md) before closing a check.

## Due in priority order

See the [ranked journeys and repair order](docs/interaction-priorities.md).

### 1. Protect the current reader

- [ ] Confirm a single qualifying navigation landmark on article, search and Activity pages. Home, own profile, Inbox, Podcasts and Chat have one in the final phone check. Verify the own Posts tab separately. In [the adapter](page.ts), check both profile shapes, missing or nested menus, conflicting profiles and changes to role alone. Pass when one owner can return to their page and ambiguity hides private rows, controls and drafts.
- [ ] Exercise two signed-in slots, expiry, delayed responses, redirects, a canceled switch and interrupted removal in Accounts, MainActivity and Erasure. Verify that a late result never exposes the other owner's history, editor, images, queue or positions. Reopen old copies with and without proof. Only confirmed public copies should open without it.
- [ ] Check interrupted saves, full storage, damaged lists, legacy copies and recovery in Prefs, Drafts, Shelf, Copies and Downloads. Restart after each failure. The last confirmed copy must survive, unread material must remain recoverable and a failed removal must say what remains. Verify optional local erasure separately from website sign-out and externally saved files.

### 2. Resolve visible errors and missing evidence

- [x] On the phone, open Share and Search from Home. Confirm that covered actions leave the accessibility tree and Back restores the same cards. See the [January phone results](docs/verification.md).
- [ ] Open a second sheet over a picker. Check that only the top panel and any emergency Stop control are reachable by keyboard and screen reader. Back must restore the previous panel or page and its focus after dismissal.
- [ ] Repeat the same Inbox, article, Back and Home frame comparison on the final Dev build. Check first live content separately. Earlier frame ratios varied and some were worse.
- [ ] Open an outside link from a verified article. Exercise tuck and restore, an upward drag and a title tap for comments, Back, Save and the return to the full discussion. Try the Reader view preference on supported and unsupported outside pages. Check a revoked account, large text and a browser offering only the default bar.
- [ ] From a post follow a supported Inbox link, filtered search and publication archive. Check Back and the original paragraph. Try two links quickly and Back while the first publication is still looking up a story. No late lookup should open over the new destination. Check unsupported actions still reach the intended page.

- [ ] On a phone, scroll Explore until the Rising strip loads after Bestsellers. Open the full board, change topic and return after a failed list and after retry. Compare both lists with the selected topic. Topics and Ranking now request `trending` for the `/rising` page. The earlier strip failed and the final walk did not cover it.
- [ ] On a live topic, check that a class or inline style change on a card or tab updates visibility without an unrelated change or duplicate key. Hide and reveal a Note body, attached post, timestamp or poll option without hiding its card. Repeat with one Chat or Activity row. Check an article clock and color animation separately. Compare full reads with changes to a heart's active marker, a navigation role and the profile link. A real change must still update the reader.
- [x] On Home, open the native Like review and cancel. Confirm the original feed and count remain.
- [ ] Check eligible and ambiguous Like controls separately, including a repeated article toolbar. Confirm that only a supported tap brings up the native review. With permission for the affected account and action, compare Like and Remove like with a fresh website read. Check a duplicate tap, replaced item, lost answer, restart, review and a delayed account switch. Review the same post under its Inbox and Home addresses. A count change alone must leave the action unconfirmed. With synthetic local records, check a damaged attempt with one clear target and an unreadable file. Neither may resend a Like. Opening the original requires an explicit choice and must leave the damaged data intact.
- [ ] Verify a textless outer Note with a nested Note on a phone. The adapter checks ownership of words, artwork, polls, bylines and links. Check the embedded Save still targets the post and a disputed publication URL never opens an unrelated article.
- [ ] Check the article preview with more than 1,200 style ranges in a combined text run. Excess styles fall back to plain text. Test the 100-divider boundary between pictures, long scrolling, counts and copying in DraftText and ArticlePreview. Preserve the words and show where formatting stops.
- [ ] Walk the final build through Activity, article, search and playback. None was seen on that build. Compare Back, search replacement and scroll anchors after reordering or losing a lead image or block. Check a populated Paid podcast list and a verified empty one. Keep uncertain results distinct from empty lists. Check large text, all themes, TalkBack, animation removal, keyboard focus, dark artwork, offline notices and page transitions.
- [ ] In Player, Playback, Stream, Words and Sequence check buffering, a slow start, cancel before sound, pause, seek, speed, sleep, captions, transcript search and line seeking, queue changes with the player open and closed, and late artwork. Check a call, focus loss, unplug, screen lock, leaving and returning. Verify audible silence and a deliberate restart. Check the playing row with no waiting entries and when proof hides the queue. Repeat with a download offline, loss of unmetered access and an expired redirect. Never expose a private recording.
- [ ] Switch Home, Inbox, Podcasts and Home quickly. Check that only the final choice opens. Go Back before a tab starts loading and again after its browser request starts. Switch accounts with a pending request and confirm no old rows, counts or controls return.
- [ ] Check first launch and a cold start with a returning profile. Confirm an existing sign-in reaches Home without a welcome prompt or an early glimpse of private data. Repeat offline and with an expired account.
- [ ] Measure cold display and first live text separately. Repeat Home scrolling, Podcasts entry and Back with comparable lists. Record late frames and missed deadlines separately. Include Home, Inbox All, a story and Back on the same phone. Loading placeholders use one drawing per group. The reader also skips overlapping tab transitions and avoids relayouts for unchanged cards. Verify the screen reaches real rows, not just a placeholder. Compare both the count and fraction of late frames because static loading screens render fewer frames.

### 3. Complete the remaining journeys

- [ ] Check the restricted states listed below with eligible site data. Prioritize populated notifications, paid access, message requests, publication controls and settings beyond email verification. Record only the structure. Confirm the selected item and available return path before adding a native state.
- [ ] In Saved and Shelf check selection, category movement, duplicate imports, stop and resume, backup restore at capacity, missing originals, clearing and Undo. Compare notes and totals before and after restart. In Poster and Photo check saving a Note image, canceling the older file picker and interrupting a share. A failed export must never report success.
- [ ] Check Replies in Drafts with a legacy Note, a renamed chat and two accounts. Search by recipient. Cancel a return before the destination arrives. No editor should appear later. Delete the displayed text while an earlier copy is unconfirmed. The warning must remain on the original.
- [ ] Open a Note reply, comment and chat draft. Cancel Review and verify the clipboard stays unchanged. Change owner, edit while saving and interrupt before opening the site. Reopen the same target and check that earlier words and delivery uncertainty survive. Checking again must leave the clipboard untouched. Never send a live message during this check.
- [ ] Choose Send as message on a Note and on an article. Check the first Chat visit prompt, a canceled picker, two chats with the same name, a full draft and a switch of account. Change an unread mark and the latest preview after selection. The same recipient must remain selected. Rename, duplicate or remove the chosen thread during verification. The picker must explain the change and wait for a new choice. Back should return to the original page. Nothing sends automatically.
- [ ] In NoteDraft, Talk and ArticleDraft check a missing parent, interrupted typing, version restore, email text, cursor, counts, leaving settings and returning from the website. Keep an uncertain copy available. Check the destination manually before trying again.
- [ ] Verify each partial row below against its missing outcome. Retain a handoff when the website owns the decision. Only change a row to done when the reader can complete the stated action and recover from cancellation or failure.

## Waiting for the developer

- [ ] Approve updating the shared fixture in [page.test.mjs](test/page.test.mjs). Of 23 cases, 18 fail solely because the mock menu lacks the navigation mark and matching selector behavior. A separate fixture-only check passed all 23. Keep the real proof strict.
- [ ] Approve the wording update in [EpisodeProgressTest.java](test/EpisodeProgressTest.java) at lines 17 and 27. [EpisodeProgress](src/main/java/applet/EpisodeProgress.java) shows "0:14 of 1:40 played" and "Finished". Both expectations still use the older phone labels. Run with assertions enabled after approval.
- [ ] Choose the starting version. No release value follows from this inventory.
- [ ] Decide whether the two slots should become one and whether to pursue private playback. Define how to check for an existing reply before any automatic retry. Until then the person checks the thread.

## Why some journeys stop

The [website guide](docs/site.md) describes the evidence required for each action. Only a verified card, article, Note or reply with its own identified control can request a Like change. Other social actions still need evidence of the exact control, target, current owner and result. Opening or closing the page proves no change. Sign-in, credentials, payment, account administration and recording belong there by design. Local saves, hiding, read marks and archive changes do not update the website. Visiting a page can still mark it read.

| Blocker | What would resolve it |
| --- | --- |
| Site sign-in | Keep setup and guest reading on the site. Check return, expiry and retry without collecting credentials. |
| Site control | Observe the relevant signed-in form and its result in an eligible state. Distinguish a missing control from an unavailable account feature. |
| Editor | Substack uploads, schedules and sends. Verify the editor and final receipt before representing any of these as native. |
| Chat access | The list does not establish thread membership, sender, permissions or delivery. Verify each in an eligible conversation. |
| Site check | The site required human verification for these lists. Leave the page to the reader. |
| Missing data | The row names the missing signal. A numeric Activity badge is impossible with the current unread signal. A dot is all it supports. |

## Screen and flow inventory

Screen numbers restart in each area. Flow numbers identify the whole journey. The source links point to the Java views and state behind each group. Website extraction for all groups lives in [page.ts](page.ts).

### 01 Start and sign in

[Start](src/main/java/applet/Start.java) · [Accounts](src/main/java/applet/Accounts.java) · [WelcomeView](src/main/java/applet/WelcomeView.java)

| Screen | Design | Status | Scope or remaining work |
| --- | --- | --- | --- |
| 01 | First open | Done |  |
| 02 | Sign in with email | Blocked | Site sign-in |
| 03 | Password | Blocked | Site sign-in |
| 04 | Code from email | Blocked | Site sign-in |
| 05 | Leave the code page? | Blocked | Site sign-in |
| 06 | Link opened from email | Blocked | Site sign-in |
| 07 | Sign-in didn't finish | Partial | Request a new link on Substack. The applet has no resend button. |
| 08 | What do you like? | Blocked | Site sign-in |
| 09 | Some places to start | Blocked | Site sign-in |
| 10 | Ask for alerts | Blocked | Missing data. Substack sends no alerts to the applet, so asking for them would promise something false. |
| 11 | Reading signed out | Blocked | Site sign-in |
| 12 | Needs an account | Blocked | Site sign-in |

| Flow | Design | Status | Scope or remaining work |
| --- | --- | --- | --- |
| 1.1 | Sign in with an email code | Blocked | Site sign-in |
| 1.2 | Sign in with a password | Blocked | Site sign-in |
| 1.3 | Sign in with the link in the email | Blocked | Site sign-in |
| 1.4 | Set up the first time | Blocked | Site sign-in |
| 1.5 | Look around without an account | Blocked | Site sign-in |

### 02 Home and notes

[Reader](src/main/java/applet/Reader.java) · [Cards](src/main/java/applet/Cards.java) · [Menus](src/main/java/applet/Menus.java) · [Talk](src/main/java/applet/Talk.java) · [Photo](src/main/java/applet/Photo.java) · [Poster](src/main/java/applet/Poster.java)

| Screen | Design | Status | Scope or remaining work |
| --- | --- | --- | --- |
| 01 | For you | Partial | Embedded posts show details when the site pairs an address with the article. No inline Follow. |
| 02 | Choose a feed | Done |  |
| 03 | Following | Partial | A poll shows its choices in the feed. Votes and days left aren't shown, and voting happens on Substack. |
| 04 | New notes waiting | Done |  |
| 05 | People to follow | Partial | Follow opens the person's page on Substack. |
| 06 | Suggestion removed | Done |  |
| 07 | All suggestions | Partial | Follow opens the person's page on Substack. |
| 08 | Loading | Done |  |
| 09 | Following nobody | Partial | Says nothing has come from people you follow, because the page doesn't tell whether you follow nobody. |
| 10 | End of the list | Done |  |
| 11 | Offline | Done |  |
| 12 | Couldn't load | Done |  |
| 13 | Signed out by the site | Done |  |
| 14 | Applet needs an update | Blocked | Missing data. A changed page can't be told from a slow one. The applet shows that Substack didn't answer, and Site check shows details. |
| 15 | Original page | Partial | Back returns from the site. The platform owns the browser bar. |
| 16 | Note and replies | Partial | Read, sort and draft a reply here. Paste and send on Substack. |
| 17 | Sort replies | Done |  |
| 18 | No replies yet | Done |  |
| 19 | Note is gone | Done |  |
| 20 | Photo | Done |  |
| 21 | Photo saved | Done |  |
| 22 | Video note | Partial | The applet offers the website for video. |
| 23 | Voted in a poll | Blocked | Site control |
| 24 | Empty reply | Partial | Insert emoji and links locally. Review the draft before opening the site for photos and sending. |
| 25 | Writing | Partial | Review the Note and your text here. Paste and send on Substack. |
| 26 | With a photo | Blocked | Editor |
| 27 | Leave the reply? | Partial | Choose whether to keep the draft. Attach the photo on Substack. |
| 28 | Reply sent | Blocked | Editor |
| 29 | Reply not sent | Blocked | Editor |
| 30 | Replies are limited | Blocked | Editor |
| 31 | Liked | Partial | Confirm Like in the reader on eligible cards. Other layouts open the original on Substack. |
| 32 | Restack | Handoff | Finish on Substack. |
| 33 | Restacked | Handoff | Finish on Substack. |
| 34 | Undo a restack | Handoff | Finish on Substack. |
| 35 | Restack with a note | Handoff | Open a local draft, then copy and paste on the site. |
| 36 | Who restacked | Partial | Names people. Says when only one half of the list loaded. The tab drops its number when a complete list contradicts it. The public list lacks follow status, so rows omit Follow. |
| 37 | Who liked | Partial | Names people. The tab drops its number when a complete list contradicts it. The public list lacks follow status, so rows omit Follow. |
| 38 | Share | Partial | No row of people to send it to. |
| 39 | Link copied | Done |  |
| 40 | Send as message | Partial | Choose one existing chat. New people and delivery still require the site. |
| 41 | Message sent | Blocked | Site control |
| 42 | Embed code | Handoff | Open the site for the embed code. |
| 43 | Save as image | Done |  |
| 44 | Someone's note | Partial | The applet shows the menu. Mute, Block, Report and AI scan finish on Substack's page. |
| 45 | Now following | Handoff | Finish on Substack. |
| 46 | Note hidden | Done |  |
| 47 | AI text check, running | Blocked | Site control |
| 48 | AI text check, result | Blocked | Site control |
| 49 | Muted | Blocked | Site control |
| 50 | Block? | Blocked | Site control |
| 51 | Blocked | Blocked | Site control |
| 52 | Report, why | Blocked | Site control |
| 53 | Report, details | Blocked | Site control |
| 54 | Report sent | Blocked | Site control |
| 55 | Your note | Done |  |
| 56 | Your note, options | Partial | The applet shows the menu. Reactions, Edit, Pin and Delete finish on Substack's page. |
| 57 | Edit a note | Blocked | Site control |
| 58 | Edited | Blocked | Site control |
| 59 | Pinned | Blocked | Site control |
| 60 | Delete? | Blocked | Site control |
| 61 | Deleted | Blocked | Site control |

| Flow | Design | Status | Scope or remaining work |
| --- | --- | --- | --- |
| 2.1 | Switch feeds | Done |  |
| 2.2 | See new notes | Done |  |
| 2.3 | Find people to follow | Partial | Follow opens Substack's page. |
| 2.4 | Read a note and its replies | Partial | Eligible replies can be liked in the reader. Restack opens Substack. |
| 2.5 | Sort replies | Done |  |
| 2.6 | Look at a photo and save it | Done |  |
| 2.7 | Watch a video note | Partial | The applet offers the website for video. |
| 2.8 | Vote in a poll | Blocked | Site control |
| 2.9 | Reply to a note | Partial | Draft, review and check earlier copies here. Paste and send on Substack. |
| 2.10 | Like a note | Partial | A feed Note or its detail needs a matching permalink, state and control. Check both Like and Remove like on the phone. |
| 2.11 | Restack a note | Handoff | Finish on Substack. |
| 2.12 | See who reacted | Partial | No Follow button in the row. |
| 2.13 | Share a note | Partial | No recipient shortcuts in the share menu. |
| 2.14 | Send something as a message | Partial | Search chats as names arrive, choose one and prepare a draft with the link. Paste and send on the site. |
| 2.15 | Save a note as an image | Done |  |
| 2.16 | Use the menu on someone's note | Partial | Mute, Block, Report and AI scan finish on Substack's page. |
| 2.17 | Check a note for AI text | Blocked | Site control |
| 2.18 | Block someone | Blocked | Site control |
| 2.19 | Report something | Blocked | Site control |
| 2.20 | Manage your own note | Partial | The applet handles the menu, link and image. Reactions, Edit, Pin and Delete finish on Substack's page. |

### 03 Explore and search

[Search](src/main/java/applet/Search.java) · [Topics](src/main/java/applet/Topics.java) · [Ranking](src/main/java/applet/Ranking.java) · [RecentSearches](src/main/java/applet/RecentSearches.java)

| Screen | Design | Status | Scope or remaining work |
| --- | --- | --- | --- |
| 01 | Explore | Partial | Both strips use Culture. Verify Rising on the phone. |
| 02 | All topics | Done |  |
| 03 | One topic | Partial | No Follow button on the topic. Notes, bestsellers and rising instead of Top, Latest and Publications. |
| 04 | Publications in a topic | Partial | No Follow button on the topic. Notes, bestsellers and rising instead of Top, Latest and Publications. |
| 05 | Topic followed | Blocked | Site control |
| 06 | New bestsellers | Partial | One bestseller list. Substack gave no separate list of new ones. |
| 07 | Rising | Partial | Rising needs a topic. |
| 08 | Loading | Done |  |
| 09 | Couldn't load | Done |  |
| 10 | Search opened | Partial | Recent searches and up to three subscriptions can appear before typing. The subscriptions list must be opened first. |
| 11 | Typing | Partial | Suggestions fill the field for review. Matching subscriptions depend on a previous list visit. |
| 12 | Clear recent? | Done |  |
| 13 | Searching | Done |  |
| 14 | Top | Partial | Embedded cards need a matched post for publication, subtitle and reading time. |
| 15 | Posts | Done |  |
| 16 | Filter posts | Done |  |
| 17 | Notes | Partial | Follow uses the site. Embedded cards need a matched post for details. |
| 18 | Publications | Partial | Subscribe opens the publication's page. Subscribed shows only once your subscriptions list was read. |
| 19 | People | Partial | Follow opens the person's page on Substack. |
| 20 | Podcasts | Partial | Show results only. No separate episode results. |
| 21 | Nothing found | Partial | Advice, without a suggested spelling. |
| 22 | Search failed | Done |  |

| Flow | Design | Status | Scope or remaining work |
| --- | --- | --- | --- |
| 3.1 | Browse by topic | Partial | No native topic follow control. |
| 3.2 | Browse the lists | Partial | Rising needs a topic. No separate list of new bestsellers. |
| 3.3 | Search Substack | Partial | All six scopes are available in the editor. Spelling suggestions and a separate episode list are missing. |
| 3.4 | Filter post results | Done |  |
| 3.5 | Clear recent searches | Done |  |

### 04 Inbox

[Bars](src/main/java/applet/Bars.java) · [Reader](src/main/java/applet/Reader.java) · [ReadingMarks](src/main/java/applet/ReadingMarks.java)

| Screen | Design | Status | Scope or remaining work |
| --- | --- | --- | --- |
| 01 | All | Done |  |
| 02 | Listen | Partial | Posts the applet can only read aloud are not counted in "to play" and are not part of Play all. |
| 03 | Paid | Done |  |
| 04 | Saved on Substack | Done |  |
| 05 | History | Done |  |
| 06 | No subscriptions | Done |  |
| 07 | No paid posts | Done |  |
| 08 | Nothing saved | Done |  |
| 09 | Loading | Done |  |
| 10 | Offline | Partial | Shows the last load time. Check access to each kept copy separately. |
| 11 | Couldn't load | Done |  |
| 12 | Post options | Done |  |
| 13 | Marked read | Partial | Kept on this phone, not sent to Substack. |
| 14 | Archived | Partial | Kept on this phone, not sent to Substack. |
| 15 | Inbox options | Done |  |
| 16 | Mark all read? | Partial | Kept on this phone, not sent to Substack. |
| 17 | Search the inbox | Done |  |
| 18 | Your subscriptions | Partial | No renewal date and no count of what is new. No confirmed field. |
| 19 | Sort subscriptions | Partial | Substack's order and A to Z only. |

| Flow | Design | Status | Scope or remaining work |
| --- | --- | --- | --- |
| 4.1 | Read what's new | Done |  |
| 4.2 | Act on one post | Partial | Kept on this phone. |
| 4.3 | Change what the inbox shows | Done |  |
| 4.4 | Mark everything as read | Partial | Kept on this phone, not sent to Substack. |
| 4.5 | Search the inbox | Done |  |
| 4.6 | Look after your subscriptions | Partial | No renewal date. Two sort orders. |

### 05 Publications and articles

[Publication](src/main/java/applet/Publication.java) · [Story](src/main/java/applet/Story.java) · [Voice](src/main/java/applet/Voice.java) · [Crowd](src/main/java/applet/Crowd.java) · [Copies](src/main/java/applet/Copies.java)

| Screen | Design | Status | Scope or remaining work |
| --- | --- | --- | --- |
| 01 | Posts | Partial | The header lacks a weekly schedule. No verified field supplies it. |
| 02 | Not subscribed | Partial | The header lacks a weekly schedule. No verified field supplies it. |
| 03 | Notes | Partial | The header lacks a weekly schedule. No verified field supplies it. |
| 04 | Archive | Partial | The header lacks a weekly schedule. No verified field supplies it. |
| 05 | Sort the archive | Done |  |
| 06 | Listen | Partial | The header lacks a weekly schedule. No verified field supplies it. |
| 07 | About | Partial | No weekly schedule and no total of posts. |
| 08 | Search inside it | Done |  |
| 09 | Nothing found | Done |  |
| 10 | Share it | Partial | No recipient shortcuts in the share menu. |
| 11 | Link copied | Partial | No weekly schedule on the publication's head. No source gives it. |
| 12 | Options | Partial | Every option but Open in browser finishes on Substack's page. |
| 13 | Sections | Blocked | Site control |
| 14 | Changes saved | Blocked | Site control |
| 15 | Muted in Home | Blocked | Site control |
| 16 | Not available | Done |  |
| 17 | Subscribe | Blocked | Site control |
| 18 | Subscribed | Blocked | Site control |
| 19 | Paid plans | Partial | Plans open on Substack's page. |
| 20 | Payment page | Partial | Substack's own page. |
| 21 | Paid subscriber | Partial | No weekly schedule and no line saying Substack confirmed the payment. Paid subscriber shows when opened from your subscriptions. |
| 22 | Manage subscription | Blocked | Site control |
| 23 | Unsubscribe? | Blocked | Site control |
| 24 | Unsubscribed | Blocked | Site control |
| 25 | Reading | Done |  |
| 26 | Lists, notes, embeds, code | Partial | Linked posts use an embed until the page ties a post ID to its address. |
| 27 | Footnote | Done |  |
| 28 | Picture | Done |  |
| 29 | End of the post | Done |  |
| 30 | Opening | Done |  |
| 31 | Offline copy | Done |  |
| 32 | Couldn't open | Done |  |
| 33 | Removed | Done |  |
| 34 | Paid post | Done |  |
| 35 | Listen | Partial | Phone speech estimates time by word count and moves by paragraph. Embedded recordings open in a separate session. |
| 36 | Listening paused | Done |  |
| 37 | No narration | Done |  |
| 38 | Text | Done |  |
| 39 | Post options | Done |  |
| 40 | Contents | Done |  |
| 41 | Find in post | Done |  |
| 42 | Kept offline | Done |  |
| 43 | Link copied | Done |  |
| 44 | Original page | Done |  |
| 45 | Text selected | Done |  |
| 46 | Restack a quote | Handoff | Open a local draft, then copy and paste on the site. |
| 47 | Quote as image | Done |  |
| 48 | Link with the post | Done | Supported browsers show the source article and its controls. |
| 49 | Comments pulled up | Partial | Read comments in place. Open the full discussion for replies, menus and sorting. |
| 50 | Tucked while reading | Done | The title stays in view. |
| 51 | Page options | Done | The browser offers Share, Copy link and Open in browser. |
| 52 | Page won't open | Partial | The browser offers recovery. A retry can lose the attached controls. |
| 53 | Liked from the page | Partial | A verified source can return to its original post for a native confirmation. Unsupported items open on Substack. |
| 54 | Liked | Partial | A feed post or article needs its own identified button, state and exact item. Check a unique header action when both bars appear, plus inline and sibling toolbars. |
| 55 | Restack | Handoff | Finish on Substack. |
| 56 | Restacked | Handoff | Finish on Substack. |
| 57 | Likes | Partial | Titled with its count, or without a number when a complete list contradicts it. Tap opens the profile. The public list lacks follow status, so rows omit Follow. |
| 58 | Restacks | Partial | Titled with its count, or without a number when a complete list contradicts it. Says when only one half of the list loaded. Tap opens the profile. The public list lacks follow status, so rows omit Follow. |
| 59 | Share | Partial | No recipient shortcuts in the share menu. |
| 60 | Comments | Partial | The five actions stand on a comment only when Substack gives its address. Otherwise it shows totals. |
| 61 | Sort | Done |  |
| 62 | None yet | Done |  |
| 63 | Comments are closed | Done |  |
| 64 | Paid subscribers only | Done |  |
| 65 | Write a comment | Partial | Review a local draft against its parent. Paste and send on Substack. |
| 66 | Posted | Blocked | Editor |
| 67 | Someone's comment | Partial | Mute and Report finish on Substack's page. |
| 68 | Your comment | Partial | The menu is native. Edit and Delete finish on Substack's page. |
| 69 | Delete? | Blocked | Site control |

| Flow | Design | Status | Scope or remaining work |
| --- | --- | --- | --- |
| 5.1 | Browse a publication | Partial | No weekly schedule or total of posts. |
| 5.2 | Search inside a publication | Done |  |
| 5.3 | Share a publication or give a subscription | Partial | No recipient shortcuts in the share menu. |
| 5.4 | Subscribe for free | Blocked | Site control |
| 5.5 | Go paid | Partial | Plans and payment on Substack's page. |
| 5.6 | Manage a subscription | Blocked | Site control |
| 5.7 | Unsubscribe | Blocked | Site control |
| 5.8 | Use a publication's options | Partial | Alerts, Sections, Mute and Report finish on Substack's page. |
| 5.9 | Read an article | Done |  |
| 5.10 | Listen to an article | Partial | Paragraph navigation for speech. Embedded recordings open in a separate session. |
| 5.11 | Change how text looks | Done |  |
| 5.12 | Move around inside a post | Done |  |
| 5.13 | Keep a post offline | Done |  |
| 5.14 | Open the original page or copy the link | Done |  |
| 5.15 | Quote from a post | Done | The image is local. Restacking opens a draft and then the site. |
| 5.16 | Follow a link and keep the post | Partial | Supported links open in the applet. Back returns to the post or cancels an unfinished lookup. Outside pages can show the source controls and comments. Like returns to the source. It needs the exact control to stay in the reader. |
| 5.17 | Like, restack and share a post | Partial | Share locally. Eligible feed posts and articles support Like. Restack still opens the site. |
| 5.18 | See who reacted to a post | Partial | No Follow button in the row. |
| 5.19 | Read and sort comments | Done |  |
| 5.20 | Write a comment | Partial | The reader checks the target and retains an earlier copy for review. Paste and send on Substack. |
| 5.21 | Act on a comment | Partial | Edit, Delete, Mute and Report finish on Substack's page. |

### 06 Podcasts

[Listening](src/main/java/applet/Listening.java) · [Episode](src/main/java/applet/Episode.java) · [Player](src/main/java/applet/Player.java) · [Playback](src/main/java/applet/Playback.java) · [Downloads](src/main/java/applet/Downloads.java) · [Sequence](src/main/java/applet/Sequence.java)

| Screen | Design | Status | Scope or remaining work |
| --- | --- | --- | --- |
| 01 | For you | Partial | Carry on and recommendations depend on available rows. Populated or uncertain Paid lists open on the site. |
| 02 | With something playing | Partial | The mini player pauses outside the applet or on screen off. |
| 03 | Latest | Done |  |
| 04 | Saved | Done |  |
| 05 | History | Partial | Date headings appear only when Substack's page gives the time of listening. The applet doesn't record it itself, and a publication date would be wrong. |
| 06 | Latest, empty | Done |  |
| 07 | Saved, empty | Done |  |
| 08 | All suggestions | Blocked | Missing data. No source for the full list of suggestions was found. See all lists only the shows loaded so far. |
| 09 | Loading | Done |  |
| 10 | Couldn't load | Done |  |
| 11 | Downloads | Done |  |
| 12 | Show | Partial | Name and episodes. No description, episode total or Subscribe in the head. |
| 13 | Show, not subscribed | Partial | Name and episodes. No description, episode total or Subscribe in the head. |
| 14 | Order | Done |  |
| 15 | Episode | Done |  |
| 16 | Episode options | Done |  |
| 17 | Downloading | Partial | Only recordings confirmed public. |
| 18 | Playing | Done |  |
| 19 | Paused | Done |  |
| 20 | Video episode | Partial | The applet offers the website for video. |
| 21 | Buffering | Done |  |
| 22 | Can't play | Done |  |
| 23 | Speed | Done |  |
| 24 | Sleep timer | Done |  |
| 25 | Transcript | Done |  |
| 26 | Up next | Done |  |

| Flow | Design | Status | Scope or remaining work |
| --- | --- | --- | --- |
| 6.1 | Find a podcast | Partial | Subscribing finishes on Substack's page. |
| 6.2 | Order a show's episodes | Partial | No description or total in the show's head. |
| 6.3 | Play an episode | Partial | Plays on in the mini player inside the applet and pauses on leaving. Paid audio and video open in a separate session. |
| 6.4 | Change the speed | Done |  |
| 6.5 | Set a sleep timer | Done |  |
| 6.6 | Read along | Partial | When Substack gives a transcript. |
| 6.7 | Arrange what plays next | Done | The current episode and waiting rows have separate controls. |
| 6.8 | Act on an episode | Done |  |
| 6.9 | Download episodes and tidy them | Partial | Free episodes only. |

### 07 Saved and categories

[Saved](src/main/java/applet/Saved.java) · [Shelf](src/main/java/applet/Shelf.java) · [Library](src/main/java/applet/Library.java)

| Screen | Design | Status | Scope or remaining work |
| --- | --- | --- | --- |
| 01 | Saved | Done |  |
| 02 | Save to categories | Done |  |
| 03 | Two chosen | Done |  |
| 04 | Find or make one | Done |  |
| 05 | New category | Done |  |
| 06 | Ready to make | Done |  |
| 07 | Name in use | Done |  |
| 08 | Add a note | Done |  |
| 09 | Saved to two | Done |  |
| 10 | Remove a saved post | Done |  |
| 11 | Saved | Done |  |
| 12 | All saved | Done |  |
| 13 | Sort | Done |  |
| 14 | List options | Done |  |
| 15 | No category | Done |  |
| 16 | Loading | Done |  |
| 17 | Nothing saved | Done |  |
| 18 | Trains and maps | Done |  |
| 19 | Empty category | Done |  |
| 20 | Category menu | Done |  |
| 21 | Rename and recolour | Done |  |
| 22 | New category | Done |  |
| 23 | Reorder | Done |  |
| 24 | Move everything | Done |  |
| 25 | Delete category | Done |  |
| 26 | Category deleted | Done |  |
| 27 | Saved item menu | Done |  |
| 28 | Change categories | Done |  |
| 29 | Edit note | Done |  |
| 30 | Taken out | Done |  |
| 31 | Removed | Done |  |
| 32 | Select several | Done |  |
| 33 | Sort several | Done |  |
| 34 | Remove several | Done |  |
| 35 | Deleted on substack.com | Done |  |
| 36 | Search saved | Done |  |
| 37 | Results | Done |  |
| 38 | No results | Done |  |
| 39 | Saved settings | Done |  |
| 40 | Bring over | Partial | Covers the part of the list Substack has loaded. |
| 41 | Bringing over | Partial | Stop remains available. The total is unknown. Only the loaded part of the list is copied. |
| 42 | Brought over | Done |  |
| 43 | Stopped part way | Partial | Stop and Carry on use rows already loaded. There is no mid-copy website request. |
| 44 | Save a copy | Done |  |
| 45 | Changed twice | Partial | Applies to editing a draft and its original, not to categories. |
| 46 | Delete everything | Done |  |

| Flow | Design | Status | Scope or remaining work |
| --- | --- | --- | --- |
| 7.1 | Save a post to categories | Done |  |
| 7.2 | Make a category | Done |  |
| 7.3 | Add or change a note on a saved post | Done |  |
| 7.4 | Remove a saved post | Done |  |
| 7.5 | Browse and sort saved posts | Done |  |
| 7.6 | Look after one category | Done |  |
| 7.7 | Reorder categories | Done |  |
| 7.8 | Delete a category | Done |  |
| 7.9 | Act on one saved post | Done |  |
| 7.10 | Work on several saved posts | Done |  |
| 7.11 | Search saved posts | Done |  |
| 7.12 | Bring over what you saved on Substack | Partial | Covers the loaded part of the list. |
| 7.13 | Save a copy as a file, or bring one in | Done |  |
| 7.14 | Delete everything saved | Done |  |
| 7.15 | Deal with a saved post that is gone from Substack | Done |  |

### 08 Chat

[Bars](src/main/java/applet/Bars.java) · [Cards](src/main/java/applet/Cards.java) · [Talk](src/main/java/applet/Talk.java)

| Screen | Design | Status | Scope or remaining work |
| --- | --- | --- | --- |
| 01 | All | Partial | No number beside Message requests or the unread chats. Unread chats have a dot. |
| 02 | Direct | Partial | An unread dot replaces the unavailable count. |
| 03 | Subscriber chats | Partial | An unread dot replaces the unavailable count. |
| 04 | Unread | Partial | An unread dot replaces the unavailable count. |
| 05 | No chats | Done |  |
| 06 | Nothing unread | Done |  |
| 07 | Loading | Done |  |
| 08 | Couldn't load | Done |  |
| 09 | Message requests | Blocked | Chat access |
| 10 | Search | Partial | Searches the names and last lines in the loaded list, not whole messages. |
| 11 | Nothing found | Partial | Searches the names and last lines in the loaded list, not whole messages. |
| 12 | New message | Partial | Search an updating list of existing conversations. Check Chat again reloads the list. New recipients still need the website. |
| 13 | A request | Blocked | Chat access |
| 14 | New, empty | Blocked | Chat access |
| 15 | Direct message | Blocked | Chat access |
| 16 | Writing | Partial | Edit a local message or add a link without replacing a draft. Paste it into the selected thread on the site. |
| 17 | Sent | Blocked | Chat access |
| 18 | Not sent | Blocked | Chat access |
| 19 | Reaction added | Blocked | Chat access |
| 20 | Message options | Blocked | Chat access |
| 21 | Your message | Blocked | Chat access |
| 22 | Delete? | Blocked | Chat access |
| 23 | Attach | Blocked | Chat access |
| 24 | Pick a post | Blocked | Chat access |
| 25 | Voice message | Blocked | Chat access |
| 26 | About this chat | Blocked | Chat access |
| 27 | Chat options | Partial | Mute and Leave finish on Substack's page. |
| 28 | Muted | Blocked | Chat access |
| 29 | Delete chat? | Blocked | Chat access |
| 30 | Threads | Blocked | Chat access |
| 31 | One thread | Blocked | Chat access |
| 32 | Chat options | Partial | Mute and Leave finish on Substack's page. |
| 33 | Leave? | Blocked | Chat access |
| 34 | Join first | Blocked | Chat access |
| 35 | Paid only | Blocked | Chat access |

| Flow | Design | Status | Scope or remaining work |
| --- | --- | --- | --- |
| 8.1 | Start a direct message | Blocked | Chat access |
| 8.2 | Send a message | Partial | Choose a chat and review the recipient and text before copying. Delivery and confirmation still need the website. |
| 8.3 | Attach something | Blocked | Chat access |
| 8.4 | Send a voice message | Blocked | Chat access |
| 8.5 | React to or act on a message | Blocked | Chat access |
| 8.6 | Delete your own message | Blocked | Chat access |
| 8.7 | Manage a conversation | Partial | Mute and Leave finish on Substack's page. |
| 8.8 | Answer a message request | Blocked | Chat access |
| 8.9 | Search chats | Partial | Searches the loaded list. |
| 8.10 | Take part in a subscriber chat | Blocked | Chat access |
| 8.11 | Set alerts for a subscriber chat, or leave it | Blocked | Chat access |

### 09 Activity

[Bars](src/main/java/applet/Bars.java) · [Reader](src/main/java/applet/Reader.java) · [Settings](src/main/java/applet/Settings.java)

| Screen | Design | Status | Scope or remaining work |
| --- | --- | --- | --- |
| 01 | All | Partial | Unread dot only. No numeric total. |
| 02 | Replies | Done |  |
| 03 | Restacks | Done |  |
| 04 | All, empty | Done |  |
| 05 | Replies, empty | Done |  |
| 06 | Restacks, empty | Done |  |
| 07 | Loading | Done |  |
| 08 | Couldn't load | Done |  |
| 09 | Phone alerts are off | Partial | The banner and its choices are there, but the applet can't send alerts to the phone. |

| Flow | Design | Status | Scope or remaining work |
| --- | --- | --- | --- |
| 9.1 | Catch up on activity | Done | Read loaded events and open their targets. No numeric badge. |
| 9.2 | Turn phone alerts back on | Partial | Opens Android's setting. |

### 10 Create

[Drafts](src/main/java/applet/Drafts.java) · [ReplyDraft](src/main/java/applet/ReplyDraft.java) · [NoteDraft](src/main/java/applet/NoteDraft.java) · [ArticleDraft](src/main/java/applet/ArticleDraft.java) · [ArticlePreview](src/main/java/applet/ArticlePreview.java) · [PostPlan](src/main/java/applet/PostPlan.java)

| Screen | Design | Status | Scope or remaining work |
| --- | --- | --- | --- |
| 01 | What to make | Done |  |
| 02 | Recording studio | Blocked | Site control |
| 03 | No publication yet | Blocked | Site control |
| 04 | Empty | Partial | Copy and open copies the words. Paste and post on Substack. |
| 05 | Writing | Partial | Copy and open copies the words. Paste and post on Substack. |
| 06 | Emoji | Done | Custom emoji grid with session recents. |
| 07 | With a photo | Partial | One photo, kept on this phone. It is added again on Substack. |
| 08 | Describe the photo | Partial | The description is kept with the draft. Substack has to be given it again. |
| 09 | Photo uploading | Blocked | Editor |
| 10 | Poll | Partial | Choices are kept with the draft. The poll is made on Substack. |
| 11 | Poll length | Partial | The length is kept with the draft and set on Substack. |
| 12 | With a link | Partial | The link is typed in the text, without a preview card. |
| 13 | Pick a time | Partial | Date and time are kept with the draft. Substack does the scheduling. |
| 14 | Time set | Partial | The time shows as not scheduled yet, because Substack does the scheduling. |
| 15 | Scheduled | Blocked | Editor |
| 16 | More | Done |  |
| 17 | Who can reply | Partial | The choice is kept with the draft. Substack enforces it. |
| 18 | Leave the note? | Done |  |
| 19 | Saved to drafts | Done |  |
| 20 | Drafts | Done | Replies also lists message drafts. |
| 21 | Article drafts | Done |  |
| 22 | Scheduled | Blocked | Editor |
| 23 | Search drafts | Done |  |
| 24 | No drafts | Done |  |
| 25 | Delete draft? | Done |  |
| 26 | Posted | Blocked | Editor |
| 27 | Posting | Blocked | Editor |
| 28 | Not posted | Blocked | Editor |
| 29 | Empty | Done |  |
| 30 | Writing | Done |  |
| 31 | Text style | Partial | Bold, italic, strikethrough, headings, quote, bullets, numbers and code. No superscript, subscript or colour. |
| 32 | Insert | Partial | Link, picture, quote, code and divider. Polls, buttons, audio, video and the paywall are added on Substack. |
| 33 | Add a link | Done |  |
| 34 | Article options | Done |  |
| 35 | Count | Done |  |
| 36 | Older versions | Done |  |
| 37 | Bring one back? | Done |  |
| 38 | Email header and footer | Done |  |
| 39 | Preview | Done |  |
| 40 | Saving failed | Blocked | Missing data. Articles are saved only on the phone, so an online save can't fail. |
| 41 | Two versions | Blocked | Missing data. There is no second device copy to conflict with. |
| 42 | Leave the article | Done |  |
| 43 | Post settings | Partial | Cover, address, section, tags and time are kept with the draft. Reapply them manually on Substack. |
| 44 | Before publishing | Handoff | Copy text and finish on the site. |
| 45 | Publish later | Partial | The time is kept with the draft. Substack does the scheduling. |
| 46 | Test sent | Blocked | Editor |
| 47 | Send it? | Blocked | Editor |
| 48 | Published | Blocked | Editor |
| 49 | Not published | Blocked | Editor |

| Flow | Design | Status | Scope or remaining work |
| --- | --- | --- | --- |
| 10.1 | Record or go live | Blocked | Site control |
| 10.2 | Write and post a note | Handoff | Copy text and finish on the site. |
| 10.3 | Add a poll | Partial | Choices and length are kept with the draft. The poll is made on Substack. |
| 10.4 | Choose who can reply | Partial | The choice is kept with the draft. Substack enforces it. |
| 10.5 | Schedule a note | Partial | The time is kept with the draft. Substack does the scheduling. |
| 10.6 | Save a note as a draft | Done |  |
| 10.7 | Work with drafts | Partial | Search local Notes, Articles and Replies. Resume a message or reply at its verified original. Substack's own drafts open on its page. |
| 10.8 | Set up a publication | Blocked | Site control |
| 10.9 | Write an article | Partial | Pictures are kept on this phone. Uploading, video, polls, buttons and the paywall are Substack's step. |
| 10.10 | Check and prepare an article | Partial | Reapply the local settings on Substack. The test email is on Substack's page. |
| 10.11 | Bring back an older version | Done |  |
| 10.12 | Publish an article | Blocked | Editor |

### 11 People and profile

[You](src/main/java/applet/You.java) · [Reader](src/main/java/applet/Reader.java) · [Menus](src/main/java/applet/Menus.java)

| Screen | Design | Status | Scope or remaining work |
| --- | --- | --- | --- |
| 01 | You | Partial | Includes Up next and Switch account. The Subscriptions count shows only after your subscriptions were opened once since the applet started. |
| 02 | Your activity | Partial | No separate Following total. |
| 03 | Your posts | Partial | Draft count only for local drafts. Check the profile link on this tab. |
| 04 | Your replies | Partial | No Following count in the header. The reaction buttons finish on Substack's page. |
| 05 | Your likes | Partial | No Following count in the header. |
| 06 | What you read | Partial | Publications you already subscribe to have no Subscribed button on these rows. |
| 07 | Nothing here yet | Partial | Write a Note is available. No Following total. |
| 08 | Options | Partial | Some choices finish on Substack's page. |
| 09 | Search your posts | Partial | Search covers the open tab, including other authors. |
| 10 | Share a profile | Partial | No recipient shortcuts in the share menu. |
| 11 | Edit profile | Blocked | Site control |
| 12 | Photo | Blocked | Site control |
| 13 | Handle taken | Blocked | Site control |
| 14 | Leave? | Blocked | Site control |
| 15 | Saved | Partial | A changed name, bio or picture can be detected. Clearing a bio is unconfirmed. |
| 16 | Followers | Blocked | Site check |
| 17 | Following | Blocked | Site check |
| 18 | Activity | Partial | The line under the name shows the publication instead of the description. Follow and Message finish on Substack's page. |
| 19 | Following | Partial | The state is shown. Changing it finishes on Substack's page. |
| 20 | Posts | Partial | The publication line lacks its description. Follow finishes on Substack. |
| 21 | Replies | Partial | The publication line lacks its description. Follow finishes on Substack. |
| 22 | Likes | Partial | The publication line lacks its description. Follow finishes on Substack. |
| 23 | Reads | Partial | The publication line lacks its description. Follow finishes on Substack. |
| 24 | Unfollow? | Handoff | Finish on Substack. |
| 25 | Options | Partial | Mute, Block and Report finish on Substack's page. |
| 26 | Search their posts | Partial | Searches the rows loaded in the open tab and says so. Not notes and articles together. |
| 27 | You blocked them | Handoff | Finish on Substack. |
| 28 | No such profile | Done |  |

| Flow | Design | Status | Scope or remaining work |
| --- | --- | --- | --- |
| 11.1 | Edit your profile | Blocked | Site control |
| 11.2 | Share a profile | Done |  |
| 11.3 | Use your profile's options | Partial | Some choices finish on Substack's page. |
| 11.4 | Search your own posts | Partial | Loaded rows of the open tab only, which the page now says. Not limited to your own writing. |
| 11.5 | See followers and following | Blocked | Site check |
| 11.6 | Follow, unfollow or message someone | Handoff | Finish on Substack. |
| 11.7 | Use someone's profile options, or search their posts | Partial | Mute, Block and Report finish on Substack's page. |
| 11.8 | Unmute or unblock | Partial | Done on Substack's page after a native button. |

### 12 Settings

[Settings](src/main/java/applet/Settings.java) · [ReaderSetting](src/main/java/applet/ReaderSetting.java) · [SiteCheck](src/main/java/applet/SiteCheck.java) · [Erasure](src/main/java/applet/Erasure.java)

| Screen | Design | Status | Scope or remaining work |
| --- | --- | --- | --- |
| 01 | Settings | Partial | The Subscriptions count shows only after your subscriptions were opened once since the applet started. No count beside Muted and blocked. |
| 02 | Search settings | Done |  |
| 03 | Email, phone, password | Blocked | Site control |
| 04 | Account page | Partial | Opens Substack's page. |
| 05 | Your publication | Partial | Opens Substack's page for money and design. |
| 06 | Alerts | Partial | Android's setting for the applet. Substack's own alert choices are on its page. |
| 07 | Quiet hours | Blocked | Site control |
| 08 | Interests | Blocked | Site control |
| 09 | Content | Blocked | Site control |
| 10 | Muted and blocked | Blocked | Site control |
| 11 | Blocked, empty | Blocked | Site control |
| 12 | Privacy | Blocked | Site control |
| 13 | Connected apps | Blocked | Site control |
| 14 | Reading and playback | Partial | Only eligible free episodes added to Up next on an unmetered connection. |
| 15 | Storage | Done |  |
| 16 | Clear temporary files? | Done |  |
| 17 | Cleared | Done |  |
| 18 | About | Done |  |
| 19 | How this works | Done |  |
| 20 | Site check | Partial | Chat waits for a deliberate visit because opening it can mark messages read. |
| 21 | Sign out? | Done |  |
| 22 | Signed out | Done |  |

| Flow | Design | Status | Scope or remaining work |
| --- | --- | --- | --- |
| 12.1 | Find a setting | Partial | The Subscriptions count shows only after the list was opened once. No count beside Muted and blocked. |
| 12.2 | Change how you get in, or delete the account | Blocked | Site control |
| 12.3 | Set quiet hours | Blocked | Site control |
| 12.4 | Free up space | Done |  |
| 12.5 | Check whether the site has changed | Partial | Chat only when you open it. |
| 12.6 | Sign out | Done |  |
