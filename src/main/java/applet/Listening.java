package applet;

import android.text.format.Formatter;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;

/** The list of downloaded episodes. */
final class Listening {
    private final Reader reader;
    private final MainActivity app;
    private final Kit kit;
    private final Downloads store;

    Listening(Reader reader) {
        this.reader = reader;
        app = reader.app;
        kit = reader.kit;
        store = app.shelf.downloads;
        store.shut();
    }

    void downloads() {
        LinearLayout box = kit.column();
        Panel[] page = {null};
        page[0] = reader.readerDialog().kind(Panel.Kind.PAGE).plain().header(kit.header("Downloads", () -> page[0].dismiss())).setView(kit.scroll(box)).create();

        String[] shown = {null};
        Map<Downloads.Job, TextView> amounts = new HashMap<>();
        Runnable draw = () -> {
            queue(box);
            StringBuilder sign = new StringBuilder().append(reader.proven()).append(app.shelf == null).append(app.playback.tape.unclaimed()).append(frame());
            for (Downloads.Job job : line) sign.append(gone.containsKey(job) ? '!' : '+').append(job.key).append(told(job));
            for (JSONObject row : store.list()) sign.append('-').append(Downloads.id(row)).append(reader.played(row)).append(reader.named(row));
            // Progress changes the numbers only, so a row under a finger stays where it is.
            if (sign.toString().equals(shown[0])) {
                amounts.forEach((job, label) -> label.setText(amount(job)));
                return;
            }
            shown[0] = sign.toString();
            amounts.clear();
            fill(box, amounts);
        };
        page[0].setOnDismissListener(() -> {
            if (store.watcher == draw) store.watcher = null;
            if (store.page == page[0]) store.page = null;
            page[0].settled(); // It may still slide away with names on it.
        });
        store.watcher = draw;
        store.page = page[0];
        draw.run();
        page[0].show();
    }

    /** The downloads under way as they are listed, with those that just ended still in their places. */
    private final List<Downloads.Job> line = new ArrayList<>();
    /** Until when an ended one keeps its place. A second tap on its Cancel lands there and not on the next one's. */
    private final Map<Downloads.Job, Long> gone = new HashMap<>();
    private static final long TWICE = 600;

    private void queue(LinearLayout box) {
        List<Downloads.Job> waiting = store.waiting();
        long now = android.os.SystemClock.uptimeMillis();
        for (Downloads.Job job : line) if (!waiting.contains(job) && !gone.containsKey(job)) hold(box, job);
        for (Downloads.Job job : line) if (gone.getOrDefault(job, now + 1) <= now) {
            View place = lines.get(job.key);
            if (place != null && place.isPressed()) hold(box, job); else gone.remove(job);
        }
        line.removeIf(job -> !waiting.contains(job) && !gone.containsKey(job));
        for (Downloads.Job job : waiting) if (!line.contains(job)) line.add(job);
    }

    private void hold(LinearLayout box, Downloads.Job job) {
        gone.put(job, android.os.SystemClock.uptimeMillis() + TWICE);
        box.postDelayed(store::changed, TWICE);
    }

    /** What keeps its height in the list now, by what it stands for. */
    private final Map<String, View> lines = new HashMap<>();
    /** How tall each line has to be. Without its names a line stays as tall as with them, so no row moves under a finger. */
    private final Map<String, Integer> room = new HashMap<>();
    /** What those heights were measured for: with the account proved, in which window and with which lines. */
    private boolean whole;
    private String frame = "";
    private List<String> members = new ArrayList<>();

    private String frame() {
        var config = app.getResources().getConfiguration();
        return " " + config.screenWidthDp + "x" + config.screenHeightDp + "@" + config.densityDpi + "*" + config.fontScale;
    }

    /** Takes the heights on screen before the lines are drawn anew. In another window or with other lines they count no more. */
    private void measure() {
        boolean proven = reader.proven(), same = frame.equals(frame());
        // One that ended is no line of the list any more. It only keeps its own place for a moment.
        List<String> now = new ArrayList<>();
        for (Downloads.Job job : line) if (!gone.containsKey(job)) now.add(job.key);
        for (JSONObject row : store.list()) if (gone.keySet().stream().noneMatch(job -> job.id.equals(Downloads.id(row)))) now.add(Downloads.id(row));
        members.removeIf(this::ended);
        boolean alike = same && members.equals(now);
        if (proven || !alike) room.clear();
        lines.forEach((name, line) -> {
            // A line that was never laid out has no height yet.
            if (line.getHeight() > 0 && (ended(name) ? same : alike && whole && !proven)) room.put(name, line.getHeight());
        });
        members = now;
        frame = frame();
        whole = proven;
    }

