package applet;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.core.view.ViewCompat;

/** Public first-use content. The caller supplies navigation, never a session or account. */
final class WelcomeView extends ScrollView {
    private final boolean warm;

    WelcomeView(Context context, boolean warm, int paper, int surface, int ink, int muted, int accent,
                Runnable signIn, Runnable explore, String other, Runnable goBack) {
        super(context);
        this.warm = warm;
        setFillViewport(true);
        setBackgroundColor(paper);
        LinearLayout page = column();
        page.addView(new Horizon(context), new LinearLayout.LayoutParams(-1, -2));
        LinearLayout copy = column();
        copy.setPadding(dp(20), dp(24), dp(20), dp(16));
        TextView label = label("MOKSHA · SUBSTACK.COM", 12, accent, Typeface.MONOSPACE);
        label.setLetterSpacing(.08f);
        copy.addView(label);
        TextView heading = label(headline(ink, accent), 32, ink, Typeface.DEFAULT_BOLD);
        heading.setLineSpacing(0, 1.05f);
        heading.setPadding(0, dp(14), 0, dp(12));
        ViewCompat.setAccessibilityHeading(heading, true);
        copy.addView(heading);
        TextView description = label("Read, listen, reply and write. Sign in on Substack’s own page, or look around first.",
            16, muted, Typeface.DEFAULT);
        description.setLineSpacing(0, 1.25f);
        copy.addView(description);
        page.addView(copy, new LinearLayout.LayoutParams(-1, -2, 1));
        LinearLayout actions = column();
        actions.setBackgroundColor(surface);
        actions.setPadding(dp(16),dp(12),dp(16),dp(12));
        Button primary = action("Sign in on substack.com",signIn);
        primary.setBackground(shape(accent,warm ? 3 : 12));
        primary.setTextColor(paper);
        actions.addView(primary, -1, -2);
        Button secondary = action("Look around first",explore);
        GradientDrawable outline = shape(surface,warm ? 3 : 12);
        outline.setStroke(dp(1), muted);
        secondary.setBackground(outline);
        secondary.setTextColor(ink);
        LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(-1,-2);
        bounds.topMargin = dp(10);
        actions.addView(secondary,bounds);
        if (goBack != null) {
            Button back = action(other, goBack);
            back.setTextColor(accent);
            actions.addView(back, new LinearLayout.LayoutParams(-1, -2));
        }
        page.addView(actions);
        addView(page);
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private LinearLayout column() {
        LinearLayout group = new LinearLayout(getContext());
        group.setOrientation(LinearLayout.VERTICAL);
        return group;
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    // The second line carries the brand wine in the Moksha theme, so the greeting
    // reads as two beats. Classic themes keep one ink colour for a flatter look.
    private CharSequence headline(int ink, int accent) {
        String first = "Your letters,\n", second = "all in one place.";
        SpannableString text = new SpannableString(first + second);
        text.setSpan(new ForegroundColorSpan(warm ? accent : ink),
            first.length(), text.length(), Spanned.SPAN_INCLUSIVE_EXCLUSIVE);
        return text;
    }

    private TextView label(CharSequence value, int size, int color, Typeface face) {
        TextView label = new TextView(getContext());
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(color);
        if (warm) {
            if (face == Typeface.MONOSPACE) face = Fonts.mono(getContext());
            else face = Fonts.display(getContext(), face == Typeface.DEFAULT_BOLD ? 700 : 400);
        }
        label.setTypeface(face);
        label.setIncludeFontPadding(false);
        return label;
    }

    private Button action(String title, Runnable tap) {
        Button button = new Button(getContext(), null, android.R.attr.borderlessButtonStyle);
        button.setText(title);
        button.setTextSize(15);
        if (warm) button.setTypeface(Fonts.display(getContext(), 500));
        button.setAllCaps(false);
        button.setMinimumHeight(dp(48));
        button.setPadding(dp(10), dp(8), dp(10), dp(8));
        button.setOnClickListener(v -> tap.run());
        return button;
    }
}
