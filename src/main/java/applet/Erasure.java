package applet;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.util.HashSet;
import java.util.Set;

/** Removes everything one account kept on this phone. A confirmed request stays written down until every store is checked. */
final class Erasure {
    private static final String[] STORES = {"downloads-", "article-", "note-", "replies-", "comments-", "changes-",
        "reading-marks-", "editor-interruption-"};
    private Erasure() {}

    /** Accounts whose files were asked to go and were not yet all seen gone. */
    static Set<String> pending(SharedPreferences prefs) { return new HashSet<>(prefs.getStringSet("erasing", Set.of())); }

    static void ask(SharedPreferences prefs, String owner) { mark(prefs, owner, true); }

    /** Forgets a request that was tried and could not finish, so files kept later are safe from it. */
    static void drop(SharedPreferences prefs, String owner) { mark(prefs, owner, false); }

    private static synchronized boolean mark(SharedPreferences prefs, String owner, boolean on) {
        Set<String> all = pending(prefs);
        if (on) all.add(owner); else all.remove(owner);
        return prefs.edit().putStringSet("erasing", all).commit();
    }

    /** Runs behind any write still waiting. True only when every store was looked at again and is empty. */
    static boolean run(Context app, SharedPreferences prefs, String owner) {
        File home = app.getNoBackupFilesDir();
        boolean clean = true;
        try {
            File shelf = new File(home, "shelf-" + owner);
            new android.util.AtomicFile(shelf).delete();
            // The atomic writer keeps its spare copy beside the file under one of these names.
            for (String end : new String[]{"", ".new", ".bak"}) clean &= gone(new File(home, "shelf-" + owner + end));
            // A download that was just stopped may still be putting its file in place.
            synchronized (Downloads.class) { clean &= gone(new File(home, "episodes-" + owner)); }
            clean &= Copies.erase(home, owner);
            for (String name : STORES) {
                SharedPreferences store = app.getSharedPreferences(name + owner, Context.MODE_PRIVATE);
                clean &= store.edit().clear().commit() && store.getAll().isEmpty() && app.deleteSharedPreferences(name + owner);
            }
            clean &= prefs.edit().remove("welcome-" + owner).remove("ask-" + owner).commit();
        } catch (RuntimeException refused) { clean = false; }
        return clean && mark(prefs, owner, false);
    }

    static boolean gone(File at) {
        Copies.delete(at);
        return !at.exists();
    }
}
