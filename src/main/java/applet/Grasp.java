package applet;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BooleanSupplier;

/**
 * The whole page: header, tabs, content, actions, footer and the small players. Every finger on them goes through here,
 * so all of them let go together when the account behind the page can't be proved any more. Only a finger on Stop or
 * Pause stays, because silence needs no account.
 */
final class Grasp extends LinearLayout {
    /**
     * The buttons that can silence, and whether a press on them does only that. Each answer is asked for when it is
     * needed. The button itself keeps it, so this list holds on to no page.
     */
    private static final Map<View, WeakReference<BooleanSupplier>> quiet = new WeakHashMap<>();
    private static final BooleanSupplier ALWAYS = () -> true;

    /** Whether a finger is down here, and whether the rest of its touch counts for nothing any more. */
    private boolean held, deaf;

    Grasp(Context context) {
        super(context);
        setOrientation(VERTICAL);
    }

    /** A press on this button never does anything but silence. */
    static <V extends View> V silences(V button) { return silences(button, ALWAYS); }

    /** A press on this button silences while that is so. The button has to hold on to what answers. */
    static <V extends View> V silences(V button, BooleanSupplier now) {
        quiet.put(button, new WeakReference<>(now));
        return button;
    }

    static boolean silent(View view) {
        WeakReference<BooleanSupplier> kept = view == null ? null : quiet.get(view);
        BooleanSupplier now = kept == null ? null : kept.get();
        return now != null && now.getAsBoolean();
    }

    /** Whether a button that only silences is at this point of the group. */
    static boolean silent(ViewGroup group, float x, float y) {
        for (int i = group.getChildCount() - 1; i >= 0; i--) {
            View child = group.getChildAt(i);
            float left = x + group.getScrollX() - child.getX(), top = y + group.getScrollY() - child.getY();
            if (child.getVisibility() != VISIBLE || left < 0 || top < 0 || left >= child.getWidth() || top >= child.getHeight()) continue;
            if (silent(child) || child instanceof ViewGroup inner && silent(inner, left, top)) return true;
        }
        return false;
    }

    /**
     * The proof behind what is pressed is gone, so the press is let go. A view that is only made invisible would still
     * get the finger's release and take it for a tap, and the tabs stay where they are. The rest of this touch does
     * nothing, wherever it ends, with however many fingers. The next one counts again.
     */
    void letGo() {
        View key = findFocus();
        if (key != null && !silent(key)) key.setPressed(false); // A key that is down presses nothing when it comes up.
        long now = android.os.SystemClock.uptimeMillis();
        MotionEvent end = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0, 0, 0);
        if (held && !silencing(this)) {
            held = false;
            deaf = true;
            super.dispatchTouchEvent(end);
        }
        forget(this, end);
        end.recycle();
    }

    /** Whether a finger is on a button that only silences. */
    private static boolean silencing(View view) {
        if (silent(view)) return view.isPressed();
        if (view instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) if (silencing(group.getChildAt(i))) return true;
        return false;
    }

    /** Ends each press on its own, and the taps that were made but haven't been acted on. */
    private void forget(View view, MotionEvent end) {
        if (silent(view)) return;
        if (view instanceof ViewGroup group && spares(group)) {
            for (int i = 0; i < group.getChildCount(); i++) forget(group.getChildAt(i), end);
            return;
        }
        view.cancelPendingInputEvents();
        if (held) view.dispatchTouchEvent(end);
    }

    private static boolean spares(ViewGroup group) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (silent(child) || child instanceof ViewGroup inner && spares(inner)) return true;
        }
        return false;
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int what = event.getActionMasked();
        if (what == MotionEvent.ACTION_DOWN) {
            deaf = Panel.meantForIt(event, null) && !silent(this, event.getX(), event.getY());
            held = !deaf;
        }
        else if (what == MotionEvent.ACTION_UP || what == MotionEvent.ACTION_CANCEL) held = false;
        return deaf || super.dispatchTouchEvent(event);
    }
}
