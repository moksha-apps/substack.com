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

    Stage(Context context) { super(context); }

    /** Says how the next page should arrive, and from which card. */
    void prepare(Move move, Rect from) {
        next = move;
        origin = from;
    }

    /** Runs this once nothing moves any more. Only the last one waits. */
    void after(Runnable action) { if (motion == null) action.run(); else settled = action; }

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
        addView(page, under ? 0 : getChildCount(), new LayoutParams(-1, -1));
        if (old == null || old.getParent() != this || move == Move.NONE || getWidth() == 0) {
            if (old != null) removeView(old);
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
        if (leaving != null) removeView(leaving);
        leaving = null;
        revealed = null;
        reveal = 1;
        if (current != null) {
            current.setAlpha(1);
            current.setTranslationX(0);
        }
        Runnable next = settled;
        settled = null;
        if (next != null) post(next);
        invalidate();
    }

    /** Removes every page now. Used when the account can no longer be proved. */
    void wipe() {
        finish();
        current = null;
        next = Move.NONE;
        origin = null;
        removeAllViews();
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

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        // A touch lands on the page it can see, so a running move ends first.
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN && motion != null) finish();
        return false;
    }
}
