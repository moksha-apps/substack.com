package applet;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Portable source for editing, inert text and ranges for Android to draw. */
final class DraftText {
    static final int LIMIT = 60000;
    /** One text has no more styles than this. It limits Android's span work for pasted, densely marked-up text. */
    static final int RANGES = 1200;
    private static final Pattern TOKEN = Pattern.compile("\\S+", Pattern.UNICODE_CHARACTER_CLASS);
    private static final Pattern INLINE = Pattern.compile(
        "\\[([^\\[\\]\\n]{1,240})\\]\\((https?://[^\\s()]{1,2048})\\)"
        + "|(\\*{1,3})([^*\\n]+)\\3|~~([^~\\n]+)~~", Pattern.CASE_INSENSITIVE);
    /** A picture kept on this phone stands in the words as "[Picture 3f2a91c0: what it says under it]". */
    static final Pattern PICTURE = Pattern.compile("\\[Picture ([0-9a-f]{8})(?:: ([^\\[\\]\\n]{1,240}))?\\]");
    private static final String FENCE = "```";
    /** A line across the page stands in the words as a line of its own. */
    static final String DIVIDER = "---";
    private static final Pattern END_CODE = Pattern.compile("(?m)^```$");

    enum Style {
        H1("Heading 1"), H2("Heading 2"), H3("Heading 3"), BOLD("Bold"), ITALIC("Italic"),
        LINK("Link"), QUOTE("Quote"), BULLET("Bullets"), CODE("Code block"),
        STRIKE("Strikethrough");
        final String label;
        Style(String label) { this.label = label; }
    }

    record Range(Style style, int start, int end) {}
    record Preview(String text, List<Range> ranges) {
        String count() {
            Matcher matcher = TOKEN.matcher(text);
            int words = 0;
            while (matcher.find()) words++;
            return words + (words == 1 ? " word" : " words") + " · " + ((words + 199) / 200) + " min read";
        }
    }

    enum Mode {
        WEB("Web"), EMAIL("Email"), PHONE("Phone");
        final String label;
        Mode(String label) { this.label = label; }
    }

    record Article(String title, String subtitle, String body, String header, String footer) {
        static Article read(String key, Function<String, String> get) {
            return new Article(get.apply(key + "title"), get.apply(key + "subtitle"), get.apply(key + "body"),
                get.apply(key + "header"), get.apply(key + "footer"));
        }

        void write(String key, BiConsumer<String, String> put) {
            put.accept(key + "title", title);
            put.accept(key + "subtitle", subtitle);
            put.accept(key + "body", body);
            put.accept(key + "header", header);
            put.accept(key + "footer", footer);
        }

        boolean empty() {
            return title.isEmpty() && subtitle.isEmpty() && body.isEmpty() && header.isEmpty() && footer.isEmpty();
        }

        String heading() {
            return title.isBlank() ? "Untitled" : title.trim();
        }

        String headerFor(Mode mode) { return mode == Mode.EMAIL ? header : ""; }
        String footerFor(Mode mode) { return mode == Mode.EMAIL ? footer : ""; }

        Preview preview() { return render(plain(body)); }

        boolean pictured() { return PICTURE.matcher(body).find(); }
    }

    record Entry(int index, String title, long modified, String count, String search) {
        Entry(int index, Article article, long modified) {
            this(index, article, modified, article.preview());
        }

        private Entry(int index, Article article, long modified, Preview preview) {
            this(index, article.heading(), modified, preview.count(),
                String.join("\n", article.title, article.subtitle, preview.text, article.header, article.footer)
                    .toLowerCase(Locale.ROOT));
        }

        boolean matches(String query) {
            return search.contains(query.trim().toLowerCase(Locale.ROOT));
        }
    }

    static String count(String value) { return render(plain(value)).count(); }

    /** The words alone. Pictures aren't words, so they are neither counted nor found by a search. */
    static String plain(String value) { return String.join("\n", parts(PICTURE.matcher(value).replaceAll(""))); }

    /** The words between the dividers. In code the same three signs are words. */
    static List<String> parts(String source) {
        List<String> parts = new ArrayList<>();
        Matcher closing = END_CODE.matcher(source);
        int from = 0;
        for (int pos = 0; pos < source.length();) {
            int end = source.indexOf('\n', pos);
            if (end == -1) end = source.length();
            String line = source.substring(pos, end);
            if (line.equals(FENCE) && end < source.length() && closing.find(end + 1)) end = closing.end();
            else if (line.equals(DIVIDER)) {
                parts.add(source.substring(from, Math.max(from, pos - 1)));
                from = Math.min(source.length(), end + 1);
            }
            pos = end + 1;
        }
        parts.add(source.substring(from));
        return parts;
    }

    /** A divider after the line the cursor is in, and the cursor below it. */
    static Edit divided(String source, int at) {
        String before = at > 0 && source.charAt(at - 1) != '\n' ? "\n" : "";
        String text = before + DIVIDER + "\n";
        return new Edit(text, text.length());
    }

    /** The words to paste elsewhere, with a place marked where each picture goes. */
    static String portable(String value) {
        Matcher found = PICTURE.matcher(value);
        StringBuilder made = new StringBuilder();
        int from = 0;
        for (; found.find(); from = found.end())
            made.append(value, from, found.start()).append(found.group(2) == null ? "[Picture]" : "[Picture: " + found.group(2) + "]");
        return made.append(value, from, value.length()).toString();
    }

