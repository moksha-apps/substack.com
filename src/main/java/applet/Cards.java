package applet;

import android.graphics.Color;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.view.ViewCompat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import org.json.JSONArray;
import org.json.JSONObject;

/** One view for each kind of row: notes, posts, episodes, people, chats, activity and replies. */
final class Cards {
    private final Reader reader;
    private final MainActivity app;

    Cards(Reader reader, MainActivity app) {
        this.reader = reader;
        this.app = app;
    }

    /** Returns the old view when nothing it shows has changed, so a scroll or a refresh costs little. */
    View card(JSONObject row, View convert, int index) {
        Shown sign = sign(row, index);
        String heading = sign.heading;
        View picks = reader.picksBefore(index);
        if (convert != null && sign.equals(convert.getTag()) && (picks == null || picks.getParent() == convert)) return convert;
        Kit kit = reader.kit;
        LinearLayout box = kit.column();
        box.setTag(sign);
        if (picks != null) box.addView(Reader.loose(picks), -1, -2);
        if (!heading.isEmpty()) box.addView(kit.eyebrow(heading));
        View body = sign.away ? away(row) : switch (row.optString("kind")) {
            case "accountLink" -> reader.destination.equals("/activity") ? activity(row) : chat(row);
            case "directory" -> directory(row);
            case "publication" -> publication(row);
            case "post", "episode" -> post(row);
            case "reply" -> reply(row);
            default -> note(row);
        };
        box.addView(body, -1, -2);
        box.addView(kit.hairline());
        return box;
    }

    /** Stands in the place of a row that was hidden a moment ago. */
    private View away(JSONObject row) {
        String link = Shelf.link(row);
        LinearLayout line = reader.kit.banner("eyeoff", ("note".equals(row.optString("kind")) ? "Note" : "Post") + " hidden on this phone.", "Undo",
            () -> reader.hide(link, false));
        line.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        return line;
    }

    /** What a card was drawn from. JSON objects are equal only to themselves. */
    private record Shown(JSONObject row, String heading, Kit kit, boolean read, String heard, boolean quiet, boolean yours,
        boolean picks, boolean away) { }

    /** A row that Substack sent again unchanged is the same object, so nothing has to be written out to compare it. */
    private Shown sign(JSONObject row, int index) {
        return new Shown(row, heading(row, index), reader.kit, reader.inbox() && reader.isRead(row), reader.heard(row), reader.hideCounts(),
            "directory".equals(row.optString("kind")) && reader.places.yours(Publication.from(row.optString("target"))) != null,
            reader.picksBefore(index) != null, reader.putAway(row));
    }

    /** Whether this card would look different if it were drawn now. */
    boolean stale(View card, JSONObject row, int index) { return card.getTag() instanceof Shown sign && !sign.equals(sign(row, index)); }

    private String heading(JSONObject row, int index) {
        if (index < 0) return "";
        JSONObject before = index > 0 ? reader.visibleRows.optJSONObject(index - 1) : null;
        if (reader.destination.equals("/inbox/history") || reader.destination.equals("/inbox/podcasts/history")) {
            String day = day(row);
            return before != null && day.equals(day(before)) ? "" : day;
        }
        if (reader.subscriptions()) {
            String plan = Reader.plan(row);
            if (before != null && Reader.plan(before).equals(plan) || before == null && plan.isEmpty()) return "";
            if (plan.isEmpty()) return "Other subscriptions";
            int count = 0;
            for (int i = 0; i < reader.visibleRows.length(); i++) if (plan.equals(Reader.plan(reader.visibleRows.optJSONObject(i)))) count++;
            return plan + (reader.page != null && reader.page.optBoolean("more") ? "" : ", " + count);
        }
        if (reader.destination.equals("/inbox/podcasts") && "episode".equals(row.optString("kind"))) {
            return index == reader.begun ? "New episodes" : index == 0 ? "Carry on" : "";
        }
        if (reader.destination.equals("/activity") && reader.visibleRows.length() > 0 && reader.visibleRows.optJSONObject(0).optBoolean("unread")) {
            boolean unread = row.optBoolean("unread");
            return before == null || before.optBoolean("unread") != unread ? unread ? "New" : "Earlier" : "";
        }
        return "";
    }

    private static String day(JSONObject row) {
        long time = row.optLong("readAt");
        if (time <= 0) return "";
        java.time.LocalDate day = java.time.Instant.ofEpochMilli(time).atZone(java.time.ZoneId.systemDefault()).toLocalDate();
        java.time.LocalDate today = java.time.LocalDate.now();
        if (day.equals(today)) return "Today";
        if (day.equals(today.minusDays(1))) return "Yesterday";
        return day.format(java.time.format.DateTimeFormatter.ofPattern(day.getYear() == today.getYear() ? "EEEE d MMMM" : "d MMMM yyyy"));
    }

    // Shared pieces

