package applet;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.KeyEvent;
import applet.android.R;
import org.json.JSONObject;

/**
 * Shows the controls of the phone's {@link Tape} in the notification and on the lock screen. Nothing plays there once the
 * person has left the applet, so by then they belong to a paused episode, or to a sound that wouldn't stop. It decides
 * nothing itself: every tap goes to the tape, and the tape says when it is over.
 *
 * Pause and Stop always work from there. Nothing there starts a sound: a command from outside doesn't say who sent it,
 * or when, or for which episode. Play and the next episode need a press in the applet.
 */
public final class PlaybackService extends Service {
    private static final String CHANNEL = "playback";
    private static final int NOTICE = 1, IDLE = 10 * 60_000;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable watch = this::draw, idle = this::idle;
    private Tape tape;
    private Sound sound;
    private MediaSession session;
    private PowerManager.WakeLock awake;
    private WifiManager.WifiLock connected;
    private int start;
    private boolean closing = true;
    /** When it was paused, in time that also counts while the phone sleeps. Zero while something plays or a call holds it. */
    private long pausedAt;
    private final BroadcastReceiver woken = new BroadcastReceiver() {
        @Override public void onReceive(Context from, Intent intent) { idle(); }
    };
    private String drawn = "";
    /** The stay in the player that the media session's commands belong to. */
    private String bound = "";
    private int shownAt = -1;
    private long shownTime;

