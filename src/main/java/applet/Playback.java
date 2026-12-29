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
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import org.json.JSONObject;

/**
 * The one player of this window. It shows either Substack's own player on the open page or the phone's
 * {@link Tape}, and it owns the browser's sound. Replacing a player, ending the list and losing the account
 * are {@link #clear}, {@link #stop} and {@link #leave}.
 */
final class Playback implements Tape.Screen {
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
    private final Runnable refreshPlayer = () -> mediaCommand("status");
    /** The Play that a Resume on Substack's own player came from. */
    private int resumeWish;
    /** The list is on its way to the page of its next episode, so its sleep timer stays. */
    private boolean moving;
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

    /** Whether Play was pressed for this episode and nothing sounds yet, on the phone or on its page. */
    boolean preparing(String id) {
        EpisodeRun run = coming != null ? coming : episodes;
        return tape.playing(id) ? tape.preparing() : waiting != null && run != null && !id.isEmpty() && id.equals(Downloads.id(run.route()));
    }

    /** Back ends a Play that is still being prepared here, before it goes anywhere. A page on its way is left by Back itself. */
    boolean giveUp() {
        if (!tape.awaited()) return false;
        stop();
        return true;
    }

    /** The buttons on the screen that start an episode and show that it is being prepared. */
    private final java.util.Set<PlayKey> keys = new java.util.HashSet<>();

    void watch(PlayKey key, boolean on) { if (on) keys.add(key); else keys.remove(key); }

    private void tell() { for (PlayKey key : List.copyOf(keys)) key.show(); }

    /** Says that an episode's page is on its way, above the tabs, until its player is there or the person cancels. */
    private android.view.View waiting;

    private void await(String title) {
        settled();
        Kit kit = reader.kit;
        android.widget.LinearLayout bar = kit.row();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(kit.p.night);
        bar.setPadding(kit.dp(16), kit.dp(7), kit.dp(4), kit.dp(7));
        android.widget.LinearLayout words = kit.column();
        words.addView(Kit.clamp(kit.text(title, 14, 700, kit.p.onNight), 1));
        words.addView(Kit.clamp(kit.text("Preparing on Substack's page…", 12.5f, 400, kit.p.nightMuted), 2));
        bar.addView(words, new android.widget.LinearLayout.LayoutParams(0, -2, 1));
        bar.addView(Player.cancel(kit, this::stop));
        waiting = bar;
        reader.screen.addView(bar, reader.screen.indexOfChild(reader.dock), new android.widget.LinearLayout.LayoutParams(-1, -2));
        tell();
    }

    private void settled() {
        if (waiting != null) reader.screen.removeView(waiting);
        waiting = null;
        tell();
    }

    /** Asks before a page opens, because that leaves what the person is reading. Without sound the same answer restores it. */
    private void offer(List<String> links, int at, boolean ask) {
        String owner = app.owner();
        EpisodeRun first = new EpisodeRun(owner, links);
        if (first.count() == 0) { reader.notice("No playable episode links"); return; }
        if (!tape.playing(Downloads.id(first.route()))) tape.park(null, links, at);
        String turn = tape.turn();
        Runnable go = () -> {
            if (owner == null || !owner.equals(app.owner()) || !tape.on() || !turn.equals(tape.turn())) return;
            String title = player == null ? "Episode" : player.headline();
            tape.depart();
            playPages(links, at, title);
        };
        if (!quiet && !ask) { go.run(); return; }
        if (restorePrompt != null) restorePrompt.dismiss();
        String page = "Opening its page on Substack may mark it as read, and may need a tap on Substack's player.";
        restorePrompt = reader.readerDialog().setTitle(quiet ? "Restore sound and play?" : "Play on Substack's page?")
            .setMessage((tape.why().isEmpty() ? "" : tape.why() + " ") + page
                + (quiet ? " The browser is muted. Other embedded media may still be playing." : ""))
            .setPositiveButton(quiet ? "Restore and play" : "Open and play", (dialog, which) -> {
                if (!quiet) go.run();
                else if (app.session == null) reader.notice("Substack is still connecting", "Try again", () -> offer(links, at, ask));
                else setQuiet(false, confirmed -> { if (!quiet) go.run(); });
            }).setNegativeButton("Cancel", null).show();
    }

