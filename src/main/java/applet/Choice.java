package applet;

import android.os.SystemClock;

/**
 * What the person chose while their account was still being checked: Chat or Activity, or a line of a menu. There is one
 * at a time. It is for the account that was open when they chose, and it waits 15 seconds, also while the phone sleeps.
 *
 * @param target Chat or Activity, or null for a menu line
 * @param next what happens once the account has answered
 * @param over told when it can't happen any more. True means the person did something else instead.
 */
record Choice(String owner, String target, Runnable next, java.util.function.Consumer<Boolean> over, long until) {
    static final long LIMIT = 15000;

    Choice(String owner, String target, Runnable next, java.util.function.Consumer<Boolean> over) {
        this(owner, target, next, over, SystemClock.elapsedRealtime() + LIMIT);
    }

    /** Whether it may still happen for the account that has answered. */
    boolean live(String who) { return owner.equals(who) && SystemClock.elapsedRealtime() < until; }
}
