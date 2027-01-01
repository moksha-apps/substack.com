# Substack interaction priorities

These are the 120 journeys in the December 28 design. Rank reflects expected use and the cost of a failed step. No usage data was collected. Keep working flows in the list so each change can be checked against them. The [delivery checklist](../TODO.md) tracks the gaps and [verification notes](verification.md) distinguish source coverage from phone results.

## Repair order

1. Protect the active reader. Open Inbox, tap a story and go Back. Repeat while switching to Podcasts and Home before the first list arrives. Keep the selected tab and scroll position stable. Only the last requested page may publish data. Hide private rows and drafts immediately on loss of account proof.
2. Check every tap on a Note and its embedded article. The outer text, picture, byline, Save and discussion must belong to the intended item. Keep supported Substack links in the reader. Test a return through an article, a thread and a filtered search.
3. Make Search respond to the latest input. Exercise a query, a replacement and the original query again. Withdraw outdated results immediately. Test Clear, a keyboard dismissal and Back with a pending request.
4. Keep common actions close to the reader. Verify share, local Save, reply and draft review individually. Require an exact account, destination and result for a website change. Keep the draft and offer review when the site cannot confirm an outcome.
5. Check playback and interruptions. Test one episode across tab changes, a pause while loading and a return from an outside page. Verify no unexpected audio, duplicate submissions or late navigation. Compare the same interaction on the original and updated Dev builds.

## P0. Everyday reading and interaction

| Flow | User goal |
| --- | --- |
| 4.1 | Read what's new |
| 5.9 | Read an article |
| 2.1 | Switch feeds |
| 2.4 | Read a note and its replies |
| 5.19 | Read and sort comments |
| 3.3 | Search Substack |
| 4.5 | Search the inbox |
| 5.16 | Follow a link and keep the post |
| 2.10 | Like a note |
| 2.9 | Reply to a note |
| 5.20 | Write a comment |
| 5.17 | Like, restack and share a post |
| 2.13 | Share a note |
| 7.1 | Save a post to categories |
| 7.5 | Browse and sort saved posts |
| 7.4 | Remove a saved post |
| 6.3 | Play an episode |
| 6.1 | Find a podcast |
| 2.2 | See new notes |
| 4.2 | Act on one post |
| 9.1 | Catch up on activity |
| 8.2 | Send a message |
| 10.2 | Write and post a note |
| 10.6 | Save a note as a draft |
| 1.1 | Sign in with an email code |

## P1. Frequent choices and recovery

| Flow | User goal |
| --- | --- |
| 2.5 | Sort replies |
| 2.6 | Look at a photo and save it |
| 2.7 | Watch a video note |
| 2.11 | Restack a note |
| 2.12 | See who reacted |
| 2.14 | Send something as a message |
| 2.16 | Use the menu on someone's note |
| 3.1 | Browse by topic |
| 3.4 | Filter post results |
| 3.5 | Clear recent searches |
| 4.3 | Change what the inbox shows |
| 4.4 | Mark everything as read |
| 4.6 | Look after your subscriptions |
| 5.1 | Browse a publication |
| 5.2 | Search inside a publication |
| 5.10 | Listen to an article |
| 5.11 | Change how text looks |
| 5.12 | Move around inside a post |
| 5.13 | Keep a post offline |
| 5.14 | Open the original page or copy the link |
| 5.15 | Quote from a post |
| 5.18 | See who reacted to a post |
| 5.21 | Act on a comment |
| 6.7 | Arrange what plays next |
| 6.8 | Act on an episode |
| 7.2 | Make a category |
| 7.3 | Add or change a note on a saved post |
| 7.9 | Act on one saved post |
| 7.11 | Search saved posts |
| 8.1 | Start a direct message |
| 8.9 | Search chats |
| 10.7 | Work with drafts |
| 11.6 | Follow, unfollow or message someone |
| 11.7 | Use someone's profile options, or search their posts |
| 1.2 | Sign in with a password |
| 1.3 | Sign in with the link in the email |
| 1.5 | Look around without an account |

## P2. Occasional use and preferences

| Flow | User goal |
| --- | --- |
| 1.4 | Set up the first time |
| 2.3 | Find people to follow |
| 2.8 | Vote in a poll |
| 2.15 | Save a note as an image |
| 2.20 | Manage your own note |
| 3.2 | Browse the lists |
| 5.3 | Share a publication or give a subscription |
| 5.4 | Subscribe for free |
| 5.6 | Manage a subscription |
| 5.8 | Use a publication's options |
| 6.2 | Order a show's episodes |
| 6.4 | Change the speed |
| 6.5 | Set a sleep timer |
| 6.6 | Read along |
| 6.9 | Download episodes and tidy them |
| 7.6 | Look after one category |
| 7.7 | Reorder categories |
| 7.8 | Delete a category |
| 7.10 | Work on several saved posts |
| 7.12 | Bring over what you saved on Substack |
| 7.15 | Deal with a saved post that is gone from Substack |
| 8.3 | Attach something |
| 8.5 | React to or act on a message |
| 8.7 | Manage a conversation |
| 8.8 | Answer a message request |
| 8.10 | Take part in a subscriber chat |
| 9.2 | Turn phone alerts back on |
| 10.3 | Add a poll |
| 10.4 | Choose who can reply |
| 10.5 | Schedule a note |
| 10.9 | Write an article |
| 11.1 | Edit your profile |
| 11.2 | Share a profile |
| 11.3 | Use your profile's options |
| 11.4 | Search your own posts |
| 11.5 | See followers and following |
| 12.1 | Find a setting |
| 12.4 | Free up space |
| 12.5 | Check whether the site has changed |
| 12.6 | Sign out |

## P3. Specialized actions and account administration

| Flow | User goal |
| --- | --- |
| 2.17 | Check a note for AI text |
| 2.18 | Block someone |
| 2.19 | Report something |
| 5.5 | Go paid |
| 5.7 | Unsubscribe |
| 7.13 | Save a copy as a file, or bring one in |
| 7.14 | Delete everything saved |
| 8.4 | Send a voice message |
| 8.6 | Delete your own message |
| 8.11 | Set alerts for a subscriber chat, or leave it |
| 10.1 | Record or go live |
| 10.8 | Set up a publication |
| 10.10 | Check and prepare an article |
| 10.11 | Bring back an older version |
| 10.12 | Publish an article |
| 11.8 | Unmute or unblock |
| 12.2 | Change how you get in, or delete the account |
| 12.3 | Set quiet hours |
