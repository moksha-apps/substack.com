# Substack for Android

Home, Inbox, Podcasts, Chat and Activity are the five main tabs. The profile picture opens You. Home also leads to Explore, Search and Create. A bookmark saves a link on this phone. The Saved tab in Inbox shows what Substack has saved. Only an explicit import copies those entries into the phone library.

The [screen and flow inventory](TODO.md) names each design state, including ones the reader cannot show. The [website guide](docs/site.md) explains what the applet can establish about the page. The [verification guide](docs/verification.md) distinguishes behavior in source from phone observations.

## 1. Start and sign in

On first open, choose sign-in or guest exploration. Both open a visible Substack page. Substack handles passwords, email codes, links, setup and recommendations. Close the page to return. An unfinished sign-in can be retried there. Guest reading stays on the site.

On first use the reader offers sign-in and Explore. A returning profile starts on anonymous loading placeholders while Substack confirms the account. Two independent browser slots share one visible reader. Switching slots changes the browser profile. The applet checks the current page's navigation and profile before showing private content. A slot label alone proves nothing. If proof expires, private rows and editing controls disappear while the reader checks again. Retry, return Home or open the original page if the check fails. Returning from a website visit can reload the page. A separate session can ask for sign-in again.

Lists distinguish loading, an explicit empty result, no matches after filtering and a failed read. Home and an opening article show wide picture placeholders. Inbox shows seven compact rows with circles and text bars. These shapes hold no account details. They stay still while the website loads. Changing tabs selects the new section immediately. The live list takes the place of its loading shapes without a second transition. Stories keep the opening and Back motion. A slow or changed page can look like a failure. An earlier list can remain visible with a warning where the owner is known. Offline notices use the last load time when available. Show more expands supported lists within the current document. Open the site for content it has yet to expose.

## 2. Home and Notes

Switch between For you and Following. Filter to Notes, posts or locally hidden items. The new-items control brings waiting entries into view without forcing a jump as they arrive. Following can show an end marker. A quiet feed cannot establish that the reader follows nobody. Browse suggested writers, dismiss a suggestion or open the longer list. Follow takes place on Substack.

Tap a byline for a profile, a Note for its discussion or an embedded post for that story. Its bookmark belongs to the post. A matched article can show its own publication, subtitle and estimated reading time. A nested Note keeps its own words, pictures and poll choices. Hold a card for options. Hide removes it locally and offers Undo. Open photos to zoom and save. Video opens on the site. Poll choices can appear in the feed. Votes and results belong to Substack.

Open replies, sort by Top, Newest or Oldest and follow nested conversations. A missing Note and a Note with no replies have different states. Start a local reply of up to 5,000 characters, add emoji or a link and choose whether to keep unfinished text on exit. Review the target and complete draft before copying. The applet rechecks the owner and original, then records a pending copy on the phone before putting the text on the clipboard. Finish attachments and submission on the site. On return, Check shows the earlier text. Opening the conversation again leaves the clipboard alone. Acknowledging review only releases the block on another copy. It never reports delivery.

Likes and restacks can open lists of people. Incomplete lists can show a warning. A complete list can displace an inconsistent count. On eligible feed cards, Note discussions, replies and article pages, tap the heart and review the item before choosing Like or Remove like. The applet confirms only an explicit result for that item or a matching fresh read. An unresolved change shows a warning on the heart. Tap to check or acknowledge it after reviewing the item. Neither action sends the request again. Other hearts, restack, undo a restack, follow, mute, block, report, scan for AI text and owner actions such as editing, pinning and deleting open the site. A quote can start a local Note. Copy a link, share through Android, make an image or prepare a message for a chat. Embeds still open Substack.

## 3. Explore and search

Explore has a topic directory and Culture rankings. A topic opens Notes, Bestsellers and Rising. Bestsellers loads first on Explore. Rising waits until its strip approaches the viewport. A failed strip has its own retry. If the page embeds a board without a usable list response, the applet can request the matching public ranking. The built-in directory is a subset of the site's topics.

