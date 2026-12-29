package applet;

import android.content.SharedPreferences;
import java.util.UUID;

/**
 * A picture on its way into a draft. Each request has its own name and remembers which edit of the draft it was made
 * in. The answer counts only for that request. The picture goes in by itself only when nothing was edited since;
 * otherwise the person puts it in.
 */
final class Picks {
    private Picks() {}

    /** The number of edits so far. It only grows, also when the draft in this place is replaced. */
    static long edits(SharedPreferences prefs, String prefix) { return prefs.getLong(prefix + "edits", 0); }

    /** Writes the request down and names it: the draft, then the request. Null when the phone can't write it. */
    static String ask(SharedPreferences prefs, String prefix, long edits, int at) {
        String id = prefs.getString(prefix + "id", ""), request = UUID.randomUUID().toString();
        if (id.isEmpty()) id = UUID.randomUUID().toString();
        return prefs.edit().putString(prefix + "id", id).putString(prefix + "asked", request)
            .putString(prefix + "askedFor", Long.toString(edits)).putInt(prefix + "askedAt", at).commit() ? id + "/" + request : null;
    }

    /** Whether the draft still waits for this very request. */
    static boolean awaits(SharedPreferences prefs, String prefix, String id, String request) {
        return !request.isEmpty() && prefs.getString(prefix + "id", "").equals(id) && prefs.getString(prefix + "asked", "").equals(request);
    }

    static boolean deliver(SharedPreferences prefs, String prefix, String picture) {
        return prefs.edit().putString(prefix + "picked", picture).putString(prefix + "pickedFor", prefs.getString(prefix + "askedFor", ""))
            .putInt(prefix + "pickedAt", prefs.getInt(prefix + "askedAt", 0))
            .remove(prefix + "asked").remove(prefix + "askedFor").remove(prefix + "askedAt").commit();
    }

    /** The picture that waits for this draft, or nothing. */
    static String waiting(SharedPreferences prefs, String prefix) { return prefs.getString(prefix + "picked", ""); }

    /** Whether the draft is still in the edit the picture was asked for. */
    static boolean same(SharedPreferences prefs, String prefix, long edits) {
        return prefs.getString(prefix + "pickedFor", "").equals(Long.toString(edits));
    }

    static SharedPreferences.Editor taken(SharedPreferences.Editor edit, String prefix) {
        return edit.remove(prefix + "picked").remove(prefix + "pickedFor").remove(prefix + "pickedAt");
    }

    static SharedPreferences.Editor clear(SharedPreferences.Editor edit, String prefix) {
        return taken(edit, prefix).remove(prefix + "asked").remove(prefix + "askedFor").remove(prefix + "askedAt").remove(prefix + "id");
    }

    /** A second picture never replaces a waiting one unless the person says so. */
    static void instead(Reader reader, String use, Runnable take, Runnable another) {
        reader.readerDialog().kind(Panel.Kind.SHEET).setTitle("A picture is already waiting")
            .item("image", use, "The one you chose before", null, false, take)
            .item("plus", "Choose another", "It takes the place of the waiting one", null, false, another).show();
    }
}
