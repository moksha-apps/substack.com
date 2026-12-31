package applet;

import java.util.Iterator;
import java.util.regex.Pattern;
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
    static final String MARK = "openToEveryone";

    /**
     * Whether everyone may see a post. Unknown means that the answer left something out, and conflict that it
     * contradicts itself. Only open opens anything.
     */
    enum Word { OPEN, CLOSED, CONFLICT, UNKNOWN }

    /** What one answer says about a post. The place is its publication's own record, or null when the answer has none it agrees on. */
    record Proof(Word word, JSONObject place) { }

    /** A recording's own id, or none and why not. */
    record Sound(String id, String why) { }

    private static final long LARGEST = (1L << 53) - 1;
    private static final Pattern UPLOAD = Pattern.compile("[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}");
    private static final String SOURCE = "https://api.substack.com/api/v1/audio/upload/";

    private Access() { }

    /**
     * Weighs every record of the post's own publication in one answer: the one beside the post and those its writers
     * list. They must all say the same.
     */
    static Proof prove(JSONObject post, JSONObject near) {
        long id = id(post, "publication_id");
        JSONObject place = near != null && id > 0 && id(near, "id") == id ? near : null;
        java.util.List<JSONObject> all = new java.util.ArrayList<>();
        if (place != null) all.add(place);
        JSONArray writers = post.optJSONArray("publishedBylines");
        for (int i = 0; id > 0 && writers != null && i < writers.length(); i++) {
            JSONObject writer = writers.optJSONObject(i);
            JSONArray places = writer == null ? null : writer.optJSONArray("publicationUsers");
            for (int j = 0; places != null && j < places.length(); j++) {
                JSONObject user = places.optJSONObject(j), one = user == null ? null : user.optJSONObject("publication");
                if (one == null || id(one, "id") != id) continue;
                if (place == null) place = one;
                all.add(one);
            }
        }
        Object audience = post.opt("audience");
        if (!agree(all)) return new Proof(word(audience, 0, 0, null) == Word.CLOSED ? Word.CLOSED : Word.CONFLICT, null);
        return new Proof(place == null ? word(audience, 0, 0, null) : word(audience, id, id, place.opt("invite_only")), place);
    }

    /** The word that decides must stand in both. A name or an address may be left out, but not differ. */
    private static boolean agree(java.util.List<JSONObject> all) {
        java.util.Set<Object> said = new java.util.HashSet<>();
        for (JSONObject one : all) said.add(one.opt("invite_only"));
        if (said.size() > 1) return false;
        for (String name : new String[]{"name", "subdomain", "custom_domain"}) {
            said.clear();
            for (JSONObject one : all) if (one.has(name)) said.add(one.opt(name));
            if (said.size() > 1) return false;
        }
        return true;
    }

    /** The recording of an episode. Its address and every id beside it must name the same one, and none may be a preview. */
    static Sound sound(JSONObject post) {
        JSONObject upload = post.optJSONObject("podcastUpload"), fields = post.optJSONObject("podcastFields");
        for (String name : new String[]{"is_editor_preview", "free_unlock_required", "should_send_free_preview"})
            if (Boolean.TRUE.equals(post.opt(name))) return new Sound("", "Substack offers only a preview of this episode.");
        if (stands(post, "podcast_preview_upload_id") || stands(post, "podcastPreviewUpload") || stands(fields, "free_podcast_url")
            || upload != null && Boolean.TRUE.equals(upload.opt("is_free_preview"))) return new Sound("", "Substack offers only a preview of this episode.");
        String found = "";
        if (stands(post, "podcast_url")) {
            String address = String.valueOf(post.opt("podcast_url"));
            if (!address.startsWith(SOURCE) || !address.endsWith("/src")) return new Sound("", ELSEWHERE);
            found = address.substring(SOURCE.length(), Math.max(SOURCE.length(), address.length() - 4));
            if (!UPLOAD.matcher(found).matches()) return new Sound("", "Substack named this recording in a way the applet can't read.");
        }
        for (Object id : new Object[]{post.opt("podcast_upload_id"), upload == null ? null : upload.opt("id")}) {
            if (id == null || id == JSONObject.NULL || "".equals(id)) continue;
            if (!found.isEmpty() && !found.equals(id)) return new Sound("", "Substack names two different recordings for this episode.");
            found = String.valueOf(id);
        }
        if (found.isEmpty()) return new Sound("", "Substack gave no recording for this episode.");
        if (upload != null && stands(upload, "post_id") && id(upload, "post_id") != id(post, "id"))
            return new Sound("", "Substack's recording belongs to another episode.");
        return UPLOAD.matcher(found).matches() ? new Sound(found, "") : new Sound("", "Substack named this recording in a way the applet can't read.");
    }

    static String source(String sound) { return SOURCE + sound + "/src"; }

    private static final String KEPT = "https://substackcdn.com/video_upload/post/";
    /** What a signed address may say, each once. The values are looked at in {@link #leads}. */
    private static final java.util.Map<String, Pattern> SIGNED = java.util.Map.of("post_id", Pattern.compile("[1-9][0-9]{0,23}"),
        "relation", Pattern.compile("podcast"), "Expires", Pattern.compile("[1-9][0-9]{9}"),
        "Key-Pair-Id", Pattern.compile("[A-Z0-9]{8,64}"), "Signature", Pattern.compile("[A-Za-z0-9_~-]{64,1024}"));

    /**
     * The one address to ask for a recording, exactly as Substack's answer gives it, or nothing. Its path names both the
     * post and the recording. Behind it stand five fields that open it for about a day: the same post, that it is the
     * episode itself and no preview, the end of that time, a key and a signature. One that differs in anything stands for
     * something else. Whoever has it can hear the recording, so it is for that single request and is never written down.
     */
    static String leads(int code, String next, String post, String sound, long now) {
        if (code < 301 || code > 308 || code > 303 && code < 307 || next == null) return "";
        if (!post.matches("[1-9][0-9]{0,23}") || !UPLOAD.matcher(sound).matches()) return "";
        String place = KEPT + post + "/" + sound + "/transcoded.mp3?";
        if (!next.startsWith(place)) return "";
        java.util.Map<String, String> said = new java.util.HashMap<>();
        for (String field : next.substring(place.length()).split("&", -1)) {
            int at = field.indexOf('=');
            Pattern form = at < 0 ? null : SIGNED.get(field.substring(0, at));
            String value = field.substring(at + 1);
            if (form == null || !form.matcher(value).matches() || said.put(field.substring(0, at), value) != null) return "";
        }
        return said.size() == SIGNED.size() && post.equals(said.get("post_id")) && Long.parseLong(said.get("Expires")) > now / 1000 ? next : "";
    }

    static final String ELSEWHERE = "Substack keeps this recording at an address the applet doesn't know.";

    private static boolean stands(JSONObject from, String name) {
        return from != null && !from.isNull(name) && !"".equals(from.opt(name));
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
        if (one.has("clash") && word != Word.CLOSED) word = Word.CONFLICT;
        if (word == Word.OPEN) {
            one.put("everyone", true);
            // The title and the name count only when this same answer gave them.
            if (one.optBoolean("titled")) one.put("openTitle", true);
            if (one.optBoolean("titled") && one.optBoolean("named")) one.put("openPub", true);
            if (one.has("recording") && !one.optBoolean("paid")) one.put("sound", one.optString("recording"));
        } else if (word != Word.UNKNOWN) one.put("withheld", true);
        // A recording that isn't open to everyone goes no further than this.
        for (String name : new String[]{"seat", "invited", "clash", "titled", "named", "recording"}) one.remove(name);
    }

    static boolean marked(JSONObject kept) { return Boolean.TRUE.equals(kept.opt(MARK)); }

    /** A real number, or nothing. Two missing ones never match. */
    static long id(JSONObject from, String name) {
        Object id = from.opt(name);
        long number = id instanceof Integer || id instanceof Long ? ((Number) id).longValue() : 0;
        return number > 0 && number <= LARGEST ? number : 0;
    }
}