Choose a search scope before typing or tap one to search for the words in the field. A suggested phrase fills the field for review. A recent term repeats a search. Matching subscriptions appear on the empty screen and while typing once their list has loaded. Remove a term or confirm clearing recent searches. Recent terms stay in the activity. Submitting a query sends it to Substack. Podcast search starts with shows.

Results offer Top, Posts, Notes, Publications, People and Podcasts. Notes filters the Top results. Posts can narrow the time to a day, week, month or year and the source to subscriptions. Changing the query replaces the old request and preserves active Posts filters. Switching between Top and Notes reuses the loaded results. Back can restore the earlier filters and list position. The empty state suggests another search. A failed search offers retry. Show results do not imply a separate list of matching episodes.

## 4. Inbox

All, Listen, Paid, Saved and History show different site lists. Listen combines playable entries and articles that the phone can read aloud. Play all excludes speech-only posts. Paid and Saved have their own empty states. An unreadable list offers recovery instead of a false empty result.

Search loaded rows, put unread posts first, limit the view to unread or paid entries and revisit archived posts. New dots reflect available read information. Opening an item can mark it read locally while keeping its place in an unread list. Hold for options. Read and archive changes offer Undo. The reader keeps up to 1,000 links for each of read, archive and hidden marks. Mark all as read asks first and applies to the eligible loaded selection. These marks live on the phone. The website can independently record a visit.

Open subscriptions to browse in site order or alphabetically and visit a publication. Counts depend on loading the list. Renewal dates and per-publication unread totals are unavailable. Substack manages plans and subscription changes.

## 5. Publications and articles

A publication leads to posts, Notes, its archive, listening, About and search. Sort the archive, search within the publication, share its link or open the site. The header uses available metadata. Subscribe, gifts, paid plans, payment, sections, alerts, mute, report and cancellation stay on Substack. A known subscription opens management. Dismissing payment proves no purchase.

The reader opens the available body with byline, pictures, headings, lists, links, footnotes, quotes, code and embeds. A paid boundary ends the excerpt. Linked posts without a confirmed identity stay embeds. At the end, related stories depend on the public list. A removed or unavailable post can still have a kept copy. A publication shortcut needs a known source.

Use Contents to jump to the beginning, a heading or the end. Find in post moves between matches. Adjust type, line spacing, theme and screen wake. Reading position belongs to the reader. Keep offline stores an eligible article separately from its bookmark. Remove that copy without deleting the bookmark. Older copies without current public evidence need the verified owner.

Select text to copy, share or start a quote. The image editor offers a preview before saving or sharing. Supported Substack links open the matching reader page, including filtered searches, Inbox, profiles and podcast lists. Back returns to the post. A publication link can open its archive, and a previously matched story link can reopen without another lookup. Back cancels a pending lookup. Unknown actions, filters and outside pages still use the website. When an article opens an outside page, supporting browsers keep the post title and actions underneath it. Scroll down to shrink the bar. Tap the title or comment button or drag the grip up to read replies. Back or a downward drag closes the discussion first. Reading and playback can start supported outside articles in Reader view at the nearest available text size. Ordinary browsing remains the default. Save stays on the post. Sharing, opening the full discussion or writing a comment returns to the original article and checks the account again. Signing out removes the source title and controls. Older browsers offer a return bar only. Phone narration follows paragraphs, estimates remaining time from words and supports pause, resume and moving back a paragraph. Missing narration and embedded recordings have separate exits.

Open Comments for a bounded discussion. Sort the loaded threads. Empty, closed and subscriber-only states depend on the page. A comment needs a known target for individual actions. Review a local reply against the original comment. Check the parent on the website before pasting and sending. Substack handles changes to a comment, moderation and reactions.

## 6. Podcasts

For you combines Carry on, recommendations and available shows. Latest, Paid, Saved and History are separate lists. History uses listening dates only when supplied. An empty Latest leads to show search. A populated or uncertain Paid list opens on Substack. Browse loaded suggestions, open a show and order episodes newest or oldest first. An episode can show description, timed chapter links, transcript and captions when supplied. Open Words to follow the highlighted line, search the transcript or tap a line to seek.

