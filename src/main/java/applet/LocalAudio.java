package applet;

import android.media.AudioAttributes;
import android.media.MediaPlayer;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;

/**
 * The sound of one downloaded or free episode. It gets ready on its own but only starts when it is told to, and once
 * paused it stays so. Every start is silent. Only {@link #lift} makes it heard, once everything about it was looked at.
 */
final class LocalAudio {
    /** An episode that goes on begins this much earlier, as its first moment is silent. */
    private static final int LEAD = 300;
    private final MediaPlayer media = new MediaPlayer();
    /** Where the sound comes from when it isn't a file. */
    private final Stream stream;
    private boolean ready, running, ended, failed, waiting;
    /** The player was started and not stopped since. isPlaying() can still say no while a stream fills up. */
    private boolean started;
    private float rate;
    private int from;
    /** Where the sound was told to go on, to notice when it really moves. A negative one means that a jump is under way. */
    private int base;

    /** The source is a file of exactly this many bytes, or the stream. A stream that can't be used stays with the caller. */
    LocalAudio(File file, long bytes, Stream stream, int from, double speed, Runnable changed) throws IOException {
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
            else try (FileInputStream in = new FileInputStream(file)) {
                // The very file that is open now, and not whatever has its name later.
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
    boolean failed() { return failed || stream != null && stream.cut(); }
    /** What Substack's side said when it failed, or nothing. */
    String why() { return stream == null ? "" : stream.why(); }
    /** The recording that streams, or nothing for a file. */
    String streams() { return stream == null ? "" : stream.sound; }
    boolean waiting() { return waiting; }
    /** Whether it really plays, heard or not: the place in the recording moves. */
    boolean sounding() { return running && !waiting && base >= 0 && media.getCurrentPosition() > base + 100; }
    int elapsed() { return ready ? media.getCurrentPosition() / 1000 : from; }
    int duration() { return ready ? Math.max(0, media.getDuration()) / 1000 : 0; }

    /** Plays without a sound. */
    void start() {
        ended = false;
        running = started = true;
        if (base >= 0) base = media.getCurrentPosition();
        media.setVolume(0, 0);
        // Setting a speed also starts it.
        media.setPlaybackParams(media.getPlaybackParams().setSpeed(rate));
        media.start();
    }

    /** From here on it is heard. */
    void lift() { if (running) media.setVolume(1, 1); }

    /** Silent from here on. Nothing but a new start and what follows it brings the sound back. */
    void pause() {
        running = false;
        if (!started) return;
        media.setVolume(0, 0);
        media.pause();
    }

    void speed(double value) {
        rate = (float) value;
        if (running) media.setPlaybackParams(media.getPlaybackParams().setSpeed(rate));
    }

    void seek(int seconds) {
        if (ready) jump(Math.max(0, Math.min(seconds * 1000L, media.getDuration())));
        else from = Math.max(0, seconds);
    }

    private void jump(long to) {
        base = -1;
        media.seekTo(to, MediaPlayer.SEEK_CLOSEST);
    }

    void close() {
        ready = running = started = false;
        if (stream != null) stream.close(); // A read that waits would hold up the release.
        media.release();
    }
}
