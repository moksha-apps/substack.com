package applet;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Episodes kept on the phone for one account. Only recordings Substack offers to everyone are fetched, from a
 * public address without any cookies. Paid episodes and private feeds never reach this class.
 */
final class Downloads {
    private static final long LARGEST = 600L << 20, SPARE = 100L << 20;
    private static final String UNKEPT_NAME = "This phone couldn't keep the name";
    private static final String UNKEPT = "This phone couldn't keep the episode";

    /** One download, waiting or running. */
    static final class Job {
        final String id;
        /** Marks the temporary file and the entry of this download, so it never touches those of another one. */
        final String key = java.util.UUID.randomUUID().toString();
        /** What was asked for, until Substack's current record of the episode takes its place. */
        JSONObject row;
        private volatile String sound;
        /** The fingerprint of what arrived. */
        private volatile String digest = "";
        volatile long received, total;
        volatile boolean stopped;
        /** The recording is whole, listed and there to stay. Decided with the files and not on the screen. */
        private volatile boolean accepted;
        /** Added by the setting and not by a tap, so the setting and the connection are looked at before every request. */
        final boolean automatic;
        /** Everything it asks of the network. */
        private final Call call = new Call();
        /** The person gave up an earlier download that can't be read. */
        final boolean replace;
        Job(String id, JSONObject row, boolean automatic, boolean replace) { this.id = id; this.row = row; this.automatic = automatic; this.replace = replace; }
    }

    /** Temporary files that a download in this process still writes. */
    private static final java.util.Set<String> WRITING = new java.util.HashSet<>();

    final String owner;
    private final Reader reader;
    private final SharedPreferences index;
    private final File folder;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final LinkedHashMap<String, JSONObject> kept = new LinkedHashMap<>();
    private final LinkedHashMap<String, Job> jobs = new LinkedHashMap<>();
    private Job running;
    private boolean closed, loaded;
    private final Executor worker;
    /** Redraws whatever shows the list. */
    Runnable watcher;
    /** The open list. While the account is checked again it stays, without names and history that need a proof. */
    Panel page;

    /**
     * What Substack said since the applet started about recordings whose record doesn't say that they are open to
     * everyone. It is only known here until the person keeps the name.
     */
    private static final Map<String, JSONObject> SAID = new java.util.HashMap<>();

    /** The index and its files are compared on a worker. Until then nothing counts as downloaded. */
    Downloads(Reader reader, String owner, Executor worker) {
        this.reader = reader;
        this.owner = owner;
        this.worker = worker;
        index = Prefs.of(reader.app, "downloads-" + owner);
        folder = new File(reader.app.getNoBackupFilesDir(), "episodes-" + owner);
        worker.execute(() -> {
            LinkedHashMap<String, JSONObject> found = new LinkedHashMap<>();
            synchronized (Downloads.class) {
                // Opening only reads. An entry that can't be read or fits no file is left out, and stays as it is.
                for (String id : index.getAll().keySet()) {
                    JSONObject row = find(reader.app, owner, id);
                    if (row != null) found.put(id, row);
                }
            }
            handler.post(() -> {
                if (closed) return;
                kept.putAll(found);
                loaded = true;
                if (!found.isEmpty()) reader.downloaded();
                changed();
                ask(new ArrayList<>(found.keySet()));
            });
        });
    }

    /** Names kept on less than Substack's full word stay hidden. Each is asked about again, one at a time. */
    private void ask(List<String> ids) {
        ids.removeIf(id -> !kept.containsKey(id) || Access.marked(kept.get(id)));
        ask(ids, 0);
    }

    private void ask(List<String> ids, int at) {
        while (at < ids.size() && !kept.containsKey(ids.get(at))) at++;
        if (closed || at >= ids.size() || reader.app.offline()) return;
        String id = ids.get(at);
        int next = at + 1;
        Episode.find(id, found -> {
            if (closed) return;
            if (!kept.containsKey(id) || !confirm(owner, id, found.row())) { if (found.reached()) ask(ids, next); return; }
            // The file on the phone is looked at again before its name counts.
            worker.execute(() -> {
                JSONObject row = find(reader.app, owner, id);
                handler.post(() -> {
                    if (closed) return;
                    if (row != null && kept.containsKey(id)) {
                        kept.put(id, row);
                        reader.downloaded();
                        changed();
                    }
                    ask(ids, next);
                });
            });
        });
    }

