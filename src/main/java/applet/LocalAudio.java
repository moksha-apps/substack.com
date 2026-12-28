package applet;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import java.io.IOException;
import java.util.function.IntConsumer;

/** The sound of one downloaded or free episode. It gets ready on its own but only starts when it is told to. */
final class LocalAudio {
    private final MediaPlayer media = new MediaPlayer();
    private final AudioManager sound;
    private final AudioFocusRequest focus;
    private boolean ready, running, ended, failed, waiting;
    private float rate;
    private int from;

    LocalAudio(Context context, String source, int from, double speed, Runnable changed, IntConsumer focused) throws IOException {
        this.from = from;
        rate = (float) speed;
        sound = context.getSystemService(AudioManager.class);
        AudioAttributes speech = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
        // Words under a navigation prompt are lost, so the episode waits for it.
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(speech)
            .setWillPauseWhenDucked(true).setOnAudioFocusChangeListener(focused::accept).build();
        media.setAudioAttributes(speech);
        media.setOnPreparedListener(player -> {
            ready = true;
            if (this.from > 0 && this.from * 1000L < player.getDuration()) player.seekTo(this.from * 1000L, MediaPlayer.SEEK_CLOSEST);
            changed.run();
        });
        media.setOnCompletionListener(player -> { ended = ready && !failed; running = false; changed.run(); });
        media.setOnErrorListener((player, what, extra) -> { failed = true; ready = running = false; changed.run(); return true; });
        media.setOnInfoListener((player, what, extra) -> {
            if (what != MediaPlayer.MEDIA_INFO_BUFFERING_START && what != MediaPlayer.MEDIA_INFO_BUFFERING_END) return false;
            waiting = what == MediaPlayer.MEDIA_INFO_BUFFERING_START;
            changed.run();
            return true;
        });
        try {
            media.setDataSource(source);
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
    int elapsed() { return ready ? media.getCurrentPosition() / 1000 : from; }
    int duration() { return ready ? Math.max(0, media.getDuration()) / 1000 : 0; }

    /** False when another app keeps the sound. */
    boolean start() {
        if (sound.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false;
        ended = false;
        running = true;
        // Setting a speed also starts the sound.
        media.setPlaybackParams(media.getPlaybackParams().setSpeed(rate));
        media.start();
        return true;
    }

    void pause() {
        running = false;
        if (ready && media.isPlaying()) media.pause();
    }

    void speed(double value) {
        rate = (float) value;
        if (running) media.setPlaybackParams(media.getPlaybackParams().setSpeed(rate));
    }

    void seek(int seconds) {
        if (ready) media.seekTo(Math.max(0, Math.min(seconds * 1000L, media.getDuration())), MediaPlayer.SEEK_CLOSEST);
        else from = Math.max(0, seconds);
    }

    void close() {
        ready = running = false;
        sound.abandonAudioFocusRequest(focus);
        media.release();
    }
}
