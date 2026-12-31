package applet;

import android.graphics.Bitmap;
import android.net.Uri;
import android.util.AtomicFile;
import java.io.*;
import java.util.*;
import java.util.concurrent.Executor;
import org.json.JSONArray;
import org.json.JSONObject;

/** One account's saved posts on this phone. Closing it closes every private page it opened. */
final class Shelf {
    static final int[] TINTS = {0xff5e1a14, 0xffb5481f, 0xffd9a441, 0xff6b1a42, 0xff4d4a78, 0xffa88070};

    final MainActivity app;
    final Reader reader;
    final String owner;
    private final Executor worker;
    /** Whether the last write of the list worked. Only the worker sets and reads it. */
    private volatile boolean written = true;
    private final AtomicFile file;
    private final Saved pages;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    Library book;
    private boolean closed, damaged;
    /** Some entries couldn't be read. Until the person asks to go on with the rest, nothing is written or changed. */
    private Library partial;
    private boolean recovering;
    private final List<java.util.function.Consumer<Boolean>> waiting = new ArrayList<>();
    final Downloads downloads;
    final Copies copies;
    private int write;
    /** The website copy that is running, or the last one that stopped early. */
    Library.Import batch;
    boolean copying;

    Shelf(MainActivity app, Reader reader, String owner, Executor worker) {
        this.app = app;
        this.reader = reader;
        this.owner = owner;
        this.worker = worker;
        pages = new Saved(this);
        downloads = app.downloads(owner);
        copies = new Copies(app.getNoBackupFilesDir(), owner, worker);
        file = new AtomicFile(new File(app.getNoBackupFilesDir(), "shelf-" + owner));
        worker.execute(() -> {
            try {
                Library loaded;
                try (var in = file.openRead()) { loaded = Library.read(in, true); }
                catch (FileNotFoundException missing) {
                    if (file.getBaseFile().exists()) throw missing;
                    loaded = new Library();
                }
                Library result = loaded;
                boolean some = result.skipped > 0 || result.cut;
                Map<String, JSONObject> looked = new HashMap<>();
                looks().getAll().forEach((link, look) -> { if (result.items.containsKey(link) && look instanceof String text) looked.put(link, parse(text)); });
                Map<String, JSONObject> next = new HashMap<>();
                JSONObject kept = parse(marks().getString("upnext", "{}"));
                for (Iterator<String> links = kept.keys(); links.hasNext();) {
                    String link = links.next();
                    if (kept.optJSONObject(link) != null) next.put(link, kept.optJSONObject(link));
                }
                Map<String, Name> titled = readNames();
                handler.post(() -> {
                    if (closed) return;
                    book = result;
                    shown.putAll(looked);
                    listed = new HashSet<>(result.items.keySet());
                    details = next;
                    names.putAll(titled);
                    // Opening only reads. What began leaves Up next here, and the file follows with the next change.
                    book.queue.removeAll(started());
                    if (some) partial = result;
                    answer(true);
                    if (closed) return;
                    tell();
                    if (some) reader.notice(missing(), KEEP, this::recover);
                    app.libraryReady(this, owner, result.checkAtLaunch && !some);
                });
            } catch (IOException | SecurityException invalid) {
                handler.post(() -> {
                    if (closed) return;
                    damaged = true;
                    reader.notice("Saved posts didn't open. The file was left as it is.");
                    answer(false);
                });
            }
        });
    }

    /** Runs once it is known which posts are saved. False when the list can't be read. */
    void whenOpen(java.util.function.Consumer<Boolean> then) {
        if (closed) return;
        if (book != null || damaged) then.accept(book != null); else waiting.add(then);
    }

    private void answer(boolean opened) {
        List<java.util.function.Consumer<Boolean>> all = new ArrayList<>(waiting);
        waiting.clear();
        for (var one : all) one.accept(opened);
    }

    void close() {
        if (copying && !closed) persist();
        closed = true;
        handler.removeCallbacksAndMessages(null);
        waiting.clear();
        pages.close();
        book = null;
    }

    boolean loaded() { return book != null; }

    /** Says how much of the list is missing, or null when nothing is. */
    String missing() {
        if (partial == null) return null;
        int lost = partial.skipped;
        if (lost == 0) return "The end of your saved list couldn't be read.";
        return (partial.cut ? "At least " : "") + lost + (lost == 1 ? " saved entry" : " saved entries") + " couldn't be read or lost a part.";
    }

