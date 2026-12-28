package applet;

import android.content.SharedPreferences;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import computer.nirvana.moksha.client.Codec;
import computer.nirvana.moksha.javasdk.Session;
import computer.nirvana.moksha.runtime.Submission;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** One private working copy per account. A handoff never presses Post. */
final class NoteDraft {
    private final MainActivity app;
    private final Reader reader;
    private final Session session;
    private final SharedPreferences prefs;
    private final Executor main, worker;
    private final BooleanSupplier live;
    private final String scope;
    private Panel dialog;
    private boolean closed, busy;
    private Runnable flush;
    private final Runnable failed;
    private int revision;

    NoteDraft(MainActivity app, Reader reader, Session session, String scope, Executor main, Executor worker, Runnable failed, BooleanSupplier live) {
        this.app = app;
        this.reader = reader;
        this.failed = failed;
        this.session = session;
        this.scope = scope;
        this.main = main;
        this.worker = worker;
        this.live = live;
        prefs = storage(app, scope);
    }

    void close() {
        if (flush != null) flush.run();
        closed = true;
        if (dialog != null) dialog.dismiss();
        dialog = null;
    }

    private boolean active() { return !closed && live.getAsBoolean(); }

    private void notice(String message) {
        if (active()) reader.notice(message);
    }

    static SharedPreferences storage(MainActivity app, String scope) {
        return app.getSharedPreferences("note-" + scope, MainActivity.MODE_PRIVATE);
    }

    // Notes put aside. The working copy stays under "body"; the others wait in "kept".

    record Kept(String text, long time) {}

    static List<Kept> kept(SharedPreferences prefs) {
        List<Kept> notes = new ArrayList<>();
        String body = prefs.getString("body", "");
        if (!body.isBlank() && !prefs.getBoolean("transferred", false)) notes.add(new Kept(body, prefs.getLong("edited", 0)));
        List<Kept> others = aside(prefs);
        if (others != null) notes.addAll(others);
        return notes;
    }

