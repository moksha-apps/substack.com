package applet;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.util.HashSet;
import java.util.Set;

/**
 * Removes everything one account kept on this phone. The request is one record: written, acted on, then cleared.
 * While it is there or a removal runs, the account's stores stay closed, so nothing newer can be in them.
 *
 * <p>A record carries the form it was written in. Only this form goes on after a restart. One from another build
 * may have been answered, kept or outlived by newer files, so it deletes nothing and the person is asked again.
 */
final class Erasure {
    private static final String[] STORES = {"downloads-", "article-", "note-", "replies-", "comments-", "changes-",
        "reading-marks-", "editor-interruption-"};
    private static final String FORM = "2:", RECORD = "removals", FORMER = "erasing";
    /** Accounts a removal is running for in this process. */
    private static final Set<String> running = new HashSet<>();
    private Erasure() {}

    /** Accounts whose files were asked to go and were not yet all seen gone. */
    static synchronized Set<String> pending(SharedPreferences prefs) {
        Set<String> owners = new HashSet<>();
        for (String entry : prefs.getStringSet(RECORD, Set.of())) if (entry.startsWith(FORM)) owners.add(entry.substring(FORM.length()));
        return owners;
    }

    /** Accounts for which another build left a request. Their files stay, open as before, until the person answers. */
    static synchronized Set<String> former(SharedPreferences prefs) {
        Set<String> owners = new HashSet<>(prefs.getStringSet(FORMER, Set.of()));
        for (String entry : prefs.getStringSet(RECORD, Set.of())) if (!entry.startsWith(FORM)) owners.add(entry.substring(entry.indexOf(':') + 1));
        owners.removeAll(pending(prefs));
        return owners;
    }

    /** The person keeps the files, so the old request is over. */
    static synchronized boolean keep(SharedPreferences prefs, String owner) { return without(prefs, owner, false).commit(); }

    /** Takes one account out of every record another build left, and out of this build's own when asked. */
    private static SharedPreferences.Editor without(SharedPreferences prefs, String owner, boolean own) {
        Set<String> old = new HashSet<>(prefs.getStringSet(FORMER, Set.of())), now = new HashSet<>(prefs.getStringSet(RECORD, Set.of()));
        old.remove(owner);
        now.removeIf(entry -> entry.endsWith(":" + owner) && (own || !entry.startsWith(FORM)));
        SharedPreferences.Editor edit = prefs.edit();
        if (old.isEmpty()) edit.remove(FORMER); else edit.putStringSet(FORMER, old);
        return edit.putStringSet(RECORD, now);
    }

    static synchronized boolean running(String owner) { return running.contains(owner); }

    /** Whether this account's stores must stay shut. */
    static synchronized boolean closed(SharedPreferences prefs, String owner) { return running.contains(owner) || pending(prefs).contains(owner); }

    /** False when a removal for this account already runs. */
    static synchronized boolean begin(String owner) { return running.add(owner); }

    static synchronized void end(String owner) { running.remove(owner); }

    /** Writes the request down and forgets whose files open without an account. False leaves everything as it was. */
    static synchronized boolean ask(SharedPreferences prefs, String owner) {
        Set<String> before = new HashSet<>(prefs.getStringSet(RECORD, Set.of())), after = new HashSet<>(before);
        after.add(FORM + owner);
        SharedPreferences.Editor edit = prefs.edit().putStringSet(RECORD, after), undo = prefs.edit().putStringSet(RECORD, before);
        for (var kept : prefs.getAll().entrySet()) {
            if (!kept.getKey().startsWith("keeper-") || !owner.equals(kept.getValue())) continue;
            edit.remove(kept.getKey());
            undo.putString(kept.getKey(), owner);
        }
        if (edit.commit() && pending(prefs).contains(owner)) return true;
        undo.commit();
        return false;
    }

    private static synchronized boolean clear(SharedPreferences prefs, String owner) {
        Set<String> before = new HashSet<>(prefs.getStringSet(RECORD, Set.of()));
        if (without(prefs, owner, true).commit()) return true;
        prefs.edit().putStringSet(RECORD, before).commit();
        return false;
    }

    /** Runs behind any write still waiting. True only when every store was seen empty and the request was cleared. */
    static boolean finish(Context app, SharedPreferences prefs, String owner) {
        if (!pending(prefs).contains(owner)) return true;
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
        return clean && clear(prefs, owner);
    }

    static boolean gone(File at) {
        Copies.delete(at);
        return !at.exists();
    }
}
