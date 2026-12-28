package applet;

import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/** Reads the visible words of an article with the phone's own voice. Nothing leaves the phone's speech service. */
final class Voice {
    private final Reader reader;
    private final List<String> parts = new ArrayList<>();
    private final LinearLayout bar;
    private final TextView detail;
    private final ImageButton toggle;
    private final View back;
    private TextToSpeech speech;
    private int at;
    private boolean speaking, closed;
    /** This reading may speak: the voice stays on the phone, or the person agreed to an online one. */
    private boolean allowed;

    Voice(Reader reader) {
        this.reader = reader;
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
        bar = kit.row();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(kit.p.night);
        bar.setPadding(kit.dp(16), kit.dp(7), kit.dp(4), kit.dp(7));
        LinearLayout words = kit.column();
        words.addView(Kit.clamp(kit.text(reader.headline(), 14, 700, kit.p.onNight), 1));
        detail = kit.text("Starting the phone's voice…", 12.5f, 400, kit.p.nightMuted);
        words.addView(detail);
        bar.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        back = kit.icon("back15", "Back one paragraph", kit.p.onNight, () -> { at = Math.max(0, at - 1); say(); });
        back.setVisibility(View.INVISIBLE);
        bar.addView(back);
        toggle = kit.icon("pause", "Pause", kit.p.onNight, () -> { if (speaking) pause(); else say(); });
        toggle.setVisibility(View.INVISIBLE);
        bar.addView(toggle);
        bar.addView(kit.icon("x", "Stop reading", kit.p.nightMuted, reader::stopVoice));
        reader.screen.addView(bar, reader.screen.indexOfChild(reader.dock), new LinearLayout.LayoutParams(-1, -2));
        Motion.fadeIn(bar);
        speech = new TextToSpeech(reader.app, status -> bar.post(() -> {
            if (closed) return;
            if (status != TextToSpeech.SUCCESS || speech.setLanguage(Locale.getDefault()) < 0) {
                reader.stopVoice();
                reader.notice("This phone has no voice ready. Add one in Android's text-to-speech settings.");
                return;
            }
            if (stays()) allow(); else ask();
        }));
        speech.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) { }
            @Override public void onError(String id) {
                reader.app.runOnUiThread(() -> {
                    if (closed || !speaking) return;
                    pause();
                    reader.notice("The phone's voice stopped");
                });
            }
            @Override public void onDone(String id) {
                reader.app.runOnUiThread(() -> {
                    if (closed || !speaking || !id.equals(String.valueOf(at))) return;
                    if (++at < parts.size()) say(); else reader.stopVoice();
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
        reader.readerDialog().setTitle("Use an online voice?")
            .setMessage("This phone has no voice that is known to work offline. The words of this post would go to the company that makes the voice. You can add an offline voice in Android's text-to-speech settings.")
            .setNegativeButton("Cancel", (d, i) -> { if (!closed) reader.stopVoice(); })
            .setPositiveButton("Read online", (d, i) -> { if (!closed) allow(); })
            .setOnCancelListener(() -> { if (!closed) reader.stopVoice(); }).show();
    }

    private void allow() {
        allowed = true;
        back.setVisibility(View.VISIBLE);
        toggle.setVisibility(View.VISIBLE);
        say();
    }

    private void say() {
        if (!allowed || closed) return;
        if (at >= parts.size()) { reader.stopVoice(); return; }
        speaking = true;
        face();
        speech.speak(parts.get(at), TextToSpeech.QUEUE_FLUSH, null, String.valueOf(at));
    }

    void pause() {
        speaking = false;
        if (speech != null) speech.stop();
        face();
    }

    private void face() {
        Kit kit = reader.kit;
        toggle.setImageDrawable(new Glyph(speaking ? "pause" : "play", kit.p.onNight, kit.dp(21)));
        toggle.setContentDescription(speaking ? "Pause" : "Play");
        int words = 0;
        for (int i = at; i < parts.size(); i++) words += parts.get(i).split("\\s+").length;
        String left = Cards.minutes(Math.max(1, words / 160)) + " left";
        detail.setText(speaking ? "Phone voice · " + left : "Paused · " + left);
    }

    void close() {
        closed = true;
        speaking = false;
        speech.stop();
        speech.shutdown();
        reader.screen.removeView(bar);
    }
}
