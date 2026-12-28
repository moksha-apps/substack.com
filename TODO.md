# Substack tasks

Use the matching sections of the [product specification](SPEC.md) for scope. An unmarked task can still need assessment.

## 1. Sign-in and first use

- [x] ✅ On a Samsung phone with WebView, confirm the Dev welcome screen offers "Sign in on substack.com" and "Look around first".
- [ ] Sign in with an email code.
- [ ] Sign in with a password.
- [ ] Sign in with the link in the email.
- [x] ✅ Offer optional interests, discovery and phone alerts after proof.
- [x] ✅ Open Explore on Substack from the signed-out welcome screen.
- [x] ✅ Open Explore as a guest, return with Back and reach the email and password choices.
- [x] ✅ Keep Moksha Settings available during startup and recovery.
- [x] ✅ Start with the Moksha theme and remember Classic Light or Classic Dark when selected.
- [ ] Check the active GeckoView browser with a compatible companion already installed. The standalone APK contains the trust file.

## 2. Notes and Home

- [ ] ⚠️ Home opens the website selector for Following. Confirm the selected feed when returning.
- [x] ✅ Announce new rows while scrolled and reveal them on request.
- [ ] Find people to follow.
- [x] ✅ Read a note and its replies.
- [x] ✅ Sort dated Note replies and return to the original order.
- [x] ✅ Preview a loaded public photo and save the displayed resolution as a PNG.
- [ ] Watch a video note.
- [x] ✅ Preview recognized poll choices and open the original Note for a decision.
- [ ] Verify eligibility, voting and results on Substack.
- [x] ✅ Keep a private reply per Note and review the original before pasting.
- [x] ✅ Keep a private draft for each linked reply and honor explicit reply restrictions.
- [ ] Verify reply permissions and confirmation on Substack.
- [ ] Like a note.
- [ ] Restack a note.
- [ ] See who reacted.
- [x] ✅ Share a note.
- [ ] Send something as a message.
- [x] ✅ Preview a Note excerpt with attribution and export a PNG.
- [ ] Use the menu on someone's note.
- [ ] Check a note for AI text.
- [ ] Block someone.
- [ ] Report something.
- [ ] Manage your own note.

## 3. Explore and search

- [x] ✅ Open recognized topic links in their original order.
- [ ] Check topic discovery against the current Explore markup.
- [ ] Browse the lists.
- [x] ✅ Search Substack.
- [x] ✅ Search loaded posts and sort dated results. Filter Top to show Notes.
- [x] ✅ Keep separate in-memory positions for Top and Notes.
- [ ] Verify filter position after loading more results.
- [x] ✅ Clear recent searches.

## 4. Subscription inbox

- [x] ✅ Read what's new.
- [x] ✅ Show explicit paid and reading-time labels. Group History by read date when supplied and label missing dates.
- [ ] Check live History timestamps and non-English Inbox metadata.
- [x] ✅ Archive, restore or change read status on this phone with Undo.
- [x] ✅ Change what the inbox shows.
- [x] ✅ Confirm marking the loaded list read on this phone.
- [ ] Verify bulk read and archive on Substack. Local marks never change the site.
- [x] ✅ Search the inbox.
- [x] ✅ Open the verified reader’s subscription list and hand plan changes to Substack Settings.
- [ ] Verify populated subscription controls and current plan details.

## 5. Publications and reading

- [x] ✅ Open and share a publication by host. Offer archive, search, About and subscription options for hosted publications in a separate session.
- [ ] Verify hosted archive queries and custom domain options on the website.
- [ ] Give a subscription.
- [ ] Subscribe for free.
- [ ] Go paid.
- [ ] Manage a subscription.
- [ ] Unsubscribe.
- [ ] Use a publication's options.
- [x] ✅ Read an article.
- [ ] Listen to an article.
- [x] ✅ Change how text looks.
- [x] ✅ Move around inside a post.
- [x] ✅ Offer an offline text file for visible articles with a matching public access marker. Include the source and omit comments and media.
- [ ] Verify the public marker and file picker on real articles. Keep paid, ambiguous and truncated content out of offline files.
- [x] ✅ Open the original page or copy the link.
- [x] ✅ Share selected text with its source link.
- [x] ✅ Preview and save selected text as a quote image.
- [ ] Check image sharing and quote restacks.
- [ ] Follow a link and keep the post.
- [ ] Like, restack and share a post.
- [ ] See who reacted to a post.
- [x] ✅ Read and sort comments.
- [x] ✅ Draft a top-level comment on each article.
- [ ] Check website submission and duplicate detection.
- [ ] Act on a comment.

## 6. Podcasts

