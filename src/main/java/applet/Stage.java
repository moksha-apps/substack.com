package applet;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;

/**
 * The area between the header and the tabs. It moves one page out while the next comes in.
 * A page can be interrupted at any point. The one on its way out is dropped and the rest carries on.
 */
final class Stage extends FrameLayout {
    enum Move { NONE, FADE, PUSH, POP, NEXT, PREVIOUS }

    private View current, leaving;
    private ValueAnimator motion;
    private Move next = Move.NONE;
    private Rect origin;
    private float reveal = 1;
    private View revealed;
    /** What waits until the page has arrived. */
    private Runnable settled;
    /** Slower work that waits as well. All of it runs, one piece in a frame. */
    private final java.util.ArrayDeque<Runnable> later = new java.util.ArrayDeque<>();
    /** Pages that stay built after they left, so coming back only has to show them. */
    private final java.util.Set<View> kept = new java.util.HashSet<>();

    Stage(Context context) { super(context); }

    /** Says how the next page should arrive, and from which card. */
    void prepare(Move move, Rect from) {
        next = move;
        origin = from;
    }

    /** Runs this once nothing moves any more. Only the last one waits. */
    void after(Runnable action) { if (motion == null) action.run(); else settled = action; }

    /** Runs this once nothing moves any more, after what was asked before it. */
    void rest(Runnable action) { if (motion == null && later.isEmpty()) action.run(); else later.add(action); }

    private final Runnable work = new Runnable() {
        @Override public void run() {
            Runnable one = motion == null ? later.poll() : null; // A new move holds the rest back until it ends.
            if (one != null) one.run();
            if (motion == null && !later.isEmpty()) postOnAnimation(this);
        }
    };

    boolean holds(View page) { return current == page && page.getParent() == this; }

    /** Whether no page is on stage. A kept one that is covered doesn't count. */
    boolean empty() { return current == null; }

    void keep(View page) { kept.add(page); }

    /** Forgets a kept page. One that can still be seen leaves with its own move. */
    void drop(View page) {
        kept.remove(page);
        if (page != current && page != leaving) removeView(page);
    }

    /** Takes a page away. A kept one stays built, but it is not drawn, read aloud or touched. */
    private void put(View page) {
        if (!kept.contains(page)) { removeView(page); return; }
        page.cancelPendingInputEvents();
        page.setVisibility(GONE);
        plain(page);
    }

    private static void plain(View page) {
        page.setAlpha(1);
        page.setTranslationX(0);
        if (page.getLayerType() != LAYER_TYPE_NONE) page.setLayerType(LAYER_TYPE_NONE, null);
    }

    /** Puts a page in the tree. One that was kept is there already, with everything it had built. */
    private void place(View page, boolean under) {
        kept.remove(page); // It has to be asked for again when it leaves.
        if (page.getParent() != this) { addView(page, under ? 0 : getChildCount(), new LayoutParams(-1, -1)); return; }
        if (page instanceof android.view.ViewGroup group) group.setDescendantFocusability(FOCUS_BEFORE_DESCENDANTS);
        page.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        page.setVisibility(VISIBLE);
        if (!under) page.bringToFront();
    }

    /** The bars change size when a move starts. The page on its way out keeps the size it had, so nothing in it is laid out again. */
    @Override protected void measureChildWithMargins(View child, int width, int usedWidth, int height, int usedHeight) {
        if (child != leaving || !child.isLaidOut()) super.measureChildWithMargins(child, width, usedWidth, height, usedHeight);
    }

    Move prepared() { return next; }

    /** Puts a page on stage. The old one stays visible until the move ends. */
    void show(View page) {
        finish();
        Move move = next;
        Rect from = origin;
        next = Move.FADE;
        origin = null;
        View old = current;
        current = page;
        boolean under = move == Move.POP;
        place(page, under);
        if (old == page) return;
        if (old == null || old.getParent() != this || move == Move.NONE || getWidth() == 0) {
            if (old != null) put(old);
            return;
        }
        leaving = old;
        // It can still be seen for a moment, but it takes no keys and no screen reader.
        if (old.hasFocus()) old.clearFocus();
        if (old instanceof android.view.ViewGroup group) group.setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        old.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        int far = Math.round(getWidth() * .14f), side = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? -1 : 1;
        if (from != null && (move == Move.PUSH || move == Move.POP)) {
            revealed = under ? old : page;
            origin = new Rect(from);
        }
        boolean out = move == Move.POP;
        long time = move == Move.FADE ? Motion.STATE : move == Move.PUSH ? Motion.PAGE : move == Move.POP ? Motion.PAGE_OUT : 220;
        // Each page is drawn once and then only moved.
        page.setLayerType(LAYER_TYPE_HARDWARE, null);
        old.setLayerType(LAYER_TYPE_HARDWARE, null);
        pose(move, page, old, 0, far * side);
        motion = Motion.run(getContext(), time, false, at -> pose(move, page, old, (float) at, far * side), this::finish);
        if (motion == null || !motion.isStarted()) finish();
        else if (out) old.bringToFront();
    }

