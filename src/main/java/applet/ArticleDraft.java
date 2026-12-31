package applet;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import static applet.DraftText.Article;
import static applet.DraftText.Style;

/** Five independent local articles per verified owner. Never reads or replaces a website draft. */
final class ArticleDraft {
    static final int COUNT = 5;
    final int index;
    private final String prefix;
    // Keep the original keys for the first article. No data migration or copying.
    static String prefix(int index) { return index == 0 ? "" : "draft-" + index + "-"; }

    /** An article whose last write failed. */
    private record Held(Article article, PostPlan settings) {}

    private static Held held(SharedPreferences storage, String key) { return Prefs.held(storage, key + "article") instanceof Held held ? held : null; }

    /** Words whose last write failed come before what the phone holds. */
    static Article read(SharedPreferences storage, String key) {
        Held held = held(storage, key);
        if (held != null) return held.article();
        return Article.read(key, name -> storage.getString(name, ""));
    }

    private static final String[] PARTS = {"title", "subtitle", "body", "header", "footer"};

    /** The first unused place, or -1 when all five are taken. */
    static int free(SharedPreferences storage) {
        for (int i = 0; i < COUNT; i++) {
            String key = prefix(i);
            if (read(storage, key).empty() && !storage.contains(key + "version-current") && !storage.contains(key + "settings")) return i;
        }
        return -1;
    }

    /** Removes the article that was shown. One written in its place since then stays. */
    static boolean erase(SharedPreferences storage, int index, Article shown, long modified) {
        String key = prefix(index);
        return storage.getLong(key + "modified", 0) == modified && read(storage, key).equals(shown) && erase(storage, index);
    }

    /** Removes one article with its older versions. */
    static boolean erase(SharedPreferences storage, int index) {
        String key = prefix(index);
        SharedPreferences.Editor editor = Picks.clear(storage.edit(), key).remove(key + "cursor").remove(key + "modified").remove(key + "version-current")
            .remove(key + "settings");
        // Values of another type were never on the screen, so deleting the article keeps them apart.
        java.util.List<String> texts = new java.util.ArrayList<>(java.util.List.of(key + "settings"));
        for (String part : PARTS) texts.add(key + part);
        for (int i = 0; i < 5; i++) for (String part : PARTS) texts.add(key + "version-" + i + "-" + part);
        Prefs.spare(storage, editor, (name, words) -> name.endsWith("settings") && PostPlan.torn(words), texts.toArray(new String[0]));
        for (String part : PARTS) editor.remove(key + part);
        for (int i = 0; i < 5; i++) {
            editor.remove(key + "version-" + i + "-time");
            for (String part : PARTS) editor.remove(key + "version-" + i + "-" + part);
        }
        return editor.commit() && Prefs.settle(storage, key + "article", null, true);
    }

    private Article snapshot() {
        return new Article(title.getText().toString(), subtitle.getText().toString(), body.getText().toString(),
            header.getText().toString(), footer.getText().toString());
    }

    private void load(Article article) {
        title.setText(article.title());
        subtitle.setText(article.subtitle());
        body.setText(article.body());
        header.setText(article.header());
        footer.setText(article.footer());
    }

    private SharedPreferences.Editor write(String key, Article article) {
        SharedPreferences.Editor editor = storage.edit();
        article.write(key, editor::putString);
        return editor;
    }

    private final MainActivity app;
    private final Reader reader;
    private final Kit kit;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SharedPreferences storage;
    private final EditText title, subtitle, body, header, footer;
    private final TextView status, next;
    private final Panel page;
    private final String owner;
    private PostPlan settings;
    private boolean tidying;
    private Panel sheet;
    private final BooleanSupplier live;
    private final Runnable saveFailed;
    private final Runnable save = this::saveChanges;
    /** Words that are not written yet, and a write that has not answered yet. */
    private boolean dirty, saving, over;
    /** The article is being deleted. Nothing writes it again unless that fails. */
    private boolean closing;
    private int revision;
    /** Which edit of the draft this is. A picture asked for in another one doesn't go in by itself. */
    private long edits;
    private final Executor worker;

    ArticleDraft(MainActivity app, Reader reader, int index, SharedPreferences storage, Executor worker, Runnable saveFailed, BooleanSupplier live) {
        this.app = app;
        this.reader = reader;
        this.live = live;
        this.worker = worker;
        this.saveFailed = saveFailed;
        this.index = index;
        owner = String.valueOf(app.owner());
        this.storage = storage;
        kit = reader.kit;
        prefix = prefix(index);
        title = words("Title", 240, 25, 700);
        subtitle = words("Subtitle", 500, 17, 400);
        body = words("Start writing", DraftText.LIMIT, 17, 400);
        body.setMinLines(8);
        // Added, not multiplied, or a line with a picture would grow by a third of the picture.
        body.setLineSpacing(kit.dp(7), 1);
        android.text.InputFilter[] limits = java.util.Arrays.copyOf(body.getFilters(), body.getFilters().length + 1);
        limits[limits.length - 1] = (source, start, end, text, from, to) -> inside(text, from, to) ? "" : null;
        body.setFilters(limits);
        android.view.GestureDetector taps = new android.view.GestureDetector(app, new android.view.GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onSingleTapUp(android.view.MotionEvent event) {
                PictureSpan hit = touched(event.getX(), event.getY());
                if (hit != null) body.post(() -> picture(hit));
                return false;
            }
        });
        body.setOnTouchListener((view, event) -> { taps.onTouchEvent(event); return false; });
        header = kit.box(reader.field("Above the article", 1000));
        footer = kit.box(reader.field("Below the article", 1000));

