# Substack website field guide

Problem ID: substack-android

Problem: Build a Substack Android client on Moksha

Spirit animal: 🐦 Bird

This guide distinguishes observed website behavior in December 2026 from what the [adapter](../page.ts) and [Android reader](../src/main/java/applet/) accept. Paths are patterns. Keep private content, account identifiers and signed addresses out of evidence. A visible button establishes neither authority to act nor a successful change.

## Account proof and visit effects

The phone showed one marked navigation element outside the content on Home, the owner's profile, Inbox, Podcasts and Chat. The observed menu was a labeled element with a navigation role. Article, search and Activity still need the same check. A desktop rail seen in an older session is insufficient.

The adapter requires exactly one `nav` or `[role="navigation"]` outside main content and articles, with links to at least three of Explore, Chat, Activity, Inbox and Podcasts. Normally a labeled relative profile link must identify one unambiguous profile. On the owner's profile root the current item can instead be a labeled anchor with an image and no address. It must be the only current page, have no competing profile link and agree with the session handle and page path. This exception does not extend to the Posts tab. A profile elsewhere on the page cannot prove ownership.

A return from the website can require another page load. The browser profile can remain signed in while native proof is missing. The observer checks navigation roles, profile links and account data independently of animation. A change to a heart's active marker or a class used to identify content triggers a read. Other class changes and inline visibility changes share a check for affected cards, tabs or controls. A Note body, attached post, timestamp and poll choice can appear or disappear while the rest of the card stays visible. Chat and Activity also track individual links inside the main list. The first check reads the content. Later checks with unchanged visibility skip extraction. Progress bar transforms and color changes alone skip the check.

Reading an article can send progress to Substack. Visiting Explore or following a link also makes site requests. Loading Chat or Activity can mark items read, even if no row opens. The reader asks once per owner for each section. Retry can visit Home to check the account before reopening it. Inbox read, archive and Home hide choices in the reader are local. Read marks recognize alternate numeric post paths. Archive and hide use the stored key.

The applet can request a Like change only on qualifying items. For a feed card, a unique `data-entity-key` and an independent permalink must identify the same Note or post. A publication URL needs a matching numeric post record. A single enabled Like button must belong to that card. A nested item, conflicting identifier or disagreement between the active marker and known state disqualifies it. The adapter binds a temporary identifier to that control on that visit. Replacement or movement cancels the request. An unqualified heart opens the original page.

A Note detail must have one visible permalink header with its own matching link. A reply also needs a matching comment identifier in that header's discussion. The underlying feed never counts. An article needs a unique body and its own post identifier or a header URL matched to that exact numeric post. The heart can belong to the article itself. A sibling action row in the same single-post viewer must also contain the identified Comment control. If the article repeats its action bar, the adapter can use one distinct header control in `.post-ufi`. It checks the full selector for uniqueness. A numeric Likes label requires an explicit pressed toggle and a matching account reaction. A comment's heart, conflicting IDs and multiple articles disable this path. On these layouts, a missing reaction plus a count requires an explicit unpressed marker. A class or count alone cannot enable a change.

[Likes](../src/main/java/applet/Likes.java) stores the owner's attempt before dispatch. It blocks another tap on that item until the result is known or reviewed. The in-app confirmation checks the item first. The final page guard verifies the account, route, same control, current direction and item again. A response must match the reaction endpoint, method, target, owner and dispatch window. The adapter checks for explicit success or refusal. A fresh matching read of that item's reaction can also settle the change. A status, class change or count alone cannot confirm a write. Check again reads the receipt. Review requires the same owner, live control and item. Inbox and Home can identify the same post by number during review. Dispatch still requires the exact address. Both operations leave the site unchanged.

If a damaged entry still names one item by its storage key, receipt target and address, only that item is blocked. An unreadable file or conflicting identity blocks all new Like requests for that owner. Affected hearts offer a deliberate visit to the original item for inspection. This never retries the change or clears the damaged record. The real response bodies and both directions still need authorized verification.

