package applet;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.*;
import androidx.activity.BackEventCompat;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import java.util.ArrayList;
import java.util.List;

/**
 * Sheets, questions and full pages drawn inside the activity's own protected window.
 * A sheet follows the finger, a page follows Back, and closing keeps the last content until it is gone.
 */
final class Panel {
    enum Kind { SHEET, ASK, PAGE }
    interface Action { void run(Panel panel, int which); }
    static final int POSITIVE = -1, NEGATIVE = -2, NEUTRAL = -3;

    private static final List<Panel> open = new ArrayList<>();
    /** What a view under a panel offered screen readers and the keyboard before it was covered. */
    private record Cover(int reading, int keys, java.lang.ref.WeakReference<View> focus) {
        Cover(View under) {
            this(under.getImportantForAccessibility(), under instanceof ViewGroup group ? group.getDescendantFocusability() : -1,
                new java.lang.ref.WeakReference<>(under.findFocus()));
        }
    }
    private static final java.util.Map<View, Cover> covered = new java.util.WeakHashMap<>();

    static boolean any() { return !open.isEmpty(); }

    private static final List<Runnable> waiting = new ArrayList<>();

    /** Runs once the last panel is off the screen. */
    static void after(Runnable next) { waiting.add(next); }

    /** Account changes end private panels at once, without a farewell. */
    static void closeAll() {
        for (Panel panel : new ArrayList<>(open)) panel.finish();
    }

    /** The same while the account is asked for once more. A plain panel shows nothing of it, so it may wait for the answer. */
    static void closePrivate() { takeAway(true); }

    /** When something was last laid open without the person's doing, and which panel that was. None means the page. */
    private static long taken;
    private static Panel bared;

    private static Panel top() {
        Panel top = null;
        for (Panel panel : open) if (!panel.leaving) top = panel;
        return top;
    }

    /** Closes panels that nobody asked to close. */
    static void takeAway(boolean onlyPrivate) {
        Panel front = top();
        for (Panel panel : new ArrayList<>(open)) if (!onlyPrivate || !panel.spec.plain) panel.finish();
        if (top() == front) return; // What went lay underneath, and the person goes on where they are.
        bared = top();
        taken = android.os.SystemClock.uptimeMillis();
    }

    /** Whether a finger that comes down on this panel, or on the page, was still meant for what has just gone from above it. */
    static boolean meantForIt(MotionEvent event, Panel here) { return here == bared && taken > 0 && event.getEventTime() - taken < 600; }

    private final Builder spec;
    private final Kit kit;
    private final ViewGroup host;
    private final Layer layer;
    private final LinearLayout body;
    private final TextView[] buttons = new TextView[3];
    private TextView message, heading;
    private Runnable uncovered;
    private boolean showing, leaving, cancelled, fixed;
    /** Whether anyone could have read this panel yet. Until its first visible frame it takes no answer of any kind. */
    private boolean seen;
    /** The swipe for Back that is under way began before that. */
    private boolean early;
    /** Where the button that opened this was in the window, and when. */
    private final android.graphics.Rect opener = new android.graphics.Rect();
    private long opened;
    private Runnable dismissed;
    private final Motion.Spring spring;
    /** The timed movement on its way, if one is. */
    private android.animation.ValueAnimator driver;
    private final View before;

    private Panel(Builder spec) {
        this.spec = spec;
        kit = spec.kit;
        host = spec.app.findViewById(android.R.id.content);
        before = spec.app.getCurrentFocus();
        layer = new Layer();
        body = build();
        layer.addView(body, frame());
        spring = new Motion.Spring(layer, 520, 0, at -> { body.setTranslationY((float) at); layer.invalidate(); });
        dismissed = spec.dismissed;
    }

    static final class Builder {
        private final ComponentActivity app;
        private final Kit kit;
        private Kind kind;
        private CharSequence title, message;
        private View view, header, footer, opener;
        private Integer tint;
        private final List<View> lines = new ArrayList<>();
        private final String[] labels = new String[3];
        private final Action[] actions = new Action[3];
        private boolean danger, many, fades, plain;
        private CharSequence[] choices;
        private Action pick;
        private Runnable dismissed, cancelled;
        private java.util.function.BooleanSupplier back;
        private java.util.function.Supplier<View> sound;

        Builder(ComponentActivity app, Kit kit) { this.app = app; this.kit = kit; }