Press Play for an eligible public recording. Preparation and buffering precede sound. An error offers Close or Try again. Pause retains a position. Resume, scrub or jump 15 seconds either way. Select a speed from 0.5 to 3 times normal. Sleep can stop playback after 15, 30 or 60 minutes or at the end. Minimize keeps controls above the tabs. Expand to return to the player. Stop ends the session. Remote controls can pause or stop. Starting again requires a deliberate action after interruption.

Up next separates the current episode from waiting entries. Add, remove, clear or drag waiting entries into order. Undo can restore removed entries. The current menu belongs to the episode that opened it. Find an episode returns to the podcast inbox. Local progress and queue details require the owner. During a page change, an already playing stream can continue for up to ten seconds while proof returns. A public download that needs no proof can continue independently. Loss of focus, unplugging, opening a website or picker, leaving the applet or switching off the screen interrupts playback. Return silently.

Download an eligible recording, check progress, cancel, retry or remove it. Downloads shows space and offers removal of played items. Optional automatic downloads apply to free episodes added to Up next on an unmetered network. Unknown, paid and preview-only audio cannot use the public player. For video and unsupported recordings, choose Close or open a separate website session. A waiting episode can offer a skip. Rotation does not guarantee fullscreen video.

## 7. Saved and categories

Tap Save to store a URL and excerpt. Hold Save for categories. Choose several, search for one or make one with a unique name and one of six colors. Names ignore case for duplicate checks. Each library holds up to 500 items and 48 categories. Add or edit one searchable private note of up to 1,000 characters per item. Choose a default category or a prompt in Saved settings.

Browse all, uncategorized, one category or kept posts. Filter by type and sort by save date, post date, length or author. Missing dates sort last under Newest post. Search, clear the query or return from an empty result. Open an original or a kept copy. A deleted original does not erase the local entry.

Hold a saved row to start selection. Tap rows to change the selection. Back leaves selection first. Change categories in bulk or confirm removal. Rename, recolor, reorder, move a category's contents or delete the category. Removing membership keeps the item. Removing an item with a note or category asks first. Use Undo when offered. Clearing everything requires confirmation.

Import the loaded part of the website list, choose a category, stop or continue and review additions and duplicates. The site list stays intact. Opt into a prompt at launch to check for new saves. Export HTML, CSV or a restorable backup through the file picker. Check whether notes are included. Restore previews what fits before merging. Without account proof only public titles are searchable. Other entries use a neutral label and private details stay hidden.

## 8. Chat

Chat warns once per owner before loading because a visit can mark messages read. Cancel stays on the current page. All, Direct, Subscriber and Unread filter the loaded conversations. Dots indicate unread state. Search names and previews. Empty, nothing unread, no matches and failure have different exits.

Tap a conversation to open the website. Hold a supported row for options, including a local message draft. Review the text and recipient, then copy and paste into the intended thread. An unconfirmed copy blocks another until the conversation is reviewed. New message searches the loaded conversation names. The picker accepts late rows from the current visit without clearing the query. Check Chat again makes another visit only on request. Send as message starts the same chooser from a Note or post and keeps the original page in Back history. The selection follows the same unique address and title when the preview, time or unread badge changes. If the conversation disappears, changes name or becomes ambiguous, the picker clears the selection and asks the reader to choose again. The verified owner must still match before the editor opens. One person or group at a time can receive a private draft. The applet fills an empty draft with the link. Adding it to earlier words requires a separate tap. The site handles new recipients and delivery. Requests, membership, paid access, threads, attachments, voice messages, reactions, delivery, deletion, muting and leaving remain there. A cleared editor does not establish delivery.

## 9. Activity

Activity asks separately before the first visit. A retry can check Home first. All, Replies including mentions, and Restacks filter events. New events precede earlier ones. Related likes can be grouped. Open a post, Note or follower profile when the target is clear. The unread indicator is a dot. No exact total is available.

Each filter can be empty. A failed read offers retry or the site. The alerts banner can open Android settings. Enabling a system permission does not create an alert feed from Substack.