- [x] ✅ Find a podcast.
- [x] ✅ Order a show's episodes.
- [ ] Play an episode.
- [x] ✅ Change the speed of a single recognized website player.
- [x] ✅ Set a foreground pause timer.
- [x] ✅ Follow active caption cues when a text track is available.
- [ ] Verify episode transcripts without a caption track.
- [x] ✅ Order a private queue and choose the next episode.
- [x] ✅ Offer foreground Play all for loaded audio and the phone queue. Count recognized durations. Advance only after the bound episode ends.
- [ ] Check continuous playback, browser gesture requirements and background restrictions on a device.
- [ ] Act on an episode.
- [ ] Download episodes and tidy them.

## 7. Saved on this phone

The local file holds up to 500 excerpts of 4,000 characters each and 48 categories per verified owner. Test the file picker, interrupted writes, selection and Undo with synthetic data on a device.

- [x] ✅ Save a post to categories.
- [x] ✅ Make a category.
- [x] ✅ Add or change a note on a saved post.
- [x] ✅ Remove a saved post.
- [x] ✅ Browse and sort saved posts.
- [x] ✅ Look after one category.
- [x] ✅ Reorder categories.
- [x] ✅ Delete a category.
- [x] ✅ Act on one saved post.
- [x] ✅ Work on several saved posts.
- [x] ✅ Search saved posts.
- [x] ✅ Copy up to eight excerpts per frame from the website's loaded Saved list. Show separate counts for new saves, duplicates, unavailable entries and items skipped because the phone library is full.
- [x] ✅ Request a local save for new excerpts when copying finishes or the reader taps Stop.
- [x] ✅ In a host test, reload a partially copied library and copy the same list again. Skip duplicates, preserve existing notes and add new excerpts to the selected category.
- [ ] On Android, tap Stop between batches, reopen the library and copy again. Check that partial results survive and the website's list stays unchanged.
- [ ] Verify the launch prompt and copy saves across multiple pages of a populated website library.
- [x] ✅ Save a copy as a file, or bring one in.
- [x] ✅ Delete everything saved.
- [x] ✅ Deal with a saved post that is gone from Substack.

## 8. Conversations

- [x] ✅ Keep an owner-specific private message draft for a recognized thread. Review the same thread on Substack.
- [ ] Verify the New message and request controls on a populated account.
- [ ] Send a message.
- [ ] Attach something.
- [ ] ⚠️ Leave voice recording unavailable until both the website and browser support microphone access.
- [ ] React to or act on a message.
- [ ] Delete your own message.
- [ ] Manage a conversation.
- [ ] Answer a message request.
- [x] ✅ Search loaded chat titles.
- [ ] Verify Direct and Subscriber metadata on a populated list.
- [ ] Take part in a subscriber chat.
- [ ] Set alerts for a subscriber chat, or leave it.

## 9. Activity

- [x] ✅ Filter loaded notifications by action and open the original after consent.
- [x] ✅ Show a badge for explicit unread markers, group new activity and combine likes on the same item. Include mentions in Replies.
- [ ] Verify a populated account and non-English notification labels.
- [x] ✅ Open Android notification settings.
- [ ] Verify delivery of an alert.

## 10. Writing and publishing

- [ ] Record or go live.
- [ ] Write and post a note.
- [x] ✅ Direct the writer to Create and Note for poll, audience and scheduling choices.
- [ ] Check poll creation on the website.
- [ ] Choose who can reply.
- [ ] Schedule a note.
- [x] ✅ Keep a private Note while typing and review the transfer on Substack.
- [ ] Manage Note drafts and scheduled posts on Substack.
- [ ] Set up a publication.
- [x] ✅ List up to five private articles per verified account, most recently edited first. Search titles, subtitles, visible body text and email text on this phone.
- [x] ✅ Edit a title, subtitle and body. Count preview words and estimate reading time without counting formatting markers or link addresses.
- [x] ✅ Preview the current draft or a saved version in Web, Email and Phone layouts. Style three heading levels, bold and italic text, quotes, bullets, code and link labels without opening links.
- [x] ✅ Save an email header and footer with each local version. Show them only in the Email preview.
- [x] ✅ Offer up to five saved versions per draft and ask before replacing the current text.
- [x] ✅ Explain manual copying and publishing choices before opening Substack. Keep the article on this phone.
- [ ] On Android, filter the list, open the matching draft and check all three previews with large text. Return to the cursor and restore a version with different email text.
- [ ] Interrupt a save, change accounts and reopen the original draft. Check recovery, isolation and the handoff after a failed save.
- [ ] Verify coauthors, rich text, media, polls, templates, paywalls and subscription or share buttons in the publication editor.
- [ ] Verify the description, address, cover, section, tags and comments on Substack. Check audience, delivery, schedule, test email and recipient count before sending.
- [ ] Publish an article.

## 11. People

- [ ] Edit your profile.
- [x] ✅ Share a profile.
- [ ] Use your profile's options.
- [x] ✅ Search your own posts.
- [ ] See followers and following.
- [ ] Follow, unfollow or message someone.
- [ ] Use someone's profile options, or search their posts.
- [ ] Unmute or unblock.

## 12. Settings