    /** A round face or a square publication mark. The initial shows until the picture arrives. */
    FrameLayout face(String src, String name, int size, boolean person) {
        Kit kit = reader.kit;
        FrameLayout box = new FrameLayout(app);
        box.setBackground(kit.shape(kit.p.fog, person ? size / 2d : 3));
        box.setClipToOutline(true);
        box.addView(kit.avatar(name, size, person), new FrameLayout.LayoutParams(kit.dp(size), kit.dp(size)));
        if (src != null && !src.isBlank()) {
            ImageView photo = new ImageView(app);
            photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
            reader.artwork.bind(photo, src, kit.dp(size));
            box.addView(photo, -1, -1);
        }
        box.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        box.setLayoutParams(new LinearLayout.LayoutParams(kit.dp(size), kit.dp(size)));
        return box;
    }

    ImageView picture(String src, String alt, double radius, int edge) {
        ImageView view = new ImageView(app);
        view.setBackground(reader.kit.shape(reader.kit.p.fog, radius));
        view.setClipToOutline(true);
        view.setScaleType(ImageView.ScaleType.CENTER_CROP);
        view.setContentDescription(alt);
        if (src != null && !src.isEmpty()) reader.artwork.bind(view, src, edge);
        return view;
    }

    private ViewGroup.MarginLayoutParams end(int width, int height, int gap) {
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(reader.kit.dp(width), reader.kit.dp(height));
        at.setMarginStart(reader.kit.dp(gap));
        return at;
    }

    void openPerson(JSONObject row, View from) {
        String path = row.optString("profile");
        if (MainActivity.isProfile(path)) { reader.travel(from); app.navigate(path); }
        else if (path.matches("/profile/[0-9]+-[a-zA-Z0-9_-]+")) app.site(path);
    }

    /** A publication's name, unless it only says the author's name again. */
    static String besides(String author, String pub) { return pub.strip().equalsIgnoreCase(author.strip()) ? "" : pub; }

    static String join(String... parts) {
        List<String> words = new ArrayList<>();
        for (String part : parts) if (part != null && !part.isBlank()) words.add(part.trim());
        return String.join(" · ", words);
    }

    static String minutes(int value) { return value < 60 ? value + " min" : value / 60 + " hr" + (value % 60 == 0 ? "" : " " + value % 60 + " min"); }

    // Notes

