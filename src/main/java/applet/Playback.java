package applet;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import computer.nirvana.moksha.runtime.PagePlace;
import computer.nirvana.moksha.javasdk.Session;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import org.json.JSONObject;

/**
 * The one player of this window. It shows either Substack's own player on the open page or the phone's
 * {@link Tape}, and it owns the browser's sound. Replacing a player, ending the list and losing the account
 * are {@link #clear}, {@link #stop} and {@link #leave}.
 *
 * This version plays nothing from Substack's pages. The browser is muted for as long as it runs, and an episode that
 * only its page can play is offered there instead. What the phone plays never depends on the browser.
 */
final class Playback implements Tape.Screen {
    /**
     * Whether Substack's own pages may sound here. That stays off until it is proved on a phone that a page can't be
     * heard before it was checked. Everything that opens a page's player asks this first.
     */
    private static final boolean PAGES = false;
    private final MainActivity app;
    private final Reader reader;
    final Tape tape;
    Player player;
    /** The bar belongs to the phone's player and not to a page. */
    private boolean local;
    private Panel trouble;
    private EpisodeRun episodes;
    /** The list whose first page is not open yet. */
    private EpisodeRun coming;
    private boolean controlling;
    private final ArrayDeque<String> queuedControls = new ArrayDeque<>();
    private int statusFailures;
    private final Runnable refreshPlayer = () -> send("status");
    /** The press that a page plays for. */
    private Start press;
    /** Goes up when a command must not wait for the one before it, whose answer then no longer counts. */
    private int commands;
    /** Where a page's player should start, or a negative number. */
    int startAt = -1;
    private String resumeKey = "";

    Playback(MainActivity app, Reader reader) {
        this.app = app;
        this.reader = reader;
        tape = Tape.of(app);
        var noisy = new android.content.IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if (android.os.Build.VERSION.SDK_INT >= 33) app.registerReceiver(unplugged, noisy, Context.RECEIVER_NOT_EXPORTED);
        else app.registerReceiver(unplugged, noisy);
    }

    /** The recording that is bound to the controls, or nothing. */
    String key() { return tape.on() ? tape.key() : resumeKey; }

    private double rate() { return reader.prefs.getFloat("speed", 1); }

    /** Plays a list in order. Free and downloaded episodes need no page. */
    void playAll(List<String> links) {
        if (tape.screen == this) tape.begin(links, reader.proven());
    }

    /** Plays one downloaded or free episode. */
    void play(JSONObject row, int from) {
        if (tape.screen == this) tape.play(row, from, reader.proven());
    }

    /** Pressed for a page, and nothing sounds yet. */
    private boolean due() { return tape.holds(press) && press.pending(); }

    /** Whether Play was pressed for this episode and nothing sounds yet, on the phone or on its page. */
    boolean preparing(String id) {
        return tape.playing(id) ? tape.preparing() : due() && !id.isEmpty() && id.equals(press.episode);
    }

    /** Something was pressed and doesn't sound yet, so Back is there to end it. */
    boolean pending() { return tape.awaited() || due() || waiting != null; }

    /** Whether the open page's own player has this episode. */
    boolean onPage(String id) {
        return player != null && !local && !id.isEmpty() && id.equals(Downloads.id(app.path)) && !resumeKey.isEmpty();
    }

    /** Back ends a Play that is still being prepared, wherever that is. */
    boolean giveUp() {
        if (!pending()) return false;
        // The next one in a list waits in the player instead, as the list wasn't what this press was about.
        if (tape.awaited() && !tape.chosen()) tape.command("pause"); else stop();
        return true;
    }

    /** The person leaves the applet. A Play that hasn't sounded yet stays behind, paused. */
    void leaving() {
        if (tape.awaited()) tape.command("pause");
        else if (due() || waiting != null) interrupt("");
    }

    /** The buttons on the screen that start an episode and show that it is being prepared. */
    private final java.util.Set<Runnable> keys = new java.util.HashSet<>();

    void watch(Runnable key, boolean on) { if (on) keys.add(key); else keys.remove(key); }

    void tell() {
        for (Runnable key : List.copyOf(keys)) key.run();
        app.way();
    }

    /** The small player above the tabs, if it is there. */
    android.view.View bar() { return waiting != null ? waiting : player != null && player.compact ? player : null; }