    /** Notes that Substack names this recording to everyone now. The record on the phone stays as it is. */
    static boolean confirm(String owner, String id, JSONObject said) {
        if (said == null) return false;
        synchronized (Downloads.class) { SAID.put(owner + "/" + id, said); }
        return true;
    }

    /**
     * Substack answered that this very recording is no longer open to everyone, so it stays with its proved owner. The
     * answer says nothing about another one that took its place meanwhile.
     */
    static void withdraw(android.content.Context app, String owner, String id, JSONObject about) {
        synchronized (Downloads.class) {
            JSONObject said = SAID.get(owner + "/" + id);
            if (said != null && said.optString("sound").equals(about.optString("sound"))) SAID.remove(owner + "/" + id);
            JSONObject row = stored(app, owner, id);
            if (row == null || !Access.marked(row) || !row.optString("sound").equals(about.optString("sound"))
                || !row.optString("job").equals(about.optString("job")) || row.optLong("bytes") != about.optLong("bytes")) return;
            row.remove(Access.MARK);
            Prefs.of(app, "downloads-" + owner).edit().putString(id, row.toString()).apply();
        }
    }

    /** Whether Substack confirmed a name that the record on the phone doesn't have yet. */
    boolean nameless(String id) {
        synchronized (Downloads.class) {
            JSONObject row = kept.containsKey(id) ? stored(reader.app, owner, id) : null;
            return row != null && !Access.marked(row) && Access.marked(kept.get(id));
        }
    }

    /** Writes that name down for one recording. Only the person's own choice may run this. */
    void keepName(String id) {
        synchronized (Downloads.class) {
            JSONObject row = nameless(id) ? find(reader.app, owner, id) : null;
            if (row == null || !index.edit().putString(id, row.toString()).commit()) { reader.notice(UNKEPT_NAME); return; }
        }
        reader.notice("The name is kept with the download");
    }

    /** Takes the record of one recording again after it changed while it played. */
    void reread(String id) {
        if (closed || !kept.containsKey(id)) return;
        worker.execute(() -> {
            JSONObject row = find(reader.app, owner, id);
            handler.post(() -> {
                if (closed || row == null || !kept.containsKey(id) || Access.marked(row) == Access.marked(kept.get(id))) return;
                kept.put(id, row);
                reader.downloaded();
                changed();
            });
        });
    }

    /** Whether the file is as long as its record says. A shorter or longer one is damaged or belongs to something else. */
    private static boolean fits(JSONObject row, File at) { return row.optLong("bytes") > 0 && row.optLong("bytes") == at.length(); }

    /**
     * Files here that no record stands for: recordings that the list doesn't name or names with another size, and
     * what an interrupted download left. They stay until the person deletes them, as the list may be what is missing.
     */
    private boolean unlisted(File at) {
        String name = at.getName();
        if (name.endsWith(".part")) return !WRITING.contains(at.getPath());
        int end = name.indexOf(".audio");
        if (end < 0) return false;
        String id = name.substring(0, end);
        return find(reader.app, owner, id) == null || !sound(reader.app, owner, id).equals(at);
    }

    /** Tells one file from another that took its name. */
    private static String print(File at) { return at.length() + "-" + at.lastModified(); }

    /** The names of those recordings with what each file looked like. The answer is null when the phone can't list them. */
    void unlisted(java.util.function.Consumer<Map<String, String>> done) {
        worker.execute(() -> {
            Map<String, String> found = new LinkedHashMap<>();
            boolean read;
            synchronized (Downloads.class) {
                File[] files = folder.listFiles();
                read = files != null || !folder.exists();
                if (files != null) for (File one : files) if (unlisted(one)) found.put(one.getName(), print(one));
            }
            handler.post(() -> { if (!closed) done.accept(read ? found : null); });
        });
    }

