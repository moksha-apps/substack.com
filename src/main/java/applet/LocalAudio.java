package applet;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import java.io.IOException;
import java.util.Map;
import java.util.function.IntConsumer;

/** The sound of one downloaded or free episode. It gets ready on its own but only starts when it is told to, and once paused it stays so. */
final class LocalAudio {
    private final MediaPlayer media = new MediaPlayer();
    private final AudioManager sound;
    private final AudioFocusRequest focus;
    private boolean ready, running, ended, failed, waiting;
    /** The player was started and not stopped since. isPlaying() can still say no while a stream fills up. */
    private boolean started;
    /** This player asked for the sound and has not given it back. */
    private boolean holding;
    private float rate;
    private int from;
    /** Where the sound was told to go on, to notice when it really moves. A negative one means that a jump is under way. */
    private int base;

    /** The source is a file, or the address where Substack really keeps the recording. That one may send it nowhere else. */
    LocalAudio(Context context, String source, int from, double speed, Runnable changed, IntConsumer focused) throws IOException {
        this.from = from;
        rate = (float) speed;
        sound = context.getSystemService(AudioManager.class);
        AudioAttributes speech = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
        // Words under a navigation prompt are lost, so the episode waits for it.
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(speech)
            .setWillPauseWhenDucked(true).setOnAudioFocusChangeListener(change -> { if (holding) focused.accept(change); }).build();
        media.setAudioAttributes(speech);
        media.setOnPreparedListener(player -> {
            if (this.from > 0 && this.from * 1000L < player.getDuration()) jump(this.from * 1000L);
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
            if (source.startsWith("https:")) media.setDataSource(context, Uri.parse(source), Map.of("android-allow-cross-domain-redirect", "0"));
            else media.setDataSource(source);
            media.prepareAsync();
        } catch (IOException | RuntimeException unreadable) {
            media.release();
            throw new IOException(unreadable);
        }
    }

    boolean ready() { return ready; }
    boolean running() { return running; }
    boolean ended() { return ended; }
    boolean failed() { return failed; }
    boolean waiting() { return waiting; }
    /** Whether something is really heard: the place in the recording moves. */
    boolean sounding() { return running && !waiting && base >= 0 && media.getCurrentPosition() > base + 100; }
    int elapsed() { return ready ? media.getCurrentPosition() / 1000 : from; }
    int duration() { return ready ? Math.max(0, media.getDuration()) / 1000 : 0; }

    /** False when another app keeps the sound. */
    boolean start() {
        holding = sound.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        if (!holding) return false;
        ended = false;
        running = started = true;
        if (base >= 0) base = media.getCurrentPosition();
        media.setVolume(1, 1);
        // Setting a speed also starts the sound.
        media.setPlaybackParams(media.getPlaybackParams().setSpeed(rate));
        media.start();
        return true;
    }

    /** Silent from here on. It gives the sound back too, so nothing but a new start brings it back. */
    void pause() {
        running = false;
        if (started) {
            media.setVolume(0, 0);
            media.pause();
        }
        release();
    }

    private void release() {
        holding = false;
        sound.abandonAudioFocusRequest(focus);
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
        release();
        media.release();
    }
}
