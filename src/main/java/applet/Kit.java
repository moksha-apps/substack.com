package applet;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.core.view.ViewCompat;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** Shared parts for every screen: text, rows, bars, buttons, fields and messages. Needs only a Context and colors. */
final class Kit {
    enum Look { FILLED, OUTLINED, PLAIN, QUIET, DANGER, GOLD }

    final Context context;
    final Palette p;

    Kit(Context context, Palette palette) {
        this.context = context;
        p = palette;
    }

    int dp(double value) { return (int) Math.round(value * context.getResources().getDisplayMetrics().density); }

    Typeface face(int weight) {
        if (p.warm) return Fonts.display(context, weight);
        return weight == 700 ? Typeface.DEFAULT_BOLD : weight == 500 ? Typeface.create("sans-serif-medium", Typeface.NORMAL) : Typeface.DEFAULT;
    }

    Typeface mono() { return p.warm ? Fonts.mono(context) : Typeface.MONOSPACE; }

    /** Whether the person reads at a size where words no longer fit beside a button. */
    boolean large() { return context.getResources().getConfiguration().fontScale > 1.3f; }

    /** One more line for the same words at a large size. */
    TextView roomy(TextView label, int lines) { return clamp(label, large() ? lines + 1 : lines); }

    /** Words with a button after them, or below them at a large size. */
    LinearLayout beside(View words, View button) {
        LinearLayout group = large() ? column() : row();
        group.addView(words, new LinearLayout.LayoutParams(large() ? -1 : 0, -2, large() ? 0 : 1));
        group.addView(button, new LinearLayout.LayoutParams(-2, -2));
        return group;
    }

    LinearLayout column() {
        LinearLayout group = new LinearLayout(context);
        group.setOrientation(LinearLayout.VERTICAL);
        return group;
    }

    LinearLayout row() {
        LinearLayout group = new LinearLayout(context);
        group.setGravity(Gravity.CENTER_VERTICAL);
        return group;
    }