    /** Copies of files that held entries nobody could read. */
    static File[] asides(File home, String owner) {
        File[] found = home.listFiles((at, name) -> name.startsWith("shelf-" + owner + ".aside"));
        return found == null ? new File[0] : found;
    }

    /** What the person is asked when a part of the list couldn't be read. */
    static final String KEEP = "Keep what can be read";

    /** Whether the list takes changes. While a part of it is unread it doesn't, and this says why. */
    boolean writable() {
        if (!ready()) return false;
        if (partial == null) return true;
        reader.notice(recovering ? "The list is being copied. Try again in a moment." : "Your saved list can't be changed yet. " + missing(), recovering ? null : KEEP, recovering ? null : this::recover);
        return false;
    }

    /**
     * Goes on with the entries that could be read. Only the person's own tap runs this. The original is copied aside
     * and the copy compared first. Without that copy nothing is written.
     */
    void recover() {
        if (!ready() || !confirmed() || partial == null || recovering) return;
        recovering = true;
        Library snapshot = book.snapshot();
        worker.execute(() -> {
            String trouble = "The original file couldn't be copied, so nothing was changed.";
            try {
                putAside();
                trouble = "The original file was copied, but the list couldn't be written. Nothing was changed.";
                store(snapshot);
                trouble = null;
            } catch (IOException | RuntimeException failure) { /* The words say how far it came. */ }
            String wrong = trouble;
            handler.post(() -> {
                recovering = false;
                if (closed) return;
                if (wrong != null) { reader.notice(wrong, "Try again", this::recover); return; }
                partial = null;
                draw();
                reader.notice("You can change your saved list again. The original file is kept too.");
            });
        });
    }

    /** Keeps the bytes of a list that couldn't be read whole. */
    private void putAside() throws IOException {
        File from = file.getBaseFile();
        byte[] bytes = java.nio.file.Files.readAllBytes(from.toPath());
        for (File kept : asides(app.getNoBackupFilesDir(), owner))
            if (Arrays.equals(bytes, java.nio.file.Files.readAllBytes(kept.toPath()))) return;
        File to = new File(from.getPath() + ".aside-" + System.currentTimeMillis());
        try {
            try (FileOutputStream out = new FileOutputStream(to)) {
                out.write(bytes);
                out.getFD().sync();
            }
            if (!Arrays.equals(bytes, java.nio.file.Files.readAllBytes(to.toPath()))) throw new IOException("Not copied");
        } catch (IOException failure) {
            to.delete();
            throw failure;
        }
    }

    boolean ready() {
        if (!closed && book == null) reader.notice(damaged ? "Saved posts can't be read. The file was left as it is." : "Saved posts are still opening. Try again in a moment.");
        return !closed && book != null;
    }

    boolean opened() { return !closed && book != null; }

    private void persist() { persist(null, null); }

    /** Says what was done once the list that holds it is safely on the phone. A failed write speaks for itself. */
    void tell(String words, String action, Runnable tap) {
        if (!opened()) return;
        worker.execute(() -> {
            if (!written) return;
            app.main.execute(() -> { if (!closed && !app.isDestroyed()) reader.notice(words, action, tap); });
        });
    }

    /**
     * Writes the list. Only when it is safely on the phone does the clean-up run, as part of the same job, and
     * then what follows on the main thread. That is told if everything the clean-up was for is gone.
     */
    private void persist(java.util.function.BooleanSupplier clean, java.util.function.Consumer<Boolean> then) {
        if (partial != null) return;
        int ticket = ++write;
        Library snapshot = book.snapshot();
        // Marks of episodes that this list no longer holds have done their work once it is written.
        Set<String> settled = new HashSet<>(started());
        settled.removeAll(snapshot.queue);
        Map<String, String> fresh = Map.copyOf(staged);
        worker.execute(() -> {
            try {
                store(snapshot);
                written = true;
                if (keepLooks(snapshot.items.keySet(), fresh)) app.main.execute(() -> fresh.forEach(staged::remove));
                if (!settled.isEmpty()) app.main.execute(() -> forgetStarted(settled));
                boolean gone = clean == null || clean.getAsBoolean();
                if (then != null) app.main.execute(() -> then.accept(gone));
            } catch (IOException failure) {
                written = false;
                handler.post(() -> {
                    if (!closed && (ticket == write || clean != null)) reader.notice("Your phone is full, so that wasn't saved.", "Try again", () -> {
                        changed(clean, then);
                        if (clean == null && then == null) tell("Saved on this phone", null, null);
                    });
                });
            }
        });
    }

