package applet;

import android.content.Context;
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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Plays downloaded and free episodes on the phone, one after another. It keeps the list, the place in each
 * episode, the sound focus and the sleep timer, and needs no page for any of it. Three things stay apart:
 * another episode taking over ({@link #turn}), the list coming to its end ({@link #end}) and the account
 * leaving ({@link #leave}). Nothing sounds without the {@link Start} of a press, here or on Substack's page.
 *
 * <p>Only a list that Play all started goes on by itself, and only while nothing came between: each following episode
 * then gets a start of its own from the one that was heard to its end. Every interruption goes through {@link #still}
 * and ends the list as well as the sound: a pause here or from outside, another app's sound, the headphones, the sleep
 * timer, leaving the applet and losing the proof of the account. Play then goes on with the one episode in the player.
 */
final class Tape implements Sound.Holder {
    /** What shows the player while the applet is open. */
    interface Screen {
        /** Another episode is in the player. */
        void turned();
        void heard(JSONObject state);
        void over();
        /** It gave up, and {@link #why} says what happened. Unreadable means that the downloaded file is at fault. */
        void broke(boolean unreadable);
        /** No sound came from a page in time. */
        void late();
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
        /** Nobody proves the account any more that this belongs to. Its title, its artwork and its controls go at once. */
        void unproved();
    }

    private static final String READY = "The recording didn't get ready in time.";
    static final String UNNAMED = "Next episode";
    /** A stream that stands still this long is given up. */
    private static final int STALLED = 40_000;
    private static final ExecutorService FILES = Executors.newSingleThreadExecutor(job -> {
        Thread thread = new Thread(job, "episode-files");
        thread.setDaemon(true);
        return thread;
    });

    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayDeque<String> ahead = new ArrayDeque<>();
    /** Up next as the library last had it, so the next episode is known while no page is open. */
    private final LinkedHashMap<String, JSONObject> queue = new LinkedHashMap<>();
    /** What follows was taken from Up next when Play all was pressed, so what leaves Up next leaves it too. */
    private boolean queued;
    /** Has the phone's sound, and is the only one that lets anything be heard. */
    private final Sound sound;
    private final Runnable beat = this::beat, late = this::late, doze = this::doze, untold = this::untold;

    private static Tape tape;

    /** One player for the whole app, so a window that opens again finds what is playing. */
    static Tape of(Context context) {
        if (tape == null) tape = new Tape(context.getApplicationContext());
        return tape;
    }

    /** Nothing is shown while no account is proved. */
    Screen screen;
    /** The window is there, but the player waits for the proof of its owner and shows nothing. */
    private boolean covered;
    /** The controls outside the applet, and if they are there. They never let anything play without the window. */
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
    /** Why the phone can't play it, in words for the person. */
    private String why = "";
    /** What is being waited for, said when it takes too long. */
    private String stage = "";
    /** The last episode that went to a page, so its name is still known when it comes back paused. */
    private JSONObject parted;
    /** Goes up with every Play the person presses, and with nothing else. */
    private int plays;
    /** The last press. A pause, the sleep timer, the headphones, another app's sound or the time ended it. */
    private Start start;
    private String owner;
    private int slot;
    private Positions places;
    /** The places of downloads that played while the owner was not proved. The owner's own never mix with them. */
    private Positions aside;
    /** Started while no account was proved. It then neither shows nor changes what was heard before or waits in Up next. */
    private boolean apart;
    /** Whether the owner is still proved. Without it nothing of the owner's plays, and Up next, positions and marks wait. */
    private boolean proven;
    /** Another page is on its way and has not said who is here. Nothing of the owner's is used or changed meanwhile. */
    private boolean unsure;
    /** How long an episode may go on without the proof, from the moment it went. More page changes don't give it more. */
    private static final long UNPROVED = 10_000;
    /** When that time is over, or 0 while nothing is open. */
    private long cutoff;
    /** A download that started while the owner was not proved. Its place is kept apart from the owner's. */
    private boolean kept;
    /** This episode began while the owner was not proved, so it still has to leave Up next. */
    private boolean owed;
    /** This episode ended while the owner was not proved, and what follows it waits for Play. */
    private boolean over;
    /** What the player said at that end, to write down once the owner is proved. */
    private JSONObject finish;
    /** The last place of this stay in the player. */
    private int heard;
    private LocalAudio audio;
    /** The episode in the player, also while it loads or after it failed. */
    private JSONObject row;
    /** Begun means that this episode was heard in this stay. Unreadable is a download whose file is at fault. */
    private boolean begun, broken, unreadable, asked;
    /** The file on this phone and its record don't belong together, which only the list of downloads can settle. */
    private boolean unmatched;
    /** Substack gives out another recording for this episode than the file here. The person decides which one plays. */
    private boolean contested;
    /** Substack was asked about a download, and nothing sounds without the answer. */
    private boolean unsaid;
    /** The download that was looked at, and its fingerprint when nothing says that these are the bytes that arrived. */
    private Downloads.Match seen;
    private String unproved = "";
    /** The person said to play that very file before its fingerprint was known. It holds for that one press. */
    private record Agreed(Start start, Downloads.Match file) {
        boolean covers(Start one, Downloads.Match other) {
            return one != null && one == start && file.print().equals(other.print()) && file.row().optString("job").equals(other.row().optString("job"));
        }
    }
    private Agreed agreed;
    /** The person has to say whether that file plays. */
    private boolean doubted;
    private int request, from;
    /** What the press asks of the network, until the episode is let go. */
    private Call call = new Call();
    /** Tells one stay in the player from every other, also after the applet was closed in between. */
    private String turn = "";
    /** The last place that was heard and when, to notice a stream that no longer moves. */
    private int movedTo;
    private long movedAt;
    private long sleepAt;
    private boolean lastEpisode;
    /** The choice in the sleep list that is on. */
    int sleepPick;

    private Tape(Context context) {
        this.context = context;
        sound = Sound.of(context);
    }

    /** Asks for the phone's sound at the press. Without it nothing of this press goes on. */
    private boolean grab() {
        String taken = sound.take(start, this);
        if (!taken.isEmpty()) silenced(taken);
        return taken.isEmpty();
    }

    boolean on() { return row != null; }

    /** Whether it was started without an account, so there is no proof it could lose. */
    boolean apart() { return on() && apart; }

    /** What waits here belongs to an account that nobody proves now, so nothing of it may be shown. */
    boolean hidden() { return on() && !apart && !proven; }
    JSONObject row() { return row; }
    boolean playing(String id) { return on() && !id.isEmpty() && id.equals(Downloads.id(row)); }
    String turn() { return turn; }
    String key() { return on() ? "local-" + Downloads.id(row) : ""; }

    // One Play and everything that follows from it

    /** Here and nowhere else does a press become a start. The one before it is over. */
    private Start press(String episode, String turn) {
        silence();
        if (start != null) start.end(Start.Result.CANCELLED);
        return follow(new Start(owner, slot, episode, turn, ++plays));
    }

    /** The person pressed Play on Substack's own player, or for its page. */
    Start press(String episode) {
        quit();
        return owner == null ? null : press(episode, fresh());
    }

    private Start follow(Start next) {
        start = next;
        handler.removeCallbacks(late);
        handler.postDelayed(late, next.left());
        return next;
    }

    private static String fresh() { return java.util.UUID.randomUUID().toString(); }

    /** Silence comes first, whatever ends or follows. Only then do the press and the phone's sound go. */
    private void silence() {
        LocalAudio last = audio;
        if (last != null) last.pause();
    }

    /** Ends the last press, however far it had come. */
    void quit() { quit(Start.Result.CANCELLED); }

    private void quit(Start.Result how) {
        silence();
        if (start != null) start.end(how);
        start = null;
        handler.removeCallbacks(late);
        sound.leave(this, how);
    }

    int wish() { return plays; }

    /** Whether this very press still counts, for the same owner in the same slot. */
    boolean holds(Start one) {
        return one != null && one == start && one.live() && one.owner.equals(owner) && one.slot == slot
            && (sleepAt == 0 || SystemClock.elapsedRealtime() < sleepAt);
    }

    /** Whether the episode in the player may sound. */
    private boolean live() { return on() && holds(start) && start.fits(owner, slot, Downloads.id(row), turn); }

    /** Pressed, and no sound yet. */
    private boolean pending() { return live() && start.pending(); }

    private void late() {
        if (start == null || start.heard()) return;
        if (start.left() > 0) { follow(start); return; }
        if (on()) { broke(stage); return; }
        quit();
        if (screen != null) screen.late();
    }

    // Whose it is and what comes next

    /** Whose sound this is from here on, and whether that was proved just now. What played for another one ends here. */
    void owner(String next, boolean sure, int slot) {
        if (!next.equals(owner) || slot != this.slot) {
            leave();
            owner = next;
            this.slot = slot;
            places = Positions.of(context, next);
            aside = Positions.aside(context, next);
        }
        if (!sure) { lapse(); return; }
        // An answer after the time is too late for what was playing. That ends first, and the answer is for a new Play.
        if (late(cutoff)) untold();
        proven = true;
        known();
    }

    /** The owner is no longer proved. Silence comes first, and only a new press after the next proof plays again. */
    void lapse() {
        if (!proven) { known(); return; }
        boolean waited = !apart && pending();
        Screen last = screen;
        if (!apart) rest(); // This writes the place down, as long as it is known to be the owner's.
        proven = false;
        known();
        if (places != null) places.save();
        report(); // Next, seeking and the place in the episode go from every control.
        if (last == null) return;
        last.unproved();
        if (waited) last.say(UNSTARTED);
    }

    private static final String UNSTARTED = "The episode hadn't started yet. Press Play again.";

    /**
     * The person left the applet, whatever is in front of it now, or the proof is gone. The sound ends, and what was to
     * follow with it, whether or not there are controls outside. Coming back plays nothing. One episode can still wait for Play.
     */
    void rest() {
        if (!on()) return;
        command("pause");
        while (ahead.size() > 1) ahead.removeLast();
        queued = false;
    }

    /**
     * The page that proved the owner is being replaced by another one of the same account. That is no loss of the proof,
     * so what is heard goes on, but not for long. The next page confirms the owner with {@link #owner} or ends it. The
     * clock starts here and belongs to the player, so nothing a page does or fails to do can move it.
     */
    void doubt() {
        if (unsure || !proven) return; // The page after that one has only what is left of the same time.
        unsure = true;
        cutoff = SystemClock.elapsedRealtime() + UNPROVED;
        handler.postDelayed(untold, UNPROVED);
        unready();
        limit();
        report(); // Next and seeking wait for the answer.
    }

    private static boolean late(long cutoff) { return cutoff > 0 && SystemClock.elapsedRealtime() >= cutoff; }

    /** The sound keeps the same time by itself, so a window that is stuck can't give the episode more of it. */
    private void limit() {
        Start one = start;
        if (unsure && !apart && one != null) sound.limit(one, cutoff, () -> expired(one));
    }

    /** It is silent already. The player on the screen follows. */
    private void expired(Start one) {
        if (one != start) return;
        if (unsure) untold();
        else silenced("Paused, because Substack took too long to confirm your account"); // The answer came in that very moment.
    }

    /** Whether the owner is still here has been answered. */
    private void known() {
        unsure = false;
        cutoff = 0;
        sound.unlimit();
        handler.removeCallbacks(untold);
    }

    /** Nobody confirmed the owner in time. A download that needs no proof plays on, everything else waits for a new Play. */
    private void untold() {
        if (!unsure) return;
        cutoff = 0; // Pausing looks at the sound once more, and that is not another end.
        Screen last = screen;
        boolean sounding = !apart && on() && start != null && start.heard(); // Also when the sound itself has just ended it.
        lapse();
        if (sounding && last != null) last.say("Paused, because Substack hasn't confirmed your account");
    }

    /** An episode that only gets ready for the owner is let go. */
    private void unready() {
        if (apart || !pending()) return;
        still();
        if (screen != null) screen.say(UNSTARTED);
    }
    boolean unsure() { return unsure; }

    /** The same owner is proved again, so what waited to be written down is. That starts nothing. */
    void restore() {
        if (!on() || !personal()) return;
        if (owed) leaveQueue(Downloads.id(row));
        owed = false;
        if (over && finish != null) places.observe(row.optString("target"), key(), finish);
        finish = null;
        report();
    }

    /** Episodes with a place that nobody has claimed yet, once the owner is proved. */
    int unclaimed() { return proven && !unsure && aside != null ? aside.size() : 0; }

    /** Those places as they are now, for a question about exactly these. */
    java.util.Map<String, EpisodeProgress.Position> waiting() { return unclaimed() == 0 ? java.util.Map.of() : aside.held(); }

    /**
     * The owner takes the places they were asked about, or lets them go. An episode that has played on since then is
     * not among them. What is in the player follows the answer only if its own place was settled.
     */
    void claim(java.util.Map<String, EpisodeProgress.Position> asked, boolean mine, java.util.function.Consumer<java.util.Set<String>> done) {
        if (unclaimed() == 0) return;
        Positions from = aside;
        String part = turn();
        places.settle(from, asked, mine, FILES, settled -> {
            // The player can be empty, before the question or by the time it is answered.
            if (on() && settled != null && from == aside && part.equals(turn()) && settled.contains(Downloads.id(row))
                && !from.held().containsKey(Downloads.id(row))) claimed(mine);
            done.accept(settled);
        });
    }

    private void claimed(boolean mine) {
        if (!on() || !apart || !kept) return;
        kept = false;
        if (!mine) return;
        apart = false;
        limit(); // Now it needs the owner like any other.
        if (begun) leaveQueue(Downloads.id(row));
        report();
    }

    private boolean personal() { return proven && !unsure && !apart; }
    /** Whether the place in this episode may be read and written down. */
    private boolean remembers() { return personal() || apart && kept; }
    private Positions mine() { return apart ? aside : places; }
    /** What follows belongs to an owner who is not proved now. A list started without an account has none. */
    private boolean locked() { return (!proven || unsure) && !apart; }
    /** The account is gone, and with it everything that belonged to it. */
    void leave() {
        end();
        queue.clear();
        page = List.of();
        parted = null;
        owner = null;
        places = aside = null;
        proven = false;
        known();
    }

    boolean of(String account) { return account.equals(owner); }

    void queue(String of, Map<String, JSONObject> rows) {
        if (!of.equals(owner)) return;
        // What the person takes out of Up next isn't played from there any more. What they add later waits for its own Play.
        if (queued) ahead.removeIf(link -> queue.containsKey(link) && !rows.containsKey(link));
        queue.clear();
        queue.putAll(rows);
        if (on() && watch != null) watch.run(); // Next can come or go with the list.
    }

    boolean hasNext() { return !locked() && !ahead.isEmpty(); }

    // Playing

    /** Starts this one episode and nothing after it. A negative time carries on from where it stopped before. */
    void play(JSONObject episode, int at, boolean proven) {
        if (owner == null) return;
        ahead.clear();
        queued = false;
        apart = !proven;
        turn(episode, at, press(Downloads.id(episode), fresh()), true);
    }

    /** Plays these in order and nothing else, or without any what waits in Up next now. */
    void begin(Collection<String> links, boolean proven) {
        if (owner == null) return;
        apart = !proven;
        ahead.clear();
        queued = links.isEmpty() && personal();
        ahead.addAll(queued ? queue.keySet() : links);
        next(true, true);
    }

    /** Goes on with these after a page finished its episode, under the press that the page played for. */
    void carry(Collection<String> links) {
        ahead.clear();
        queued = false;
        ahead.addAll(links);
        if (start != null) start.complete();
        next(false, true);
    }

    /** The next episode of the list. That is a press too. */
    void skip() {
        if (!hasNext()) return; // A Next that nobody could answer is gone, and is not done later.
        next(true, screen != null);
    }

    /**
     * Moves on, for a press or because an episode was heard to its end under one. Without either the next one waits.
     * Asked means the person is there to answer a question about a page.
     */
    private void next(boolean pressed, boolean asked) {
        String link = ahead.pollFirst();
        if (link == null) { end(); return; }
        String id = Downloads.id(link);
        Start next = pressed ? press(id, fresh()) : start == null ? null : start.next(id, fresh());
        if (next == null) {
            List<String> rest = new ArrayList<>(ahead);
            rest.add(0, link);
            park(null, rest, -1, "");
            return;
        }
        JSONObject known = personal() ? queue.get(link) : null;
        turn(known == null ? named(link) : known, -1, pressed ? next : follow(next), asked);
    }

    static JSONObject named(String link) {
        try { return new JSONObject().put("kind", "episode").put("target", link).put("headline", UNNAMED); }
        catch (JSONException impossible) { throw new AssertionError(impossible); }
    }

    /** Another episode takes over. The list and the sleep timer stay as they are. */
    private void turn(JSONObject episode, int at, Start start, boolean asked) { turn(episode, at, start, asked, true); }

    /** Without the phone's own files the recording comes from Substack, whatever is downloaded. */
    private void turn(JSONObject episode, int at, Start start, boolean asked, boolean files) {
        String id = Downloads.id(episode);
        hush();
        call = new Call();
        finish = null;
        covered = false;
        row = episode;
        from = at;
        turn = start.turn;
        begun = broken = unreadable = unmatched = contested = doubted = unsaid = away = owed = over = stored = kept = open = false;
        unproved = "";
        seen = null;
        why = "";
        stage = "The phone took too long to look for this episode.";
        page = List.of();
        this.asked = asked;
        back();
        if (screen != null) screen.turned();
        report();
        if (!grab()) return;
        if (id.isEmpty()) { toPage(Shelf.link(episode), asked); return; }
        String of = owner;
        int mine = request;
        FILES.execute(() -> {
            Downloads.Match file = files ? Downloads.match(context, of, id) : null;
            handler.post(() -> { if (mine == request) found(id, file); });
        });
    }

    /** The phone knows whether this episode is downloaded. Either way Substack is asked about it now. */
    private void found(String id, Downloads.Match match) {
        if (match == null) {
            if (asked && screen != null && offline()) {
                end();
                if (screen != null) screen.offline();
                return;
            }
            find(id);
            return;
        }
        if (match.file() == null) {
            unmatched = true;
            broke(match.trouble());
            return;
        }
        JSONObject file = match.row();
        try { file.put("target", row.optString("target")); }
        catch (JSONException impossible) { throw new AssertionError(impossible); }
        row = file;
        seen = match;
        stored = true;
        kept = apart;
        if (screen != null) screen.turned();
        if (!apart && !Downloads.rival(file).isEmpty()) contest(); else establish(id, match);
    }

    /** Two recordings claim this episode. Neither plays until the person says which, and both stay. */
    private void contest() {
        contested = true;
        broke("Substack now gives out another recording of this episode than the one on this phone. Both stay as they are.");
    }

    /** Nothing tells whether this file is what once arrived, so the person is asked, once for exactly these bytes. */
    private void doubt(String digest) {
        unproved = digest;
        if (unsaid) return; // Substack's answer may leave another question.
        if (apart) { refuse(); return; }
        doubted = true;
        broke("An earlier version of this applet downloaded this episode and didn't note what arrived. The applet can't tell whether the file is still the same.");
    }

    /** The person's answer to either question, which is a new press. */
    void settle(boolean download) {
        if (!contested && !doubted || owner == null) return;
        String of = owner, id = Downloads.id(row), digest = unproved;
        boolean two = contested;
        JSONObject about = row;
        Downloads.Match file = seen;
        if (download) FILES.execute(() -> {
            if (two) Downloads.choose(context, of, id, about);
            if (!digest.isEmpty()) Downloads.vouch(context, of, id, file, digest);
        });
        Start next = press(id, fresh());
        // The file is read once, when it opens, and only as long as this press waits for it.
        agreed = download && digest.isEmpty() && file != null ? new Agreed(next, file) : null;
        turn(row, from, next, true, download);
    }

    /**
     * Asks whether a download is still open to everyone and still the recording that Substack gives out. Its proved
     * owner hears it either way, and only its name waits. Another recording stops it, at any time, until the person decides.
     * Without a proved owner it plays only if Substack says so now, or said so last when nothing answers.
     */
    private void establish(String id, Downloads.Match file) {
        boolean before = Access.marked(row), gate = apart;
        String sound = row.optString("sound");
        if (offline()) {
            open = before;
            if (!gate || open) load(file, null); else refuse();
            return;
        }
        stage = "Substack didn't answer about this episode in time.";
        unsaid = true;
        int mine = request;
        String of = owner;
        JSONObject about = row;
        Episode.find(id, call, found -> {
            if (mine != request) return;
            unsaid = false;
            stage = READY;
            String given = found.row() == null ? "" : found.row().optString("sound");
            // Substack's name is for the recording it gives out now, so it only fits a file of that same recording.
            boolean same = given.equals(sound);
            open = found.reached() ? same : before;
            if (same) {
                try { for (String name : new String[]{"headline", "text", "pub", "cover", Access.MARK}) row.put(name, found.row().get(name)); }
                catch (JSONException impossible) { throw new AssertionError(impossible); }
            } else if (found.ends(sound)) row.remove(Access.MARK); // An answer that leaves something out or contradicts itself takes nothing away.
            FILES.execute(() -> {
                if (same) Downloads.confirm(of, id, found.row());
                else if (found.ends(sound)) Downloads.withdraw(context, of, id, about);
                if (!given.isEmpty()) Downloads.compare(context, of, id, about, given);
                handler.post(() -> { if (mine == request && screen != null && found.reached()) screen.turned(); });
            });
            if (!given.isEmpty() && !same && !apart && !given.equals(row.optString("chosen"))) contest();
            else if (!unproved.isEmpty()) doubt(unproved);
            else if (!gate) beat();
            else if (open || !apart) load(file, null);
            else refuse();
        });
        if (gate) report(); else load(file, null);
    }

    /** A download that is not known to be open to everyone waits for its owner. Nothing else plays in its place. */
    private void refuse() { broke("This download plays once Substack confirms your account."); }

    /** Asks Substack for the recording each time, because an episode can close after it was put in a list. */
    private void find(String id) {
        int mine = request;
        stage = "Substack didn't answer about this episode in time.";
        Episode.find(id, call, found -> {
            if (mine != request) return;
            if (found.row() == null) {
                if (!found.reached()) { broke(found.why()); return; }
                why = found.why();
                if (live()) toPage(Shelf.link(row), asked); else still();
                return;
            }
            try { row = found.row().put("target", row.optString("target")); }
            catch (JSONException impossible) { throw new AssertionError(impossible); }
            open = true;
            if (screen != null) screen.turned();
            stage = "Substack's recording didn't open in time.";
            Wire.source(id, row.optString("sound"), call, source -> {
                if (mine != request) { if (source.stream() != null) source.stream().close(); return; }
                if (source.stream() == null) broke(source.why()); else load(null, source.stream());
            });
        });
    }

    /** Only Substack's own page can play this one, and only the person decides to leave what they are reading. */
    private void toPage(String link, boolean started) {
        quit(); // The answer to the question is the next press.
        List<String> rest = new ArrayList<>(ahead);
        rest.add(0, link);
        int at = from;
        if (started && screen != null && playing(Downloads.id(link))) {
            hush();
            away = true;
            report();
            screen.elsewhere(rest, at, true);
            return;
        }
        parted = row;
        drop();
        if (screen != null) screen.elsewhere(rest, at, started);
        else { page = rest; pageAt = at; }
    }

    /** The person chose the page, which takes over from here. That was a new press. */
    Start depart(String episode) {
        if (sleepAt > 0 && SystemClock.elapsedRealtime() >= sleepAt) awake();
        parted = row;
        drop();
        return press(episode);
    }

    String why() { return why; }

    /** Play was pressed or is due, and the episode hasn't sounded yet. */
    boolean preparing() { return pending() && !begun; }

    /** Something gets ready and wasn't heard yet, pressed just now or next in its list. */
    boolean awaited() { return pending(); }

    /** The person pressed Play for this episode, and it isn't only the next one in a list. */
    boolean chosen() { return asked; }

    /** It was heard to its end, and Play is for the one after it. */
    boolean over() { return over; }

    /** The file on this phone doesn't belong to its record. */
    boolean unmatched() { return unmatched; }

    /** Two recordings claim this episode, and the person has to say which one plays. */
    boolean contested() { return contested; }

    /** Only the person can say whether the file on this phone plays. */
    boolean doubted() { return doubted; }

    /** Puts an episode that only its page can play back in the player, paused until the person presses Play. */
    void park(JSONObject about, List<String> links, int at, String words) {
        if (owner == null || links.isEmpty()) return;
        quit();
        hush();
        String id = Downloads.id(links.get(0));
        if (playing(id) && about == null) about = row;
        why = words;
        if (about == null && parted != null && id.equals(Downloads.id(parted))) about = parted;
        if (personal()) for (JSONObject one : queue.values()) if (about == null && id.equals(Downloads.id(one))) about = one;
        row = about == null ? named(links.get(0)) : about;
        ahead.clear();
        ahead.addAll(links.subList(1, links.size()));
        page = List.of();
        turn = fresh();
        from = at;
        begun = broken = unreadable = unmatched = contested = doubted = unsaid = stored = kept = open = asked = owed = over = false;
        away = true;
        if (screen != null) screen.turned();
        report();
    }

    /** A window with a proved account shows the player from here on. */
    void show(Screen next) {
        boolean same = screen == next && !covered;
        screen = next;
        List<String> rest = proven && !unsure ? page : List.of();
        if (proven && !unsure) page = List.of();
        if (!rest.isEmpty()) next.elsewhere(rest, pageAt, false);
        covered = hidden();
        if (!on() || same || covered) return;
        next.turned();
        if (broken) { report(); next.broke(unreadable); } else beat();
    }

    /** The window went away or no longer has a proved account. The controls outside look again at how long it was paused. */
    void hide(Screen last) {
        if (screen != last) return;
        if (pending()) still(); // What only gets ready is let go, so controls that come back later don't start it.
        screen = null;
        if (watch != null) watch.run();
    }

    /** Asks for the controls outside the applet. That only works while the applet is on the screen. */
    private void back() { if (!backed && screen != null && !PlaybackService.start(context)) unbacked(); }

    /** The controls are gone, never came, or can't be seen. {@link PlaybackService} says when they are there. */
    void unbacked() {
        backed = false;
        if (screen == null) command("pause");
    }

    private void load(Downloads.Match file, Stream stream) {
        EpisodeProgress.Position at = remembers() ? mine().get(row) : null;
        if (from < 0) from = at == null || at.ended() ? 0 : at.elapsed();
        if (!unsaid) stage = READY;
        int mine = request, place = from;
        Start one = start;
        double rate = rate();
        long bytes = row.optLong("bytes");
        String of = owner, id = Downloads.id(row);
        boolean agrees = file != null && agreed != null && agreed.covers(one, file);
        FILES.execute(() -> {
            LocalAudio made = null;
            boolean another = false;
            Downloads.Opened open = null;
            // What it says on the way is heard once it is in the player.
            try {
                if (file != null) open = Downloads.open(context, of, id, file, () -> one != null && one.live());
                another = file != null && open == null;
                if (open != null && agrees && open.word() == Downloads.Word.UNPROVED && one.live()) {
                    Downloads.vouch(context, of, id, file, open.digest());
                    open = new Downloads.Opened(open.file(), open.digest(), Downloads.Word.KNOWN);
                }
                if (open != null && open.word() != Downloads.Word.KNOWN) open.close();
                else if (!another) made = new LocalAudio(open == null ? null : open.file(), bytes, stream, place, rate, beat);
            } catch (IOException unreadable) { if (stream != null) stream.close(); /* Said below. */ }
            LocalAudio next = made;
            boolean moved = another;
            Downloads.Opened found = open;
            handler.post(() -> {
                if (mine != request) { if (next != null) next.close(); return; }
                if (moved) { broke(one != null && one.live() ? "The file on this phone changed while it opened." : stage); return; }
                if (found != null && found.word() == Downloads.Word.UNPROVED) { doubt(found.digest()); return; }
                if (found != null && found.word() == Downloads.Word.WRONG) {
                    unreadable = true;
                    broke("The file on this phone isn't what was downloaded any more, so it isn't played.");
                    return;
                }
                if (next == null) { spoiled(); return; }
                audio = next;
                beat();
            });
        });
        report();
    }

    private void spoiled() {
        unreadable = stored;
        String said = audio == null ? "" : audio.why();
        broke(!said.isEmpty() ? said : stored ? "The file on this phone can't be read." : begun ? "The recording stopped coming." : "Substack's recording didn't load.");
    }

    private double rate() {
        return Prefs.of(context, "reader").getFloat("speed", 1);
    }

    /** Looks at the sound and acts on what was asked for. It runs after every change and while something plays. */
    private void beat() {
        handler.removeCallbacks(beat);
        if (!on()) return;
        if (late(cutoff)) { untold(); return; }
        if (audio == null) { report(); return; }
        if (audio.failed()) { spoiled(); return; }
        if (audio.ended()) { finished(); return; }
        if (sleepAt > 0 && SystemClock.elapsedRealtime() >= sleepAt && start != null) { doze(); return; }
        if (!live()) { if (audio.running()) audio.pause(); }
        else if (start.pending() && audio.ready() && !audio.running() && !unsaid) {
            stage = "The recording got ready, but it didn't begin to play.";
            movedTo = -1;
            String doubt = doubtful();
            if (!doubt.isEmpty()) { broke(doubt); return; }
            audio.start();
        }
        // It plays without a sound until here. Everything is looked at once more before anyone hears it.
        if (audio.running() && start.pending() && audio.sounding()) {
            String doubt = doubtful();
            if (!doubt.isEmpty()) { broke(doubt); return; }
            // The time, the owner and the turn are the last thing before the sound. What is written down about it comes after.
            if (sound.raise(start, audio, this::sounds)) sounded();
        }
        if (audio.failed()) { spoiled(); return; }
        if (audio.running() && start.heard()) {
            int now = audio.elapsed();
            if (now != movedTo) { movedTo = now; movedAt = SystemClock.elapsedRealtime(); }
            // A stream that stands still would keep the phone awake for nothing. Play tries again from here.
            else if (SystemClock.elapsedRealtime() - movedAt > STALLED) { broke("The recording stopped coming."); return; }
        }
        report();
        if (audio != null && audio.running()) handler.postDelayed(beat, start.pending() ? 60 : screen == null ? 5000 : 500);
    }

    /** The last look before the sound. Nothing begins without a window that shows the player. */
    private boolean sounds() { return screen != null && !locked() && live() && start.sounded(); }

    /** Why what is open may not be heard, or nothing. Time that ran out ends the press on its own. */
    private String doubtful() {
        if (!live() || !sound.holds(start)) return "The sound wasn't free any more.";
        if (locked()) return "Substack hasn't confirmed your account.";
        if (stored) return "";
        if (!audio.streams().equals(row.optString("sound"))) return "The recording that opened isn't the one of this episode.";
        int said = row.optInt("seconds"), found = audio.duration();
        if (said > 0 && found > 0 && Math.abs(said - found) > Math.max(20, said / 20))
            return "The recording that opened is " + EpisodeProgress.stamp(found) + " long, but Substack says " + EpisodeProgress.stamp(said) + ".";
        return "";
    }

    private void sounded() {
        handler.removeCallbacks(late);
        if (begun) return;
        begun = true;
        if (personal()) leaveQueue(Downloads.id(row)); else owed = !apart;
    }

    /** Heard to its end. What follows needs the uninterrupted press that this one played for, and an owner who is proved now. */
    private void finished() {
        report();
        if (lastEpisode || ahead.isEmpty()) { end(); return; }
        if (personal() && live() && audio.whole() && start.complete()) { next(false, false); return; }
        quit();
        hush();
        from = 0;
        asked = false;
        over = true;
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
        if (Prefs.holds(store, "started")) store.edit().putStringSet("started", all).apply();
        if (screen != null) screen.began();
    }

    /** The sound is already off. The list and the place in the episode follow here. */
    @Override public void lost(Start lost, boolean noisy) {
        if (lost != start) return;
        if (noisy) command("pause");
        else silenced(start.heard() ? "Paused, because another app used the sound" : "The episode didn't start, because another app used the sound");
    }

    private void silenced(String words) {
        still();
        report();
        if (screen != null) screen.say(words);
    }

    /**
     * Ends the press, and the list it may have been for. What was heard waits where it is, and what was only getting
     * ready is let go. Up next stays as it is, for another Play all.
     */
    private void still() {
        if (start != null) { ahead.clear(); queued = false; }
        boolean heard = start == null || start.heard(); // Pausing what is paused already changes nothing.
        quit(Start.Result.PAUSED);
        if (audio == null) { request++; call.end(); }
        else if (heard) audio.pause();
        else { from = audio.elapsed(); hush(); }
    }

    void command(String operation) {
        if (!on()) return;
        switch (operation) {
            case "resume" -> {
                if (live()) break;
                if (screen == null || hidden()) return; // Without its controls nobody could see or stop what gets ready.
                // This one was heard to its end, so Play is for the one after it.
                if (over && !locked()) { next(true, true); return; }
                if (over) {
                    if (screen != null) screen.say("The next episode waits until Substack confirms your account");
                    break;
                }
                if (sleepAt > 0 && SystemClock.elapsedRealtime() >= sleepAt) awake();
                // Without a sound at hand everything is asked again, as the episode can have closed meanwhile.
                if (audio == null || !audio.ready()) { turn(row, from, press(Downloads.id(row), fresh()), true); return; }
                press(Downloads.id(row), turn);
                asked = true;
                back();
                if (!grab()) return;
            }
            case "pause" -> still();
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

    private void broke(String words) {
        if (begun) from = remembers() ? -1 : heard; // The last place that was written down.
        quit();
        hush();
        // Trying again is for this episode alone. What waits in Up next stays there for another Play all.
        ahead.clear();
        queued = false;
        broken = true;
        why = words;
        report();
        if (screen != null) screen.broke(unreadable);
    }

    /** Silences the episode that is in the player and forgets every answer still on its way. */
    private void hush() {
        request++;
        call.end();
        handler.removeCallbacks(beat);
        if (audio != null && !audio.close()) sound.keep(this, audio);
        audio = null;
        if (places != null) places.save();
        if (aside != null) aside.save();
    }

    /** Takes the player down and keeps the sleep timer, for when a page plays on. */
    void drop() {
        hush();
        ahead.clear();
        broken = unreadable = unmatched = contested = doubted = unsaid = away = owed = over = kept = false;
        boolean was = on();
        row = null;
        state = new JSONObject();
        backed = false;
        if (was && screen != null) screen.over();
        if (watch != null) watch.run();
    }

    /** Something else plays from here on, or Stop was pressed. */
    @Override public void stop() { end(); }
    @Override public void pause() { command("pause"); }

    /** The end of the list, or of the person's interest in it. */
    void end() {
        quit();
        awake();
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
        if (!on()) quit();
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
                .put("failed", broken).put("why", broken || away ? why : "").put("preparing", preparing()).put("loading", live() && (!ready || audio.waiting() || start.pending()))
                .put("paused", ready ? !audio.running() : !live()).put("seekable", ready && !locked())
                // It may go on from where the owner stopped before, so the place shows only to the owner.
                .put("veiled", locked()).put("elapsed", locked() ? 0 : heard)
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
    boolean wanted() { return live(); }
    /** Something sounds or loads, so the phone may not fall asleep. */
    boolean busy() { return live(); }
    /** Substack said in this Play, or when it was downloaded, that everyone may hear it. */
    boolean open() { return open; }
    boolean streams() { return on() && !stored; }

    /** Only the name of an episode that is open to everyone leaves the applet. */
    String title() {
        if (broken) return "This episode didn't load";
        return open ? row.optString("headline", "Episode") : away ? "An episode on Substack" : stored ? "Downloaded episode" : "Loading the next episode";
    }

    String show() { return broken ? why : open ? row.optString("pub") : ""; }

    private boolean offline() {
        var network = context.getSystemService(android.net.ConnectivityManager.class);
        return network != null && network.getActiveNetwork() == null;
    }
}