    /** Deletes the counted recordings and no others. Only the person's own choice may run this. */
    void dropUnlisted(Map<String, String> counted, java.util.function.Consumer<Copies.Swept> done) {
        worker.execute(() -> {
            Copies.Swept all = Copies.Swept.GONE;
            synchronized (Downloads.class) {
                for (Map.Entry<String, String> one : counted.entrySet()) {
                    File at = new File(folder, one.getKey());
                    if (!at.exists()) continue;
                    if (!unlisted(at) || !print(at).equals(one.getValue())) all = all.and(Copies.Swept.KEPT);
                    else if (!at.delete()) all = Copies.Swept.STUCK;
                }
            }
            Copies.Swept swept = all;
            handler.post(() -> { if (!closed) done.accept(swept); });
        });
    }

    static String id(JSONObject row) { return id(row.optString("target")); }

    static String id(String target) {
        return target.matches("(?:https://substack\\.com)?/(?:home|inbox)/post/(?:p-)?[0-9]{1,24}")
            ? target.substring(target.lastIndexOf('/') + 1).replaceFirst("^p-", "") : "";
    }

    private File file(String id) { return new File(folder, id + ".audio"); }
    /** Where an unlisted recording waits while another one takes its name. */
    private File spare(String id) { return new File(folder, id + ".audio.old"); }

    /** Whether the recording is there, its record can be read and names exactly this many bytes. An empty file is no recording. */
    private boolean whole(String id) {
        JSONObject row = stored(reader.app, owner, id);
        return row != null && fits(row, file(id));
    }

    /** Ends a replacement. The earlier recording goes only once the new one is whole. Otherwise it takes its place back. */
    private boolean settle(String id) {
        File spare = spare(id);
        if (!spare.isFile()) return true;
        if (whole(id)) return spare.delete();
        if (find(reader.app, owner, id) != null) return !file(id).exists() && spare.renameTo(file(id)); // The record is for the earlier one.
        // The record goes first, so it never names the earlier recording.
        if (index.contains(id) && !index.edit().remove(id).commit()) return false;
        return spare.renameTo(file(id));
    }

    /** Takes a new recording back out. The earlier one returns if there was one. */
    private void withdraw(String id) {
        boolean out = index.edit().remove(id).commit();
        if (!spare(id).isFile()) file(id).delete();
        else if (out) settle(id); // Otherwise both files stay, and the next start decides between them.
    }

    /** Whether what is listed is the recording this download put there or found there, and all of it. */
    private boolean arrived(Job job) {
        JSONObject listed = find(reader.app, owner, job.id);
        return listed != null && listed.optString("job").equals(job.row.optString("job")) && whole(job.id);
    }

    private static File file(android.content.Context app, String owner, String id) {
        return new File(new File(app.getNoBackupFilesDir(), "episodes-" + owner), id + ".audio");
    }

    /** The file that the record of an episode stands for. An interrupted replacement can have left it beside its place. */
    static File sound(android.content.Context app, String owner, String id) {
        File at = file(app, owner, id), spare = new File(at.getPath() + ".old");
        JSONObject row = stored(app, owner, id);
        return row != null && !fits(row, at) && fits(row, spare) ? spare : at;
    }

    private static JSONObject stored(android.content.Context app, String owner, String id) {
        try {
            String saved = Prefs.of(app, "downloads-" + owner).getString(id, null);
            return saved == null ? null : new JSONObject(saved);
        } catch (JSONException | ClassCastException damaged) { return null; }
    }

    /** The record of a download with the very file it names, or why the two can't be told to belong together. */
    record Match(JSONObject row, File file, String trouble, String print) { }

    /**
     * Compares a download with its record before it plays. Null means that there is none, or that its file is missing
     * or damaged. Nothing is changed or removed here, whatever it finds.
     */
    static Match match(android.content.Context app, String owner, String id) {
        synchronized (Downloads.class) {
            JSONObject row = find(app, owner, id);
            if (row == null) return null;
            File at = file(app, owner, id), spare = new File(at.getPath() + ".old");
            boolean one = !(fits(row, at) && fits(row, spare)), own = id.equals(id(row)) && row.optString("sound").matches("[0-9a-f-]{36}");
            File file = fits(row, at) ? at : spare;
            // Since the record notes when the recording arrived, another one of the same length shows as well.
            own &= !row.has("made") || row.optLong("made") == file.lastModified();
            return one && own ? new Match(row, file, "", print(file))
                : new Match(row, null, !one ? "This phone has two files for this episode and can't tell which one is right, so neither is played."
                    : "The file on this phone doesn't match its record, so it isn't played.", "");
        }
    }

