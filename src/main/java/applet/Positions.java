package applet;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import org.json.JSONObject;

/** How far each episode was heard for one account. The pages and the player share one copy, so neither writes over the other. */
final class Positions {
    private static Positions open;

    private final String owner;
    private final SharedPreferences store;
    private final EpisodeProgress heard;
    private boolean changed, closed;
    private long written;

    private Positions(Context app, String owner) {
        this.owner = owner;
        store = app.getSharedPreferences("reading-marks-" + owner, Context.MODE_PRIVATE);
        heard = new EpisodeProgress(store.getString("episodes", ""));
    }

    static Positions of(Context app, String owner) {
        if (open == null || !open.owner.equals(owner)) {
            if (open != null) open.save();
            open = new Positions(app, owner);
        }
        return open;
    }

    /** The account's files are going. A copy that is still held may not bring them back. */
    static void forget(String owner) {
        if (open == null || !open.owner.equals(owner)) return;
        open.closed = true;
        open = null;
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
        store.edit().putString("episodes", heard.snapshot()).apply();
        written = SystemClock.elapsedRealtime();
        changed = false;
    }
}
