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
 * <p>Only the process that took the request acts on it. After a restart nothing is deleted, whatever form the record
 * has: the files stay open to their owner, who is asked again once that account is proved.
 */
final class Erasure {
    private static final String[] STORES = {"downloads-", "article-", "note-", "replies-", "comments-", "changes-", "likes-",
        "reading-marks-", "editor-interruption-", "saved-looks-"};
    private static final String FORM = "2:", RECORD = "removals", FORMER = "erasing", BEGUN = "removals-begun", CHECKED = "removals-checked-";
    /** Accounts a removal is running for in this process. */
    private static final Set<String> running = new HashSet<>();
    /** Accounts whose person asked for a removal in this process, and it is not done. Never read from storage. */
    private static final Set<String> asked = new HashSet<>();
    private Erasure() {}

    private static String owner(String entry) { return entry.substring(entry.indexOf(':') + 1); }

    /** Accounts with a request from an earlier run, in any form. Their files stay until the person answers again. */
    static synchronized Set<String> former(SharedPreferences prefs) {
        Set<String> owners = new HashSet<>(prefs.getStringSet(FORMER, Set.of()));
        for (String entry : prefs.getStringSet(RECORD, Set.of())) owners.add(owner(entry));
        owners.removeAll(asked);
        return owners;
    }

    /** Whether a request for this account waits for an answer or is being acted on. */
    static synchronized boolean unresolved(SharedPreferences prefs, String owner) { return closed(owner) || pending(prefs, owner); }

    /** Whether this account has to be asked: it has a request from an earlier run, or nobody can tell if it has one. */
    static synchronized boolean pending(SharedPreferences prefs, String owner) { return former(prefs).contains(owner) || doubtful(prefs, owner); }

    /** Whether a record that can't be read, here or put aside, may name this account. It counts until the account answers for that record. */
    static synchronized boolean doubtful(SharedPreferences prefs, String owner) {
        if (closed(owner)) return false;
        var all = prefs.getAll();
        for (String name : new String[]{FORMER, RECORD, BEGUN}) if (all.get(name) != null && !(all.get(name) instanceof Set)) return true;
        Set<?> answered = all.get(CHECKED + owner) instanceof Set<?> names ? names : Set.of();
        for (String name : all.keySet()) if (aside(name) && !answered.contains(name)) return true;
        return false;
    }

    /** Whether this is a request record that couldn't be read and was put aside. */
    private static boolean aside(String name) { return name.startsWith("aside-" + FORMER) || name.startsWith("aside-" + RECORD); }

    /**
     * Whether an earlier removal already began. One without a mark is judged by the list, which goes first. The list
     * may be written anew after this, so what was found is marked.
     */
    static synchronized boolean partly(Context app, SharedPreferences prefs, String owner) {
        File shelf = new File(app.getNoBackupFilesDir(), "shelf-" + owner);
        if (prefs.getStringSet(BEGUN, Set.of()).contains(owner)) return true;
        if (shelf.exists() || new File(shelf.getPath() + ".bak").exists()) return false;
        mark(prefs, owner);
        return true;
    }

    /** The person keeps the files, so the old request is over. */
    static synchronized boolean keep(SharedPreferences prefs, String owner) { return !closed(owner) && without(prefs, owner).commit(); }

    /** Opens the records for a change. One that can't be read is put aside under another name first, never dropped. */
    private static SharedPreferences.Editor edit(SharedPreferences prefs) { return edit(prefs, new HashSet<>()); }

    /** The same, and it adds the names the unreadable ones got. */
    private static SharedPreferences.Editor edit(SharedPreferences prefs, Set<String> moved) {
        SharedPreferences.Editor edit = prefs.edit();
        var all = prefs.getAll();
        for (String name : new String[]{FORMER, RECORD, BEGUN}) {
            Object raw = all.get(name);
            if (raw == null || raw instanceof Set) continue;
            String aside = "aside-" + name + "-" + System.currentTimeMillis();
            edit.remove(name).putString(aside, String.valueOf(raw));
            moved.add(aside);
        }
        return edit;
    }

