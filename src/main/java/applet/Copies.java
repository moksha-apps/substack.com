package applet;

import android.os.Handler;
import android.os.Looper;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Whole posts one account chose to keep on this phone, with their pictures. Only posts open to everyone, and only
 * what anybody could read there. A post being written belongs to the process, so leaving the page doesn't stop it.
 */
final class Copies {
    private static final int PICTURES = 40;
    private static final String WORDS = "post", OLD_WORDS = "page";
    private static final String[] PAGE = {"path", "source", "media", "rows", "about", "copied", Access.MARK},
        ABOUT = {"headline", "text", "deck", "author", "by", "avatar", "face", "pub", "home", "logo", "cover", "date", "minutes", "seconds"},
        ROW = {"kind", "text", "rich", "anchors", "src", "alt", "ratio", "author", "avatar", "when", "stamp"};

    /** One post being written. Every change to its files happens under the class lock. */
    private static final class Job { boolean cancelled; }
    private static final Map<String, Job> JOBS = new HashMap<>();
    /** Copies of posts just taken out of Saved. They go when Undo is no longer offered. */
    private static final Map<String, Object> LEAVING = new HashMap<>();
    private static int writes;
    /** The last write that began for a post. A clean-up only takes what was there when the person asked for it. */
    private static final Map<String, Integer> LAST = new HashMap<>();

    private final File folder;
    private final Executor worker;
    private final Handler handler = new Handler(Looper.getMainLooper());

    Copies(File home, String owner, Executor worker) {
        folder = folder(home, owner);
        this.worker = worker;
    }

    /** Where an earlier copy waits until the one that replaced it was read back. */
    private static File spare(File place) { return new File(place.getPath() + ".old"); }

    /** The article of a copy. Earlier versions kept the whole page they read, and of that only the article is taken. */
    private static JSONObject words(File place) throws IOException, JSONException {
        try { return words(place, WORDS); }
        catch (IOException | JSONException damaged) {
            if (!new File(place, OLD_WORDS).isFile()) throw damaged;
            return words(place, OLD_WORDS);
        }
    }

    private static JSONObject words(File place, String name) throws IOException, JSONException {
        return open(new JSONObject(new String(Files.readAllBytes(new File(place, name).toPath()), StandardCharsets.UTF_8)));
    }

    private static boolean holds(File place) { return new File(place, WORDS).isFile() || new File(place, OLD_WORDS).isFile(); }

    /** Whether this copy was read back and holds an article. */
    private static boolean sound(File place) {
        try { return words(place).getJSONArray("rows").length() > 0; }
        catch (IOException | JSONException damaged) { return false; }
    }

    private static File folder(File home, String owner) { return new File(home, "copies-" + owner); }

    static boolean allowed(JSONObject page) {
        return page != null && Access.everyone(page.optJSONObject("about")) && !page.optString("offlineText").isBlank() && !page.optBoolean("truncated");
    }

    /** Whether the copy itself says its post was open to everyone. Without that word it opens only for its proved owner. */
    static boolean everyone(JSONObject copy) { return Access.marked(copy); }

    private File place(String link) {
        String id = id(link);
        return id.isEmpty() ? null : new File(folder, id);
    }

    /** The same post has one number however its address is written. */
    private static String id(String link) {
        return link.matches("https://substack\\.com/(?:home|inbox)/post/(?:p-)?[0-9]{1,24}")
            ? link.substring(link.lastIndexOf('/') + 1).replaceFirst("^p-", "") : "";
    }

    boolean has(String link) {
        File place = place(link);
        return place != null && (holds(place) || holds(spare(place)));
    }

    /** Which posts have a copy, looked up on the worker. The answer is null when the phone can't list them. */
    void here(Consumer<Set<String>> done) {
        worker.execute(() -> {
            Set<String> names = new HashSet<>();
            boolean listed;
            synchronized (Copies.class) {
                String[] all = folder.list();
                listed = all != null || !folder.exists();
                if (all != null) for (String name : all)
                    if (name.matches("[0-9]+(?:\\.old)?") && holds(new File(folder, name))) names.add(name.replace(".old", ""));
            }
            handler.post(() -> done.accept(listed ? names : null));
        });
    }

    static boolean among(Set<String> names, String link) { return names.contains(id(link)); }

