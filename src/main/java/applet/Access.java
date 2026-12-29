package applet;

import java.util.Iterator;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The one test for what everyone may see. Every path that saves, plays, downloads, names or exports a post asks here,
 * and the page reader passes on what Substack said without judging it. It takes Substack's literal word from one
 * answer about the post and its own publication. Anything missing means no.
 */
final class Access {
    /** Kept with a record that passed. Records from before this test carry other marks, which no longer count. */
    static final String MARK = "openToAll";

    /** Whether everyone may see a post. Unknown means that the answer left something out, which opens nothing. */
    enum Word { OPEN, CLOSED, UNKNOWN }

    private Access() { }

    static boolean everyone(JSONObject post, JSONObject publication) {
        return post != null && everyone(post.opt("audience"), id(post, "publication_id"), publication);
    }

    static boolean everyone(Object audience, long place, JSONObject publication) {
        return publication != null && word(audience, place, id(publication, "id"), publication.opt("invite_only")) == Word.OPEN;
    }

    /** The rule itself: who the post is for, where it belongs, which publication answered and whether that one is by invitation. */
    static Word word(Object audience, long place, long seat, Object invited) {
        if (audience instanceof String said && !said.isEmpty() && !said.equals("everyone")) return Word.CLOSED;
        if (place <= 0 || place != seat) return Word.UNKNOWN;
        if (Boolean.TRUE.equals(invited)) return Word.CLOSED;
        return "everyone".equals(audience) && Boolean.FALSE.equals(invited) ? Word.OPEN : Word.UNKNOWN;
    }

    /** What the page reader found out about a post, by the same rule. */
    static boolean everyone(JSONObject about) { return about != null && Boolean.TRUE.equals(about.opt("everyone")) && !about.optBoolean("paid"); }

    /** Judges what the page reader passed on, in the page itself and in every row, before anything else sees it. */
    static JSONObject judge(JSONObject page) {
        try { inside(page); }
        catch (JSONException impossible) { throw new AssertionError(impossible); }
        return page;
    }

    private static void inside(Object part) throws JSONException {
        if (part instanceof JSONArray all) { for (int i = 0; i < all.length(); i++) inside(all.opt(i)); return; }
        if (!(part instanceof JSONObject one)) return;
        for (Iterator<String> names = one.keys(); names.hasNext();) inside(one.opt(names.next()));
        // Only this test may say these.
        for (String name : new String[]{"everyone", "openTitle", "openPub", "sound", "withheld"}) one.remove(name);
        if (!one.has("audience") && !one.has("place") && !one.has("recording")) return;
        Word word = word(one.opt("audience"), id(one, "place"), id(one, "seat"), one.opt("invited"));
        if (word == Word.OPEN) {
            one.put("everyone", true);
            // The title and the name count only when this same answer gave them.
            if (one.optBoolean("titled")) one.put("openTitle", true);
            if (one.optBoolean("titled") && one.optBoolean("named")) one.put("openPub", true);
            if (one.has("recording")) one.put("sound", one.optString("recording"));
        } else if (word == Word.CLOSED) one.put("withheld", true);
        // A recording that isn't open to everyone goes no further than this.
        for (String name : new String[]{"seat", "invited", "titled", "named", "recording"}) one.remove(name);
    }

    static boolean marked(JSONObject kept) { return Boolean.TRUE.equals(kept.opt(MARK)); }

    /** A real number, or nothing. Two missing ones never match. */
    static long id(JSONObject from, String name) {
        Object id = from.opt(name);
        return id instanceof Integer || id instanceof Long ? Math.max(0, ((Number) id).longValue()) : 0;
    }
}
