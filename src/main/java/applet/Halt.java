package applet;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import java.util.function.BooleanSupplier;

/**
 * Stop, above everything else in the window. It belongs to the sound and not to an account, so it needs no proof, names
 * no episode and is there from the press until silence is confirmed. It steps aside only for a player in front that has
 * a Stop of its own.
 */
final class Halt extends FrameLayout {
    private static final int TALL = 48;
    private final MainActivity app;
    private final Kit kit;
    private final Sound sound;
    private final BooleanSupplier own;
    private final TextView words, stop;
    private final Runnable look = this::look;
    private final ViewTreeObserver.OnGlobalLayoutListener moved = this::look;
    private boolean on;

    /** Every window gets one, also the list of accounts and the very first screen. */
    static void on(MainActivity app, Kit kit, BooleanSupplier own) {
        app.<ViewGroup>findViewById(android.R.id.content).addView(new Halt(app, kit, own), new LayoutParams(-1, -2, Gravity.TOP));
    }

    private Halt(MainActivity app, Kit kit, BooleanSupplier own) {
        super(app);
        this.app = app;
        this.kit = kit;
        this.own = own;
        sound = Sound.of(app);
        setBackgroundColor(kit.p.night);
        setClickable(true); // A tap beside Stop must not reach what lies below.
        LinearLayout line = kit.row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(kit.dp(16), 0, kit.dp(4), 0);
        words = Kit.clamp(kit.text("", 14, 500, kit.p.onNight), 1);
        words.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        line.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        stop = kit.button("Stop", null, Kit.Look.PLAIN, true, sound::stop);
        stop.setTextColor(kit.p.onNight);
        line.addView(stop);
        addView(line, new LayoutParams(-1, kit.dp(TALL)));
        setVisibility(GONE);
        ViewCompat.setOnApplyWindowInsetsListener(this, (view, insets) -> {
            var edges = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            setPadding(edges.left, edges.top, edges.right, 0);
            return insets;
        });
    }

    /** What is in front changed. */
    static void settle(ViewGroup host) {
        for (int i = 0; i < host.getChildCount(); i++) if (host.getChildAt(i) instanceof Halt halt) { halt.look(); return; }
    }

    static boolean shows(android.app.Activity app) {
        ViewGroup host = app.findViewById(android.R.id.content);
        for (int i = 0; i < host.getChildCount(); i++) if (host.getChildAt(i) instanceof Halt halt) return halt.on;
        return false;
    }

    private void look() {
        if (!(getParent() instanceof ViewGroup host)) return;
        boolean now = sound.busy() && (sound.unsure() || !own.getAsBoolean());
        if (now) {
            String said = sound.unsure() ? "The sound may still be on" : sound.state() == Sound.State.OPEN ? "Sound is on" : "Getting ready to play";
            if (!said.contentEquals(words.getText())) {
                words.setText(said);
                stop.setText(sound.unsure() ? "Stop again" : "Stop");
                stop.setContentDescription(sound.unsure() ? "Stop the sound again" : "Stop the sound");
            }
        }
        if (on != now) {
            on = now;
            setVisibility(now ? VISIBLE : GONE);
            Panel.shade(app, kit, now);
        }
        boolean covered = Panel.any();
        int mine = host.indexOfChild(this), top = -1;
        for (int i = 0; i < host.getChildCount(); i++) {
            View one = host.getChildAt(i);
            boolean panel = Panel.layer(one);
            if (panel) top = i;
            if (!panel && one != app.root) continue;
            // Everything makes room for the line. A page below a panel stays where it is, so it doesn't jump.
            var place = (MarginLayoutParams) one.getLayoutParams();
            int margin = now && (panel || !covered) ? kit.dp(TALL) : 0;
            if (place.topMargin == margin || !panel && covered) continue;
            place.topMargin = margin;
            one.setLayoutParams(place);
        }
        if (top > mine) bringToFront();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        sound.watch(look, true);
        app.playback.watch(look, true);
        getViewTreeObserver().addOnGlobalLayoutListener(moved);
        look();
    }

    @Override protected void onDetachedFromWindow() {
        sound.watch(look, false);
        app.playback.watch(look, false);
        getViewTreeObserver().removeOnGlobalLayoutListener(moved);
        super.onDetachedFromWindow();
    }
}