    boolean busy(String link) {
        File place = place(link);
        synchronized (Copies.class) { return place != null && JOBS.containsKey(place.getPath()); }
    }

    // What a copy may hold

    private static JSONObject only(JSONObject from, String[] names) throws JSONException {
        JSONObject out = new JSONObject();
        for (String name : names) if (from.has(name)) out.put(name, from.get(name));
        return out;
    }

    /** The article itself. Who was signed in, what they liked and what others answered stay out. */
    private static JSONObject open(JSONObject page) throws JSONException {
        JSONArray rows = page.getJSONArray("rows"), own = new JSONArray();
        // Comments follow the actions. They belong to other people and stay on Substack.
        for (int i = 0; i < rows.length() && !rows.getJSONObject(i).optString("kind").equals("actions"); i++)
            own.put(only(rows.getJSONObject(i), ROW));
        JSONObject about = page.optJSONObject("about"), out = only(page, PAGE).put("rows", own);
        if (about != null) out.put("about", only(about, ABOUT));
        return out;
    }

    /** Writes the post with the pictures it shows. A copy without some pictures still counts. */
    void keep(String link, JSONObject page, Consumer<Boolean> done) {
        File place = place(link);
        if (place == null || !allowed(page)) return;
        Job job = new Job();
        synchronized (Copies.class) { if (JOBS.putIfAbsent(place.getPath(), job) != null) return; }
        File part;
        synchronized (Copies.class) {
            part = new File(place.getPath() + "-" + ++writes + ".part");
            LAST.put(place.getPath(), writes);
        }
        byte[] words;
        Set<String> pictures = new LinkedHashSet<>();
        try {
            JSONObject post = open(page), about = post.optJSONObject("about");
            if (about != null) for (String name : new String[]{"cover", "logo", "face", "avatar"}) pictures.add(about.optString(name));
            JSONArray rows = post.getJSONArray("rows");
            for (int i = 0; i < rows.length() && pictures.size() < PICTURES; i++)
                for (String name : new String[]{"src", "avatar"}) pictures.add(rows.getJSONObject(i).optString(name));
            words = post.put("copied", System.currentTimeMillis()).put(Access.MARK, true).toString().getBytes(StandardCharsets.UTF_8);
            pictures.remove("");
        } catch (JSONException damaged) { finish(place, job); done.accept(false); return; }
        // Pictures come over the network, so they never hold up the line that writes saved posts.
        Thread thread = new Thread(() -> {
            boolean kept = false;
            try {
                synchronized (Copies.class) {
                    if (job.cancelled) return;
                    // What earlier writes of this post left half done goes with it.
                    File[] halves = folder.listFiles((at, name) -> name.endsWith(".part") && post(new File(at, name)).equals(place));
                    if (halves != null) for (File half : halves) delete(half);
                    if (!part.mkdirs()) throw new IOException("No room");
                }
                for (String src : pictures) {
                    synchronized (Copies.class) { if (job.cancelled) return; }
                    byte[] image = Artwork.bytes(src);
                    // A picture the earlier copy has stays in the fresh one when it can't be loaded again.
                    if (image == null) image = earlier(place, Artwork.name(src));
                    if (image != null) Files.write(new File(part, Artwork.name(src)).toPath(), image);
                }
                try (FileOutputStream out = new FileOutputStream(new File(part, WORDS))) {
                    out.write(words);
                    out.getFD().sync();
                }
                synchronized (Copies.class) { kept = !job.cancelled && replace(place, part); }
            } catch (IOException | RuntimeException full) { /* Reported below. */ }
            finally {
                boolean stopped;
                synchronized (Copies.class) {
                    stopped = job.cancelled;
                    if (!kept) delete(part);
                    finish(place, job);
                }
                boolean whole = kept;
                if (!stopped) handler.post(() -> {
                    if (whole) unmarked.remove(id(link));
                    done.accept(whole);
                });
            }
        }, "offline-copy");
        thread.setDaemon(true);
        thread.start();
    }

    private static byte[] earlier(File place, String picture) {
        for (File copy : new File[]{place, spare(place)}) {
            try { return Files.readAllBytes(new File(copy, picture).toPath()); }
            catch (IOException none) { /* The other one may have it. */ }
        }
        return null;
    }

