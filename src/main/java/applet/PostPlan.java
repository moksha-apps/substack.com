package applet;

import org.json.JSONException;
import org.json.JSONObject;

/** What a post should be set to on Substack. It is written beside the article on this phone and set there by hand. */
record PostPlan(String summary, String address, String section, String tags, String comments, String time, String writers, String cover) {
    static final PostPlan NONE = new PostPlan("", "", "", "", "", "", "", "");

    static PostPlan read(String text) {
        if (text.isEmpty()) return NONE;
        try {
            JSONObject from = new JSONObject(text);
            String cover = from.optString("cover"), time = from.optString("time");
            return new PostPlan(from.optString("summary"), from.optString("address"), from.optString("section"), from.optString("tags"),
                from.optString("comments"), NotePlan.moment(time) == null ? "" : time, from.optString("writers"), cover.matches("[0-9a-f]{8}") ? cover : "");
        } catch (JSONException broken) { return NONE; }
    }

    /** Empty when nothing is set. */
    String write() { return equals(NONE) ? "" : whole().toString(); }

    /** Whether a stored record holds anything that writing it again would lose. */
    static boolean torn(String text) { return !text.isEmpty() && NotePlan.torn(text, read(text).whole()); }

    private JSONObject whole() {
        try {
            return new JSONObject().put("summary", summary).put("address", address).put("section", section).put("tags", tags)
                .put("comments", comments).put("time", time).put("writers", writers).put("cover", cover);
        } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
    }

    PostPlan time(String value) { return new PostPlan(summary, address, section, tags, comments, value, writers, cover); }
    PostPlan comments(String value) { return new PostPlan(summary, address, section, tags, value, time, writers, cover); }
    PostPlan writers(String value) { return new PostPlan(summary, address, section, tags, comments, time, value, cover); }
    PostPlan cover(String value) { return new PostPlan(summary, address, section, tags, comments, time, writers, value); }
    PostPlan words(String summary, String address, String section, String tags) {
        return new PostPlan(summary, address, section, tags, comments, time, writers, cover);
    }

    /** The end of a web address: small letters, digits and single dashes. */
    static String slug(String words) {
        return java.text.Normalizer.normalize(words, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "")
            .toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
    }
}