    /** Replaces the file, or leaves it as it was. Only the worker runs this. */
    private void store(Library snapshot) throws IOException {
        FileOutputStream out = null;
        try {
            out = file.startWrite();
            BufferedOutputStream buffer = new BufferedOutputStream(out);
            snapshot.write(buffer, true, true);
            file.finishWrite(out);
            // Finishing reports nothing, so the file is looked at before anything depends on it.
            File base = file.getBaseFile();
            if (!base.isFile() || new File(base.getPath() + ".new").exists() || new File(base.getPath() + ".bak").exists())
                throw new IOException("Not replaced");
        } catch (IOException | RuntimeException failure) {
            if (out != null) file.failWrite(out);
            throw failure;
        }
    }

    /** Writes the library and brings every open page and bookmark up to date. */
    void changed() { changed(null, null); }

    private void changed(java.util.function.BooleanSupplier clean, java.util.function.Consumer<Boolean> then) {
        if (!writable()) return;
        // A post that is saved again keeps its offline copy, however it came back.
        stageLooks();
        copies.returned(book.items.keySet());
        note();
        persist(clean, then);
        draw();
    }

    private void draw() {
        tell();
        reader.cards.savesChanged();
        reader.bars.draw();
        pages.redraw();
    }

    static final String UNCONFIRMED = "This works once Substack confirms your account.";

    static String link(JSONObject row) {
        String link = row.optString("target");
        return link.startsWith("/") ? "https://substack.com" + link : link;
    }

    static Library.Item item(JSONObject row) {
        String text = row.optString("text");
        Library.Item item = new Library.Item(link(row), row.optString("author"), text.substring(0, Math.min(4000, text.length())), System.currentTimeMillis());
        name(item, row);
        item.look = look(row);
        return item;
    }

    /** The picture, the reading time and the date of a post that is being saved. */
    static String look(JSONObject row) {
        try {
            JSONObject look = new JSONObject();
            String src = row.optString("src", row.optString("cover"));
            if (!src.isEmpty() && src.length() < 2000) look.put("src", src);
            int minutes = row.optInt("minutes");
            String length = minutes > 0 ? minutes + " min" : row.optString("reading");
            if (!length.isEmpty() && length.length() < 40) look.put("length", length);
            if (row.optBoolean("paid")) look.put("paid", true);
            if (row.optLong("stamp") > 0) look.put("stamp", row.optLong("stamp"));
            return look.length() == 0 ? "" : look.toString();
        } catch (org.json.JSONException impossible) { return ""; }
    }

    /** What is known of a saved post's looks. One saved earlier has none, and then its row does without. */
    JSONObject look(Library.Item item) {
        return item.look.isEmpty() ? shown.getOrDefault(item.link, new JSONObject()) : parse(item.look);
    }

    private static JSONObject parse(String words) {
        try { return new JSONObject(words); }
        catch (org.json.JSONException damaged) { return new JSONObject(); }
    }

    /** What the saved posts looked like, ready to draw. */
    private final Map<String, JSONObject> shown = new HashMap<>();
    /** Looks that wait until a list with their posts is safely on the phone. An empty one takes an older one away. */
    private final Map<String, String> staged = new HashMap<>();
    /** The posts at the last change. A link that comes back later without looks doesn't get its old ones. */
    private Set<String> listed = Set.of();

    private android.content.SharedPreferences looks() { return Prefs.of(app, "saved-looks-" + owner); }

    private void stageLooks() {
        for (String link : listed) if (!has(link)) { shown.remove(link); staged.put(link, ""); }
        for (Library.Item item : book.items.values()) {
            if (item.look.isEmpty() && listed.contains(item.link)) continue;
            if (item.look.isEmpty()) shown.remove(item.link); else shown.put(item.link, parse(item.look));
            staged.put(item.link, item.look);
            item.look = "";
        }
        listed = new HashSet<>(book.items.keySet());
    }

    /** Follows the list that was just written. Looks of posts that aren't in it go. */
    private boolean keepLooks(Set<String> links, Map<String, String> fresh) {
        if (Erasure.closed(owner)) return false;
        var store = looks();
        var edit = store.edit();
        for (String link : store.getAll().keySet()) if (!links.contains(link)) edit.remove(link);
        fresh.forEach((link, look) -> { if (look.isEmpty() || !links.contains(link)) edit.remove(link); else edit.putString(link, look); });
        return edit.commit();
    }

