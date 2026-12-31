package applet;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/**
 * The one owner of everything this app lets the phone sound: episodes and the reading voice. It holds the press, the
 * phone's sound and whatever is open right now. There is one place where a sound becomes audible, {@link #raise}, and
 * one where it goes silent, and both wait for the same lock. Whoever wants silence ends the press before asking for the
 * lock, so a sound that is being raised at that moment is taken back by the very call that raised it.
 *
 * <p>Silence counts only once the player confirms it. Until then the sound stays owned, nothing else may start and Stop
 * stays on the screen. That the phone seems quiet proves nothing, because a player can still have something to say.
 */
final class Sound {
    /** A player. It is silent until {@link #open} and may be silenced from any thread. */
    interface Output {
        /** Audible from here on, or false when that didn't work. */
        boolean open();
        /** True only when it is certain that nothing comes out of it any more. It can be asked again until then. */
        boolean mute();
    }

    /** Who pressed Play last. Both are told on the main thread. */
    interface Holder {
        /** This press lost the phone's sound and is already silent. */
        void lost(Start start, boolean unplugged);
        /** The person pressed Stop, or something else plays from here on. */
        void stop();
        /** The person asked for a pause outside the applet. What wasn't heard yet ends with it. */
        void pause();
    }

    /** Preparing makes no sound. Closing lasts until silence is confirmed, and stuck means that it wasn't. */
    enum State { IDLE, PREPARING, OPEN, CLOSING, STUCK }

    static final String WAITS = "The next episode waits for Play, because the sound was interrupted";
    static final String UNSURE = "The last sound may still be on. Press Stop first.";
    /** So often silence is asked for again. */
    private static final int AGAIN = 2_000;

    private static Sound sound;

