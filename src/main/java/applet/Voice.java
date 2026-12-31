package applet;

import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.view.View;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Reads the visible words of an article with the phone's own voice. Nothing leaves the phone's speech service. One press
 * has one time limit for everything up to the first word: the voice getting ready, and the question about an online one.
 */
final class Voice implements Sound.Holder, Sound.Output {
    private final Reader reader;
    private final List<String> parts = new ArrayList<>();
    final LinearLayout bar;
    private final TextView detail;
    private final ProgressBar line;
    /** How many words come before each part, and all of them at the end. The line and the time left follow from it. */
    private final int[] before;
    private final ImageButton toggle;
    private final View back;
    private TextToSpeech speech;
    private int at;
    private boolean speaking;
    private volatile boolean closed;
    private final Sound sound;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable late = this::late;
    /** The press it reads for. A pause, another app's sound or the time ends it, and only Play makes a new one. */
    private volatile Start start;
    private int presses;
    /** Goes up with everything the engine is told to say, so what it reports about earlier words is known as that. */
    private volatile int said;
    /** The engine was given words and has not confirmed since that it is silent. It is kept until it does. */
    private volatile boolean spoke;
    /** The engine was given back, which only happens once it is silent. */
    private boolean gone;
    private Panel question;
    /** This reading may speak: the voice stays on the phone, or the person agreed to an online one. */
    private boolean allowed;