    /** Keeps a title and publication that came with Substack's own word that the post is open to everyone. */
    static void name(Library.Item item, JSONObject post) {
        Name now = Name.of(post);
        if (now == null) return;
        item.title = now.title();
        item.pub = now.pub();
    }

    /** The title and publication Substack shows to everyone, cut to what a saved post holds. */
    record Name(String title, String pub) {
        static Name of(JSONObject post) {
            String title = post.optBoolean("openTitle") ? cut(post.optString("headline"), 500) : "";
            return title.isEmpty() ? null : new Name(title, post.optBoolean("openPub") ? cut(post.optString("pub"), 200) : "");
        }

        private static String cut(String words, int most) { return words.strip().substring(0, Math.min(most, words.strip().length())); }

        boolean of(Library.Item item) { return title.equals(item.title) && pub.equals(item.pub); }
    }

    /** A saved title may date from a looser test or from a restored file, so the links that passed this one are listed apart. */
    boolean open(Library.Item item) { return !item.title.isEmpty() && !withheld(item.link) && (proven.contains(print(item)) || titles().contains(print(item))); }

    private static String print(Library.Item item) {
        return item.link + "|" + Integer.toHexString((item.title + "\n" + item.pub).hashCode());
    }

    private Set<String> titles() { return reader.prefs.getStringSet(TITLES + owner, Set.of()); }

    /** Titles that passed the test in use now. Those an earlier test passed are listed under another name and no longer count. */
    static final String TITLES = "proven-titles-";

    /** What Substack showed to everyone since this list opened. It is written down with the person's next change. */
    private final Set<String> proven = new HashSet<>(), lifted = new HashSet<>();

    private void confirm(Library.Item item) { if (!item.title.isEmpty()) proven.add(print(item)); }

    /** Adds what was learned to what is written down. The entries that are there already all stay. */
    private void note() {
        var edit = reader.prefs.edit();
        Set<String> titles = new HashSet<>(titles()), shut = new HashSet<>(barred());
        if (titles.addAll(proven) && Prefs.holds(reader.prefs, TITLES + owner)) edit.putStringSet(TITLES + owner, titles);
        if (shut.removeAll(lifted) && Prefs.holds(reader.prefs, "withheld-" + owner)) edit.putStringSet("withheld-" + owner, shut);
        edit.apply();
    }

    /** A post that was removed for good leaves its title behind nowhere. */
    private void forgetTitle(String link) {
        proven.removeIf(one -> one.startsWith(link + "|"));
        Set<String> left = new HashSet<>(titles());
        if (left.removeIf(one -> one.startsWith(link + "|"))) reader.prefs.edit().putStringSet(TITLES + owner, left).apply();
    }

    /**
     * Notes what Substack shows for a saved post now. The saved post stays as the person saved it: a title that
     * still fits is marked as open, and another one is written down beside the list until the person takes it.
     */
    void seen(JSONObject post, String link) {
        if (post == null || !opened() || !mine()) return;
        Library.Item item = book.items.get(link.isEmpty() ? link(post) : link);
        if (item == null) return;
        Name now = Name.of(post);
        if (post.optBoolean("withheld")) withhold(item.link, true);
        if (now == null) return;
        withhold(item.link, false);
        if (now.of(item)) {
            confirm(item);
            names.remove(item.link);
        } else names.put(item.link, now);
    }

    /** Whether Substack said that this saved post is no longer open to everyone. Without a proved account it then stays shut. */
    boolean withheld(String link) {
        // A list that can't be read may name any post, so it counts for each one Substack hasn't opened since.
        return !lifted.contains(link) && (barred().contains(link) || !Prefs.holds(reader.prefs, "withheld-" + owner));
    }

    private Set<String> barred() { return reader.prefs.getStringSet("withheld-" + owner, Set.of()); }

    /** A post that closed is written down at once. One that opened again only counts here until the next change. */
    private void withhold(String link, boolean on) {
        if (!on) { lifted.add(link); return; }
        lifted.remove(link);
        Set<String> now = new HashSet<>(barred());
        if (now.add(link) && Prefs.holds(reader.prefs, "withheld-" + owner)) reader.prefs.edit().putStringSet("withheld-" + owner, now).apply();
    }