    /** An open file with the fingerprint of its bytes. What plays is read from this very file, whatever has its name later. */
    record Opened(java.io.FileInputStream file, String digest, Word word) {
        void close() { try { file.close(); } catch (IOException gone) { /* Nothing was written to it. */ } }
    }

    /**
     * What is known about the bytes of a file. Known ones are those that arrived from Substack, or that the person
     * vouched for. A download from before fingerprints were kept is unproved, and other ones than those that arrived are wrong.
     */
    enum Word { KNOWN, UNPROVED, WRONG }

    /**
     * Opens the very file that was matched and reads all of it. Nothing when another one took its place since, or when
     * nobody waits for it any more.
     */
    static Opened open(android.content.Context app, String owner, String id, Match seen, java.util.function.BooleanSupplier wanted) throws IOException {
        java.io.FileInputStream file;
        JSONObject row;
        synchronized (Downloads.class) {
            Match now = match(app, owner, id);
            if (now == null || now.file() == null || !now.row().optString("job").equals(seen.row().optString("job")) || !now.print().equals(seen.print())) return null;
            row = now.row();
            file = new java.io.FileInputStream(now.file());
        }
        boolean whole = false;
        try {
            java.security.MessageDigest all = sha();
            byte[] buffer = new byte[1 << 18];
            for (int n; (n = file.read(buffer)) != -1;) {
                if (!wanted.getAsBoolean()) return null;
                all.update(buffer, 0, n);
            }
            file.getChannel().position(0);
            whole = true;
            String digest = hex(all), arrived = row.optString("digest");
            return new Opened(file, digest, !arrived.isEmpty() ? digest.equals(arrived) ? Word.KNOWN : Word.WRONG
                : digest.equals(row.optString("vouched")) ? Word.KNOWN : Word.UNPROVED);
        } finally { if (!whole) file.close(); }
    }

    /** The person said to play exactly these bytes. */
    static void vouch(android.content.Context app, String owner, String id, Match seen, String digest) {
        if (!seen.row().optString("digest").isEmpty()) return;
        note(app, owner, id, seen.row(), row -> row.put("vouched", digest));
    }

