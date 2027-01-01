package applet;

import android.graphics.Typeface;
import android.net.Uri;
import android.text.Editable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.method.ArrowKeyMovementMethod;
import android.text.method.LinkMovementMethod;
import android.text.style.BackgroundColorSpan;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.view.ViewCompat;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** An open article or note: its paragraphs, find, contents and footnotes. */
final class Story {
    static final float[] LEADING = {1.15f, 1.32f, 1.5f};
    static final int[] SIDES = {40, 20, 10};

    private final Reader reader;
    private final MainActivity app;
    String phrase = "";
    int matchRow = -1, matchOffset = -1;
    private View finder;
    private TextView count;
    /** The newest posts of the publication last read here, as it lists them for everyone. */
    private String latestOf = "";
    private JSONArray latest;
    private LinearLayout after;

    Story(Reader reader, MainActivity app) {
        this.reader = reader;
        this.app = app;
    }

    private int side() { return SIDES[Math.max(0, Math.min(2, reader.prefs.getInt("width", 1)))]; }

    /** The feed decoder preserves object identity for unchanged blocks. Never serialize a paragraph during a scroll. */
    private record Paragraph(JSONObject row, int index, String phrase, int at, int size, int spacing, int margin,
                             Kit kit, JSONObject about, boolean newest, String order, boolean downloaded) {}

    View paragraph(JSONObject row, View convert, int index) {
        String kind = row.optString("kind");
        if (kind.equals("reply")) return reader.cards.card(row, convert, index);
        JSONObject about = switch (kind) {
            case "title", "byline", "actions", "player" -> reader.page.optJSONObject("about");
            default -> null;
        };
        boolean downloaded = kind.equals("player") && app.shelf != null && app.shelf.downloads.has(reader.original());
        Paragraph sign = new Paragraph(row, index, index == matchRow ? phrase : "", index == matchRow ? matchOffset : -1,
            reader.size, reader.spacing, side(), reader.kit, about, reader.newest, reader.category, downloaded);
        if (convert != null && sign.equals(convert.getTag())) return convert;
        View view = reader.note ? note(row, kind, index) : article(row, kind, index);
        view.setTag(sign);
        return view;
    }

    private JSONObject about() {
        JSONObject about = reader.page.optJSONObject("about");
        return about == null ? new JSONObject() : about;
    }

    // An open note

    private View note(JSONObject row, String kind, int index) {
        Kit kit = reader.kit;
        LinearLayout box = kit.column();
        box.setPadding(kit.dp(16), 0, kit.dp(16), 0);
        switch (kind) {
            case "byline" -> {
                box.setPadding(kit.dp(16), kit.dp(16), kit.dp(16), kit.dp(8));
                box.addView(writer(row, 44, false));
            }
            case "actions" -> {
                JSONObject self = reader.original();
                LinearLayout facts = kit.row();
                facts.setGravity(Gravity.CENTER_VERTICAL);
                String when = fullTime(self.optLong("stamp"));
                if (!when.isEmpty()) facts.addView(kit.text(when, 13.5f, 400, kit.p.muted));
                facts.setPadding(0, kit.dp(6), 0, kit.dp(10));
                box.addView(facts);
                View totals = totals(self);
                if (totals != null) { box.addView(kit.hairline()); box.addView(totals); }
                box.addView(kit.hairline());
                box.addView(reader.cards.actions(self, true));
                box.addView(kit.hairline());
                LinearLayout bar = kit.row();
                bar.setGravity(Gravity.CENTER_VERTICAL);
                bar.setPadding(0, kit.dp(12), 0, 0);
                int replies = Math.max(self.optInt("comments"), reader.countReplies());
                bar.addView(kit.text(replies == 0 ? "No replies yet" : replies + (replies == 1 ? " reply" : " replies"), 16, 700, kit.p.heading),
                    new LinearLayout.LayoutParams(0, -2, 1));
                if (reader.countReplies() > 1)
                    bar.addView(kit.chip(reader.newest ? "Newest" : reader.category.equals("Oldest") ? "Oldest" : "Top", false, true, reader::sortReplies));
                box.addView(bar);
                if (reader.page.optBoolean("closed")) box.addView(kit.note("The writer limits who can reply here."));
                else if (replies == 0) box.addView(kit.note("Be the first to answer."));
            }
            case "poll" -> box.addView(poll(row));
            case "embed" -> box.addView(photo(row, false));
            default -> {
                TextView words = words(row, index, 17, 1.4f, 400, kit.p.ink);
                words.setPadding(0, kit.dp(4), 0, kit.dp(10));
                box.addView(words);
            }
        }
        return box;
    }

    private View poll(JSONObject row) {
        return poll(row.optJSONArray("options"), row.optBoolean("closed"), () -> app.verifiedVisit(null, "Tap your choice on the note to vote"));
    }

