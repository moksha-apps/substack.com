package applet;

import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.*;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import androidx.core.view.ViewCompat;
import static applet.DraftText.Mode;

/** A preview draws only this draft. Link labels have no click handlers or URL spans. */
final class ArticlePreview {
    private final Reader reader;
    private final DraftText.Article article;
    private final CharSequence body;
    private final LinearLayout tabs, copy;
    private final ScrollView scroll;
    private final int size;
    private final float leading;
    private final int surface;
    private Mode mode;

    ArticlePreview(MainActivity app, Reader reader, DraftText.Article article, int size, float leading, int surface) {
        this.reader = reader;
        this.article = article;
        this.size = size;
        this.leading = leading;
        this.surface = surface;
        body = styled(article.preview());
        tabs = reader.bar();
        scroll = new ScrollView(app);
        scroll.setBackgroundColor(reader.paper);
        copy = new LinearLayout(app) {
            @Override protected void onMeasure(int width, int height) {
                int limit = reader.dp(mode == Mode.PHONE ? 390 : mode == Mode.EMAIL ? 600 : 760);
                super.onMeasure(MeasureSpec.makeMeasureSpec(Math.min(MeasureSpec.getSize(width), limit),
                    MeasureSpec.EXACTLY), height);
            }
        };
        copy.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(copy, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_HORIZONTAL));
    }

    View view() {
        LinearLayout panel = reader.column();
        panel.setBackgroundColor(reader.paper);
        HorizontalScrollView choices = new HorizontalScrollView(tabs.getContext());
        choices.addView(tabs);
        panel.addView(choices);
        for (Mode option : Mode.values()) {
            Button tab = reader.button(option.label, () -> select(option));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
            params.setMarginEnd(reader.dp(8));
            tabs.addView(tab, params);
        }
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));
        select(Mode.PHONE);
        return panel;
    }

    private void select(Mode next) {
        if (mode == next) return;
        mode = next;
        for (int i = 0; i < tabs.getChildCount(); i++) {
            Button tab = (Button) tabs.getChildAt(i);
            boolean active = i == next.ordinal();
            tab.setSelected(active);
            tab.setTextColor(active ? reader.paper : reader.ink);
            GradientDrawable fill = new GradientDrawable();
            fill.setColor(active ? reader.accent : surface);
            fill.setCornerRadius(reader.dp(4));
            fill.setStroke(reader.dp(1), active ? reader.accent : reader.muted);
            tab.setBackground(fill);
        }
        copy.removeAllViews();
        int inset = reader.dp(next == Mode.WEB ? 28 : 18);
        copy.setPadding(inset, reader.dp(12), inset, reader.dp(28));
        boolean web = next == Mode.WEB;
        if (next == Mode.EMAIL) {
            add("SUBJECT", 12, reader.accent, Typeface.MONOSPACE, 0);
            add(article.heading(), 17, reader.ink, Typeface.DEFAULT_BOLD, 4);
            divider();
            if (!article.headerFor(next).isBlank()) add(article.headerFor(next), 15, reader.muted, Typeface.DEFAULT, 0);
        }
        TextView title = add(article.heading(), size + (web ? 12 : 8), reader.ink,
            web ? Typeface.create(Typeface.SERIF, Typeface.BOLD) : Typeface.DEFAULT_BOLD, 8);
        ViewCompat.setAccessibilityHeading(title, true);
        if (!article.subtitle().isBlank()) add(article.subtitle(), size - 1, reader.muted, Typeface.DEFAULT, 8);
        TextView text = add(body, size, reader.ink, web ? Typeface.SERIF : Typeface.DEFAULT, 20);
        text.setLineSpacing(0, leading);
        if (android.os.Build.VERSION.SDK_INT >= 29)
            text.setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE);
        if (!article.footerFor(next).isBlank()) {
            divider();
            add(article.footerFor(next), 15, reader.muted, Typeface.DEFAULT, 0);
        }
        scroll.scrollTo(0, 0);
    }

    private void divider() {
        View line = new View(copy.getContext());
        line.setBackgroundColor(reader.muted);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, reader.dp(1));
        params.setMargins(0, reader.dp(16), 0, reader.dp(16));
        copy.addView(line, params);
    }

    private TextView add(CharSequence text, int sp, int color, Typeface face, int gap) {
        TextView label = reader.text(text, sp, color, face);
        label.setPadding(0, reader.dp(gap), 0, 0);
        copy.addView(label);
        return label;
    }

    private CharSequence styled(DraftText.Preview preview) {
        SpannableStringBuilder text = new SpannableStringBuilder(preview.text());
        for (DraftText.Range range : preview.ranges()) {
            int start = range.start(), end = range.end(), flags = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
            switch (range.style()) {
                case H1, H2, H3 -> {
                    float scale = switch (range.style()) { case H1 -> 1.5f; case H2 -> 1.3f; default -> 1.15f; };
                    text.setSpan(new RelativeSizeSpan(scale), start, end, flags);
                    text.setSpan(new StyleSpan(Typeface.BOLD), start, end, flags);
                }
                case BOLD -> text.setSpan(new StyleSpan(Typeface.BOLD), start, end, flags);
                case ITALIC -> text.setSpan(new StyleSpan(Typeface.ITALIC), start, end, flags);
                case BULLET -> text.setSpan(new BulletSpan(reader.dp(8), reader.accent), start, end, flags);
                case QUOTE -> {
                    text.setSpan(new QuoteSpan(reader.accent), start, end, flags);
                    text.setSpan(new StyleSpan(Typeface.ITALIC), start, end, flags);
                }
                case CODE -> {
                    text.setSpan(new TypefaceSpan("monospace"), start, end, flags);
                    text.setSpan(new BackgroundColorSpan(surface), start, end, flags);
                }
                case LINK -> {
                    text.setSpan(new UnderlineSpan(), start, end, flags);
                    text.setSpan(new ForegroundColorSpan(reader.accent), start, end, flags);
                }
            }
        }
        return text;
    }
}