    /**
     * Titles that Substack shows now for saved posts that carry another one, by link. What an earlier version wrote
     * down is read one by one, and stays as it is until the person takes that title or removes that post.
     */
    private final Map<String, Name> names = new HashMap<>();

    private Map<String, Name> readNames() {
        Map<String, Name> names = new HashMap<>();
        try {
            JSONObject kept = new JSONObject(reader.prefs.getString("new-titles-" + owner, "{}"));
            for (Iterator<String> links = kept.keys(); links.hasNext();) {
                String link = links.next();
                JSONObject one = kept.optJSONObject(link);
                if (one != null && !one.optString("title").isEmpty()) names.put(link, new Name(one.optString("title"), one.optString("pub")));
            }
        } catch (org.json.JSONException | ClassCastException damaged) { /* It stays, and nothing is offered from it. */ }
        return names;
    }

    /** Takes one written title away. The others keep what they hold, and a record that can't be read stays as it is. */
    private void forgetName(String link) {
        names.remove(link);
        worker.execute(() -> {
            if (Erasure.closed(owner)) return;
            try {
                JSONObject kept = new JSONObject(reader.prefs.getString("new-titles-" + owner, "{}"));
                if (kept.remove(link) != null) reader.prefs.edit().putString("new-titles-" + owner, kept.toString()).commit();
            } catch (org.json.JSONException | ClassCastException damaged) { /* Left as it is. */ }
        });
    }

    /** The title Substack shows now, when it differs from the saved one. */
    Name newer(Library.Item item) {
        Name now = names.get(item.link);
        return now == null || now.of(item) ? null : now;
    }

    /** Takes the title Substack shows now. Only the person's own choice may run this. */
    void rename(Library.Item old, Name now) {
        if (!editable()) return;
        String link = old.link;
        if (book.items.get(link) != old || !now.equals(newer(old))) {
            reader.notice("This post changed since you opened the menu. Look at it again first.");
            return;
        }
        String[] words = old.text.split("\\n", 2);
        // The saved words begin with the title for most posts. Words of the person's own choosing stay as they are.
        boolean titled = !old.title.isEmpty() && words[0].strip().equals(old.title);
        String text = titled ? now.title() + (words.length > 1 ? "\n" + words[1] : "") : old.text;
        // A longer title may push the end out of what one saved post holds. Then the words stay as they were.
        Library.Item item = new Library.Item(old.link, old.author, text.length() > 4000 ? old.text : text, old.saved);
        item.note = old.note;
        item.tags.addAll(old.tags);
        item.title = now.title();
        item.pub = now.pub();
        book.items.put(link, item);
        confirm(item);
        changed(null, saved -> {
            if (!saved || closed) return;
            forgetName(link);
            tell("Title updated", null, null);
        });
    }

    /** Whether Substack just confirmed that this list belongs to the person holding the phone. */
    boolean mine() { return owner.equals(app.owner()); }

    /** The list can be changed. Without a confirmed account it only shows what is public. */
    private boolean editable() { return writable() && confirmed(); }

    private boolean confirmed() {
        if (closed) return false;
        if (!mine()) reader.notice(UNCONFIRMED);
        return mine();
    }

    /** Deletes recordings on the person's own word, which counts only for their own account. */
    void drop(List<JSONObject> episodes) { if (confirmed()) downloads.remove(episodes); }

    boolean has(String link) { return book != null && book.items.containsKey(link); }
    int size() { return book == null ? 0 : book.items.size(); }

    boolean asks() { return reader.prefs.getBoolean("ask-" + owner, false); }
    void asks(boolean on) { if (writable()) reader.prefs.edit().putBoolean("ask-" + owner, on).apply(); }

    /** Saves to the phone first. Choosing categories comes after, so closing that sheet loses nothing. */
    void save(Library.Item item, boolean choose) {
        if (!editable()) return;
        if (has(item.link)) { pages.choose(Set.of(item.link), false); return; }
        if (!hold(item)) return;
        if (choose || asks()) pages.choose(Set.of(item.link), true);
        else tell(book.defaultTag.isEmpty() ? "Saved" : "Saved to " + book.defaultTag,
            book.defaultTag.isEmpty() ? "Add to category" : "Change", () -> { if (ready() && has(item.link)) pages.choose(Set.of(item.link), true); });
    }