## 10. Create and drafts

The floating Write control starts a Note. Create also offers an article, video, podcast, live session and recording studio. Substack handles recording and publication setup. You opens Drafts, where Notes, Articles and Replies can be searched, resumed or deleted after confirmation. Replies includes message drafts. Continue in conversation requires the original address, matching recipient when known and live account proof. Opening Chat uses its usual read warning. An unavailable target leaves the text in Drafts. A legacy Note without its address can still be read. Deleting text cannot clear a delivery warning on the original. Scheduled work belongs to the site.

The Note editor keeps one working copy and can put others aside. Use the searchable emoji grid, type a link, keep one photo and its description, plan poll choices and duration or record who can reply and when to post. Leaving offers draft choices. Copy and open puts text on the clipboard. Paste it and recreate the other choices on Substack. Keep the local copy until the result is clear.

Each owner can keep five articles with up to 60,000 characters in each body. Edit title, subtitle and body. Use undo and redo, bold, italic, strike, headings, lists, quote, code, link, pictures and dividers. Three hyphens form a preview divider. Formatting beyond the preview limit becomes plain. Review word count and reading time. Keep up to five versions per article, inspect one and confirm before bringing it back. Email header and footer appear in Email preview. Web and Phone show their own layouts.

Keep coauthor names for later invitations. Post settings include a short description, cover, address, section, tags, comment audience and time. The publishing checklist separates copying text from opening the site. Reapply media, formatting, coauthors, polls, buttons, paywalls and delivery settings there. Verify audience, time and recipients before a test or send. A local save schedules nothing. If saving fails, keep the editor open and recover the words. A damaged draft list offers recovery before replacement. Only a confirmed local save can be relied on after restart.

## 11. You and profiles

You links to the current profile, Saved, Drafts, subscriptions, downloads, Up next, settings, help, account switching and sign-out. A profile can show activity, posts, replies, likes and reads. Search covers loaded rows on the open tab, including quoted work. Counts and relationship labels depend on evidence. A numeric author link can open a reader profile when the same page records a unique handle for that person. A missing profile differs from an empty tab.

Share a profile or open the site for editing, followers, following, messaging, follow changes, mute, block and report. Returning to a changed name, bio or picture can show a change notice. This is no receipt for the edit. Following a writer and subscribing to a publication remain independent.

## 12. Settings and shared controls

Search settings by subject. Reading and playback covers appearance, type, screen wake, counts, speed and downloads. Moksha, Classic Light and Classic Dark apply across slots. Hiding counts changes the reader's presentation. It leaves website privacy alone. Storage separates saved content, offline posts, downloads, drafts and temporary files. Confirm clearing temporary files. The displayed saving is an estimate.

Moksha Settings opens browser choices and diagnostics. Use About, How this works, licenses, terms and Site check for help. Chat waits for a deliberate visit. Account access, publication administration, email, alerts, quiet hours, interests, content, privacy, muted or blocked lists, connected apps and destructive account changes open the site. Sign-out offers separate removal of local saves, drafts and downloads. Finish sign-out on Substack.

Cards can expand into stories. Page transitions respond to Back and sheets can be dragged down. A canceled gesture returns to the current view. Hold a category for its menu. Drag reorder handles or use their accessible move actions. Pinch a photo or double-tap to toggle zoom. Drag to pan while enlarged or pull vertically at normal size to dismiss. Save a loaded image to Pictures on Android 10 or later or choose a file on Android 8 or 9. Sharing uses Android's chooser. Exported files are outside the reader's private storage.

Tab changes select the destination immediately. A quick return before the browser leaves the previous page rechecks that page and its account. A later tap can replace a queued read. Chat and Activity require an intentional visit because opening either can mark items read.

Back closes the top editor, sheet or detail before leaving a tab. Unsaved work can prompt first. Returning from a podcast subpage leads back to Podcasts when there is no earlier destination. Back from the Podcasts root can return Home. A restored obsolete podcast route falls back to Home. Motion respects the Android animation setting. The reader tries to restore the previous item and offset, but a changed list can move the item.