    private View note(JSONObject row) {
        Kit kit = reader.kit;
        LinearLayout line = kit.row();
        line.setGravity(android.view.Gravity.TOP);
        line.setPadding(kit.dp(16), kit.dp(14), kit.dp(4), kit.dp(4));
        String author = row.optString("author");
        View face = face(row.optString("avatar"), author, 40, true);
        face.setOnClickListener(v -> { if (!Panel.left(v)) openPerson(row, face); });
        line.addView(face);
        LinearLayout words = kit.column();
        words.setPadding(kit.dp(12), 0, 0, 0);
        words.addView(byline(row, face, author, join(besides(author, row.optString("pub")), row.optString("when")), () -> reader.rowMenu(row)));
        String text = row.optString("text");
        if (!text.isBlank()) {
            TextView body = kit.text(text, 15.5f, 400, kit.p.ink);
            body.setLineSpacing(0, 1.32f);
            body.setPadding(0, kit.dp(3), kit.dp(12), kit.dp(8));
            words.addView(clip(body, 11));
        }
        boolean linked = !row.optString("article").isEmpty();
        if (!linked || row.optBoolean("video")) media(words, row, 12);
        if (linked) attachment(words, row);
        JSONArray choices = row.optJSONArray("choices");
        if (choices != null && choices.length() > 0) {
            View poll = reader.story.poll(choices, row.optBoolean("ended"), () -> open(row, null));
            poll.setPadding(0, kit.dp(4), kit.dp(12), kit.dp(4));
            words.addView(poll);
        }
        else if (row.optBoolean("poll")) {
            TextView poll = kit.button("See the poll", "poll", Kit.Look.OUTLINED, true, () -> open(row, null));
            LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-2, -2);
            at.bottomMargin = kit.dp(8);
            words.addView(poll, at);
        }
        words.addView(row.optBoolean("elsewhere") ? totals(row) : actions(row, true));
        line.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        press(line, row);
        return line;
    }

    /** Counts without buttons, for a note that Substack's own page is not showing. */
    View totals(JSONObject row) {
        Kit kit = reader.kit;
        String likes = amount(row.optInt("likes")), replies = amount(row.optInt("comments")), restacks = amount(row.optInt("restacks"));
        TextView line = kit.text(reader.hideCounts() ? "" : join(likes.isEmpty() ? "" : likes + (likes.equals("1") ? " like" : " likes"),
            replies.isEmpty() ? "" : replies + (replies.equals("1") ? " reply" : " replies"),
            restacks.isEmpty() ? "" : restacks + (restacks.equals("1") ? " restack" : " restacks")), 13, 400, kit.p.muted);
        line.setPadding(0, 0, kit.dp(12), kit.dp(12));
        return line;
    }

    /** Long notes keep a steady height in the feed. The rest is one tap away. */
    private View clip(TextView body, int lines) {
        body.setMaxLines(lines);
        body.setEllipsize(TextUtils.TruncateAt.END);
        return body;
    }

    private View byline(JSONObject row, View face, String author, String about, Runnable menu) {
        Kit kit = reader.kit;
        LinearLayout top = kit.row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout names = kit.column();
        TextView name = Kit.clamp(kit.text(author.isBlank() ? "Substack" : author, 15, 700, kit.p.heading), 2);
        names.addView(name);
        if (!about.isEmpty()) names.addView(kit.roomy(kit.text(about, 13, 400, kit.p.muted), 1));
        if (!row.optString("profile").isEmpty()) {
            names.setContentDescription(join(author, about, "Open profile"));
            names.setOnClickListener(v -> { if (!Panel.left(v)) openPerson(row, face); });
        }
        top.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        if (menu != null) top.addView(kit.icon("dots", "Options for " + author, kit.p.muted, menu), kit.dp(48), kit.dp(48));
        return top;
    }

    /** How high a note's picture stands in its column. */
    private int height(JSONObject row, int side) {
        double ratio = Math.max(.35, Math.min(1.25, row.optDouble("ratio", .58)));
        return (int) (Math.max(reader.kit.dp(160), reader.screen.getWidth() - reader.kit.dp(68 + side)) * ratio);
    }

    private void media(LinearLayout words, JSONObject row, int side) {
        Kit kit = reader.kit;
        String src = row.optString("src");
        if (src.isEmpty()) return;
        ImageView photo = picture(src, row.optString("alt").isEmpty() ? "Photo" : row.optString("alt"), 3, 1280);
        FrameLayout frame = new FrameLayout(app);
        frame.addView(photo, -1, -1);
        if (row.optBoolean("video")) {
            ImageView play = kit.glyph("play", kit.p.onNight, 26);
            play.setBackground(kit.shape(Palette.fade(kit.p.night, .78f), 26));
            play.setPadding(kit.dp(13), kit.dp(13), kit.dp(13), kit.dp(13));
            frame.addView(play, new FrameLayout.LayoutParams(kit.dp(52), kit.dp(52), Gravity.CENTER));
        }
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-1, height(row, side));
        at.setMarginEnd(kit.dp(side));
        at.bottomMargin = kit.dp(6);
        photo.setOnClickListener(v -> {
            if (Panel.left(v)) return;
            if (row.optBoolean("video")) open(row, null);
            else reader.photo(photo, src, row);
        });
        words.addView(frame, at);
    }

    /** The post inside a note: its picture, its title and its own Save. A tap anywhere else opens the post. */
    private void attachment(LinearLayout words, JSONObject row) {
        Kit kit = reader.kit;
        String link = row.optString("article"), title = row.optString("articleTitle"), src = row.optBoolean("video") ? "" : row.optString("src");
        LinearLayout card = kit.column();
        card.setBackground(kit.touch(kit.outline(kit.p.card, kit.p.edge, 3), 3));
        card.setClipToOutline(true);
        int edge = Math.max(1, kit.dp(1));
        card.setPadding(edge, edge, edge, edge);
        if (!src.isEmpty()) {
            ImageView photo = picture(src, "", 0, 1280);
            photo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            card.addView(photo, new LinearLayout.LayoutParams(-1, height(row, 12)));
        }
        LinearLayout text = kit.column();
        text.setPadding(kit.dp(12), kit.dp(11), kit.dp(12), kit.dp(11));
        Publication pub = Publication.from(link);
        String publication = row.optString("articlePublication", pub == null ? "" : pub.host);
        int minutes = row.optInt("articleMinutes");
        String detail = join(publication, minutes > 0 ? minutes + " min read" : "");
        if (!detail.isEmpty()) text.addView(Kit.clamp(kit.text(detail, 12.5f, 500, kit.p.muted), 1));
        text.addView(Kit.clamp(kit.text(title.isEmpty() ? "Read article" : title, 16, 700, kit.p.heading), 3));
        String deck = row.optString("articleDeck");
        if (!deck.isBlank() && !deck.equals(title)) {
            TextView subtitle = Kit.clamp(kit.text(deck, 14, 400, kit.p.muted), 2);
            subtitle.setPadding(0, kit.dp(4), 0, 0);
            text.addView(subtitle);
        }
        card.addView(text);
        if (Library.allowed(link)) {
            card.addView(kit.hairline());
            LinearLayout foot = kit.row();
            foot.setGravity(Gravity.END);
            foot.addView(new Keep(kit, inside(link, title.isEmpty() ? link : title, src), "Save post"), new LinearLayout.LayoutParams(-2, -2));
            card.addView(foot);
        }
        Kit.role(card, android.widget.Button.class);
        kit.tap(card, () -> app.link(link));
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-1, -2);
        at.setMarginEnd(kit.dp(12));
        at.bottomMargin = kit.dp(6);
        words.addView(card, at);
    }

    /** What the note says about the post inside it. Whoever wrote the note may not have written the post. */
    private static JSONObject inside(String link, String title, String src) {
        try { return new JSONObject().put("kind", "post").put("target", link).put("text", title).put("src", src); }
        catch (org.json.JSONException impossible) { throw new IllegalStateException(impossible); }
    }

    // Posts and episodes

    private View post(JSONObject row) {
        Kit kit = reader.kit;
        boolean episode = "episode".equals(row.optString("kind"));
        boolean compact = episode || reader.destination.startsWith("/inbox/podcasts") || MainActivity.isProfile(reader.destination);
        boolean read = reader.inbox() && reader.isRead(row);
        boolean fresh = reader.marksNew() && !read && row.optBoolean("unread", true);
        LinearLayout line = kit.row();
        line.setPadding(kit.dp(16), kit.dp(13), kit.dp(4), kit.dp(12));
        String[] parts = row.optString("text").split("\\n+", 2);
        String title = row.optString("headline", parts[0]), deck = row.optString("deck", parts.length > 1 ? parts[1] : "");
        String author = row.optString("pub", row.optString("author"));
        LinearLayout words = kit.column();
        if (compact && episode) {
            View cover = face(row.optString("src", row.optString("logo")), author.isEmpty() ? title : author, 55, false);
            line.addView(cover);
            words.setPadding(kit.dp(13), 0, 0, 0);
        } else if (!author.isBlank()) {
            LinearLayout top = kit.row();
            top.setGravity(Gravity.CENTER_VERTICAL);
            top.addView(face(row.optString("logo", row.optString("avatar")), author, 20, row.optString("logo").isEmpty()));
            TextView name = kit.roomy(kit.text(author, 13, 500, kit.p.soft), 1);
            name.setPadding(kit.dp(8), 0, kit.dp(6), 0);
            top.addView(name, new LinearLayout.LayoutParams(-2, -2));
            if (fresh) {
                top.addView(dot(), kit.dp(7), kit.dp(7));
                fresh = false;
            }
            LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-1, -2);
            at.bottomMargin = kit.dp(5);
            words.addView(top, at);
        }
        TextView head = kit.text(title, episode ? 15.5f : 17, 700, read ? kit.p.muted : kit.p.heading);
        head.setLineSpacing(0, 1.12f);
        words.addView(Kit.clamp(head, 3));
        List<String> spare = new ArrayList<>();
        for (String part : deck.split("\n")) {
            String clean = part.trim();
            if (clean.isEmpty() || spare.isEmpty() && clean.equals(title.trim()) || clean.equals(row.optString("reading")) || clean.matches("(?i)paid|paid subscribers only")) continue;
            spare.add(clean);
        }
        if (!spare.isEmpty() && !episode) {
            TextView below = kit.text(String.join("\n", spare), 14, 400, kit.p.muted);
            below.setPadding(0, kit.dp(3), 0, 0);
            words.addView(Kit.clamp(below, 2));
        }
        LinearLayout facts = meta(row, episode, author);
        // An episode and a post without a name have no line above the title, so the mark goes below it.
        if (fresh) {
            LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(kit.dp(7), kit.dp(7));
            at.setMarginEnd(kit.dp(8));
            facts.addView(dot(), 0, at);
        }
        words.addView(facts);
        heard(words, row);
        if (!episode && row.has("likes") && !reader.inbox()) words.addView(actions(row, false));
        line.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        if (episode) {
            line.addView(new PlayKey(reader, row, title), kit.dp(48), kit.dp(48));
        } else if (!row.optString("src").isEmpty()) {
            ImageView cover = picture(row.optString("src"), "", 3, kit.dp(70));
            cover.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            line.addView(cover, end(70, 70, 12));
        }
        line.addView(kit.icon("dots", "Options for " + title, kit.p.muted, () -> reader.rowMenu(row)), kit.dp(48), kit.dp(48));
        press(line, row);
        return line;
    }

    private View dot() {
        View dot = new View(app);
        dot.setBackground(reader.kit.shape(0xffe8762c, 4));
        dot.setContentDescription("New");
        return dot;
    }

    private LinearLayout meta(JSONObject row, boolean episode, String author) {
        Kit kit = reader.kit;
        LinearLayout meta = kit.row();
        meta.setGravity(Gravity.CENTER_VERTICAL);
        meta.setPadding(0, kit.dp(6), 0, 0);
        int minutes = row.optInt("minutes"), aloud = Math.max(row.optInt("aloud"), row.optInt("seconds"));
        String length = minutes > 0 ? minutes + " min" : row.optString("reading");
        String when = join(episode ? author : "", row.optString("when"), episode ? aloud > 0 ? minutes(Math.max(1, aloud / 60)) : length : length);
        if (!when.isEmpty()) meta.addView(Kit.clamp(kit.text(when, 13, 400, kit.p.muted), episode ? 2 : 1));
        if (row.optBoolean("paid")) meta.addView(fact("lock", "Paid"));
        if (episode && app.shelf != null && app.shelf.downloads.has(row)) meta.addView(fact("download", "Downloaded"));
        if (!episode && aloud > 0) meta.addView(fact("play", Math.max(1, aloud / 60) + " min aloud"));
        return meta;
    }

    private View fact(String icon, String words) {
        Kit kit = reader.kit;
        LinearLayout pair = kit.row();
        pair.setGravity(Gravity.CENTER_VERTICAL);
        pair.setPadding(kit.dp(10), 0, 0, 0);
        pair.addView(kit.glyph(icon, kit.p.muted, 13));
        TextView label = Kit.clamp(kit.text(words, 13, 400, kit.p.muted), 1);
        label.setPadding(kit.dp(4), 0, 0, 0);
        pair.addView(label);
        return pair;
    }

    private void heard(LinearLayout words, JSONObject row) {
        EpisodeProgress.Position mark = reader.position(row);
        if (mark == null) return;
        Kit kit = reader.kit;
        TextView label = kit.text(mark.label(), 12.5f, 500, kit.p.accent);
        label.setPadding(0, kit.dp(6), 0, kit.dp(4));
        words.addView(label);
        float part = mark.ended() ? 1 : mark.elapsed() / (float) Math.max(1, mark.duration());
        View line = new View(app) {
            private final android.graphics.Paint paint = new android.graphics.Paint();
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                paint.setColor(kit.p.line);
                canvas.drawRect(0, 0, getWidth(), getHeight(), paint);
                paint.setColor(kit.p.accent);
                canvas.drawRect(0, 0, getWidth() * part, getHeight(), paint);
            }
        };
        words.addView(line, -1, kit.dp(3));
    }

    // Replies

    private View reply(JSONObject row) {
        Kit kit = reader.kit;
        LinearLayout line = kit.row();
        line.setGravity(android.view.Gravity.TOP);
        int depth = Math.min(4, row.optInt("depth"));
        line.setPaddingRelative(kit.dp(16 + depth * 18), kit.dp(12), kit.dp(4), kit.dp(4));
        String author = row.optString("author");
        View face = face(row.optString("avatar"), author, 34, true);
        line.addView(face);
        LinearLayout words = kit.column();
        words.setPadding(kit.dp(11), 0, 0, 0);
        String parent = row.optString("parent");
        words.addView(byline(row, face, author, join(row.optString("when"), parent.isBlank() ? "" : "to " + parent), () -> reader.rowMenu(row)));
        TextView body = kit.text(row.optString("text"), 15.5f, 400, kit.p.ink);
        body.setLineSpacing(0, 1.32f);
        body.setPadding(0, kit.dp(2), kit.dp(12), kit.dp(6));
        words.addView(body);
        media(words, row, 12);
        LinearLayout acts = actions(row, true);
        words.addView(acts);
        line.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        press(line, row);
        return line;
    }

    // Lists of people, places and account rows

    private View directory(JSONObject row) {
        Kit kit = reader.kit;
        String kind = row.optString("category"), title = row.optString("title");
        boolean person = "profile".equals(kind);
        Publication pub = !person && !reader.subscriptions() ? Publication.from(row.optString("target")) : null;
        View end = row.has("person") ? followButton(row)
            : pub != null && app.getResources().getConfiguration().fontScale <= 1.3f ? reader.places.yours(pub) != null
                ? kit.button("Subscribed", null, Kit.Look.OUTLINED, true, () -> openPlace(row)) : kit.button("Subscribe", null, Kit.Look.OUTLINED, true, () -> app.outside(pub.home + "subscribe"))
            : kind.equals("topic") || kind.equals("collection") ? kit.chevron()
            : kit.icon("dots", "Options for " + title, kit.p.muted, () -> reader.placeMenu(row));
        View line = kit.line(face(row.optString("avatar", row.optString("src", row.optString("logo"))), title, 46, person),
            title, "founding".equals(row.optString("plan")) ? "Founding member" : row.optString("text"), end, kit.p.ink, () -> openPlace(row));
        if (row.optInt("rank") > 0 && line instanceof LinearLayout ranked) {
            TextView place = kit.mono(String.valueOf(row.optInt("rank")), kit.p.muted);
            place.setGravity(Gravity.CENTER);
            ranked.addView(place, 0, new LinearLayout.LayoutParams(-2, -2));
            place.setMinWidth(kit.dp(28));
        }
        return line;
    }

    void openPlace(JSONObject row) {
        String target = row.optString("target");
        if ("profile".equals(row.optString("category"))) app.navigate(android.net.Uri.parse(target).getPath());
        else if (MainActivity.isPodcastList(target)) app.navigate(target);
        else if (Publication.root(target) != null)
            reader.places.open(Publication.root(target), row.optString("title"), row);
        else app.link(target);
    }

    private View publication(JSONObject row) {
        String[] parts = row.optString("text").split("\\n+", 2);
        Kit kit = reader.kit;
        return kit.line(face(row.optString("logo", row.optString("src")), parts[0], 46, false), parts[0], parts.length > 1 ? parts[1] : "",
            kit.icon("dots", "Options for " + parts[0], kit.p.muted, () -> reader.rowMenu(row)), kit.p.ink, () -> {
                Publication pub = Publication.root(row.optString("target"));
                if (pub == null) app.link(row.optString("target"));
                else reader.places.open(pub, parts[0], row);
            });
    }

    private View chat(JSONObject row) {
        Kit kit = reader.kit;
        String title = row.optString("title"), detail = row.optString("detail"), when = row.optString("when");
        boolean unread = row.optBoolean("unread");
        LinearLayout line = kit.row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(kit.dp(16), kit.dp(12), kit.dp(16), kit.dp(12));
        line.setMinimumHeight(kit.dp(68));
        line.addView(face(row.optString("avatar"), title, 44, !row.optString("category").equals("Subscriber")));
        LinearLayout words = kit.column();
        words.setPadding(kit.dp(13), 0, kit.dp(8), 0);
        words.addView(kit.roomy(kit.text(title, 15.5f, unread ? 700 : 500, kit.p.heading), detail.isEmpty() ? 3 : 1));
        if (!detail.isEmpty()) words.addView(kit.roomy(kit.text(detail, 14, 400, unread ? kit.p.ink : kit.p.muted), 1));
        line.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout side = kit.column();
        side.setGravity(Gravity.END);
        if (!when.isEmpty()) side.addView(kit.mono(when, unread ? kit.p.red : kit.p.muted), -2, -2);
        if (unread) {
            View dot = new View(app);
            dot.setBackground(kit.shape(kit.p.red, 3));
            LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(kit.dp(9), kit.dp(9));
            at.topMargin = kit.dp(6);
            side.addView(dot, at);
        }
        line.addView(side);
        line.setContentDescription(join(title, detail, when, unread ? "Unread" : ""));
        touch(line);
        kit.tap(line, () -> reader.openAccountRow(row));
        String target = row.optString("target");
        if (MainActivity.chatThread(target)) line.setOnLongClickListener(v -> { if (!Panel.left(v)) reader.chatMenu(row); return true; });
        return line;
    }

    private View activity(JSONObject row) {
        Kit kit = reader.kit;
        String title = row.optString("title"), detail = row.optString("detail"), when = row.optString("when"), kind = row.optString("category");
        boolean unread = row.optBoolean("unread");
        LinearLayout box = kit.column();
        LinearLayout line = kit.row();
        line.setPadding(kit.dp(16), kit.dp(12), kit.dp(16), kit.dp(12));
        FrameLayout who = new FrameLayout(app);
        who.addView(face(row.optString("avatar"), title, 40, true), new FrameLayout.LayoutParams(kit.dp(40), kit.dp(40)));
        String icon = row.optBoolean("mention") ? "at" : switch (kind) {
            case "Likes" -> "heart"; case "Restacks" -> "repeat"; case "Followers" -> "useradd"; case "Replies" -> "comment"; default -> "bell"; };
        boolean liked = icon.equals("heart");
        ImageView badge = kit.glyph(icon, liked ? kit.p.red : kit.p.accent, 12);
        if (liked) ((Glyph) badge.getDrawable()).fill(kit.p.red);
        badge.setPadding(kit.dp(4), kit.dp(4), kit.dp(4), kit.dp(4));
        badge.setBackground(kit.outline(kit.p.card, kit.p.edge, 10));
        who.addView(badge, new FrameLayout.LayoutParams(kit.dp(20), kit.dp(20), Gravity.BOTTOM | Gravity.END));
        line.addView(who, kit.dp(45), kit.dp(45));
        LinearLayout words = kit.column();
        words.setPadding(kit.dp(12), 0, kit.dp(8), 0);
        words.addView(Kit.clamp(kit.text(title, 15, unread ? 700 : 500, kit.p.heading), 4));
        if (!detail.isEmpty()) words.addView(Kit.clamp(kit.text(detail, 14, 400, kit.p.muted), 2));
        line.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        if (!when.isEmpty()) line.addView(kit.mono(when, unread ? kit.p.red : kit.p.muted));
        touch(line);
        kit.tap(line, () -> reader.openAccountRow(row));
        box.addView(line);
        JSONArray others = row.optJSONArray("others");
        if (others != null) {
            LinearLayout more = kit.column();
            more.setVisibility(View.GONE);
            for (int i = 0; i < others.length(); i++) {
                TextView other = kit.text(others.optString(i), 14, 400, kit.p.soft);
                other.setPadding(kit.dp(73), kit.dp(5), kit.dp(16), kit.dp(5));
                more.addView(other);
            }
            String label = reader.hideCounts() ? "Show the others" : "And " + others.length() + (others.length() == 1 ? " other" : " others");
            TextView expand = kit.button(label, Kit.Look.PLAIN, () -> { });
            expand.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            expand.setPadding(kit.dp(73), 0, kit.dp(16), 0);
            expand.setOnClickListener(v -> {
                if (Panel.left(v)) return;
                boolean open = !Motion.open(more);
                Motion.expand(more, open);
                expand.setText(open ? "Hide the others" : label);
            });
            box.addView(expand, -1, -2);
            box.addView(more, -1, -2);
        }
        return box;
    }

    // Taps

    private void touch(View view) { view.setBackground(reader.kit.touch(null, 0)); }

    private void press(View line, JSONObject row) {
        touch(line);
        line.setFocusable(true);
        line.setOnClickListener(v -> { if (!Panel.left(v)) open(row, line); });
        line.setOnLongClickListener(v -> {
            if (Panel.left(v)) return true;
            Motion.commit(v);
            reader.rowMenu(row);
            return true;
        });
    }

    void open(JSONObject row, View from) {
        String target = row.optString("target");
        if (MainActivity.isDetail(target)) {
            if (from != null) reader.travel(from);
            reader.leftFor(target, row);
            app.navigate(target);
        } else if (target.startsWith("https://")) app.link(target);
        else if (target.startsWith("/") && !target.startsWith("//")) app.link("https://substack.com" + target);
        else reader.notice("This item has no usable address.");
    }

    // Likes, comments, restacks, save and share

    LinearLayout actions(JSONObject row, boolean full) {
        Kit kit = reader.kit;
        LinearLayout bar = kit.row();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(0, 0, kit.dp(8), 0);
        bar.addView(new Act(kit, Reaction.LIKE, row), new LinearLayout.LayoutParams(-2, kit.dp(48)));
        TextView words = pair(kit, "comment", reader.hideCounts() ? "" : amount(row.optInt("comments")));
        words.setContentDescription("Comments" + (row.optInt("comments") > 0 ? ", " + row.optInt("comments") : ""));
        kit.tap(words, () -> {
            String here = Reaction.key(reader.destination);
            if ("reply".equals(row.optString("kind")) && reader.destination.equals(row.optString("target"))) app.writeReply(row.optString("target"));
            else if (here != null && here.equals(Reaction.key(row.optString("target")))) reader.comments();
            else open(row, null);
        });
        bar.addView(words, new LinearLayout.LayoutParams(-2, kit.dp(48)));
        bar.addView(new Act(kit, Reaction.RESTACK, row), new LinearLayout.LayoutParams(-2, kit.dp(48)));
        bar.addView(new View(app), new LinearLayout.LayoutParams(0, 1, 1));
        if (full) {
            bar.addView(new Keep(kit, row), kit.dp(48), kit.dp(48));
            bar.addView(kit.icon("share", "Share", kit.p.muted, () -> reader.shareRow(row)), kit.dp(48), kit.dp(48));
        }
        return bar;
    }

    static String amount(int value) {
        if (value <= 0) return "";
        if (value < 1000) return Integer.toString(value);
        if (value < 10000) return String.format(java.util.Locale.ROOT, "%.1fK", value / 1000f).replace(".0K", "K");
        return value < 1_000_000 ? value / 1000 + "K" : String.format(java.util.Locale.ROOT, "%.1fM", value / 1e6f);
    }

    static TextView pair(Kit kit, String icon, String words) {
        TextView view = kit.capped(kit.text(words, 13, 500, kit.p.muted), 13, 1.5f);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setPadding(kit.dp(4), 0, kit.dp(kit.context.getResources().getConfiguration().fontScale > 1.3f ? 7 : 14), 0);
        view.setMinWidth(kit.dp(48));
        Glyph glyph = new Glyph(icon, kit.p.muted, kit.dp(20));
        glyph.setBounds(0, 0, kit.dp(20), kit.dp(20));
        view.setCompoundDrawablesRelative(glyph, null, null, null);
        view.setCompoundDrawablePadding(kit.dp(6));
        view.setBackground(kit.touch(null, 22));
        Kit.role(view, android.widget.Button.class);
        return view;
    }

    /**
     * Whether this person is followed, as Substack said it. The page's own buttons don't carry the person's number,
     * so following happens on Substack's profile, where the person sees whom they follow.
     */
    View followButton(JSONObject row) { return followButton(row.optString("target"), row.optString("title"), row.has("follows") ? (Boolean) row.optBoolean("follows") : null); }

    /** Without an answer from Substack the button names neither state and only opens the profile. */
    View followButton(String target, String name, Boolean on) {
        Kit kit = reader.kit;
        if (on == null) {
            TextView profile = kit.button("See profile", null, Kit.Look.OUTLINED, true, () -> app.verifiedVisit(target, "See or change whether you follow this person here"));
            profile.setContentDescription("See " + name + " on Substack");
            kit.slim(profile, kit.touch(kit.outline(kit.p.paper, kit.p.edge, 3), 3));
            return profile;
        }
        TextView button = kit.button(on ? "Following" : "Follow", null, on ? Kit.Look.OUTLINED : Kit.Look.FILLED, true,
            () -> app.verifiedVisit(target, on ? "Choose Following on this profile to stop" : "Choose Follow on this profile, then close"));
        button.setContentDescription((on ? "Following " : "Follow ") + name + ". Opens Substack");
        kit.slim(button, kit.touch(on ? kit.outline(kit.p.paper, kit.p.edge, 3) : kit.shape(kit.p.accent, 3), 3));
        return button;
    }

    private final Set<Act> actions = Collections.newSetFromMap(new WeakHashMap<>());

    void likesChanged() { for (Act action : new ArrayList<>(actions)) action.draw(); }

    /** Every heart for the same item shares the pending decision and outcome. */
    final class Act extends LinearLayout {
        private final Kit kit;
        private final JSONObject row;
        private final Reaction kind;
        private final TextView label;
        private final ImageView icon;

        Act(Kit kit, Reaction kind, JSONObject row) {
            super(app);
            this.kit = kit;
            this.row = row;
            this.kind = kind;
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(kit.dp(4), 0, kit.dp(app.getResources().getConfiguration().fontScale > 1.3f ? 7 : 14), 0);
            setMinimumWidth(kit.dp(48));
            setBackground(kit.touch(null, 22));
            icon = kit.glyph(kind == Reaction.LIKE ? "heart" : "repeat", kit.p.muted, 20);
            label = kit.capped(kit.text("", 13, 500, kit.p.muted), 13, 1.5f);
            label.setPadding(kit.dp(6), 0, 0, 0);
            addView(icon);
            addView(label);
            Kit.role(this, android.widget.Button.class);
            kit.tap(this, () -> { if (kind == Reaction.LIKE) reader.there(kind, row); else reader.restack(row); });
            draw();
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (kind == Reaction.LIKE) { actions.add(this); draw(); }
        }

        @Override protected void onDetachedFromWindow() { actions.remove(this); super.onDetachedFromWindow(); }

        void draw() {
            boolean like = kind == Reaction.LIKE;
            String key = like ? Reaction.key(row.optString("target")) : null;
            Boolean state = like ? app.likes.state(key, row) : kind.on(row);
            boolean on = Boolean.TRUE.equals(state);
            int count = row.optInt(kind.count);
            if (state != null && kind.on(row) != null && !state.equals(kind.on(row))) count = Math.max(0, count + (on ? 1 : -1));
            int color = on ? like ? kit.p.red : kit.p.accent : kit.p.muted;
            Glyph glyph = (Glyph) icon.getDrawable();
            glyph.color(color);
            if (like) glyph.fill(on ? color : Color.TRANSPARENT);
            String words = reader.hideCounts() ? "" : amount(count);
            String status = like ? app.likes.status(key) : "";
            label.setText(status.isEmpty() ? words : status.equals("Not confirmed") ? "!" : "…");
            label.setTextColor(color);
            boolean nativeLike = like && Likes.available(row) && !app.likes.websiteOnly(key);
            String name = like ? on ? nativeLike ? "Remove like" : "Liked" : "Like" : on ? "Restacked" : "Restack";
            if (like && !nativeLike) name += " on Substack";
            if (!status.isEmpty()) name = "Like. " + status;
            setContentDescription(name + (words.isEmpty() ? "" : ", " + count) + (state == null ? ". Not known if you did" : ""));
            setSelected(on);
        }
    }

    /** The bookmark. One tap saves to the phone. A long press asks for categories. */
    final class Keep extends LinearLayout {
        private final JSONObject row;
        private final ImageView icon;
        /** The word beside the bookmark, where there is one, and what is read out for it. */
        private final TextView label;
        private final String name;
        private final Kit kit;

        Keep(Kit kit, JSONObject row) { this(kit, row, null); }

        /** With a name the bookmark says Save or Saved beside it. */
        Keep(Kit kit, JSONObject row, String name) {
            super(app);
            this.kit = kit;
            this.row = row;
            icon = kit.glyph("bookmark", kit.p.muted, 20);
            this.name = name == null ? "Save" : name;
            label = name == null ? null : kit.text("Save", 14, 700, kit.p.accent);
            setGravity(Gravity.CENTER);
            addView(icon, kit.dp(20), kit.dp(20));
            if (label != null) {
                setMinimumHeight(kit.dp(48));
                setPadding(kit.dp(14), 0, kit.dp(14), 0);
                label.setPadding(kit.dp(8), 0, 0, 0);
                addView(label);
            }
            setBackground(kit.touch(null, 22));
            Kit.role(this, android.widget.Button.class);
            kit.tap(this, () -> {
                if (app.heldBack() || app.shelf == null) return;
                app.shelf.save(Shelf.item(row), app.shelf.has(Shelf.link(row)));
                draw();
                Motion.pop(icon);
            });
            setOnLongClickListener(v -> {
                if (!Panel.left(v) && !app.heldBack() && app.shelf != null) { Motion.commit(v); app.shelf.save(Shelf.item(row), true); }
                return true;
            });
            draw();
        }

        @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); kept.add(this); draw(); }
        @Override protected void onDetachedFromWindow() { kept.remove(this); super.onDetachedFromWindow(); }

        void draw() {
            boolean saved = app.shelf != null && app.shelf.has(Shelf.link(row));
            Glyph glyph = (Glyph) icon.getDrawable();
            if (label != null) label.setText(saved ? "Saved" : "Save");
            glyph.color(saved || label != null ? kit.p.accent : kit.p.muted);
            glyph.fill(saved ? kit.p.accent : Color.TRANSPARENT);
            setContentDescription(saved ? "Saved. Change categories" : name);
        }
    }

    private final Set<Keep> kept = Collections.newSetFromMap(new WeakHashMap<>());

    void savesChanged() { for (Keep keep : new ArrayList<>(kept)) keep.draw(); }
}