Other social writes open the site. The manifest still declares `prepareNote`, but the Java writer uses manual copy and paste. The reader can request `openComments` to reveal a discussion. It never takes a closed page, an empty editor or a changed count as proof of sending.

## Rankings and topic pages

The site listed 57 topics in the survey. [Topics](../src/main/java/applet/Topics.java) contains 34 built-ins. Both Explore strips use Culture. The site redirected `/home/category/<id>` to `/explore/category/<id>`. A topic's first tab reads visible Note cards. A hidden card must not reserve a key before a visible one.

The page path ends in `/rising`. The ranking API takes `trending`. For Culture the API rejected `rising` with HTTP 400 and returned 25 items for `trending` with HTTP 200. The first five matched the visible board in order. This sample says nothing about other topics. Bestsellers uses `paid`.

A page can embed a board without making a separate list request. The adapter ties a captured response to the visit, topic and ranking. [Ranking](../src/main/java/applet/Ranking.java) can make a separate public GET to `/api/v1/category/leaderboard/<id>/<kind>?page=0` for the first page. The request reveals the selected ranking to the host. The reader reuses recent results for up to ten minutes and allows a failed strip another attempt after a minute. Publication records in ranking items do not establish access to posts. An archive can supply post records separately. Check both the strip and full board on a phone.

## Finding a story

At 590 CSS pixels Home has Search, a profile button, a plus button and a feed selector. The bottom bar links Home, Subscriptions, Podcasts, Chat and Activity. The avatar opens a dialog with Settings, Support, Sign out, Get the app and policy links. At 1380 pixels a rail also exposes Explore, Create, profile and More. Global search and recommendations occupy a separate column. A reader that scans every link will mix recommendations into the feed.

For you opens a chooser with Following. A Note can contain text, media and a linked article with a different author. The byline opens a profile. The timestamp can link to /@handle/note/id. A preview instead opens a publication post. Do not substitute the first author link for either destination. Some timestamps lack a usable path. Treat those rows as unresolved. A Save button can belong to the embedded article. The nearest entity identifies which row owns a byline, text, image, poll or article link. The adapter uses a post's own canonical URL and numeric ID to connect its publication, subtitle and reading time to a preview. Conflicting URL claims disable that pairing. Hide note is a separate single action.

* The action row has Like, Comment, Restack and Share. Restack opens Restack, Restack with a note and View restacks. Opening the menu does not repost.
* Share offers Copy link, Send as message, Share to Notes, Facebook, Bluesky, X and Embed note. The overflow offers Copy link, Follow, Save, Save as image, Scan for AI text, Hide note, Mute, Block and Report. Keep moderation separate from reading.
* People to follow includes See all, dismiss and Follow. The right column has separate recommendation dismissal. Following a person and subscribing to a publication are separate decisions.
* The timestamp detail retained Note actions. Check reply eligibility and the parent before composing. Do not count a closed editor as proof of a reply.

## Library, search and discovery

Subscriptions at /inbox has All, Listen, Paid, Saved and History. /inbox/saved preserved that navigation. An empty library needs a site empty marker. Missing rows during hydration are inconclusive. Podcasts at /inbox/podcasts has For You, Latest, Saved, History, See all, Play and per-item options. Its Saved view has a different context. The bare `/podcasts` route is an advertising page without the account menu. Use `/inbox/podcasts` for the tab and Find an episode.

Explore at /explore includes New Bestsellers and topics such as science, culture, technology and fiction. A query at `/search/<encoded-query>` showed Top, Posts, Publications and People. Top included Note controls. Cancel a previous query when editing. Scope pagination to query and result type.

The signed-in profile offered Edit profile, an overflow, search, Posts, Replies, Likes and Create a note. A reads link used /@handle/reads. Other profiles can have different relationship controls. Follower lists, private reads, subscription management and recommendation editing need separate checks.

