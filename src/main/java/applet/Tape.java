package applet;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Plays downloaded and free episodes on the phone, one after another. It keeps the list, the place in each
 * episode, the sound focus and the sleep timer, and needs no page for any of it. Three things stay apart:
 * another episode taking over ({@link #turn}), the list coming to its end ({@link #end}) and the account
 * leaving ({@link #leave}).
 */
final class Tape {
    /** What shows the player while the applet is open. */
    interface Screen {
        /** Another episode is in the player. */
        void turned();
        void heard(JSONObject state);
        void over();
        void broke(boolean kept);
        /**
         * Only Substack's own page can play the first of these. Asked means the person just started it, and then it
         * stays in the player, paused, until they decide about that page.
         */
        void elsewhere(List<String> links, int at, boolean asked);
        /** An episode began, so it no longer waits in Up next. */
        void began();
        void asleep();
        void offline();
        void say(String words);
    }

    private static final int PATIENCE = 40_000;

    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayDeque<String> ahead = new ArrayDeque<>();
    /** Up next as the library last had it, so the next episode is known while no page is open. */
    private final LinkedHashMap<String, JSONObject> queue = new LinkedHashMap<>();
    /** Skipped before they were heard. They stay in Up next but this run doesn't come back to them. */
    private final Set<String> skipped = new HashSet<>();
    private final Runnable beat = this::beat, slow = this::broke, doze = this::doze, patience = this::settle;
    private final BroadcastReceiver unplugged = new BroadcastReceiver() {
        @Override public void onReceive(Context from, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) command("pause");
        }
    };

    private static Tape tape;

    /** One player for the whole app, so a window that opens again finds what is playing. */
    static Tape of(Context context) {
        if (tape == null) tape = new Tape(context.getApplicationContext());
        return tape;
    }

    /** Nothing is shown while no account is proved. */
    Screen screen;
    /** The controls outside the applet, and if they are there. Without them nothing plays once the window is gone. */
    Runnable watch;
    boolean backed;
    private JSONObject state = new JSONObject();
    /** Whether this episode is known to be open to everyone, so its name may be on the lock screen. */
    private boolean open;
    /** Whether the sound comes from a download. */
    private boolean stored;
    /** What waits for a page that only the person can open, and where its first episode goes on. */
    private List<String> page = List.of();
    private int pageAt;
    /** Only Substack's page can play the episode in the player. It opens on Play, never by itself after a pause. */
    private boolean away;
    /** Why the phone can't play it, for the question about the page. */
    private String why = "";
    /** The last episode that went to a page, so its name is still known when it comes back paused. */
    private JSONObject parted;
    /** Goes up with every Play the person presses, and with nothing else. */
    private int plays;
    /** A pause, the sleep timer or the headphones called the last Play off, however far it had come. */
    private boolean off = true;
    private String owner;
    private Positions places;
    /** The places of downloads that played while the owner was not proved. The owner's own never mix with them. */
    private Positions aside;
    /** Started while no account was proved. It then neither shows nor changes what was heard before or waits in Up next. */
    private boolean apart;
    /** Whether the owner is still proved. Without it what plays may finish, but Up next, positions and marks wait. */
    private boolean proven;
    /** Another page is on its way and has not said who is here. Nothing of the owner's is used or changed meanwhile. */
    private boolean unsure;
    /** A download that started while the owner was not proved. Its place is kept apart from the owner's. */
    private boolean kept;
    /** This episode began while the owner was not proved, so it still has to leave Up next. */
    private boolean owed;
    /** This episode ended while the owner was not proved, and what follows it waits until this moment, or for Play. */
    private boolean over;
    private long overUntil;
    /** What the player said at that end, to write down once the owner is proved. */
    private JSONObject finish;
    /** The last place of this stay in the player. */
    private int heard;
    private LocalAudio audio;
    /** The episode in the player, also while it loads or after it failed. */
    private JSONObject row;
    /** Wanted is what the person asked for. Sound follows it whenever the episode is ready. */
    private boolean wanted, held, begun, broken, asked, listening;
    private int request, from;
    /** Tells one stay in the player from every other, also after the applet was closed in between. */
    private String turn = "";
    /** The last place that was heard and when, to notice a stream that no longer moves. */
    private int movedTo;
    private long movedAt;
    private long sleepAt;
    private boolean lastEpisode;
    /** The choice in the sleep list that is on. */
    int sleepPick;

    private Tape(Context context) { this.context = context; }

    boolean on() { return row != null; }
    JSONObject row() { return row; }
    boolean playing(String id) { return on() && !id.isEmpty() && id.equals(Downloads.id(row)); }
    String turn() { return turn; }
    String key() { return on() ? "local-" + Downloads.id(row) : ""; }

    // One Play and everything that follows from it

    int ask() { off = false; return ++plays; }
    void callOff() { off = true; }
    int wish() { return plays; }
    boolean wants(int wish) { return !off && wish == plays && (sleepAt == 0 || SystemClock.elapsedRealtime() < sleepAt); }

    // Whose it is and what comes next

    /** Whose sound this is from here on, and whether that was proved just now. What played for another one ends here. */
    void owner(String next, boolean sure) {
        if (!next.equals(owner)) {
            leave();
            owner = next;
            places = Positions.of(context, next);
            aside = Positions.aside(context, next);
        }
        if (!sure) { lapse(); return; }
        proven = true;
        unsure = false;
    }

    /** The owner is no longer proved. The episode may finish, and nothing of the owner's is used or changed until then. */
    void lapse() {
        unsure = false;
        if (!proven) return;
        proven = false;
        if (places != null) places.save();
        report(); // Next, seeking and the place in the episode go from every control.
    }

    /** The page that proved the owner is being replaced. The next one confirms it with {@link #owner} or ends it. */
    void doubt() {
        if (unsure || !proven) return;
        unsure = true;
        report(); // Next and seeking wait for the answer.
    }
    boolean unsure() { return unsure; }

    /** The same owner is proved again, so what waited for that goes on. */
    void restore() {
        if (!on() || !personal()) return;
        if (owed) leaveQueue(Downloads.id(row));
        owed = false;
        if (over && finish != null) places.observe(row.optString("target"), key(), finish);
        finish = null;
        // The timer can come late on a phone that slept, so the clock decides.
        if (over && SystemClock.elapsedRealtime() >= overUntil) settle();
        if (over && wants(plays)) next(asked); else report();
    }

    /** Episodes with a place that nobody has claimed yet, once the owner is proved. */
    int unclaimed() { return proven && !unsure && aside != null ? aside.size() : 0; }

    /** The owner takes those places, or lets them go. What plays now follows the same answer. */
    void claim(boolean mine) {
        if (unclaimed() == 0) return;
        if (mine) places.join(aside); else aside.clear();
        if (!on() || !apart || !kept) return;
        kept = false;
        if (!mine) return;
        apart = false;
        if (begun) leaveQueue(Downloads.id(row));
        report();
    }

    private boolean personal() { return proven && !unsure && !apart; }
    /** Whether the place in this episode may be read and written down. */
    private boolean remembers() { return personal() || apart && kept; }
    private Positions mine() { return apart ? aside : places; }
    /** What follows belongs to an owner who is not proved now. A list started without an account has none. */
    private boolean locked() { return (!proven || unsure) && !apart; }
    /** The place in the episode is hidden. A page that is only being replaced doesn't do that. */
    private boolean veiled() { return !proven && !apart; }

    /** The account is gone, and with it everything that belonged to it. */
    void leave() {
        end();
        queue.clear();
        page = List.of();
        parted = null;
        owner = null;
        places = aside = null;
        proven = unsure = false;
    }

    boolean of(String account) { return account.equals(owner); }

    void queue(String of, Map<String, JSONObject> rows) {
        if (!of.equals(owner)) return;
        queue.clear();
        queue.putAll(rows);
        // One that is taken out and added again may play again.
        Set<String> waiting = new HashSet<>();
        for (String link : rows.keySet()) waiting.add(Downloads.id(link));
        skipped.retainAll(waiting);
        if (on() && watch != null) watch.run(); // Next can come or go with the list.
    }

    boolean hasNext() { return !locked() && (!ahead.isEmpty() || upcoming() != null); }

    private String following() {
        return personal() ? upcoming() : null;
    }

    /** What the owner has waiting, to know if there is anything to wait for. It is neither named nor played from here. */
    private String upcoming() {
        if (apart) return null;
        for (String link : queue.keySet()) {
            String id = Downloads.id(link);
            if (!playing(id) && !skipped.contains(id)) return link;
        }
        return null;
    }

    // Playing

    /** Starts one episode. A negative time carries on from where it stopped before. */
    void play(JSONObject episode, int at, boolean proven) {
        ask();
        // A list goes on only under the proof it was started with.
        if (!proven || apart) ahead.clear();
        apart = !proven;
        skipped.remove(Downloads.id(episode));
        turn(episode, at, true);
    }

    /** Plays these in order, then whatever is in Up next. */
    void begin(Collection<String> links, boolean proven) {
        ask();
        apart = !proven;
        skipped.clear();
        carry(links);
    }

    /** Goes on with these after a page finished its episode. It is still the same Play, so a pause holds here too. */
    void carry(Collection<String> links) {
        ahead.clear();
        ahead.addAll(links);
        next(true);
    }

    /** The next episode, asked for from outside the applet, where no page can open. */
    void skip() {
        if (locked()) return; // A Next that nobody could answer is gone, and is not done later.
        ask();
        wanted = true;
        held = false;
        if (!begun && personal()) for (String link : queue.keySet()) if (playing(Downloads.id(link))) skipped.add(Downloads.id(link));
        next(false);
    }

    /** Moves on. Asked means the person started this, so it may open a page. */
    void next(boolean asked) {
        String link = ahead.isEmpty() ? following() : ahead.pollFirst();
        if (link == null) { end(); return; }
        JSONObject known = personal() ? queue.get(link) : null;
        turn(known == null ? named(link) : known, -1, asked);
    }

    static JSONObject named(String link) {
        try { return new JSONObject().put("kind", "episode").put("target", link).put("headline", "Next episode"); }
        catch (JSONException impossible) { throw new AssertionError(impossible); }
    }

    /** Another episode takes over. The list and the sleep timer stay as they are. */
    private void turn(JSONObject episode, int at, boolean asked) {
        if (owner == null) return;
        String id = Downloads.id(episode);
        JSONObject file = Downloads.find(context, owner, id);
        if (id.isEmpty()) { toPage(Shelf.link(episode), asked); return; }
        if (file == null && asked && !broken && screen != null && offline()) {
            end();
            if (screen != null) screen.offline();
            return;
        }
        hush();
        finish = null;
        row = file == null ? episode : file;
        try { row.put("target", episode.optString("target")); }
        catch (JSONException impossible) { throw new AssertionError(impossible); }
        from = at;
        turn = java.util.UUID.randomUUID().toString();
        begun = broken = away = owed = over = false;
        why = "";
        stored = file != null;
        kept = stored && apart;
        open = false;
        page = List.of();
        this.asked = asked;
        if (asked) wanted = wants(plays);
        listen(true);
        back();
        handler.postDelayed(slow, PATIENCE);
        if (screen != null) screen.turned();
        if (file != null) establish(id); else { report(); find(id); }
    }

    /**
     * Asks whether a download is still open to everyone. Its proved owner hears it either way, and only its name waits.
     * Without a proved owner it plays only if Substack says so now, or said so last when nothing answers.
     */
    private void establish(String id) {
        boolean before = Access.marked(row), gate = apart;
        String file = Downloads.file(context, owner, id).getPath();
        if (offline()) {
            open = before;
            if (!gate || open) load(file); else refuse();
            return;
        }
        int mine = request;
        Episode.find(id, found -> {
            if (mine != request) return;
            // Substack's name is for the recording it gives out now, so it only fits a file of that same recording.
            boolean same = found.row() != null && found.row().optString("sound").equals(row.optString("sound"));
            open = found.reached() ? same : before;
            if (same) {
                try { for (String name : new String[]{"headline", "text", "pub", "cover", Access.MARK}) row.put(name, found.row().get(name)); }
                catch (JSONException impossible) { throw new AssertionError(impossible); }
                Downloads.confirm(context, owner, id, found.row());
            } else if (found.reached() && found.row() == null) {
                row.remove(Access.MARK);
                Downloads.withdraw(context, owner, id);
            }
            if (screen != null && found.reached()) screen.turned();
            if (!gate) report();
            else if (open || !apart) load(file);
            else refuse();
        });
        if (gate) report(); else load(file);
    }

    /** A download that is not known to be open to everyone waits for its owner. The rest of the list goes on. */
    private void refuse() {
        if (screen != null) screen.say("This download plays once Substack confirms your account");
        if (ahead.isEmpty()) end(); else next(false);
    }

    /** Asks Substack for the recording each time, because an episode can close after it was put in a list. */
    private void find(String id) {
        int mine = request;
        Episode.find(id, found -> {
            if (mine != request) return;
            if (found.row() != null) {
                try { row = found.row().put("target", row.optString("target")); }
                catch (JSONException impossible) { throw new AssertionError(impossible); }
                open = true;
                if (screen != null) screen.turned();
                load("https://api.substack.com/api/v1/audio/upload/" + row.optString("sound") + "/src");
            } else if (!found.reached()) broke();
            else {
                away = true;
                why = found.why();
                handler.removeCallbacks(slow);
                beat();
            }
        });
    }

    /** Only Substack's own page can play this one, and only the person decides to leave what they are reading. */
    private void toPage(String link, boolean started) {
        List<String> rest = new ArrayList<>(ahead);
        rest.add(0, link);
        int at = from;
        if (started && screen != null && playing(Downloads.id(link))) {
            hush();
            away = true;
            settle();
            screen.elsewhere(rest, at, true);
            return;
        }
        parted = row;
        drop();
        if (screen != null) screen.elsewhere(rest, at, started);
        else { page = rest; pageAt = at; }
    }

    /** The person chose the page, which takes over from here. It is a new Play. */
    void depart() {
        ask();
        if (sleepAt > 0 && SystemClock.elapsedRealtime() >= sleepAt) awake();
        parted = row;
        drop();
    }

    String why() { return why; }

    /** Play was pressed or is due, and the episode hasn't sounded yet. */
    boolean preparing() { return on() && wanted && !held && !begun && !broken && !over; }

    /** The person pressed Play and is still waiting for the sound. */
    boolean awaited() { return preparing() && asked; }

    /** Puts an episode that only its page can play back in the player, paused until the person presses Play. */
    void park(JSONObject about, List<String> links, int at) {
        if (owner == null || links.isEmpty()) return;
        callOff();
        hush();
        String id = Downloads.id(links.get(0));
        if (!playing(id)) why = "";
        else if (about == null) about = row;
        if (about == null && parted != null && id.equals(Downloads.id(parted))) about = parted;
        if (personal()) for (JSONObject one : queue.values()) if (about == null && id.equals(Downloads.id(one))) about = one;
        row = about == null ? named(links.get(0)) : about;
        ahead.clear();
        ahead.addAll(links.subList(1, links.size()));
        page = List.of();
        turn = java.util.UUID.randomUUID().toString();
        from = at;
        begun = broken = stored = kept = open = asked = wanted = owed = over = false;
        away = true;
        if (screen != null) screen.turned();
        report();
    }

    /** A window with a proved account shows the player from here on. */
    void show(Screen next) {
        boolean same = screen == next;
        screen = next;
        List<String> rest = proven && !unsure ? page : List.of();
        if (proven && !unsure) page = List.of();
        if (!rest.isEmpty()) next.elsewhere(rest, pageAt, false);
        if (!on() || same) return;
        next.turned();
        if (broken) { report(); next.broke(stored); } else beat();
    }

    /** The window went away or no longer has a proved account. The controls outside look again at how long it was paused. */
    void hide(Screen last) {
        if (screen != last) return;
        screen = null;
        if (watch != null) watch.run();
    }

    /** Asks for the controls outside the applet. That only works while the applet is on the screen. */
    private void back() { if (!backed && screen != null) backed = PlaybackService.start(context); }

    /** The controls are gone or never came. */
    void unbacked() {
        backed = false;
        if (screen == null) command("pause");
    }

    private void load(String source) {
        EpisodeProgress.Position at = remembers() ? mine().get(row) : null;
        if (from < 0) from = at == null || at.ended() ? 0 : at.elapsed();
        try { audio = new LocalAudio(context, source, from, rate(), beat, this::focused); }
        catch (IOException unreadable) { broke(); return; }
        report();
    }

    private double rate() {
        return Prefs.of(context, "reader").getFloat("speed", 1);
    }

    /** Looks at the sound and acts on what was asked for. It runs after every change and while something plays. */
    private void beat() {
        handler.removeCallbacks(beat);
        if (!on()) return;
        if (away) {
            if (wanted && !held) toPage(Shelf.link(row), asked); else report();
            return;
        }
        if (audio == null) { report(); return; }
        if (audio.failed()) { broke(); return; }
        if (audio.ready()) handler.removeCallbacks(slow);
        if (audio.ended()) {
            report();
            if (lastEpisode) end(); else if (locked()) await(); else next(false);
            return;
        }
        if (sleepAt > 0 && audio.running() && SystemClock.elapsedRealtime() >= sleepAt) { doze(); return; }
        if (audio.ready() && wanted && !held && !audio.running()) start();
        if (audio != null && audio.running()) {
            int now = audio.elapsed();
            if (now != movedTo) { movedTo = now; movedAt = SystemClock.elapsedRealtime(); }
            // A stream that stands still would keep the phone awake for nothing. Play tries again from here.
            else if (SystemClock.elapsedRealtime() - movedAt > PATIENCE) { broke(); return; }
        }
        report();
        if (audio != null && (audio.running() || audio.waiting())) handler.postDelayed(beat, screen == null ? 5000 : 500);
    }

    private void start() {
        movedTo = -1;
        if (sleepAt > 0 && SystemClock.elapsedRealtime() >= sleepAt) { doze(); return; }
        if (!audio.start()) {
            callOff();
            wanted = false;
            if (screen != null) screen.say("Another app is using the sound");
        } else if (!begun) {
            begun = true;
            if (personal()) leaveQueue(Downloads.id(row)); else owed = !apart;
        }
    }

    /** The episode is over while nobody is proved. What follows waits a moment for its owner, then for the person. */
    private void await() {
        if (ahead.isEmpty() && upcoming() == null) { end(); return; }
        hush();
        from = 0;
        asked = false;
        over = true;
        patient();
        report();
    }

    private void patient() {
        handler.removeCallbacks(patience);
        overUntil = SystemClock.elapsedRealtime() + PATIENCE;
        handler.postDelayed(patience, PATIENCE);
    }

    private void settle() {
        callOff();
        wanted = false;
        report();
    }

    /** An episode leaves Up next once it is heard. The library may be closed, so the change waits for it. */
    void leaveQueue(String id) {
        String link = null;
        for (String one : queue.keySet()) if (id.equals(Downloads.id(one))) link = one;
        if (link == null) return;
        queue.remove(link);
        var store = Prefs.of(context, "reading-marks-" + owner);
        Set<String> all = new HashSet<>(store.getStringSet("started", Set.of()));
        all.add(link);
        store.edit().putStringSet("started", all).apply();
        if (screen != null) screen.began();
    }

    private void focused(int change) {
        if (audio == null) return;
        if (change == AudioManager.AUDIOFOCUS_GAIN) held = false;
        else {
            // Sound comes back by itself after a call or a prompt, but not after another player took over.
            if (change == AudioManager.AUDIOFOCUS_LOSS) { callOff(); wanted = held = false; }
            else held = wanted;
            audio.pause(held);
        }
        beat();
    }

    void command(String operation) {
        if (!on()) return;
        switch (operation) {
            case "resume" -> {
                ask();
                asked = true;
                // This one was heard to its end, so Play is for the one after it.
                if (over && personal()) { next(true); return; }
                if (broken) { turn(row, from, true); return; }
                if (sleepAt > 0 && SystemClock.elapsedRealtime() >= sleepAt) awake();
                wanted = true;
                held = false;
                back();
                if (over) {
                    patient();
                    if (screen != null) screen.say("The next episode waits until Substack confirms your account");
                }
            }
            case "pause" -> {
                callOff();
                wanted = held = false;
                if (audio != null) audio.pause(false);
            }
            case "forward" -> skip(15);
            case "rewind" -> skip(-15);
            case "speed" -> { if (audio != null) audio.speed(rate()); }
            default -> { }
        }
        beat();
    }

    private void skip(int seconds) { if (audio != null && audio.ready() && !locked()) audio.seek(audio.elapsed() + seconds); }

    void seek(String key, int seconds) {
        if (!on() || locked() || !key.equals(key())) return;
        if (audio == null) from = seconds; else audio.seek(seconds);
        beat();
    }

    private void broke() {
        if (begun) from = remembers() ? -1 : heard; // The last place that was written down.
        hush();
        broken = true;
        wanted = false;
        report();
        if (screen != null) screen.broke(stored);
    }

    /** Silences the episode that is in the player and forgets every answer still on its way. */
    private void hush() {
        request++;
        held = false;
        handler.removeCallbacks(beat);
        handler.removeCallbacks(slow);
        handler.removeCallbacks(patience);
        if (audio != null) audio.close();
        audio = null;
        if (places != null) places.save();
        if (aside != null) aside.save();
    }

    /** Takes the player down and keeps the sleep timer, for when a page plays on. */
    void drop() {
        hush();
        ahead.clear();
        listen(false);
        wanted = broken = away = owed = over = kept = false;
        boolean was = on();
        row = null;
        state = new JSONObject();
        backed = false;
        if (was && screen != null) screen.over();
        if (watch != null) watch.run();
    }

    /** The end of the list, or of the person's interest in it. */
    void end() {
        callOff();
        awake();
        skipped.clear();
        drop();
    }

    // The sleep timer also covers Substack's own player, so it runs whether or not something plays here.

    void sleep(int minutes) {
        awake();
        lastEpisode = minutes < 0;
        if (minutes <= 0) return;
        sleepAt = SystemClock.elapsedRealtime() + minutes * 60000L;
        handler.postDelayed(doze, minutes * 60000L);
    }

    long sleepAt() { return sleepAt; }
    boolean lastEpisode() { return lastEpisode; }

    private void awake() {
        handler.removeCallbacks(doze);
        sleepAt = 0;
        sleepPick = 0;
        lastEpisode = false;
    }

    /** Time is up. An episode that is still loading stays quiet too. */
    private void doze() {
        awake();
        callOff();
        if (screen != null) screen.asleep();
        command("pause");
    }

    // Telling the others

    void report() {
        if (!on()) return;
        boolean ready = audio != null && audio.ready(), ended = audio != null && audio.ended();
        heard = audio == null ? Math.max(0, from) : audio.elapsed();
        JSONObject state = new JSONObject();
        try {
            state.put("key", ended ? "" : key()).put("endedKey", ended ? key() : "").put("rate", Math.round(rate() * 100) / 100d)
                .put("failed", broken).put("preparing", preparing()).put("loading", !broken && wanted && (!ready || audio.waiting()))
                .put("paused", ready ? !audio.running() : !wanted).put("seekable", ready && !locked())
                // It may go on from where the owner stopped before, so the place shows only to the owner.
                .put("veiled", veiled()).put("elapsed", veiled() ? 0 : heard)
                .put("duration", ready ? audio.duration() : row.optInt("seconds"));
        } catch (JSONException impossible) { throw new AssertionError(impossible); }
        if (ended) finish = remembers() ? null : state;
        if (begun && ready && remembers()) mine().observe(row.optString("target"), key(), state);
        if (ended) return;
        this.state = state;
        if (screen != null) screen.heard(state);
        if (watch != null) watch.run();
    }

    // For the controls outside the applet

    JSONObject state() { return state; }
    boolean wanted() { return on() && wanted; }
    /** Something sounds or loads, so the phone may not fall asleep. */
    boolean busy() { return wanted() && !held && !broken; }
    /** Substack said in this Play, or when it was downloaded, that everyone may hear it. */
    boolean open() { return open; }
    boolean streams() { return on() && !stored; }

    /** Only the name of an episode that is open to everyone leaves the applet. */
    String title() {
        if (broken) return "This episode didn't load";
        return open ? row.optString("headline", "Episode") : away ? "An episode on Substack" : stored ? "Downloaded episode" : "Loading the next episode";
    }

    String show() { return broken ? "Play tries again" : open ? row.optString("pub") : ""; }

    private void listen(boolean on) {
        if (listening == on) return;
        listening = on;
        if (!on) context.unregisterReceiver(unplugged);
        else {
            IntentFilter noisy = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
            if (android.os.Build.VERSION.SDK_INT >= 33) context.registerReceiver(unplugged, noisy, Context.RECEIVER_NOT_EXPORTED);
            else context.registerReceiver(unplugged, noisy);
        }
    }

    private boolean offline() {
        var network = context.getSystemService(android.net.ConnectivityManager.class);
        return network != null && network.getActiveNetwork() == null;
    }
}
