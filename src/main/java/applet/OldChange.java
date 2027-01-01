package applet;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * A Like, restack or follow an earlier version sent and Substack never answered. The record is only shown. Nothing
 * here sends it again, looks it up or counts it as done.
 */
final class OldChange {
    private static final String WAITING = "pending", HIDDEN = "hidden";
    final String record, words, route;

    private OldChange(String record, String words, String route) {
        this.record = record;
        this.words = words;
        this.route = route;
    }

    private static SharedPreferences store(Context context, String owner) { return Prefs.of(context, "changes-" + owner); }

    /** The change this account hasn't put away, or null. */
    static OldChange of(Context context, String owner) {
        var all = store(context, owner).getAll();
        if (!(all.get(WAITING) instanceof String record) || record.equals(all.get(HIDDEN))) return null;
        String[] part = record.split("[:,]", 3);
        String key = part.length < 2 ? "" : part[1];
        boolean follow = part[0].endsWith("follow"), post = key.matches("p-[0-9]{1,24}"), note = key.matches("c-[0-9]{1,24}");
        String item = follow ? "@" + key : post ? "a post" : "a note";
        String words = !(follow ? key.matches("[-a-zA-Z0-9_.]{1,80}") : post || note) ? "your last change" : switch (part[0]) {
            case "like" -> "your Like of " + item;
            case "unlike" -> "taking back your Like of " + item;
            case "restack" -> "your restack of " + item;
            case "unrestack" -> "taking back your restack of " + item;
            case "follow" -> "your request to follow " + item;
            case "unfollow" -> "your request to unfollow " + item;
            default -> "your last change";
        };
        String kept = all.get("where") instanceof String where ? where : "";
        String own = follow ? "/@" + key : post ? "/home/post/" + key : "";
        // The page has to be the item's own. Another page would only mislead.
        String route = follow ? own : (MainActivity.isDetail(kept) && kept.replace("/post/p-", "/post/").endsWith("/" + key.replaceFirst("^p-", ""))) ? kept : own;
        return new OldChange(record, words, MainActivity.isDetail(route) || MainActivity.isProfile(route) ? route : null);
    }

    /** An unresolved change from an older build still belongs to this item. */
    static boolean blocksLike(Context context, String owner, String key) {
        OldChange old = of(context, owner);
        if (old == null) return false;
        String[] parts = old.record.split("[:,]", 3);
        return parts.length > 1 && key.equals(parts[1]) && (parts[0].equals("like") || parts[0].equals("unlike"));
    }

    /** Puts away this very warning. The record stays as it was, not confirmed. */
    boolean hide(Context context, String owner) {
        SharedPreferences store = store(context, owner);
        return record.equals(store.getAll().get(WAITING)) && store.edit().putString(HIDDEN, record).commit();
    }
}
