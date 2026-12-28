package applet;

import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.List;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Plays downloaded and free episodes on the phone, one after another. It needs no page, so reading elsewhere
 * doesn't stop it. An episode for paid readers goes to Substack's own player instead.
 */
final class Track {
    private final MainActivity app;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayDeque<String> ahead = new ArrayDeque<>();
    private final Runnable tick = () -> command("status");
    private LocalAudio audio;
    private Panel trouble;
    private int request;
    /** The episode in the player, also while it loads or after it failed. */
    JSONObject row;

    Track(MainActivity app) { this.app = app; }

    boolean on() { return row != null; }
    boolean playing(String id) { return on() && !id.isEmpty() && id.equals(Downloads.id(row)); }

    /** Starts one episode. A negative time carries on from where it stopped before. */
    void play(JSONObject episode, int from) {
        if (app.needsSoundRestore()) { app.reader.notice("Restore browser sound first"); return; }
        Downloads files = app.shelf == null ? null : app.shelf.downloads;
        boolean kept = files != null && files.has(episode);
        if (!kept && app.offline()) {
            if (on()) app.stopMedia();
            app.reader.notice("You're offline. Episodes you downloaded still play.", "View", app.reader::downloads);
            return;
        }
        show(episode);
        EpisodeProgress.Position at = app.reader.position(episode);
        try {
            app.rate = app.reader.prefs.getFloat("speed", 1);
            audio = new LocalAudio(app, episode, kept ? files.file(episode).getPath()
                : "https://api.substack.com/api/v1/audio/upload/" + episode.optString("sound") + "/src",
                from >= 0 ? from : at == null || at.ended() ? 0 : at.elapsed(), (float) app.rate, tick);
        } catch (IOException unreadable) { failed(); return; }
        app.resumeKey = audio.key;
        if (app.shelf != null) app.shelf.playing(episode);
        command("status");
    }

    /** Plays these in order, then whatever is in Up next. */
    void begin(Collection<String> links) {
        ahead.clear();
        ahead.addAll(links);
        next(true);
    }

    /** Puts an episode in the bar. The bar and an open player stay when one episode follows another. */
    private void show(JSONObject episode) {
        request++;
        silence();
        if (on()) app.player.follow(episode);
        else {
            boolean open = app.player != null && app.player.showing();
            app.release();
            app.reader.stopVoice();
            app.player = new Player(app.reader, episode);
            app.player.resize(true);
            if (open) app.player.expand();
        }
        row = episode;
    }

    private void silence() {
        handler.removeCallbacks(tick);
        if (trouble != null) trouble.dismiss();
        trouble = null;
        if (audio != null) audio.close();
        audio = null;
        app.resumeKey = "";
    }

    void command(String operation) {
        handler.removeCallbacks(tick);
        if (audio == null || app.player == null) return;
        audio.command(operation, app.rate, app.seekSeconds);
        if (audio.failed()) { failed(); return; }
        JSONObject state = audio.state();
        app.reader.recordLocal(row, audio.key, state);
        if (audio.ended()) {
            if (app.lastEpisode) app.stopMedia();
            else next(false);
            return;
        }
        app.player.update(state);
        if (state.optBoolean("loading") || !state.optBoolean("paused")) handler.postDelayed(tick, 500);
    }

    /** Moves on. Asked means the person started this, so it may open a page. */
    private void next(boolean asked) {
        silence();
        String link = ahead.pollFirst();
        if (link != null) { open(link, asked); return; }
        if (app.shelf != null && app.shelf.opened()) {
            link = app.shelf.upNext();
            if (link == null) app.stopMedia();
            else open(link, asked);
            return;
        }
        // The list comes back once the page being opened has proved whose it is.
        int mine = ++request;
        waiting();
        handler.postDelayed(() -> {
            if (mine != request || !on()) return;
            if (app.shelf != null && app.shelf.opened()) next(asked);
            else app.stopMedia();
        }, 6000);
    }

    private void open(String link, boolean asked) {
        JSONObject known = app.shelf == null ? null : app.shelf.episode(link);
        if (known != null && (app.shelf.downloads.has(known) || app.shelf.downloads.offered(known))) { play(known, -1); return; }
        String id = Downloads.id(known == null ? named(link) : known);
        if (id.isEmpty() || app.offline()) {
            app.stopMedia();
            app.reader.notice(id.isEmpty() ? "This episode can't be played here" : "You're offline. Episodes you downloaded still play.");
            return;
        }
        show(known == null ? named(link) : known);
        waiting();
        int mine = request;
        Episode.find(id, found -> {
            if (mine != request || !on()) return;
            if (found.row() != null) { play(found.row(), -1); return; }
            if (!found.reached()) { failed(); return; }
            // Only Substack's own page can play this one, and only the person decides to leave what they are reading.
            List<String> rest = new java.util.ArrayList<>(ahead);
            rest.add(0, link);
            if (asked) { app.release(); app.playPages(rest); return; }
            app.stopMedia();
            app.reader.notice("The next episode plays on its own page", "Open", () -> app.playPages(rest));
        });
    }

    private static JSONObject named(String link) {
        try { return new JSONObject().put("kind", "episode").put("target", link).put("headline", "Next episode"); }
        catch (JSONException impossible) { throw new AssertionError(impossible); }
    }

    private void waiting() {
        if (app.player == null) return;
        try { app.player.update(new JSONObject().put("loading", true).put("paused", true)); }
        catch (JSONException impossible) { throw new AssertionError(impossible); }
    }

    private void failed() {
        silence();
        request++;
        JSONObject episode = row;
        boolean kept = app.shelf != null && app.shelf.downloads.has(episode);
        try { app.player.update(new JSONObject().put("failed", true).put("paused", true)); }
        catch (JSONException impossible) { throw new AssertionError(impossible); }
        trouble = app.reader.readerDialog().setTitle("This episode won't play")
            .setMessage(kept ? "The file on this phone can't be read. Remove it and download it again." : "Substack's audio didn't load.")
            .setNegativeButton("Close", (d, i) -> app.stopMedia())
            .setPositiveButton(kept ? "Remove download" : "Try again", (d, i) -> {
                if (episode != row) return;
                if (kept) {
                    app.stopMedia();
                    if (app.shelf != null) app.shelf.downloads.remove(List.of(episode));
                } else if (episode.optString("sound").isEmpty()) open(Shelf.link(episode), true);
                else play(episode, -1);
            }).show();
    }

    void close() {
        request++;
        handler.removeCallbacksAndMessages(null);
        silence();
        ahead.clear();
        row = null;
    }
}
