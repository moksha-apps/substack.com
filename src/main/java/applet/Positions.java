package applet;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import org.json.JSONObject;

/**
 * How far each episode was heard for one account. The pages and the player share one copy, so neither writes over the
 * other. What plays while nobody is proved has a list of its own beside it, until the owner says what becomes of it.
 */
final class Positions {
    private static Positions open, aside;

    private final String owner, name;
    private final SharedPreferences store;
    private final EpisodeProgress heard;
    private boolean changed, closed;
    private long written;

    private Positions(Context app, String owner, String name) {
        this.owner = owner;
        this.name = name;
        store = Prefs.of(app, "reading-marks-" + owner);
        heard = new EpisodeProgress(store.getString(name, ""));
    }

    static Positions of(Context app, String owner) {
        if (open == null || !open.owner.equals(owner)) {
            if (open != null) open.save();
            open = new Positions(app, owner, "episodes");
        }
        return open;
    }

    /** The places of downloads that played while this account was not proved. */
    static Positions aside(Context app, String owner) {
        if (aside == null || !aside.owner.equals(owner)) {
            if (aside != null) aside.save();
            aside = new Positions(app, owner, "episodes-aside");
        }
        return aside;
    }

    int size() { return heard.size(); }

    /**
     * The owner says whether the places kept apart are theirs. Theirs replace their own places in the same episodes.
     * Both lists go to the phone in one write, and nothing changes here before it worked.
     */
    void settle(Positions apart, boolean mine, Executor files, Consumer<Boolean> done) {
        EpisodeProgress next = new EpisodeProgress(heard.snapshot());
        if (mine) next.join(apart.heard);
        SharedPreferences.Editor edit = put(store.edit(), next.snapshot());
        apart.put(edit, "");
        Handler main = new Handler(Looper.getMainLooper());
        files.execute(() -> {
            boolean saved = !Erasure.closed(owner) && edit.commit();
            main.post(() -> {
                if (closed || apart.closed) return;
                if (saved) {
                    // Either list may have moved on while the phone was writing.
                    if (mine) changed |= heard.join(apart.heard);
                    apart.heard.clear();
                    changed = apart.changed = true;
                    save();
                    apart.save();
                }
                done.accept(saved);
            });
        });
    }

    /** What this list couldn't read stays with it, and a value of another type moves aside in the same write. */
    private SharedPreferences.Editor put(SharedPreferences.Editor edit, String places) {
        Object before = store.getAll().get(name);
        if (before != null && !(before instanceof String)) edit.putString(name + "-unread", String.valueOf(before));
        return edit.putString(name, places + heard.rest());
    }

    /** The account's files are going. A copy that is still held may not bring them back. */
    static void forget(String owner) {
        if (open != null && open.owner.equals(owner)) { open.closed = true; open = null; }
        if (aside != null && aside.owner.equals(owner)) { aside.closed = true; aside = null; }
    }

    /** One name for an episode, whichever link it was opened from. */
    private static String route(String target) {
        String id = Downloads.id(target);
        return id.isEmpty() ? target : "/home/post/p-" + id;
    }

    EpisodeProgress.Position get(JSONObject row) { return heard.get(route(row.optString("target")), row.optInt("seconds")); }

    /** Notes where a player is. A pause and an end are written at once, the rest every fifteen seconds. */
    void observe(String route, String previousKey, JSONObject state) {
        if (heard.observe(route(route), previousKey, state.optString("key"), state.optString("endedKey"),
                state.optInt("elapsed", -1), state.optInt("duration", -1))) changed = true;
        if (state.optBoolean("paused") || !state.optString("endedKey").isEmpty() || SystemClock.elapsedRealtime() - written >= 15000) save();
    }

    boolean mark(JSONObject row, boolean played) {
        if (!heard.mark(route(row.optString("target")), row.optInt("seconds"), played)) return false;
        changed = true;
        save();
        return true;
    }

    void save() {
        if (!changed || closed) return;
        put(store.edit(), heard.snapshot()).apply();
        written = SystemClock.elapsedRealtime();
        changed = false;
    }
}
