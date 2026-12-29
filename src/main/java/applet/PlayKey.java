package applet;

import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.TextView;
import org.json.JSONObject;

/** The Play button of an episode in a list. It answers a finger at once, turns while the episode is prepared, and then cancels. */
final class PlayKey extends FrameLayout {
    private final Reader reader;
    private final JSONObject row;
    private final String title;
    private final ImageButton key;
    private final ProgressBar ring;
    private Boolean preparing;
    /** What the button said when the finger came down. A press that began as Cancel stays one, for that same Play. */
    private Boolean meant;
    private int wish;
    private final Runnable forget = () -> meant = null;

    private final Runnable shown = this::show;

    PlayKey(Reader reader, JSONObject row, String title) {
        super(reader.app);
        this.reader = reader;
        this.row = row;
        this.title = title;
        Kit kit = reader.kit;
        View held = new View(reader.app);
        held.setBackground(kit.shape(kit.p.fog, 24));
        held.setVisibility(INVISIBLE);
        addView(held, new LayoutParams(-1, -1));
        ring = new ProgressBar(reader.app);
        ring.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(kit.p.accent));
        ring.setPadding(kit.dp(4), kit.dp(4), kit.dp(4), kit.dp(4));
        ring.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(ring, new LayoutParams(-1, -1));
        key = kit.icon("play", "", kit.p.accent, this::press);
        // A list holds back the usual pressed look until it knows that this is no scroll.
        key.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                v.removeCallbacks(forget); // The one from a tap just before would clear this one.
                held.setVisibility(VISIBLE);
                meant = preparing;
                wish = reader.app.playback.tape.wish();
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) v.postDelayed(forget, 100);
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) held.setVisibility(INVISIBLE);
            return false;
        });
        addView(key, new LayoutParams(-1, -1));
        show();
    }

    private void press() {
        boolean cancel = Boolean.TRUE.equals(meant == null ? preparing : meant), same = meant == null || wish == reader.app.playback.tape.wish();
        key.removeCallbacks(forget);
        meant = null;
        if (!cancel) reader.play(row); else if (same) cancel(reader, row);
    }

    private static void cancel(Reader reader, JSONObject row) {
        Playback playback = reader.app.playback;
        String id = Downloads.id(row);
        // It can have begun under the finger, and then it stops. After it failed there is nothing left to cancel.
        if (playback.preparing(id) || playback.tape.playing(id) && playback.tape.wanted()) playback.stop();
    }

    /** Gives a button with words the same states. What it says never changes under a finger. */
    static TextView follow(Reader reader, JSONObject row, TextView button) {
        CharSequence words = button.getText();
        boolean[] cancels = {false};
        Runnable show = new Runnable() {
            @Override public void run() {
                boolean now = reader.app.playback.preparing(Downloads.id(row));
                if (now == cancels[0]) return;
                if (button.isPressed()) { button.postDelayed(this, 150); return; }
                cancels[0] = now;
                button.setText(now ? "Preparing. Cancel" : words);
                button.setCompoundDrawables(new Glyph(now ? "x" : "play", button.getCurrentTextColor(), reader.kit.dp(18)), null, null, null);
            }
        };
        button.setOnClickListener(v -> { if (cancels[0]) cancel(reader, row); else if (!Panel.left(v)) reader.play(row); });
        button.addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { reader.app.playback.watch(show, true); show.run(); }
            @Override public void onViewDetachedFromWindow(View v) { reader.app.playback.watch(show, false); }
        });
        return button;
    }

    void show() {
        boolean now = reader.app.playback != null && reader.app.playback.preparing(Downloads.id(row));
        if (preparing != null && preparing == now) return;
        preparing = now;
        ring.setVisibility(now ? VISIBLE : GONE);
        String label = (now ? "Preparing. Cancel " : "Play ") + title;
        key.setImageDrawable(new Glyph(now ? "x" : "play", reader.kit.p.accent, reader.kit.dp(now ? 16 : 24)));
        key.setContentDescription(label);
        key.setTooltipText(now ? "Cancel" : label);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        reader.app.playback.watch(shown, true);
        show();
    }

    @Override protected void onDetachedFromWindow() {
        reader.app.playback.watch(shown, false);
        super.onDetachedFromWindow();
    }
}