    private boolean ended(String name) { return gone.keySet().stream().anyMatch(job -> job.key.equals(name)); }

    private void add(LinearLayout box, String name, View line) { add(box, name, line, line); }

    private void add(LinearLayout box, String name, View line, View part) {
        int height = room.getOrDefault(name, 0);
        if (height > 0) {
            fit(line, part, height, box.getWidth());
            part.setMinimumHeight(Math.max(part.getMinimumHeight(), height));
        }
        lines.put(name, part);
        box.addView(line);
    }

    /** Words that stand in for others take no more lines than there is room for. */
    private static void fit(View line, View part, int height, int width) {
        TextView label = first(line);
        if (label == null) return;
        for (int most = Math.min(label.getMaxLines(), 7) - 1; most > 0; most--) {
            line.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
            if (part.getMeasuredHeight() <= height) return;
            Kit.clamp(label, most);
        }
    }

    private static TextView first(View view) {
        if (view instanceof TextView label) return label;
        if (view instanceof android.view.ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            TextView label = first(group.getChildAt(i));
            if (label != null) return label;
        }
        return null;
    }

    private void fill(LinearLayout box, Map<Downloads.Job, TextView> amounts) {
        boolean proven = reader.proven();
        measure();
        lines.clear();
        box.removeAllViews();
        int waiting = proven ? app.playback.tape.unclaimed() : 0;
        if (room.containsKey("banner")) add(box, "banner", new View(app));
        if (waiting > 0) add(box, "banner", kit.banner("clock", (waiting == 1 ? "1 episode" : waiting + " episodes")
            + " played here before your account was confirmed. Those places are kept apart from yours.", "Review", this::claim));
        List<JSONObject> kept = store.list();
        List<JSONObject> played = new ArrayList<>();
        for (JSONObject row : kept) if (reader.played(row)) played.add(row);
        if (kept.isEmpty() && line.isEmpty()) {
            box.addView(kit.empty(false, "No downloads yet", "Choose Download in an episode's menu. It then plays without a connection. Paid episodes play on Substack only."));
            return;
        }
        if (!line.isEmpty()) box.addView(kit.eyebrow("Downloading"));
        for (Downloads.Job job : line) {
            boolean ended = gone.containsKey(job);
            View cancel = kit.button("Cancel", null, Kit.Look.PLAIN, true, () -> store.cancel(job));
            LinearLayout line = kit.offer(null, told(job) ? words(job.row) : "Episode", ended ? end(job) : amount(job), cancel, null);
            TextView label = ended ? null : find(line, amount(job));
            if (label != null) amounts.put(job, label);
            if (ended) {
                cancel.setEnabled(false);
                cancel.setClickable(false);
                // Someone who goes on tapping here still means the one that ended.
                line.setOnClickListener(view -> hold(box, job));
            }
            // With large text Cancel stands under the name, so the name keeps its height and not the whole line.
            add(box, job.key, line, kit.large() ? ((LinearLayout) line.getChildAt(0)).getChildAt(0) : line);
        }
        if (kept.isEmpty()) return;
        LinearLayout top = kit.row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(kit.dp(16), kit.dp(10), kit.dp(8), kit.dp(4));
        // One line for another, so the summary doesn't grow while the account is checked.
        top.addView(app.shelf == null ? Kit.clamp(kit.note("Checking your account…"), 1)
            : kit.note((kept.size() == 1 ? "1 episode" : kept.size() + " episodes") + " · " + Formatter.formatFileSize(app, store.bytes())),
            new LinearLayout.LayoutParams(0, -2, 1));
        if (!played.isEmpty()) top.addView(kit.button("Remove played", null, Kit.Look.PLAIN, true, () -> ask(played)));
        add(box, "files", top);
        for (JSONObject row : kept) {
            EpisodeProgress.Position at = reader.position(row);
            boolean named = reader.named(row);
            String detail = Cards.join(named ? row.optString("pub", row.optString("author")) : "", Formatter.formatFileSize(app, row.optLong("bytes")),
                at == null ? "" : at.ended() ? "Played" : Cards.minutes((at.duration() - at.elapsed() + 59) / 60) + " left");
            String cover = named ? row.optString("cover", row.optString("src")) : "";
            View art = cover.isEmpty() ? null : reader.cards.picture(cover, "", 3, kit.dp(44));
            if (art != null) art.setLayoutParams(new LinearLayout.LayoutParams(kit.dp(44), kit.dp(44)));
            add(box, Downloads.id(row), kit.line(art, title(row), detail, ends(row),
                kit.p.ink, () -> play(row)));
        }
    }

