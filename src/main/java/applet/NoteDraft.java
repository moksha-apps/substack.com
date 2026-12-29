package applet;

import android.content.SharedPreferences;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * One private working copy per account. Substack's own editor posts it: the words are copied and the site opens.
 * A copy stays here until the person deletes it, also when its words may be in Substack's editor already.
 */
final class NoteDraft {
    private final MainActivity app;
    private final Reader reader;
    private final SharedPreferences prefs;
    private final Executor main, worker;
    private final BooleanSupplier live;
    private Panel dialog;
    private boolean closed;
    private Runnable flush;
    private final Runnable failed;
    private int revision;
    private final String scope;

    NoteDraft(MainActivity app, Reader reader, String scope, Executor main, Executor worker, Runnable failed, BooleanSupplier live) {
        this.app = app;
        this.reader = reader;
        this.failed = failed;
        this.main = main;
        this.worker = worker;
        this.live = live;
        this.scope = scope;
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
        return Prefs.of(app, "note-" + scope);
    }

    // Notes put aside. The working copy stays under "body"; the others wait in "kept".

    /** The words may be in Substack's editor when they were sent there. Only the person can say, after looking. */
    record Kept(String text, long time, boolean sent, String plan) {
        boolean empty() { return text.isBlank() && NotePlan.read(plan).bare() && !NotePlan.torn(plan); }
    }

    /** Earlier versions left "pending" while Substack had not answered. */
    private static boolean sent(SharedPreferences prefs) {
        // An answer of another type can't be read, so the words may be there.
        Object transferred = prefs.getAll().get("transferred");
        return transferred != null && !Boolean.FALSE.equals(transferred) || prefs.contains("pending");
    }

    /** The open note. Words whose last write failed come before what the phone holds. */
    private static Kept working(SharedPreferences prefs) {
        if (Prefs.held(prefs, "note") instanceof Kept held) return held;
        return new Kept(prefs.getString("body", ""), prefs.getLong("edited", 0), sent(prefs), prefs.getString("plan", ""));
    }

    /** Leaves no working copy. */
    private static SharedPreferences.Editor emptied(SharedPreferences prefs) {
        return settled(prefs).remove("body").remove("edited").remove("plan");
    }

    /** Every change that takes over the working copy ends here. Words that wait in memory are let go when it is written. */
    private static boolean done(SharedPreferences prefs, boolean written) { return written && Prefs.settle(prefs, "note", null, true); }

    /** What the working copy holds and this edit can't read stays on the phone, apart from the notes. */
    private static SharedPreferences.Editor spared(SharedPreferences prefs, SharedPreferences.Editor edit) {
        return Prefs.spare(prefs, edit, (key, words) -> key.equals("plan") && NotePlan.torn(words), "body", "plan", "copied");
    }

    /** The same for a write that leaves "copied" alone. */
    private static SharedPreferences.Editor torn(SharedPreferences prefs, SharedPreferences.Editor edit) {
        return Prefs.spare(prefs, edit, (key, words) -> key.equals("plan") && NotePlan.torn(words), "body", "plan");
    }

    /** Nothing is open about where the working copy went. */
    private static SharedPreferences.Editor settled(SharedPreferences prefs) {
        return Picks.clear(prefs.edit(), "").remove("transferred").remove("pending").remove("reviewed").remove("looked")
            .remove("attempt").remove("copied").remove("seen");
    }

    /**
     * What a visit can answer for: this one time the words were copied, and the words as they are now. Empty when
     * the note was never copied. A look at Substack counts only for the same mark.
     */
    private static String mark(SharedPreferences prefs) {
        String attempt = prefs.getString("attempt", "");
        return attempt.isEmpty() ? "" : attempt + ":" + prefs.getString("body", "");
    }

    /** Written when Substack is really on the screen. The note may have changed or gone since the visit was asked for. */
    private void seen(String mark) {
        worker.execute(() -> {
            if (!app.shut(scope) && sent(prefs) && mark.equals(mark(prefs))) prefs.edit().putString("seen", mark).commit();
        });
    }

    /** Puts the working copy with the other drafts, so another note can begin. */
    private static boolean putAside(SharedPreferences prefs, boolean sent) {
        Kept note = working(prefs);
        if (note.empty()) return done(prefs, spared(prefs, emptied(prefs)).commit());
        List<Kept> notes = aside(prefs);
        if (notes == null) return false;
        notes.add(0, new Kept(note.text(), note.time(), sent, note.plan()));
        // The list takes this plan as it is, so it needs no second copy.
        return done(prefs, Prefs.spare(prefs, emptied(prefs), (key, words) -> key.equals("plan") && NotePlan.torn(words) && !words.equals(note.plan()), "body", "plan", "copied").putString("kept", pack(notes)).commit());
    }