    /** The notes put aside, or null when the list can't be read. Nothing may write over it then. */
    private static List<Kept> aside(SharedPreferences prefs) {
        List<Kept> notes = new ArrayList<>();
        try {
            JSONArray rows = new JSONArray(prefs.getString("kept", "[]"));
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                notes.add(new Kept(row.getString("text"), row.getLong("time")));
            }
        } catch (JSONException | ClassCastException broken) { return null; }
        return notes;
    }

    static boolean unreadable(SharedPreferences prefs) { return aside(prefs) == null; }

    /** What an unreadable list held, set apart by {@link #repair}. Empty when there is nothing. */
    static String damaged(SharedPreferences prefs) { return prefs.getString("damaged", ""); }

    static boolean dropDamaged(SharedPreferences prefs) { return prefs.edit().remove("damaged").commit(); }

    /** Starts a new list with the notes that still read, and keeps the old one whole beside it. */
    static boolean repair(SharedPreferences prefs) {
        if (!unreadable(prefs)) return true;
        String raw = String.valueOf(prefs.getAll().get("kept"));
        List<Kept> notes = new ArrayList<>();
        try {
            JSONArray rows = new JSONArray(raw);
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row != null && row.opt("text") instanceof String text && !text.isBlank()) notes.add(new Kept(text, row.optLong("time")));
            }
        } catch (JSONException broken) { notes.clear(); }
        String before = damaged(prefs);
        return prefs.edit().putString("damaged", before.isEmpty() ? raw : before + "\n\n" + raw).putString("kept", pack(notes)).commit();
    }

    private static String pack(List<Kept> notes) {
        JSONArray rows = new JSONArray();
        try {
            for (Kept note : notes) rows.put(new JSONObject().put("text", note.text()).put("time", note.time()));
        } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        return rows.toString();
    }

    /** Makes one note the working copy and puts the present one aside. */
    static boolean resume(SharedPreferences prefs, Kept note) {
        String body = prefs.getString("body", "");
        boolean sent = prefs.getBoolean("transferred", false);
        if (working(prefs, note)) return true;
        if (prefs.contains("pending")) return false;
        List<Kept> notes = aside(prefs);
        if (notes == null || !notes.remove(note)) return false;
        if (!body.isBlank() && !sent) notes.add(0, new Kept(body, prefs.getLong("edited", 0)));
        return prefs.edit().putString("body", note.text()).putLong("edited", note.time())
            .putString("kept", pack(notes)).remove("transferred").commit();
    }

    /** Whether this exact note, not only its words, is still the working copy. */
    private static boolean working(SharedPreferences prefs, Kept note) {
        return !prefs.getBoolean("transferred", false) && prefs.getLong("edited", 0) == note.time()
            && prefs.getString("body", "").equals(note.text());
    }

    static boolean drop(SharedPreferences prefs, Kept note) {
        List<Kept> notes = aside(prefs);
        if (notes != null && notes.remove(note)) return prefs.edit().putString("kept", pack(notes)).commit();
        if (!working(prefs, note) || prefs.contains("pending")) return false;
        return prefs.edit().remove("body").remove("edited").remove("transferred").commit();
    }

    private void pendingCopy() {
        TextView copy = reader.kit.body(prefs.getString("body", ""));
        copy.setTextIsSelectable(true);
        copy.setSaveEnabled(false);
        copy.setPadding(reader.dp(20), 0, reader.dp(20), reader.dp(12));
        dialog = reader.readerDialog().kind(Panel.Kind.SHEET).setTitle("Your note may be in Substack’s editor")
            .setMessage("Check your drafts on Substack before you send it again. The words are safe here.")
            .setView(reader.kit.scroll(copy)).setPositiveButton("Open Substack", (d, which) -> app.site(null))
            .setNegativeButton("Close", null).create();
        dialog.show();
    }

    void recover() {
        String key = prefs.getString("pending", "");
        if (!prefs.contains("pending") || !active() || busy || (dialog != null && dialog.isShowing())) return;
        String[] parts = key.split(",", -1);
        if (parts.length != 3 || parts[0].isBlank() || parts[1].isBlank() || parts[2].isBlank()) {
            pendingCopy();
            return;
        }
        Submission action = new Submission("main", "prepareNote", "note-editor", parts[0], parts[1], parts[2]);
        if (prefs.getBoolean("reviewed", false)) {
            review(action, false);
            return;
        }
        busy = true;
        session.lookup(action).whenCompleteAsync((receipt, error) -> {
            if (!active()) return;
            busy = false;
            if (error != null) { pendingCopy(); return; }
            if (receipt.isEmpty()) { clearKey(); return; }
            String status = receipt.get().getStatus();
            if (status.equals("dispatched")) {
                pendingCopy();
                return;
            }
            acknowledge(action, status);
        }, main);
    }

    private void clearKey() {
        prefs.edit().remove("pending").remove("reviewed").apply();
    }

    private void acknowledge(Submission action, String status) {
        if (!active()) return;
        String detail = switch (status) {
            case "confirmed" -> "The words reached Substack’s editor.";
            case "cancelled" -> "It was cancelled. The words are safe here.";
            default -> "Check your drafts on Substack before you send it again. The words are safe here.";
        };
        if (status.equals("confirmed")) prefs.edit().putBoolean("transferred", true).apply();
        dialog = reader.readerDialog().setTitle("Your last note")
            .setMessage(detail + " Nothing was posted from here.")
            .setPositiveButton("Got it", (d, which) -> review(action, false))
            .setNegativeButton("Open Substack", (d, which) -> app.site(null)).show();
    }

    private void review(Submission action, boolean showEditor) {
        busy = true;
        CompletableFuture.supplyAsync(() -> prefs.edit().putBoolean("reviewed", true).commit(), worker)
            .whenCompleteAsync((ok, failure) -> {
                if (!active()) return;
                if (failure != null || !ok) { busy = false; pendingCopy(); return; }
                session.markReviewed(action).whenCompleteAsync((receipt, error) -> {
                    if (!active()) return;
                    busy = false;
                    if (error == null) clearKey();
                    else if (!showEditor) { pendingCopy(); return; }
                    else notice("Substack’s answer couldn’t be checked.");
                    if (showEditor) app.site(null);
                    else if (error == null) app.reload();
                }, main);
            }, main);
    }

    private Editor editor;
    boolean editing() { return editor != null && editor.page.isShowing(); }

    /** Opens the note, with a quote or a link added at its end when one is given. */
    void edit(String add) {
        if (!active() || busy || editing() || (dialog != null && dialog.isShowing())) return;
        if (prefs.contains("pending")) { recover(); return; }
        if (add == null || !prefs.getBoolean("transferred", false) || prefs.getString("body", "").isBlank()) { open(add); return; }
        dialog = reader.readerDialog().setTitle("Start a new note?")
            .setMessage("Your last note is still here, and its words are in Substack’s editor. This copy goes. Drafts on Substack don’t change.")
            .setNegativeButton("Cancel", null).setPositiveButton("Start new", (d, which) -> {
                if (active() && !busy && !editing() && !prefs.contains("pending")) open(add);
            }).show();
    }

    private void open(String add) {
        editor = new Editor();
        dialog = editor.page;
        flush = editor;
        if (add != null) {
            String body = editor.input.getText().toString();
            boolean fresh = body.isBlank() || editor.sent;
            editor.input.setText(fresh ? "\n\n" + add : body + "\n\n" + add);
            editor.input.setSelection(fresh ? 0 : editor.input.length());
        }
        dialog.show();
        editor.input.requestFocus();
    }

    /** Every pause in typing is written to the phone. A proof change flushes the first owner's words. */
    private final class Editor implements Runnable {
        final Kit kit = reader.kit;
        final EditText input = reader.field("What’s on your mind?", 3000);
        final TextView status = kit.note("");
        final TextView next = kit.button("Next", null, Kit.Look.FILLED, true, this::send);
        final LinearLayout warning;
        final Panel page;
        Runnable after;
        boolean dirty, saving, sent = prefs.getBoolean("transferred", false);

        Editor() {
            revision = 0;
            input.setGravity(Gravity.TOP | Gravity.START);
            input.setTextSize(17);
            input.setLineSpacing(0, 1.3f);
            input.setMinLines(5);
            input.setPadding(0, kit.dp(3), 0, kit.dp(24));
            input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            input.setText(prefs.getString("body", ""));
            input.setSelection(input.length());

            LinearLayout words = kit.column();
            words.addView(kit.text(reader.myName(), 14.5f, 700, kit.p.ink));
            words.addView(input);
            LinearLayout sheet = kit.row();
            sheet.setGravity(Gravity.TOP);
            sheet.setPadding(kit.dp(16), kit.dp(14), kit.dp(16), 0);
            sheet.addView(reader.cards.face(reader.myFace(), reader.myName(), 38, true));
            LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(0, -2, 1);
            wide.setMarginStart(kit.dp(12));
            sheet.addView(words, wide);

            warning = kit.banner("info", "These words are already in Substack’s editor. Check your drafts there before you send them again.",
                "Start new", () -> reader.readerDialog().setTitle("Start a new note?").setMessage("This copy goes. Drafts on Substack don’t change.")
                    .setNegativeButton("Keep editing", null).setPositiveButton("Start new", (d, which) -> { if (active()) input.setText(""); }).show());
            warning.setVisibility(sent ? View.VISIBLE : View.GONE);

            LinearLayout body = kit.column();
            body.addView(warning);
            android.widget.ScrollView scroll = kit.scroll(sheet);
            scroll.setOnClickListener(v -> input.requestFocus());
            body.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
            status.setPadding(kit.dp(16), 0, kit.dp(16), kit.dp(8));
            status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            body.addView(status);
            body.addView(kit.tools(
                tool("image", "Add a photo or video", () -> there("a photo or video")),
                tool("poll", "Add a poll", () -> there("a poll")),
                tool("smile", "Add an emoji", () -> Emoji.pick(reader, face -> insert(face))),
                tool("link", "Add a link", this::link),
                tool("clock", "Schedule", () -> there("a time to post")),
                tool("dots", "More", this::more)));

            page = reader.readerDialog().kind(Panel.Kind.PAGE).setTitle("New note").header(head()).setView(body)
                .setBack(() -> { leave(); return true; })
                .setOnDismissListener(() -> { if (flush == this) flush = null; if (dirty) run(); }).create();
            input.addTextChangedListener(new Drafts.Typed(value -> {
                if (!active()) return;
                revision++;
                dirty = true;
                after = null;
                if (sent) { sent = false; Motion.expand(warning, false); }
                input.removeCallbacks(this);
                input.postDelayed(this, 400);
                draw(null);
            }));
            draw(null);
        }

        private View head() {
            LinearLayout bar = kit.row();
            bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.setMinimumHeight(kit.dp(56));
            bar.setPadding(kit.dp(5), kit.dp(4), kit.dp(12), kit.dp(4));
            bar.setBackground(kit.ruled(kit.p.paper));
            bar.addView(kit.icon("x", "Close", kit.p.ink, this::leave));
            bar.addView(new View(app), new LinearLayout.LayoutParams(0, 1, 1));
            bar.addView(kit.button("Drafts", null, Kit.Look.QUIET, true, () -> kept(() -> { page.dismiss(); app.showDrafts(0); })));
            LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-2, -2);
            gap.setMarginStart(kit.dp(6));
            bar.addView(next, gap);
            return bar;
        }

        private View tool(String icon, String label, Runnable action) { return kit.icon(icon, label, kit.p.accent, action); }

        private void draw(String words) {
            int length = input.length();
            boolean blank = input.getText().toString().isBlank();
            Kit.enable(next, !blank && !sent);
            status.setText(words != null ? words : length > 2700 ? length + " of 3,000" : blank ? "" : dirty || saving ? "Saving…" : "Saved on this phone");
        }

        @Override public void run() {
            input.removeCallbacks(this);
            if (!dirty) return;
            dirty = false;
            saving = true;
            int ticket = revision;
            String body = input.getText().toString();
            CompletableFuture.supplyAsync(() -> prefs.edit().putString("body", body).putLong("edited", System.currentTimeMillis())
                .remove("transferred").commit(), worker).whenCompleteAsync((saved, error) -> {
                if (ticket != revision) return;
                boolean ok = error == null && Boolean.TRUE.equals(saved);
                saving = false;
                if (!active() || !page.isShowing()) {
                    if (!ok) failed.run();
                    return;
                }
                Runnable next = after;
                after = null;
                dirty = !ok;
                draw(ok ? null : "Not saved. Copy your words, then try again.");
                if (ok && next != null) next.run();
            }, main);
        }

        /** Goes on once the phone has the last words. The editor stays open when it can't write, or when typing goes on. */
        private void kept(Runnable next) {
            if (!active() || !page.isShowing()) return;
            if (!dirty && !saving) { next.run(); return; }
            after = next;
            run();
        }

        private void leave() {
            if (!active() || !page.isShowing()) return;
            if (input.getText().toString().isBlank()) { run(); page.dismiss(); return; }
            if (sent) { page.dismiss(); return; }
            reader.readerDialog().setTitle("Leave the note?").setMessage("It can wait in Drafts on this phone.")
                .setNegativeButton("Delete", (d, which) -> close(false))
                .setPositiveButton("Save draft", (d, which) -> close(true)).show();
        }

        /** Puts the note aside or drops it. The editor stays open when the phone can't write. */
        private void close(boolean keep) {
            if (!active() || !page.isShowing()) return;
            input.removeCallbacks(this);
            if (keep && unreadable(prefs)) {
                // It stays the open note, because the list it would join can't be read.
                dirty = true;
                kept(() -> {
                    page.dismiss();
                    reader.notice("Your note is saved. The other drafts can't be read.", "See drafts", () -> app.showDrafts(0));
                });
                return;
            }
            String body = input.getText().toString();
            int ticket = ++revision;
            CompletableFuture.supplyAsync(() -> {
                SharedPreferences.Editor write = prefs.edit().remove("body").remove("edited").remove("transferred");
                if (keep) {
                    List<Kept> notes = aside(prefs);
                    if (notes == null) return false;
                    notes.add(0, new Kept(body, System.currentTimeMillis()));
                    write.putString("kept", pack(notes));
                }
                return write.commit();
            }, worker).whenCompleteAsync((saved, error) -> {
                if (!active() || ticket != revision) return;
                if (error != null || !saved) {
                    dirty = true;
                    draw("Not saved. Copy your words, then try again.");
                    return;
                }
                dirty = saving = false;
                page.dismiss();
                if (keep) reader.notice("Saved to drafts", "Open", () -> app.showDrafts(0));
                else notice("Note deleted");
            }, main);
        }

        private void insert(String words) {
            int start = Math.max(0, Math.min(input.getSelectionStart(), input.getSelectionEnd()));
            int end = Math.max(start, Math.max(input.getSelectionStart(), input.getSelectionEnd()));
            input.getText().replace(start, end, words);
        }

        private void link() {
            EditText address = kit.box(reader.field("https://", 2048));
            address.setSingleLine(true);
            address.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
            LinearLayout box = kit.column();
            box.setPadding(kit.dp(16), kit.dp(4), kit.dp(16), kit.dp(8));
            box.addView(address);
            Panel sheet = reader.readerDialog().kind(Panel.Kind.SHEET).setTitle("Add a link").setView(box)
                .setPositiveButton("Add link", null).setNegativeButton("Cancel", null).show();
            sheet.getButton(Panel.POSITIVE).setOnClickListener(v -> {
                String url = DraftText.address(address.getText().toString());
                if (url == null) { address.setError("Check the address. It starts with https://"); return; }
                sheet.dismiss();
                if (active()) insert((input.length() == 0 ? "" : "\n") + url);
            });
            address.requestFocus();
        }

        /** Photos, polls and times belong to Substack's own editor. */
        private void there(String what) {
            reader.readerDialog().setTitle("Substack adds " + what)
                .setMessage("Write your words here first. Next puts them in Substack’s editor, where you add " + what + " and post.")
                .setPositiveButton("Next", (d, which) -> send()).setNegativeButton("Keep writing", null).show();
        }

        private void more() {
            reader.readerDialog().kind(Panel.Kind.SHEET).setTitle("This note")
                .item("chat", "Who can reply", "Chosen in Substack’s editor", null, false, () -> there("who can reply"))
                .item("draft", "Save to drafts", null, null, false, () -> { if (!input.getText().toString().isBlank()) close(true); })
                .item("copy", "Copy the words", null, null, false, () -> reader.menus.copy(input.getText().toString(), "Words copied"))
                .show();
        }

        private void send() {
            String body = input.getText().toString();
            if (body.isBlank()) { reader.notice("Write something first."); return; }
            if (!active() || busy || sent) return;
            kept(() -> {
                if (busy) return;
                page.dismiss();
                notice("Opening Substack’s editor…");
                prepare(body);
            });
        }
    }

    private void prepare(String body) {
        busy = true;
        session.actionRevision("main", "prepareNote", "note-editor").whenCompleteAsync((revision, failure) -> {
            if (!active()) return;
            if (failure != null) { busy = false; notice("Substack’s editor didn’t open. The words are safe here."); return; }
            String id = UUID.randomUUID().toString(), attempt = UUID.randomUUID().toString();
            Submission action = new Submission("main", "prepareNote", "note-editor", id, attempt, revision);
            CompletableFuture.supplyAsync(() -> prefs.edit().putString("pending", id + "," + attempt + "," + revision)
                .putBoolean("reviewed", false).putString("body", body).commit(), worker)
                .whenCompleteAsync((ok, error) -> {
                    if (!active()) return;
                    if (error != null || !ok) { busy = false; notice("The note couldn’t be saved, so nothing was sent."); return; }
                    session.accountScope("main").whenCompleteAsync((owner, missing) -> {
                        if (!active()) return;
                        if (missing != null || !owner.filter(scope::equals).isPresent()) {
                            busy = false;
                            clearKey();
                            close();
                            app.reload();
                            return;
                        }
                        dispatch(body, action);
                    }, main);
                }, main);
        }, main);
    }

    private void dispatch(String body, Submission action) {
        String payload = "{\"text\":" + JSONObject.quote(body) + "}";
        session.perform(action, payload, new Codec<String>() {
            public String encode(String value) { return value; }
            public String decode(String value) { return value; }
        }).getOutcome().whenCompleteAsync((receipt, error) -> {
            if (!active()) return;
            busy = false;
            if (error != null || receipt == null) { notice("Substack didn’t confirm it. Check your drafts there."); recover(); }
            else if ("confirmed".equals(receipt.getStatus())) {
                prefs.edit().putBoolean("transferred", true).apply();
                review(action, true);
            }
            else if ("cancelled".equals(receipt.getStatus())) {
                notice("Cancelled. The words are safe here.");
                recover();
            }
            else if (!"dispatched".equals(receipt.getStatus())) acknowledge(action, receipt.getStatus());
            else notice("Still waiting for Substack. Check your drafts there.");
        }, main);
    }
}
