package applet;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import java.io.IOException;
import org.json.JSONException;
import org.json.JSONObject;

/** Plays one downloaded or free episode and reports it in the same words as the player on a page. */
final class LocalAudio {
    private final MediaPlayer media = new MediaPlayer();
    private final AudioManager sound;
    private final AudioFocusRequest focus;
    final JSONObject row;
    final String key;
    private boolean ready, ended, failed, waiting;
    private float rate = 1;

    LocalAudio(Context context, JSONObject row, String source, int from, float speed, Runnable changed) throws IOException {
        this.row = row;
        key = "local-" + Downloads.id(row);
        rate = speed;
        sound = context.getSystemService(AudioManager.class);
        AudioAttributes speech = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(speech)
            .setOnAudioFocusChangeListener(change -> { if (change < 0) { pause(); changed.run(); } }).build();
        media.setAudioAttributes(speech);
        media.setOnPreparedListener(player -> {
            ready = true;
            if (from > 0 && from * 1000L < player.getDuration()) player.seekTo(from * 1000L, MediaPlayer.SEEK_CLOSEST);
            play();
            changed.run();
        });
        media.setOnCompletionListener(player -> { ended = ready && !failed; changed.run(); });
        media.setOnErrorListener((player, what, extra) -> { failed = true; ready = false; changed.run(); return true; });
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

    boolean failed() { return failed; }
    boolean ended() { return ended; }

    private void play() {
        if (sound.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return;
        ended = false;
        // Setting a speed also starts the sound.
        media.setPlaybackParams(media.getPlaybackParams().setSpeed(rate));
        media.start();
    }

    private void pause() { if (ready && media.isPlaying()) media.pause(); }

    void command(String operation, double speed, int seconds) {
        if (!ready) return;
        switch (operation) {
            case "resume" -> play();
            case "pause" -> pause();
            case "forward" -> seek(media.getCurrentPosition() / 1000 + 15);
            case "rewind" -> seek(media.getCurrentPosition() / 1000 - 15);
            case "seek" -> seek(seconds);
            case "speed" -> {
                rate = (float) speed;
                if (media.isPlaying()) media.setPlaybackParams(media.getPlaybackParams().setSpeed(rate));
            }
            default -> { }
        }
    }

    private void seek(int seconds) {
        media.seekTo(Math.max(0, Math.min(seconds * 1000L, media.getDuration())), MediaPlayer.SEEK_CLOSEST);
    }

    JSONObject state() {
        JSONObject state = new JSONObject();
        try {
            state.put("key", ended ? "" : key).put("endedKey", ended ? key : "").put("rate", Math.round(rate * 100) / 100d)
                .put("loading", !failed && (!ready || waiting)).put("paused", !ready || !media.isPlaying()).put("seekable", ready)
                .put("elapsed", ready ? media.getCurrentPosition() / 1000 : 0).put("duration", ready ? media.getDuration() / 1000 : 0);
        } catch (JSONException impossible) { throw new AssertionError(impossible); }
        return state;
    }

    void close() {
        ready = false;
        sound.abandonAudioFocusRequest(focus);
        media.release();
    }
}