        Builder kind(Kind value) { kind = value; return this; }
        Builder setTitle(CharSequence value) { title = value; return this; }
        Builder setMessage(CharSequence value) { message = value; return this; }
        Builder setView(View value) { view = value; return this; }
        /** Replaces the plain page header. */
        Builder header(View value) { header = value; return this; }
        /** What stays at the bottom of a page, down to the edge of the screen. It makes room for the keyboard. */
        Builder footer(View value) { footer = value; return this; }
        /** A page in its own color, up to the edges of the screen. */
        Builder paper(int color) { tint = color; return this; }
        /** A page that was here before returns in place instead of sliding in. */
        Builder fades(boolean value) { fades = value; return this; }
        Builder danger() { danger = true; return this; }
        /** It names nobody and shows nothing of the account. */
        Builder plain() { plain = true; return this; }
        /** The button this opens from. The second press of a double tap on it doesn't close the panel again. */
        Builder from(View value) { opener = value; return this; }
        Builder setPositiveButton(String label, Action action) { return button(0, label, action); }
        Builder setNegativeButton(String label, Action action) { return button(1, label, action); }
        Builder setNeutralButton(String label, Action action) { return button(2, label, action); }
        private Builder button(int index, String label, Action action) { labels[index] = label; actions[index] = action; return this; }
        Builder setOnDismissListener(Runnable action) { dismissed = action; return this; }
        Builder setOnCancelListener(Runnable action) { cancelled = action; return this; }
        /** Runs before Back or the close key. Returning true keeps the panel open. */
        Builder setBack(java.util.function.BooleanSupplier action) { back = action; return this; }
        Builder setItems(CharSequence[] items, Action action) { choices = items; pick = action; return this; }

        /** One menu line. Its icon and color follow the action. */
        Builder item(String icon, CharSequence label, CharSequence detail, View end, boolean red, Runnable action) {
            int color = red ? kit.p.red : kit.p.ink;
            lines.add(kit.line(icon == null ? null : kit.glyph(icon, red ? kit.p.red : kit.p.muted, 21), label, detail, end, color,
                action == null ? null : () -> { if (current != null && current.leaving) return; if (current != null) current.dismiss(); action.run(); }));
            return this;
        }
        Builder item(String icon, CharSequence label, Runnable action) { return item(icon, label, null, null, false, action); }
        Builder line(View line) { lines.add(line); return this; }

        /** The line that waits, and what takes its word back when another one is picked. */
        private Choice waits;
        private Runnable unsay;

        /**
         * A menu line that needs the account. While that is still being checked the menu stays and the line says so. Once
         * the same account has answered it goes on, unless the menu was closed, is covered, or something else was picked.
         * One that can't go on any more says that too, and may be pressed again.
         */
        Builder proved(MainActivity main, String icon, CharSequence label, CharSequence detail, Runnable action) {
            TextView says = kit.note("");
            says.setVisibility(View.GONE);
            says.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            View[] mine = new View[1];
            Runnable go = () -> {
                if (current == null || current.leaving) return;
                if (!front(mine[0])) { says.setText("Press again"); return; }
                current.dismiss();
                action.run();
            };
            mine[0] = kit.line(kit.glyph(icon, kit.p.muted, 21), label, detail, says, kit.p.ink, () -> {
                if (current == null || current.leaving) return;
                main.unask();
                if (unsay != null) unsay.run();
                waits = null;
                unsay = () -> says.setVisibility(View.GONE);
                if (main.settled() || !main.expected()) { go.run(); return; }
                says.setVisibility(View.VISIBLE);
                if (!main.checking()) { says.setText(main.offline() ? "You’re offline" : "No answer yet"); return; }
                says.setText("Checking…");
                waits = main.await(go, chosen -> says.setText(chosen ? "Press again" : "No answer yet"));
            });
            lines.add(mine[0]);
            return this;
        }

        /** One choice out of several. Picking closes the sheet. */
        Builder options(CharSequence[] labels, int selected, Action action) {
            for (int i = 0; i < labels.length; i++) {
                int index = i;
                lines.add(kit.choice(labels[i], null, i == selected, false, () -> {
                    Panel panel = current;
                    if (panel == null || panel.leaving) return;
                    panel.dismiss();
                    action.run(panel, index);
                }));
            }
            return this;
        }

        interface Tick { void run(int index, boolean on); }

