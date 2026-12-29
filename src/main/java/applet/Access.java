package applet;

import org.json.JSONObject;

/**
 * The one test for what everyone may see. Every path that saves, plays, downloads, names or exports a post asks here.
 * It takes Substack's literal word from one answer about the post and its own publication. Anything missing means no.
 */
final class Access {
    /** Kept with a record that passed. Records from before this test carry other marks, which no longer count. */
    static final String MARK = "openToAll";

    private Access() { }

    static boolean everyone(JSONObject post, JSONObject publication) {
        return post != null && everyone(post.opt("audience"), id(post, "publication_id"), publication);
    }

    static boolean everyone(Object audience, long place, JSONObject publication) {
        return "everyone".equals(audience) && place > 0 && publication != null && place == id(publication, "id")
            && Boolean.FALSE.equals(publication.opt("invite_only"));
    }

    /** What the page reader found out about a post, by the same rules. */
    static boolean everyone(JSONObject about) {
        return about != null && Boolean.TRUE.equals(about.opt("everyone")) && !about.optBoolean("paid");
    }

    static boolean marked(JSONObject kept) { return Boolean.TRUE.equals(kept.opt(MARK)); }

    /** A real number, or nothing. Two missing ones never match. */
    static long id(JSONObject from, String name) {
        Object id = from.opt(name);
        return id instanceof Integer || id instanceof Long ? Math.max(0, ((Number) id).longValue()) : 0;
    }
}