## Publication and article

A sampled publication used its own Substack subdomain. Its archive exposed Home, Notes, Archive, About, Search and Subscribe. Cards had individual comment counts, including zero. Preserve the publication host and path together. A custom domain needs its own trust decision.

A linked `/p/<slug>` rendered article.typography.newsletter-post.post containing .available-content and .body.markup. All three matched the same 54 paragraphs. Read one body exactly once. Keep the header and discussion separate. The article exposed counted Like and View comments buttons, Share, Likes, Restacks, Comments and Restacks tabs and individual comment likes. A count is not the viewer's reaction state.

Preserve paragraph order, inline emphasis, links, headings, lists, quotes, code, figures, captions and embeds. Never infer a complete article from a preview. Stop at access prompts. Check a paid account independently on the publication host. Cross-origin access, custom domains, audio narration, video fullscreen, nested replies and paywall variants need device evidence.

## Conversations, writing and settings

Chat at /chat has Search chats, New message, Collapse inbox, All, Direct, Subscriber Chats and Unread. Send message appears in the initial view. The applet's chooser follows identified threads visible to that account. Rows may arrive after the account check. A new visit needs an explicit retry. It rechecks the selected thread's unique address and name before opening its own draft. A missing recipient or message delivery requires the website. Verify the selected recipient or publication, membership and thread before sending. Do not infer delivery from clearing the input. Activity at /activity has All, Replies and Restacks. Check unread changes upon opening before promising read-state controls.

Create offered Note, Article, Video and Podcast. Create a note on the profile opened an editor with a prompt, Drafts, draft search, emoji, poll, scheduling, more options, Cancel and Post. Keep draft selection separate from a new Note. Check attachment processing, audience, scheduling timezone and discard warnings before publishing. The observed settings offered Start a Substack. A publication dashboard, approval roles, distribution, previews, paid settings and final publication have not been verified.

Settings at /settings offered profile editing, phone setup, publication setup, Light, Dark and Auto, explicit content filtering, video autoplay, management controls, email disablement and destructive actions for notes and the account. Native appearance should remain independent. Stop before changing recovery, credentials, paid plans or deleting data. No public posts, messages, transactions or destructive confirmations were sent during this survey.

## Follow-up probes

At 412 CSS pixels Plus opened the Note composer directly. The avatar image used a display name. That label is ambiguous and cannot prove identity. At desktop width the rail has a unique profile link beside Create. Check the rail on each route, separate from content links.

Create then Article opened `/publish/post/<id>` on a publication host. A blank editor already reported Saved. Opening an editor may create a draft. Exit left it alone. The toolbar offered Undo, Redo, Style, Bold, Italic, Strikethrough, Code, color, highlight, superscript and subscript, link, image, audio, video, quote, both list types, button, template and more. The header has Preview and Continue. There are title, subtitle, author and body areas, email header and footer, history, info and settings. No publication confirmation was attempted.

For the free sample the website's own progress request identified the numeric post. Both `/home/post/p-<id>` and `/inbox/post/<id>` on the main host rendered the same 54 body paragraphs as the publication. The inbox route also showed Saved. This proves one public article. Check the identity rail independently on both routes. Podcast cards linked to the first pattern. Never assume a Note ID is a post ID.

## Route checks at 1280 CSS pixels

The active rail destination can lose its href. Explore had no link to /explore and Activity had no link to /activity. The surrounding rail still had a single labeled profile link and other known navigation destinations. Never use the first profile in the document. The article overlay can put another set of controls ahead of the rail.

Home and the Top search view used data-entity-key with p- followed by digits for a post and c- followed by digits for a Note. A c- record containing a publication preview remains a Note. Explore also exposed entity cards, search suggestions and a rising bestseller link. Search People and Publications need distinct card readers. A list of entities alone does not cover those tabs.

