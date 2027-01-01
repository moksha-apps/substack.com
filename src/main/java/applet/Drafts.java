package applet;

import android.content.SharedPreferences;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ListView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;

/** Notes, articles and replies of one account that wait on this phone. Never website or scheduled posts. */
final class Drafts {
    private record Row(String title, String detail, long time, String search, Runnable open, Runnable erase) {}

    private final MainActivity app;
    private final Reader reader;
    private final Kit kit;
    private final Executor worker;
    private final BooleanSupplier live;
    private final SharedPreferences notes, articles, replies;
    private final FrameLayout top, body;
    private Panel panel;
    private int tab;
    private String query;
    private final String owner;
    /** Whole files that couldn't be read. They wait here until the person deletes them. */
    private List<java.io.File> files = List.of();
    private String lost = "";

    Drafts(MainActivity app, Reader reader, String owner, Executor worker, BooleanSupplier live) {
        this.app = app;
        this.reader = reader;
        this.worker = worker;
        this.live = live;
        this.owner = owner;
        kit = reader.kit;
        notes = NoteDraft.storage(app, owner);
        articles = Prefs.of(app, "article-" + owner);
        replies = Prefs.of(app, "replies-" + owner);
        top = new FrameLayout(app);
        body = new FrameLayout(app);
    }

    /** How many drafts wait for this account. */
    static int count(MainActivity app, String owner) {
        int all = NoteDraft.kept(NoteDraft.storage(app, owner)).size();
        SharedPreferences articles = Prefs.of(app, "article-" + owner);
        for (int i = 0; i < ArticleDraft.COUNT; i++) if (!ArticleDraft.read(articles, ArticleDraft.prefix(i)).empty() || articles.contains(ArticleDraft.prefix(i) + "settings")) all++;
        return all + ReplyDraft.list(Prefs.of(app, "replies-" + owner)).size();
    }

    /** What they take, with their pictures. */
    static long bytes(MainActivity app, String owner) throws java.io.IOException {
        long all = Copies.size(Pictures.folder(app, owner));
        for (String name : new String[]{"note-", "article-", "replies-"}) all += Prefs.bytes(app, name + owner);
        return all;
    }

    Panel open(int start) {
        tab = start;
        panel = reader.readerDialog().kind(Panel.Kind.PAGE).setTitle("Drafts").header(top).setView(body)
            .setBack(() -> {
                if (query == null) return false;
                query = null;
                head();
                draw();
                return true;
            }).create();
        head();
        draw();
        worker.execute(this::look);
        return panel;
    }

    /** Copies a file that can't be read apart and reads such copies. Runs on the writer. */
    private void look() {
        List<java.io.File> found = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        for (String name : new String[]{"note-", "article-", "replies-"}) {
            Prefs.preserve(app, name + owner);
            for (java.io.File file : Prefs.asides(app, name + owner)) {
                try { texts.add(new String(java.nio.file.Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8)); }
                catch (java.io.IOException unread) { continue; } // It stays, and nothing offers to delete it.
                found.add(file);
            }
        }
        if (found.isEmpty() && files.isEmpty()) return;
        body.post(() -> {
            files = found;
            lost = String.join("\n\n", texts);
            if (live.getAsBoolean() && panel.isShowing()) draw();
        });
    }

    private boolean dropFiles(List<java.io.File> shown) {
        boolean gone = true;
        for (java.io.File file : shown) gone &= Erasure.gone(file);
        if (gone) look();
        return gone;
    }

    private void head() {
        top.removeAllViews();
        if (query != null) {
            LinearLayout bar = kit.row();
            bar.setPadding(kit.dp(5), kit.dp(5), kit.dp(12), kit.dp(5));
            bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.addView(kit.icon("left", "Back", kit.p.ink, () -> panel.cancel()));
            EditText field = kit.box(reader.field("Search drafts", 120));
            field.setSingleLine(true);
            field.addTextChangedListener(new Typed(words -> { query = words; draw(); }));
            bar.addView(field, new LinearLayout.LayoutParams(0, -2, 1));
            top.addView(bar, -1, -2);
            Keys.open(field, 0);
            return;
        }
        LinearLayout whole = kit.column();
        View add = kit.icon("plus", tab == 1 ? "Write an article" : "Write a note", kit.p.accent, () -> {
            panel.dismiss();
            if (tab == 1) app.writeArticle(); else app.writeNote();
        });
        View search = kit.icon("search", "Search drafts", kit.p.ink, () -> { query = ""; head(); draw(); });
        whole.addView(tab == 2 ? kit.header("Drafts", panel::cancel, search) : kit.header("Drafts", panel::cancel, search, add));
        whole.addView(kit.tabs(false, tab, next -> { tab = next; head(); draw(); }, "Notes", "Articles", "Replies", "Scheduled"));
        top.addView(whole, -1, -2);
    }