    private void pose(Move move, View page, View old, float at, int far) {
        float fadeIn = Math.min(1, at * 1.6f), fadeOut = Math.max(0, 1 - at * 1.8f);
        switch (move) {
            case PUSH -> {
                if (revealed != null) { reveal = at; page.setAlpha(Math.min(1, at * 4)); old.setAlpha(1 - at * .5f); invalidate(); }
                else { page.setTranslationX(far * (1 - at)); page.setAlpha(fadeIn); old.setTranslationX(-far * .4f * at); old.setAlpha(fadeOut); }
            }
            case POP -> {
                if (revealed != null) { reveal = 1 - at; old.setAlpha(Math.min(1, (1 - at) * 3)); page.setAlpha(.5f + at * .5f); invalidate(); }
                else { page.setTranslationX(-far * .4f * (1 - at)); page.setAlpha(fadeIn); old.setTranslationX(far * at); old.setAlpha(fadeOut); }
            }
            case NEXT, PREVIOUS -> {
                float way = (move == Move.NEXT ? 1 : -1) * far * .3f;
                page.setTranslationX(way * (1 - at));
                page.setAlpha(fadeIn);
                old.setTranslationX(-way * at);
                old.setAlpha(fadeOut);
            }
            default -> { page.setAlpha(fadeIn); old.setAlpha(1 - at); }
        }
    }

    /** Ends a move at once. The new page stays. */
    void finish() {
        ValueAnimator running = motion;
        motion = null;
        if (running != null) running.cancel();
        View gone = leaving;
        leaving = null;
        if (gone != null) put(gone);
        revealed = null;
        reveal = 1;
        if (current != null) plain(current);
        Runnable next = settled;
        settled = null;
        if (next != null) post(next);
        if (!later.isEmpty()) { removeCallbacks(work); postOnAnimation(work); }
        invalidate();
    }

    /** Takes every page off the stage now, except placeholders that say nothing. Used when the account can no longer be proved. */
    void wipe(View neutral) {
        finish();
        next = Move.NONE;
        origin = null;
        if (neutral != null && holds(neutral)) return;
        current = null;
        for (int i = getChildCount() - 1; i >= 0; i--) put(getChildAt(i));
    }

    boolean moving() { return motion != null; }

    @Override protected boolean drawChild(Canvas canvas, View child, long time) {
        if (child != revealed || origin == null) return super.drawChild(canvas, child, time);
        int save = canvas.save();
        float at = reveal;
        float left = origin.left * (1 - at), top = origin.top * (1 - at);
        float right = origin.right + (getWidth() - origin.right) * at, bottom = origin.bottom + (getHeight() - origin.bottom) * at;
        canvas.clipRect(left, top, right, bottom);
        canvas.translate(0, top);
        boolean more = super.drawChild(canvas, child, time);
        canvas.restoreToCount(save);
        return more;
    }

    /** Whether a finger is down here, and whether the rest of its touch counts for nothing any more. */
    private boolean held, deaf;

    /**
     * What is here is about to be hidden, so whatever was pressed is let go. A view that is only made invisible would
     * still get the finger's release and take it for a tap. The rest of this touch does nothing, wherever it ends.
     */
    void letGo() {
        cancelPendingInputEvents(); // Taps that were made but haven't been acted on.
        if (!held) return;
        held = false;
        deaf = true;
        long now = android.os.SystemClock.uptimeMillis();
        MotionEvent end = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0, 0, 0);
        super.dispatchTouchEvent(end);
        end.recycle();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int what = event.getActionMasked();
        if (what == MotionEvent.ACTION_DOWN) { held = true; deaf = false; }
        else if (what == MotionEvent.ACTION_UP || what == MotionEvent.ACTION_CANCEL) held = false;
        return deaf || super.dispatchTouchEvent(event);
    }

    /** Whether a view is on a page that isn't the one in front. A kept page is still there, and a service can find its buttons. */
    static boolean covered(View view) {
        for (Object at = view; at instanceof View one; at = one.getParent())
            if (one.getParent() instanceof Stage stage) return !stage.holds(one);
        return false;
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        // A touch lands on the page it can see, so a running move ends first.
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN && motion != null) finish();
        return false;
    }
}