    private static java.security.MessageDigest sha() {
        try { return java.security.MessageDigest.getInstance("SHA-256"); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    private static String hex(java.security.MessageDigest all) {
        StringBuilder out = new StringBuilder();
        for (byte one : all.digest()) out.append(Character.forDigit(one >> 4 & 15, 16)).append(Character.forDigit(one & 15, 16));
        return out.toString();
    }

    /** The other recording that Substack gave out for this episode, unless the person has chosen the one on the phone since. */
    static String rival(JSONObject row) {
        String other = row.optString("rival");
        return other.equals(row.optString("chosen")) ? "" : other;
    }

    /** Notes what Substack gives out now beside the record of the same recording. Nothing is removed. */
    static void compare(android.content.Context app, String owner, String id, JSONObject about, String sound) {
        note(app, owner, id, about, row -> { if (sound.equals(row.optString("sound"))) { row.remove("rival"); row.remove("chosen"); } else row.put("rival", sound); });
    }

    /** The person wants the recording on the phone, although Substack gives out this other one. Both stay. */
    static void choose(android.content.Context app, String owner, String id, JSONObject about) {
        note(app, owner, id, about, row -> row.put("chosen", row.optString("rival")));
    }

    private interface Change { void to(JSONObject row) throws JSONException; }

    private static void note(android.content.Context app, String owner, String id, JSONObject about, Change change) {
        synchronized (Downloads.class) {
            JSONObject row = stored(app, owner, id);
            if (row == null || !row.optString("job").equals(about.optString("job")) || row.optLong("bytes") != about.optLong("bytes")) return;
            String before = row.toString();
            try { change.to(row); } catch (JSONException impossible) { throw new AssertionError(impossible); }
            if (!row.toString().equals(before)) Prefs.of(app, "downloads-" + owner).edit().putString(id, row.toString()).apply();
        }
    }

    /** One finished download, looked up on the phone itself so it can be played while no page is open. */
    static JSONObject find(android.content.Context app, String owner, String id) {
        JSONObject row = id.isEmpty() ? null : stored(app, owner, id);
        if (row == null || !fits(row, sound(app, owner, id))) return null;
        if (Access.marked(row)) return row;
        synchronized (Downloads.class) {
            JSONObject said = SAID.get(owner + "/" + id);
            if (said == null || !Access.marked(said) || !said.optString("sound").equals(row.optString("sound"))) return row;
            try { for (String name : new String[]{"headline", "text", "pub", "cover", Access.MARK}) row.put(name, said.get(name)); }
            catch (JSONException impossible) { throw new AssertionError(impossible); }
        }
        return row;
    }

    boolean has(JSONObject row) { return kept.containsKey(id(row)); }
    boolean busy(JSONObject row) { return jobs.containsKey(id(row)); }
    boolean offered(JSONObject row) { return !id(row).isEmpty() && row.optString("sound").matches("[0-9a-f-]{36}"); }
    List<JSONObject> list() { return new ArrayList<>(kept.values()); }
    List<Job> waiting() { return new ArrayList<>(jobs.values()); }

    long bytes() {
        long all = 0;
        for (JSONObject row : kept.values()) all += row.optLong("bytes");
        return all;
    }

    /** Whether a download nobody tapped for may still use the connection. A missing setting means no. */
    private boolean allowed() {
        var network = reader.app.getSystemService(android.net.ConnectivityManager.class);
        return reader.prefs.getBoolean("autoDownload", false) && network != null && network.getActiveNetwork() != null && !network.isActiveNetworkMetered();
    }

    /** Drops a waiting automatic download without a word once it may no longer run. */
    private boolean lapsed(Job job) {
        if (job.automatic && !allowed()) job.stopped = true;
        return job.stopped;
    }

    /** Quietly means that the setting asks and not a tap. */
    void start(JSONObject row, boolean quietly) { start(row, quietly, false); }

    /** An earlier download can still be there with a record that doesn't read or doesn't fit it. */
    private boolean unreadable(String id) {
        synchronized (Downloads.class) {
            return find(reader.app, owner, id) == null
                && (index.contains(id) && stored(reader.app, owner, id) == null || file(id).exists() || spare(id).exists());
        }
    }

    private void start(JSONObject row, boolean quietly, boolean replace) {
        if (quietly && !allowed()) return;
        String id = id(row);
        if (closed || has(row) || busy(row) || !offered(row)) return;
        if (!loaded) { if (!quietly) reader.notice("Downloads are still opening. Try again in a moment."); return; }
        if (reader.app.offline()) { if (!quietly) reader.notice("You're offline. Download this when you're connected."); return; }
        if (!replace && unreadable(id)) {
            // What is there stays until the person gives it up.
            if (!quietly) reader.readerDialog().setTitle("Replace the earlier download?")
                .setMessage("This phone has a download of this episode that can't be read. A new one takes its place once it is whole.")
                .setNegativeButton("Keep it", null).setPositiveButton("Replace", (d, i) -> { if (!closed) start(row, false, true); }).show();
            return;
        }
        JSONObject copy = new JSONObject();
        try {
            for (String name : new String[]{"target", "headline", "text", "pub", "home", "author", "cover", "src", "seconds", "when", "stamp", "sound"})
                if (row.has(name)) copy.put(name, row.get(name));
            copy.put("kind", "episode");
        } catch (JSONException impossible) { return; }
        jobs.put(id, new Job(id, copy, quietly, replace));
        if (!quietly) reader.notice("Downloading", "View", reader::downloads);
        next();
        changed();
    }

    void cancel(Job job) {
        job.stopped = true;
        job.call.end();
        jobs.remove(job.id);
        changed();
    }

    void remove(List<JSONObject> rows) {
        synchronized (Downloads.class) {
            for (JSONObject row : rows) {
                String id = id(row);
                kept.remove(id);
                index.edit().remove(id).apply();
                SAID.remove(owner + "/" + id);
                spare(id).delete();
                file(id).delete();
            }
        }
        reader.downloaded();
        changed();
    }

    void close() {
        closed = true;
        shut();
        for (Job job : waiting()) cancel(job);
        handler.removeCallbacksAndMessages(null);
    }

    /** Closes the open list at once. */
    void shut() {
        if (page != null) page.finish();
    }

    /** The list, or what may be shown of it, isn't what it was. */
    void changed() { if (watcher != null) watcher.run(); }

    private void next() {
        if (running != null || closed || jobs.isEmpty()) return;
        Job job = running = jobs.values().iterator().next();
        handler.postDelayed(this::tick, 400);
        if (lapsed(job)) { handler.post(() -> finish(job, "")); return; }
        // An episode can close or get another recording after it was listed, so every download asks again.
        Episode.find(job.id, job.call, found -> {
            if (closed || lapsed(job)) { finish(job, ""); return; }
            if (found.row() == null) {
                finish(job, switch (found.end()) {
                    case UNREACHED -> "Substack didn't answer. The episode wasn't downloaded.";
                    case CLOSED, GONE -> found.why() + " It wasn't downloaded.";
                    default -> "The applet can't verify the full recording, so it wasn't downloaded. " + found.why();
                });
                return;
            }
            // The name and the recording come from the same answer. What the list said about it is not kept.
            try { job.row = found.row().put("target", job.row.optString("target")); }
            catch (JSONException impossible) { throw new AssertionError(impossible); }
            job.sound = job.row.optString("sound");
            new Thread(() -> {
                String problem = fetch(job);
                handler.post(() -> finish(job, problem));
            }, "episode-download").start();
        });
    }

    private void tick() {
        if (running == null || closed) return;
        changed();
        handler.postDelayed(this::tick, 400);
    }

    private void finish(Job job, String problem) {
        if (running == job) running = null;
        if (jobs.get(job.id) == job) jobs.remove(job.id);
        // The person can have gone to another account meanwhile, which has downloads of its own.
        boolean seen = !closed && reader.app.shelf != null && reader.app.shelf.downloads == this;
        if (job.accepted) {
            // It can be stopped a moment after it was finished. It is here then, so the list says so.
            kept.put(job.id, job.row);
            if (seen && !job.stopped) reader.notice("Downloaded", "View", reader::downloads);
        } else if (!seen || job.stopped) { /* Nothing of it is left. */ }
        else if (!problem.isEmpty()) reader.notice(problem, "Try again", () -> start(job.row, false, job.replace));
        else reader.notice(UNKEPT, "Try again", () -> start(job.row, false, job.replace));
        reader.downloaded();
        next();
        changed();
    }

    /**
     * Ends the download next to the files, so a closed screen can neither keep a stopped one nor lose a finished one.
     * It runs under the lock that also covers {@link #list}. The same episode from another download is left alone.
     */
    private boolean conclude(Job job) {
        if (!job.stopped && arrived(job) && settle(job.id)) return job.accepted = true;
        JSONObject listed = find(reader.app, owner, job.id);
        if (listed != null && job.key.equals(listed.optString("job"))) withdraw(job.id);
        return false;
    }

    /**
     * Puts the file that arrived in its place and lists it, under the lock a removal takes. One that can't be listed
     * is not kept, as nothing could play or remove it. An episode that another download listed first is used as it is.
     * An earlier recording waits beside it until the download is accepted.
     */
    private boolean list(File part, Job job) {
        JSONObject listed = find(reader.app, owner, job.id);
        if (listed != null) { job.row = listed; return true; }
        if (!job.replace && unreadable(job.id)) return false;
        if (job.received <= 0 || part.length() != job.received || !settle(job.id)) return false;
        boolean before = file(job.id).exists();
        // A record without its file must not name the new one.
        if (!before && index.contains(job.id) && !index.edit().remove(job.id).commit()) return false;
        if (before && !file(job.id).renameTo(spare(job.id))) return false;
        if (!part.renameTo(file(job.id))) { settle(job.id); return false; }
        try {
            job.row = new JSONObject(job.row.toString()).put("bytes", job.received).put("digest", job.digest).put("job", job.key)
                .put("made", file(job.id).lastModified());
            if (index.edit().putString(job.id, job.row.toString()).commit() && whole(job.id)) return true;
        } catch (JSONException impossible) { /* Treated as unlisted. */ }
        withdraw(job.id);
        return false;
    }

    /** Returns what went wrong in words, or nothing when the whole file arrived. */
    private String fetch(Job job) {
        File part = new File(folder, job.id + "-" + job.key + ".part");
        try {
            synchronized (Downloads.class) {
                if (job.stopped) return "";
                if (!folder.isDirectory() && !folder.mkdirs()) return "This phone couldn't make room for the episode";
                // What an earlier try at this episode left half done goes with this one.
                File[] halves = folder.listFiles((at, name) -> name.startsWith(job.id + "-") && name.endsWith(".part"));
                if (halves != null) for (File half : halves) if (!WRITING.contains(half.getPath())) half.delete();
                WRITING.add(part.getPath());
            }
            // The way to the file is a secret for one request, so it stays in this method.
            for (String kept = ""; ;) {
                boolean led = !kept.isEmpty();
                if (lapsed(job)) return "";
                HttpsURLConnection connection = (HttpsURLConnection) new URL(led ? kept : Access.source(job.sound)).openConnection();
                job.call.begin(connection);
                connection.setInstanceFollowRedirects(false);
                connection.setUseCaches(false);
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(20000);
                connection.setRequestProperty("Accept-Encoding", "identity");
                int status = connection.getResponseCode();
                if (!led) {
                    String next = connection.getHeaderField("Location");
                    job.call.shut(connection);
                    kept = Access.leads(status, next, job.id, job.sound, System.currentTimeMillis());
                    if (!kept.isEmpty()) continue;
                    return status >= 300 && status <= 308 ? "This episode is kept somewhere the applet doesn't download from" : "Substack didn't send this episode";
                }
                try {
                    if (status != 200) return "Substack didn't send this episode";
                    // Only a recording that comes as it is, with its length, can be told from one that broke off.
                    String packed = connection.getHeaderField("Content-Encoding");
                    if (packed != null && !packed.equalsIgnoreCase("identity")) return "Substack sent this episode in a form that can't be checked";
                    long length = connection.getContentLengthLong();
                    if (length <= 0) return "Substack didn't say how long this recording is, so it can't be checked";
                    if (length > LARGEST) return "This episode is too large to download";
                    if (folder.getUsableSpace() < length + SPARE) return "Your phone is too full for this episode";
                    job.total = length;
                    copy(connection, part, job);
                    if (job.stopped) return "";
                    if (job.received != length) return "The download stopped early";
                    if (!audio(part)) return "Substack sent something that isn't a recording";
                } finally { job.call.shut(connection); }
                synchronized (Downloads.class) {
                    if (job.stopped) return "";
                    return list(part, job) && conclude(job) ? "" : UNKEPT;
                }
            }
        } catch (IOException | RuntimeException failure) {
            return job.stopped ? "" : "The download didn't finish";
        } finally {
            job.call.end();
            synchronized (Downloads.class) {
                part.delete();
                WRITING.remove(part.getPath());
            }
        }
    }

    /** Whether the phone's own reader finds sound in it. Until then an earlier recording stays where it is. */
    private static boolean audio(File at) {
        var reader = new android.media.MediaExtractor();
        try {
            reader.setDataSource(at.getPath());
            for (int i = 0; i < reader.getTrackCount(); i++) {
                String type = reader.getTrackFormat(i).getString(android.media.MediaFormat.KEY_MIME);
                if (type != null && type.startsWith("audio/")) return true;
            }
            return false;
        } catch (IOException | RuntimeException unreadable) { return false; }
        finally { reader.release(); }
    }

    private void copy(HttpsURLConnection connection, File part, Job job) throws IOException {
        java.security.MessageDigest seen = sha();
        try (InputStream in = connection.getInputStream(); FileOutputStream out = new FileOutputStream(part)) {
            byte[] buffer = new byte[65536];
            long asked = 0;
            for (int n; !job.stopped && (n = in.read(buffer)) != -1;) {
                // The phone can leave Wi-Fi halfway. An automatic download ends there.
                if (job.received - asked >= 1 << 20) { asked = job.received; if (lapsed(job)) return; }
                if (job.received + n > LARGEST) throw new IOException();
                out.write(buffer, 0, n);
                seen.update(buffer, 0, n);
                job.received += n;
            }
            out.getFD().sync();
            job.digest = hex(seen);
        }
    }
}