    static Sound of(Context context) {
        if (sound == null) sound = new Sound(context.getApplicationContext());
        return sound;
    }

    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    /** Losing the sound is heard here, so a window that is busy can't hold up the silence. */
    private final Handler alarm;
    private final AudioManager manager;
    private final AudioFocusRequest focus;
    private final Set<Runnable> watchers = new LinkedHashSet<>();
    private final Runnable again = this::again, tell = this::tellAll;
    private final BroadcastReceiver unplugged = new BroadcastReceiver() {
        @Override public void onReceive(Context from, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) lose(true);
        }
    };
    private volatile State state = State.IDLE;
    private volatile Start start;
    /** The press has the phone's sound to itself, also while its episode gets ready. */
    private volatile boolean holding;
    /**
     * Held only for the moment in which the sound changes hands or is lost, so one of the two always sees the other.
     * Nothing else is locked under it, and nobody who holds it asks a player for anything.
     */
    private final Object grip = new Object();
    /** A press that may sound until this moment and no longer. Every moment that is set is an object of its own. */
    private record Limit(Start start, long until, Runnable ended) {}
    private volatile Limit limit;
    private Output output;
    /** Players that were let go and haven't confirmed that they are silent. */
    private final Set<Output> loose = new LinkedHashSet<>();
    private Holder holder;
    /** The phone was asked for its sound and still has that request. */
    private boolean requested, listening;

    private Sound(Context context) {
        this.context = context;
        manager = context.getSystemService(AudioManager.class);
        android.os.HandlerThread thread = new android.os.HandlerThread("episode-focus");
        thread.start();
        alarm = new Handler(thread.getLooper());
        // Words under a navigation prompt are lost, so the episode waits for it.
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setWillPauseWhenDucked(true).setOnAudioFocusChangeListener(this::focused, alarm).build();
    }

    State state() { return state; }
    /** Something sounds, gets ready to, or may still be heard. */
    boolean busy() { return state != State.IDLE; }
    /** Silence was asked for and isn't confirmed. */
    boolean unsure() { return state == State.STUCK || state == State.CLOSING; }
    boolean holds(Start one) { return one != null && one == start && holding && !unsure(); }

    /** Tells of every change, on the main thread. */
    void watch(Runnable who, boolean on) { if (on) watchers.add(who); else watchers.remove(who); }

    private void tell() { handler.removeCallbacks(tell); handler.post(tell); }
    private void tellAll() { for (Runnable one : new java.util.ArrayList<>(watchers)) one.run(); }

    /**
     * Gives the phone's sound to this press, before anything of it is ready, so a call that comes before the first word
     * ends the press as well. Says why not, or nothing. An episode that follows another gets what that one had, and only
     * if it was never lost in between. The phone is asked for its sound only when the person pressed.
     */
    String take(Start next, Holder who) {
        if (!shut()) { retry(); return UNSURE; }
        if (holder != null && holder != who) holder.stop();
        if (unsure()) return UNSURE;
        boolean kept;
        synchronized (this) {
            synchronized (grip) {
                kept = holding && requested && holder == who;
                if (kept || next.pressed) {
                    start = next;
                    holding = true; // A loss that comes right after the answer must find it.
                }
            }
            if (kept || next.pressed) {
                holder = who;
                state = State.PREPARING;
            }
        }
        if (!kept && !next.pressed) {
            leave(who, Start.Result.CANCELLED);
            return WAITS;
        }
        listen(true);
        if (!kept) {
            requested = true;
            if (manager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                leave(who, Start.Result.CANCELLED);
                return "Another app is using the sound";
            }
        }
        tell();
        return "";
    }

    /**
     * The only place where anything becomes audible. The last look, the sound and what may have ended the press meanwhile
     * are one step for everyone who wants silence.
     */
    synchronized boolean raise(Start one, Output what, BooleanSupplier last) {
        if (!holds(one) || !one.live() || !last.getAsBoolean()) return false;
        if (output != null && output != what && !shut()) return false;
        output = what;
        state = State.OPEN;
        boolean open = what.open();
        tell();
        if (open && holding && one.live()) return true;
        shut();
        return false;
    }

    /** Silent, or stuck until it is. What is open keeps its owner until the player confirms. */
    private synchronized boolean shut() {
        if (output == null && loose.isEmpty()) {
            if (state != State.IDLE) state = State.PREPARING;
            return true;
        }
        state = State.CLOSING;
        if (output != null && silent(output)) output = null;
        loose.removeIf(Sound::silent);
        boolean quiet = output == null && loose.isEmpty();
        state = quiet ? State.PREPARING : State.STUCK;
        tell();
        return quiet;
    }

    private static boolean silent(Output what) {
        try { return what.mute(); }
        catch (RuntimeException unknown) { return false; } // Then nobody knows, and that isn't silence.
    }

    /**
     * A player that was let go didn't confirm that, or was heard afterwards. It is owned here until it does, and
     * whatever else is on goes silent, so that the one Stop on the screen is for everything.
     */
    void keep(Holder who, Output left) {
        synchronized (this) {
            if (silent(left)) return;
            if (left != output) loose.add(left);
        }
        Start last = cut(Start.Result.CANCELLED);
        handler.post(() -> {
            if (last != null && last == start && holder != null && holder != who) holder.stop();
            if (state == State.STUCK) retry(); else if (!holding) release();
        });
    }

    /** A player has more to say about its silence than it did when it was asked. */
    void look() { handler.post(this::again); }

    /** Ends the press and the sound on the spot, on whatever thread notices. The rest follows on the main one. */
    private Start cut(Start.Result how) {
        Start last;
        synchronized (grip) {
            last = start;
            holding = false;
            if (last != null) last.end(how);
        }
        shut();
        return last;
    }

    /**
     * Ends this press at that moment, also while the window is too busy to notice. Whoever set it is told on the main
     * thread afterwards. It is only ever about this one press, so a newer one plays on.
     */
    void limit(Start one, long until, Runnable ended) {
        Limit next = new Limit(one, until, ended);
        synchronized (grip) { limit = next; }
        alarm.postDelayed(() -> expire(next), Math.max(0, until - SystemClock.elapsedRealtime()));
    }

    /** What the limit was for has been answered. */
    void unlimit() { synchronized (grip) { limit = null; } }

    private void expire(Limit mine) {
        if (limit != mine) return;
        long left = mine.until - SystemClock.elapsedRealtime();
        if (left > 0) { alarm.postDelayed(() -> expire(mine), left); return; }
        synchronized (grip) {
            if (limit != mine) return;
            limit = null;
            if (start != mine.start || !holding) return; // What took its place had to silence it first.
            holding = false;
            start.end(Start.Result.PAUSED);
        }
        synchronized (this) { if (start == mine.start) shut(); }
        handler.post(mine.ended);
    }

    /** This one is done with the sound. It is given back once it is silent, and not before. */
    void leave(Holder who, Start.Result how) {
        if (who != holder || state == State.IDLE) return;
        cut(how);
        if (state == State.STUCK) retry(); else release();
    }

    /**
     * Goes up with every Stop and Pause of the person, wherever it was, and whenever the phone's sound is lost. A press
     * from before it no longer starts anything. A loss counts on the thread that hears of it.
     */
    private final AtomicInteger calms = new AtomicInteger();
    int calms() { return calms.get(); }

    /** The person asked for silence. Something else that takes the place of what plays doesn't count as that. */
    void calm() { calms.incrementAndGet(); }

    /** Stop, wherever it was pressed. It asks again when silence wasn't confirmed the last time. */
    void stop() {
        calm();
        Holder who = holder;
        if (who != null) who.stop();
        if (state == State.STUCK) again();
        else if (busy()) leave(holder, Start.Result.CANCELLED);
    }

    /**
     * Pause or Stop from the notification, a headset or another device. The controls were drawn for one episode, but
     * the command is for whatever has the sound now, also when that is only getting ready. Returns who was told.
     */
    Holder silence(boolean stop) {
        Holder who = holder;
        if (stop) { stop(); return who; }
        calm();
        if (who != null) who.pause();
        return who;
    }

    private void retry() {
        tell();
        handler.removeCallbacks(again);
        handler.postDelayed(again, AGAIN);
    }

    /** Only the player's own word ends this. Until it comes, the line on the screen says so and offers Stop again. */
    private void again() {
        handler.removeCallbacks(again);
        if (state != State.STUCK) return;
        if (!shut()) { retry(); return; }
        release();
    }

    private void release() {
        synchronized (this) {
            output = null;
            holder = null;
            synchronized (grip) {
                start = null;
                holding = false;
            }
            state = State.IDLE;
        }
        handler.removeCallbacks(again);
        if (requested) manager.abandonAudioFocusRequest(focus);
        requested = false;
        listen(false);
        tell();
    }

    /** Any loss is final. The sound coming back says nothing about the person, so only Play goes on. */
    private void focused(int change) { if (change != AudioManager.AUDIOFOCUS_GAIN) lose(false); }

    private void lose(boolean noisy) {
        calm(); // A Listen that still waits for its article has nothing else that could be ended.
        if (!holding) return;
        Start lost = cut(Start.Result.PAUSED);
        handler.post(() -> { if (lost != null && lost == start && holder != null) holder.lost(lost, noisy); });
    }

    private void listen(boolean on) {
        if (listening == on) return;
        listening = on;
        if (!on) context.unregisterReceiver(unplugged);
        else {
            IntentFilter noisy = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
            if (android.os.Build.VERSION.SDK_INT >= 33) context.registerReceiver(unplugged, noisy, null, alarm, Context.RECEIVER_NOT_EXPORTED);
            else context.registerReceiver(unplugged, noisy, null, alarm);
        }
    }
}
