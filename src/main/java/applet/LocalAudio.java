package applet;

import android.media.AudioAttributes;
import android.media.MediaPlayer;
import java.io.FileInputStream;
import java.io.IOException;

/**
 * The sound of one downloaded or free episode. It gets ready on its own but only starts when it is told to, and once
 * paused it stays so. Every start is silent. Only {@link Sound#raise} makes it heard, once everything about it was looked at.
 */
final class LocalAudio implements Sound.Output {
    /** An episode that goes on begins this much earlier, as its first moment is silent. */
    private static final int LEAD = 300;
    private final MediaPlayer media = new MediaPlayer();
    /** Where the sound comes from when it isn't a file. */
    private final Stream stream;
    private volatile boolean ready, running, ended, failed, waiting;
    /** The player was started and not stopped since. isPlaying() can still say no while a stream fills up. */
    private volatile boolean started;
    private float rate;
    private int from;
    /** Where the sound was told to go on, to notice when it really moves. A negative one means that a jump is under way. */
    private int base;

    /** Nothing is asked of the phone's player any more. Gone means that it was really given back. */
    private boolean closed, gone;

    /** The source is an open file of exactly this many bytes, or the stream. A stream that can't be used stays with the caller. */
    LocalAudio(FileInputStream file, long bytes, Stream stream, int from, double speed, Runnable changed) throws IOException {
        this.from = from;
        this.stream = stream;
        rate = (float) speed;
        media.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
        media.setOnPreparedListener(player -> {
            if (this.from > 0 && this.from * 1000L < player.getDuration()) jump(this.from * 1000L - LEAD);
            else { this.from = 0; ready = true; }
            changed.run();
        });
        // It only counts as ready at the place where it should go on.
        media.setOnSeekCompleteListener(player -> {
            if (failed) return;
            ready = true;
            base = player.getCurrentPosition();
            changed.run();
        });
        media.setOnCompletionListener(player -> { ended = ready && !failed; running = started = false; changed.run(); });
        media.setOnErrorListener((player, what, extra) -> { failed = true; ready = running = started = false; changed.run(); return true; });
        media.setOnInfoListener((player, what, extra) -> {
            if (what != MediaPlayer.MEDIA_INFO_BUFFERING_START && what != MediaPlayer.MEDIA_INFO_BUFFERING_END) return false;
            waiting = what == MediaPlayer.MEDIA_INFO_BUFFERING_START;
            changed.run();
            return true;
        });
        try {
            if (stream != null) media.setDataSource(stream);
            else try (FileInputStream in = file) {
                // The very file that was looked at, and not whatever has its name later.
                if (in.getChannel().size() != bytes) throw new IOException("another file");
                media.setDataSource(in.getFD(), 0, bytes);
            }
            media.prepareAsync();
        } catch (IOException | RuntimeException unreadable) {
            media.release();
            throw new IOException(unreadable);
        }
    }

    boolean ready() { return ready; }
    boolean running() { return running; }
    boolean ended() { return ended && !failed(); }
    /** The end that was reached is the end of the recording, and not only of what came of it. */
    boolean whole() {
        int length = duration();
        return ended() && length > 0 && length - elapsed() <= Math.max(5, length / 50);
    }
    boolean failed() { return failed || stream != null && stream.cut(); }
    /** What Substack's side said when it failed, or nothing. */
    String why() { return stream == null ? "" : stream.why(); }
    /** The recording that streams, or nothing for a file. */
    String streams() { return stream == null ? "" : stream.sound; }
    boolean waiting() { return waiting; }
    /** Whether it really plays, heard or not: the place in the recording moves. */
    boolean sounding() { return running && !waiting && base >= 0 && place() > base + 100; }
    int elapsed() { return ready ? place() / 1000 : from; }
    int duration() {
        int[] whole = {0};
        if (ready) tell(() -> whole[0] = media.getDuration());
        return Math.max(0, whole[0]) / 1000;
    }

    private int place() {
        int[] at = {from * 1000};
        tell(() -> at[0] = media.getCurrentPosition());
        return at[0];
    }

    /** Asks something of the phone's player. When it throws, its state is unknown, so it is let go at once and stays silent. */
    private synchronized void tell(Runnable what) {
        if (closed) return;
        try { what.run(); }
        catch (RuntimeException broken) {
            failed = true;
            close();
        }
    }

    /** Plays without a sound. */
    void start() {
        ended = false;
        running = started = true;
        tell(() -> {
            if (base >= 0) base = media.getCurrentPosition();
            media.setVolume(0, 0);
            // Setting a speed also starts it.
            media.setPlaybackParams(media.getPlaybackParams().setSpeed(rate));
            media.start();
        });
    }

    @Override public synchronized boolean open() {
        if (!running || closed) return false;
        tell(() -> media.setVolume(1, 1));
        return !failed;
    }

    /** Silent at once, from any thread. What else belongs to a pause follows. A player that refuses is given back. */
    @Override public synchronized boolean mute() {
        if (gone || !started) return true;
        if (closed) return close();
        try { media.setVolume(0, 0); return true; }
        catch (RuntimeException broken) {
            failed = true;
            return close();
        }
    }

    /** Silent from here on. Nothing but a new start and what follows it brings the sound back. */
    void pause() {
        running = false;
        if (!started) return;
        mute();
        tell(media::pause);
    }

    void speed(double value) {
        rate = (float) value;
        if (running) tell(() -> media.setPlaybackParams(media.getPlaybackParams().setSpeed(rate)));
    }

    void seek(int seconds) {
        if (ready) jump(Math.max(0, Math.min(seconds * 1000L, duration() * 1000L)));
        else from = Math.max(0, seconds);
    }

    private void jump(long to) {
        base = -1;
        tell(() -> media.seekTo(to, MediaPlayer.SEEK_CLOSEST));
    }

    /**
     * Silent first, and then given back whatever else goes wrong. False means that it may still be heard, so it has to be
     * asked again. One that never started can't be heard, however it goes.
     */
    synchronized boolean close() {
        ready = running = false;
        closed = true;
        if (gone) return true;
        try { media.setVolume(0, 0); }
        catch (RuntimeException already) { /* It never got ready, or it failed. */ }
        try { if (stream != null) stream.close(); } // A read that waits would hold up the release.
        catch (RuntimeException already) { /* The player still has to go. */ }
        try { media.release(); }
        catch (RuntimeException unknown) { return !started; }
        started = false;
        return gone = true;
    }
}