    /** Takes one account out of every record, in every form. It has answered for the unreadable ones that are here now, not for later ones. */
    private static SharedPreferences.Editor without(SharedPreferences prefs, String owner) {
        Set<String> answered = new HashSet<>();
        SharedPreferences.Editor edit = edit(prefs, answered);
        for (String name : prefs.getAll().keySet()) if (aside(name)) answered.add(name);
        answered.removeIf(name -> !aside(name));
        if (answered.isEmpty()) edit.remove(CHECKED + owner); else edit.putStringSet(CHECKED + owner, answered);
        for (String name : new String[]{FORMER, RECORD, BEGUN}) {
            Set<String> left = new HashSet<>(prefs.getStringSet(name, Set.of()));
            left.removeIf(entry -> owner(entry).equals(owner));
            if (left.isEmpty()) edit.remove(name); else edit.putStringSet(name, left);
        }
        return edit;
    }

    /** Written down before the first file goes, so a later run can say that some may be gone. */
    private static synchronized boolean mark(SharedPreferences prefs, String owner) {
        Set<String> begun = new HashSet<>(prefs.getStringSet(BEGUN, Set.of()));
        return !begun.add(owner) || edit(prefs).putStringSet(BEGUN, begun).commit();
    }

    static synchronized boolean running(String owner) { return running.contains(owner); }

    /** Whether this account's stores must stay shut. Only a request from this process shuts them. */
    static synchronized boolean closed(String owner) { return running.contains(owner) || asked.contains(owner); }

    /** False when a removal for this account already runs. */
    static synchronized boolean begin(String owner) { return running.add(owner); }

    static synchronized void end(String owner) { running.remove(owner); }

    /** Writes the request down and forgets whose files open without an account. False leaves everything as it was. */
    static synchronized boolean ask(SharedPreferences prefs, String owner) {
        Set<String> before = new HashSet<>(prefs.getStringSet(RECORD, Set.of())), after = new HashSet<>(before);
        after.add(FORM + owner);
        SharedPreferences.Editor edit = edit(prefs).putStringSet(RECORD, after), undo = edit(prefs).putStringSet(RECORD, before);
        for (var kept : prefs.getAll().entrySet()) {
            if (!kept.getKey().startsWith("keeper-") || !owner.equals(kept.getValue())) continue;
            edit.remove(kept.getKey());
            undo.putString(kept.getKey(), owner);
        }
        if (edit.commit()) { asked.add(owner); return true; }
        undo.commit();
        return false;
    }

    private static synchronized boolean clear(SharedPreferences prefs, String owner) {
        Set<String> before = new HashSet<>(prefs.getStringSet(RECORD, Set.of()));
        if (without(prefs, owner).commit()) { asked.remove(owner); return true; }
        edit(prefs).putStringSet(RECORD, before).commit();
        return false;
    }

    /** Runs behind any write still waiting. True only when every store was seen empty and the request was cleared. */
    static boolean finish(Context app, SharedPreferences prefs, String owner) {
        if (!closed(owner)) return true;
        if (!mark(prefs, owner)) return false;
        File home = app.getNoBackupFilesDir();
        boolean clean = true;
        try {
            File shelf = new File(home, "shelf-" + owner);
            new android.util.AtomicFile(shelf).delete();
            // The atomic writer keeps its spare copy beside the file under one of these names.
            for (String end : new String[]{"", ".new", ".bak"}) clean &= gone(new File(home, "shelf-" + owner + end));
            for (File aside : Shelf.asides(home, owner)) clean &= gone(aside);
            // A download that was just stopped may still be putting its file in place.
            synchronized (Downloads.class) { clean &= gone(new File(home, "episodes-" + owner)); }
            clean &= Copies.erase(home, owner);
            clean &= gone(Pictures.folder(app, owner));
            for (String name : STORES) {
                Prefs.forget(name + owner);
                for (File aside : Prefs.asides(app, name + owner)) clean &= gone(aside);
                SharedPreferences store = app.getSharedPreferences(name + owner, Context.MODE_PRIVATE);
                clean &= store.edit().clear().commit() && store.getAll().isEmpty() && app.deleteSharedPreferences(name + owner);
            }
            clean &= prefs.edit().remove("welcome-" + owner).remove("ask-" + owner).remove("open-titles-" + owner).remove(Shelf.TITLES + owner).remove("new-titles-" + owner).remove("withheld-" + owner).commit();
        } catch (RuntimeException refused) { clean = false; }
        return clean && clear(prefs, owner);
    }

    static boolean gone(File at) {
        Copies.delete(at);
        return !at.exists();
    }
}
