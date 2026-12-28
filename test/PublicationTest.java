package applet;

import java.util.Locale;

public final class PublicationTest {
    public static void main(String[] args) {
        if (!PublicationTest.class.desiredAssertionStatus()) throw new AssertionError("Enable assertions");
        Locale.setDefault(Locale.forLanguageTag("tr-TR"));
        Publication hosted = Publication.from("https://INK.substack.com/p/post-1");
        assert hosted.hosted && hosted.home.equals("https://ink.substack.com/");
        assert hosted.search(" A&B / ? ").equals("https://ink.substack.com/archive?sort=search&search=A%26B%20%2F%20%3F");
        assert hosted.search(" ") == null && hosted.search("x".repeat(121)) == null;
        Publication custom = Publication.from("https://example.org/");
        assert !custom.hosted && custom.search("test") == null;
        assert custom.returnTitle("  ").equals("Back to example.org");
        assert hosted.returnTitle("An\narticle\u202E title").equals("Back to An article title");
        assert custom.returnTitle("🌿".repeat(100)).equals("Back to " + "🌿".repeat(89) + "…");
        assert !Publication.from("https://ink.substack.com.example.org/").hosted;
        for (String url : new String[]{"https://substack.com/","https://www.substack.com/",
                "http://ink.substack.com/","https://user@ink.substack.com/","https://ink.substack.com:8443/",
                "https://ink.substack.com/p/post?token=private","https://ink.substack.com/p/..",
                "https://ink.substack.com/p/a#anchor","https://ink.substack.com/chat/2"}) {
            assert Publication.from(url) == null;
        }
        System.out.println("Publication checks passed");
    }
}