    private void draw() {
        View next = view();
        body.removeAllViews();
        body.addView(next, -1, -1);
        if (query == null) Motion.fadeIn(next);
    }

    private View view() {
        if (query == null && tab == 3) return kit.scroll(kit.empty(false, "Scheduled posts are on Substack",
            "Substack keeps the time and sends them. You can change or cancel one there.",
            kit.button("See them on Substack", "open", Kit.Look.FILLED, false, () -> {
                panel.dismiss();
                app.verifiedVisit("/", "Choose Create, then Drafts, to see what is scheduled.");
            })));
        List<Row> rows = new ArrayList<>();
        if (query != null || tab == 0) rows.addAll(noteRows());
        if (query != null || tab == 1) rows.addAll(articleRows());
        if (query != null || tab == 2) rows.addAll(replyRows());
        rows.sort(Comparator.comparingLong(Row::time).reversed());
        if (query != null) {
            String term = query.trim().toLowerCase(java.util.Locale.ROOT);
            if (term.isEmpty()) return new View(app);
            rows.removeIf(row -> !row.search().contains(term));
            if (rows.isEmpty()) return kit.scroll(kit.empty(false, "Nothing for “" + query.trim() + "”", "Search covers notes, articles, replies and messages on this phone."));
        }
        View damage = query == null && tab == 0 ? damage() : null;
        if (rows.isEmpty() && damage != null) return kit.scroll(damage);
        if (rows.isEmpty() && tab == 2) return kit.scroll(kit.empty(false, "No replies or messages yet",
            "Draft a reply under a post or Note, or start a message in Chat."));
        if (rows.isEmpty()) return kit.scroll(tab == 1
            ? kit.empty(false, "No articles yet", "Articles you start on this phone wait here.",
                kit.button("Write an article", Kit.Look.FILLED, () -> { panel.dismiss(); app.writeArticle(); }))
            : kit.empty(false, "No drafts", "Notes you don’t finish wait here.",
                kit.button("Write a note", Kit.Look.FILLED, () -> { panel.dismiss(); app.writeNote(); })));
        // Reply drafts have no fixed slot count. Create only rows that fit the viewport.
        ListView list = new ListView(app);
        list.setItemsCanFocus(true);
        list.setDivider(null);
        if (damage != null) list.addHeaderView(damage, null, false);
        list.setAdapter(new BaseAdapter() {
            public int getCount() { return rows.size(); }
            public Row getItem(int index) { return rows.get(index); }
            public long getItemId(int index) { return index; }
            public View getView(int index, View old, ViewGroup parent) {
                Row row = getItem(index);
                if (old != null && old.getTag() == row) return old;
                String title = row.title().length() > 100 ? row.title().substring(0, 100) + "…" : row.title();
                View line = kit.line((View) null, title, row.detail(),
                    kit.icon("trash", "Delete " + title, kit.p.muted, () -> ask(row)), kit.p.ink, row.open());
                line.setTag(row);
                return line;
            }
        });
        return list;
    }