    /** Plays from Substack's own player on each episode's page. It goes on only while the Play it came from still counts. */
    private void playPages(List<String> links, int at, String title) {
        String owner = app.owner();
        long ticket = app.generation;
        if (owner == null || !app.current(ticket) || player != null) return;
        EpisodeRun run = new EpisodeRun(owner,links);
        run.pauseAt = tape.sleepAt();
        run.wish = tape.wish();
        run.from = at;
        if (run.count() == 0) { reader.notice("No playable episode links"); return; }
        coming = run;
        await(title);
        app.session.accountScope("main").whenCompleteAsync((proof, error) -> {
            if (coming != run) return;
            coming = null;
            if (!app.current(ticket) || !owner.equals(app.owner()) || player != null) { settled(); return; }
            if (error != null || proof.filter(owner::equals).isEmpty()) { settled(); app.fail(ticket); return; }
            if (quiet || !tape.wants(run.wish)) { park(run); if (quiet) soundNotice(); return; }
            moving = true;
            app.navigate(run.route());
            moving = false;
            waitForEpisode(run, title);
        }, app.main);
    }

    /** The Play was called off before the page could start, so the episode waits in the player. */
    private void park(EpisodeRun run) {
        coming = episodes = null;
        settled();
        tape.park(null, run.links(), run.from);
    }

    private void waitForEpisode(EpisodeRun run, String title) {
        episodes = run;
        await(title);
        // The page can be read more than once before it is ready, so only the run itself says whether this still counts.
        app.handler.postDelayed(() -> {
            if (episodes != run || player != null) return;
            park(run);
            reader.notice("The episode's page didn't get ready", "Try again", () -> tape.command("resume"));
        }, 40000);
    }

    /** The page of the next episode is here. */
    void openEpisode(JSONObject page, String owner) {
        if (episodes == null || player != null || page.optString("media").isEmpty()) return;
        if (quiet || !"Audio".equals(page.optString("media")) || !episodes.start(owner,app.path,SystemClock.elapsedRealtime())) {
            episodes = null;
            settled();
            reader.notice("Play all stopped","Open player",this::playMedia);
            return;
        }
        if (!tape.wants(episodes.wish)) { park(episodes); return; }
        int from = episodes.from;
        episodes.from = -1;
        settled();
        playMedia();
        if (player != null) startAt = from;
    }

