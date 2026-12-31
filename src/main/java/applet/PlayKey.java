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
    /** Made when an episode first gets ready, since a list opens with many of these buttons. */
    private View ring;
    private Boolean preparing;
    private final Finger finger;

    /** What a button said when the finger came down, and for which Play. A press that began as Cancel stays one, for that same Play. */
    private static final class Finger {
        private final Reader reader;
        private Boolean cancels;
        private int wish;
        private final Runnable forget = () -> cancels = null;

        Finger(Reader reader) { this.reader = reader; }

        void touch(View key, MotionEvent event, boolean now) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                key.removeCallbacks(forget); // The one from a tap just before would clear this one.
                cancels = now;
                wish = reader.app.playback.tape.wish();
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) key.postDelayed(forget, 100);
        }

        /** Without a finger, as with a keyboard or a screen reader, what the button says now counts. */
        void press(View key, boolean now, JSONObject row, Runnable play) {
            boolean cancel = cancels == null ? now : cancels, same = cancels == null || wish == reader.app.playback.tape.wish();
            key.removeCallbacks(forget);
            cancels = null;
            if (!cancel) play.run(); else if (same) cancel(reader, row);
        }
    }

    private final Runnable shown = this::show;
    /** Runs when the episode this button prepared has begun. */
    private Runnable begun;

    PlayKey(Reader reader, JSONObject row, String title) {
        super(reader.app);
        this.reader = reader;
        this.row = row;
        this.title = title;
        finger = new Finger(reader);
        Kit kit = reader.kit;
        View held = new View(reader.app);
        held.setBackground(kit.shape(kit.p.fog, 24));
        held.setVisibility(INVISIBLE);
        addView(held, new LayoutParams(-1, -1));
        key = kit.icon("play", "", kit.p.accent, this::press);
        // A list holds back the usual pressed look until it knows that this is no scroll.
        key.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            finger.touch(v, event, Boolean.TRUE.equals(preparing));
            if (action == MotionEvent.ACTION_DOWN) held.setVisibility(VISIBLE);
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) held.setVisibility(INVISIBLE);
            return false;
        });
        addView(key, new LayoutParams(-1, -1));
        show();
    }

    PlayKey begun(Runnable action) { begun = action; return this; }

    private View ring() {
        Kit kit = reader.kit;
        View made;
        if (Motion.on(reader.app)) {
            ProgressBar turning = new ProgressBar(reader.app);
            turning.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(kit.p.accent));
            turning.setPadding(kit.dp(4), kit.dp(4), kit.dp(4), kit.dp(4));
            made = turning;
        } else {
            made = new View(reader.app);
            made.setBackground(new android.graphics.drawable.InsetDrawable(kit.outline(0, kit.p.accent, 22), kit.dp(4)));
        }
        made.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(made, 1, new LayoutParams(-1, -1));
        return made;
    }

    private void press() { finger.press(key, Boolean.TRUE.equals(preparing), row, () -> reader.play(row)); }

    private static void cancel(Reader reader, JSONObject row) {
        Playback playback = reader.app.playback;
        String id = Downloads.id(row);
        // It can have begun under the finger, and then it stops. After it failed there is nothing left to cancel.
        if (playback.preparing(id) || playback.tape.playing(id) && playback.tape.wanted()) playback.quit();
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
        Finger finger = new Finger(reader);
        Motion.press(button, event -> finger.touch(button, event, cancels[0]));
        button.setOnClickListener(v -> finger.press(v, cancels[0], row, () -> { if (!Panel.left(v)) reader.play(row); }));
        button.addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { reader.app.playback.watch(show, true); show.run(); }
            @Override public void onViewDetachedFromWindow(View v) { reader.app.playback.watch(show, false); }
        });
        return button;
    }

    /** Gives a chapter the same states. Only the line that was pressed shows them. */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    static void follow(Reader reader, JSONObject row, View line, TextView name, Runnable play) {
        CharSequence words = name.getText(), label = line.getContentDescription();
        boolean[] mine = {false}, cancels = {false};
        Runnable show = () -> {
            boolean now = mine[0] && reader.app.playback.preparing(Downloads.id(row));
            if (now == cancels[0]) return;
            cancels[0] = now;
            if (!now) mine[0] = false;
            name.setText(now ? "Preparing. Tap to cancel" : words);
            line.setContentDescription(now ? "Preparing. Cancel " + words : label);
        };
        Finger finger = new Finger(reader);
        reader.kit.tap(line, () -> finger.press(line, cancels[0], row, () -> {
            mine[0] = true;
            play.run();
            show.run();
        }));
        line.setOnTouchListener((v, event) -> { finger.touch(line, event, cancels[0]); return false; });
        line.addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { reader.app.playback.watch(show, true); show.run(); }
            @Override public void onViewDetachedFromWindow(View v) { reader.app.playback.watch(show, false); }
        });
    }

    void show() {
        boolean now = reader.app.playback != null && reader.app.playback.preparing(Downloads.id(row));
        if (preparing != null && preparing == now) return;
        if (begun != null && Boolean.TRUE.equals(preparing) && reader.app.playback.tape.playing(Downloads.id(row))) post(begun);
        preparing = now;
        if (now && ring == null) ring = ring();
        if (ring != null) ring.setVisibility(now ? VISIBLE : GONE);
        String label = (now ? "Preparing. Cancel " : "Play ") + title;
        key.setImageDrawable(new Glyph(now ? "x" : "play", reader.kit.p.accent, reader.kit.dp(now ? 16 : 24)));
        key.setContentDescription(label);
        key.setTooltipText(now ? "Cancel " + title : label);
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