    private static void finish(File place, Job job) {
        synchronized (Copies.class) { JOBS.remove(place.getPath(), job); }
    }

    /** The earlier copy stays until the new one is in its place and was read back from there. */
    private static boolean replace(File place, File part) {
        File spare = spare(place);
        if (!sound(part)) return false;
        repair(place);
        if (place.exists()) {
            delete(spare);
            if (!place.renameTo(spare)) return false;
        }
        if (part.renameTo(place) && sound(place)) { delete(spare); return true; }
        delete(place);
        if (!place.exists()) spare.renameTo(place);
        return false;
    }

    /**
     * Decides between a copy and the spare an interrupted write left beside it. The spare goes only when the copy
     * reads well, and takes its place when only the spare does. When neither reads, both stay as they are. It runs only
     * when the person keeps this post again. Until then {@link #read} looks at both.
     */
    private static void repair(File place) {
        File spare = spare(place);
        if (!spare.exists()) return;
        if (sound(place)) { delete(spare); return; }
        if (place.exists() && sound(spare)) delete(place);
        if (!place.exists()) spare.renameTo(place);
    }

    /** Null when the copy can't be read. The file is left as it is. */
    void read(String link, Consumer<JSONObject> done) {
        File place = place(link);
        worker.execute(() -> {
            JSONObject page = null;
            File from = sound(place) ? place : spare(place);
            try { page = words(from); }
            catch (IOException | JSONException damaged) { /* Null says so. */ }
            if (page != null) shown.put(place, from);
            JSONObject found = page;
            handler.post(() -> done.accept(found));
        });
    }

    /** Copies that were read and don't say their post was open to everyone, so they never open without an account. */
    private final Set<String> unmarked = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Looks at the copy of a post on screen, so its menu can say what the copy lacks. */
    void look(String link) {
        if (has(link)) read(link, copy -> { if (copy == null || everyone(copy)) unmarked.remove(id(link)); else unmarked.add(id(link)); });
    }

    boolean unmarked(String link) { return unmarked.contains(id(link)); }

    /** The folder each copy was last read from, which can be the spare of an interrupted write. */
    private final Map<File, File> shown = new java.util.concurrent.ConcurrentHashMap<>();

    File pictures(String link) {
        File place = place(link);
        return place == null ? null : shown.getOrDefault(place, place);
    }

    /** Marks this moment. A copy that starts later is a new one. */
    int now() { synchronized (Copies.class) { return writes; } }

    private static boolean newer(File place, int moment) { return LAST.getOrDefault(place.getPath(), 0) > moment; }

    /** Tells if the copy is gone from the phone. */
    void remove(String link, Consumer<Boolean> done) {
        File place = place(link);
        if (place == null) return;
        int moment = now();
        synchronized (Copies.class) { stop(place.getPath()); }
        worker.execute(() -> {
            boolean gone;
            synchronized (Copies.class) { gone = newer(place, moment) || Erasure.gone(spare(place)) & Erasure.gone(place); }
            handler.post(() -> done.accept(gone));
        });
    }

    /** These posts were just taken out of Saved. Their copies stay as long as that can be undone. */
    Object leave(Collection<String> links) {
        Object ticket = new Object();
        synchronized (Copies.class) { for (String link : links) if (place(link) != null) LEAVING.put(place(link).getPath(), ticket); }
        return ticket;
    }

    /** Removes the copies once Undo is no longer offered, unless their posts came back. */
    void remove(Collection<String> links, Object ticket) {
        new Thread(() -> {
            synchronized (Copies.class) {
                for (String link : links) if (place(link) != null && LEAVING.remove(place(link).getPath(), ticket)) {
                    stop(place(link).getPath());
                    delete(spare(place(link)));
                    delete(place(link));
                }
            }
        }, "offline-copy-removal").start();
    }

    /** The copies of posts that are saved now stay. */
    void returned(Set<String> saved) {
        synchronized (Copies.class) {
            if (LEAVING.keySet().stream().noneMatch(path -> path.startsWith(folder.getPath() + "/"))) return;
            for (String link : saved) if (place(link) != null) LEAVING.remove(place(link).getPath());
        }
    }

