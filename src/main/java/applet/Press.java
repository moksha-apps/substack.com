package applet;

import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A press on a button that says Pause or Play. It means what the button said when the finger or the key went down, and
 * for what was in the player at that moment. Pause can only silence, whatever happened meanwhile. A Play that no longer
 * fits does nothing, so a press that was held through another app's sound never starts anything.
 *
 * <p>It is let through a panel in front only while it silences: as a finger or a key took it, or without those as the
 * button works right now. What it did the last time says nothing.
 */
final class Press implements BooleanSupplier {
    private final BooleanSupplier pauses;
    private final Supplier<String> about;
    private Boolean pause;
    private String meant = "";
    private final Runnable expire = () -> pause = null;

    private Press(BooleanSupplier pauses, Supplier<String> about) {
        this.pauses = pauses;
        this.about = about;
    }

    /** The action hears true for a pause. The button keeps the usual look of a press. */
    static <V extends View> V on(V button, BooleanSupplier pauses, Supplier<String> about, Consumer<Boolean> action) {
        Press press = new Press(pauses, about);
        Motion.press(button, event -> {
            int what = event.getActionMasked();
            if (what == MotionEvent.ACTION_DOWN) press.down(button);
            if (what == MotionEvent.ACTION_UP) press.up(button);
            if (what == MotionEvent.ACTION_CANCEL) press.forget(button);
        });
        button.setOnKeyListener((view, code, event) -> {
            if (code != KeyEvent.KEYCODE_DPAD_CENTER && code != KeyEvent.KEYCODE_ENTER && code != KeyEvent.KEYCODE_NUMPAD_ENTER && code != KeyEvent.KEYCODE_SPACE) return false;
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) press.down(button);
            if (event.getAction() == KeyEvent.ACTION_UP) { if (event.isCanceled()) press.forget(button); else press.up(button); }
            return false;
        });
        button.setOnClickListener(view -> { if (Panel.left(view)) press.forget(button); else press.done(button, action); });
        return Grasp.silences(button, press);
    }

    /** Whether this press can only silence. */
    @Override public boolean getAsBoolean() { return pause == null ? pauses.getAsBoolean() : pause; }

    private void down(View button) {
        button.removeCallbacks(expire); // The one from a tap just before would clear this one.
        pause = pauses.getAsBoolean();
        meant = about.get();
    }

    /** The click comes right after this. */
    private void up(View button) { button.postDelayed(expire, 100); }

    private void forget(View button) {
        button.removeCallbacks(expire);
        pause = null;
    }

    /** A screen reader presses without a finger, and then what the button says now counts. */
    private void done(View button, Consumer<Boolean> action) {
        boolean now = pauses.getAsBoolean(), was = pause == null ? now : pause, same = pause == null || meant.equals(about.get());
        forget(button);
        if (was) action.accept(true);
        else if (same && !now) action.accept(false);
    }
}