    /** Labels under icons and beside counts stop growing at `most`, so a full row still fits. */
    <T extends TextView> T capped(T view, float sp, float most) {
        view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, sp * Math.min(most, context.getResources().getConfiguration().fontScale));
        return view;
    }

    TextView text(CharSequence value, float sp, int weight, int color) {
        return dress(new TextView(context), value, sp, weight, color);
    }

    private TextView dress(TextView label, CharSequence value, float sp, int weight, int color) {
        label.setText(value);
        label.setTextSize(sp);
        label.setTextColor(color);
        label.setTypeface(face(weight));
        label.setIncludeFontPadding(false);
        return label;
    }

    TextView body(CharSequence value) {
        TextView label = text(value, 15, 400, p.ink);
        label.setLineSpacing(0, 1.32f);
        return label;
    }

    TextView note(CharSequence value) {
        TextView label = text(value, 13, 400, p.muted);
        label.setLineSpacing(0, 1.28f);
        return label;
    }

    TextView title(CharSequence value) {
        TextView label = text(value, 22, 700, p.heading);
        label.setLetterSpacing(-.02f);
        ViewCompat.setAccessibilityHeading(label, true);
        return label;
    }

    /** Small capitals in the mono face above a group. */
    TextView eyebrow(CharSequence value) {
        TextView label = text(value, 11, 400, p.red);
        label.setTypeface(mono());
        label.setAllCaps(true);
        label.setLetterSpacing(.08f);
        label.setPadding(dp(16), dp(20), dp(16), dp(8));
        ViewCompat.setAccessibilityHeading(label, true);
        return label;
    }

    TextView mono(CharSequence value, int color) {
        TextView label = text(value, 12, 400, color);
        label.setTypeface(mono());
        return label;
    }

    static TextView clamp(TextView label, int lines) {
        label.setMaxLines(lines);
        label.setEllipsize(TextUtils.TruncateAt.END);
        return label;
    }

    GradientDrawable shape(int fill, double radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    GradientDrawable outline(int fill, int stroke, double radius) {
        GradientDrawable shape = shape(fill, radius);
        shape.setStroke(Math.max(1, dp(1)), stroke);
        return shape;
    }

    /** Pressed, focused and resting states for anything that can be tapped. */
    Drawable touch(Drawable content, double radius) {
        StateListDrawable focus = new StateListDrawable();
        GradientDrawable ring = shape(Color.TRANSPARENT, radius);
        ring.setStroke(dp(2), p.accent);
        focus.addState(new int[]{android.R.attr.state_focused}, ring);
        focus.addState(new int[0], new android.graphics.drawable.ColorDrawable(0));
        Drawable base = content == null ? focus : new android.graphics.drawable.LayerDrawable(new Drawable[]{content, focus});
        return new RippleDrawable(ColorStateList.valueOf(Palette.fade(p.ink, .10f)), base, shape(Color.WHITE, radius));
    }

    <T extends View> T tap(T view, Runnable action) {
        view.setFocusable(true);
        view.setBackground(touch(view.getBackground(), 0));
        view.setOnClickListener(v -> { if (!Panel.left(v)) action.run(); });
        return view;
    }

    /**
     * Room for something that comes later. It is as tall as its first child, which is never seen, so nothing below moves
     * when the rest is filled in.
     */
    static final class Room extends android.widget.FrameLayout {
        Room(Context context, View sample) {
            super(context);
            sample.setVisibility(INVISIBLE);
            addView(sample);
        }

        @Override protected void onMeasure(int width, int height) {
            measureChildWithMargins(getChildAt(0), width, 0, MeasureSpec.UNSPECIFIED, 0);
            super.onMeasure(width, MeasureSpec.makeMeasureSpec(getChildAt(0).getMeasuredHeight(), MeasureSpec.EXACTLY));
        }
    }

    /** The name of one part of a page, with a button after it. */
    LinearLayout section(String title, View button) {
        LinearLayout head = row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(16), dp(8), dp(6), 0);
        TextView words = text(title, 16, 700, p.heading);
        ViewCompat.setAccessibilityHeading(words, true);
        head.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(button);
        return head;
    }

    /** Words that take the same height whatever they say, also in a script with taller letters. */
    static TextView level(TextView label, int lines) {
        clamp(label, lines).setMinLines(lines);
        if (android.os.Build.VERSION.SDK_INT >= 28) label.setFallbackLineSpacing(false);
        return label;
    }

    View hairline() {
        View line = new View(context);
        line.setBackgroundColor(p.line);
        line.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));
        return line;
    }

    View gap(int height) {
        View space = new View(context);
        space.setLayoutParams(new LinearLayout.LayoutParams(1, dp(height)));
        return space;
    }

    ImageView glyph(String name, int color, int size) {
        ImageView image = new ImageView(context);
        image.setImageDrawable(new Glyph(name, color, dp(size)));
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return image;
    }

    ImageButton icon(String name, String label, int color, Runnable action) {
        ImageButton key = new ImageButton(context);
        key.setContentDescription(label);
        key.setTooltipText(label);
        key.setImageDrawable(new Glyph(name, color, dp(24)));
        key.setScaleType(ImageView.ScaleType.CENTER);
        key.setBackground(touch(null, 3));
        key.setPadding(0, 0, 0, 0);
        key.setLayoutParams(new LinearLayout.LayoutParams(dp(48), dp(48)));
        key.setOnClickListener(v -> { if (!Panel.left(v)) action.run(); });
        return Motion.press(key);
    }

    TextView button(String label, Look look, Runnable action) { return button(label, null, look, false, action); }

    TextView button(String label, String icon, Look look, boolean small, Runnable action) {
        int color = switch (look) {
            case FILLED, DANGER -> p.dark && look == Look.DANGER ? 0xff601410 : p.onAccent;
            case GOLD -> 0xff2a1406;
            case QUIET -> p.muted;
            default -> p.accent;
        };
        TextView key = icon == null ? text(label, small ? 14 : 15, 700, color) : dress(new Centered(), label, small ? 14 : 15, 700, color);
        key.setGravity(icon == null ? Gravity.CENTER : Gravity.LEFT | Gravity.CENTER_VERTICAL);
        key.setMinHeight(dp(48));
        key.setPadding(dp(small ? 14 : 20), dp(6), dp(small ? 14 : 20), dp(6));
        Drawable back = switch (look) {
            case FILLED -> shape(p.accent, 3);
            case DANGER -> shape(p.red, 3);
            case OUTLINED -> outline(p.card, p.edge, 3);
            case GOLD -> gold();
            default -> null;
        };
        if (small) slim(key, touch(back, 3)); else key.setBackground(touch(back, 3));
        if (icon != null) {
            key.setCompoundDrawables(new Glyph(icon, color, dp(18)), null, null, null);
            key.setCompoundDrawablePadding(dp(8));
        }
        key.setFocusable(true);
        role(key, Button.class);
        key.setOnClickListener(v -> { if (!Panel.left(v)) action.run(); });
        return Motion.press(key);
    }

    /** Keeps an icon next to its words when the button is stretched. */
    private final class Centered extends TextView {
        Centered() { super(context); }

        @Override protected void onDraw(Canvas canvas) {
            float spare = getWidth() - getCompoundPaddingLeft() - getCompoundPaddingRight();
            android.text.Layout words = getLayout();
            if (words != null) for (int i = 0; i < words.getLineCount(); i++)
                spare = Math.min(spare, getWidth() - getCompoundPaddingLeft() - getCompoundPaddingRight() - words.getLineMax(i));
            canvas.save();
            canvas.translate(Math.max(0, spare / 2), 0);
            super.onDraw(canvas);
            canvas.restore();
        }
    }

    /** At most one per screen. */
    private Drawable gold() {
        GradientDrawable shape = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{0xfff7d98c, 0xffe8ba5c, 0xffd29a3c});
        shape.setCornerRadius(dp(3));
        shape.setStroke(dp(1), 0xffc99636);
        return shape;
    }

    /** Dims a control and keeps it readable to a screen reader as disabled. */
    static void enable(View view, boolean on) {
        view.setEnabled(on);
        view.setAlpha(on ? 1 : .45f);
    }

    /** The search key on the screen, or Enter on a real keyboard, which arrives without a name. */
    static boolean entered(int action, android.view.KeyEvent event) {
        return action == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH || action == android.view.inputmethod.EditorInfo.IME_NULL
            && event != null && event.getAction() == android.view.KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0;
    }

    static void role(View view, Class<?> type) {
        view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(type.getName());
            }
        });
    }

    /** Draws a small control inside a hit area that a finger can find. */
    void slim(TextView view, Drawable back) {
        int edge = dp(6), left = view.getPaddingLeft(), right = view.getPaddingRight();
        view.setBackground(new android.graphics.drawable.InsetDrawable(back, 0, edge, 0, edge));
        view.setMinWidth(dp(48));
        view.setPadding(left, edge + dp(6), right, edge + dp(6));
    }

    /** A chip opens a choice when it drops, otherwise it switches on and off. */
    TextView chip(String label, boolean on, boolean drop, Runnable action) {
        TextView chip = text(label, 14, on ? 700 : 500, on ? p.onAccent : p.ink);
        chip.setGravity(Gravity.CENTER);
        chip.setMinHeight(dp(48));
        chip.setPadding(dp(13), dp(6), dp(drop ? 9 : 13), dp(6));
        markChip(chip, on);
        if (drop) {
            chip.setCompoundDrawables(null, null, new Glyph("cd", on ? p.onAccent : p.muted, dp(15)), null);
            chip.setCompoundDrawablePadding(dp(5));
        }
        chip.setFocusable(true);
        role(chip, Button.class);
        chip.setOnClickListener(v -> { if (!Panel.left(v)) action.run(); });
        return Motion.press(chip);
    }

    /** Keep the focused chip and scroll position when the selected search scope changes. */
    void markChip(TextView chip, boolean on) {
        chip.setTypeface(face(on ? 700 : 500));
        chip.setTextColor(on ? p.onAccent : p.ink);
        slim(chip, touch(on ? shape(p.accent, 3) : outline(p.card, p.edge, 3), 3));
        chip.setSelected(on);
    }

    HorizontalScrollView chips(View... chips) {
        LinearLayout strip = row();
        strip.setPadding(dp(16), dp(2), dp(8), dp(2));
        for (View chip : chips) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.setMarginEnd(dp(8));
            strip.addView(chip, params);
        }
        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(strip);
        return scroll;
    }

    /** One list line. The trailing view may be null, a count, a chevron or a switch. */
    LinearLayout line(String icon, CharSequence label, CharSequence detail, View end, Runnable action) {
        return line(icon == null ? null : glyph(icon, p.muted, 21), label, detail, end, p.ink, action);
    }

    LinearLayout line(View start, CharSequence label, CharSequence detail, View end, int color, Runnable action) {
        LinearLayout line = row();
        line.setMinimumHeight(dp(52));
        line.setPadding(dp(16), dp(12), dp(16), dp(12));
        if (start != null) {
            LinearLayout.LayoutParams params = start.getLayoutParams() instanceof LinearLayout.LayoutParams given
                ? given : new LinearLayout.LayoutParams(-2, -2);
            params.setMarginEnd(dp(14));
            line.addView(start, params);
        }
        LinearLayout words = column();
        words.addView(clamp(text(label, 15, 500, color), large() ? 6 : 3));
        if (detail != null && detail.length() > 0) {
            TextView sub = note(detail);
            sub.setPadding(0, dp(3), 0, 0);
            words.addView(sub);
        }
        line.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        if (end != null) {
            LinearLayout.LayoutParams params = end.getLayoutParams() instanceof LinearLayout.LayoutParams given
                ? given : new LinearLayout.LayoutParams(-2, -2);
            params.setMarginStart(dp(12));
            line.addView(end, params);
        }
        line.setBackground(ruled(Color.TRANSPARENT));
        if (action != null) tap(line, action);
        return line;
    }

    /** A list line that ends in a button, or has it under its words at a large size. */
    LinearLayout offer(View start, CharSequence label, CharSequence detail, View button, Runnable action) {
        LinearLayout line = line(start, label, detail, large() ? null : button, p.ink, action);
        if (large()) {
            LinearLayout.LayoutParams under = new LinearLayout.LayoutParams(-2, -2);
            under.topMargin = dp(8);
            ((LinearLayout) line.getChildAt(start == null ? 0 : 1)).addView(button, under);
        }
        return line;
    }

    /** A background whose last pixel row is the hairline. */
    Drawable ruled(int fill) {
        int rule = p.line, thick = Math.max(1, dp(1));
        return new android.graphics.drawable.ColorDrawable(fill) {
            private final Paint paint = new Paint();
            @Override public void draw(Canvas canvas) {
                super.draw(canvas);
                paint.setColor(rule);
                canvas.drawRect(getBounds().left, getBounds().bottom - thick, getBounds().right, getBounds().bottom, paint);
            }
        };
    }

    View chevron() { return glyph("cr", p.muted, 17); }

    View count(int value) { return count(Integer.toString(value)); }

    /** A value and a chevron, as on lines that open another page. */
    View count(String value) { return count(mono(value, p.muted)); }

    /** The same with a value that may still change. */
    View count(TextView value) {
        LinearLayout end = row();
        end.addView(value);
        end.addView(gap(1), dp(6), 1);
        end.addView(chevron());
        return end;
    }

    LinearLayout toggle(String icon, CharSequence label, CharSequence detail, boolean on, Consumer<Boolean> change) {
        return toggle(icon, label, detail, on, () -> true, change);
    }

    /** One that may refuse. It says why itself, and the knob stays where it is. */
    LinearLayout toggle(String icon, CharSequence label, CharSequence detail, boolean on, java.util.function.BooleanSupplier may, Consumer<Boolean> change) {
        Toggle knob = new Toggle(on);
        knob.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout line = line(icon, label, detail, knob, () -> {
            if (!may.getAsBoolean()) return;
            knob.set(!knob.on);
            change.accept(knob.on);
        });
        line.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Switch.class.getName());
                info.setCheckable(true);
                info.setChecked(knob.on);
            }
        });
        return line;
    }

    /** Square corners, like every other control. The knob slides. */
    final class Toggle extends View {
        boolean on;
        private float at;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Toggle(boolean on) {
            super(context);
            this.on = on;
            at = on ? 1 : 0;
            setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(26)));
        }

        void set(boolean value) {
            on = value;
            float from = at;
            Motion.run(context, Motion.STATE, false, t -> {
                at = (float) (from + ((value ? 1 : 0) - from) * t);
                invalidate();
            }, null);
        }

        @Override protected void onDraw(Canvas canvas) {
            float r = dp(3), pad = dp(3), side = getHeight() - pad * 2;
            paint.setColor(mix(p.fog, p.accent, at));
            canvas.drawRoundRect(0, 0, getWidth(), getHeight(), r, r, paint);
            float x = pad + (getWidth() - pad * 2 - side) * at;
            paint.setColor(mix(p.dark ? p.muted : Color.WHITE, p.onAccent, at));
            canvas.drawRoundRect(x, pad, x + side, pad + side, r - 1, r - 1, paint);
        }
    }

    static int mix(int a, int b, float t) {
        return Color.argb((int) (Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * t),
            (int) (Color.red(a) + (Color.red(b) - Color.red(a)) * t),
            (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * t),
            (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t));
    }

    /** A radio dot or a check square. */
    View mark(boolean on, boolean many) {
        View mark = new View(context) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas canvas) {
                float w = getWidth(), inset = dp(1);
                paint.setStyle(on && many ? Paint.Style.FILL : Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1.6));
                paint.setColor(on ? p.accent : p.edge);
                float r = many ? dp(3) : w / 2;
                canvas.drawRoundRect(inset, inset, w - inset, w - inset, r, r, paint);
                if (!on) return;
                if (many) {
                    Glyph check = new Glyph("check", p.onAccent, dp(16));
                    canvas.translate((w - dp(16)) / 2f, (w - dp(16)) / 2f);
                    check.draw(canvas);
                } else {
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(w / 2, w / 2, dp(5), paint);
                }
            }
        };
        mark.setLayoutParams(new LinearLayout.LayoutParams(dp(21), dp(21)));
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return mark;
    }

    LinearLayout choice(CharSequence label, CharSequence detail, boolean on, boolean many, Runnable action) {
        LinearLayout line = line(mark(on, many), label, detail, null, p.ink, action);
        line.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName((many ? CheckBox.class : RadioButton.class).getName());
                info.setCheckable(true);
                info.setChecked(on);
            }
        });
        return line;
    }

    /** Boxed input. Callers keep the returned field; the box is its parent-free background. */
    <T extends EditText> T box(T field) {
        plain(field);
        StateListDrawable frame = new StateListDrawable();
        GradientDrawable on = shape(p.cream, 3);
        on.setStroke(dp(2), p.accent);
        frame.addState(new int[]{android.R.attr.state_focused}, on);
        frame.addState(new int[0], outline(p.card, p.edge, 3));
        field.setBackground(frame);
        field.setPadding(dp(13), dp(11), dp(13), dp(11));
        field.setTextSize(16);
        field.setMinHeight(dp(48));
        return field;
    }

    <T extends EditText> T plain(T field) {
        field.setBackground(null);
        field.setTypeface(face(400));
        field.setTextColor(p.ink);
        field.setHintTextColor(p.muted);
        field.setHighlightColor(Palette.fade(p.accent, .24f));
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            android.graphics.drawable.GradientDrawable caret = shape(p.accent, 1);
            caret.setSize(dp(2), dp(20));
            field.setTextCursorDrawable(caret);
        }
        return field;
    }

    static String initial(String name) {
        return name == null || name.isBlank() ? "·" : name.strip().substring(0, name.strip().offsetByCodePoints(0, 1)).toUpperCase(java.util.Locale.ROOT);
    }

    TextView avatar(String name, int size, boolean person) {
        TextView mark = text(initial(name), size * .4f, 700, p.accent);
        mark.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, dp(size * .4));
        mark.setGravity(Gravity.CENTER);
        mark.setBackground(shape(p.dark ? p.fog : p.peach, person ? size / 2d : 3));
        mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        mark.setLayoutParams(new LinearLayout.LayoutParams(dp(size), dp(size)));
        return mark;
    }

    /** Page header: back or avatar, title, then actions. */
    LinearLayout header(CharSequence title, Runnable back, View... actions) { return header("left", "Back", title, back, actions); }

    /** The header of a page that is closed rather than left. */
    LinearLayout closable(CharSequence title, Runnable close) { return header("x", "Close", title, close); }

    private LinearLayout header(String icon, String says, CharSequence title, Runnable back, View... actions) {
        LinearLayout bar = row();
        bar.setMinimumHeight(dp(56));
        bar.setPadding(dp(back == null ? 16 : 5), dp(4), dp(6), dp(4));
        bar.setBackground(ruled(p.paper));
        if (back != null) bar.addView(icon(icon, says, p.ink, back));
        TextView label = text(title, back == null ? 22 : 17, 700, p.heading);
        label.setLetterSpacing(-.015f);
        ViewCompat.setAccessibilityHeading(label, true);
        clamp(label, 2);
        label.setPadding(back == null ? 0 : dp(6), 0, dp(6), 0);
        bar.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        for (View action : actions) if (action != null) bar.addView(action);
        return bar;
    }

    /** A row of equal tools above the keyboard. */
    LinearLayout tools(View... keys) {
        LinearLayout bar = row();
        bar.setBackgroundColor(p.card);
        for (View key : keys) bar.addView(key, new LinearLayout.LayoutParams(0, dp(52), 1));
        LinearLayout whole = column();
        whole.addView(hairline());
        whole.addView(bar);
        return whole;
    }

    LinearLayout banner(String icon, CharSequence words, String action, Runnable tap) {
        LinearLayout banner = row();
        banner.setPadding(dp(16), dp(11), dp(action == null ? 16 : 6), dp(11));
        banner.setBackground(ruled(p.cream));
        LinearLayout.LayoutParams mark = new LinearLayout.LayoutParams(dp(19), dp(19));
        mark.setMarginEnd(dp(11));
        banner.addView(glyph(icon, p.red, 19), mark);
        TextView label = text(words, 13.5f, 400, p.soft);
        label.setLineSpacing(0, 1.25f);
        View key = action == null ? null : button(action, null, Look.PLAIN, true, tap);
        if (key == null || !large()) {
            banner.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
            if (key != null) banner.addView(key);
            return banner;
        }
        LinearLayout both = column();
        both.addView(label);
        both.addView(key, new LinearLayout.LayoutParams(-2, -2));
        banner.addView(both, new LinearLayout.LayoutParams(0, -2, 1));
        return banner;
    }

    /** Empty and failed pages share one quiet drawing, a title, a sentence and up to two ways on. */
    LinearLayout empty(boolean failed, String title, String detail, View... actions) {
        LinearLayout page = column();
        page.setPadding(dp(28), dp(44), dp(28), dp(60));
        ImageView art = new ImageView(context);
        art.setImageDrawable(new Vista(p, failed));
        art.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        page.addView(art, dp(120), dp(120));
        TextView head = text(title, 23, 700, p.heading);
        head.setLetterSpacing(-.02f);
        head.setPadding(0, dp(18), 0, 0);
        ViewCompat.setAccessibilityHeading(head, true);
        page.addView(head);
        if (detail != null) {
            TextView words = text(detail, 15, 400, p.muted);
            words.setLineSpacing(0, 1.3f);
            words.setPadding(0, dp(10), 0, dp(12));
            page.addView(words);
        }
        Wrap ways = new Wrap(context, dp(10));
        for (View action : actions) if (action != null) ways.addView(action);
        if (ways.getChildCount() > 0) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.topMargin = dp(10);
            page.addView(ways, params);
        }
        return page;
    }

    View skeleton(int rows, boolean circle, boolean cover) { return new Placeholders(rows, circle, cover, false); }

    View covers(int rows) { return new Placeholders(rows, true, false, true); }

    /** The anonymous loading rows measure and draw as one view, even when switching tabs quickly. */
    private final class Placeholders extends View {
        private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int rows, height;
        private final boolean circle, cover, wide;
        private final float density = context.getResources().getDisplayMetrics().density;

        Placeholders(int rows, boolean circle, boolean cover, boolean wide) {
            super(Kit.this.context);
            this.rows = rows;
            this.circle = circle;
            this.cover = cover;
            this.wide = wide;
            height = wide ? 290 : cover ? 102 : 79;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            Motion.breathe(this);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            setMeasuredDimension(getDefaultSize(dp(320), widthSpec), resolveSize(dp(height * rows), heightSpec));
        }

        @Override protected void onDraw(Canvas canvas) {
            float width = getWidth() / density;
            int saved = canvas.save();
            canvas.scale(density, density);
            if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) canvas.scale(-1, 1, width / 2, 0);
            for (int i = 0; i < rows && i * height < getHeight() / density; i++) {
                brush.setColor(p.fog);
                if (wide) {
                    canvas.drawRect(0, 0, width, 210, brush);
                    canvas.drawCircle(35, 241, 19, brush);
                    bar(canvas, 66, 222, width - 53, 12);
                    bar(canvas, 66, 243, Math.min(width - 16, 235), 10);
                } else {
                    float top = cover ? 16 : 14, start = circle ? 68 : 16, room = width - start - (cover ? 100 : 16);
                    if (circle) canvas.drawCircle(36, top + 20, 20, brush);
                    if (cover && width >= 176) canvas.drawRoundRect(width - 86, top, width - 16, top + 70, 3, 3, brush);
                    int variant = i % 3;
                    bar(canvas, start, top, start + room * (variant == 1 ? .38f : variant == 2 ? .61f : .52f), 12);
                    bar(canvas, start, top + 21, start + room * (variant == 1 ? .80f : variant == 2 ? .96f : .92f), 10);
                    bar(canvas, start, top + 40, start + room * (variant == 1 ? .71f : variant == 2 ? .40f : .64f), 10);
                    brush.setColor(p.line);
                    canvas.drawRect(0, height - 1, width, height, brush);
                }
                canvas.translate(0, height);
            }
            canvas.restoreToCount(saved);
        }

        private void bar(Canvas canvas, float left, float top, float right, float tall) {
            if (right > left) canvas.drawRoundRect(left, top, right, top + tall, 2, 2, brush);
        }
    }

    /** Text tabs with one mark that glides between them. */
    final class Tabs extends HorizontalScrollView {
        private final LinearLayout strip;
        private final Paint paint = new Paint();
        private float left = -1, right;
        private int selected = -1;
        private android.animation.ValueAnimator glide;

        Tabs(boolean equal, int current, IntConsumer choose, String... names) {
            super(context);
            setHorizontalScrollBarEnabled(false);
            setFillViewport(equal);
            setBackground(ruled(p.paper));
            strip = new LinearLayout(context) {
                @Override protected void dispatchDraw(Canvas canvas) {
                    super.dispatchDraw(canvas);
                    if (left < 0 && selected >= 0) place();
                    paint.setColor(p.accent);
                    canvas.drawRect(left, getHeight() - dp(2), right, getHeight(), paint);
                }
            };
            if (!equal) strip.setPadding(dp(6), 0, dp(6), 0);
            for (int i = 0; i < names.length; i++) {
                int index = i;
                TextView tab = text(names[i], 14.5f, 500, p.muted);
                tab.setGravity(Gravity.CENTER);
                tab.setMinHeight(dp(48));
                tab.setPadding(dp(equal ? 4 : 11), dp(8), dp(equal ? 4 : 11), dp(8));
                tab.setBackground(touch(null, 0));
                tab.setFocusable(true);
                tab.setOnClickListener(v -> { if (Panel.left(v)) return; select(index, true); choose.accept(index); });
                tab.setMaxLines(1);
                tab.setEllipsize(android.text.TextUtils.TruncateAt.END);
                strip.addView(tab, new LinearLayout.LayoutParams(-2, -1, equal ? 1 : 0));
            }
            addView(strip, equal ? -1 : -2, -2);
            select(current, false);
        }

        TextView tab(int index) { return (TextView) strip.getChildAt(index); }

        void rename(int index, String name) {
            tab(index).setText(name);
            select(selected, false);
        }

        private void place() {
            View tab = strip.getChildAt(selected);
            left = tab.getLeft() + dp(6);
            right = tab.getRight() - dp(6);
        }

        void select(int index, boolean moving) {
            for (int i = 0; i < strip.getChildCount(); i++) {
                TextView tab = tab(i);
                tab.setSelected(i == index);
                tab.setTextColor(i == index ? p.accent : p.muted);
                tab.setTypeface(face(i == index ? 700 : 500));
            }
            selected = index;
            if (glide != null) glide.cancel();
            if (index < 0) { left = right = 0; return; }
            if (!moving || left < 0) {
                left = -1;
                post(() -> {
                    if (selected != index) return;
                    View tab = strip.getChildAt(index);
                    if (tab.getRight() > getWidth()) scrollTo(tab.getLeft() - dp(24), 0);
                    place();
                    strip.invalidate();
                });
                return;
            }
            float a = left, b = right;
            View tab = strip.getChildAt(index);
            smoothScrollTo(tab.getLeft() - (getWidth() - tab.getWidth()) / 2, 0);
            glide = Motion.run(context, Motion.STATE + 40, false, t -> {
                left = (float) (a + (tab.getLeft() + dp(6) - a) * t);
                right = (float) (b + (tab.getRight() - dp(6) - b) * t);
                strip.invalidate();
            }, null);
        }
    }

    Tabs tabs(boolean equal, int current, IntConsumer choose, String... names) { return new Tabs(equal, current, choose, names); }

    /** Opens something that scrolls where an earlier one stood. */
    static void scrolled(View scroll, int x, int y) {
        scroll.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                v.removeOnLayoutChangeListener(this);
                v.scrollTo(x, y);
            }
        });
    }

    ScrollView scroll(View content) {
        ScrollView scroll = new ScrollView(context);
        scroll.setClipToPadding(false);
        scroll.addView(content, new ViewGroup.LayoutParams(-1, -2));
        return scroll;
    }
}
