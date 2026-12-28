package applet;

import java.util.Locale;
import static applet.DraftText.Style.*;
import static applet.DraftText.Mode.*;

public final class DraftTextTest {
    public static void main(String[] args) {
        if (!DraftTextTest.class.desiredAssertionStatus()) throw new AssertionError("Enable assertions");
        assert DraftText.count(" ").equals("0 words · 0 min read");
        assert DraftText.count("One\nletter\u2003here").equals("3 words · 1 min read");
        assert DraftText.count("letter ".repeat(200)).equals("200 words · 1 min read");
        assert DraftText.count("letter ".repeat(201)).equals("201 words · 2 min read");
        for (DraftText.Style style : DraftText.Style.values()) {
            if (style == LINK) continue;
            String source = "Chapter 🌱";
            DraftText.Edit edit = DraftText.format(source, 0, source.length(), style);
            DraftText.Preview result = DraftText.render(edit.replacement());
            assert result.text().equals(source) : style;
            assert result.ranges().equals(java.util.List.of(new DraftText.Range(style, 0, source.length()))) : style;
            DraftText.Edit empty = DraftText.format("", 0, 0, style);
            String inserted = new StringBuilder(empty.replacement()).insert(empty.cursor(), source).toString();
            assert DraftText.render(inserted).text().equals(source) : style;
        }
        assert DraftText.format("one\ntwo",0,7,BULLET).replacement().equals("• one\n• two");
        assert DraftText.format("one\ntwo",0,7,QUOTE).replacement().equals("> one\n> two");
        assert DraftText.format("title",0,5,H2).replacement().equals("## title");
        assert DraftText.format("text",0,4,BOLD).replacement().equals("**text**");
        assert DraftText.format("a word.",2,6,H1).replacement().equals("\n# word\n");
        assert DraftText.format("a word.",2,6,ITALIC).replacement().equals("*word*");
        String document = "## **Deep** water\n• First\n• Second\n> *Current*\n[Read more](https://example.org/path)\n"
            + "```\n**literal**\n> keep\n```\n尾";
        DraftText.Preview rendered = DraftText.render(document);
        assert rendered.text().equals("Deep water\nFirst\nSecond\nCurrent\nRead more\n**literal**\n> keep\n尾");
        assert rendered.ranges().size() == 8;
        assert rendered.count().equals("11 words · 1 min read") : rendered.count();
        for (DraftText.Range range : rendered.ranges()) {
            String text = rendered.text().substring(range.start(), range.end());
            assert switch (range.style()) {
                case BOLD -> text.equals("Deep");
                case H2 -> text.equals("Deep water");
                case QUOTE, ITALIC -> text.equals("Current");
                case LINK -> text.equals("Read more");
                case CODE -> text.equals("**literal**\n> keep");
                case BULLET -> text.equals("First") || text.equals("Second");
                default -> false;
            } : range;
        }
        for (String literal : new String[]{"```\nunfinished", "**missing", "[label](https://)",
                "[label](javascript:alert)", "[text](https://bob@example.org)", "<img src='https://example.org'>",
                "a < b & c > d", "[x](file:///tmp)", "[ ](https://example.org)"}) {
            assert DraftText.render(literal).text().equals(literal) : literal;
            assert DraftText.render(literal).ranges().isEmpty() : literal;
        }
        assert DraftText.address(" example.org/a ").equals("https://example.org/a");
        assert DraftText.address("http://example.org").equals("http://example.org");
        for (String bad : new String[]{"", "https://", "file:///tmp", "data:text/html", "https://x y",
                "https://x/a)", "https://user@example.org", "https://example.org:65536"}) {
            assert DraftText.address(bad) == null : bad;
        }
        assert !DraftText.validLabel("line\nbreak") && !DraftText.validLabel("]") && !DraftText.validLabel("a".repeat(241));
        assert DraftText.render("[".repeat(DraftText.LIMIT)).text().length() == DraftText.LIMIT;
        assert DraftText.render("• a\n".repeat(15000)).text().equals("a\n".repeat(15000));
        Locale.setDefault(Locale.forLanguageTag("tr-TR"));
        DraftText.Article article = new DraftText.Article("Private", "Subtitle", document, "Top line", "Goodbye");
        DraftText.Entry entry = new DraftText.Entry(4, article, 17);
        assert !article.empty() && entry.index() == 4 && entry.modified() == 17;
        assert entry.count().equals(rendered.count()) && entry.title().equals("Private");
        for (String query : new String[]{" ", "PRIVATE", "subtitle", " Deep Water ", "尾", "goodbye", "top line"}) {
            assert entry.matches(query) : query;
        }
        assert !entry.matches("https://example.org") && !entry.matches("absent");
        assert article.headerFor(EMAIL).equals("Top line") && article.footerFor(EMAIL).equals("Goodbye");
        for (DraftText.Mode mode : new DraftText.Mode[]{WEB, PHONE}) {
            assert article.headerFor(mode).isEmpty() && article.footerFor(mode).isEmpty();
        }
        assert new DraftText.Article("", "", "", "", "").empty();
        assert !new DraftText.Article("", "", "", "mail only", "").empty();
        assert new DraftText.Article("  ", "", "body", "", "").heading().equals("Untitled");
        var local = new java.util.HashMap<String, String>();
        local.put("title", "Earlier draft");
        local.put("body", "Legacy text");
        java.util.function.Function<String, String> read = key -> local.getOrDefault(key, "");
        DraftText.Article legacy = DraftText.Article.read("", read);
        assert legacy.body().equals("Legacy text") && legacy.header().isEmpty() && legacy.footer().isEmpty();
        article.write("draft-4-", local::put);
        article.write("draft-4-version-2-", local::put);
        legacy.write("draft-4-", local::put);
        assert DraftText.Article.read("draft-4-", read).equals(legacy);
        assert DraftText.Article.read("draft-4-version-2-", read).equals(article);
        assert DraftText.Article.read("", read).equals(legacy);
        assert DraftText.Article.read("draft-3-", read).empty();
        DraftText.Edit bold = DraftText.format("one", 0, 3, BOLD);
        assert bold.fits(DraftText.LIMIT - 4, 3) && !bold.fits(DraftText.LIMIT - 3, 3);
        String paragraphs = "First\n\nNext\n";
        assert DraftText.render(DraftText.format(paragraphs, 0, paragraphs.length(), BOLD).replacement()).text().equals(paragraphs);
        System.out.println("Draft checks passed");
    }
}
