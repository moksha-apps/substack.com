package applet;

import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import org.json.JSONObject;

/** The Play button of an episode in a list. It answers a finger at once, turns while the episode is prepared, and then cancels. */
final class PlayKey extends FrameLayout {
    private final Reader reader;
    private final JSONObject row;
    private final String title;
    private final ImageButton key;
    private final ProgressBar ring;
    private Boolean preparing;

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
            if (action == MotionEvent.ACTION_DOWN) held.setVisibility(VISIBLE);
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) held.setVisibility(INVISIBLE);
            return false;
        });
        addView(key, new LayoutParams(-1, -1));
        show();
    }

    private void press() {
        if (reader.app.playback.preparing(Downloads.id(row))) reader.app.playback.stop();
        else reader.play(row);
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
        reader.app.playback.watch(this, true);
        show();
    }

    @Override protected void onDetachedFromWindow() {
        reader.app.playback.watch(this, false);
        super.onDetachedFromWindow();
    }
}
