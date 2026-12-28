package applet;

import org.json.JSONObject;

/**
 * A like or a restack, as Substack last said it. This applet sends neither: the page's own controls haven't been
 * seen to name the item they act on, so the person chooses on Substack.
 */
enum Reaction {
    LIKE("liked", "likes"),
    RESTACK("restacked", "restacks");

    private final String field;
    final String count;

    Reaction(String field, String count) {
        this.field = field;
        this.count = count;
    }

    /** Null when Substack didn't say. */
    Boolean on(JSONObject row) { return row.has(field) ? row.optBoolean(field) : null; }

    /** The post or note a row opens, by its own number. Null for anything else. */
    static String key(String target) {
        if (target == null) return null;
        java.util.regex.Matcher note = java.util.regex.Pattern.compile("/note/(c-\\d{1,18})(?:[/?#]|$)").matcher(target);
        if (note.find()) return note.group(1);
        java.util.regex.Matcher post = java.util.regex.Pattern.compile("^/(?:home|inbox)/post/(?:p-)?(\\d{1,18})(?:[/?#]|$)").matcher(target);
        return post.find() ? "p-" + post.group(1) : null;
    }
}