    /** The choices. A tap goes on to the note, since only Substack's own page takes a vote. */
    View poll(JSONArray options, boolean closed, Runnable vote) {
        Kit kit = reader.kit;
        LinearLayout poll = kit.column();
        for (int i = 0; options != null && i < options.length(); i++) {
            TextView choice = kit.text(options.optString(i), 15, 500, kit.p.ink);
            choice.setPadding(kit.dp(14), kit.dp(12), kit.dp(14), kit.dp(12));
            choice.setBackground(kit.touch(kit.outline(kit.p.card, kit.p.edge, 3), 3));
            if (!closed) kit.tap(choice, vote);
            LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-1, -2);
            at.bottomMargin = kit.dp(8);
            poll.addView(choice, at);
        }
        poll.addView(kit.note(closed ? "This poll is closed." : "Voting happens on Substack's own page."));
        return poll;
    }

    /** Totals open the people behind them. */
    private View totals(JSONObject self) {
        if (reader.hideCounts()) return null;
        int likes = self.optInt("likes"), restacks = self.optInt("restacks");
        if (likes + restacks == 0) return null;
        Kit kit = reader.kit;
        LinearLayout line = kit.row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setMinimumHeight(kit.dp(48));
        if (likes > 0) line.addView(total(likes, likes == 1 ? "like" : "likes", "See who liked"));
        if (restacks > 0) line.addView(total(restacks, restacks == 1 ? "restack" : "restacks", "See who restacked"));
        return line;
    }

    private View total(int count, String name, String hint) {
        Kit kit = reader.kit;
        SpannableString words = new SpannableString(Cards.amount(count) + " " + name);
        int end = words.length() - name.length() - 1;
        words.setSpan(new StyleSpan(Typeface.BOLD), 0, end, 0);
        words.setSpan(new ForegroundColorSpan(kit.p.heading), 0, end, 0);
        TextView view = kit.text("", 14, 400, kit.p.muted);
        view.setText(words);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setMinHeight(kit.dp(48));
        view.setPadding(0, 0, kit.dp(18), 0);
        view.setContentDescription(words + ". " + hint);
        kit.tap(view, () -> new Crowd(reader).open(reader.original(), name.startsWith("restack")));
        return view;
    }

    static String fullTime(long stamp) {
        if (stamp <= 0) return "";
        return java.time.Instant.ofEpochMilli(stamp).atZone(java.time.ZoneId.systemDefault())
            .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm · d MMMM yyyy"));
    }

    static String date(long stamp) {
        if (stamp <= 0) return "";
        return java.time.Instant.ofEpochMilli(stamp).atZone(java.time.ZoneId.systemDefault())
            .format(java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy"));
    }

    private View writer(JSONObject row, int size, boolean article) {
        Kit kit = reader.kit;
        JSONObject about = about();
        String name = row.optString("author", about.optString("author", about.optString("by")));
        String face = row.optString("avatar", about.optString("avatar", about.optString("face")));
        LinearLayout line = kit.row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setMinimumHeight(kit.dp(48));
        View photo = reader.cards.face(face, name, size, true);
        line.addView(photo);
        LinearLayout names = kit.column();
        names.setPadding(kit.dp(12), 0, kit.dp(8), 0);
        names.addView(Kit.clamp(kit.text(name.isBlank() ? "Substack" : name, 15.5f, 700, kit.p.heading), 2));
        String when = article ? episode() ? "" : date(about.optLong("date")) : row.optString("when");
        if (when.isEmpty() && !(article && episode())) when = row.optString("when");
        if (article && !episode() && about.optInt("minutes") > 0) when += (when.isEmpty() ? "" : " · ") + about.optInt("minutes") + " min";
        if (!article) when = Cards.join(Cards.besides(name, about.optString("pub")), when);
        if (!when.isEmpty()) names.addView(kit.text(when, 13, 400, kit.p.muted));
        line.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        line.setBackground(kit.touch(null, 3));
        kit.tap(line, () -> reader.cards.openPerson(row, photo));
        if (article) {
            Publication pub = Publication.from(reader.page.optString("source"));
            if (pub != null) line.addView(kit.button(reader.places.yours(pub) != null ? "Subscribed" : "Publication", null, Kit.Look.OUTLINED, true, () -> reader.publication(pub)));
        }
        return line;
    }

    /** An episode that comes with a cover. */
    private boolean episode() { return !reader.page.optString("media").isEmpty() && !about().optString("cover").isEmpty(); }

    /** The cover, the show, and how long the episode runs. */
    private View show(JSONObject about, String name, Publication pub) {
        Kit kit = reader.kit;
        LinearLayout line = kit.row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0, kit.dp(12), 0, kit.dp(6));
        line.addView(reader.cards.picture(about.optString("cover"), "", 3, kit.dp(84)), kit.dp(84), kit.dp(84));
        LinearLayout words = kit.column();
        words.setPadding(kit.dp(14), 0, 0, 0);
        words.addView(Kit.clamp(kit.text(name.isEmpty() ? "Substack" : name, 15, 700, kit.p.accent), 2));
        int seconds = about.optInt("seconds");
        String when = date(about.optLong("date"));
        if (seconds > 0) when += (when.isEmpty() ? "" : " · ") + Cards.minutes(Math.max(1, seconds / 60));
        if (!when.isEmpty()) words.addView(kit.text(when, 13, 400, kit.p.muted));
        line.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        if (pub != null) {
            line.setBackground(kit.touch(null, 3));
            kit.tap(line, () -> reader.publication(pub));
        }
        return line;
    }

    /** Only the first group of chapters gets a heading. */
    private boolean firstChapters(int index) {
        for (int i = 0; i < index; i++) {
            JSONObject row = reader.rows().optJSONObject(i);
            if (row != null && !Episode.chapters(row.optString("text")).isEmpty()) return false;
        }
        return true;
    }

    private View chapter(Episode.Chapter chapter) {
        Kit kit = reader.kit;
        LinearLayout line = kit.row();
        line.setMinimumHeight(kit.dp(50));
        line.setPadding(0, kit.dp(13), 0, kit.dp(13));
        TextView clock = kit.mono(chapter.clock(), kit.p.red);
        clock.setPadding(0, kit.dp(3), kit.dp(16), 0);
        line.addView(clock);
        TextView name = kit.text(chapter.name(), 16, 400, kit.p.ink);
        line.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        line.setBackground(kit.touch(kit.ruled(android.graphics.Color.TRANSPARENT), 0));
        line.setContentDescription("Play from " + chapter.clock() + ", " + chapter.name());
        Kit.role(line, android.widget.Button.class);
        JSONObject episode = reader.original();
        PlayKey.follow(reader, episode, line, name, () -> reader.play(episode, chapter.at()));
        return line;
    }

    // An open article

    private View article(JSONObject row, String kind, int index) {
        Kit kit = reader.kit;
        int side = kit.dp(side());
        LinearLayout box = kit.column();
        box.setPadding(side, 0, side, 0);
        int size = reader.size;
        switch (kind) {
            case "title" -> {
                JSONObject about = about();
                Publication pub = Publication.from(reader.page.optString("source"));
                String name = about.optString("pub", pub == null ? "" : pub.host);
                if (episode()) box.addView(show(about, name, pub));
                else if (!name.isEmpty()) {
                    LinearLayout place = kit.row();
                    place.setGravity(Gravity.CENTER_VERTICAL);
                    place.setMinimumHeight(kit.dp(48));
                    place.addView(reader.cards.face(about.optString("logo"), name, 24, false));
                    TextView label = Kit.clamp(kit.text(name, 14, 700, kit.p.accent), 1);
                    label.setPadding(kit.dp(9), 0, 0, 0);
                    place.addView(label);
                    if (pub != null) kit.tap(place, () -> reader.publication(pub));
                    LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-1, -2);
                    at.topMargin = kit.dp(10);
                    box.addView(place, at);
                }
                if (walled()) {
                    LinearLayout paid = kit.row();
                    paid.setGravity(Gravity.CENTER_VERTICAL);
                    paid.addView(kit.glyph("lock", kit.p.muted, 15));
                    TextView who = kit.text("For paid subscribers", 13, 400, kit.p.muted);
                    who.setPadding(kit.dp(7), 0, 0, 0);
                    paid.addView(who);
                    box.addView(paid);
                }
                TextView title = words(row, index, Math.max(24, size + 8), 1.12f, 700, kit.p.heading);
                title.setLetterSpacing(-.02f);
                title.setPadding(0, kit.dp(6), 0, kit.dp(8));
                ViewCompat.setAccessibilityHeading(title, true);
                box.addView(title);
            }
            case "deck" -> {
                TextView deck = words(row, index, Math.max(16, size - 1), 1.25f, 400, kit.p.muted);
                deck.setPadding(0, 0, 0, kit.dp(12));
                box.addView(deck);
            }
            case "byline" -> {
                box.addView(kit.hairline());
                View line = writer(row, 38, true);
                line.setPadding(0, kit.dp(10), 0, kit.dp(10));
                box.addView(line);
                box.addView(kit.hairline());
                box.addView(kit.gap(8));
            }
            case "player" -> {
                boolean video = row.optString("text").toLowerCase(java.util.Locale.ROOT).contains("video");
                EpisodeProgress.Position heard = reader.position(reader.original());
                String left = heard == null || heard.ended() || heard.elapsed() < 1 ? "Listen"
                    : "Resume, " + Cards.minutes((heard.duration() - heard.elapsed() + 59) / 60) + " left";
                android.widget.TextView play = kit.button(video ? "Watch on Substack" : left, "play", Kit.Look.FILLED, false, () -> app.playback.playMedia());
                if (!video) PlayKey.follow(reader, reader.original(), play);
                LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-1, -2);
                at.topMargin = at.bottomMargin = kit.dp(10);
                JSONObject episode = reader.original();
                if (app.shelf == null || !app.shelf.downloads.has(episode) && !app.shelf.downloads.offered(episode)) { box.addView(play, at); break; }
                boolean stacked = app.getResources().getConfiguration().fontScale > 1.3f;
                LinearLayout pair = stacked ? kit.column() : kit.row();
                pair.addView(play, stacked ? new LinearLayout.LayoutParams(-1, -2) : new LinearLayout.LayoutParams(0, -2, 1));
                boolean kept = app.shelf.downloads.has(episode);
                LinearLayout.LayoutParams beside = stacked ? new LinearLayout.LayoutParams(-1, -2) : new LinearLayout.LayoutParams(0, -2, 1);
                if (stacked) beside.topMargin = kit.dp(10); else beside.setMarginStart(kit.dp(10));
                pair.addView(kit.button(kept ? "Play offline" : "Download", kept ? "check" : "download", Kit.Look.OUTLINED, false,
                    () -> { if (app.shelf != null && app.shelf.downloads.has(episode)) reader.play(episode); else reader.download(episode); }), beside);
                box.addView(pair, at);
            }
            case "hr" -> {
                View line = new View(app);
                line.setBackgroundColor(kit.p.edge);
                LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(kit.dp(72), kit.dp(1));
                at.gravity = Gravity.CENTER_HORIZONTAL;
                at.topMargin = at.bottomMargin = kit.dp(24);
                box.addView(line, at);
            }
            case "lead" -> box.addView(photo(row, true));
            case "embed" -> {
                if (walled(row)) box.addView(paywall());
                else if (!row.optString("src").isEmpty()) box.addView(photo(row, false));
                else box.addView(embedded(row));
            }
            case "pre" -> {
                android.widget.HorizontalScrollView scroll = new android.widget.HorizontalScrollView(app);
                scroll.setBackground(kit.shape(kit.p.cream, 3));
                TextView code = words(row, index, Math.max(13, size - 4), 1.3f, 400, kit.p.ink);
                code.setTypeface(kit.mono());
                code.setPadding(kit.dp(14), kit.dp(12), kit.dp(14), kit.dp(12));
                scroll.addView(code);
                LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-1, -2);
                at.topMargin = at.bottomMargin = kit.dp(10);
                box.addView(scroll, at);
            }
            case "blockquote" -> {
                LinearLayout quote = kit.row();
                View rule = new View(app);
                rule.setBackgroundColor(kit.p.accent);
                quote.addView(rule, new LinearLayout.LayoutParams(kit.dp(3), -1));
                TextView words = words(row, index, size, Story.LEADING[reader.spacing], 400, kit.p.soft);
                words.setPadding(kit.dp(16), kit.dp(4), 0, kit.dp(4));
                quote.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
                LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-1, -2);
                at.topMargin = at.bottomMargin = kit.dp(12);
                box.addView(quote, at);
            }
            case "figcaption" -> {
                TextView caption = words(row, index, Math.max(13, size - 5), 1.2f, 400, kit.p.muted);
                caption.setPadding(0, 0, 0, kit.dp(14));
                box.addView(caption);
            }
            case "heading" -> {
                TextView heading = words(row, index, size + 3, 1.16f, 700, kit.p.heading);
                heading.setPadding(0, kit.dp(20), 0, kit.dp(6));
                ViewCompat.setAccessibilityHeading(heading, true);
                box.addView(heading);
            }
            default -> {
                List<Episode.Chapter> chapters = finding() || reader.page.optString("media").isEmpty() ? List.of() : Episode.chapters(row.optString("text"));
                if (!chapters.isEmpty()) {
                    if (firstChapters(index)) {
                        TextView label = kit.eyebrow("In this episode");
                        label.setPadding(0, kit.dp(20), 0, kit.dp(4));
                        box.addView(label);
                    }
                    for (Episode.Chapter chapter : chapters) box.addView(chapter(chapter));
                    break;
                }
                boolean item = kind.equals("item");
                TextView words = words(row, index, size, LEADING[reader.spacing], 400, kit.p.ink);
                words.setPadding(kit.dp(item ? 6 : 0), kit.dp(item ? 4 : 8), 0, kit.dp(item ? 4 : 8));
                box.addView(words);
            }
        }
        return box;
    }

    private View photo(JSONObject row, boolean lead) {
        Kit kit = reader.kit;
        LinearLayout box = kit.column();
        String src = row.optString("src");
        if (src.isEmpty()) return embedded(row);
        double ratio = Math.max(.35, Math.min(1.4, row.optDouble("ratio", .58)));
        int width = Math.max(kit.dp(160), reader.screen.getWidth() - 2 * kit.dp(reader.note ? 16 : side()));
        ImageView photo = reader.cards.picture(src, row.optString("alt").isEmpty() ? "Picture" : row.optString("alt"), 3, 1280);
        photo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        photo.setOnClickListener(v -> { if (!Panel.left(v)) reader.photo(photo, src, row); });
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-1, (int) (width * ratio));
        at.topMargin = kit.dp(lead ? 6 : 10);
        at.bottomMargin = kit.dp(10);
        box.addView(photo, at);
        return box;
    }

    /** A part that only works on the website. It says so and opens there. */
    private View embedded(JSONObject row) {
        Kit kit = reader.kit;
        LinearLayout card = kit.column();
        card.setBackground(kit.touch(kit.outline(kit.p.card, kit.p.edge, 3), 3));
        card.addView(kit.line("link", "Part of the original page", "Tables, forms and players open on Substack.", kit.chevron(), () -> app.site(null)));
        LinearLayout holder = kit.column();
        holder.setPadding(0, kit.dp(10), 0, kit.dp(10));
        holder.addView(card);
        return holder;
    }

    void plans() {
        Publication pub = reader.page == null ? null : Publication.from(reader.page.optString("source"));
        if (pub != null && pub.hosted) app.outside(pub.home + "subscribe"); else app.site(null);
    }

    private static boolean walled(JSONObject row) { return row != null && row.optString("text").equals("Check access on Substack"); }

    private boolean walled() {
        JSONArray rows = reader.rows();
        for (int i = rows == null ? -1 : rows.length() - 1; i >= 0; i--) if (walled(rows.optJSONObject(i))) return true;
        return false;
    }

    private View paywall() {
        Kit kit = reader.kit;
        LinearLayout card = kit.column();
        card.setPadding(kit.dp(18), kit.dp(18), kit.dp(18), kit.dp(18));
        card.setBackground(kit.outline(kit.p.cream, kit.p.edge, 3));
        TextView title = kit.text("The rest is for paid subscribers", 18, 700, kit.p.heading);
        title.setPadding(0, 0, 0, kit.dp(4));
        card.addView(title);
        TextView note = kit.text("Plans open on Substack's page.", 14, 400, kit.p.muted);
        note.setPadding(0, 0, 0, kit.dp(14));
        card.addView(note);
        card.addView(kit.button("See plans", "open", Kit.Look.FILLED, false, this::plans), -1, -2);
        LinearLayout.LayoutParams under = new LinearLayout.LayoutParams(-1, -2);
        under.topMargin = kit.dp(8);
        card.addView(kit.button("I already pay, check again", Kit.Look.OUTLINED, app::reload), under);
        LinearLayout holder = kit.column();
        holder.setPadding(0, kit.dp(16), 0, kit.dp(20));
        holder.addView(card);
        return holder;
    }

    /** The bottom of an article: what readers did with it, then what to do next. */
    View ending() {
        Kit kit = reader.kit;
        LinearLayout whole = kit.column(), box = kit.column();
        int side = kit.dp(side());
        whole.setPadding(0, kit.dp(20), 0, kit.dp(28));
        box.setPadding(side, 0, side, 0);
        whole.addView(box);
        if (reader.page == null) return whole;
        JSONObject self = reader.original();
        box.addView(kit.hairline());
        LinearLayout row = kit.row();
        row.setPadding(0, kit.dp(16), 0, kit.dp(14));
        TextView talk = kit.button("Comment", "comment", Kit.Look.OUTLINED, true, reader::comments);
        TextView share = kit.button("Share this post", "share", Kit.Look.OUTLINED, true, () -> reader.shareRow(self));
        // Large text gives each button its own line, so no word breaks.
        boolean stacked = kit.large();
        row.setOrientation(stacked ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        row.addView(share, new LinearLayout.LayoutParams(stacked ? -1 : 0, -2, stacked ? 0 : 1));
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(stacked ? -1 : 0, -2, stacked ? 0 : 1);
        if (stacked) at.topMargin = kit.dp(10); else at.setMarginStart(kit.dp(10));
        row.addView(talk, at);
        box.addView(row);
        View totals = totals(self);
        if (totals != null) { box.addView(kit.hairline()); box.addView(totals); }
        Publication pub = Publication.from(reader.page.optString("source"));
        if (pub != null) {
            JSONObject about = about();
            String name = about.optString("pub", pub.host);
            TextView title = kit.text("More from " + name, 18, 700, kit.p.heading);
            title.setPadding(0, kit.dp(10), 0, kit.dp(10));
            ViewCompat.setAccessibilityHeading(title, true);
            kit.tap(title, () -> reader.publication(pub));
            LinearLayout.LayoutParams under = new LinearLayout.LayoutParams(-1, -2);
            under.topMargin = kit.dp(12);
            box.addView(kit.beside(title, kit.button("Archive", null, Kit.Look.QUIET, true, () -> reader.places.archive(pub, name, about.optString("logo")))), under);
            LinearLayout posts = kit.column();
            posts.setPadding(Math.max(0, side - kit.dp(16)), 0, Math.max(0, side - kit.dp(16)), 0);
            whole.addView(posts);
            after = posts;
            if (latestOf.equals(pub.host)) next(posts);
            else {
                latestOf = pub.host;
                latest = null;
                Wire.read(pub.home + "api/v1/archive?sort=new&limit=3", reply -> {
                    if (!latestOf.equals(pub.host)) return;
                    latest = reply.data() == null ? null : reply.data().optJSONArray("posts");
                    // Nothing to show is no reason to stop asking on the next article.
                    if (latest == null) latestOf = "";
                    // The page may have been drawn again since.
                    else if (reader.page != null && after != null) next(after);
                });
            }
        }
        return whole;
    }

    /** Two other posts by the same publication. The one being read isn't among them. */
    private void next(LinearLayout box) {
        Kit kit = reader.kit;
        box.removeAllViews();
        String here = reader.destination, source = reader.page == null ? "" : reader.page.optString("source");
        java.util.Set<String> shown = new java.util.HashSet<>(java.util.Arrays.asList(here, source));
        for (int i = 0; latest != null && i < latest.length() && box.getChildCount() < 2; i++) {
            JSONObject post = latest.optJSONObject(i);
            if (post == null || post.optLong("id") <= 0 || post.isNull("title") || post.optString("title").isBlank()) continue;
            String target = "/home/post/p-" + post.optLong("id"), address = post.optString("canonical_url");
            // The same post can come twice, also under another number.
            if (shown.contains(target) || !address.isEmpty() && shown.contains(address)) continue;
            shown.add(target);
            shown.add(address);
            String cover = post.isNull("cover_image") ? "" : post.optString("cover_image"), deck = post.isNull("subtitle") ? "" : post.optString("subtitle");
            String audience = post.optString("audience");
            JSONObject about = about(), row = new JSONObject();
            try {
                row.put("kind", "post").put("target", target).put("article", address).put("headline", post.optString("title")).put("deck", deck)
                    .put("text", post.optString("title") + "\n" + deck).put("src", cover.isEmpty() ? "" : Place.picture(cover, 640))
                    .put("pub", about.optString("pub")).put("logo", about.optString("logo"))
                    .put("date", post.optString("post_date")).put("when", Place.when(Place.day(post.optString("post_date"))));
                if (!audience.isEmpty()) row.put("paid", !audience.equals("everyone") && !audience.equals("only_free"));
                if (post.optInt("wordcount") > 0) row.put("minutes", Math.max(1, Math.round(post.optInt("wordcount") / 230f)));
            } catch (org.json.JSONException unfit) { continue; }
            box.addView(reader.cards.card(row, null, -1));
        }
    }

    // Words with links, a match and a quote menu

    private TextView words(JSONObject row, int index, float size, float leading, int weight, int color) {
        Kit kit = reader.kit;
        String value = row.optString("text");
        TextView label = kit.text("", size, weight, color);
        label.setLineSpacing(0, leading);
        label.setTextIsSelectable(true);
        label.setCustomSelectionActionModeCallback(quoting(label));
        if (android.os.Build.VERSION.SDK_INT >= 29) label.setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE);
        label.setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE);
        JSONArray rich = row.optJSONArray("rich");
        boolean links = false;
        boolean marked = index == matchRow && matchOffset >= 0 && !phrase.isEmpty() &&
            searchable(value).regionMatches(true, matchOffset, phrase, 0, phrase.length());
        SpannableString styled = new SpannableString(value);
        for (int i = 0; rich != null && i < rich.length(); i++) {
            JSONArray span = rich.optJSONArray(i);
            int start = span.optInt(1, -1), end = span.optInt(2, -1);
            if (start < 0 || end > value.length() || end <= start) continue;
            if ("A".equals(span.optString(0))) {
                links = true;
                styled.setSpan(new StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            Object style = switch (span.optString(0)) {
                case "A" -> new ClickableSpan() {
                    @Override public void onClick(View view) { if (!Panel.left(view)) follow(span.optString(3)); }
                };
                case "DEL", "S" -> new StrikethroughSpan();
                case "MARK" -> new BackgroundColorSpan(kit.p.peach);
                case "CODE" -> new TypefaceSpan("monospace");
                case "EM", "I" -> new StyleSpan(Typeface.ITALIC);
                default -> new StyleSpan(Typeface.BOLD);
            };
            styled.setSpan(style, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if (marked) {
            int end = matchOffset + phrase.length();
            styled.setSpan(new BackgroundColorSpan(0xffecc6a0), matchOffset, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            styled.setSpan(new ForegroundColorSpan(0xff22100c), matchOffset, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        label.setLinkTextColor(kit.p.accent);
        label.setMovementMethod(links ? LinkMovementMethod.getInstance() : ArrowKeyMovementMethod.getInstance());
        label.setText(styled);
        return label;
    }

    private void follow(String link) {
        String mark = Uri.parse(link).getFragment();
        if (mark != null && mark.matches("(?:[a-z-]*)?footnote-\\d+") && !mark.contains("anchor")) {
            JSONArray rows = reader.rows();
            for (int i = 0; rows != null && i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                JSONArray anchors = row.optJSONArray("anchors");
                for (int j = 0; anchors != null && j < anchors.length(); j++)
                    if (mark.equals(anchors.optString(j)) && row.optString("text").length() > 3) { footnote(mark, row); return; }
            }
        }
        app.link(link);
    }

    private void footnote(String mark, JSONObject row) {
        Kit kit = reader.kit;
        String number = mark.substring(mark.lastIndexOf('-') + 1);
        TextView words = words(row, -1, 16, 1.32f, 400, kit.p.ink);
        String value = row.optString("text");
        if (value.startsWith(number)) words.setText(words.getText().subSequence(number.length(), value.length()).toString().strip());
        words.setPadding(kit.dp(16), kit.dp(4), kit.dp(16), kit.dp(20));
        reader.readerDialog().setTitle("Footnote " + number).setView(kit.scroll(words)).show();
    }

    private android.view.ActionMode.Callback quoting(TextView label) {
        return new android.view.ActionMode.Callback() {
            @Override public boolean onCreateActionMode(android.view.ActionMode mode, android.view.Menu menu) {
                menu.add(0, 1001, 0, "Restack quote");
                menu.add(0, 1002, 1, "Quote as image");
                menu.add(0, 1003, 2, "Share quote");
                return true;
            }
            @Override public boolean onPrepareActionMode(android.view.ActionMode mode, android.view.Menu menu) { return false; }
            @Override public boolean onActionItemClicked(android.view.ActionMode mode, android.view.MenuItem item) {
                int id = item.getItemId();
                if (id < 1001 || id > 1003 || reader.page == null || !reader.article) return false;
                int a = label.getSelectionStart(), b = label.getSelectionEnd();
                if (a < 0 || b < 0 || a == b) return false;
                String quote = label.getText().subSequence(Math.min(a, b), Math.max(a, b)).toString();
                String link = "https://substack.com" + reader.destination;
                mode.finish();
                if (id == 1001) app.writeNote("“" + quote + "”\n\n" + link);
                else if (id == 1002) reader.quote(quote);
                else reader.shareUrl("“" + quote + "”\n" + link);
                return true;
            }
            @Override public void onDestroyActionMode(android.view.ActionMode mode) { }
        };
    }

    // Contents

    void contents() {
        JSONArray rows = reader.rows();
        if (rows == null || reader.list == null || reader.note) return;
        Panel.Builder sheet = reader.readerDialog().setTitle("Contents");
        List<String> titles = new ArrayList<>();
        String head = reader.original().optString("headline").trim();
        sheet.item(null, head.isEmpty() ? "Beginning" : head, null, reader.kit.chevron(), false, () -> jump(0));
        for (int i = 0; i < rows.length(); i++) {
            JSONObject block = rows.optJSONObject(i);
            String title = block.optString("text").trim();
            if (!"heading".equals(block.optString("kind")) || title.isEmpty()) continue;
            int at = i;
            titles.add(title);
            sheet.item(null, title.length() > 120 ? title.substring(0, 119) + "…" : title, null, reader.kit.chevron(), false, () -> {
                JSONArray now = reader.rows();
                if (now == null) return;
                // The page may have grown since the sheet opened. Look for the same words again.
                for (int j = 0; j < now.length(); j++) {
                    int k = (at + j) % now.length();
                    JSONObject same = now.optJSONObject(k);
                    if ("heading".equals(same.optString("kind")) && title.equals(same.optString("text").trim())) { jump(k); return; }
                }
            });
        }
        if (titles.isEmpty()) sheet.setMessage("This post has no headings.");
        sheet.item(null, "End", null, reader.kit.chevron(), false, () -> { if (reader.rows() != null) jump(reader.rows().length()); });
        sheet.show();
    }

    private void jump(int row) {
        reader.pendingPosition = -1;
        reader.scrollTo(row + reader.list.getHeaderViewsCount(), 0);
    }

    // Find

    void clear() {
        phrase = "";
        matchRow = matchOffset = -1;
        closeFinder(false);
    }

    boolean finding() { return finder != null; }

    void find() {
        if (reader.rows() == null || reader.note || finder != null) return;
        Kit kit = reader.kit;
        LinearLayout box = kit.column();
        box.setBackground(kit.ruled(kit.p.paper));
        LinearLayout bar = kit.row();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(kit.dp(4), kit.dp(5), kit.dp(4), 0);
        bar.addView(kit.icon("x", "Close find", kit.p.ink, () -> closeFinder(true)));
        EditText field = kit.box(reader.field("Find in post", 150));
        field.setSingleLine();
        field.setText(phrase);
        field.setSelectAllOnFocus(true);
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        bar.addView(field, new LinearLayout.LayoutParams(0, -2, 1));
        bar.addView(kit.icon("cu", "Previous match", kit.p.ink, () -> step(-1)));
        bar.addView(kit.icon("cd", "Next match", kit.p.ink, () -> step(1)));
        box.addView(bar);
        count = kit.text("", 13, 400, kit.p.muted);
        count.setPadding(kit.dp(56), kit.dp(4), kit.dp(16), kit.dp(8));
        count.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        box.addView(count);
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable text) {
                if (finder != box) return;
                phrase = searchable(text.toString()).trim();
                matchRow = matchOffset = -1;
                step(0);
            }
        });
        field.setOnEditorActionListener((v, action, event) -> { if (finder == box) step(1); return true; });
        finder = box;
        reader.top.addView(box, -1, -2);
        reader.header.setVisibility(View.GONE);
        Motion.fadeIn(box);
        Keys.open(field, 0);
        step(0);
    }

    void closeFinder(boolean redraw) {
        if (finder == null) return;
        Keys.close(finder);
        reader.top.removeView(finder);
        reader.header.setVisibility(View.VISIBLE);
        finder = null;
        count = null;
        phrase = "";
        matchRow = matchOffset = -1;
        if (redraw && reader.adapter != null) reader.adapter.notifyDataSetChanged();
    }

    private record Match(int row, int offset) { }

    private List<Match> matches() {
        List<Match> found = new ArrayList<>();
        JSONArray rows = reader.rows();
        if (rows == null || phrase.isEmpty()) return found;
        for (int i = 0; i < rows.length() && found.size() < 999; i++) {
            JSONObject block = rows.optJSONObject(i);
            String kind = block.optString("kind"), value = searchable(block.optString("text"));
            if (kind.equals("embed") || kind.equals("player") || kind.equals("byline")) continue;
            for (int at = 0; at <= value.length() - phrase.length(); at++)
                if (value.regionMatches(true, at, phrase, 0, phrase.length())) { found.add(new Match(i, at)); at += phrase.length() - 1; }
        }
        return found;
    }

    private void step(int way) {
        List<Match> found = matches();
        if (count != null) count.setText(phrase.isEmpty() ? "Type a word or a phrase" : found.isEmpty() ? "Nothing in this post" : "");
        if (found.isEmpty()) { matchRow = matchOffset = -1; reader.adapter.notifyDataSetChanged(); return; }
        int now = found.indexOf(new Match(matchRow, matchOffset));
        int next = now < 0 ? 0 : Math.floorMod(now + way, found.size());
        Match match = found.get(next);
        matchRow = match.row;
        matchOffset = match.offset;
        if (count != null) count.setText(next + 1 + " of " + found.size());
        reader.pendingPosition = -1;
        reader.adapter.notifyDataSetChanged();
        var list = reader.list;
        int position = match.row + list.getHeaderViewsCount();
        list.setSelectionFromTop(position, reader.kit.dp(90));
        list.post(() -> {
            if (reader.list != list || matchRow != match.row || matchOffset != match.offset) return;
            TextView label = label(list.getChildAt(position - list.getFirstVisiblePosition()));
            if (label == null || label.getLayout() == null) return;
            int line = label.getLayout().getLineTop(label.getLayout().getLineForOffset(Math.min(match.offset, label.length())));
            list.setSelectionFromTop(position, reader.kit.dp(90) - line);
        });
    }

    private static TextView label(View view) {
        if (view instanceof TextView text && text.isTextSelectable()) return text;
        if (view instanceof android.view.ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            TextView found = label(group.getChildAt(i));
            if (found != null) return found;
        }
        return null;
    }

    /** Keeps the same match when the page changes under it. */
    void relocate(JSONArray before, JSONArray after) {
        JSONObject selected = matchRow < 0 ? null : before.optJSONObject(matchRow);
        if (selected == null) { matchRow = matchOffset = -1; return; }
        String kind = selected.optString("kind"), value = selected.optString("text");
        int skip = 0;
        for (int i = 0; i < matchRow; i++) {
            JSONObject block = before.optJSONObject(i);
            if (kind.equals(block.optString("kind")) && value.equals(block.optString("text"))) skip++;
        }
        for (int i = 0; i < after.length(); i++) {
            JSONObject block = after.optJSONObject(i);
            if (kind.equals(block.optString("kind")) && value.equals(block.optString("text")) && skip-- == 0) { matchRow = i; return; }
        }
        matchRow = matchOffset = -1;
    }

    // Offsets stay the same, so a match still points at the original text.
    static String searchable(String value) {
        return value.replace('’', '\'').replace('‘', '\'').replace('“', '"').replace('”', '"')
            .replace('–', '-').replace('—', '-').replace('\u00a0', ' ').replace('\u202f', ' ');
    }

    /** Goes to a heading or note the link points at. */
    boolean jumpTo(String fragment) {
        JSONArray rows = reader.rows();
        for (int i = 0; rows != null && i < rows.length(); i++) {
            JSONArray anchors = rows.optJSONObject(i).optJSONArray("anchors");
            for (int j = 0; anchors != null && j < anchors.length(); j++)
                if (fragment.equals(anchors.optString(j))) { jump(i); return true; }
        }
        return false;
    }
}