    static String picture(String id, String under) { return "[Picture " + id + (under.isBlank() ? "" : ": " + under.strip()) + "]"; }

    static String address(String input) {
        String url = input.trim();
        if (!url.contains(":")) url = "https://" + url;
        if (url.length() > 2048 || url.contains("(") || url.contains(")")) return null;
        try {
            URI link = URI.create(url);
            if (("https".equalsIgnoreCase(link.getScheme()) || "http".equalsIgnoreCase(link.getScheme()))
                    && link.getHost() != null && link.getRawUserInfo() == null && link.getPort() <= 65535) return url;
        } catch (IllegalArgumentException ignored) {}
        return null;
    }

    static boolean validLabel(String label) {
        return !label.isBlank() && label.length() <= 240 && !label.contains("[") && !label.contains("]")
            && !label.contains("\n") && !label.contains("\r");
    }

    record Edit(String replacement, int cursor) {
        boolean fits(int length, int selected) {
            return length + replacement.length() - selected <= LIMIT;
        }
    }

    /** Put blocks on their own lines and leave an insertion point inside empty pairs. */
    static Edit format(String source, int start, int end, Style style) {
        String selected = source.substring(start, end);
        String prefix = switch (style) {
            case H1 -> "# ";
            case H2 -> "## ";
            case H3 -> "### ";
            case BULLET -> "• ";
            case QUOTE -> "> ";
            case CODE -> FENCE + "\n";
            case BOLD -> "**";
            case ITALIC -> "*";
            case STRIKE -> "~~";
            case LINK -> throw new IllegalArgumentException("A link needs an address");
        };
        boolean emphasis = style == Style.BOLD || style == Style.ITALIC || style == Style.STRIKE;
        String before = !emphasis && start > 0 && source.charAt(start - 1) != '\n' ? "\n" : "";
        String after = !emphasis && end < source.length() && source.charAt(end) != '\n' ? "\n" : "";
        String replacement;
        if (style == Style.CODE) replacement = prefix + selected + "\n" + FENCE;
        else if (emphasis && !selected.isEmpty()) {
            String[] lines = selected.split("\n", -1);
            for (int i = 0; i < lines.length; i++) {
                if (!lines[i].isBlank()) lines[i] = prefix + lines[i] + prefix;
            }
            replacement = String.join("\n", lines);
        } else if (emphasis) replacement = prefix + prefix;
        else replacement = prefix + selected.replace("\n", "\n" + prefix);
        int cursor = before.length() + (selected.isEmpty() ? prefix.length() : replacement.length());
        return new Edit(before + replacement + after, cursor);
    }

    /** Numbers the lines from one. The numbers are words like any other, so they read the same everywhere. */
    static Edit numbered(String source, int start, int end) {
        String[] lines = source.substring(start, end).split("\n", -1);
        for (int i = 0; i < lines.length; i++) lines[i] = (i + 1) + ". " + lines[i];
        String before = start > 0 && source.charAt(start - 1) != '\n' ? "\n" : "";
        String after = end < source.length() && source.charAt(end) != '\n' ? "\n" : "";
        String text = before + String.join("\n", lines);
        return new Edit(text + after, text.length());
    }

    private final StringBuilder out = new StringBuilder();
    private final List<Range> ranges = new ArrayList<>();

    private void mark(Style style, int start) {
        if (out.length() > start && ranges.size() < RANGES) ranges.add(new Range(style, start, out.length()));
    }

    static Preview render(String source) {
        DraftText result = new DraftText();
        Matcher closing = END_CODE.matcher(source);
        Matcher inline = INLINE.matcher(source);
        for (int pos = 0; pos < source.length();) {
            int end = source.indexOf('\n', pos);
            if (end == -1) end = source.length();
            if (end - pos == 3 && source.startsWith(FENCE, pos) && end < source.length() && closing.find(end + 1)) {
                int start = result.out.length();
                result.out.append(source, end + 1, Math.max(end + 1, closing.start() - 1));
                result.mark(Style.CODE, start);
                end = closing.end();
            } else {
                result.line(source, pos, end, inline);
            }
            if (end < source.length()) result.out.append('\n');
            pos = end + 1;
        }
        return new Preview(result.out.toString(), result.ranges);
    }

    private void line(String source, int pos, int end, Matcher inline) {
        int start = out.length();
        Style block = null;
        if (source.startsWith("# ", pos)) { block = Style.H1; pos += 2; }
        else if (source.startsWith("## ", pos)) { block = Style.H2; pos += 3; }
        else if (source.startsWith("### ", pos)) { block = Style.H3; pos += 4; }
        else if (source.startsWith("> ", pos)) { block = Style.QUOTE; pos += 2; }
        else if (source.startsWith("• ", pos)) { block = Style.BULLET; pos += 2; }

        inline.region(pos, end);
        while (inline.find()) {
            out.append(source, pos, inline.start());
            int from = out.length();
            if (inline.group(1) != null) {
                if (validLabel(inline.group(1)) && address(inline.group(2)) != null) {
                    out.append(inline.group(1));
                    mark(Style.LINK, from);
                } else out.append(inline.group());
            } else if (inline.group(5) != null) {
                out.append(inline.group(5));
                mark(Style.STRIKE, from);
            } else {
                int stars = inline.group(3).length();
                out.append(inline.group(4));
                if (stars >= 2) mark(Style.BOLD, from);
                if (stars != 2) mark(Style.ITALIC, from);
            }
            pos = inline.end();
        }
        out.append(source, pos, end);
        if (block != null) mark(block, start);
    }
}