    /** Adds a post to Saved without asking anything. */
    boolean hold(Library.Item item) {
        if (!editable()) return false;
        if (!book.save(item, book.defaultTag)) {
            reader.notice(book.items.size() >= Library.LIMIT ? "Saved holds " + Library.LIMIT + " posts. Remove some first." : "This page can't be saved.");
            return false;
        }
        confirm(item);
        changed();
        return true;
    }

    /** The text kept with a save whose original is gone. */
    void copy(String link) { if (ready() && has(link)) pages.copy(book.items.get(link), true); }

    /** From a post itself. It asks what Saved asks. */
    void offerRemoval(String link) { if (editable() && has(link)) pages.remove(book.items.get(link), () -> { }); }

    void remove(Collection<String> links) {
        if (!editable()) return;
        List<Library.Item> gone = new ArrayList<>();
        for (String link : links) {
            Library.Item item = book.items.remove(link);
            if (item == null) continue;
            // It takes its looks along, so Undo brings them back too.
            if (item.look.isEmpty() && shown.containsKey(link)) item.look = shown.get(link).toString();
            gone.add(item);
        }
        if (gone.isEmpty()) return;
        List<String> left = new ArrayList<>();
        for (Library.Item item : gone) left.add(item.link);
        Object leaving = copies.leave(left);
        Runnable lapsed = () -> {
            copies.remove(left, leaving);
            Shelf now = app.shelf;
            for (String link : left) if (now == null || !now.owner.equals(owner) || !now.has(link)) { forgetName(link); forgetTitle(link); }
        };
        Runnable undo = () -> {
            // Another page may have opened its own shelf for this account since.
            Shelf now = app.shelf;
            if (now == null || !now.owner.equals(owner) || !now.writable()) { lapsed.run(); return; }
            for (Library.Item item : gone) {
                item.tags.retainAll(now.book.categories);
                now.book.save(item, "");
            }
            now.changed();
        };
        // The copies go when Undo does, so it never brings back a post without its copy.
        changed(null, stored -> {
            if (closed || app.isDestroyed()) lapsed.run();
            else reader.notice(gone.size() == 1 ? "Removed from saved" : gone.size() + " posts removed", "Undo", undo, lapsed);
        });
    }

    void deleteCategory(String name) {
        if (!editable()) return;
        int at = book.categories.indexOf(name);
        if (at < 0) return;
        int color = book.colors.get(name);
        boolean usual = name.equals(book.defaultTag), target = name.equals(book.importTag);
        List<Library.Item> members = new ArrayList<>();
        for (Library.Item item : book.items.values()) if (item.tags.contains(name)) members.add(item);
        book.deleteCategory(name);
        changed();
        tell("“" + name + "” deleted", "Undo", () -> {
            if (!writable() || !book.category(null, name, color)) return;
            book.categories.remove(name);
            book.categories.add(Math.min(at, book.categories.size()), name);
            for (Library.Item item : members) if (has(item.link)) item.tags.add(name);
            if (usual) book.defaultTag = name;
            if (target) book.importTag = name;
            changed();
        });
    }

    void clear() {
        if (!editable()) return;
        book.items.clear();
        book.categories.clear();
        book.colors.clear();
        book.checkAtLaunch = false;
        book.importTag = book.defaultTag = "";
        int before = copies.now();
        changed(() -> {
            boolean clean = copies.clear(before);
            for (File aside : asides(app.getNoBackupFilesDir(), owner)) clean &= Erasure.gone(aside);
            return clean;
        }, gone -> {
            reader.prefs.edit().remove("new-titles-" + owner).apply();
            names.clear();
            if (app.isDestroyed() || app.shelf == null || !app.shelf.owner.equals(owner)) return;
            if (gone) reader.notice("Everything saved on this phone was deleted");
            else if (!closed) copies.unlisted(Set.of(), left -> { if (!closed) reader.notice("Your saved list is empty, but some offline copies are still on this phone",
                left == null ? null : "Try again", left == null ? null : () -> sweep(left)); });
            else reader.notice("Your saved list is empty, but some offline copies are still on this phone");
        });
    }

    /** Tries once more to delete the copies of posts that are no longer saved. */
    private void sweep(Copies.Leftovers left) {
        if (editable()) copies.sweep(left, book.items.keySet(), swept -> {
            if (!closed) tell(swept, "The offline copies were deleted", "Some offline copies still couldn't be deleted", () -> sweep(left));
        });
    }

