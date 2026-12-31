package applet;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Rect;
import android.provider.Settings;
import android.view.Choreographer;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.PathInterpolator;
import android.widget.TextView;
import java.util.function.DoubleConsumer;

/** The only place that holds durations, curves and springs. */
final class Motion {
    private Motion() {}

    static final long PRESS = 100, STATE = 180, PAGE = 310, PAGE_OUT = 260, SHEET = 290, SHEET_OUT = 200;
    static final PathInterpolator EASE = new PathInterpolator(.2f, 0, 0, 1);
    static final PathInterpolator LEAVE = new PathInterpolator(.3f, 0, 1, 1);

    /** False when the person removed animations in system settings. */
    static boolean on(Context context) {
        return Settings.Global.getFloat(context.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1) > 0;
    }

    /** Critically damped. A drag hands its own speed to {@link #to}, so a release never jolts. */
    static final class Spring implements Choreographer.FrameCallback {
        private final View view;
        private final double omega;
        private final DoubleConsumer frame;
        private double value, speed, target;
        private long last;
        private boolean running;
        private Runnable rest;

        /** The view keeps the spring alive. Once it leaves the window nothing is scheduled. */
        Spring(View view, double stiffness, double start, DoubleConsumer frame) {
            this.view = view;
            view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                @Override public void onViewAttachedToWindow(View shown) { }
                @Override public void onViewDetachedFromWindow(View gone) { stop(); }
            });
            omega = Math.sqrt(stiffness);
            value = target = start;
            this.frame = frame;
        }

        double value() { return value; }
        boolean running() { return running; }

        void snap(double at) {
            stop();
            value = target = at;
            speed = 0;
            frame.accept(at);
        }

        void stop() {
            if (running) Choreographer.getInstance().removeFrameCallback(this);
            running = false;
            rest = null;
        }

        void to(double end, double velocity, Runnable settled) {
            if (!on(view.getContext()) || !view.isAttachedToWindow()) {
                snap(end);
                if (settled != null) settled.run();
                return;
            }
            target = end;
            speed = velocity;
            rest = settled;
            if (running) return;
            running = true;
            last = 0;
            Choreographer.getInstance().postFrameCallback(this);
        }

        @Override public void doFrame(long now) {
            if (!running) return;
            if (!on(view.getContext())) { // Animations were turned off on the way.
                Runnable done = rest;
                snap(target);
                if (done != null) done.run();
                return;
            }
            double dt = last == 0 ? 1 / 120d : Math.min(.05, (now - last) / 1e9);
            last = now;
            double offset = value - target, push = speed + omega * offset, decay = Math.exp(-omega * dt);
            value = target + (offset + push * dt) * decay;
            speed = (speed - omega * push * dt) * decay;
            if (Math.abs(value - target) < .4 && Math.abs(speed) < 8) {
                running = false;
                value = target;
                frame.accept(value);
                Runnable done = rest;
                rest = null;
                if (done != null) done.run();
                return;
            }
            frame.accept(value);
            Choreographer.getInstance().postFrameCallback(this);
        }
    }

    /** Its end runs once it arrives. One that is cancelled was replaced, so it says nothing more. */
    static ValueAnimator run(Context context, long time, boolean leaving, DoubleConsumer frame, Runnable end) {
        ValueAnimator animation = ValueAnimator.ofFloat(0, 1);
        animation.setDuration(on(context) ? time : 0);
        animation.setInterpolator(leaving ? LEAVE : EASE);
        animation.addUpdateListener(a -> frame.accept((float) a.getAnimatedValue()));
        animation.addListener(new AnimatorListenerAdapter() {
            private boolean replaced;
            @Override public void onAnimationCancel(Animator done) { replaced = true; }
            @Override public void onAnimationEnd(Animator done) { if (end != null && !replaced) end.run(); }
        });
        animation.start();
        return animation;
    }

    /** Shrinks slightly on touch down and springs back. The listener never consumes the touch. */
    static <T extends View> T press(T view) { return press(view, event -> { }); }

    /** The same, for a button that also looks at the finger itself. */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    static <T extends View> T press(T view, java.util.function.Consumer<MotionEvent> also) {
        view.setOnTouchListener((v, event) -> {
            also.accept(event);
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> v.animate().scaleX(.97f).scaleY(.97f).setDuration(PRESS).setInterpolator(EASE).start();
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    v.animate().scaleX(1).scaleY(1).setDuration(STATE).setInterpolator(EASE).start();
                default -> { }
            }
            return false;
        });
        return view;
    }

    /** One small bounce for a like, a save or a vote. */
    static void pop(View view) {
        if (!on(view.getContext())) return;
        view.animate().cancel();
        view.setScaleX(.72f);
        view.setScaleY(.72f);
        Spring spring = new Spring(view, 700, 72, at -> {
            view.setScaleX((float) at / 100);
            view.setScaleY((float) at / 100);
        });
        spring.to(100, 900, null);
    }

    static void commit(View view) { view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); }

    static void fadeIn(View view) {
        view.setAlpha(0);
        view.animate().alpha(1).setDuration(on(view.getContext()) ? STATE : 0).setInterpolator(EASE).start();
    }

    /** Fade and remove. The last content stays readable while it leaves. */
    static void fadeOut(View view, Runnable end) {
        view.animate().alpha(0).setDuration(on(view.getContext()) ? STATE : 0).setInterpolator(LEAVE).withEndAction(() -> {
            if (view.getParent() instanceof ViewGroup parent) parent.removeView(view);
            if (end != null) end.run();
        }).start();
    }

    /** What each section or card is on its way to. The latest request decides and goes on from where the last one was. */
    private static final java.util.WeakHashMap<View, Fold> FOLDS = new java.util.WeakHashMap<>();
    private static final class Fold { ValueAnimator by; boolean open; double at; }

    private static void fold(View view, boolean open, DoubleConsumer size, Runnable rest) {
        Fold fold = FOLDS.remove(view);
        if (fold == null) { fold = new Fold(); fold.at = view.getVisibility() == View.VISIBLE ? 1 : 0; }
        else fold.by.cancel();
        Runnable end = () -> {
            FOLDS.remove(view);
            rest.run();
            view.setAlpha(1);
            view.setVisibility(open ? View.VISIBLE : View.GONE);
            view.requestLayout();
        };
        if (!on(view.getContext()) || !view.isLaidOut() && view.getParent() == null) { end.run(); return; }
        Fold now = fold;
        double from = fold.at, to = open ? 1 : 0;
        now.open = open;
        view.setVisibility(View.VISIBLE);
        FOLDS.put(view, now);
        now.by = run(view.getContext(), STATE, !open, t -> {
            now.at = from + (to - from) * t;
            size.accept(now.at);
            view.setAlpha((float) now.at);
            view.requestLayout();
        }, end);
    }

    /** Whether a section is open or on its way there. */
    static boolean open(View view) {
        Fold moving = FOLDS.get(view);
        return moving != null ? moving.open : view.getVisibility() == View.VISIBLE;
    }

    /** Opens or closes a section without moving what is above it. */
    static void expand(View view, boolean open) {
        if (open == open(view)) return;
        int width = view.getParent() instanceof View parent ? parent.getWidth() : 0;
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), 0);
        int full = view.getMeasuredHeight();
        fold(view, open, at -> view.getLayoutParams().height = Math.max(1, (int) (full * at)), () -> { if (view.getLayoutParams() != null) view.getLayoutParams().height = -2; });
    }

    /** The same for a card in a sideways row: its neighbours close the gap. */
    static void slot(View card, int width, boolean open) {
        fold(card, open, at -> card.getLayoutParams().width = Math.max(1, (int) (width * at)), () -> { if (card.getLayoutParams() != null) card.getLayoutParams().width = width; });
    }

    /** Digits roll in the direction of the change. */
    static void roll(TextView label, CharSequence next, boolean up) {
        if (label.getText().toString().contentEquals(next)) return;
        if (!on(label.getContext()) || !label.isShown()) { label.setText(next); return; }
        float shift = label.getTextSize() * .6f * (up ? 1 : -1);
        label.animate().cancel();
        label.animate().translationY(-shift).alpha(0).setDuration(STATE / 2).setInterpolator(LEAVE).withEndAction(() -> {
            label.setText(next);
            label.setTranslationY(shift);
            label.animate().translationY(0).alpha(1).setDuration(STATE).setInterpolator(EASE).start();
        }).start();
    }

    static Rect bounds(View view, View inside) {
        int[] a = new int[2], b = new int[2];
        view.getLocationInWindow(a);
        inside.getLocationInWindow(b);
        return new Rect(a[0] - b[0], a[1] - b[1], a[0] - b[0] + view.getWidth(), a[1] - b[1] + view.getHeight());
    }

    /**
     * Placeholders breathe as one picture. Nothing in them is drawn again. A page that comes soon never sees it start,
     * so the busiest moment of loading, when the site itself takes the main thread, has nothing to animate.
     */
    static void breathe(View shapes) {
        if (!on(shapes.getContext())) return;
        shapes.forceHasOverlappingRendering(false); // The shapes lie side by side, so fading needs no extra picture.
        shapes.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            private android.animation.ObjectAnimator breath;
            @Override public void onViewAttachedToWindow(View view) {
                breath = android.animation.ObjectAnimator.ofFloat(view, View.ALPHA, 1, .45f);
                breath.setStartDelay(1200);
                breath.setDuration(700);
                breath.setRepeatCount(ValueAnimator.INFINITE);
                breath.setRepeatMode(ValueAnimator.REVERSE);
                breath.start();
            }
            @Override public void onViewDetachedFromWindow(View view) {
                breath.cancel();
                view.setAlpha(1);
            }
        });
    }
}