Podcast artwork linked to `/home/post/p-<id>`. Some artwork links contained only a short duration. Look for the title on an enclosing card without crossing into another episode. Show and collection links used `/inbox/podcasts/show/<id>` and `/inbox/podcasts/see-all/<collection>`. The observed Saved screen said “You’re all caught up.” Activity said “You don’t have any activity yet.” An empty inbox without either signal should keep a website exit.

## Note discussion and filter routes

The desktop Home feed stayed mounted behind an open Note. The same timestamp appeared twice. The detail header had a class beginning with permalinkHeader and a FeedProseMirror body. The hash suffix on a class can change. Match the selected Note path in that header before reading replies from its parent. The sample held one original and 37 other text bodies. A separate list of keyed feed cards still existed behind the discussion.

The original timestamp used `/@handle/note/c-<id>`. Replies used `/profile/<id>-<slug>/note/c-<id>`. The profile anchor and the timestamp identify different destinations. A link inside the reply body can quote another Note. Skip it when locating the reply itself. The restacks count led to `/note/c-<id>/restacks`. The Like control had no aria-pressed value in this sample. Neither its presence nor a count establishes whether the reader liked the Note. No write was attempted.

Inbox buttons changed the route. All used /inbox, Listen used /inbox/media, Paid used /inbox/paid, Saved used /inbox/saved and History used /inbox/history. Listen and the podcast collection are separate destinations. Opening a collection does not establish playback.

Search kept the query in the path. Posts set searching=all_posts and exposed 12 links of the form `/home/post/p-<id>` without keyed feed cards in one sample. People used searching=profile, Publications used searching=publication and Podcasts used searching=podcast. The right column contained other Follow controls even after switching categories. A global scan of those controls would include recommendations. Check the selected result column and the current query parameter before accepting rows.

## Email confirmation on Android

The signed-out home page offered a password form inside a modal. Submitting the configured account details led to an email challenge with a focused code field. The text also mentioned a magic link. Keep the form open during verification. Reinstalling an APK can interrupt the challenge. Do not record its contents, use browser state from another client or infer a session from the completed password step.

## Search directories and author tabs

The sampled People, Publications and Podcasts queries each returned 20 result cards at desktop width. Within .reader2-page-body the direct anchor under a class containing searchResultRow- held the title on the first line and descriptive text below it. The fixed sidebar also contained Follow buttons. Never select a person by collecting those buttons. The reader deduplicates by origin and path. Supported lists start with 24 rows and can expand to 120 within the document budget. It excludes unknown path shapes, including publication landing pages below the host root.

People linked to /@handle on the main host. Publication links used their own host root. Podcast targets included /podcast and `/s/<slug>/podcast`. Subscribing to a show and playing one episode are different operations.

One author page offered Subscribe, Message, a reads link and four tabs. Activity used /@handle. Posts, Replies and Likes added /posts, /replies and /likes. Match the selected tab using aria-selected. Activity, Replies and Likes had keyed entities. Posts used a.reader2-inbox-post and linked to `/@handle/p-<digits>`. Preserve the numeric post key when opening the main reader. The same direct post links work in article text. Resolve numeric profile bylines only when one handle in the current account's records names that ID. Never derive a handle from a display name. A c- key still needs a matching Note link. A missing link can omit a reply. Full profile opens the site's author page for relationship and messaging controls.

## Inbox cards and playback

Inbox also used a.reader2-inbox-post with publication links to `/p/<slug>` and tracking parameters. Compare origin and path with canonical_url in the site's own Inbox responses. The browser loaded /api/vn/inbox/top. The applet reads the document's initial post metadata before scanning links. It also observes GET responses and uses matching post IDs for the main reader. Without a match it offers the publication link in a separate session. Never infer access from the presence of a card.

Paid and Saved showed “You’re all caught up.” Podcast Latest, Saved and History used /inbox/podcasts/latest, /inbox/podcasts/saved and /inbox/podcasts/history. Saved showed “Nothing saved yet”. Latest explained that episodes come from subscribed shows. A podcast can contain video. The empty Paid podcast view was observed separately. Populated Paid rows remain unverified. The reader opens uncertain or populated Paid lists on Substack.