    /** Asks for the controls while the applet is on the screen. False when Android refuses. */
    static boolean start(Context context) {
        try { return context.startForegroundService(new Intent(context, PlaybackService.class)) != null; }
        catch (IllegalStateException | SecurityException refused) { return false; }
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @SuppressWarnings("deprecation")
    @Override public void onCreate() {
        super.onCreate();
        tape = Tape.of(this);
        sound = Sound.of(this);
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(CHANNEL, "Playing now", NotificationManager.IMPORTANCE_LOW));
        awake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "substack:episode");
        awake.setReferenceCounted(false);
        connected = ((WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE)).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "substack:episode");
        connected.setReferenceCounted(false);
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        start = id;
        if (intent != null && intent.getAction() != null) {
            // A button of an earlier episode does nothing to this one, except for silence, and wakes nothing that is over.
            String operation = intent.getAction();
            if (calm(operation)) silence(operation);
            else if (operation.equals("dismiss")) sound.calm();
            if (closing) stopSelf(id);
            else if (!calm(operation) && address(operation).equals(intent.getData())) act(operation);
            return START_NOT_STICKY;
        }
        if (session == null) {
            session = new MediaSession(this, "episodes");
            session.setSessionActivity(window());
        }
        // Android expects the notification after every start, also when the episode ended before this ran.
        boolean shown = foreground();
        if (!shown || over()) { if (!shown) tape.unbacked(); close(); return START_NOT_STICKY; }
        if (closing) registerReceiver(woken, new IntentFilter(Intent.ACTION_SCREEN_ON));
        closing = false;
        if (seen()) tape.backed = true; else tape.unbacked();
        tape.watch = watch;
        sound.watch(watch, true);
        session.setActive(true);
        drawn = bound = "";
        draw();
        return START_NOT_STICKY;
    }

    private boolean foreground() {
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTICE, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
            else startForeground(NOTICE, notification());
            return true;
        } catch (IllegalStateException | SecurityException refused) { return false; }
    }

    /** Nothing is open, and what was open is known to be silent. */
    private boolean over() { return !tape.on() && !sound.unsure(); }

    /** Whether a person can find Stop outside the applet. From Android 13 on, the permission doesn't matter for this. */
    private boolean seen() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL);
        return channel != null && channel.getImportance() != NotificationManager.IMPORTANCE_NONE
            && (Build.VERSION.SDK_INT >= 33 || manager.areNotificationsEnabled());
    }

    private static boolean calm(String operation) { return operation.equals("pause") || operation.equals("stop"); }

    /**
     * Pause and Stop go to whatever has the sound now, before anything here looks at the episode. That can be over
     * already while the phone's voice gets ready. An episode that waits for Play has no sound, so it is told here, and
     * one that had the sound isn't told twice.
     */
    private void silence(String operation) {
        Sound.Holder told = sound.silence(operation.equals("stop"));
        if (told == tape || closing || !tape.on()) return;
        if (operation.equals("stop")) tape.end(); else tape.command("pause");
    }

    private void act(String operation) {
        if (closing || !tape.on()) return;
        switch (operation) {
            case "dismiss" -> { if (!tape.wanted()) tape.end(); }
            case "rewind", "forward" -> tape.command(operation);
            default -> { /* Nothing starts from here. */ }
        }
    }

    /** The commands of a headset, the lock screen and other devices. They belong to one stay of one episode in the player. */
    private final class Taps extends MediaSession.Callback {
        private final String turn = tape.turn();
        private final long since = SystemClock.elapsedRealtime();

        /** A command that was on its way when another episode took over was meant for the one before. Pause and stop always count. */
        private void act(String operation) {
            if (calm(operation)) silence(operation);
            else if (turn.equals(tape.turn()) && SystemClock.elapsedRealtime() - since > 400) PlaybackService.this.act(operation);
        }

        /** One key for both on many headsets. Here it only pauses, also while the episode still gets ready. */
        @Override public boolean onMediaButtonEvent(Intent press) {
            @SuppressWarnings("deprecation") KeyEvent key = press.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
            if (key == null || key.getKeyCode() != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE && key.getKeyCode() != KeyEvent.KEYCODE_HEADSETHOOK)
                return super.onMediaButtonEvent(press);
            if (key.getAction() == KeyEvent.ACTION_DOWN && key.getRepeatCount() == 0) act("pause");
            return true;
        }

        @Override public void onPause() { act("pause"); }
        @Override public void onRewind() { act("rewind"); }
        @Override public void onFastForward() { act("forward"); }
        @Override public void onStop() { act("stop"); }
        @Override public void onSeekTo(long at) { if (!closing && turn.equals(tape.turn()) && SystemClock.elapsedRealtime() - since > 400) tape.seek(tape.key(), (int) (at / 1000)); }
        @Override public void onCustomAction(String action, Bundle extras) { act(action); }
    }

    // What the notification and the lock screen say

    private JSONObject state() { return tape.state(); }
    private boolean playing() { return !state().optBoolean("paused", true); }

    private void draw() {
        if (closing) return;
        if (over()) { close(); return; }
        stayAwake();
        if (!bound.equals(tape.turn())) {
            bound = tape.turn();
            session.setCallback(new Taps(), handler);
        }
        JSONObject state = state();
        int at = state.optInt("elapsed");
        double rate = state.optDouble("rate", 1);
        // While no account is proved, the place in the episode stays inside.
        boolean veiled = state.optBoolean("veiled"), moves = playing() && !state.optBoolean("loading") && !veiled;
        long now = SystemClock.elapsedRealtime();
        String next = tape.key() + tape.turn() + tape.title() + tape.show() + state.optBoolean("paused") + state.optBoolean("loading")
            + state.optBoolean("seekable") + sound.unsure() + veiled + state.optInt("duration") + rate;
        boolean changed = !next.equals(drawn);
        double expected = shownAt + (moves ? (now - shownTime) / 1000d * rate : 0);
        if (!changed && Math.abs(at - expected) < 2) return;
        drawn = next;
        shownAt = at;
        shownTime = now;
        session.setPlaybackState(playback(state, at, rate));
        if (!changed) return;
        MediaMetadata.Builder about = new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, tape.title())
            .putString(MediaMetadata.METADATA_KEY_ARTIST, tape.show());
        if (!veiled && state.optInt("duration") > 0) about.putLong(MediaMetadata.METADATA_KEY_DURATION, state.optInt("duration") * 1000L);
        session.setMetadata(about.build());
        refresh();
    }

    // Android 13 and later show the controls of a media session without the notification permission.
    // https://developer.android.com/develop/ui/compose/notifications/notification-permission#media-sessions
    @android.annotation.SuppressLint({"NotificationPermission", "MissingPermission"})
    private void refresh() { getSystemService(NotificationManager.class).notify(NOTICE, notification()); }

    private PlaybackState playback(JSONObject state, int at, double rate) {
        boolean loading = state.optBoolean("loading"), seekable = state.optBoolean("seekable");
        long can = PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_STOP;
        if (seekable) can |= PlaybackState.ACTION_SEEK_TO | PlaybackState.ACTION_REWIND | PlaybackState.ACTION_FAST_FORWARD;
        PlaybackState.Builder now = new PlaybackState.Builder().setActions(can)
            .setState(loading ? PlaybackState.STATE_BUFFERING : playing() ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                state.optBoolean("veiled") ? PlaybackState.PLAYBACK_POSITION_UNKNOWN : at * 1000L, playing() && !loading ? (float) rate : 0);
        // From Android 13 on, the buttons come from here and not from the notification.
        if (Build.VERSION.SDK_INT >= 33) {
            now.addCustomAction("stop", "Stop", R.drawable.play_stop);
            if (seekable) now.addCustomAction("rewind", "Back 15 seconds", R.drawable.play_back)
                .addCustomAction("forward", "Forward 15 seconds", R.drawable.play_forward);
        }
        return now.build();
    }

    private Notification notification() {
        boolean on = tape.on();
        // It names nothing while nobody knows whether the sound is off.
        if (sound.unsure()) return builder().setContentTitle("Substack").setContentText("The sound may still be on").build();
        Notification.Builder covered = builder().setContentTitle("Substack").setContentText("An episode is open");
        Notification.Builder shown = builder().setContentTitle(on ? tape.title() : "Substack").setContentText(on ? tape.show() : "")
            .setPublicVersion(covered.build());
        return shown.build();
    }

    private Notification.Builder builder() {
        Notification.Builder made = new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.play_episode)
            .setContentIntent(window()).setDeleteIntent(tap("dismiss", 9)).setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(Notification.VISIBILITY_PRIVATE).setShowWhen(false).setOnlyAlertOnce(true).setOngoing(tape.wanted() || sound.unsure());
        Notification.MediaStyle style = new Notification.MediaStyle().setMediaSession(session.getSessionToken());
        if (Build.VERSION.SDK_INT >= 31) made.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        if (sound.unsure()) {
            made.addAction(button(R.drawable.play_stop, "Stop again", "stop", 3));
            style.setShowActionsInCompactView(0);
        } else if (tape.on()) {
            boolean wanted = tape.wanted(), seekable = state().optBoolean("seekable");
            if (seekable) made.addAction(button(R.drawable.play_back, "Back 15 seconds", "rewind", 1));
            if (wanted) made.addAction(button(R.drawable.play_pause, "Pause", "pause", 2));
            if (seekable) made.addAction(button(R.drawable.play_forward, "Forward 15 seconds", "forward", 4));
            made.addAction(button(R.drawable.play_stop, "Stop", "stop", 3));
            // Pause and Stop come first where there is little room.
            int first = seekable ? 1 : 0, stop = first + (wanted ? 1 : 0) + (seekable ? 1 : 0);
            if (wanted) style.setShowActionsInCompactView(first, stop); else style.setShowActionsInCompactView(stop);
        }
        return made.setStyle(style);
    }

    private Notification.Action button(int icon, String name, String operation, int code) {
        return new Notification.Action.Builder(Icon.createWithResource(this, icon), name, tap(operation, code)).build();
    }

    private PendingIntent tap(String operation, int code) {
        return PendingIntent.getService(this, code, new Intent(this, PlaybackService.class).setAction(operation).setData(address(operation)),
            PendingIntent.FLAG_IMMUTABLE);
    }

    /** Android tells intents apart by their address and not by their extras, so each episode's buttons stay its own. */
    private Uri address(String operation) { return Uri.fromParts("episode", tape.key() + "-" + tape.turn(), operation); }

    /** The same intent as the applet's icon, so the open window comes back instead of a second one. */
    private PendingIntent window() {
        Intent open = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClass(this, MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        return PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE);
    }

    // Staying alive

    /** The phone stays awake only while there is something to hear or to load. */
    private void stayAwake() {
        boolean busy = tape.busy() || sound.unsure();
        if (busy) awake.acquire(60_000); else if (awake.isHeld()) awake.release();
        if (busy && tape.streams()) { if (!connected.isHeld()) connected.acquire(); }
        else if (connected.isHeld()) connected.release();
        if (tape.wanted()) { handler.removeCallbacks(idle); pausedAt = 0; return; }
        if (pausedAt == 0) pausedAt = SystemClock.elapsedRealtime();
        handler.removeCallbacks(idle);
        // A reload takes the window away for a moment, so a pause that is long over gets a few seconds more.
        handler.postDelayed(idle, Math.max(5000, pausedAt + IDLE - SystemClock.elapsedRealtime()));
    }

    /**
     * Paused for ten minutes with no window. The place is kept, so the controls can go. A timer stands still while the
     * phone sleeps, so this also runs when the screen comes on. With a window open it waits until that leaves.
     */
    private void idle() {
        if (closing || tape.wanted() || pausedAt == 0 || SystemClock.elapsedRealtime() - pausedAt < IDLE) return;
        if (tape.screen == null) tape.end();
    }

    private void close() {
        if (!closing) unregisterReceiver(woken);
        closing = true;
        pausedAt = 0;
        handler.removeCallbacks(idle);
        if (tape.watch == watch) tape.watch = null;
        sound.watch(watch, false);
        if (awake.isHeld()) awake.release();
        if (connected.isHeld()) connected.release();
        if (session != null) {
            // Taps still on their way belong to what is over, perhaps to another account.
            session.setCallback(null);
            session.setActive(false);
            session.release();
            session = null;
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf(start);
    }

    /** Swiped away from the recent apps, and the episode with it. */
    @Override public void onTaskRemoved(Intent root) { if (!closing) tape.end(); }

    @Override public void onDestroy() {
        if (!closing) {
            // Android took the service away, and nothing may play without its controls.
            close();
            tape.unbacked();
        }
        super.onDestroy();
    }
}