        Builder checks(CharSequence[] labels, boolean[] on, Tick change) {
            for (int i = 0; i < labels.length; i++) {
                int index = i;
                FrameLayout slot = new FrameLayout(kit.context);
                Runnable[] draw = new Runnable[1];
                draw[0] = () -> {
                    slot.removeAllViews();
                    slot.addView(kit.choice(labels[index], null, on[index], true, () -> {
                        on[index] = !on[index];
                        change.run(index, on[index]);
                        draw[0].run();
                    }));
                };
                draw[0].run();
                lines.add(slot);
            }
            return this;
        }

        private Panel current;
        Panel create() {
            if (choices != null) for (int i = 0; i < choices.length; i++) {
                int index = i;
                item(null, choices[i], () -> pick.run(current, index));
            }
            if (kind == null) kind = view == null && lines.isEmpty() ? Kind.ASK : Kind.SHEET;
            current = new Panel(this);
            return current;
        }
        Panel show() { Panel panel = create(); panel.show(); return panel; }
    }

    private FrameLayout.LayoutParams frame() {
        return switch (spec.kind) {
            case PAGE -> new FrameLayout.LayoutParams(-1, -1);
            case ASK -> {
                var frame = new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER);
                frame.setMargins(kit.dp(26), kit.dp(24), kit.dp(26), kit.dp(24));
                yield frame;
            }
            default -> new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        };
    }

    private LinearLayout build() {
        Palette p = kit.p;
        LinearLayout page = new LinearLayout(kit.context) {
            // Tablets and landscape keep a readable width. A sheet never covers the whole page.
            @Override protected void onMeasure(int width, int height) {
                int most = MeasureSpec.getSize(width);
                int limit = kit.dp(spec.kind == Kind.ASK ? 400 : 640);
                if (spec.kind != Kind.PAGE && most > limit) width = MeasureSpec.makeMeasureSpec(limit, MeasureSpec.EXACTLY);
                if (spec.kind == Kind.SHEET)
                    height = MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(height) - kit.dp(28), MeasureSpec.AT_MOST);
                super.onMeasure(width, height);
            }
        };
        page.setOrientation(LinearLayout.VERTICAL);
        page.setClickable(true);
        page.setClipToOutline(true);
        if (spec.kind == Kind.PAGE) page.setBackgroundColor(spec.tint == null ? p.paper : spec.tint);
        else {
            GradientDrawable paper = kit.shape(p.warm ? p.card : p.card, 3);
            if (spec.kind == Kind.SHEET) {
                float r = kit.dp(8);
                paper.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
                page.setClipToOutline(false);
            }
            page.setBackground(paper);
        }
        ViewCompat.setAccessibilityPaneTitle(page, spec.title == null ? "Panel" : spec.title);
        if (spec.kind == Kind.PAGE && spec.header == null) {
            LinearLayout top = kit.header(spec.title, this::cancel);
            heading = (TextView) top.getChildAt(1);
            page.addView(top);
        } else if (spec.kind == Kind.PAGE) page.addView(spec.header);
        else {
            if (spec.kind == Kind.SHEET) {
                View grab = new View(kit.context);
                grab.setBackground(kit.shape(p.fog, 2));
                LinearLayout.LayoutParams grip = new LinearLayout.LayoutParams(kit.dp(38), kit.dp(4));
                grip.gravity = Gravity.CENTER_HORIZONTAL;
                grip.setMargins(0, kit.dp(9), 0, kit.dp(5));
                page.addView(grab, grip);
            }
            if (spec.header != null) page.addView(spec.header);
            else if (spec.title != null) {
                heading = kit.text(spec.title, 18, 700, p.heading);
                heading.setPadding(kit.dp(spec.kind == Kind.ASK ? 20 : 16), kit.dp(spec.kind == Kind.ASK ? 20 : 10), kit.dp(20), kit.dp(10));
                ViewCompat.setAccessibilityHeading(heading, true);
                page.addView(heading);
            }
        }
        if (spec.message != null) {
            message = kit.text(spec.message, 15, 400, p.muted);
            message.setLineSpacing(0, 1.32f);
            int side = kit.dp(spec.kind == Kind.ASK ? 20 : 16);
            message.setPadding(side, 0, side, kit.dp(12));
            if (spec.view == null && spec.lines.isEmpty() && spec.message.length() > 280)
                page.addView(kit.scroll(message), new LinearLayout.LayoutParams(-1, -2, 1));
            else page.addView(message);
        }
        if (spec.view != null) {
            boolean whole = spec.kind == Kind.PAGE;
            page.addView(spec.view, new LinearLayout.LayoutParams(-1, whole ? 0 : -2, 1));
        }
        if (!spec.lines.isEmpty()) {
            LinearLayout list = kit.column();
            for (View line : spec.lines) list.addView(line);
            page.addView(kit.scroll(list), new LinearLayout.LayoutParams(-1, spec.kind == Kind.PAGE ? 0 : -2, 1));
        }
        addButtons(page);
        if (spec.footer != null) page.addView(spec.footer, -1, -2);
        return page;
    }

    private void addButtons(LinearLayout page) {
        int count = 0, letters = 0;
        for (String label : spec.labels) if (label != null) { count++; letters += label.length(); }
        if (count == 0) return;
        float scale = kit.context.getResources().getConfiguration().fontScale;
        boolean stacked = spec.kind != Kind.ASK || count == 3 || letters * scale > 26;
        LinearLayout bar = stacked ? kit.column() : kit.row();
        bar.setGravity(stacked ? Gravity.FILL_HORIZONTAL : Gravity.END);
        bar.setPadding(kit.dp(16), kit.dp(10), kit.dp(16), kit.dp(14));
        for (int i : stacked ? new int[]{0, 2, 1} : new int[]{1, 2, 0}) {
            if (spec.labels[i] == null) continue;
            int index = i;
            Kit.Look look = i == 0 ? spec.danger ? Kit.Look.DANGER : Kit.Look.FILLED
                : i == 2 ? Kit.Look.OUTLINED : spec.kind == Kind.ASK && !stacked ? Kit.Look.QUIET : Kit.Look.PLAIN;
            TextView key = buttons[i] = kit.button(spec.labels[i], look, () -> {
                if (leaving) return;
                dismiss();
                if (spec.actions[index] != null) spec.actions[index].run(this, -1 - index);
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(stacked ? -1 : -2, -2);
            if (stacked) params.topMargin = kit.dp(6); else params.setMarginStart(kit.dp(8));
            bar.addView(key, params);
        }
        page.addView(bar);
    }

    TextView getButton(int which) { return buttons[-1 - which]; }
    void setMessage(CharSequence value) { if (message != null) message.setText(value); }
    void setTitle(CharSequence value) {
        if (heading == null) return;
        heading.setText(value);
        ViewCompat.setAccessibilityPaneTitle(view(), value);
    }
    boolean isShowing() { return showing && !leaving; }
    /** Whether anyone could have seen it. */
    boolean wasSeen() { return seen; }
    boolean plain() { return spec.plain; }
    /** From here on nobody redraws it, so it goes with the proof. */
    void settled() { spec.plain = false; }
    void setOnDismissListener(Runnable action) { dismissed = action; }
    /** Runs each time the panel right above this one has gone. */
    void whenUncovered(Runnable action) { uncovered = action; }
    void setOnCancelListener(Runnable action) { spec.cancelled = action; }
    /** A write in progress must not lose its own window. */
    void setCancelable(boolean value) { fixed = !value; }
    View view() { return body; }

    private final OnBackPressedCallback back = new OnBackPressedCallback(true) {
        @Override public void handleOnBackPressed() {
            if (spec.app instanceof MainActivity main) main.swiping(false);
            early = false;
            cancel(); // Leaving needs no reading, so Back works from the first frame.
        }
        @Override public void handleOnBackStarted(BackEventCompat event) {
            if (spec.app instanceof MainActivity main) main.swiping(true);
            early = !seen;
            if (!leaving && !early) takeOver();
        }
        @Override public void handleOnBackProgressed(BackEventCompat event) {
            if (leaving || early || !Motion.on(kit.context)) return;
            float t = event.getProgress();
            switch (spec.kind) {
                case PAGE -> { body.setTranslationX(kit.dp(48) * t * (event.getSwipeEdge() == BackEventCompat.EDGE_RIGHT ? -1 : 1)); body.setAlpha(1 - .25f * t); }
                case SHEET -> { body.setTranslationY(body.getHeight() * .16f * t); layer.invalidate(); }
                case ASK -> { body.setScaleX(1 - .06f * t); body.setScaleY(1 - .06f * t); }
            }
        }
        @Override public void handleOnBackCancelled() {
            if (leaving) return; // Closing the panel ends its part in the swipe, but the finger is still there.
            if (spec.app instanceof MainActivity main) main.swiping(false);
            if (early) { early = false; return; }
            takeOver();
            body.animate().translationX(0).translationY(0).scaleX(1).scaleY(1).alpha(1).setDuration(Motion.STATE)
                .setInterpolator(Motion.EASE).setUpdateListener(a -> layer.invalidate()).start();
        }
    };

    /** Only one thing moves the panel. What did so until now stops, and what was still arriving counts as arrived. */
    private void takeOver() {
        spring.stop();
        if (driver != null) driver.cancel();
        driver = null;
        body.animate().cancel();
        if (leaving) return;
        layer.progress = 1;
        if (spec.kind == Kind.PAGE) recede(1);
        layer.invalidate();
    }

    void cancel() {
        if (leaving || cancelled || fixed) return;
        if (spec.back != null && spec.back.getAsBoolean()) { back.handleOnBackCancelled(); return; }
        cancelled = true;
        if (spec.cancelled != null) { cancelled = false; spec.cancelled.run(); if (leaving || !showing) return; }
        dismiss();
    }

    void show() {
        if (showing || leaving || spec.app.isDestroyed()) return;
        showing = true;
        opened = android.os.SystemClock.uptimeMillis();
        if (spec.opener != null) {
            int[] at = new int[2];
            spec.opener.getLocationInWindow(at);
            opener.set(at[0], at[1], at[0] + spec.opener.getWidth(), at[1] + spec.opener.getHeight());
        }
        if (spec.app instanceof MainActivity main && main.reader != null) {
            main.reader.hush(); // A Listen that waits doesn't play behind a sheet.
            main.unask(); // Nor does a tab that waits open below it.
        }
        open.add(this);
        for (int i = 0; i < host.getChildCount(); i++) {
            View under = host.getChildAt(i);
            if (under instanceof Halt) continue; // Stop stays within reach of everyone.
            if (!covered.containsKey(under)) covered.put(under, new Cover(under));
            under.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            if (under instanceof ViewGroup group) group.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        }
        View held = host.findFocus();
        host.addView(layer, -1, -1);
        Halt.settle(host);
        // The keyboard goes with the panel, so keys never reach what it covers.
        if (layer.findFocus() == null) {
            body.setFocusableInTouchMode(true);
            body.setDefaultFocusHighlightEnabled(false);
            body.requestFocus();
        }
        if (held != null && held.isFocused()) held.clearFocus();
        ViewCompat.requestApplyInsets(layer);
        if (spec.tint != null) icons(spec.app, kit, true);
        spec.app.getOnBackPressedDispatcher().addCallback(back);
        layer.progress = 0;
        body.setAlpha(spec.kind == Kind.SHEET ? 1 : 0);
        layer.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                layer.removeOnLayoutChangeListener(this);
                enter();
            }
        });
    }

    private void enter() {
        if (leaving) return;
        switch (spec.kind) {
            case SHEET -> {
                if (!Motion.on(kit.context)) { layer.progress = 1; spring.snap(0); return; }
                spring.snap(body.getHeight());
                layer.progress = 1;
                spring.to(0, 0, null);
            }
            case PAGE -> {
                int from = spec.fades ? 0 : kit.dp(56);
                body.setTranslationX(from);
                driver = Motion.run(kit.context, spec.fades ? Motion.STATE : Motion.PAGE, false, t -> {
                    if (leaving) return;
                    body.setTranslationX((float) (from * (1 - t)));
                    body.setAlpha((float) Math.min(1, t * 1.6));
                    if (!seen) layer.invalidate(); // Only a new frame of the layer tells that the page can be seen.
                    recede((float) t);
                }, null);
            }
            case ASK -> driver = Motion.run(kit.context, Motion.STATE, false, t -> {
                if (leaving) return;
                layer.progress = (float) t;
                body.setAlpha((float) t);
                body.setScaleX((float) (.95 + .05 * t));
                body.setScaleY((float) (.95 + .05 * t));
                layer.invalidate();
            }, null);
        }
        body.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED);
    }

    /** What lies below moves back a little while a page covers it. */
    private void recede(float t) {
        int at = host.indexOfChild(layer);
        if (at > 0) host.getChildAt(at - 1).setTranslationX(-kit.dp(18) * t);
    }

    void dismiss() { leave(0); }

    private void leave(double speed) {
        if (!showing || leaving) return;
        leaving = true;
        forget();
        Halt.settle(host);
        back.remove();
        View focus = body.findFocus();
        if (focus instanceof EditText) Keys.close(body);
        // What is on its way out can still be seen, but takes no keys and no accessibility actions.
        layer.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        if (focus != null) focus.clearFocus();
        layer.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        // A departing layer can still obscure a control. Restore the next layer only after removal.
        float shade = layer.progress;
        takeOver();
        switch (spec.kind) {
            case SHEET -> {
                if (!Motion.on(kit.context) || body.getHeight() == 0) { finish(); break; }
                float from = body.getTranslationY();
                if (speed > 400) { spring.to(body.getHeight(), speed, this::finish); break; }
                driver = Motion.run(kit.context, Motion.SHEET_OUT, true, t -> {
                    body.setTranslationY((float) (from + (body.getHeight() - from) * t));
                    layer.invalidate();
                }, this::finish);
            }
            case PAGE -> {
                float from = body.getTranslationX(), alpha = body.getAlpha();
                driver = Motion.run(kit.context, Motion.PAGE_OUT, true, t -> {
                    body.setTranslationX((float) (from + (kit.dp(56) - from) * t));
                    body.setAlpha((float) (alpha * (1 - t)));
                    recede((float) (1 - t));
                }, this::finish);
            }
            case ASK -> {
                float alpha = body.getAlpha();
                driver = Motion.run(kit.context, Motion.PRESS, true, t -> {
                    layer.progress = (float) (shade * (1 - t));
                    body.setAlpha((float) (alpha * (1 - t)));
                    layer.invalidate();
                }, this::finish);
            }
        }
        settle();
    }

    private void settle() {
        Runnable done = dismissed;
        dismissed = null;
        if (done != null) done.run();
    }

    /** Light status icons while something dark covers the whole screen. */
    static void icons(ComponentActivity app, Kit kit, boolean night) {
        var bars = androidx.core.view.WindowCompat.getInsetsController(app.getWindow(), app.getWindow().getDecorView());
        bars.setAppearanceLightStatusBars(!night && !kit.p.dark);
        bars.setAppearanceLightNavigationBars(!night && !kit.p.dark);
    }

    /** The line with Stop is as dark as a player, so what stands on top of it changes its color as well. */
    static void shade(ComponentActivity app, Kit kit, boolean dark) {
        Panel top = top();
        icons(app, kit, dark || Halt.shows(app) || top != null && top.spec.tint != null);
    }

    static boolean layer(View view) { return view instanceof Layer; }

    /** A line of a menu that closes waits for nothing any more. */
    private void forget() { if (spec.app instanceof MainActivity main) main.drop(spec.waits); }

    void finish() {
        if (!showing) return;
        forget();
        spring.stop();
        recede(0);
        showing = false;
        leaving = true;
        back.remove();
        boolean last = open.indexOf(this) == open.size() - 1;
        open.remove(this);
        if (bared == this) { bared = null; taken = 0; }
        host.removeView(layer);
        if (spec.tint != null) shade(spec.app, kit, false);
        restore(host);
        Halt.settle(host);
        if (before != null && front(before) && before.isShown()) before.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED);
        settle();
        if (!open.isEmpty()) {
            Runnable next = last ? open.get(open.size() - 1).uncovered : null;
            if (next != null) next.run();
            return;
        }
        List<Runnable> now = new ArrayList<>(waiting);
        waiting.clear();
        now.forEach(Runnable::run);
    }

    /**
     * Gives keys and screen readers back to what is in front now: the highest panel that stays, or else the page. A
     * panel on its way out and a short message above don't count, wherever they lie.
     */
    private static void restore(ViewGroup host) {
        for (int i = host.getChildCount() - 1; i >= 0; i--) {
            View one = host.getChildAt(i);
            if (one instanceof Layer layer && layer.left()) continue;
            uncover(one);
            if (one instanceof Layer) return;
        }
    }

    private static void uncover(View under) {
        Cover old = covered.remove(under);
        if (old == null) return;
        under.setImportantForAccessibility(old.reading());
        if (under instanceof ViewGroup group && old.keys() >= 0) group.setDescendantFocusability(old.keys());
        View focus = old.focus().get();
        if (focus != null && focus.isAttachedToWindow() && focus.isShown() && under.getRootView().findFocus() == null) focus.requestFocus();
    }

    /** Whether a panel is open that doesn't leave. */
    static boolean up() {
        for (Panel panel : open) if (!panel.leaving) return true;
        return false;
    }

    /** Whether a view belongs to what is in front: the highest panel that stays, or the page when there is none. */
    static boolean front(View view) {
        if (!view.isAttachedToWindow()) return false;
        Layer mine = null, top = null;
        for (Object at = view; at instanceof View one && mine == null; at = one.getParent()) if (one instanceof Layer layer) mine = layer;
        for (Panel panel : open) if (!panel.leaving) top = panel.layer;
        return mine == top;
    }

    /**
     * Whether a view sits in a panel that is on its way out, on a page that isn't in front, or nowhere any more.
     * A service can still reach a button it found before, and what a button knows may belong to an account that is gone.
     * A panel that nobody saw yet and what lies below another panel take no press either, also not one that was made
     * just before. A button that only silences counts wherever it can be reached.
     */
    static boolean left(View view) {
        if (!view.isAttachedToWindow() || Stage.covered(view)) return true;
        boolean quiet = Grasp.silent(view);
        for (Object at = view; at instanceof View one; at = one.getParent()) {
            if (one instanceof Layer layer) return layer.left() || !quiet && (!layer.ready() || !front(view));
            if (one instanceof Grasp) return !quiet && up();
        }
        return false;
    }

    /** Services can ask for otherwise unimportant views. Keep the covered tree out of that traversal too. */
    static class Host extends FrameLayout {
        Host(android.content.Context context) { super(context); }

        private boolean covered() { return getImportantForAccessibility() == IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS; }

        @Override public void addChildrenForAccessibility(ArrayList<View> children) {
            if (!covered()) super.addChildrenForAccessibility(children);
        }

        @Override public boolean onRequestSendAccessibilityEvent(View child, android.view.accessibility.AccessibilityEvent event) {
            return !covered() && super.onRequestSendAccessibilityEvent(child, event);
        }
    }

    private final class Layer extends Host {
        boolean left() { return leaving; }
        boolean ready() { return seen; }

        /** The touch or the key that is down began before the panel could be seen, so it answers nothing here. */
        private boolean deaf, mute;
        /** It began on Stop, and that needs no reading. */
        private boolean stopping;
        /** It began beside a panel that could not be seen yet. Lifted there too, it closes the panel and does nothing else. */
        private boolean beside;

        @Override public boolean dispatchKeyEvent(android.view.KeyEvent event) {
            if (event.getAction() == android.view.KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) mute = !seen && !Grasp.silent(findFocus());
            return (leaving || mute) && !event.isSystem() || super.dispatchKeyEvent(event);
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            int what = event.getActionMasked();
            if (what == MotionEvent.ACTION_DOWN) {
                stopping = (!seen || meantForIt(event, Panel.this)) && Grasp.silent(this, event.getX(), event.getY());
                deaf = (!seen || meantForIt(event, Panel.this)) && !stopping;
                boolean aside = spec.kind != Kind.PAGE && body.getHeight() > 0 && outside(event.getX(), event.getY());
                boolean twice = aside && !stopping && repeats(event);
                deaf |= twice;
                beside = deaf && !twice && !leaving && aside;
            } else if (what == MotionEvent.ACTION_POINTER_DOWN || what == MotionEvent.ACTION_CANCEL) {
                beside = false;
            } else if (what == MotionEvent.ACTION_UP && beside) {
                beside = false;
                if (outside(event.getX(), event.getY())) cancel();
            }
            if (what == MotionEvent.ACTION_POINTER_DOWN && stopping) {
                // Another finger could be anywhere. Both let go.
                stopping = false;
                deaf = true;
                MotionEvent end = MotionEvent.obtain(event);
                end.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(end);
                end.recycle();
            }
            return deaf || super.dispatchTouchEvent(event);
        }

        /** Half way in is enough to see what it says. Without animations that is the very first frame. */
        @Override protected void dispatchDraw(Canvas canvas) {
            super.dispatchDraw(canvas);
            if (!seen && !leaving && body.getHeight() > 0)
                seen = spec.kind == Kind.SHEET ? body.getTranslationY() < body.getHeight() * .5f : body.getAlpha() >= .5f;
        }

        float progress;
        private float downX, downY;
        private boolean dragging;
        private VelocityTracker speed;
        private final int slop = ViewConfiguration.get(kit.context).getScaledTouchSlop();

        Layer() {
            super(kit.context);
            if (spec.title != null) ViewCompat.setAccessibilityPaneTitle(this, spec.title);
            setWillNotDraw(false);
            setClickable(true);
            ViewCompat.setOnApplyWindowInsetsListener(this, (view, insets) -> {
                var edges = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
                int keys = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom;
                int bottom = Math.max(edges.bottom, keys);
                if (spec.kind == Kind.SHEET) {
                    setPadding(edges.left, edges.top, edges.right, keys);
                    body.setPadding(0, 0, 0, keys > 0 ? 0 : edges.bottom);
                } else if (spec.kind == Kind.PAGE) {
                    boolean foot = spec.footer != null && keys == 0;
                    if (spec.footer != null) {
                        spec.footer.setVisibility(foot ? VISIBLE : GONE);
                        spec.footer.setPadding(0, 0, 0, edges.bottom);
                    }
                    body.setPadding(edges.left, edges.top, edges.right, foot ? 0 : bottom);
                }
                else setPadding(edges.left, edges.top, edges.right, bottom);
                return insets;
            });
        }

        @Override protected void onDraw(Canvas canvas) {
            if (spec.kind == Kind.PAGE) return;
            float t = progress;
            if (spec.kind == Kind.SHEET && body.getHeight() > 0) t *= 1 - Math.min(1, body.getTranslationY() / body.getHeight());
            canvas.drawColor(Palette.fade(kit.p.dark ? 0xb3000000 : 0x8a231a1d, Math.max(0, t)));
        }

        private boolean atTop(ViewGroup group, float x, float y) {
            for (int i = group.getChildCount() - 1; i >= 0; i--) {
                View child = group.getChildAt(i);
                if (child.getVisibility() != VISIBLE || x < child.getLeft() || x >= child.getRight() || y < child.getTop() || y >= child.getBottom()) continue;
                if (child instanceof SeekBar || child.canScrollVertically(-1)) return false;
                if (child instanceof ViewGroup inner)
                    return atTop(inner, x - child.getLeft() + child.getScrollX(), y - child.getTop() + child.getScrollY());
                return true;
            }
            return true;
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent event) {
            if (spec.kind != Kind.SHEET || leaving) return leaving;
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                downX = event.getX();
                downY = event.getY();
                dragging = false;
                if (speed != null) speed.recycle();
                speed = VelocityTracker.obtain();
                speed.addMovement(event);
                // Catching a moving sheet stops it under the finger.
                if (spring.running() && downY > body.getTop() + body.getTranslationY()) { spring.stop(); downY -= body.getTranslationY(); dragging = true; return true; }
            } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE && speed != null) {
                speed.addMovement(event);
                float dy = event.getY() - downY;
                if (dy > slop && dy > Math.abs(event.getX() - downX) * 1.4f && downY >= body.getTop()
                        && atTop(body, downX - body.getLeft(), downY - body.getTop())) {
                    dragging = true;
                    downY = event.getY();
                    return true;
                }
            }
            return false;
        }

        @android.annotation.SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent event) {
            if (leaving || spec.kind == Kind.PAGE) return true;
            if (speed != null) speed.addMovement(event);
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> { downX = event.getX(); downY = event.getY(); }
                case MotionEvent.ACTION_MOVE -> {
                    if (dragging) spring.snap(Math.max(0, event.getY() - downY));
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        dragging = false;
                        speed.computeCurrentVelocity(1000);
                        float v = speed.getYVelocity();
                        boolean close = event.getActionMasked() == MotionEvent.ACTION_UP
                            && (v > 1100 || v > -300 && body.getTranslationY() > body.getHeight() * .38f);
                        if (close) {
                            if (!fixed && spec.cancelled != null) spec.cancelled.run();
                            if (!fixed) leave(v);
                            if (!leaving) spring.to(0, v, null);
                        } else spring.to(0, v, null);
                    } else if (event.getActionMasked() == MotionEvent.ACTION_UP && outside(downX, downY) && outside(event.getX(), event.getY())) cancel();
                }
                default -> { }
            }
            return true;
        }

        /** The second press of a double tap on the button that opened this. */
        private boolean repeats(MotionEvent event) {
            if (opener.isEmpty() || event.getEventTime() - opened > ViewConfiguration.getDoubleTapTimeout()) return false;
            int[] at = new int[2];
            getLocationInWindow(at);
            return opener.contains(at[0] + (int) event.getX(), at[1] + (int) event.getY());
        }

        private boolean outside(float x, float y) {
            return x < body.getLeft() || x > body.getRight() || y < body.getTop() || y > body.getBottom();
        }
    }
}