    Voice(Reader reader) {
        this.reader = reader;
        sound = Sound.of(reader.app);
        Kit kit = reader.kit;
        JSONArray rows = reader.rows();
        for (int i = 0; rows != null && i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row.optString("kind").equals("actions")) break;
            if (!row.optString("kind").matches("title|deck|heading|p|item|blockquote")) continue;
            // A speech engine takes a limited length at once.
            String text = row.optString("text");
            for (int from = 0; from < text.length(); from += 3000) parts.add(text.substring(from, Math.min(text.length(), from + 3000)));
        }
        before = new int[parts.size() + 1];
        for (int i = 0; i < parts.size(); i++) before[i + 1] = before[i] + parts.get(i).trim().split("\\s+").length;
        bar = kit.column();
        bar.setBackgroundColor(kit.p.night);
        LinearLayout top = kit.row();
        top.setPadding(kit.dp(16), kit.dp(7), kit.dp(4), kit.dp(4));
        bar.addView(top);
        LinearLayout words = kit.column();
        words.addView(Kit.clamp(kit.text(reader.headline(), 14, 700, kit.p.onNight), 1));
        detail = kit.text("Starting the phone's voice…", 12.5f, 400, kit.p.nightMuted);
        words.addView(detail);
        top.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        back = kit.icon("before", "Back one paragraph", kit.p.onNight, () -> { at = Math.max(0, at - 1); if (speaking) speak(); else face(); });
        back.setVisibility(View.INVISIBLE);
        top.addView(back);
        toggle = Press.on(kit.icon("pause", "Pause", kit.p.onNight, () -> { }), () -> speaking, () -> String.valueOf(presses), pause -> {
            if (pause) { sound.calm(); halt(); } else if (press()) speak();
        });
        toggle.setVisibility(View.INVISIBLE);
        top.addView(toggle);
        top.addView(Grasp.silences(kit.icon("x", "Stop reading", kit.p.nightMuted, () -> { sound.calm(); reader.stopVoice(); })));
        line = new ProgressBar(reader.app, null, android.R.attr.progressBarStyleHorizontal);
        line.setMax(before[parts.size()]);
        line.setProgressTintList(android.content.res.ColorStateList.valueOf(kit.p.peach));
        line.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Palette.fade(kit.p.onNight, .18f)));
        line.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO); // The time left above says the same in words.
        LinearLayout.LayoutParams under = new LinearLayout.LayoutParams(-1, kit.dp(3));
        under.setMargins(kit.dp(16), 0, kit.dp(16), kit.dp(10));
        bar.addView(line, under);
        reader.screen.addView(bar, reader.screen.indexOfChild(reader.dock), new LinearLayout.LayoutParams(-1, -2));
        Motion.fadeIn(bar);
    }

    /** Everything from the press on counts against the same time, and Stop works from the first moment. */
    void begin() {
        if (!press()) { reader.stopVoice(); return; }
        // It can outlast this window, if it doesn't stop when it is told to.
        speech = new TextToSpeech(reader.app.getApplicationContext(), status -> handler.post(() -> {
            if (closed || !start.live()) return;
            if (status != TextToSpeech.SUCCESS || speech.setLanguage(Locale.getDefault()) < 0) {
                reader.stopVoice();
                reader.notice("This phone has no voice ready. Add one in Android's text-to-speech settings.");
                return;
            }
            if (stays()) allow(); else ask();
        }));
        speech.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            /** The first word was really spoken. When nobody waits for it any more, the engine is told to stop again. */
            @Override public void onStart(String id) {
                if (!current(id)) return;
                if (start.sounded()) handler.post(() -> { if (!closed) face(); });
                else if (stray(id)) sound.keep(Voice.this, Voice.this);
            }
            @Override public void onStop(String id, boolean interrupted) { broke(id); }
            @Override public void onError(String id) { broke(id); }
            private void broke(String id) {
                quiet(id);
                reader.app.runOnUiThread(() -> {
                    if (closed || !speaking || !start.live() || !current(id)) return;
                    halt();
                    reader.notice("The phone's voice stopped");
                });
            }
            @Override public void onDone(String id) {
                quiet(id);
                reader.app.runOnUiThread(() -> {
                    if (closed || !speaking || !current(id)) return;
                    if (++at < parts.size()) speak(); else reader.stopVoice();
                });
            }
        });
    }

    /** The words may be private, so they go to a voice that is known to work on the phone itself. */
    private boolean stays() {
        try {
            var voice = speech.getVoice();
            if (local(voice)) return true;
            Locale spoken = voice == null ? Locale.getDefault() : voice.getLocale();
            var all = speech.getVoices();
            if (all == null) return false;
            for (boolean exact : new boolean[]{true, false}) for (var other : all)
                if (local(other) && (exact ? other.getLocale().equals(spoken) : other.getLocale().getLanguage().equals(spoken.getLanguage()))
                    && speech.setVoice(other) == TextToSpeech.SUCCESS && local(speech.getVoice())) return true;
        } catch (RuntimeException engine) { /* Some engines fail here. An unknown voice counts as an online one. */ }
        return false;
    }

    private static boolean local(android.speech.tts.Voice voice) {
        return voice != null && !voice.isNetworkConnectionRequired()
            && (voice.getFeatures() == null || !voice.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED));
    }

    private void ask() {
        detail.setText("Waiting for your answer");
        question = reader.readerDialog().setTitle("Use an online voice?")
            .setMessage("This phone has no voice that is known to work offline. The words of this post would go to the company that makes the voice. You can add an offline voice in Android's text-to-speech settings.")
            .setNegativeButton("Cancel", (d, i) -> { if (!closed) reader.stopVoice(); })
            .setPositiveButton("Read online", (d, i) -> { if (!closed && start.live()) allow(); })
            .setOnCancelListener(() -> { if (!closed) reader.stopVoice(); }).show();
    }

    private void allow() {
        allowed = true;
        back.setVisibility(View.VISIBLE);
        toggle.setVisibility(View.VISIBLE);
        speak();
    }

    /** One Listen or Play. It takes the phone's sound at once and has the usual time for the first word. */
    private boolean press() {
        String owner = reader.app.owner();
        start = new Start(owner == null ? "" : owner, reader.app.slot, "", "voice", ++presses);
        String taken = sound.take(start, this);
        if (!taken.isEmpty()) { reader.notice(taken); return false; }
        handler.removeCallbacks(late);
        handler.postDelayed(late, start.left());
        return true;
    }

    private void speak() {
        if (!allowed || closed) return;
        if (at >= parts.size()) { reader.stopVoice(); return; }
        speaking = sound.raise(start, this, () -> !closed && allowed);
        if (!speaking && start.live()) { halt(); reader.notice("The phone's voice stopped"); return; }
        face();
    }

    /** The words go to the engine, which starts at once. */
    @Override public boolean open() {
        String id;
        synchronized (this) { id = String.valueOf(++said); spoke = true; }
        return speech.speak(parts.get(at), TextToSpeech.QUEUE_FLUSH, null, id) == TextToSpeech.SUCCESS;
    }

    @Override public boolean mute() {
        if (!spoke) return true;
        if (speech.stop() != TextToSpeech.SUCCESS) return false;
        spoke = false;
        if (closed) handler.post(this::finish);
        return true;
    }

    /** These are the last words the engine was given. What comes before them was replaced. */
    private boolean current(String id) { return id.equals(String.valueOf(said)); }

    /** The engine is through with its last words, however that went. That also settles a stop it never answered. */
    private void quiet(String id) {
        synchronized (this) {
            if (!current(id) || !spoke) return;
            spoke = false;
        }
        sound.look();
        if (closed) handler.post(this::finish);
    }

    /** It speaks although its press is over. */
    private synchronized boolean stray(String id) { return current(id) && !gone && (spoke = true); }

    /** A closed reading gives the engine back once that is silent. Without the engine nobody could stop it any more. */
    private synchronized void finish() {
        if (!closed || spoke || gone || speech == null) return;
        gone = true;
        speech.shutdown();
    }

    /** The time is up. What wasn't answered or didn't begin by now needs a new press. */
    private void late() {
        if (closed || start.heard()) return;
        if (start.left() > 0) { handler.postDelayed(late, start.left()); return; }
        give("The phone's voice took too long. Press Listen again.");
    }

    private void give(String words) {
        reader.stopVoice();
        reader.notice(words);
    }

    @Override public void lost(Start lost, boolean noisy) {
        if (closed || lost != start) return;
        if (lost.heard()) halt(); else give(noisy ? "The reading didn't start, because the headphones came out" : "The reading didn't start, because another app used the sound");
    }

    @Override public void stop() { if (!closed) reader.stopVoice(); }

    /** The person leaves the applet or pauses outside it. What wasn't heard yet doesn't start, and what is heard waits for Play. */
    @Override public void pause() {
        if (closed) return;
        if (start.pending()) reader.stopVoice(); else if (speaking) halt();
    }

    private void halt() {
        speaking = false;
        handler.removeCallbacks(late);
        sound.leave(this, Start.Result.PAUSED);
        face();
    }

    private void face() {
        Kit kit = reader.kit;
        toggle.setImageDrawable(new Glyph(speaking ? "pause" : "play", kit.p.onNight, kit.dp(21)));
        toggle.setContentDescription(speaking ? "Pause" : "Play");
        // It moves on with each paragraph, because the voice doesn't say where in one it is.
        line.setProgress(before[at], Motion.on(reader.app));
        String left = Cards.minutes(Math.max(1, (before[parts.size()] - before[at]) / 160)) + " left";
        detail.setText(speaking ? "Phone voice · " + left : "Paused · " + left);
        reader.app.playback.tell();
    }

    void close() {
        closed = true;
        speaking = false;
        handler.removeCallbacks(late);
        sound.leave(this, Start.Result.CANCELLED);
        if (question != null) question.dismiss();
        finish(); // If it hasn't confirmed its silence, the sound stays owned, and Stop with it.
        reader.screen.removeView(bar);
    }
}