- [x] ✅ Search setting names and keywords on the phone without loading Substack. Match words in any order and ignore case.
- [x] ✅ Match "Settings on Substack" for account, content and privacy keywords. Filter the site list to recognized, visible headings after account verification.
- [ ] On Android, check that the keyboard leaves matching settings reachable. Try an unmatched query, clear it and open a result.
- [ ] Verify that a signed-in reader can open the intended section on Substack and that losing account proof hides its headings.
- [ ] Keep sign-in, device management, account and Note deletion, cookies, payments, publication administration and connected apps on Substack.
- [x] ✅ Show the size of the in-memory image cache and offer "Clear cache" when it contains images.
- [ ] On Android, clear the cache while images are loading. Check that visible images stay in place, requests can finish and drafts, saves and exported files remain intact.
- [ ] Detect changes that break the reader. The "Check site" button currently reloads the page.
- [ ] Check that private podcast feed URLs stay hidden.
- [x] ✅ Package three weights of Zen Maru Gothic, IBM Plex Mono and both font license notices in the Dev APK.
- [ ] Make licenses readable in the app. Verify the app description, version and Terms link.
- [ ] Verify sign-out on Substack and the return to the signed-out reader.

## Interaction and library details

- [x] ✅ Resolve the intended single-account experience against existing browser slots.
- [ ] Keep local drafts and viewing state attached to the correct owner.
- [x] ✅ Undo hiding Home items, phone Inbox changes and removing saves.
- [ ] Verify Undo for relationship changes on Substack.
- [ ] Check the audience and delivery options before final publication.
- [ ] Keep a draft if confirmation fails and do not infer payment or publication from a dismissed site page.
- [x] ✅ Allow one searchable private note of up to 1,000 characters per item.
- [x] ✅ Offer six category colors and reject duplicate names regardless of case.
- [x] ✅ Choose an import category and opt into a prompt before opening Saved at launch.
- [x] ✅ Export a readable web page, a CSV table or a restorable backup through the system file picker. Let the owner omit notes.
- [x] ✅ Keep notes off the website.
- [x] ✅ Distinguish removing category membership from removing a saved item.
- [x] ✅ Confirm the scope and irreversible loss before clearing the library.

## Preferences

- [ ] Set post alerts by publication, replies, mentions, likes, restacks, followers, messages, subscriber chats, quiet hours and independent email controls including digest and opt-out.
- [ ] Choose interests, explicit content filtering, Home formats and video network policy.
- [ ] Manage read and like visibility, AI training preference and permitted message senders.
- [x] ✅ Remember text size, line spacing and the choice to keep the screen awake on this phone.
- [x] ✅ Offer a local switch to hide totals for grouped like notifications and loaded comments and replies. Substack privacy settings stay unchanged.
- [ ] On Android, toggle counts, reopen Activity and a comment thread, then check the preference after restarting.
- [ ] Check playback speed and captions across episodes.
- [ ] Offer automatic downloads over Wi-Fi.
- [ ] Manage downloaded audio, offline reading files and phone saves separately from temporary images.
- [x] ✅ Configure category prompts and defaults.

## Recovery and decisions

- [ ] Distinguish slow, offline, failed and genuinely empty feeds, search, subscriptions, audio, chat, activity, profiles and saved libraries.
- [ ] Handle inaccessible publications, missing authors, expired sessions and changed pages.
- [ ] Verify account scope, reply confirmation, posting, payment, scheduling, playback, deletion and limits.
- [ ] Preserve unsent work and check for an existing reply before any retry.
- [ ] Resolve subscription versus follow buttons, local versus site saves, quote-image feedback, subscriber destinations, older message ownership and populated blocked lists.
- [ ] Define schedule cancellation, article settings return, consistent draft counts, backup restoration, automatic reply checks and reorder handles.

## Remaining verification

- [x] ✅ Render the app's welcome, article and search views with sample text in Layoutlib.
- [ ] On a phone, check the welcome artwork, greeting and text wrapping at large text sizes in all three themes. Check Moksha's bundled fonts, the Classic themes' system fonts and the article's serif text.
- [ ] Exercise two signed-in owners, lost proof and interrupted profile deletion. Confirm no stale private rows or draft text cross the account boundary.
- [ ] Check partial lists, filters, repeated queries, paging and a populated paid library where authorized. Verify external publication exits and consent before opening unread conversations.
- [ ] Reorder the feed and recreate a long article with missing blocks. Compare exact reading offsets, an article with a lead image and Back to the original Inbox row.
- [x] ✅ Check synthetic Note transfers against an occupied editor, changed owner, expired request and duplicate receipt. Stop at review.
- [ ] Simulate a save failure and lost transfer reply on a device. Preserve the local text and require manual confirmation before publication.
- [ ] Check foreground video placement, seeking, focus loss and headphone removal. Verify actual silence and pause independently of the browser mute indicator.
- [ ] Repeat the [reader frame measurements](docs/verification.md#final-reader-follow-up) with comparable content. Report deadline misses separately from time to first text.