    /** Notes whose list doesn't read. They are never written over, and the person decides what happens to them. */
    private View damage() {
        if (NoteDraft.unreadable(notes)) return kit.banner("warn", "Some drafts on this phone can't be read. Nothing was removed.", "Fix", () ->
            reader.readerDialog().setTitle("Fix the drafts list?")
                .setMessage("Drafts that still read come back to the list. What can't be read is kept apart, so you can copy it.")
                .setNegativeButton("Cancel", null).setPositiveButton("Fix", (d, which) -> write(() -> NoteDraft.repair(notes),
                    "Drafts can be read again", "Your phone couldn't write that. Nothing was changed.")).show());
        String some = Prefs.damaged(notes), more = Prefs.damaged(articles), last = Prefs.damaged(replies);
        List<java.io.File> whole = files;
        List<String> parts = new ArrayList<>(List.of(some, more, last, lost));
        parts.removeIf(String::isBlank);
        String kept = String.join("\n\n", parts);
        if (kept.isEmpty() && whole.isEmpty()) return null;
        return kit.banner("info", whole.isEmpty() ? "Parts of drafts that couldn't be read are kept apart."
            : "A drafts file couldn't be read. It is kept apart, and nothing was written over it.", "See", () -> {
            Panel.Builder ask = reader.readerDialog().kind(Panel.Kind.SHEET).setTitle("Unread drafts").setMessage("Copy the text to look through it.");
            // Android's clipboard takes less than a megabyte at a time.
            int pieces = Math.max(1, (kept.length() + PIECE - 1) / PIECE);
            for (int i = 0; i < pieces; i++) {
                String piece = kept.substring(i * PIECE, Math.min(kept.length(), (i + 1) * PIECE));
                ask.item("copy", pieces == 1 ? "Copy everything" : "Copy part " + (i + 1) + " of " + pieces, null, null, false, () -> reader.menus.copy(piece, "Text copied"));
            }
            ask.item("trash", "Delete", null, null, true, () -> reader.readerDialog().setTitle("Delete this text?").setMessage("This can’t be undone.").danger()
                    .setNegativeButton("Cancel", null).setPositiveButton("Delete", (d, which) -> write(() -> Prefs.dropDamaged(notes, some) & Prefs.dropDamaged(articles, more) & Prefs.dropDamaged(replies, last) & dropFiles(whole),
                        "Deleted", "It couldn't be deleted. Try again.")).show())
                .show();
        });
    }

    private static final int PIECE = 200_000;

    private List<Row> noteRows() {
        List<Row> rows = new ArrayList<>();
        for (NoteDraft.Kept note : NoteDraft.kept(notes)) rows.add(new Row(note.text().isBlank() ? NotePlan.read(note.plan()).title() : first(note.text()),
            (query == null ? ArticleDraft.big(when(note.time())) : "Note · " + when(note.time())) + timed(note) + (note.sent() ? " · Not confirmed on Substack" : ""), note.time(), (note.text() + "\n" + NotePlan.read(note.plan()).search()).toLowerCase(java.util.Locale.ROOT),
            () -> worker.execute(() -> {
                boolean ready = NoteDraft.resume(notes, note);
                body.post(() -> {
                    if (!live.getAsBoolean()) return;
                    if (!ready) { reader.notice("That draft couldn’t be opened. It is still here."); return; }
                    panel.dismiss();
                    app.openNote();
                });
            }),
            () -> erase(() -> NoteDraft.drop(notes, note))));
        return rows;
    }

    /** The noted time is the person's own. Only Substack can keep it. */
    private String timed(NoteDraft.Kept note) {
        String time = NotePlan.read(note.plan()).time();
        return time.isEmpty() ? "" : " · For " + Later.say(kit, time) + ", not scheduled";
    }

    private List<Row> articleRows() {
        List<Row> rows = new ArrayList<>();
        for (int i = 0; i < ArticleDraft.COUNT; i++) {
            int index = i;
            String key = ArticleDraft.prefix(i);
            DraftText.Article article = ArticleDraft.read(articles, key);
            // A cleared article can still have settings, or versions to bring back.
            if (article.empty() && !articles.contains(key + "version-current") && !articles.contains(key + "settings")) continue;
            long modified = articles.getLong(key + "modified", 0);
            DraftText.Entry entry = new DraftText.Entry(i, article, modified);
            String edited = entry.modified() > 0 ? "Edited " + when(entry.modified()) + " · " : "";
            rows.add(new Row(entry.title(), (query == null ? "" : "Article · ") + edited + entry.count(), entry.modified(),
                entry.search(), () -> { panel.dismiss(); app.openArticle(index); },
                () -> erase(() -> ArticleDraft.erase(articles, index, article, modified))));
        }
        return rows;
    }