    /**
     * Not finding the note proves nothing, as opening Substack never shows every place it can be. The words that were
     * copied stay in the list as not confirmed, and the working copy can be written on and copied again.
     */
    private static boolean unfound(SharedPreferences prefs) {
        Kept note = working(prefs);
        String copied = prefs.getString("copied", "");
        Kept old = new Kept(copied.isBlank() ? note.text() : copied, note.time(), true, note.plan());
        List<Kept> notes = aside(prefs);
        if (notes == null) return false;
        if (!old.empty() && notes.stream().noneMatch(one -> one.sent() && one.text().equals(old.text()) && one.plan().equals(old.plan()))) notes.add(0, old);
        return Prefs.spare(prefs, settled(prefs), "copied").putString("kept", pack(notes)).commit();
    }

    static List<Kept> kept(SharedPreferences prefs) {
        List<Kept> notes = new ArrayList<>();
        Kept open = working(prefs);
        if (!open.empty()) notes.add(open);
        List<Kept> others = aside(prefs);
        if (others != null) notes.addAll(others);
        return notes;
    }

    /**
     * The notes put aside, or null when any part of the list can't be read. Nothing may write over it then. The
     * stored types are looked at first, because a usual value in place of a damaged one would hide the damage.
     */
    private static List<Kept> aside(SharedPreferences prefs) {
        List<Kept> notes = new ArrayList<>();
        Object stored = prefs.getAll().get("kept");
        if (stored == null) return notes;
        if (!(stored instanceof String list)) return null;
        try {
            JSONArray rows = new JSONArray(list);
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                Object sent = row.opt("sent"), plan = row.opt("plan");
                int known = 2 + (sent == null ? 0 : 1) + (plan == null ? 0 : 1);
                if (!(row.opt("text") instanceof String text) || !(row.opt("time") instanceof Number time) || row.length() != known
                    || sent != null && !(sent instanceof Boolean) || plan != null && !(plan instanceof String)) return null;
                notes.add(new Kept(text, time.longValue(), Boolean.TRUE.equals(sent), plan == null ? "" : (String) plan));
            }
        } catch (JSONException broken) { return null; }
        return notes;
    }

    static boolean unreadable(SharedPreferences prefs) { return aside(prefs) == null; }

    /** Starts a new list with the notes that still read, and keeps the old one whole beside it. */
    static boolean repair(SharedPreferences prefs) {
        if (!unreadable(prefs)) return true;
        String raw = String.valueOf(prefs.getAll().get("kept"));
        List<Kept> notes = new ArrayList<>();
        try {
            JSONArray rows = new JSONArray(raw);
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row == null || !(row.opt("text") instanceof String text)) continue;
                // An answer that can't be read leaves it open whether the words are on Substack.
                Object sent = row.opt("sent");
                Kept note = new Kept(text, row.optLong("time"), sent != null && !Boolean.FALSE.equals(sent), row.optString("plan"));
                if (!note.empty()) notes.add(note);
            }
        } catch (JSONException broken) { notes.clear(); }
        return prefs.edit().putString("damaged", Prefs.apart(prefs, raw)).putString("kept", pack(notes)).commit();
    }

    private static String pack(List<Kept> notes) {
        JSONArray rows = new JSONArray();
        try {
            for (Kept note : notes) {
                JSONObject row = new JSONObject().put("text", note.text()).put("time", note.time()).put("sent", note.sent());
                rows.put(note.plan().isEmpty() ? row : row.put("plan", note.plan()));
            }
        } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        return rows.toString();
    }

    /** Makes one note the working copy and puts the present one aside. */
    static boolean resume(SharedPreferences prefs, Kept note) {
        Kept open = working(prefs);
        if (open.equals(note)) return true;
        List<Kept> notes = aside(prefs);
        if (notes == null || !notes.remove(note)) return false;
        if (!open.empty()) notes.add(0, open);
        return done(prefs, spared(prefs, settled(prefs).putString("body", note.text()).putString("plan", note.plan()).putLong("edited", note.time())
            .putBoolean("transferred", note.sent()).putString("kept", pack(notes))).commit());
    }

    static boolean drop(SharedPreferences prefs, Kept note) {
        // Details that don't read were never on the screen, so deleting the note keeps them apart.
        if (working(prefs).equals(note)) return done(prefs, spared(prefs, emptied(prefs)).commit());
        List<Kept> notes = aside(prefs);
        if (notes == null || !notes.remove(note)) return false;
        SharedPreferences.Editor edit = prefs.edit().putString("kept", pack(notes));
        return (NotePlan.torn(note.plan()) ? edit.putString("damaged", Prefs.apart(prefs, note.plan())) : edit).commit();
    }

    private Editor editor;
    boolean editing() { return editor != null && editor.page.isShowing(); }

    /** The applet goes to the back. What was typed since the last pause is written now. */
    void flush() { if (flush != null && editing()) flush.run(); }

    /** A picture arrived. An open editor shows it now, otherwise the next one does. */
    void picked() { if (active() && editing()) editor.takePicture(); }

    /** Opens the note, with a quote or a link added at its end when one is given. */
    void edit(String add) {
        if (!active() || editing() || (dialog != null && dialog.isShowing())) return;
        if (add == null || !sent(prefs)) { open(add); return; }
        // The last note may be on Substack. It waits in Drafts, and this one begins empty.
        CompletableFuture.supplyAsync(() -> putAside(prefs, true), worker).whenCompleteAsync((moved, error) -> {
            if (!active() || editing() || (dialog != null && dialog.isShowing())) return;
            open(add);
            if (error != null || !moved) reader.notice("Your last note couldn't move to Drafts, so it is still here above the new words.");
        }, main);
    }

    /** Opens the editor again after an interruption. Nobody pressed anything, so the keyboard waits for a tap. */
    void resume() {
        resumed = true;
        edit(null);
        resumed = false;
    }

    private boolean resumed;

    private void open(String add) {
        editor = new Editor();
        dialog = editor.page;
        flush = editor;
        if (add != null) {
            String body = editor.input.getText().toString();
            boolean fresh = body.isBlank();
            editor.input.setText(fresh ? "\n\n" + add : body + "\n\n" + add);
            editor.input.setSelection(fresh ? 0 : editor.input.length());
        }
        dialog.show();
        if (!resumed) Keys.open(editor.input, Motion.PAGE);
    }

    /** Every pause in typing is written to the phone. A proof change flushes the first owner's words. */
    private final class Editor implements Runnable {
        final Kit kit = reader.kit;
        final EditText input = reader.field("What’s on your mind?", 3000);
        final TextView status = kit.note("");
        final TextView next = kit.button("Copy and open", null, Kit.Look.FILLED, true, this::send);
        final LinearLayout warning;
        final Panel page;
        Runnable after;
        final Kept open = working(prefs);
        boolean dirty = Prefs.held(prefs, "note") != null, saving, sent = sent(prefs);
        /** The last change to this note is on its way: put aside, deleted or handed over. Nothing else writes until it is known. */
        boolean closing;
        /** Which edit of the draft this is. A picture asked for in another one doesn't go in by itself. */
        long edits = Picks.edits(prefs, "") + (dirty ? 1 : 0);
        NotePlan plan = NotePlan.read(open.plan());
        private final Pen pen = new Pen(reader);
        final LinearLayout extras = kit.column(), late = kit.column();

        Editor() {
            revision = 0;
            input.setGravity(Gravity.TOP | Gravity.START);
            input.setTextSize(17);
            input.setLineSpacing(0, 1.3f);
            input.setPadding(0, kit.dp(3), 0, kit.dp(16));
            input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            input.setText(open.text());
            input.setSelection(input.length());

            LinearLayout words = kit.column();
            words.addView(kit.text(reader.myName(), 14.5f, 700, kit.p.ink));
            words.addView(input);
            words.addView(extras);
            LinearLayout sheet = kit.row();
            sheet.setGravity(Gravity.TOP);
            sheet.setPadding(kit.dp(16), kit.dp(14), kit.dp(16), 0);
            sheet.addView(reader.cards.face(reader.myFace(), reader.myName(), 38, true));
            LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(0, -2, 1);
            wide.setMarginStart(kit.dp(12));
            sheet.addView(words, wide);

            warning = kit.banner("info", "These words may already be in Substack’s editor. Look there before you send them again.",
                "Check", this::check);
            warning.setVisibility(sent ? View.VISIBLE : View.GONE);

            LinearLayout body = kit.column();
            body.addView(warning);
            LinearLayout paper = kit.column();
            paper.addView(sheet);
            // Large text leaves little room, so these rows scroll with the note instead of squeezing it.
            if (kit.large()) paper.addView(late);
            android.widget.ScrollView scroll = kit.scroll(paper);
            scroll.setOnClickListener(v -> Keys.open(input, 0));
            body.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
            status.setPadding(kit.dp(16), 0, kit.dp(16), kit.dp(8));
            status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            body.addView(status);
            if (!kit.large()) body.addView(late);
            body.addView(kit.tools(
                tool("image", "Add a photo", () -> kept(this::pick)),
                tool("poll", "Add a poll", this::poll),
                tool("smile", "Add an emoji", () -> Emoji.pick(reader, face -> insert(face))),
                tool("link", "Add a link", this::link),
                tool("clock", "Post later", this::later),
                tool("dots", "More", this::more)));

            page = reader.readerDialog().kind(Panel.Kind.PAGE).setTitle("New note").header(head()).setView(body)
                .setBack(() -> { leave(); return true; })
                .setOnDismissListener(() -> { if (flush == this) flush = null; if (dirty) run(); pen.drop(); app.sweepPictures(false); }).create();
            input.addTextChangedListener(new Drafts.Typed(value -> changed()));
            photo();
            choices();
            margins();
            draw(null);
            takePicture();
            if (dirty) input.postDelayed(this, 400);
        }

        private void changed() {
            if (!active() || closing || !pen.writes()) return;
            revision++;
            edits++;
            dirty = true;
            after = null;
            input.removeCallbacks(this);
            input.postDelayed(this, 400);
            draw(null);
        }

        private boolean blank() { return input.getText().toString().isBlank() && plan.bare(); }

        // What the note should have besides words. Substack does each of these; this keeps and shows them.

        final LinearLayout picture = kit.column(), ballot = kit.column();

        private void plan(NotePlan next) {
            if (closing) return;
            boolean photo = !next.photo().equals(plan.photo()) || !next.about().equals(plan.about());
            plan = next;
            if (photo) photo();
            margins();
            changed();
        }

        /** Runs once the phone has the last words, so the request names an edit that is written. */
        private void pick() {
            String waiting = Picks.waiting(prefs, "");
            if (waiting.isEmpty() || waiting.equals(plan.photo())) choosePhoto();
            else Picks.instead(reader, "Use it", () -> { if (active() && page.isShowing()) use(waiting); }, () -> kept(this::choosePhoto));
        }

        private void choosePhoto() {
            long at = edits;
            CompletableFuture.supplyAsync(() -> Picks.ask(prefs, "", at, 0), worker).whenCompleteAsync((ticket, error) -> {
                if (!active() || !page.isShowing()) return;
                if (ticket != null) app.pickPhoto(-1, ticket); else reader.notice("The phone couldn’t save the draft. Try again.");
            }, main);
        }

        /** The picture goes into the note as it was when the person chose it. A note that changed since asks first. */
        private void takePicture() {
            String id = Picks.waiting(prefs, "");
            if (id.isEmpty() || id.equals(plan.photo())) return;
            if (Picks.same(prefs, "", edits)) use(id);
            else input.post(() -> { if (active() && page.isShowing()) reader.notice("Your picture is ready", "Use it", () -> { if (active() && page.isShowing()) use(id); }); });
        }

        private void use(String id) {
            plan(new NotePlan(id, "", plan.choices(), plan.days(), plan.time(), plan.who()));
            input.removeCallbacks(this);
            run();
        }

        private void photo() {
            if (picture.getParent() == null) { extras.addView(picture); extras.addView(ballot); }
            picture.removeAllViews();
            if (plan.photo().isEmpty()) return;
            android.widget.FrameLayout frame = new android.widget.FrameLayout(app);
            frame.addView(Pictures.view(kit, Pictures.file(app, scope, plan.photo()), plan.about()), -1, -2);
            View cross = kit.icon("x", "Remove the photo", 0xFFFFFFFF, () ->
                plan(new NotePlan("", "", plan.choices(), plan.days(), plan.time(), plan.who())));
            cross.setBackground(kit.shape(0x99000000, 24));
            android.widget.FrameLayout.LayoutParams corner = new android.widget.FrameLayout.LayoutParams(kit.dp(48), kit.dp(48), Gravity.TOP | Gravity.END);
            corner.setMargins(0, kit.dp(6), kit.dp(6), 0);
            frame.addView(cross, corner);
            picture.addView(frame);
            LinearLayout.LayoutParams under = new LinearLayout.LayoutParams(-2, -2);
            under.topMargin = kit.dp(6);
            picture.addView(kit.button(plan.about().isEmpty() ? "Add description" : "Edit description", null, Kit.Look.OUTLINED, true, this::describe), under);
            picture.setPadding(0, 0, 0, kit.dp(16));
        }

        private void describe() {
            if (!active()) return;
            LinearLayout box = kit.column();
            box.setPadding(kit.dp(16), kit.dp(12), kit.dp(16), kit.dp(20));
            box.addView(Pictures.view(kit, Pictures.file(app, scope, plan.photo()), plan.about()));
            TextView name = kit.text("What’s in it?", 13, 700, kit.p.ink);
            name.setPadding(0, kit.dp(16), 0, kit.dp(6));
            box.addView(name);
            EditText words = kit.box(reader.field("Two people on a pier", 500));
            words.setContentDescription("What’s in it?");
            words.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            words.setMinLines(2);
            words.setGravity(Gravity.TOP | Gravity.START);
            words.setText(plan.about());
            words.setSelection(words.length());
            box.addView(words);
            TextView why = kit.note("Read aloud to people who can’t see it. It waits here, and you paste it into Substack’s editor.");
            why.setPadding(0, kit.dp(8), 0, 0);
            box.addView(why);
            Panel[] shown = {null};
            View done = kit.button("Done", null, Kit.Look.FILLED, true, () -> {
                if (active()) plan(new NotePlan(plan.photo(), words.getText().toString().strip(), plan.choices(), plan.days(), plan.time(), plan.who()));
                shown[0].dismiss();
            });
            shown[0] = reader.readerDialog().kind(Panel.Kind.PAGE).setTitle("Description")
                .header(kit.header("Description", () -> shown[0].cancel(), done)).setView(kit.scroll(box)).create();
            shown[0].show();
            Keys.open(words, Motion.PAGE);
        }

        private void poll() {
            if (!active()) return;
            if (plan.choices().isEmpty()) {
                plan(new NotePlan(plan.photo(), plan.about(), List.of("", ""), plan.days(), plan.time(), plan.who()));
                choices();
            }
            ballot.post(() -> { if (ballot.findViewWithTag("choice") instanceof EditText first) Keys.open(first, 0); });
        }

        private void choose(List<String> choices) { plan(new NotePlan(plan.photo(), plan.about(), choices, plan.days(), plan.time(), plan.who())); }

        /** The poll under the words. Typing keeps the fields; only adding or removing draws them again. */
        private void choices() {
            ballot.removeAllViews();
            if (plan.choices().isEmpty()) return;
            LinearLayout card = kit.column();
            card.setBackground(kit.outline(kit.p.card, kit.p.edge, 3));
            card.setPadding(kit.dp(12), kit.dp(4), kit.dp(4), kit.dp(4));
            LinearLayout head = kit.row();
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.addView(kit.text("Poll", 14, 700, kit.p.ink), new LinearLayout.LayoutParams(0, -2, 1));
            head.addView(kit.icon("x", "Remove the poll", kit.p.muted, () -> { choose(List.of()); choices(); }));
            card.addView(head);
            for (int i = 0; i < plan.choices().size(); i++) {
                int at = i;
                LinearLayout row = kit.row();
                row.setGravity(Gravity.CENTER_VERTICAL);
                EditText field = kit.box(reader.field("Choice " + (i + 1), 80));
                field.setSingleLine(true);
                field.setTag("choice");
                field.setContentDescription("Choice " + (i + 1));
                field.setText(plan.choices().get(i));
                field.addTextChangedListener(new Drafts.Typed(value -> {
                    List<String> now = new ArrayList<>(plan.choices());
                    if (at < now.size()) now.set(at, value);
                    choose(now);
                }));
                row.addView(field, new LinearLayout.LayoutParams(0, -2, 1));
                if (plan.choices().size() > 2) row.addView(kit.icon("minus", "Remove choice " + (i + 1), kit.p.muted, () -> {
                    List<String> now = new ArrayList<>(plan.choices());
                    now.remove(at);
                    choose(now);
                    choices();
                }));
                else row.setPadding(0, 0, kit.dp(8), 0);
                LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-1, -2);
                gap.bottomMargin = kit.dp(8);
                card.addView(row, gap);
            }
            LinearLayout ends = kit.column();
            if (plan.choices().size() < NotePlan.MOST) ends.addView(kit.button("Add a choice", "plus", Kit.Look.PLAIN, true, () -> {
                List<String> now = new ArrayList<>(plan.choices());
                now.add("");
                choose(now);
                choices();
            }), new LinearLayout.LayoutParams(-2, -2));
            LinearLayout runs = kit.line((View) null, "Runs for " + NotePlan.runs(plan.days()), null, kit.chevron(), kit.p.ink, this::length);
            runs.setBackground(kit.touch(null, 0));
            runs.setPadding(kit.dp(10), kit.dp(8), kit.dp(12), kit.dp(8));
            ends.addView(runs);
            card.addView(ends);
            ballot.addView(card);
            TextView who = kit.note("The poll waits here. You add it in Substack’s editor.");
            who.setPadding(0, kit.dp(6), 0, kit.dp(16));
            ballot.addView(who);
        }

        private void length() {
            int[] days = {1, 3, 7};
            int now = plan.days() == 7 ? 2 : plan.days() == 3 ? 1 : 0;
            reader.readerDialog().kind(Panel.Kind.SHEET).setTitle("How long does it run?")
                .options(new CharSequence[]{"1 day", "3 days", "7 days"}, now, (d, which) -> {
                    plan(new NotePlan(plan.photo(), plan.about(), plan.choices(), days[which], plan.time(), plan.who()));
                    choices();
                }).show();
        }

        private void later() {
            if (active()) Later.pick(reader, plan.time(), time -> {
                if (active()) plan(new NotePlan(plan.photo(), plan.about(), plan.choices(), plan.days(), time, plan.who()));
            });
        }

        private void audience() {
            CharSequence[] all = {"Everyone", "People I follow", "My subscribers", "My paid subscribers"};
            int now = Math.max(0, java.util.Arrays.asList(all).indexOf(plan.who()));
            reader.readerDialog().kind(Panel.Kind.SHEET).setTitle("Who can reply?")
                .setMessage("You choose the same in Substack’s editor. It shows the ones your account has.")
                .options(all, now, (d, which) -> {
                    if (active()) plan(new NotePlan(plan.photo(), plan.about(), plan.choices(), plan.days(), plan.time(), which == 0 ? "" : all[which].toString()));
                }).show();
        }

        /** The time and the audience, above the tools. */
        private void margins() {
            late.removeAllViews();
            if (!plan.time().isEmpty()) late.addView(margin("clock", Later.passed(plan.time())
                    ? Later.say(kit, plan.time()) + " has passed" : Later.say(kit, plan.time()), "You set it in Substack’s editor", "Remove the time",
                this::later, () -> plan(new NotePlan(plan.photo(), plan.about(), plan.choices(), plan.days(), "", plan.who()))));
            if (!plan.who().isEmpty()) late.addView(margin("chat", plan.who() + " can reply", "You set it in Substack’s editor", "Let everyone reply",
                this::audience, () -> plan(new NotePlan(plan.photo(), plan.about(), plan.choices(), plan.days(), plan.time(), ""))));
        }

        private View margin(String icon, String words, String detail, String remove, Runnable change, Runnable drop) {
            LinearLayout row = kit.line(kit.glyph(icon, kit.p.accent, 19), words, detail, kit.icon("x", remove, kit.p.muted, drop), kit.p.ink, change);
            row.setPadding(kit.dp(16), kit.dp(4), kit.dp(5), kit.dp(4));
            return row;
        }

        private View head() {
            LinearLayout bar = kit.row();
            bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.setMinimumHeight(kit.dp(56));
            bar.setPadding(kit.dp(5), kit.dp(4), kit.dp(12), kit.dp(4));
            bar.setBackground(kit.ruled(kit.p.paper));
            bar.addView(kit.icon("x", "Close", kit.p.ink, this::leave));
            bar.addView(new View(app), new LinearLayout.LayoutParams(0, 1, 1));
            Runnable drafts = () -> kept(() -> { page.dismiss(); app.showDrafts(0); });
            bar.addView(kit.large() ? kit.icon("draft", "Drafts", kit.p.ink, drafts) : kit.button("Drafts", null, Kit.Look.QUIET, true, drafts));
            LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-2, -2);
            gap.setMarginStart(kit.dp(6));
            bar.addView(next, gap);
            return bar;
        }

        private View tool(String icon, String label, Runnable action) { return kit.icon(icon, label, kit.p.accent, action); }

        private void draw(String words) {
            int length = input.length();
            boolean blank = blank();
            Kit.enable(next, !blank && !sent && !closing);
            status.setText(words != null ? words : length > 2700 ? length + " of 3,000" : blank ? "" : dirty || saving || closing ? "Saving…" : "Saved on this phone");
        }

        @Override public void run() {
            input.removeCallbacks(this);
            if (!dirty) return;
            dirty = false;
            saving = true;
            int ticket = revision;
            String body = input.getText().toString();
            boolean nothing = blank();
            String extra = plan.write();
            String photo = plan.photo();
            long edit = edits;
            boolean gone = sent;
            // A picture that arrived a moment ago is not in this plan yet, so only the one that is counts as taken.
            CompletableFuture.supplyAsync(() -> {
                long now = System.currentTimeMillis();
                SharedPreferences.Editor write = nothing ? emptied(prefs)
                    : (photo.equals(Picks.waiting(prefs, "")) ? Picks.taken(prefs.edit(), "") : prefs.edit()).putString("body", body).putString("plan", extra).putLong("edited", now);
                return Prefs.settle(prefs, "note", new Kept(body, now, gone, extra),
                    (nothing ? spared(prefs, write) : torn(prefs, write)).putLong("edits", edit).commit());
            }, worker).whenCompleteAsync((saved, error) -> {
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
            if (!active() || closing || !page.isShowing()) return;
            if (!dirty && !saving) { next.run(); return; }
            after = next;
            run();
        }

        private void leave() {
            if (!active() || closing || !page.isShowing()) return;
            if (blank()) { run(); page.dismiss(); return; }
            if (sent) { kept(page::dismiss); return; }
            reader.readerDialog().setTitle("Leave the note?").setMessage("It can wait in Drafts on this phone.")
                .setNegativeButton("Delete", (d, which) -> close(false))
                .setPositiveButton("Save draft", (d, which) -> close(true)).show();
        }

        /** From here no save may follow, so a pause or the end of the proof can't bring the words back. */
        private void closing(boolean now, String words) {
            closing = now;
            input.removeCallbacks(this);
            input.setEnabled(!now);
            draw(words);
        }

        /** Names this editor's move to the drafts, and what an earlier try of it put there. The writer alone uses the second. */
        private final String move = java.util.UUID.randomUUID().toString();
        private Kept moved;

        /** Puts the note aside or drops it. The editor stays open when the phone can't write. */
        private void close(boolean keep) {
            if (!active() || closing || !page.isShowing()) return;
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
            String body = input.getText().toString(), extra = plan.write();
            boolean gone = sent;
            revision++;
            long edit = ++edits;
            dirty = saving = false;
            after = null;
            closing(true, keep ? null : "Deleting…");
            CompletableFuture.supplyAsync(() -> {
                Kept words = new Kept(body, System.currentTimeMillis(), gone, extra);
                SharedPreferences.Editor write = spared(prefs, emptied(prefs)).putLong("edits", edit);
                if (keep) {
                    List<Kept> notes = aside(prefs);
                    if (notes == null) return Prefs.settle(prefs, "note", words, false);
                    // One move leaves one draft, however often it is tried.
                    if (moved != null && move.equals(prefs.getString("moved", ""))) notes.remove(moved);
                    notes.add(0, moved = words);
                    write.putString("kept", pack(notes)).putString("moved", move);
                }
                return done(prefs, write.commit()) || Prefs.settle(prefs, "note", words, false);
            }, worker).whenCompleteAsync((saved, error) -> {
                boolean ok = error == null && Boolean.TRUE.equals(saved);
                if (!active() || !page.isShowing()) {
                    if (!ok) failed.run();
                    return;
                }
                if (!ok) {
                    dirty = true;
                    closing(false, keep ? "Not saved. Copy your words, then try again." : "Not deleted. Try again.");
                    return;
                }
                page.dismiss();
                if (keep) reader.notice("Saved to drafts", "Open", () -> app.showDrafts(0));
                else { app.sweepPictures(true); notice("Note deleted"); }
            }, main);
        }

        private void insert(String words) {
            if (closing) return;
            int start = Math.max(0, Math.min(input.getSelectionStart(), input.getSelectionEnd()));
            int end = Math.max(start, Math.max(input.getSelectionStart(), input.getSelectionEnd()));
            input.getText().replace(start, end, words);
        }

        private void link() {
            reader.menus.askLink(url -> { if (active()) insert((input.length() == 0 ? "" : "\n") + url); });
        }

        private void more() {
            reader.readerDialog().kind(Panel.Kind.SHEET).setTitle("This note")
                .item("chat", "Who can reply", plan.who().isEmpty() ? "Everyone" : plan.who(), null, false, this::audience)
                .item("draft", "Save to drafts", null, null, false, () -> { if (!blank()) close(true); })
                .item("copy", "Copy the words", null, null, false, () -> reader.menus.copy(input.getText().toString(), "Words copied"))
                .show();
        }

        /** Substack posts the note. The copy here stays, marked, until the person says what became of it. */
        private void send() {
            if (blank()) { reader.notice("Write something first."); return; }
            if (!active() || closing || sent) return;
            if (plan.more()) finish(); else hand();
        }

        /** The words travel by the clipboard. Everything else is done on Substack, so it is listed before the visit. */
        private void finish() {
            LinearLayout list = kit.column();
            if (!plan.photo().isEmpty()) {
                list.addView(kit.line("image", "Add the photo", "Choose the same one from your phone", null, null));
                if (!plan.about().isEmpty()) list.addView(kit.line("text", "Describe the photo", plan.about() + "\nTap to copy it. Your words replace it on the clipboard, so you can also come back for it.",
                    kit.glyph("copy", kit.p.muted, 19), () -> reader.menus.copy(plan.about(), "Description copied")));
            }
            if (!plan.answers().isEmpty()) list.addView(kit.line("poll", "Add the poll", String.join(" · ", plan.answers()) + "\nRuns for " + NotePlan.runs(plan.days()), null, null));
            if (!plan.who().isEmpty()) list.addView(kit.line("chat", "Choose who can reply", plan.who(), null, null));
            if (!plan.time().isEmpty()) list.addView(kit.line("clock", "Set the time", Later.say(kit, plan.time())
                + (Later.passed(plan.time()) ? "\nThis time has passed. Choose another." : ""), null, null));
            boolean words = !input.getText().toString().isBlank();
            reader.readerDialog().kind(Panel.Kind.SHEET).setTitle("Finish on Substack")
                .setMessage((words ? "Your words are copied when Substack opens. " : "") + "You do the rest there:")
                .setView(kit.scroll(list)).setNegativeButton("Keep writing", null)
                .setPositiveButton(words ? "Copy and open" : "Open Substack", (d, which) -> hand()).show();
        }

        private void hand() {
            String body = input.getText().toString();
            if (!active() || closing || sent || blank()) return;
            String attempt = java.util.UUID.randomUUID().toString();
            kept(() -> write(() -> Prefs.spare(prefs, prefs.edit(), "copied").putBoolean("transferred", true).putString("attempt", attempt)
                .putString("copied", body).remove("seen").commit(), () -> {
                if (!body.isBlank()) reader.menus.copy(body, null);
                page.dismiss();
                List<String> rest = new ArrayList<>();
                if (!plan.photo().isEmpty()) rest.add("photo");
                if (!plan.answers().isEmpty()) rest.add("poll");
                if (!plan.who().isEmpty()) rest.add("who can reply");
                if (!plan.time().isEmpty()) rest.add("time");
                visit("Choose Create, then Note" + (body.isBlank() ? "" : ", and paste your words") + (rest.isEmpty() ? "" : ". Then add: " + String.join(", ", rest)));
            }));
        }

        /** Only a visit that opened lets the person answer afterwards. */
        private void visit(String hint) {
            String mark = mark(prefs);
            app.verifiedVisit("/", hint, () -> seen(mark));
        }

        /** Only looking at Substack can settle this, so the answers come after a visit. */
        private void check() {
            if (closing) return;
            if (dirty || saving) { kept(this::check); return; }
            boolean looked = !mark(prefs).isEmpty() && mark(prefs).equals(prefs.getString("seen", ""));
            String copied = prefs.getString("copied", "").strip(), now = input.getText().toString().strip();
            String changed = copied.isEmpty() || copied.equals(now) ? ""
                : "\n\nYou changed the note here since. The words you copied begin: “" + (copied.length() > 120 ? copied.substring(0, 120) + "…" : copied) + "”";
            var ask = reader.readerDialog().setTitle("Is this note on Substack?")
                .setMessage((looked ? "Whatever you answer, the words stay on this phone until you delete them."
                    : "Open Substack and look for these words in your notes and drafts. Then come back here and answer. The words stay on this phone.") + changed);
            if (!looked) ask.setNegativeButton("Cancel", null).setPositiveButton("Open Substack", (d, which) -> look());
            else ask.item("check", "It’s there", "Keep this copy in Drafts", null, false, () -> settle(() -> putAside(prefs, false), () -> {
                    page.dismiss();
                    reader.notice("Kept in Drafts until you delete it", "Open", () -> app.showDrafts(0));
                }))
                .item("edit", "I didn’t find it", "Keep writing. The copied words stay in Drafts as not confirmed", null, false, () -> settle(() -> unfound(prefs), () -> {
                    sent = false;
                    Motion.expand(warning, false);
                    draw(null);
                }))
                .item("open", "Look again", null, null, false, this::look);
            ask.show();
        }

        private void look() {
            // A note from an earlier version was never given a number.
            kept(() -> write(() -> !prefs.getString("attempt", "").isEmpty()
                    || prefs.edit().putString("attempt", java.util.UUID.randomUUID().toString()).commit(), () -> {
                page.dismiss();
                visit("Look for your note, then come back and answer");
            }));
        }

        private void settle(BooleanSupplier change, Runnable then) { kept(() -> write(change, then)); }

        /** Goes on only when the phone holds the change. */
        private void write(BooleanSupplier change, Runnable then) {
            if (closing) return;
            closing(true, null);
            CompletableFuture.supplyAsync(change::getAsBoolean, worker).whenCompleteAsync((saved, error) -> {
                if (!active() || !page.isShowing()) return;
                boolean ok = error == null && Boolean.TRUE.equals(saved);
                closing(false, ok ? null : "Not saved. Copy your words, then try again.");
                if (ok) then.run();
            }, main);
        }
    }
}
