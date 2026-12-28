package applet;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Preserve the exact publication authority. Only hosted publications get Substack routes. */
final class Publication {
    final String host, home;
    final boolean hosted;

    private Publication(String host) {
        this.host = host;
        home = "https://" + host + "/";
        hosted = host.matches("[a-z0-9-]+\\.substack\\.com") && !host.equals("www.substack.com");
    }

    static Publication from(String source) {
        try {
            URI uri = URI.create(source);
            String host = uri.getHost();
            if (!"https".equals(uri.getScheme()) || host == null || !host.equals(uri.getRawAuthority())
                    || !host.contains(".") || host.endsWith(".") || host.equalsIgnoreCase("substack.com")
                    || host.equalsIgnoreCase("www.substack.com") || uri.getRawQuery() != null
                    || uri.getRawFragment() != null || !uri.getRawPath().matches("/(?:p/[a-zA-Z0-9_-][a-zA-Z0-9_.-]*)?")) return null;
            return new Publication(host.toLowerCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    /** A publication's front page, however its address ends. Anything else is null. */
    static Publication root(String url) {
        Publication pub = from(url.matches("https://[^/?#]+") ? url + "/" : url);
        return pub == null || url.contains("/p/") ? null : pub;
    }

    String returnTitle(String headline) {
        String title = headline.replaceAll("[\\p{Cc}\\p{Cf}\\s]+", " ").trim();
        if (title.codePointCount(0,title.length()) > 90)
            title = title.substring(0, title.offsetByCodePoints(0,89)) + "…";
        return "Back to " + (title.isEmpty() ? host : title);
    }

    String search(String query) {
        if (!hosted || query.isBlank() || query.length() > 120) return null;
        try {
            return home + "archive?sort=search&search=" +
                URLEncoder.encode(query.trim(), StandardCharsets.UTF_8.name()).replace("+","%20");
        } catch (java.io.UnsupportedEncodingException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