    /** Says what became of the files. Trying again helps only with those that wouldn't go. */
    private void tell(Copies.Swept swept, String gone, String stuck, Runnable again) {
        switch (swept) {
            case GONE -> reader.notice(gone);
            case KEPT -> reader.notice("Some files changed or are in use again, so they were kept");
            case STUCK -> reader.notice(stuck, "Try again", again);
        }
    }

    /** Tells how many copies and recordings are here that no list holds. They stay until the person deletes them. */
    void unlisted(java.util.function.BiConsumer<Copies.Leftovers, java.util.Map<String, String>> found) {
        copies.unlisted(book.items.keySet(), posts -> { if (opened()) downloads.unlisted(sounds -> { if (opened()) found.accept(posts, sounds); }); });
    }

    /** Deletes exactly what the person was shown, also when it has to be tried again. */
    void dropUnlisted(Copies.Leftovers posts, java.util.Map<String, String> sounds) {
        if (!editable()) return;
        copies.sweep(posts, book.items.keySet(), copied -> { if (opened() && mine()) downloads.dropUnlisted(sounds, heard -> {
            if (!opened()) return;
            tell(copied.and(heard), "The leftover files were deleted", "Some leftover files couldn't be deleted", () -> dropUnlisted(posts, sounds));
            pages.redraw();
        }); });
    }

    // Up next

    void enqueue(JSONObject row) { enqueue(row, false); }

    void enqueue(JSONObject row, boolean first) {
        if (!editable()) return;
        Library.Item episode = item(row);
        boolean known = book.queue.contains(episode.link);
        if (known && !first) { reader.notice("Already in Up next", "View", this::queue); return; }
        if (!known && book.queue.size() >= Library.LIMIT || !Library.allowed(episode.link)) { reader.notice("This episode can't be added to Up next"); return; }
        book.queue.remove(episode.link);
        forgetStarted(Set.of(episode.link));
        book.queue.add(first ? 0 : book.queue.size(), episode.link);
        book.titles.put(episode.link, episode.text.split("\\n", 2)[0]);
        remember(row);
        changed();
        downloads.start(row, true);
        tell(first ? "Plays next" : "Added to Up next", "View", this::queue);
    }

    void queue() { if (ready()) pages.queue(); }

    // The list itself holds links and titles. The rest makes a row worth looking at and saves asking Substack again.

    private Map<String, JSONObject> details = Map.of();

    private Map<String, JSONObject> details() { return reader.markStore == null ? Map.of() : details; }

    private void remember(JSONObject row) {
        if (reader.markStore == null) return;
        Map<String, JSONObject> all = new HashMap<>(details);
        JSONObject small = new JSONObject();
        try {
            for (String name : new String[]{"target", "headline", "text", "pub", "cover", "src", "seconds", "when", "stamp", "sound"})
                if (row.has(name)) small.put(name, row.get(name));
            all.put(link(row), small.put("kind", "episode"));
        } catch (org.json.JSONException impossible) { throw new AssertionError(impossible); }
        all.keySet().retainAll(book.queue);
        details = all;
        // Nothing changes these rows any more, so the worker can write them down.
        worker.execute(() -> { if (!Erasure.closed(owner)) marks().edit().putString("upnext", new JSONObject(all).toString()).commit(); });
    }

    /** Finds what is known about the episodes in Up next or among the downloads, as they are now. */
    java.util.function.Function<String, JSONObject> episodes() {
        Map<String, JSONObject> known = details(), files = byLink();
        return link -> known(known, files, link);
    }

    private Map<String, JSONObject> byLink() {
        Map<String, JSONObject> rows = new HashMap<>();
        for (JSONObject row : downloads.list()) rows.putIfAbsent(link(row), row);
        return rows;
    }

    private JSONObject known(Map<String, JSONObject> details, Map<String, JSONObject> files, String link) {
        if (files.containsKey(link)) return files.get(link);
        JSONObject row = details.get(link);
        if (row != null) return row;
        String title = book == null ? "" : book.titles.getOrDefault(link, "");
        try { return title.isEmpty() ? null : new JSONObject().put("kind", "episode").put("target", link).put("headline", title); }
        catch (org.json.JSONException impossible) { throw new AssertionError(impossible); }
    }