    private void play(JSONObject row) {
        if (app.shelf == null) { reader.notice(CHECKING); return; }
        Panel.closeAll();
        reader.play(row);
    }

    private static final String CHECKING = "Checking your account. Press Play again in a moment.";

    private View ends(JSONObject row) {
        LinearLayout ends = kit.row();
        ends.addView(new PlayKey(reader, row, title(row)).begun(Panel::closeAll), kit.dp(48), kit.dp(48));
        ends.addView(kit.icon("dots", "Options for " + title(row), kit.p.muted, () -> reader.rowMenu(row)));
        return ends;
    }

    /** The person decides whether what was heard without a confirmed account was theirs. */
    private void claim() {
        var asked = app.playback.tape.waiting(); // The answer counts for these places only, however long the question stays open.
        int waiting = asked.size();
        if (waiting == 0 || !reader.confirmed()) return;
        reader.readerDialog().setTitle("Was this you?")
            .setMessage((waiting == 1 ? "1 downloaded episode" : waiting + " downloaded episodes")
                + " played while Substack couldn't confirm your account. If it was you, those places replace your own in the same episodes.")
            .setPositiveButton("Use them", (d, i) -> settle(asked, true)).setNegativeButton("Forget them", (d, i) -> settle(asked, false)).show();
    }

    private void settle(Map<String, EpisodeProgress.Position> asked, boolean mine) {
        if (!reader.confirmed() || app.playback.tape.unclaimed() == 0) return;
        app.playback.tape.claim(asked, mine, settled -> {
            if (!reader.confirmed()) return;
            if (store.watcher != null) store.watcher.run();
            if (settled == null) { reader.notice("Your phone couldn't save that. Nothing changed.", "Try again", () -> settle(asked, mine)); return; }
            int later = asked.size() - settled.size();
            String rest = later == 0 ? "" : later == 1 ? "1 episode has played on since you were asked, so its place still waits." : later + " episodes have played on since you were asked, so their places still wait.";
            String said = settled.isEmpty() ? "" : mine ? "Those places are yours now" : "Those places are gone. Yours didn't change.";
            reader.notice(rest.isEmpty() ? said : said.isEmpty() ? rest : said + (said.endsWith(".") ? " " : ". ") + rest);
        });
    }

    private void ask(List<JSONObject> played) {
        reader.readerDialog().setTitle(played.size() == 1 ? "Remove 1 played episode?" : "Remove " + played.size() + " played episodes?")
            .setMessage("They leave this phone. You can still play them on Substack.").setNegativeButton("Cancel", null)
            .setPositiveButton("Remove", (d, i) -> { if (app.shelf != null) app.shelf.drop(played); }).show();
    }

    private static TextView find(View view, String words) {
        if (view instanceof TextView label && words.contentEquals(label.getText())) return label;
        if (view instanceof android.view.ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) {
            TextView label = find(group.getChildAt(i), words);
            if (label != null) return label;
        }
        return null;
    }

    private String title(JSONObject row) {
        return reader.named(row) ? words(row) : "Downloaded episode";
    }

    private static String words(JSONObject row) { return row.optString("headline", row.optString("text", "Episode").split("\n", 2)[0]); }

    /** Whether a download that isn't finished may show its name. Until its turn comes, only the account's own list has named it. */
    private boolean told(Downloads.Job job) { return reader.proven() || Access.marked(job.row); }

    private static String end(Downloads.Job job) { return job.stopped ? "Cancelled" : job.accepted ? "Downloaded" : "Not downloaded"; }

    private String amount(Downloads.Job job) {
        if (job.received == 0) return "Waiting";
        String got = Formatter.formatFileSize(app, job.received);
        return job.total > 0 ? got + " of " + Formatter.formatFileSize(app, job.total) : got;
    }
}