        LinearLayout byline = kit.row();
        byline.setGravity(Gravity.CENTER_VERTICAL);
        byline.setPadding(0, kit.dp(10), 0, kit.dp(14));
        byline.addView(reader.cards.face(reader.myFace(), reader.myName(), 26, true));
        TextView name = kit.text(reader.myName(), 14, 700, kit.p.ink);
        name.setPadding(kit.dp(9), 0, 0, 0);
        // A long name gives way, so the button stays on the screen.
        byline.addView(Kit.clamp(name, kit.large() ? 4 : 2), new LinearLayout.LayoutParams(0, -2, 1));
        byline.addView(kit.icon("plus", "Add a writer", kit.p.accent, this::writers));

        LinearLayout fields = kit.column();
        fields.setPadding(kit.dp(18), kit.dp(14), kit.dp(18), kit.dp(32));
        fields.addView(title);
        fields.addView(subtitle);
        fields.addView(byline);
        fields.addView(body);
        LinearLayout whole = kit.column();
        whole.addView(kit.scroll(fields), new LinearLayout.LayoutParams(-1, 0, 1));
        whole.addView(kit.tools(
            tool("text", "Text style", this::styles),
            tool("bold", "Bold", () -> apply(Style.BOLD)),
            tool("italic", "Italic", () -> apply(Style.ITALIC)),
            tool("link", "Add a link", this::link),
            tool("list", "Bullets", () -> apply(Style.BULLET)),
            tool("plus", "Insert", this::insert)));

        status = kit.note("");
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        next = kit.button("Next", null, Kit.Look.FILLED, true, this::beforePublishing);
        LinearLayout top = kit.row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setMinimumHeight(kit.dp(56));
        top.setPadding(kit.dp(5), kit.dp(4), kit.dp(12), kit.dp(4));
        top.setBackground(kit.ruled(kit.p.paper));
        top.addView(kit.icon("x", "Close", kit.p.ink, this::leave));
        top.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(kit.icon("dots", "Article options", kit.p.ink, this::menu));
        top.addView(next);

