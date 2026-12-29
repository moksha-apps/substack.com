package applet;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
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

    /** The owner takes these places as their own. They replace the owner's places in the same episodes. */
    void join(Positions other) {
        changed |= heard.join(other.heard);
        save();
        other.clear();
    }

    void clear() {
        heard.clear();
        changed = true;
        save();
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
        store.edit().putString(name, heard.snapshot()).apply();
        written = SystemClock.elapsedRealtime();
        changed = false;
    }
}
