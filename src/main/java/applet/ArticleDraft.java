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

    static Article read(SharedPreferences storage, String key) {
        return Article.read(key, name -> storage.getString(name, ""));
    }

    private static final String[] PARTS = {"title", "subtitle", "body", "header", "footer"};

    /** The first unused place, or -1 when all five are taken. */
    static int free(SharedPreferences storage) {
        for (int i = 0; i < COUNT; i++) {
            String key = prefix(i);
            if (read(storage, key).empty() && !storage.contains(key + "version-current")) return i;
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
        SharedPreferences.Editor editor = storage.edit().remove(key + "cursor").remove(key + "modified").remove(key + "version-current");
        for (String part : PARTS) editor.remove(key + part);
        for (int i = 0; i < 5; i++) {
            editor.remove(key + "version-" + i + "-time");
            for (String part : PARTS) editor.remove(key + "version-" + i + "-" + part);
        }
        return editor.commit();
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
    private Panel sheet;
    private final BooleanSupplier live;
    private final Runnable saveFailed;
    private final Runnable save = this::saveChanges;
    private boolean dirty, over;
    private int revision;
    private final Executor worker;

    ArticleDraft(MainActivity app, Reader reader, int index, SharedPreferences storage, Executor worker, Runnable saveFailed, BooleanSupplier live) {
        this.app = app;
        this.reader = reader;
        this.live = live;
        this.worker = worker;
        this.saveFailed = saveFailed;
        this.index = index;
        this.storage = storage;
        kit = reader.kit;
        prefix = prefix(index);
        title = words("Title", 240, 25, 700);
        subtitle = words("Subtitle", 500, 17, 400);
        body = words("Start writing", DraftText.LIMIT, 17, 400);
        body.setMinLines(8);
        body.setLineSpacing(0, 1.35f);
        header = kit.box(reader.field("Above the article", 1000));
        footer = kit.box(reader.field("Below the article", 1000));

        LinearLayout byline = kit.row();
        byline.setGravity(Gravity.CENTER_VERTICAL);
        byline.setPadding(0, kit.dp(10), 0, kit.dp(14));
        byline.addView(reader.cards.face(reader.myFace(), reader.myName(), 26, true));
        TextView name = kit.text(reader.myName(), 14, 700, kit.p.ink);
        name.setPadding(kit.dp(9), 0, 0, 0);
        // A long name gives way, so the button stays on the screen.
        byline.addView(kit.roomy(name, 1), new LinearLayout.LayoutParams(0, -2, 1));
        byline.addView(kit.icon("plus", "Add a writer", kit.p.accent, () -> there("another writer")));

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

        load(read(storage, prefix));
        body.setSelection(Math.min(body.length(), Math.max(0, storage.getInt(prefix + "cursor", 0))));
        for (EditText field : new EditText[]{title, subtitle, body, header, footer})
            field.addTextChangedListener(new Drafts.Typed(value -> changed()));
        page = reader.readerDialog().kind(Panel.Kind.PAGE).setTitle("Article").header(top).setView(whole)
            .setBack(() -> { leave(); return true; }).setOnDismissListener(() -> {
                over = true;
                if (sheet != null) sheet.dismiss();
                main.removeCallbacks(save);
                saveChanges();
            }).create();
        say(blank() ? "Not saved yet" : "Saved on this phone");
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
        Kit.enable(next, !blank());
    }

    private boolean blank() { return title.getText().toString().isBlank() && body.getText().toString().isBlank(); }

    private void changed() {
        if (!active()) return;
        revision++;
        dirty = true;
        say(body.length() > DraftText.LIMIT - 3000 ? String.format("%,d of %,d", body.length(), DraftText.LIMIT) : "Saving…");
        main.removeCallbacks(save);
        main.postDelayed(save, 500);
    }

    private boolean active() { return live.getAsBoolean() && editing(); }

    private void show(Panel.Builder spec) { sheet = spec.show(); }

    private Panel.Builder sheet(String name) { return reader.readerDialog().kind(Panel.Kind.SHEET).setTitle(name); }

    // Text tools

    private void apply(Style style) {
        if (!active()) return;
        if (!body.isFocused()) body.requestFocus();
        int start = start(), end = style == Style.BOLD || style == Style.ITALIC || style == Style.STRIKE ? end() : lastLine();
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
            replace(start, end, DraftText.numbered(body.getText().toString(), start, end));
        });
        show(menu);
    }

    private void insert() {
        if (!active()) return;
        show(sheet("Insert").item("link", "Post or link", this::link)
            .item("quote", "Quote", () -> apply(Style.QUOTE))
            .item("code", "Code block", () -> apply(Style.CODE))
            .item("image", "Picture, audio or video", "Added in Substack’s editor", null, false, () -> there("pictures, audio and video"))
            .item("poll", "Poll, buttons or paywall", "Added in Substack’s editor", null, false, () -> there("polls, buttons and the paywall")));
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
            if (!active() || revision != edit || !link.isShowing()) return;
            String label = words.getText().toString(), address = DraftText.address(url.getText().toString());
            if (!DraftText.validLabel(label)) { words.setError("Use one line without square brackets"); return; }
            if (address == null) { url.setError("Check the address. It starts with https://"); return; }
            String source = "[" + label + "](" + address + ")";
            link.dismiss();
            replace(start, end, new DraftText.Edit(source, source.length()));
        });
        (words.length() == 0 ? words : url).requestFocus();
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
        show(sheet("Article")
            .item("eye", "Preview", this::preview)
            .item("refresh", "Older versions", this::versions)
            .item("hash", "Count", this::count)
            .item("mail", "Email header and footer", this::email)
            .item("copy", "Copy the text", this::copy)
            .item("gear", "Post settings", "Set in Substack’s editor", null, false, () -> there("the address, cover, section and tags"))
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
            {"Characters", String.format("%,d", source.length())}, {"Reading time", label.substring(split + 3).replace(" read", "")}};
        for (String[] row : rows) box.addView(kit.line((View) null, row[0], null, kit.mono(row[1], kit.p.ink), kit.p.ink, null));
        show(sheet("Count").setView(box));
    }

    private void email() {
        if (!active()) return;
        Article before = snapshot();
        LinearLayout box = kit.column();
        box.setPadding(kit.dp(16), kit.dp(4), kit.dp(16), kit.dp(20));
        box.addView(kit.note("These only show in the email, not on the web."));
        for (EditText field : new EditText[]{header, footer}) {
            if (field.getParent() instanceof android.view.ViewGroup old) old.removeView(field);
            field.setMinLines(3);
            field.setGravity(Gravity.TOP | Gravity.START);
            labelled(box, field == header ? "Header" : "Footer", field);
        }
        boolean[] kept = {false};
        Panel[] shown = {null};
        View done = kit.button("Save", null, Kit.Look.FILLED, true, () -> { kept[0] = true; shown[0].dismiss(); });
        sheet = shown[0] = reader.readerDialog().kind(Panel.Kind.PAGE).setTitle("Email header and footer")
            .header(kit.header("Email header and footer", () -> shown[0].cancel(), done)).setView(kit.scroll(box))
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
        for (String part : new String[]{article.title(), article.subtitle(), article.body()})
            if (!part.isBlank()) text.append(text.length() == 0 ? "" : "\n\n").append(part);
        reader.menus.copy(text.toString(), "Article copied");
    }

    private void delete() {
        if (!active()) return;
        show(reader.readerDialog().setTitle("Delete this draft?").setMessage("This can’t be undone. Its older versions go too.").danger()
            .setNegativeButton("Cancel", null).setPositiveButton("Delete", (d, which) -> {
                if (!active()) return;
                main.removeCallbacks(save);
                int edit = ++revision;
                worker.execute(() -> {
                    boolean gone = erase(storage, index);
                    main.post(() -> {
                        if (!active() || edit != revision) return;
                        if (!gone) { reader.notice("The draft couldn’t be deleted. Try again."); return; }
                        dirty = false;
                        page.dismiss();
                        reader.notice("Draft deleted");
                    });
                });
            }));
    }

    // Leaving and handing over

    private void leave() {
        if (!active()) return;
        if (blank()) { page.dismiss(); return; }
        show(sheet("Leave the article?").setMessage(dirty ? "The last words are still being saved." : "Everything is saved on this phone.")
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
        int slot = (storage.getInt(prefix + "version-current", -1) + 1) % 5;
        return write(version(slot), copy).putInt(prefix + "version-current", slot)
            .putLong(version(slot) + "time", System.currentTimeMillis()).commit();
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
        int current = storage.getInt(prefix + "version-current", -1);
        for (int i = 0; current >= 0 && i < 5; i++) {
            String key = version((current + 5 - i) % 5);
            if (!storage.contains(key + "time")) continue;
            Article old = read(storage, key);
            String time = Drafts.when(storage.getLong(key + "time", 0));
            list.addView(kit.offer(null, Character.toUpperCase(time.charAt(0)) + time.substring(1), DraftText.count(old.body()),
                kit.button("Bring back", null, Kit.Look.OUTLINED, true, () -> restore(old)),
                () -> show(reader.readerDialog().kind(Panel.Kind.PAGE).setTitle("Older version").setView(reader.localPreview(old)))));
        }
        show(reader.readerDialog().kind(Panel.Kind.PAGE).setTitle("Older versions").setView(kit.scroll(list)));
    }

    private void restore(Article old) {
        Panel list = sheet;
        Article now = snapshot();
        int edit = revision;
        reader.readerDialog().setTitle("Bring this one back?").setMessage("The version you have now stays in the list.")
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
        SharedPreferences.Editor pending = write(prefix, snapshot())
            .putLong(prefix + "modified", System.currentTimeMillis()).putInt(prefix + "cursor", body.getSelectionStart());
        dirty = false;
        worker.execute(() -> {
            boolean saved = pending.commit();
            main.post(() -> {
                if (revision != edit) return;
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

    /** Words that never reached the phone's storage, for a new editor on the same draft. */
    Article unsaved() { return dirty ? snapshot() : null; }

    void recover(Article words) {
        load(words);
        dirty = true;
        saveChanges();
    }

    boolean needsRecovery() { return dirty; }

    boolean finished() { return over; }

    boolean editing() { return page.isShowing(); }

    void show() {
        if (!live.getAsBoolean() || over || page.isShowing()) return;
        page.show();
        if (blank()) title.requestFocus();
    }

    void close() {
        main.removeCallbacks(save);
        saveChanges();
        page.dismiss();
    }
}
