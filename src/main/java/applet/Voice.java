package applet;

import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.view.Gravity;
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
    private TextToSpeech speech;
    private int at;
    private boolean speaking, closed;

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
        bar.addView(kit.icon("back15", "Back one paragraph", kit.p.onNight, () -> { at = Math.max(0, at - 1); say(); }));
        toggle = kit.icon("pause", "Pause", kit.p.onNight, () -> { if (speaking) pause(); else say(); });
        bar.addView(toggle);
        bar.addView(kit.icon("x", "Stop reading", kit.p.nightMuted, reader::stopVoice));
        reader.screen.addView(bar, reader.screen.indexOfChild(reader.dock), new LinearLayout.LayoutParams(-1, -2));
        Motion.fadeIn(bar);
        speech = new TextToSpeech(reader.app, status -> reader.app.runOnUiThread(() -> {
            if (closed) return;
            if (status != TextToSpeech.SUCCESS || speech.setLanguage(Locale.getDefault()) < 0) {
                reader.stopVoice();
                reader.notice("This phone has no voice ready. Add one in Android's text-to-speech settings.");
                return;
            }
            // Private words are read by a voice that works without a connection when the phone has one.
            var voice = speech.getVoice();
            if (voice != null && voice.isNetworkConnectionRequired()) for (var other : speech.getVoices())
                if (!other.isNetworkConnectionRequired() && other.getLocale().equals(voice.getLocale())) { speech.setVoice(other); break; }
            say();
        }));
        speech.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override public void onStart(String id) { }
            @Override public void onError(String id) { onDone(id); }
            @Override public void onDone(String id) {
                reader.app.runOnUiThread(() -> {
                    if (closed || !speaking || !id.equals(String.valueOf(at))) return;
                    if (++at < parts.size()) say(); else reader.stopVoice();
                });
            }
        });
    }

    private void say() {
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