        Held held = held(storage, prefix);
        dirty = held != null;
        edits = Picks.edits(storage, prefix) + (dirty ? 1 : 0);
        settings = dirty ? held.settings() : PostPlan.read(storage.getString(prefix + "settings", ""));
        load(read(storage, prefix));
        tidy();
        body.setSelection(Math.min(body.length(), Math.max(0, storage.getInt(prefix + "cursor", 0))));
        for (EditText field : new EditText[]{title, subtitle, body, header, footer})
            field.addTextChangedListener(new Drafts.Typed(value -> changed()));
        page = reader.readerDialog().kind(Panel.Kind.PAGE).setTitle("Article").header(top).setView(whole)
            .setBack(() -> { leave(); return true; }).setOnDismissListener(() -> {
                over = true;
                if (sheet != null) sheet.dismiss();
                main.removeCallbacks(save);
                saveChanges();
                app.draftsClosed();
            }).create();
        say(blank() ? "Not saved yet" : dirty ? "Not saved" : "Saved on this phone");
    }

    private EditText words(String hint, int max, float size, int weight) {
        EditText input = reader.field(hint, max);
        input.setTextSize(size);
        input.setTypeface(kit.face(weight));
        input.setPadding(0, kit.dp(5), 0, kit.dp(5));
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        return input;
    }

    private View tool(String icon, String label, Runnable action) { return kit.icon(icon, label, kit.p.accent, action); }

    private void say(String words) {
        status.setText(words);
        Kit.enable(next, !blank() && !closing);
    }

    private boolean blank() { return title.getText().toString().isBlank() && body.getText().toString().isBlank(); }

    private void changed() {
        if (!active()) return;
        revision++;
        edits++;
        dirty = true;
        tidy();
        say(body.length() > DraftText.LIMIT - 3000 ? String.format("%,d of %,d", body.length(), DraftText.LIMIT) : "Saving…");
        main.removeCallbacks(save);
        main.postDelayed(save, 500);
    }

    private boolean active() { return live.getAsBoolean() && editing() && !closing; }

    private void closing(boolean now) {
        closing = now;
        for (EditText field : new EditText[]{title, subtitle, body, header, footer}) field.setEnabled(!now);
    }

    private void show(Panel.Builder spec) { sheet = spec.show(); }

    private Panel.Builder sheet(String name) { return reader.readerDialog().kind(Panel.Kind.SHEET).setTitle(name); }

    // Text tools

    private void apply(Style style) {
        if (!active()) return;
        if (!body.isFocused()) body.requestFocus();
        int start = start(), end = style == Style.BOLD || style == Style.ITALIC || style == Style.STRIKE ? end() : lastLine();
        if (held(start, end)) return;
        replace(start, end, DraftText.format(body.getText().toString(), start, end, style));
    }

    private int start() { return Math.max(0, Math.min(body.getSelectionStart(), body.getSelectionEnd())); }
    private int end() { return Math.max(start(), Math.max(body.getSelectionStart(), body.getSelectionEnd())); }

    /** The end of the last line with words. A selection that runs on to an empty line doesn't mean that one. */
    private int lastLine() {
        int start = start(), end = end();
        while (end > start && body.getText().charAt(end - 1) == '\n') end--;
        return end;
    }

    private void styles() {
        if (!active()) return;
        Panel.Builder menu = sheet("Text style");
        String[] icons = {"text", "text", "text", "bold", "italic", "link", "quote", "list", "code", "text"};
        for (Style style : Style.values())
            if (style != Style.LINK) menu.item(icons[style.ordinal()], style.label, () -> apply(style));
        menu.item("list", "Numbers", () -> {
            if (!active()) return;
            int start = start(), end = lastLine();
            if (!held(start, end)) replace(start, end, DraftText.numbered(body.getText().toString(), start, end));
        });
        show(menu);
    }

    private void insert() {
        if (!active()) return;
        show(sheet("Insert").item("link", "Post or link", this::link)
            .item("quote", "Quote", () -> apply(Style.QUOTE))
            .item("code", "Code block", () -> apply(Style.CODE))
            .item("minus", "Divider", this::divide)
            .item("image", "Picture", "Kept on this phone. You add it again in Substack’s editor", null, false, () -> pick(start()))
            .item("video", "Audio or video", "Added in Substack’s editor", null, false, () -> there("audio and video"))
            .item("poll", "Poll, buttons or paywall", "Added in Substack’s editor", null, false, () -> there("polls, buttons and the paywall")));
    }

    /** It never splits a line or a picture's name: it goes below the line the cursor is in, or above it from its start. */
    private void divide() {
        if (!active()) return;
        String words = body.getText().toString();
        int at = end();
        if (at > 0 && words.charAt(at - 1) != '\n') at = words.indexOf('\n', at);
        if (at == -1) at = words.length();
        replace(at, at, DraftText.divided(words, at));
    }

    // Pictures

    private static final int COVER = -2;

    /** Whether typing would land in the middle of a picture's name. */
    private static boolean inside(android.text.Spanned text, int from, int to) {
        for (PictureSpan span : text.getSpans(from, to, PictureSpan.class))
            if (text.getSpanStart(span) < from && to < text.getSpanEnd(span)) return true;
        return false;
    }

    /** Text styles are for words. They would break a picture's name. */
    private boolean held(int start, int end) {
        if (!DraftText.PICTURE.matcher(body.getText().subSequence(start, end)).find()) return false;
        reader.notice("Select the words without the picture.");
        return true;
    }

    /** Keeps what is drawn and what is written the same: a half-deleted picture goes whole, a pasted one is drawn. */
    private void tidy() {
        if (tidying) return;
        tidying = true;
        try {
            android.text.Editable text = body.getText();
            for (PictureSpan span : text.getSpans(0, text.length(), PictureSpan.class)) {
                int from = text.getSpanStart(span), to = text.getSpanEnd(span);
                String now = text.subSequence(from, to).toString();
                if (now.equals(span.token)) continue;
                text.removeSpan(span);
                if (!now.isEmpty() && (span.token.startsWith(now) || span.token.endsWith(now))) text.delete(from, to);
            }
            java.util.regex.Matcher found = DraftText.PICTURE.matcher(text.toString());
            while (found.find()) if (text.getSpans(found.start(), found.end(), PictureSpan.class).length == 0)
                text.setSpan(new PictureSpan(kit, body, Pictures.file(app, owner, found.group(1)), found.group(), found.group(1), found.group(2)),
                    found.start(), found.end(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        } finally { tidying = false; }
    }

    private PictureSpan touched(float x, float y) {
        android.text.Layout lines = body.getLayout();
        if (lines == null) return null;
        android.text.Editable text = body.getText();
        int line = lines.getLineForVertical((int) y - body.getTotalPaddingTop() + body.getScrollY());
        for (PictureSpan span : text.getSpans(lines.getLineStart(line), lines.getLineEnd(line), PictureSpan.class))
            if (lines.getLineForOffset(text.getSpanStart(span)) == line && y - body.getTotalPaddingTop() < lines.getLineBottom(line)) return span;
        return null;
    }

    /** The picker covers the applet, so the place for the picture is written down first. */
    private void pick(int at) {
        String waiting = Picks.waiting(storage, prefix);
        if (waiting.isEmpty() || placed(waiting)) saved(() -> choosePhoto(at));
        else Picks.instead(reader, at == COVER ? "Use it as the cover" : "Insert it here", () -> { if (active()) use(waiting, at); }, () -> saved(() -> choosePhoto(at)));
    }

    /** Runs once the phone has the last words, so the request names an edit that is written. */
    private void choosePhoto(int at) {
        long edit = edits;
        worker.execute(() -> {
            String ticket = Picks.ask(storage, prefix, edit, at);
            main.post(() -> {
                if (!active()) return;
                if (ticket != null) app.pickPhoto(index, ticket); else reader.notice("The phone couldn’t save the draft. Try again.");
            });
        });
    }

    private boolean placed(String picture) { return picture.equals(settings.cover()) || body.getText().toString().contains(picture); }

    /** A picture arrived. An open article takes it now, otherwise it does when it opens. */
    void picked() {
        if (!active()) return;
        String id = Picks.waiting(storage, prefix);
        if (id.isEmpty() || placed(id)) return;
        int at = storage.getInt(prefix + "pickedAt", body.length());
        // The place was chosen in one edit of the article. After another one the person points to it again.
        if (Picks.same(storage, prefix, edits)) use(id, at);
        else reader.notice("Your picture is ready", at == COVER ? "Use as cover" : "Insert here", () -> {
            if (active()) use(id, at == COVER ? COVER : body.getSelectionStart());
        });
    }

    private void use(String id, int at) {
        if (at == COVER) settings = settings.cover(id);
        else {
            at = Math.max(0, Math.min(at, body.length()));
            String text = body.getText().toString();
            for (PictureSpan span : body.getText().getSpans(at, at, PictureSpan.class))
                if (body.getText().getSpanStart(span) < at) at = body.getText().getSpanEnd(span);
            String token = (at > 0 && text.charAt(at - 1) != '\n' ? "\n" : "") + DraftText.picture(id, "")
                + (at < text.length() && text.charAt(at) == '\n' ? "" : "\n");
            replace(at, at, new DraftText.Edit(token, token.length()));
        }
        changed();
        main.removeCallbacks(save);
        saveChanges();
        if (at == COVER && sheet != null && sheet.isShowing() && redraw != null) redraw.run();
        else if (at == COVER) reader.notice("Cover added", "Post settings", this::settle);
    }

    private void picture(PictureSpan span) {
        if (!active() || body.getText().getSpanStart(span) < 0 || (sheet != null && sheet.isShowing())) return;
        show(sheet("Picture").setMessage(span.under.isEmpty() ? null : span.under)
            .item("text", span.under.isEmpty() ? "Write words under it" : "Change the words under it", () -> caption(span))
            .item("trash", "Remove the picture", null, null, true, () -> put(span, "")));
    }

    private void caption(PictureSpan span) {
        ask("Words under the picture", "Two gulls on a pier", span.under, 240, "Save", null, words -> {
            if (words.contains("[") || words.contains("]")) return "Leave out square brackets";
            put(span, DraftText.picture(span.id, words));
            return null;
        });
    }

    private void put(PictureSpan span, String token) {
        android.text.Editable text = body.getText();
        int from = text.getSpanStart(span), to = text.getSpanEnd(span);
        if (!active() || from < 0) return;
        if (token.length() - (to - from) + text.length() > DraftText.LIMIT) { reader.notice("The article is at its longest. Shorten it first."); return; }
        text.removeSpan(span);
        text.replace(from, token.isEmpty() && to < text.length() && text.charAt(to) == '\n' ? to + 1 : to, token);
    }

    /** Every picture by its words, for people who can't tap one in the text. */
    private void pictures() {
        Panel.Builder list = sheet("Pictures");
        int number = 0;
        android.text.Editable text = body.getText();
        PictureSpan[] all = text.getSpans(0, text.length(), PictureSpan.class);
        java.util.Arrays.sort(all, java.util.Comparator.comparingInt(text::getSpanStart));
        for (PictureSpan span : all)
            list.item("image", "Picture " + ++number, span.under.isEmpty() ? "No words under it" : span.under, null, false, () -> picture(span));
        show(list);
    }

    /** Asks for one line. The answer is a complaint to show at the field, or null when it was taken. */
    private void ask(String title, String hint, String before, int most, String yes, String why, java.util.function.Function<String, String> take) {
        if (!active()) return;
        EditText field = kit.box(reader.field(hint, most));
        field.setSingleLine(true);
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setContentDescription(title);
        field.setText(before);
        field.setSelection(field.length());
        LinearLayout box = kit.column();
        box.setPadding(kit.dp(16), kit.dp(4), kit.dp(16), kit.dp(8));
        box.addView(field);
        Panel asked = sheet(title).setMessage(why).setView(kit.scroll(box)).setPositiveButton(yes, null).setNegativeButton("Cancel", null).show();
        sheet = asked;
        asked.getButton(Panel.POSITIVE).setOnClickListener(v -> {
            if (Panel.left(v) || !active() || !asked.isShowing()) return;
            String wrong = take.apply(field.getText().toString().strip());
            if (wrong != null) field.setError(wrong); else asked.dismiss();
        });
        Keys.open(field, Motion.SHEET);
    }

    // What the post should be set to

    private static final String[] COMMENTS = {"Everyone", "Subscribers", "No one"};

    /** Draws the open Post settings page again. */
    private Runnable redraw;

    private void plan(PostPlan next) {
        if (closing || next.equals(settings)) return;
        settings = next;
        revision++;
        edits++;
        dirty = true;
        main.removeCallbacks(save);
        saveChanges();
    }

    private void writers() {
        ask("Who wrote it with you?", "Names, with commas", settings.writers(), 240, "Save",
            "The names wait here. You invite the writers in Substack’s editor.", words -> { plan(settings.writers(words)); return null; });
    }

    private void settle() {
        if (!active()) return;
        LinearLayout box = kit.column();
        box.setPadding(0, kit.dp(4), 0, kit.dp(24));
        LinearLayout fields = kit.column();
        fields.setPadding(kit.dp(16), 0, kit.dp(16), kit.dp(14));
        fields.addView(kit.note("These wait here with the article. You set them in Substack’s editor, and Next lists them for you."));
        EditText summary = kit.box(reader.field("One or two sentences for search and shares", 140));
        summary.setMinLines(2);
        summary.setGravity(Gravity.TOP | Gravity.START);
        summary.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        summary.setText(settings.summary());
        labelled(fields, "Short description", summary);
        TextView used = kit.note(summary.length() + " of 140");
        used.setPadding(0, kit.dp(5), 0, 0);
        summary.addTextChangedListener(new Drafts.Typed(value -> used.setText(value.length() + " of 140")));
        fields.addView(used);
        String slug = PostPlan.slug(title.getText().toString());
        EditText address = line(fields, "Web address", slug.isEmpty() ? "the-seagull-problem" : slug, settings.address(), 100);
        address.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        EditText section = line(fields, "Section", "The name of the section", settings.section(), 100);
        EditText tags = line(fields, "Tags", "Birds, coast, food", settings.tags(), 240);
        box.addView(fields);
        android.widget.FrameLayout rest = new android.widget.FrameLayout(app);
        box.addView(rest);
        Runnable[] draw = {null};
        Runnable take = () -> plan(settings.words(summary.getText().toString().strip(), PostPlan.slug(address.getText().toString()),
            section.getText().toString().strip(), tags.getText().toString().strip()));
        draw[0] = () -> {
            rest.removeAllViews();
            LinearLayout rows = kit.column();
            boolean cover = !settings.cover().isEmpty();
            if (cover) {
                LinearLayout frame = kit.column();
                frame.setPadding(kit.dp(16), 0, kit.dp(16), kit.dp(8));
                frame.addView(Pictures.view(kit, Pictures.file(app, owner, settings.cover()), "The cover"));
                rows.addView(frame);
            }
            rows.addView(kit.line(kit.glyph("image", kit.p.muted, 21), cover ? "Change the cover" : "Cover picture", cover ? null : "None",
                cover ? kit.icon("x", "Remove the cover", kit.p.muted, () -> { plan(settings.cover("")); draw[0].run(); }) : kit.chevron(), kit.p.ink,
                () -> { take.run(); pick(COVER); }));
            rows.addView(kit.line("chat", "Who can comment", settings.comments().isEmpty() ? "Not chosen" : settings.comments(), kit.chevron(), () ->
                sheet("Who can comment?").options(COMMENTS, java.util.Arrays.asList(COMMENTS).indexOf(settings.comments()),
                    (d, which) -> { plan(settings.comments(COMMENTS[which])); draw[0].run(); }).show()));
            boolean timed = !settings.time().isEmpty();
            rows.addView(kit.line(kit.glyph("clock", kit.p.muted, 21), "Time to post", !timed ? "When you publish"
                    : Later.say(kit, settings.time()) + (Later.passed(settings.time()) ? " has passed" : ", not scheduled yet"),
                timed ? kit.icon("x", "Remove the time", kit.p.muted, () -> { plan(settings.time("")); draw[0].run(); }) : kit.chevron(), kit.p.ink,
                () -> Later.pick(reader, settings.time(), time -> { plan(settings.time(time)); draw[0].run(); })));
            rest.addView(rows);
        };
        draw[0].run();
        redraw = draw[0];
        show(reader.readerDialog().kind(Panel.Kind.PAGE).setTitle("Post settings").setView(kit.scroll(box)).setOnDismissListener(() -> { redraw = null; take.run(); }));
    }

    private EditText line(LinearLayout box, String label, String hint, String before, int most) {
        EditText field = kit.box(reader.field(hint, most));
        field.setSingleLine(true);
        field.setText(before);
        labelled(box, label, field);
        return field;
    }

    /** Everything Substack needs besides the words, each with a way to copy it. */
    private java.util.List<View> rest() {
        java.util.List<View> list = new java.util.ArrayList<>();
        int pictures = body.getText().getSpans(0, body.length(), PictureSpan.class).length;
        if (pictures > 0) list.add(kit.line("image", pictures == 1 ? "Add the picture" : "Add the " + pictures + " pictures",
            "The copied text marks where each one goes. Choose the same ones from your phone.", null, null));
        if (!settings.cover().isEmpty()) list.add(kit.line("image", "Add the cover", "Choose the same one from your phone", null, null));
        String[][] words = {{"Short description", settings.summary()}, {"Web address", settings.address()}, {"Section", settings.section()},
            {"Tags", settings.tags()}, {"Other writers", settings.writers()}};
        for (String[] one : words) if (!one[1].isEmpty())
            list.add(kit.line("copy", one[0], one[1], null, () -> reader.menus.copy(one[1], one[0] + " copied")));
        if (!settings.comments().isEmpty()) list.add(kit.line("chat", "Who can comment", settings.comments(), null, null));
        if (!settings.time().isEmpty()) list.add(kit.line("clock", "Set the time", Later.say(kit, settings.time())
            + (Later.passed(settings.time()) ? "\nThis time has passed. Choose another." : ""), null, null));
        return list;
    }

    private void there(String what) {
        if (!active()) return;
        show(reader.readerDialog().setTitle("Substack adds " + what)
            .setMessage("Finish your words here. Next takes you to Substack’s editor, where you add the rest.")
            .setPositiveButton("Keep writing", null));
    }

    private void replace(int start, int end, DraftText.Edit edit) {
        if (!edit.fits(body.length(), end - start)) {
            reader.notice("The article is at its longest. Shorten it first.");
            return;
        }
        body.getText().replace(start, end, edit.replacement());
        body.requestFocus();
        body.setSelection(start + edit.cursor());
    }

    private void link() {
        if (!active()) return;
        int start = start(), end = end(), edit = revision;
        if (end - start > 240) { reader.notice("Select up to 240 characters for a link."); return; }
        LinearLayout box = kit.column();
        box.setPadding(kit.dp(16), kit.dp(2), kit.dp(16), kit.dp(8));
        EditText words = kit.box(reader.field("The seagull problem", 240)), url = kit.box(reader.field("https://", 2048));
        words.setSingleLine(true);
        words.setText(body.getText().subSequence(start, end).toString());
        url.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        labelled(box, "Words", words);
        labelled(box, "Address", url);
        Panel link = sheet("Add a link").setView(kit.scroll(box))
            .setPositiveButton("Add link", null).setNegativeButton("Cancel", null).show();
        sheet = link;
        link.getButton(Panel.POSITIVE).setOnClickListener(v -> {
            if (Panel.left(v) || !active() || revision != edit || !link.isShowing()) return;
            String label = words.getText().toString(), address = DraftText.address(url.getText().toString());
            if (!DraftText.validLabel(label)) { words.setError("Use one line without square brackets"); return; }
            if (address == null) { url.setError("Check the address. It starts with https://"); return; }
            String source = "[" + label + "](" + address + ")";
            link.dismiss();
            replace(start, end, new DraftText.Edit(source, source.length()));
        });
        Keys.open(words.length() == 0 ? words : url, Motion.SHEET);
    }

    private void labelled(LinearLayout box, String label, EditText field) {
        TextView name = kit.text(label, 13, 700, kit.p.ink);
        name.setPadding(0, kit.dp(10), 0, kit.dp(6));
        field.setContentDescription(label);
        box.addView(name);
        box.addView(field);
    }

    // The three dots

    private void menu() {
        if (!active()) return;
        saveChanges();
        Panel.Builder menu = sheet("Article");
        if (body.getText().getSpans(0, body.length(), PictureSpan.class).length > 0) menu.item("image", "Pictures", this::pictures);
        show(menu
            .item("eye", "Preview", this::preview)
            .item("clock", "Older versions", this::versions)
            .item("info", "Count", null, kit.mono(DraftText.count(body.getText().toString()).split(" · ")[0], kit.p.muted), false, this::count)
            .item("mail", "Email header and footer", this::email)
            .item("copy", "Copy the text", this::copy)
            .item("gear", "Post settings", "Cover, address, section, tags and time", null, false, this::settle)
            .item("trash", "Delete draft", null, null, true, this::delete));
    }

    private void preview() {
        if (active()) show(reader.readerDialog().kind(Panel.Kind.PAGE).setTitle("Preview").setView(reader.localPreview(snapshot())));
    }

    private void count() {
        if (!active()) return;
        String source = body.getText().toString(), label = DraftText.count(source);
        int split = label.indexOf(" · ");
        LinearLayout box = kit.column();
        String[][] rows = {{"Words", label.substring(0, split).replaceAll("\\D", "")},
            {"Characters", String.format("%,d", DraftText.plain(source).length())}, {"Reading time", label.substring(split + 3).replace(" read", "")}};
        for (String[] row : rows) box.addView(kit.line((View) null, row[0], null, kit.mono(row[1], kit.p.ink), kit.p.ink, null));
        show(sheet("This article").setView(box));
    }

    private void email() {
        if (!active()) return;
        Article before = snapshot();
        LinearLayout box = kit.column();
        box.setPadding(kit.dp(16), kit.dp(4), kit.dp(16), kit.dp(20));
        for (EditText field : new EditText[]{header, footer}) {
            if (field.getParent() instanceof android.view.ViewGroup old) old.removeView(field);
            field.setMinLines(3);
            field.setGravity(Gravity.TOP | Gravity.START);
            labelled(box, field == header ? "Header" : "Footer", field);
        }
        TextView where = kit.note("Only shows in the email, not on the web.");
        where.setPadding(0, kit.dp(10), 0, 0);
        box.addView(where);
        boolean[] kept = {false};
        Panel[] shown = {null};
        View done = kit.button("Save", null, Kit.Look.FILLED, true, () -> { kept[0] = true; shown[0].dismiss(); });
        sheet = shown[0] = reader.readerDialog().kind(Panel.Kind.PAGE).setTitle("Email text")
            .header(kit.header("Email text", () -> shown[0].cancel(), done)).setView(kit.scroll(box))
            .setOnDismissListener(() -> {
                if (kept[0] || over) return;
                header.setText(before.header());
                footer.setText(before.footer());
            }).create();
        shown[0].show();
    }

    private void copy() {
        Article article = snapshot();
        StringBuilder text = new StringBuilder();
        for (String part : new String[]{article.title(), article.subtitle(), DraftText.portable(article.body())})
            if (!part.isBlank()) text.append(text.length() == 0 ? "" : "\n\n").append(part);
        reader.menus.copy(text.toString(), "Article copied");
    }

    private void delete() {
        if (!active()) return;
        show(reader.readerDialog().setTitle("Delete this draft?").setMessage("This can’t be undone. Its older versions go too.").danger()
            .setNegativeButton("Cancel", null).setPositiveButton("Delete", (d, which) -> {
                if (!active()) return;
                main.removeCallbacks(save);
                Held words = new Held(snapshot(), settings);
                revision++;
                dirty = saving = false;
                closing(true);
                say("Deleting…");
                worker.execute(() -> {
                    boolean gone = erase(storage, index) || Prefs.settle(storage, prefix + "article", words, false);
                    main.post(() -> {
                        if (!live.getAsBoolean() || !editing()) {
                            if (!gone) saveFailed.run();
                            return;
                        }
                        if (!gone) {
                            closing(false);
                            dirty = true;
                            saveChanges();
                            reader.notice("The draft couldn’t be deleted. Try again.");
                            return;
                        }
                        page.dismiss();
                        app.sweepPictures(true);
                        reader.notice("Draft deleted");
                    });
                });
            }));
    }

    // Leaving and handing over

    private void leave() {
        if (!active()) return;
        if (blank()) { page.dismiss(); return; }
        show(sheet("Leave the article?").setMessage(dirty || saving ? "The last words are still being saved." : "Everything is saved on this phone.")
            .setPositiveButton("Leave and keep the draft", (d, which) -> saved(page::dismiss))
            .setNeutralButton("Delete the draft", (d, which) -> delete()).setNegativeButton("Keep writing", null));
    }

    private void beforePublishing() {
        if (!active() || blank()) return;
        saveChanges();
        LinearLayout steps = kit.column();
        String[][] lines = {{"copy", "Copy the text", "Title, subtitle and words"}, {"edit", "Paste it in Substack’s editor", "Choose Create, then Article"},
            {"users", "Choose who gets it", "Check the audience and the time. An email can’t be called back."}};
        for (int i = 0; i < lines.length; i++)
            steps.addView(kit.line(lines[i][0], lines[i][1], lines[i][2], null, i == 0 ? this::copy : null));
        java.util.List<View> rest = rest();
        if (!rest.isEmpty()) steps.addView(kit.line("gear", "Set the rest", rest.size() == 1 ? "One more thing, listed here" : rest.size() + " more things, listed here", kit.chevron(), () -> {
            LinearLayout list = kit.column();
            for (View one : rest()) list.addView(one);
            reader.readerDialog().kind(Panel.Kind.PAGE).setTitle("Set on Substack").setView(kit.scroll(list)).show();
        }), 2);
        show(sheet("Publish on Substack").setMessage("Substack sends the article. This draft stays here until you delete it.")
            .setView(steps).setNegativeButton("Go back", null).setPositiveButton("Open Substack", (d, which) -> {
                saved(() -> {
                    page.dismiss();
                    app.verifiedVisit("/", "Choose Create, then Article. Paste your text, then check who gets it before you publish.");
                });
            }));
    }

    /** Goes on once the phone has the last words. The article stays open when it can't write them. */
    private void saved(Runnable then) {
        if (!active()) return;
        main.removeCallbacks(save);
        saveChanges();
        int edit = revision;
        // The single writer posts the save result before this continuation.
        worker.execute(() -> main.post(() -> {
            if (!active() || revision != edit) return;
            if (dirty) reader.notice("The draft isn’t saved yet. Try again."); else then.run();
        }));
    }

    // Older versions

    private String version(int slot) { return prefix + "version-" + slot + "-"; }

    /** Keeps the present text in the ring of five. Runs on the writer. */
    private boolean keep(Article copy) {
        int slot = (current() + 1) % 5;
        java.util.List<String> texts = new java.util.ArrayList<>();
        for (String part : PARTS) texts.add(version(slot) + part);
        if (!(storage.getAll().get(prefix + "version-current") instanceof Integer)) texts.add(prefix + "version-current");
        return Prefs.spare(storage, write(version(slot), copy), (key, words) -> key.endsWith("version-current"), texts.toArray(new String[0])).putInt(prefix + "version-current", slot)
            .putLong(version(slot) + "time", System.currentTimeMillis()).commit();
    }

    /** The newest version's place, or -1. When the stored place can't be read, the times tell. */
    private int current() {
        if (storage.getAll().get(prefix + "version-current") instanceof Integer at && at >= 0 && at < 5) return at;
        int newest = -1;
        for (int i = 0; i < 5; i++) {
            long time = storage.getLong(version(i) + "time", 0);
            if (time > 0 && (newest < 0 || time > storage.getLong(version(newest) + "time", 0))) newest = i;
        }
        return newest;
    }

    private void versions() {
        if (!active()) return;
        LinearLayout list = kit.column();
        list.addView(kit.line("plus", "Keep this version", "The last five stay on this phone", null, () -> {
            if (blank()) { reader.notice("Write something first."); return; }
            Article copy = snapshot();
            sheet.dismiss();
            worker.execute(() -> {
                boolean kept = keep(copy);
                main.post(() -> { if (active()) reader.notice(kept ? "Version kept" : "The version couldn’t be kept. Try again."); });
            });
        }));
        long edited = storage.getLong(prefix + "modified", 0);
        if (!blank()) list.addView(kit.line((View) null, edited == 0 ? "Now" : big(Drafts.when(edited)),
            DraftText.count(body.getText().toString()).split(" · ")[0] + " · this one", null, kit.p.ink, null));
        int current = current();
        for (int i = 0; current >= 0 && i < 5; i++) {
            String key = version((current + 5 - i) % 5);
            if (!storage.contains(key + "time")) continue;
            Article old = read(storage, key);
            String time = Drafts.when(storage.getLong(key + "time", 0));
            list.addView(kit.offer(null, big(time), DraftText.count(old.body()),
                kit.button("Bring back", null, Kit.Look.OUTLINED, true, () -> restore(old, time)),
                () -> show(reader.readerDialog().kind(Panel.Kind.PAGE).setTitle("Older version").setView(reader.localPreview(old)))));
        }
        show(reader.readerDialog().kind(Panel.Kind.PAGE).setTitle("Older versions").setView(kit.scroll(list)));
    }

    static String big(String words) { return Character.toUpperCase(words.charAt(0)) + words.substring(1); }

    private void restore(Article old, String time) {
        Panel list = sheet;
        Article now = snapshot();
        int edit = revision;
        reader.readerDialog().setTitle("Bring back " + time + "?").setMessage("The current version stays in this list.")
            .setNegativeButton("Cancel", null).setPositiveButton("Bring back", (d, which) -> worker.execute(() -> {
                boolean kept = now.empty() || keep(now);
                main.post(() -> {
                    if (!active() || edit != revision) return;
                    if (!kept) { reader.notice("Nothing changed. The present version couldn’t be kept."); return; }
                    list.dismiss();
                    load(old);
                    body.setSelection(body.length());
                    saveChanges();
                    reader.notice("Older version is back");
                });
            })).show();
    }

    private void saveChanges() {
        if (!dirty) return;
        // The preferences instance belongs to the original owner even during proof retirement.
        int edit = revision;
        Held work = new Held(snapshot(), settings);
        SharedPreferences.Editor pending = write(prefix, work.article()).putLong(prefix + "edits", edits)
            .putLong(prefix + "modified", System.currentTimeMillis()).putInt(prefix + "cursor", body.getSelectionStart());
        if (settings.equals(PostPlan.NONE)) pending.remove(prefix + "settings");
        else pending.putString(prefix + "settings", settings.write());
        String taken = Picks.waiting(storage, prefix);
        if (!taken.isEmpty() && placed(taken)) Picks.taken(pending, prefix);
        dirty = false;
        saving = true;
        worker.execute(() -> {
            // Anything in this place that couldn't be read whole goes apart in the same write.
            Prefs.spare(storage, pending, (key, words) -> key.endsWith("settings") && PostPlan.torn(words),
                java.util.stream.Stream.concat(java.util.stream.Stream.of("settings"), java.util.Arrays.stream(PARTS)).map(part -> prefix + part).toArray(String[]::new));
            boolean saved = Prefs.settle(storage, prefix + "article", work, pending.commit());
            main.post(() -> {
                if (revision != edit) return;
                saving = false;
                if (!live.getAsBoolean()) {
                    if (!saved) saveFailed.run();
                    return;
                }
                dirty = !saved;
                say(saved ? "Saved on this phone" : "Not saved");
                if (!saved) reader.notice(editing() ? "The phone couldn’t save the draft. Keep this open." : "The article wasn’t saved.",
                    editing() ? "Retry" : "Reopen", editing() ? this::saveChanges : app::reopenArticle);
            });
        });
    }

    /** The applet goes to the back. What was typed since the last pause is written now. */
    void flush() {
        if (!editing()) return;
        main.removeCallbacks(save);
        saveChanges();
    }

    boolean finished() { return over; }

    boolean editing() { return page.isShowing(); }

    /** Opened again after an interruption, the editor leaves the keyboard for a tap. */
    void show(boolean asked) {
        if (!live.getAsBoolean() || over || page.isShowing()) return;
        page.show();
        if (dirty) main.postDelayed(save, 500);
        if (asked && blank()) Keys.open(title, Motion.PAGE);
        picked();
    }

    void close() {
        main.removeCallbacks(save);
        saveChanges();
        page.dismiss();
    }
}