## Article overlays

The sampled `/home/post/p-<digits>` opened an overlay with a class containing modalViewer-. Its overflow menu had Save with a bookmark icon and the S shortcut. Saving changed that entry to Unsave with a checked bookmark. Unsave returned the original Save entry. Do not infer this state from an unrelated bookmark on the page.

One Comment button in the article overlay opened .comments-page without leaving the article path. Each .comment contained its own .comment-content, .comment-body and a numbered anchor. Count parent comments to indent replies. The preview limits indentation to three levels, text to 1,200 characters per row and rows to 40. Stop after reaching the 18,000 character budget. Skip the preview if the combined document exceeds the adapter's byte budget. A missing preview does not mean the article has no comments.

## Composer handoff

At desktop width use Create, then Note. Other menu choices included Article, Video, Podcast, Live and Recording studio. The editable ProseMirror area can use separate paragraphs for individual lines and a placeholder break for an empty line. Reading innerText can introduce additional blank lines. A paragraph comparison once helped distinguish blank lines in the editor. Cancel can offer Save to Drafts. The local copy and website draft are independent. These editor observations describe an earlier transfer path. Today the writer pastes the text and checks the result on the website.

## Reads, notifications and settings

The sampled `/@handle/reads` page kept the original profile behind a second panel. Only the selected Subscriptions tab identified the panel to read. Its body contained publication anchors alongside subscription buttons. Read the anchor text and external host separately from the button. Do not infer that the viewer subscribes to the same publications. The reader deduplicates publication hosts within the requested row limit.

Activity kept /activity when changing tabs. All, Replies and Restacks used role=tab and changed aria-selected. Each had its own empty message. Replies includes mentions. A URL alone cannot restore a selected tab here. The sample did not contain a notification to open. The reader filters loaded events and can group likes. The unread signal supports a dot, with no numeric total.

Settings grouped subscriptions, marketing, notifications, content preferences, muted and blocked accounts, interests, content types, privacy, cookies, security and connected apps. Multiple controls had the same Manage label. Match their surrounding section before interacting. A later phone visit showed only an email verification prompt. Available controls depend on account state. No setting changes were made.

## Public recordings and offline copies

[Access](../src/main/java/applet/Access.java) needs a post for everyone and a matching publication explicitly marked as open to non-invitees. The post and publication identifiers must agree in the same answer. Missing or conflicting evidence cannot authorize public playback. A landing link, an old public flag or an accessible title alone cannot authorize an offline copy. Earlier unmarked copies need current account proof. Do not retain private feed links.

A free recording needs an unambiguous upload belonging to the post. Paid, preview-only and unknown recordings stay out of native streaming and downloads. Public media requests go directly to the host without the browser's account cookies. The host can see which recording was requested. The observed redirect was HTTP 307. The reader accepts 301, 302, 303, 307 or 308 to the expected HTTPS CDN path for that post and upload ending in `transcoded.mp3`. It checks the five expected fields for uniqueness, form, matching post, podcast relationship and future expiry. The temporary address is for that request only.

[Stream](../src/main/java/applet/Stream.java) checks length, encoding and byte ranges. Reconnecting requires the same strong entity tag and size. For each 128 KiB starting part it allows ten attempts of up to two requests each. The first three attempts need no spacing. Later attempts wait ten seconds from the last request for that part. Separate parts have separate limits. [Downloads](../src/main/java/applet/Downloads.java) limits an episode to 600 MiB and budgets 100 MiB of spare space.

Audio in the main browser is disabled in [Playback](../src/main/java/applet/Playback.java). Navigation there waits for confirmed mute. Unsupported recordings offer a separate session that can require sign-in. Earlier observations of video controls describe earlier builds. The current phone player and reading voice are separate. See [verification](verification.md) for the builds on which sound was heard.
