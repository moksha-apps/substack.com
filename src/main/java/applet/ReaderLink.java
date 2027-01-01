package applet;

import android.net.Uri;
import java.util.List;

/** Links that the reader can honor without losing a filter, anchor or website action. */
final class ReaderLink {
    private ReaderLink() { }

    /** Returns the exact reader path, or null when only Substack can interpret the link. */
    static String route(Uri uri) {
        if (!"https".equals(uri.getScheme()) || !"substack.com".equals(uri.getEncodedAuthority())
                || uri.getFragment() != null) return null;
        String path = uri.getEncodedPath();
        if (path == null || path.isEmpty()) path = "/";
        if (path.length() > 1 && path.endsWith("/")) path = path.substring(0, path.length() - 1);
        path = Topics.plain(path);
        if (path.startsWith("/search/")) return search(uri, path.substring("/search/".length()));
        if (path.matches("/@[-a-zA-Z0-9_.]+/p-[1-9][0-9]{0,17}") && trackingOnly(uri))
            return "/home/post/" + path.substring(path.lastIndexOf('/') + 1);
        return trackingOnly(uri) && MainActivity.returnable(path) ? path : null;
    }

    /** Attribution parameters on shared links do not select an item. Unknown options may change access or content. */
    private static boolean tracking(String name) {
        return name.equals("r") || name.equals("triedRedirect") || name.matches("utm_(source|campaign|medium|content|term)");
    }

    static boolean trackingOnly(Uri uri) {
        for (String key : uri.getQueryParameterNames()) if (!tracking(key)) return false;
        return true;
    }

    private static String search(Uri uri, String encoded) {
        if (encoded.contains("/") || encoded.length() > 2160) return null;
        String words = Uri.decode(encoded);
        if (words.isBlank() || words.equals(".") || words.equals("..") || words.length() > 180
                || words.indexOf('\ufffd') >= 0 || words.chars().anyMatch(Character::isISOControl)) return null;
        for (String key : uri.getQueryParameterNames()) {
            if (tracking(key)) continue;
            if (!List.of("searching", "filter", "dateRange").contains(key) || uri.getQueryParameters(key).size() != 1)
                return null;
        }
        String scope = uri.getQueryParameter("searching");
        String filter = uri.getQueryParameter("filter");
        String date = uri.getQueryParameter("dateRange");
        String path = "/search/" + Uri.encode(words);
        if (scope != null) {
            if (!List.of("all_posts", "publication", "profile", "podcast").contains(scope)) return null;
            path += "?searching=" + scope;
        }
        if ((filter != null || date != null) && !"all_posts".equals(scope)) return null;
        if (filter != null && !"subscribed".equals(filter)) return null;
        if (date != null && !List.of("day", "week", "month", "year").contains(date)) return null;
        return path + (filter == null ? "" : "&filter=subscribed") + (date == null ? "" : "&dateRange=" + date);
    }
}