    void playMedia() {
        if (tape.on()) stop();
        if (player != null && player.compact) { togglePlayer(); return; }
        if (!app.current(app.generation) || player != null || app.owner() == null || !MainActivity.isDetail(app.path)) return;
        long ticket = app.generation;
        if (quiet) {
            if (restorePrompt != null && restorePrompt.isShowing()) return;
            restorePrompt = reader.readerDialog().setTitle("Restore browser sound?")
                .setMessage("Other embedded media may still be playing.")
                .setPositiveButton("Restore and open", (dialog, which) -> {
                    if (app.current(ticket)) setQuiet(false, confirmed -> { if (app.current(ticket)) playMedia(); });
                }).setNegativeButton("Cancel", null).show();
            return;
        }
        reader.stopVoice();
        exposedMedia = true;
        pauseTicket++;
        Player strip = new Player(reader, null);
        player = strip;
        app.session.place("main", PagePlace.TOUCH).whenCompleteAsync((placed, error) -> {
            if (!app.current(ticket) || player != strip) return;
            if (error != null || !Boolean.TRUE.equals(placed)) {
                stop();
                reader.message("Couldn’t open the player. Reload the article or open the website.", true, true);
                return;
            }
            app.root.addView(strip, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
            mediaCommand(episodes == null ? "status" : "startEpisode");
        }, app.main);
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
        String args = "{\"route\":" + JSONObject.quote(app.path) + ",\"operation\":" + JSONObject.quote(operation)
            + ",\"key\":" + JSONObject.quote(resumeKey)
            + (operation.equals("speed") ? ",\"rate\":" + rate() : "")
            + (operation.equals("seek") ? ",\"seconds\":" + seekSeconds : "") + "}";
        return app.session.control("main", "playback", args, MainActivity.JSON, value -> {
            try { return new JSONObject(value); }
            catch (Exception invalid) { throw new IllegalArgumentException(); }
        });
    }

    void mediaCommand(String operation) {
        if (tape.on()) { tape.command(operation); return; }
        if (player == null || !app.current(app.generation)) return;
        if (operation.equals("pause")) tape.callOff();
        if (operation.equals("resume")) resumeWish = tape.ask();
        send(operation);
    }

    /** Sends one command, or lets it wait for the one before it. Waiting does not make it a new Play. */
    private void send(String operation) {
        if (player == null || !app.current(app.generation)) return;
        if (controlling) {
            if (operation.equals("resume")) {
                if (!resumeKey.isEmpty() && !queuedControls.contains("pause") && !queuedControls.contains("resume"))
                    queuedControls.addLast(operation);
                return;
            }
            if (operation.equals("pause")) {
                queuedControls.remove("resume");
                if (!queuedControls.contains("pause")) queuedControls.addFirst(operation);
            } else if (!operation.equals("status") && queuedControls.size() < 12) {
                queuedControls.addLast(operation);
            }
            return;
        }
        Player strip = player;
        long ticket = app.generation;
        controlling = true;
        app.handler.removeCallbacks(refreshPlayer);
        app.session.accountScope("main").whenCompleteAsync((scope, failure) -> {
            if (!app.current(ticket) || player != strip) return;
            if (failure != null || scope.isEmpty() || !scope.get().equals(app.owner())) {
                stop();
                app.fail(ticket);
                return;
            }
            if (operation.equals("startEpisode") && quiet) { stop(); soundNotice(); return; }
            // Called off while the page got ready: its player stays open and paused.
            boolean held = operation.equals("startEpisode") && (episodes == null || !tape.wants(episodes.wish))
                || operation.equals("resume") && !tape.wants(resumeWish);
            boolean seek = operation.equals("seek");
            if (seek) queuedControls.remove("seek");
            String action = held || seek && !seekKey.equals(resumeKey) ? "status" : operation;
            control(action).whenCompleteAsync((state, error) -> {
                if (!app.current(ticket) || player != strip) return;
                controlling = false;
                if (error != null || state == null) {
                    queuedControls.remove("resume");
                    if (operation.equals("startEpisode")) {
                        episodes = null;
                        reader.notice("Play all stopped. Check the website player.");
                    } else if (operation.equals("speed") || operation.equals("captions")) {
                        reader.notice("Control unavailable on this player");
                    } else if (seek || operation.equals("rewind") || operation.equals("forward")) {
                        reader.notice("Seek unconfirmed. Check the player.");
                    } else if (!operation.equals("status") || ++statusFailures >= 3) {
                        stop();
                        reader.notice("Player unavailable. Open the original on Substack.");
                        return;
                    }
                } else {
                    statusFailures = 0;
                    reader.recordProgress(app.owner(), app.path, resumeKey, state);
                    EpisodeRun run = episodes;
                    List<String> rest = java.util.List.of();
                    if (run != null) {
                        EpisodeRun.Status next = run.observe(app.owner(),app.path,state.optString("key"),
                            state.optString("endedKey"),SystemClock.elapsedRealtime());
                        if (next != EpisodeRun.Status.WAIT) episodes = null;
                        if (next == EpisodeRun.Status.NEXT) rest = run.links();
                    }
                    String finished = state.optString("endedKey");
                    if (!finished.isEmpty() && finished.equals(resumeKey) && (run != null || strip.compact)) {
                        if (tape.lastEpisode()) stop();
                        else { clear(); tape.carry(rest); }
                        return;
                    }
                    if (!resumeKey.equals(state.optString("key"))) {
                        if (strip.compact) {
                            stop();
                            return;
                        }
                        queuedControls.remove("speed");
                        queuedControls.remove("captions");
                        queuedControls.removeIf(op -> op.equals("forward") || op.equals("rewind") || op.equals("seek"));
                        queuedControls.remove("resume");
                    } else if (!state.optBoolean("paused"))
                        queuedControls.remove("resume");
                    boolean fresh = resumeKey.isEmpty() && !state.optString("key").isEmpty();
                    resumeKey = state.optString("key");
                    // Play was pressed in Substack's own player.
                    if (operation.equals("status") && strip.state().optBoolean("paused", true) && !state.optBoolean("paused")
                        && !queuedControls.contains("pause")) tape.ask();
                    strip.update(state);
                    // A new episode takes the speed chosen last time.
                    if (!state.optBoolean("paused") && !resumeKey.isEmpty()) tape.leaveQueue(Downloads.id(app.path));
                    if (fresh && startAt >= 0) {
                        seekKey = resumeKey;
                        seekSeconds = startAt;
                        startAt = -1;
                        queuedControls.addLast("seek");
                    }
                    if (fresh && Math.abs(rate() - state.optDouble("rate", 1)) > .01) queuedControls.addLast("speed");
                    // Once the sound plays, the article comes back above a small player.
                    if (strip.started && !strip.settled && !resumeKey.isEmpty()) {
                        strip.settled = true;
                        if (!strip.compact && reader.hearing()) togglePlayer();
                    }
                }
                if (!queuedControls.isEmpty()) send(queuedControls.removeFirst());
                else app.handler.postDelayed(refreshPlayer, 1200);
            }, app.main);
        }, app.main);
    }

    private int pauseTicket;
    private boolean pauseUnconfirmed;
    private final BroadcastReceiver unplugged = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) {
                if (!tape.on()) interrupt();
            }
        }
    };

    private boolean exposedMedia, outsideMedia, quiet, muteConfirmed;
    private int soundTicket, pendingLinks;

    /** Only a tap comes here. Coming back to the applet never restores the sound by itself. */
    private void restoreSound() {
        if (!quiet || !app.started) return;
        if (app.session == null || app.switching) { reader.notice("Substack is still connecting", "Restore sound", this::restoreSound); return; }
        setQuiet(false, confirmed -> {
            if (!confirmed) return; // What couldn't be confirmed was already said.
            if (pendingLinks == 0) outsideMedia = false;
            reader.notice("Browser sound is back on");
        });
    }

    private Panel restorePrompt;

    private void soundNotice() {
        if (app.website && app.started && !app.switching) {
            if (restorePrompt != null && restorePrompt.isShowing()) return;
            restorePrompt = reader.readerDialog()
                .setMessage("Restore browser sound? Embedded media may still be playing.")
                .setNegativeButton("Keep muted", null)
                .setPositiveButton("Restore sound", (dialog, which) -> {
                    if (app.website && app.started && !app.switching && quiet) setQuiet(false);
                }).show();
            return;
        }
        reader.notice(muteConfirmed ? "Substack's pages are muted" : "Substack's pages may be muted", "Restore sound", this::restoreSound);
    }

    private void setQuiet(boolean muted) { setQuiet(muted, null); }

    private void setQuiet(boolean muted, Consumer<Boolean> restored) {
        Session client = app.session;
        if (client == null) return;
        int ticket = ++soundTicket;
        boolean wasConfirmed = muteConfirmed;
        muteConfirmed = false;
        if (muted) {
            quiet = true;
            app.getSharedPreferences("sound", Context.MODE_PRIVATE).edit().putBoolean("quiet-" + app.slot, true).apply();
        }
        client.setAudioMuted("main", muted).whenCompleteAsync((ok, error) -> {
            if (app.session != client || soundTicket != ticket || app.isDestroyed()) return;
            if (error == null && Boolean.TRUE.equals(ok)) {
                quiet = muteConfirmed = muted;
            } else if (!muted && !wasConfirmed) {
                // Unsupported WebViews cannot confirm a mute or its removal.
                quiet = false;
                reader.notice("Check sound in the website player.");
            }
            if (!quiet) app.getSharedPreferences("sound", Context.MODE_PRIVATE).edit().remove("quiet-" + app.slot).apply();
            if (app.started && quiet) soundNotice();
            else if (app.started && restored != null) restored.accept(error == null && Boolean.TRUE.equals(ok));
        }, app.main);
    }

    /**
     * The window is going away or the headphones came out. A page can't be trusted to pause, so it is muted too.
     * The episode stays in the player, paused where it was.
     */
    private void interrupt() {
        tape.callOff();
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
        if (app.session != null && (exposedMedia || outsideMedia || app.website || player != null || app.visit != null)) {
            setQuiet(true);
            if (player != null) clear();
            else pauseOutput(false);
        }
        if (app.owner() != null) tape.park(about, rest, at);
    }

    private void pauseOutput(boolean hadPlayer) {
        Session client = app.session;
        if (client == null) return;
        int ticket = ++pauseTicket;
        app.handler.postDelayed(() -> {
            if (ticket == pauseTicket && app.session == client) {
                pauseTicket++;
                pauseUnconfirmed = true;
                if (app.started) showPauseWarning();
            }
        }, 2000);
        pauseAttempt(client, ticket, 0, hadPlayer);
    }

    private void pauseAttempt(Session client, int ticket, int attempt, boolean hadPlayer) {
        if (app.session != client || ticket != pauseTicket || app.isDestroyed()) return;
        control("stopLocal").whenCompleteAsync((state, error) -> {
            if (app.session != client || ticket != pauseTicket || app.isDestroyed()) return;
            int observed = error == null && state != null ? state.optInt("observed", -1) : -1;
            // Mute covers outside sheets and embedded players. It cannot confirm a pause.
            if (observed == 0 && !hadPlayer && muteConfirmed) {
                pauseTicket++;
                return;
            }
            if (observed > 0 && state.optBoolean("paused")) {
                pauseTicket++;
                pauseUnconfirmed = false;
                return;
            }
            if (attempt < 2) app.handler.postDelayed(() -> pauseAttempt(client, ticket, attempt + 1, hadPlayer), 180);
        }, app.main);
    }

    // Three ways to end. Each does no more than its name says.

    /** Takes the player away for the one that follows. The list and the sleep timer stay. */
    private void clear() {
        coming = episodes = null;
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
        if (app.session != null && page) {
            pauseOutput(true);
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
        if (moving) clear(); else stop();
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
        tape.owner(owner, owner.equals(app.owner()));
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
        if (tape.awaited()) tape.command("pause"); // Leaving ends a Play that hasn't sounded yet.
        if (!tape.on()) interrupt();
        // Only a known rest lets the list go on. Without that word, or with a page that never got to say who is
        // here, the cause is unknown, and nothing will answer behind the window.
        if (!rested || tape.unsure()) lapse();
        rested = false;
        aside();
    }

    void shown() {
        if (quiet) soundNotice();
        else if (pauseUnconfirmed) showPauseWarning();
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

    /** A slot that was muted when it closed opens muted. */
    void connected() {
        if (app.getSharedPreferences("sound", Context.MODE_PRIVATE).getBoolean("quiet-" + app.slot, false)) setQuiet(true);
    }

    void refreshMetrics() { if (player != null) player.refreshMetrics(); }

    void close() {
        app.unregisterReceiver(unplugged);
        aside();
        if (!tape.backed && tape.screen == null) tape.end();
    }

    private void showPauseWarning() {
        pauseUnconfirmed = false;
        reader.notice("Check playback on Substack. Pause was not confirmed.");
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
        coming = episodes = null;
        if (player != null && !local) mediaCommand("pause");
        else if (run != null) park(run);
    }

    @Override public void elsewhere(List<String> links, int at, boolean asked) {
        if (!reader.proven()) {
            tape.park(null, links, at);
            reader.notice("This episode plays on its own page once Substack confirms your account");
            return;
        }
        if (asked) offer(links, at, true);
        else {
            // The list belongs to this owner and to the Play it came from. A later one has nothing to do with it.
            String owner = app.owner();
            int wish = tape.wish();
            reader.notice("The next episode plays on its own page", "Open", () -> {
                if (owner == null || !owner.equals(app.owner()) || tape.wish() != wish) return;
                offer(links, at, false);
            });
        }
    }

    @Override public void broke(boolean kept) {
        JSONObject row = tape.row();
        if (trouble != null) trouble.dismiss();
        boolean stuck = kept && !reader.proven();
        Panel.Builder words = reader.readerDialog().setTitle("This episode won't play")
            .setMessage(stuck ? "The file on this phone can't be read. You can remove it once Substack confirms your account." : kept ? "The file on this phone can't be read. Remove it and download it again." : "Substack's audio didn't load.")
            .setNegativeButton("Close", (d, i) -> { if (row == tape.row()) stop(); });
        if (!stuck) words.setPositiveButton(kept ? "Remove download" : "Try again", (d, i) -> {
                if (row != tape.row()) return;
                if (!kept) { tape.command("resume"); return; }
                stop();
                if (app.shelf != null) app.shelf.drop(List.of(row));
            });
        trouble = words.show();
    }
}
