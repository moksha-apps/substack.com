package applet;

public final class DraftTextTest {
    public static void main(String[] args) {
        if (!DraftTextTest.class.desiredAssertionStatus()) throw new AssertionError("Enable assertions");
        assert DraftText.count(" ").equals("0 words · 0 min read");
        assert DraftText.count("One\nletter\u2003here").equals("3 words · 1 min read");
        assert DraftText.count("letter ".repeat(200)).equals("200 words · 1 min read");
        assert DraftText.count("letter ".repeat(201)).equals("201 words · 2 min read");
        assert DraftText.format("one\ntwo",1).equals("• one\n• two");
        assert DraftText.format("one\ntwo",2).equals("> one\n> two");
        assert DraftText.format("title",0).equals("## title");
        assert DraftText.format("link",5).equals("[link](https://)");
        assert DraftText.format("text",4).equals("**text**");
        System.out.println("Draft checks passed");
    }
}