    /**
     * A line with a Stop for whatever covers the small player. It is there while an episode or the phone's voice can be
     * heard or gets ready, and goes with the sound.
     */
    android.view.View silencer() {
        Kit kit = reader.kit;
        android.widget.LinearLayout line = kit.row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setBackgroundColor(kit.p.night);
        line.setPadding(kit.dp(16), 0, kit.dp(4), 0);
        android.widget.TextView name = Kit.clamp(kit.text("", 14, 500, kit.p.onNight), 1);
        line.addView(name, new android.widget.LinearLayout.LayoutParams(0, -2, 1));
        android.widget.TextView stop = kit.button("Stop", null, Kit.Look.PLAIN, true, () -> { if (reader.aloud()) reader.stopVoice(); else stop(); });
        stop.setTextColor(kit.p.onNight);
        line.addView(stop);
        Runnable show = () -> {
            boolean voice = reader.aloud(), on = voice || tape.wanted() || player != null && !local && tape.holds(press) || waiting != null;
            line.setVisibility(on ? android.view.View.VISIBLE : android.view.View.GONE);
            if (!on) return;
            String title = voice ? reader.headline() : player == null ? "Episode" : player.headline();
            if (!title.contentEquals(name.getText())) name.setText(title);
            stop.setContentDescription(voice ? "Stop reading" : "Stop playing");
        };
        line.addOnAttachStateChangeListener(new android.view.View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(android.view.View v) { watch(show, true); show.run(); }
            @Override public void onViewDetachedFromWindow(android.view.View v) { watch(show, false); }
        });
        show.run();
        return line;
    }

    /** Says that an episode's page is on its way, above the tabs, until its player is there or the person cancels. */
    private android.view.View waiting;

    private void await(String title) {
        if (waiting != null) return;
        Kit kit = reader.kit;
        android.widget.LinearLayout bar = kit.row();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(kit.p.night);
        bar.setPadding(kit.dp(16), kit.dp(7), kit.dp(4), kit.dp(7));
        android.widget.LinearLayout words = kit.column();
        words.addView(Kit.clamp(kit.text(title, 14, 700, kit.p.onNight), 1));
        android.widget.TextView now = Kit.clamp(kit.text("", 12.5f, 400, kit.p.nightMuted), 2);
        now.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
        words.addView(now);
        bar.addView(words, new android.widget.LinearLayout.LayoutParams(0, -2, 1));
        bar.addView(Player.cancel(kit, this::stop));
        waiting = bar;
        reader.screen.addView(bar, reader.screen.indexOfChild(reader.dock), new android.widget.LinearLayout.LayoutParams(-1, -2));
        now.setText("Preparing on Substack's page…");
        tell();
    }

    private void settled() {
        if (waiting != null) reader.screen.removeView(waiting);
        waiting = null;
        tell();
    }

    /** An answer that comes later counts only for the player, the owner and the slot it was asked about. */
    private Runnable bound(Runnable then) {
        String owner = app.owner(), turn = tape.turn();
        int slot = app.slot, wish = tape.wish();
        return () -> {
            if (owner != null && owner.equals(app.owner()) && slot == app.slot && turn.equals(tape.turn()) && wish == tape.wish()) then.run();
            else reader.notice("That offer has expired. Press Play again.");
        };
    }

    /** Asks before a page opens, because that leaves what the person is reading. The browser stays as silent as it is. */
    private void offer(List<String> links, int at) {
        if (!PAGES) {
            String episode = Downloads.id(links.get(0));
            if (!tape.playing(episode)) tape.park(null, links, at, "");
            onSubstack(links.get(0), title(), tape.why(), false);
            return;
        }
        EpisodeRun first = new EpisodeRun(app.owner(), links);
        if (first.count() == 0) { reader.notice("No playable episode links"); return; }
        String id = Downloads.id(first.route());
        if (!tape.playing(id)) tape.park(null, links, at, "");
        if (restorePrompt != null) restorePrompt.dismiss();
        String title = title();
        Runnable go = bound(() -> { if (tape.playing(id)) playPages(links, at, title, tape.depart(id)); });
        String page = "Opening the page on Substack may mark it as read, and may need a tap on Substack's player.";
        restorePrompt = reader.readerDialog().setTitle(title.isEmpty() ? "Play this episode on Substack's page?" : "Play “" + title + "” on Substack's page?")
            .setMessage((tape.why().isEmpty() ? "" : tape.why() + "\n\n") + page
                + (quiet ? "\n\nThe browser is muted, so the page opens silent. Restore sound there, then tap Play on Substack's player." : ""))
            .setPositiveButton(quiet ? "Open muted" : "Open and play", (dialog, which) -> go.run())
            .setNegativeButton("Cancel", null).show();
    }

    /** Says why this one doesn't play here, and offers its page in a session of its own. Nothing opens by itself. */
    private void onSubstack(String link, String title, String why, boolean video) {
        if (restorePrompt != null) restorePrompt.dismiss();
        String kind = video ? "video" : "episode";
        Panel.Builder words = reader.readerDialog().setTitle(title.isEmpty() ? "This " + kind + " plays on Substack" : "“" + title + "” plays on Substack")
            .setMessage((why.isEmpty() ? "" : why + "\n\n") + "The applet doesn't play sound from Substack's own pages in this version. "
                + "You can open the page in a separate session. Substack may ask you to sign in there.")
            .setPositiveButton("Open on Substack", (dialog, which) -> app.outside(link))
            .setNegativeButton("Close", null);
        if (tape.on() && tape.hasNext()) {
            Runnable skip = bound(tape::skip);
            words.setNeutralButton("Play the next one", (dialog, which) -> skip.run());
        }
        restorePrompt = words.show();
    }

    /** The name of the episode in the player, or nothing while only its address is known. */
    private String title() { return tape.row().optString("headline").equals(Tape.UNNAMED) ? "" : player == null ? "" : player.headline(); }

    /** Plays from Substack's own player on each episode's page. It goes on only while the Play it came from still counts. */
    private void playPages(List<String> links, int at, String title, Start start) {
        String owner = app.owner();
        long ticket = app.generation;
        EpisodeRun run = new EpisodeRun(owner, links);
        run.pauseAt = tape.sleepAt();
        run.from = at;
        if (!tape.holds(start) || !app.current(ticket) || app.session == null || player != null) {
            park(run, "Substack is still connecting.");
            return;
        }
        coming = run;
        press = start;
        await(title.isEmpty() ? "Episode" : title);
        app.session.accountScope("main").whenCompleteAsync((proof, error) -> {
            if (coming != run) return;
            if (!app.current(ticket) || !owner.equals(app.owner()) || player != null || !tape.holds(start)) { park(run, ""); return; }
            if (error != null || proof.filter(owner::equals).isEmpty()) {
                park(run, "Substack didn't confirm your account.");
                app.fail(ticket);
                return;
            }
            coming = null;
            episodes = run;
            if (!app.path.equals(run.route())) { app.navigate(run.route()); return; }
            // It is open already, so it isn't read again.
            if (reader.page == null || reader.page.optString("media").isEmpty()) park(run, "This page has no player that the applet can start.");
            else openEpisode(reader.page, owner);
        }, app.main);
    }

    /** The Play is over before the page could sound, so the episode waits in the player. Without words nobody needs to be told. */
    private void park(EpisodeRun run, String why) {
        coming = episodes = null;
        press = null;
        settled();
        tape.park(null, run.links(), run.from, why);
        if (!why.isEmpty()) again(why);
    }

    private void again(String why) { reader.notice(why, "Try again", bound(() -> tape.command("resume"))); }

    /** Nothing sounded in time, and the press is over. */
    @Override public void late() {
        if (coming != null) park(coming, "Substack didn't confirm your account in time.");
        else if (episodes != null && player == null) park(episodes, "The episode's page didn't get ready in time.");
        else if (player != null && !local) halt("Substack's player didn't begin in time. Tap Play on its player.");
        tell();
    }

    /** The page of the next episode is here. */
    void openEpisode(JSONObject page, String owner) {
        EpisodeRun run = episodes;
        if (!PAGES || run == null || player != null || opening || page.optString("media").isEmpty()) return;
        if (!tape.holds(press)) { park(run, ""); return; }
        if (!"Audio".equals(page.optString("media")) || !run.start(owner,app.path,SystemClock.elapsedRealtime())) {
            stop();
            reader.notice("This page has no episode that the applet can start.","Open player",this::playMedia);
            return;
        }
        mount(run);
    }

    /** Opens the controls for the page's own player. That starts nothing. */
    void playMedia() {
        if (!PAGES) {
            JSONObject row = reader.original();
            String kind = reader.page == null ? "" : reader.page.optString("media");
            onSubstack("https://substack.com" + app.path, row.optString("headline"), "", !"Audio".equals(kind));
            return;
        }
        if (tape.on()) stop();
        if (player != null && player.compact) { togglePlayer(); return; }
        if (!opening) mount(null);
    }

    /** The controls are on their way, and wait until the page before them is known to be silent. */
    private boolean opening;

    private void mount(EpisodeRun run) {
        long ticket = app.generation;
        opening = false;
        if (!app.current(ticket) || player != null || app.session == null || app.owner() == null || !MainActivity.isDetail(app.path)) return;
        if (pausing) {
            opening = true;
            app.handler.postDelayed(() -> {
                if (!opening) return;
                opening = false;
                if (app.current(ticket) && episodes == run) mount(run);
            }, 150);
            return;
        }
        reader.stopVoice();
        exposedMedia = true;
        Player strip = new Player(reader, null);
        player = strip;
        startAt = run == null ? -1 : run.from;
        if (run != null) run.from = -1;
        app.session.place("main", PagePlace.TOUCH).whenCompleteAsync((placed, error) -> {
            if (!app.current(ticket) || player != strip) return;
            if (error != null || !Boolean.TRUE.equals(placed)) {
                stop();
                reader.message("Couldn’t open the player. Reload the article or open the website.", true, true);
                return;
            }
            app.root.addView(strip, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
            // A muted page only opens. What sounds there needs its own press.
            if (quiet && run != null) { tape.quit(); press = null; }
            show(strip.state());
            settled();
            send(run != null && tape.holds(press) ? "startEpisode" : "status");
        }, app.main);
    }

    /** What the page's player says, and what the applet knows about it. */
    private void show(JSONObject state) {
        try { player.update(state.put("preparing", due()).put("quiet", quiet)); }
        catch (org.json.JSONException impossible) { throw new AssertionError(impossible); }
        tell();
    }

    // Only the native controls move. The current media element, playback key,
    // timer and queued commands stay with the same mounted page.
    void togglePlayer() {
        Player strip = player;
        long ticket = app.generation;
        String owner = app.owner();
        String key = resumeKey;
        if (strip == null || !app.current(ticket) || owner == null || strip.changingSize || key.isEmpty()) return;
        boolean collapse = !strip.compact;
        strip.changingSize = true;
        app.session.accountScope("main").whenCompleteAsync((scope, error) -> {
            if (!app.current(ticket) || player != strip) return;
            if (error != null || scope.filter(owner::equals).isEmpty() || !owner.equals(app.owner())) {
                app.fail(ticket);
                return;
            }
            if (!key.equals(resumeKey)) { strip.changingSize = false; return; }
            app.session.place("main", collapse ? PagePlace.COVERED : PagePlace.TOUCH).whenCompleteAsync((placed, failure) -> {
                if (!app.current(ticket) || player != strip) return;
                strip.changingSize = false;
                if (failure != null || !Boolean.TRUE.equals(placed) || !key.equals(resumeKey)) {
                    stop();
                    reader.notice("Couldn’t switch player views","Open player",this::playMedia);
                    return;
                }
                if (strip.getParent() instanceof android.view.ViewGroup host) host.removeView(strip);
                strip.resize(collapse);
                if (!collapse) app.root.addView(strip, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
            }, app.main);
        }, app.main);
    }

    void sleepTimer(int choice, int minutes) {
        tape.sleep(minutes);
        tape.sleepPick = choice;
        if (episodes != null) episodes.pauseAt = tape.sleepAt();
        reader.notice(minutes < 0 ? "Stops after this episode" : minutes > 0 ? "Pause in " + minutes + " minutes" : "Timer off");
    }

    void speed(double value) {
        reader.prefs.edit().putFloat("speed", (float) value).apply();
        queuedControls.remove("speed");
        mediaCommand("speed");
    }

    private int seekSeconds = -1;
    private String seekKey = "";

    void seekMedia(String key, int seconds) {
        if (tape.on()) { tape.seek(key, seconds); return; }
        if (player == null || !app.current(app.generation) || key.isEmpty() || !key.equals(resumeKey)) return;
        seekKey = key;
        seekSeconds = seconds;
        queuedControls.remove("seek");
        mediaCommand("seek");
    }

    private CompletableFuture<JSONObject> control(String operation) {
        String args;
        try {
            // The page checks who and what this is for at the moment it runs.
            JSONObject all = new JSONObject().put("route", app.path).put("operation", operation).put("key", resumeKey);
            String id = Downloads.id(app.path);
            if (app.owner() != null) all.put("owner", app.owner());
            if (!id.isEmpty()) all.put("episode", id);
            if (operation.equals("speed")) all.put("rate", rate());
            if (operation.equals("seek")) all.put("seconds", seekSeconds);
            if (starts(operation)) all.put("until", System.currentTimeMillis() + (press == null ? 0 : press.left()));
            args = all.toString();
        } catch (org.json.JSONException impossible) { throw new AssertionError(impossible); }
        return app.session.control("main", "playback", args, MainActivity.JSON, value -> {
            try { return new JSONObject(value); }
            catch (Exception invalid) { throw new IllegalArgumentException(); }
        });
    }

    private static boolean starts(String operation) { return operation.equals("startEpisode") || operation.equals("resume"); }

    void mediaCommand(String operation) {
        if (tape.on()) { tape.command(operation); return; }
        if (player == null || !app.current(app.generation)) return;
        switch (operation) {
            case "pause" -> halt("");
            case "resume" -> {
                if (tape.holds(press) || resumeKey.isEmpty()) return;
                if (quiet) { soundNotice(); return; }
                press = tape.press(Downloads.id(app.path));
                show(player.state());
                send(operation);
            }
            default -> send(operation);
        }
    }

    /**
     * Pauses the page's player and ends the press it played for. This waits for no other command. Without a clear
     * answer the browser is muted and the episode waits in the player.
     */
    private void halt(String words) {
        Player strip = player;
        tape.quit();
        press = null;
        if (strip == null || local || app.session == null) return;
        int mine = ++commands;
        controlling = true;
        queuedControls.clear();
        app.handler.removeCallbacks(refreshPlayer);
        show(strip.state());
        Consumer<JSONObject> answer = state -> {
            if (mine != commands || player != strip) return;
            commands++;
            controlling = false;
            if (state == null || !state.optBoolean("paused")) {
                interrupt("Substack's player didn't confirm the pause, so the browser is muted.");
                return;
            }
            accept(strip, "pause", state);
            if (!words.isEmpty() && player == strip) reader.notice(words);
        };
        app.handler.postDelayed(() -> answer.accept(null), 2000);
        control("pause").whenCompleteAsync((state, error) -> answer.accept(error == null ? state : null), app.main);
    }

    /** Sends one command, or lets it wait for the one before it. Waiting does not make it a new Play. */
    private void send(String operation) {
        if (player == null || local || !app.current(app.generation)) return;
        if (controlling) {
            if (!operation.equals("status") && queuedControls.size() < 12 && !(starts(operation) && queuedControls.contains(operation)))
                queuedControls.addLast(operation);
            return;
        }
        Player strip = player;
        long ticket = app.generation;
        int mine = ++commands;
        controlling = true;
        app.handler.removeCallbacks(refreshPlayer);
        app.session.accountScope("main").whenCompleteAsync((scope, failure) -> {
            if (!app.current(ticket) || player != strip || mine != commands) return;
            if (failure != null || scope.isEmpty() || !scope.get().equals(app.owner())) {
                stop();
                app.fail(ticket);
                return;
            }
            // Called off while the page got ready: its player stays open and paused.
            boolean held = starts(operation) && (quiet || !due());
            boolean seek = operation.equals("seek");
            if (seek) queuedControls.remove("seek");
            String action = held || seek && !seekKey.equals(resumeKey) ? "status" : operation;
            control(action).whenCompleteAsync((state, error) -> {
                if (!app.current(ticket) || player != strip || mine != commands) return;
                controlling = false;
                if (error == null && state != null) { accept(strip, operation, state); return; }
                if (starts(action)) {
                    halt("Substack's player didn't take the start. Tap Play on its player.");
                    return;
                }
                if (operation.equals("speed") || operation.equals("captions")) {
                    reader.notice("Control unavailable on this player");
                } else if (seek || operation.equals("rewind") || operation.equals("forward")) {
                    reader.notice("Seek unconfirmed. Check the player.");
                } else if (++statusFailures >= 3) {
                    interrupt("Substack's player stopped answering, so the browser is muted.");
                    return;
                }
                proceed();
            }, app.main);
        }, app.main);
    }

    private void proceed() {
        if (!queuedControls.isEmpty()) send(queuedControls.removeFirst());
        else app.handler.postDelayed(refreshPlayer, due() ? 400 : 1200);
    }

    /** The page answered. What it says can end a press. Only a tap on its own player makes a new one. */
    private void accept(Player strip, String operation, JSONObject state) {
        statusFailures = 0;
        reader.recordProgress(app.owner(), app.path, resumeKey, state);
        EpisodeRun run = episodes;
        List<String> rest = List.of();
        if (run != null) {
            EpisodeRun.Status next = run.observe(app.owner(),app.path,state.optString("key"),
                state.optString("endedKey"),SystemClock.elapsedRealtime());
            if (next != EpisodeRun.Status.WAIT) episodes = null;
            if (next == EpisodeRun.Status.NEXT) rest = run.links();
        }
        String finished = state.optString("endedKey"), key = state.optString("key");
        if (!finished.isEmpty() && finished.equals(resumeKey) && (run != null || strip.compact)) {
            if (tape.lastEpisode()) stop();
            else { clear(); tape.carry(rest); }
            return;
        }
        sheet = state.optString("sheet", sheet);
        boolean paused = state.optBoolean("paused", true), sounds = state.optBoolean("sounding") && !quiet && !key.isEmpty();
        if (!resumeKey.equals(key)) {
            if (strip.compact) { stop(); return; }
            queuedControls.clear();
        }
        boolean fresh = resumeKey.isEmpty() && !key.isEmpty();
        resumeKey = key;
        if (!paused && !tape.holds(press)) {
            boolean tapped = !strip.compact && state.optBoolean("tapped");
            if (!tapped) {
                interrupt("Something played on the page without Play, so the browser is muted.");
                return;
            }
            if (sounds) press = tape.press(Downloads.id(app.path));
        }
        if (tape.holds(press)) {
            if (press.pending() && sounds) press.sounded();
            else if (press.pending() && state.optBoolean("refused")) {
                halt("The page wants your own tap. Tap Play on Substack's player.");
                return;
            } else if (press.heard() && paused) { tape.quit(); press = null; }
        }
        boolean heard = tape.holds(press) && press.heard();
        show(state);
        if (heard) tape.leaveQueue(Downloads.id(app.path));
        if (fresh && startAt >= 0) {
            seekKey = resumeKey;
            seekSeconds = startAt;
            startAt = -1;
            queuedControls.addLast("seek");
        }
        // A new episode takes the speed chosen last time.
        if (fresh && Math.abs(rate() - state.optDouble("rate", 1)) > .01) queuedControls.addLast("speed");
        // Once the sound plays, the article comes back above a small player.
        if (heard && !strip.settled) {
            strip.settled = true;
            if (!strip.compact && reader.hearing()) togglePlayer();
        }
        proceed();
    }

    private int pauseTicket;
    /** The document whose player was last seen here. */
    private String sheet = "";
    /** A page was asked to be silent and hasn't answered yet. */
    private boolean pausing;
    private final BroadcastReceiver unplugged = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) {
                if (!tape.on()) interrupt("Paused, because the headphones came out.");
            }
        }
    };

    private boolean exposedMedia, outsideMedia, quiet, muteConfirmed;
    private int soundTicket, pendingLinks;

    /** Only a tap comes here. The page is silenced first, so nothing is heard until the person starts it. */
    private void restoreSound() {
        if (!quiet || !app.started) return;
        Session client = app.session;
        String owner = app.owner();
        if (client == null || app.switching || owner == null && !app.website) {
            reader.notice("Substack is still connecting", "Restore sound", this::restoreSound);
            return;
        }
        long ticket = app.generation;
        int slot = app.slot;
        Player strip = player;
        String path = app.path;
        java.util.function.BooleanSupplier same = () -> app.session == client && app.started && !app.switching && app.generation == ticket
            && slot == app.slot && java.util.Objects.equals(owner, app.owner()) && player == strip && path.equals(app.path);
        Runnable silent = () -> control("stopLocal").whenCompleteAsync((state, error) -> {
            if (!same.getAsBoolean()) { soundNotice("The page changed, so the browser stays muted."); return; }
            if (error != null || state == null || !state.optBoolean("paused")) {
                soundNotice("The page couldn't be paused, so the browser stays muted.");
                return;
            }
            setQuiet(false, "", confirmed -> {
                if (!confirmed || !same.getAsBoolean()) {
                    setQuiet(true, "The sound couldn't be restored safely, so the browser stays muted.", null);
                    return;
                }
                if (pendingLinks == 0) outsideMedia = false;
                reader.notice(strip != null && !local ? "Sound is back. Tap Play on Substack's player." : "Browser sound is back on");
                if (strip != null && !local) { show(strip.state()); send("status"); }
            });
        }, app.main);
        // On the website itself nobody is proved, and the page in front is the person's own choice.
        if (owner == null) { silent.run(); return; }
        client.accountScope("main").whenCompleteAsync((scope, error) -> {
            if (error == null && scope.filter(owner::equals).isPresent() && same.getAsBoolean()) silent.run();
            else soundNotice("Substack didn't confirm your account, so the browser stays muted.");
        }, app.main);
    }

    /** For the controls under the page's player. */
    void unmute() { restoreSound(); }

    private Panel restorePrompt;

    /** The browser was asked to be silent and hasn't answered yet. */
    private boolean muting;
    /** A page was loaded in this session, so a view is there to answer. Before that a no only means it isn't ready. */
    private boolean viewed;

    /** A page of Substack's is about to load behind the reader. The browser is asked to be silent before that. */
    void loading() { if (quiet && !muteConfirmed && !muting) setQuiet(true, "", null); }

    /** The page was asked for in a view that is there. If the browser never confirmed the silence, it is asked again. */
    void loaded() {
        viewed = true;
        loading();
    }

    /** The view is lost. A no from now on says nothing about the browser. */
    void lost() { viewed = false; }

    /** Pages that wait to be shown until the browser said whether it is silent. */
    private final List<Consumer<Boolean>> unheard = new ArrayList<>();

    /**
     * Asks for the browser's own word that it is silent before one of Substack's pages is loaded for a visit. Without it
     * the page stays closed: a warning can't stop a sound that has begun.
     */
    void silent(Consumer<Boolean> then) {
        if (app.session == null) { then.accept(false); return; }
        if (PAGES && !quiet || quiet && muteConfirmed) { then.accept(true); return; }
        unheard.add(then);
        if (!muting) setQuiet(true, "", null);
    }

    /** Every page that waited hears the same answer once. */
    private void answered(boolean silent) {
        List<Consumer<Boolean>> all = new ArrayList<>(unheard);
        unheard.clear();
        for (var one : all) one.accept(silent);
    }

    /** Why a page of Substack's didn't open. */
    void unmuted(Runnable again) {
        reader.notice("The browser didn't confirm that it's muted, so Substack's page stays closed", again == null ? null : "Try again", again);
    }

    private void soundNotice() { soundNotice(!PAGES ? "" : muteConfirmed ? "Substack's pages are muted" : "Substack's pages may be muted"); }

    private void soundNotice(String words) {
        if (!app.started || !quiet) return;
        if (!PAGES) {
            // Muted is how it always is here, so that alone isn't worth a word.
            if (!words.isEmpty() && muteConfirmed) reader.notice(words);
            return;
        }
        if (app.website && !app.switching) {
            if (restorePrompt != null && restorePrompt.isShowing()) return;
            restorePrompt = reader.readerDialog().setMessage(words)
                .setNegativeButton("Keep muted", null)
                .setPositiveButton("Restore sound", (dialog, which) -> restoreSound()).show();
            return;
        }
        reader.notice(words, "Restore sound", this::restoreSound);
    }

    /** Changes the browser's sound. Unless it is confirmed to be back, it counts as muted. Every session starts muted anew. */
    private void setQuiet(boolean muted, String words, Consumer<Boolean> restored) {
        int ticket = ++soundTicket;
        muteConfirmed = false;
        muting = muted;
        if (muted) quiet = true;
        Session client = app.session;
        if (client == null) return; // The next session of this slot opens muted.
        ask(client, ticket, muted, words, restored, 0);
    }

    /**
     * The browser gives the same no when it can't mute, when its view isn't there yet and when the view is lost. So it
     * is asked three times, and only a no from a view that is there closes the page.
     */
    private void ask(Session client, int ticket, boolean muted, String words, Consumer<Boolean> restored, int tried) {
        if (app.session != client || soundTicket != ticket || app.isDestroyed()) return;
        client.setAudioMuted("main", muted).whenCompleteAsync((ok, error) -> {
            if (app.session != client || soundTicket != ticket || app.isDestroyed()) return;
            boolean confirmed = error == null && Boolean.TRUE.equals(ok);
            // A page that is already in front goes behind the reader again.
            if (muted && !confirmed && app.website) client.showWebsite("main", false);
            if (muted && !confirmed && tried < 2) {
                app.handler.postDelayed(() -> ask(client, ticket, true, words, restored, tried + 1), tried == 0 ? 250 : 900);
                return;
            }
            muting = false;
            if (muted) {
                muteConfirmed = confirmed;
                if (words.isEmpty()) soundNotice(); else soundNotice(words);
                answered(confirmed);
                if (!confirmed && viewed && error == null && app.session == client) app.unsilenced();
                return;
            }
            if (confirmed) quiet = false;
            restored.accept(confirmed);
        }, app.main);
    }

    /**
     * The window is going away, the headphones came out or a page isn't surely silent. It is muted, and the episode
     * stays in the player, paused where it was.
     */
    private void interrupt(String words) {
        tape.quit();
        press = null;
        EpisodeRun run = coming != null ? coming : episodes;
        List<String> rest = run == null ? List.of() : run.links();
        JSONObject about = null;
        int at = run == null ? -1 : run.from;
        if (player != null && !local) {
            about = player.story();
            at = resumeKey.isEmpty() ? startAt : player.state().optInt("elapsed", -1);
            if (!reader.hearing() || Downloads.id(app.path).isEmpty()) rest = List.of();
            else if (run == null) rest = List.of("https://substack.com" + app.path);
        }
        coming = episodes = null;
        settled();
        hushPages(words);
        if (app.owner() != null) tape.park(about, rest, at, words);
    }

    /** Mutes every page that could sound. */
    private void hushPages(String words) {
        if (app.session == null || !exposedMedia && !outsideMedia && !app.website && app.visit == null && (player == null || local)) return;
        setQuiet(true, words, null);
        if (player != null && !local) clear(); else silence();
    }

    /** Asks the page to pause whatever it plays. Without a clear answer in two seconds the browser is muted. */
    private void silence() {
        Session client = app.session;
        if (client == null) return;
        int ticket = ++pauseTicket;
        pausing = true;
        app.handler.postDelayed(() -> { if (ticket == pauseTicket && app.session == client) doubtful(); }, 2000);
        attempt(client, ticket, 0);
    }

    private void doubtful() {
        pauseTicket++;
        pausing = false;
        if (!quiet) setQuiet(true, "Substack's page didn't confirm the pause, so the browser is muted.", null);
    }

    private void attempt(Session client, int ticket, int tried) {
        if (app.session != client || ticket != pauseTicket || app.isDestroyed()) return;
        String before = sheet;
        control("stopLocal").whenCompleteAsync((state, error) -> {
            if (app.session != client || ticket != pauseTicket || app.isDestroyed()) return;
            // Another document answers, so the one that played is gone. Nothing to pause in the same one says nothing.
            if (error == null && state != null && state.optBoolean("paused") && (state.optInt("observed") > 0
                    || before.isEmpty() || !state.optString("sheet").isEmpty() && !before.equals(state.optString("sheet")))) {
                pauseTicket++;
                pausing = false;
                sheet = "";
                return;
            }
            if (tried < 2) app.handler.postDelayed(() -> attempt(client, ticket, tried + 1), 180);
            else doubtful();
        }, app.main);
    }

    // Three ways to end. Each does no more than its name says.

    /** Takes the player away for the one that follows. The list and the sleep timer stay. */
    private void clear() {
        coming = episodes = null;
        press = null;
        opening = false;
        settled();
        if (trouble != null) trouble.dismiss();
        trouble = null;
        if (player == null) return;
        player.close();
        app.handler.removeCallbacks(refreshPlayer);
        reader.saveProgress();
        if (player.getParent() instanceof ViewGroup host) host.removeView(player);
        boolean page = !local;
        player = null;
        local = false;
        resumeKey = seekKey = "";
        seekSeconds = startAt = -1;
        queuedControls.clear();
        statusFailures = 0;
        controlling = false;
        commands++;
        if (app.session != null && page) {
            silence();
            app.session.place("main", PagePlace.COVERED);
        }
    }

    /** Ends what plays, what was to follow and the sleep timer. */
    void stop() {
        tape.end();
        clear();
    }

    /** The page changes. Only its own player goes with it. */
    void pageLeft() {
        tape.doubt();
        if (tape.on()) return;
        // The page that an episode waits for is only being read again.
        if (episodes != null && player == null && app.path.equals(episodes.route())) return;
        stop();
    }

    /** The account left, so nothing it was playing may go on. */
    void leave() {
        tape.leave();
        stop();
        tape.hide(this);
    }

    /** The account's files are about to go. */
    void erase(String owner) {
        if (tape.of(owner)) leave();
        Positions.forget(owner);
    }

    /** Shows the player of this account. Up next and what was heard come back only when the account is proved. */
    void attach(String owner) {
        tape.owner(owner, owner.equals(app.owner()), app.slot);
        tape.show(this);
        tape.restore();
        int waiting = tape.unclaimed();
        if (waiting == offered) return;
        offered = waiting;
        if (waiting > 0) reader.notice("Downloads played here before your account was confirmed", "Review", reader::downloads);
    }

    /** How many unclaimed places the person was told about, so each lot is offered once. The list of downloads keeps the offer. */
    private int offered;

    /** Substack can't say who is here, whether or not a page is open. */
    void lapse() { tape.lapse(); }

    /** The browser said that it puts the proof away because the window leaves the screen. Nothing else ends in a rest. */
    private boolean rested;

    void rest() { rested = true; }

    /**
     * The browser took the proof back. A page that is being replaced always does that, and the first answer of the next
     * one decides. Until then the list waits anyway.
     */
    void revoked() { if (!tape.unsure()) lapse(); }

    /**
     * No account is proved, so the player is not shown. What plays goes on if it has controls elsewhere. A window that
     * only leaves the screen says nothing about the account, so Up next goes on behind it.
     */
    void aside() {
        if (app.onScreen()) lapse();
        if (!tape.on()) stop();
        tape.hide(this);
        if (local) clear();
        if (!tape.backed && tape.screen == null) tape.command("pause");
    }

    void prompted() { if (restorePrompt != null) restorePrompt.dismiss(); }

    /** The window left the screen. */
    void hide() {
        prompted();
        leaving();
        if (tape.on()) hushPages(""); else interrupt("");
        // Only a known rest lets the list go on. Without that word, or with a page that never got to say who is
        // here, the cause is unknown, and nothing will answer behind the window.
        if (!rested || tape.unsure()) lapse();
        rested = false;
        aside();
    }

    void shown() {
        if (quiet) soundNotice();
    }

    /** The website is in front. Its own players can sound there. */
    void website() {
        exposedMedia = true;
        if (quiet) soundNotice();
    }

    /** A sheet with a page of its own opens. The count says if it is still there. */
    void outside(int change) {
        if (change > 0) { if (player != null) stop(); outsideMedia = true; }
        pendingLinks += change;
    }

    /** Only a verified replacement retires the previous page's players. */
    void pageReplaced() { if (player == null) exposedMedia = false; }

    /** A new session opens muted. */
    void connected() {
        pausing = viewed = false; // The pages of the session before are gone.
        unheard.clear();
        sheet = "";
        setQuiet(true, "", null);
    }

    void refreshMetrics() { if (player != null) player.refreshMetrics(); }

    void close() {
        app.unregisterReceiver(unplugged);
        aside();
        if (!tape.backed && tape.screen == null) tape.end();
    }

    // What the phone's own player reports

    @Override public void turned() {
        if (trouble != null) trouble.dismiss();
        trouble = null;
        if (app.shelf != null) app.shelf.downloads.reread(Downloads.id(tape.row()));
        if (local) { player.follow(tape.row()); return; }
        boolean open = player != null && player.showing();
        clear();
        reader.stopVoice();
        player = new Player(reader, tape.row());
        local = true;
        player.resize(true);
        if (open) player.expand();
    }

    @Override public void heard(JSONObject state) { if (local) player.update(state); tell(); }
    @Override public void over() { if (local) clear(); tell(); }
    @Override public void began() { if (app.shelf != null) app.shelf.began(); }
    @Override public void say(String words) { reader.notice(words); }
    @Override public void offline() { reader.notice("You're offline. Episodes you downloaded still play.", "View", reader::downloads); }

    @Override public void asleep() {
        EpisodeRun run = coming != null ? coming : episodes;
        if (player != null && !local) halt("Paused by the sleep timer");
        else if (run != null) park(run, "");
    }

    @Override public void elsewhere(List<String> links, int at, boolean asked) {
        if (PAGES && !reader.proven()) {
            tape.park(null, links, at, tape.why());
            reader.notice("This episode plays on its own page once Substack confirms your account");
            return;
        }
        if (asked) offer(links, at);
        else if (!PAGES) reader.notice("The next episode only plays on Substack", "Details", bound(() -> offer(links, at)));
        // The list belongs to this owner and to the Play it came from. A later one has nothing to do with it.
        else reader.notice("The next episode plays on its own page", "Open", bound(() -> offer(links, at)));
    }

    @Override public void broke(boolean unreadable) {
        if (trouble != null) trouble.dismiss();
        JSONObject row = tape.row();
        if (tape.contested()) { contested(); return; }
        boolean stuck = unreadable && !reader.proven();
        Panel.Builder words = reader.readerDialog().setTitle("This episode won't play")
            .setMessage(tape.why() + (stuck ? " You can remove it once Substack confirms your account." : unreadable ? " Remove it and download it again." : ""))
            .setNegativeButton("Close", (d, i) -> { if (row == tape.row()) stop(); });
        boolean unmatched = tape.unmatched();
        Runnable go = bound(() -> {
            if (unmatched) { stop(); reader.downloads(); return; }
            if (!unreadable) { tape.command("resume"); return; }
            stop();
            if (app.shelf != null) app.shelf.drop(List.of(row));
        });
        if (!stuck) words.setPositiveButton(unmatched ? "See downloads" : unreadable ? "Remove download" : "Try again", (d, i) -> go.run());
        trouble = words.show();
    }

    /** The file and Substack disagree about the recording. Either answer is a new Play, and neither removes anything. */
    private void contested() {
        JSONObject row = tape.row();
        Runnable mine = bound(() -> tape.settle(true)), theirs = bound(() -> tape.settle(false));
        trouble = reader.readerDialog().setTitle("Which recording?").setMessage(tape.why())
            .setPositiveButton("Play the downloaded one", (d, i) -> mine.run())
            .setNeutralButton("Play Substack's current one", (d, i) -> theirs.run())
            .setNegativeButton("Close", (d, i) -> { if (row == tape.row()) stop(); }).show();
    }
}