    private List<Row> replyRows() {
        List<Row> rows = new ArrayList<>();
        for (ReplyDraft draft : ReplyDraft.list(replies)) {
            ReplyDraft.Address destination = draft.address();
            String type = MainActivity.chatThread(draft.key()) ? "Message" : "Reply";
            String author = destination != null && !destination.author().isBlank() ? " to " + destination.author() : "";
            String previous = ReplyDraft.previous(draft.attempt());
            String title = first(draft.text().isBlank() ? previous : draft.text());
            String detail = type + author + (draft.edited() == 0 ? "" : " · " + when(draft.edited()))
                + (draft.attempt().isEmpty() ? "" : " · Delivery not confirmed");
            String search = (detail + "\n" + draft.text() + "\n" + previous).toLowerCase(java.util.Locale.ROOT);
            rows.add(new Row(title, detail, draft.edited(), search, () -> preview(draft, type + author),
                () -> erase(() -> !app.shut(owner) && draft.delete(replies))));
        }
        return rows;
    }

    private void preview(ReplyDraft draft, String heading) {
        if (!live.getAsBoolean() || !panel.isShowing()) return;
        if (!draft.current(replies)) { reader.notice("The draft changed. Open it in the conversation."); draw(); return; }
        LinearLayout box = kit.column();
        box.setPadding(kit.dp(18), kit.dp(6), kit.dp(18), kit.dp(14));
        TextView body = kit.text(draft.text(), 16, 400, kit.p.ink);
        body.setTextIsSelectable(draft.attempt().isEmpty());
        box.addView(body);
        if (!draft.attempt().isEmpty()) {
            box.addView(kit.note("Delivery not confirmed. Check the original conversation before sending again."));
            String previous = ReplyDraft.previous(draft.attempt());
            if (!previous.isBlank() && !previous.equals(draft.text())) {
                box.addView(kit.line("draft", "Earlier copy", null, null, null));
                box.addView(kit.text(previous, 16, 400, kit.p.ink));
            }
        }
        Panel.Builder details = reader.readerDialog().kind(Panel.Kind.SHEET).setTitle(heading)
            .setView(kit.scroll(box)).setNegativeButton("Close", null);
        if (draft.address() != null) {
            if (draft.address().chat()) box.addView(kit.note("Opening Chat can mark messages as read."));
            details.setPositiveButton("Continue in conversation", (d, i) -> {
                if (!live.getAsBoolean() || !panel.isShowing() || !draft.current(replies)) return;
                panel.dismiss();
                app.resumeReply(draft.address());
            });
        } else box.addView(kit.note("This older draft has no saved address. Open its original Note to continue."));
        details.show();
    }

    private void ask(Row row) {
        reader.readerDialog().setTitle("Delete this draft?").setMessage("This can’t be undone.").danger()
            .setNegativeButton("Cancel", null).setPositiveButton("Delete", (d, which) -> row.erase().run()).show();
    }

    private void erase(java.util.function.BooleanSupplier write) { write(write, "Draft deleted", "The draft couldn’t be deleted. Try again."); }

    private void write(java.util.function.BooleanSupplier write, String done, String failed) {
        worker.execute(() -> {
            boolean gone = write.getAsBoolean();
            body.post(() -> {
                if (!live.getAsBoolean() || !panel.isShowing()) return;
                if (gone) app.sweepPictures(true);
                reader.notice(gone ? done : failed);
                draw();
            });
        });
    }

    private static String first(String words) {
        String line = words.strip();
        int end = line.indexOf('\n');
        return end < 0 ? line : line.substring(0, end);
    }

    /** "today, 09:12", "yesterday, 09:12" or a date. */
    static String when(long time) {
        long days = java.time.temporal.ChronoUnit.DAYS.between(
            java.time.Instant.ofEpochMilli(time).atZone(java.time.ZoneId.systemDefault()).toLocalDate(), java.time.LocalDate.now());
        if (days == 0) return "today, " + DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(time));
        if (days == 1) return "yesterday, " + DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(time));
        return DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(time));
    }

    /** Text watcher that only cares about the new words. */
    static final class Typed implements android.text.TextWatcher {
        private final java.util.function.Consumer<String> changed;
        Typed(java.util.function.Consumer<String> changed) { this.changed = changed; }
        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
        @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
        @Override public void afterTextChanged(android.text.Editable value) { changed.accept(value.toString()); }
    }
}
