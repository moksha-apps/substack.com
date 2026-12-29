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

    final String owner, episode, turn;
    final int slot, press;
    private final long until;
    private boolean heard, over;

    Start(String owner, int slot, String episode, String turn, int press) {
        this(owner, slot, episode, turn, press, SystemClock.elapsedRealtime() + LIMIT);
    }

    private Start(String owner, int slot, String episode, String turn, int press, long until) {
        this.owner = owner;
        this.slot = slot;
        this.episode = episode;
        this.turn = turn;
        this.press = press;
        this.until = until;
    }

    /** Whether the press still counts. */
    boolean live() { return !over && (heard || left() > 0); }

    /** Pressed, still counting, and nothing was heard yet. */
    boolean pending() { return live() && !heard; }

    boolean heard() { return heard; }

    /** Time for the first sound, which a phone that slept has used up too. */
    long left() { return until - SystemClock.elapsedRealtime(); }

    /** The sound was heard. Late is too late, so this can't revive a start. */
    void sounded() { if (live()) heard = true; }

    void end() { over = true; }

    boolean fits(String owner, int slot, String episode, String turn) {
        return this.owner.equals(owner) && this.slot == slot && this.episode.equals(episode) && this.turn.equals(turn);
    }

    /** What follows an episode that was heard to its end under this same press, or nothing. */
    Start next(String episode, String turn) {
        if (!live() || !heard) return null;
        end();
        return new Start(owner, slot, episode, turn, press);
    }
}
