package applet;

import android.os.SystemClock;

/**
 * One Play. It is made only where the person pressed something, and nothing sounds without it. It belongs to one owner
 * in one account slot, one episode and one stay in the player, and it runs out when no sound came in time. Once it has
 * ended nothing brings it back: not a late answer, not a new proof of the account and not the sound of another app
 * coming to its end.
 */
final class Start {
    /** From the press to the first sound that was really heard, whatever happens in between. */
    static final long LIMIT = 40_000;

    /** How it ended. Only an episode that was heard to its end lets the next one of its list begin. */
    enum Result { PAUSED, COMPLETED, CANCELLED }

    final String owner, episode, turn;
    final int slot, press;
    /** The person pressed for this very episode. Otherwise it only follows another one, and may not ask for the phone's sound. */
    final boolean pressed;
    private final long until;
    private volatile boolean heard;
    /** Another app or a pulled plug can end it on a thread of its own, however busy the window is. The first one counts. */
    private volatile Result over;
    private boolean followed;

    Start(String owner, int slot, String episode, String turn, int press) {
        this(owner, slot, episode, turn, press, SystemClock.elapsedRealtime() + LIMIT, true);
    }

    private Start(String owner, int slot, String episode, String turn, int press, long until, boolean pressed) {
        this.owner = owner;
        this.slot = slot;
        this.episode = episode;
        this.turn = turn;
        this.press = press;
        this.until = until;
        this.pressed = pressed;
    }

    /** Whether the press still counts. */
    boolean live() { return over == null && (heard || left() > 0); }

    /** Pressed, still counting, and nothing was heard yet. */
    boolean pending() { return live() && !heard; }

    boolean heard() { return heard; }

    /** Time for the first sound, which a phone that slept has used up too. */
    long left() { return until - SystemClock.elapsedRealtime(); }

    /** The very last look at the time, right before the sound. Late is too late, so this can't revive a start. */
    synchronized boolean sounded() {
        if (live()) heard = true;
        return heard && over == null;
    }

    synchronized void end(Result how) { if (over == null) over = how; }

    /** Heard to its natural end, with nothing in between. */
    synchronized boolean complete() {
        if (!live() || !heard) return false;
        over = Result.COMPLETED;
        return true;
    }

    boolean fits(String owner, int slot, String episode, String turn) {
        return this.owner.equals(owner) && this.slot == slot && this.episode.equals(episode) && this.turn.equals(turn);
    }

    /**
     * What follows an episode that was heard to its end under this same press, or nothing. This is the one start that
     * nobody pressed for. Play all asked for a list, so the next episode of that very list may begin by itself. It gets
     * its own forty seconds for that. A pause, a lost sound, the headphones, the sleep timer or leaving ends this start,
     * and with it the list: see {@link Tape}, where every one of them comes together.
     */
    Start next(String episode, String turn) {
        if (over != Result.COMPLETED || followed) return null;
        followed = true;
        return new Start(owner, slot, episode, turn, press, SystemClock.elapsedRealtime() + LIMIT, false);
    }
}