    /** The player keeps its own copy of the list, so it can go on while this one is closed. */
    private void tell() {
        LinkedHashMap<String, JSONObject> rows = new LinkedHashMap<>();
        var find = episodes();
        for (String link : book.queue) {
            JSONObject row = find.apply(link);
            rows.put(link, row == null ? Tape.named(link) : row);
        }
        app.playback.tape.queue(owner, rows);
    }

    private android.content.SharedPreferences marks() {
        return Prefs.of(app, "reading-marks-" + owner);
    }

    /** An episode that begins leaves Up next. */
    void began() {
        if (!opened() || !book.queue.removeAll(started())) return;
        // A list with entries that can't be read stays as it is. The mark is enough to leave this one out.
        if (partial != null) draw(); else changed();
    }

    private Set<String> started() { return Set.copyOf(marks().getStringSet("started", Set.of())); }

    private void forgetStarted(Set<String> links) {
        Set<String> left = new HashSet<>(marks().getStringSet("started", Set.of()));
        if (left.removeAll(links) && Prefs.holds(marks(), "started")) marks().edit().putStringSet("started", left).apply();
    }

    void browse() { if (ready()) pages.home(); }
    void settings() { if (ready()) pages.settings(); }
    void kept() { if (ready()) pages.kept(); }
    /** A copy was written or removed, so an open list may show other posts. */
    void copied() { if (opened()) pages.redraw(); }
    void search(String words) { if (ready()) pages.find(null, words); }
    /** The saved list again, after Back from a post that was opened there. */
    void reopen(String tag) { pages.reopen(tag); }

    // Copies from Substack and files

    void copy(JSONArray rows) {
        if (!writable() || copying) return;
        ArrayList<Library.Item> items = new ArrayList<>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row != null && !link(row).isEmpty()) items.add(item(row));
        }
        if (items.isEmpty()) { reader.notice("Substack shows nothing saved for this account"); return; }
        batch = book.new Import(items);
        carryOn();
    }

    /** Copies the rest of the batch. A stopped one goes on from where it was. */
    private void carryOn() {
        if (!writable() || copying) return;
        copying = true;
        pages.copying();
        Runnable step = new Runnable() {
            public void run() {
                if (closed || !copying) return;
                boolean more = batch.advance();
                // Input gets a turn before the next group is copied.
                if (more) { pages.redraw(); handler.postDelayed(this, 16); return; }
                copying = false;
                changed();
                tell(batch.added + batch.full + batch.skipped == 0 ? "Nothing new to bring over" : batch.summary(),
                    "See them", () -> { if (ready()) pages.list(book.importTag.isEmpty() ? null : book.importTag); });
            }
        };
        handler.post(step);
    }

    void stopCopy() {
        if (!copying) return;
        copying = false;
        changed();
        tell("Stopped. " + batch.added + (batch.added == 1 ? " is" : " are") + " saved.", "Carry on", this::carryOn);
    }

    /** The answer says whether the file was written. */
    void transfer(Uri uri, String type, boolean notes, Bitmap image, String article, java.util.function.Consumer<Boolean> done) {
        if (!(type.equals("restore") ? writable() : ready()) || !"content".equals(uri.getScheme())) { done.accept(false); return; }
        Library data = type.equals("txt") || type.equals("png") || type.equals("restore") ? null : book.snapshot();
        worker.execute(() -> {
            try {
                if (type.equals("restore")) {
                    try (InputStream in = app.getContentResolver().openInputStream(uri)) {
                        if (in == null) throw new IOException();
                        Library backup = Library.read(in, false);
                        handler.post(() -> { if (writable()) pages.restore(backup); });
                    }
                    return;
                }
                try (OutputStream out = app.getContentResolver().openOutputStream(uri, "wt")) {
                    if (out == null) throw new IOException();
                    switch (type) {
                        case "txt" -> {
                            if (article == null || article.isBlank()) throw new IOException();
                            out.write(article.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        }
                        case "png" -> { if (image == null || !image.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new IOException(); }
                        case "backup" -> data.write(out, notes, false);
                        default -> data.export(out, notes, type.equals("csv"));
                    }
                }
                handler.post(() -> { done.accept(true); if (!closed) reader.notice(type.equals("png") ? "Picture saved" : "Copy saved"); });
            } catch (IOException | RuntimeException failure) {
                handler.post(() -> { done.accept(false); if (!closed) reader.notice(type.equals("restore") ? "This isn't a backup from this applet, so nothing changed." : "The copy wasn't saved. Choose another place and try again."); });
            }
        });
    }
}
