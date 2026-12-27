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
| Comments, reactions and social actions | Comment opening and visible discussion. Site for replies, restack, save, react and follow | Verify changed targets and unknown outcomes without submitting. No native mutation parity claim. |
| Chat, activity, settings | Site | Opening an unread item may mark it read. Keep real messages, alerts and account changes untouched. |
| Writing and publishing | One native local article per verified owner, with title, 60,000-character body, debounced saves and manual handoff. Website handles publishing. | Verify reopening a synthetic draft when empty. Server revision reconciliation and attachment recovery remain open. Never publish or replace an existing draft. |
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