    /** Every copy that was here at that moment. For a confirmed Delete all, on the worker. True when they are gone. */
    boolean clear(int moment) {
        synchronized (Copies.class) {
            LEAVING.keySet().removeIf(path -> path.startsWith(folder.getPath() + "/"));
            for (String path : new java.util.ArrayList<>(JOBS.keySet()))
                if (path.startsWith(folder.getPath() + "/") && !newer(new File(path), moment)) stop(path);
            if (!folder.exists()) return true;
            File[] places = folder.listFiles();
            if (places == null) return false;
            boolean gone = true;
            for (File at : places) if (!newer(post(at), moment)) gone &= Erasure.gone(at);
            return gone;
        }
    }

    /** The post a file belongs to, also for one that is half written. */
    private File post(File at) { return new File(folder, at.getName().replaceFirst("(?:-[0-9]+)?\\.(?:part|old)$", "")); }

    private static void stop(String path) {
        Job job = JOBS.remove(path);
        if (job != null) job.cancelled = true;
    }

    private static Set<String> names(Set<String> links) {
        Set<String> names = new LinkedHashSet<>();
        for (String link : links) names.add(id(link));
        return names;
    }

    private boolean unlisted(File at, Set<String> names) {
        File place = post(at);
        return (at.getName().endsWith(".part") || !names.contains(place.getName())) && !LEAVING.containsKey(place.getPath()) && !JOBS.containsKey(place.getPath());
    }

    /** The files of copies no saved post asked for, as they were counted. */
    record Leftovers(Set<String> files, int posts, int moment) { }

    /** What became of counted files: all gone, some kept because they changed or are wanted again, or some that wouldn't go. */
    enum Swept {
        GONE, KEPT, STUCK;
        Swept and(Swept other) { return compareTo(other) < 0 ? other : this; }
    }

    /** Looks for copies no saved post asks for, and for what an interrupted write left half done. The answer is null when the phone can't list them. */
    void unlisted(Set<String> links, Consumer<Leftovers> done) {
        Set<String> names = names(links);
        worker.execute(() -> {
            Set<String> files = new LinkedHashSet<>(), posts = new LinkedHashSet<>();
            Leftovers found;
            synchronized (Copies.class) {
                File[] places = folder.listFiles();
                if (places != null) for (File at : places) if (unlisted(at, names)) {
                    files.add(at.getName());
                    posts.add(post(at).getName());
                }
                found = places == null && folder.exists() ? null : new Leftovers(files, posts.size(), writes);
            }
            handler.post(() -> done.accept(found));
        });
    }

    /** Deletes the counted files and no others, unless a post has asked for one since. Only the person's own choice may run this. */
    void sweep(Leftovers counted, Set<String> links, Consumer<Swept> done) {
        Set<String> names = names(links);
        worker.execute(() -> {
            Swept all = Swept.GONE;
            synchronized (Copies.class) {
                for (String name : counted.files()) {
                    File at = new File(folder, name);
                    if (!at.exists()) continue;
                    if (!unlisted(at, names) || newer(post(at), counted.moment())) all = all.and(Swept.KEPT);
                    else if (!Erasure.gone(at)) all = Swept.STUCK;
                }
            }
            Swept swept = all;
            handler.post(() -> done.accept(swept));
        });
    }

    /** Stops every write for this account and removes its copies. True when nothing is left. */
    static boolean erase(File home, String owner) {
        File folder = folder(home, owner);
        synchronized (Copies.class) {
            LEAVING.keySet().removeIf(path -> path.startsWith(folder.getPath() + "/"));
            for (String path : new java.util.ArrayList<>(JOBS.keySet())) if (path.startsWith(folder.getPath() + "/")) stop(path);
            return Erasure.gone(folder);
        }
    }

    /** Counts files, so it runs on a worker. */
    long bytes() throws IOException { return size(folder); }

    /** What a file or a folder takes. One that isn't there takes nothing, but one that can't be read is an error, not a zero. */
    static long size(File at) throws IOException {
        if (at.isDirectory()) {
            File[] inside = at.listFiles();
            if (inside == null) throw new IOException("Unreadable folder");
            long total = 0;
            for (File file : inside) total += size(file);
            return total;
        }
        try { return java.nio.file.Files.size(at.toPath()); }
        catch (java.nio.file.NoSuchFileException gone) { return 0; }
    }

    static void delete(File at) {
        File[] inside = at.listFiles();
        if (inside != null) for (File file : inside) delete(file);
        at.delete();
    }
}
