package applet;

import android.graphics.Typeface;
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
    /** How many dividers get a view of their own. Each also parts the words in two. */
    private static final int DIVIDERS = 100;
    private final Reader reader;
    private final DraftText.Article article;
    private final MainActivity app;
    private final LinearLayout copy;
    private final Kit kit;
    private final ScrollView scroll;
    private Mode mode;
    private int dividers;

    ArticlePreview(MainActivity app, Reader reader, DraftText.Article article) {
        this.reader = reader;
        this.article = article;
        kit = reader.kit;
        this.app = app;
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
        LinearLayout panel = kit.column();
        Mode[] modes = Mode.values();
        panel.addView(kit.tabs(true, 0, at -> { select(modes[at]); Motion.fadeIn(copy); }, java.util.Arrays.stream(modes).map(m -> m.label).toArray(String[]::new)));
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        select(modes[0]);
        return panel;
    }

    private void select(Mode next) {
        if (mode == next) return;
        mode = next;
        copy.removeAllViews();
        dividers = 0;
        int inset = reader.dp(next == Mode.WEB ? 28 : 18);
        copy.setPadding(inset, reader.dp(12), inset, reader.dp(28));
        if (next == Mode.EMAIL) {
            copy.addView(kit.eyebrow("Subject"));
            add(article.heading(), 16, 700, kit.p.ink, 4);
            divider();
            if (!article.headerFor(next).isBlank()) add(article.headerFor(next), 15, 400, kit.p.muted, 0);
        }
        ViewCompat.setAccessibilityHeading(add(article.heading(), next == Mode.WEB ? 28 : 25, 700, kit.p.heading, 8), true);
        if (!article.subtitle().isBlank()) add(article.subtitle(), 17, 400, kit.p.muted, 8);
        String words = article.body();
        java.util.regex.Matcher pictures = DraftText.PICTURE.matcher(words);
        int from = 0;
        while (pictures.find()) {
            divided(words.substring(from, pictures.start()));
            picture(pictures.group(1), pictures.group(2));
            from = pictures.end();
        }
        divided(words.substring(from));
        if (!article.footerFor(next).isBlank()) {
            divider();
            add(article.footerFor(next), 15, 400, kit.p.muted, 0);
        }
        scroll.scrollTo(0, 0);
    }

    private void divided(String part) {
        java.util.List<String> parts = DraftText.parts(part);
        words(parts.get(0));
        for (int i = 1; i < parts.size(); i++) {
            if (dividers++ >= DIVIDERS) {
                rest(parts.subList(i, parts.size()));
                return;
            }
            divider();
            words(parts.get(i));
        }
    }

    /** The picture stands on its own line, so the breaks around it are not blank lines. */
    private static String trimmed(String part) { return part.replaceAll("\\A\\n+|\\n+\\z", ""); }

    private void words(String part) {
        String text = trimmed(part);
        if (!text.isBlank()) body(styled(DraftText.render(text)));
    }

    private void body(CharSequence text) { add(text, 17, 400, kit.p.ink, 20).setLineSpacing(0, 1.45f); }

    /** Words that each follow a divider, in one text. The dividers are drawn on empty lines of it. */
    private void rest(java.util.List<String> parts) {
        StringBuilder text = new StringBuilder();
        java.util.List<DraftText.Range> ranges = new java.util.ArrayList<>();
        java.util.Set<Integer> lines = new java.util.HashSet<>();
        for (String part : parts) {
            if (text.length() > 0) text.append('\n');
            lines.add(text.length());
            text.append('\u00a0');
            String words = trimmed(part);
            if (words.isBlank()) continue;
            int from = text.append('\n').length();
            DraftText.Preview made = DraftText.render(words);
            text.append(made.text());
            for (DraftText.Range range : made.ranges()) if (ranges.size() < DraftText.RANGES)
                ranges.add(new DraftText.Range(range.style(), from + range.start(), from + range.end()));
        }
        SpannableStringBuilder drawn = styled(new DraftText.Preview(text.toString(), ranges));
        android.graphics.Paint paint = new android.graphics.Paint();
        paint.setColor(kit.p.line);
        drawn.setSpan((LineBackgroundSpan) (canvas, own, left, right, top, baseline, bottom, all, start, end, line) -> {
            int middle = (top + bottom) / 2;
            if (lines.contains(start)) canvas.drawRect(left, middle, right, middle + kit.dp(1), paint);
        }, 0, drawn.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        body(drawn);
    }

    private void picture(String id, String under) {
        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(-1, -2);
        wide.topMargin = kit.dp(20);
        copy.addView(Pictures.view(kit, Pictures.file(app, String.valueOf(app.owner()), id), under == null ? "" : under), wide);
        if (under != null) add(under, 14, 400, kit.p.muted, 7);
    }

    private void divider() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, kit.dp(1));
        params.setMargins(0, kit.dp(16), 0, kit.dp(16));
        copy.addView(kit.hairline(), params);
    }

    private TextView add(CharSequence text, float size, int weight, int color, int gap) {
        TextView label = kit.text(text, size, weight, color);
        label.setPadding(0, kit.dp(gap), 0, 0);
        copy.addView(label);
        return label;
    }

    private SpannableStringBuilder styled(DraftText.Preview preview) {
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
                    text.setSpan(new BackgroundColorSpan(kit.p.fog), start, end, flags);
                }
                case STRIKE -> text.setSpan(new android.text.style.StrikethroughSpan(), start, end, flags);
                case LINK -> {
                    text.setSpan(new UnderlineSpan(), start, end, flags);
                    text.setSpan(new ForegroundColorSpan(reader.accent), start, end, flags);
                }
            }
        }
        return text;
    }
}
