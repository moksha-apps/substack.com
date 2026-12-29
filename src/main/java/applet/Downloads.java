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
    private static final String UNKEPT = "This phone couldn't keep the episode";

    /** One download, waiting or running. */
    static final class Job {
        final String id;
        /** Marks the temporary file and the entry of this download, so it never touches those of another one. */
        final String key = java.util.UUID.randomUUID().toString();
        /** What was asked for, until Substack's current record of the episode takes its place. */
        JSONObject row;
        private volatile String sound;
        volatile long received, total;
        volatile boolean stopped;
        /** The recording is whole, listed and there to stay. Decided with the files and not on the screen. */
        private volatile boolean accepted;
        /** Added by the setting and not by a tap, so the setting and the connection are looked at before every request. */
        final boolean automatic;
        private volatile HttpsURLConnection connection;
        Job(String id, JSONObject row, boolean automatic) { this.id = id; this.row = row; this.automatic = automatic; }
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

    /** The index and its files are compared on a worker. Until then nothing counts as downloaded. */
    Downloads(Reader reader, String owner, Executor worker) {
        this.reader = reader;
        this.owner = owner;
        this.worker = worker;
        index = reader.app.getSharedPreferences("downloads-" + owner, android.content.Context.MODE_PRIVATE);
        folder = new File(reader.app.getNoBackupFilesDir(), "episodes-" + owner);
        worker.execute(() -> {
            LinkedHashMap<String, JSONObject> found = new LinkedHashMap<>();
            synchronized (Downloads.class) {
                File[] spares = folder.listFiles((at, name) -> name.endsWith(".audio.old"));
                if (spares != null) for (File spare : spares) settle(spare.getName().substring(0, spare.getName().length() - 10));
                for (Map.Entry<String, ?> entry : index.getAll().entrySet()) try {
                    JSONObject row = new JSONObject((String) entry.getValue());
                    if (fits(row, file(entry.getKey()))) found.put(entry.getKey(), row);
                } catch (JSONException | ClassCastException damaged) { /* An entry that can't be read is left out. */ }
                File[] parts = folder.listFiles((at, name) -> name.endsWith(".part"));
                if (parts != null) for (File part : parts) if (!WRITING.contains(part.getPath())) part.delete();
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
        while (!ids.isEmpty() && (!kept.containsKey(ids.get(0)) || Access.marked(kept.get(ids.get(0))))) ids.remove(0);
        if (closed || ids.isEmpty() || reader.app.offline()) return;
        String id = ids.remove(0);
        Episode.find(id, found -> {
            if (closed) return;
            if (kept.containsKey(id) && confirm(reader.app, owner, id, found.row())) {
                JSONObject row = find(reader.app, owner, id);
                if (row != null) kept.put(id, row);
                reader.downloaded();
                changed();
            }
            if (found.reached()) ask(ids);
        });
    }

    /** Names a kept recording after Substack confirmed that this same one is open to everyone. */
    static boolean confirm(android.content.Context app, String owner, String id, JSONObject said) {
        synchronized (Downloads.class) {
            JSONObject row = find(app, owner, id);
            if (row == null || said == null || !said.optString("sound").equals(row.optString("sound")) || Access.marked(row)) return false;
            try { for (String name : new String[]{"headline", "text", "pub", "cover", Access.MARK}) row.put(name, said.get(name)); }
            catch (JSONException impossible) { throw new AssertionError(impossible); }
            app.getSharedPreferences("downloads-" + owner, android.content.Context.MODE_PRIVATE).edit().putString(id, row.toString()).apply();
            return true;
        }
    }

    /** Substack answered that this recording is no longer open to everyone, so it stays with its proved owner. */
    static void withdraw(android.content.Context app, String owner, String id) {
        synchronized (Downloads.class) {
            JSONObject row = find(app, owner, id);
            if (row == null || !Access.marked(row)) return;
            row.remove(Access.MARK);
            app.getSharedPreferences("downloads-" + owner, android.content.Context.MODE_PRIVATE).edit().putString(id, row.toString()).apply();
        }
    }

    /** Takes the record of one recording again after it changed while it played. */
    void reread(String id) {
        JSONObject row = kept.containsKey(id) ? find(reader.app, owner, id) : null;
        if (closed || row == null || Access.marked(row) == Access.marked(kept.get(id))) return;
        kept.put(id, row);
        reader.downloaded();
        changed();
    }

    /** Whether the file is as long as its record says. A shorter or longer one is damaged or belongs to something else. */
    private static boolean fits(JSONObject row, File at) { return row.optLong("bytes") > 0 && row.optLong("bytes") == at.length(); }

    /** Recordings here that the list doesn't name, or names with another size. They stay until the person deletes them, as the list may be what is missing. */
    private boolean unlisted(File at) {
        String name = at.getName();
        return name.endsWith(".audio") && find(reader.app, owner, name.substring(0, name.length() - 6)) == null;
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
        return find(reader.app, owner, id) != null;
    }

    /** Ends a replacement. The earlier recording goes only once the new one is whole. Otherwise it takes its place back. */
    private boolean settle(String id) {
        File spare = spare(id);
        if (!spare.isFile()) return true;
        if (whole(id)) return spare.delete();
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

    static File file(android.content.Context app, String owner, String id) {
        return new File(new File(app.getNoBackupFilesDir(), "episodes-" + owner), id + ".audio");
    }

    /** One finished download, looked up on the phone itself so it can be played while no page is open. */
    static JSONObject find(android.content.Context app, String owner, String id) {
        if (id.isEmpty()) return null;
        try {
            String saved = app.getSharedPreferences("downloads-" + owner, android.content.Context.MODE_PRIVATE).getString(id, null);
            JSONObject row = saved == null ? null : new JSONObject(saved);
            return row != null && fits(row, file(app, owner, id)) ? row : null;
        } catch (JSONException | ClassCastException damaged) { return null; }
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
    void start(JSONObject row, boolean quietly) {
        if (quietly && !allowed()) return;
        String id = id(row);
        if (closed || has(row) || busy(row) || !offered(row)) return;
        if (!loaded) { if (!quietly) reader.notice("Downloads are still opening. Try again in a moment."); return; }
        if (reader.app.offline()) { if (!quietly) reader.notice("You're offline. Download this when you're connected."); return; }
        JSONObject copy = new JSONObject();
        try {
            for (String name : new String[]{"target", "headline", "text", "pub", "home", "author", "cover", "src", "seconds", "when", "stamp", "sound"})
                if (row.has(name)) copy.put(name, row.get(name));
            copy.put("kind", "episode");
        } catch (JSONException impossible) { return; }
        jobs.put(id, new Job(id, copy, quietly));
        if (!quietly) reader.notice("Downloading", "View", reader::downloads);
        next();
        changed();
    }

    void cancel(Job job) {
        job.stopped = true;
        HttpsURLConnection connection = job.connection;
        if (connection != null) new Thread(connection::disconnect).start();
        jobs.remove(job.id);
        changed();
    }

    void remove(List<JSONObject> rows) {
        synchronized (Downloads.class) {
            for (JSONObject row : rows) {
                String id = id(row);
                kept.remove(id);
                index.edit().remove(id).apply();
                spare(id).delete();
                file(id).delete();
            }
        }
        reader.downloaded();
        changed();
    }

    void close() {
        closed = true;
        watcher = null;
        for (Job job : waiting()) cancel(job);
        handler.removeCallbacksAndMessages(null);
    }

    private void changed() { if (watcher != null) watcher.run(); }

    private void next() {
        if (running != null || closed || jobs.isEmpty()) return;
        Job job = running = jobs.values().iterator().next();
        handler.postDelayed(this::tick, 400);
        if (lapsed(job)) { handler.post(() -> finish(job, "")); return; }
        // An episode can close or get another recording after it was listed, so every download asks again.
        Episode.find(job.id, found -> {
            if (closed || lapsed(job)) { finish(job, ""); return; }
            if (found.row() == null) {
                finish(job, found.reached() ? "Substack doesn't offer this recording to everyone, so it can't be downloaded" : "Substack didn't answer. The episode wasn't downloaded.");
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
        if (job.accepted) {
            // It can be stopped a moment after it was finished. It is here then, so the list says so.
            kept.put(job.id, job.row);
            if (!job.stopped) reader.notice("Downloaded", "View", reader::downloads);
        } else if (job.stopped) { /* Nothing of it is left. */ }
        else if (!problem.isEmpty()) reader.notice(problem, "Try again", () -> start(job.row, false));
        else reader.notice(UNKEPT, "Try again", () -> start(job.row, false));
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
        if (job.received <= 0 || part.length() != job.received || !settle(job.id)) return false;
        boolean before = file(job.id).exists();
        // A record without its file must not name the new one.
        if (!before && index.contains(job.id) && !index.edit().remove(job.id).commit()) return false;
        if (before && !file(job.id).renameTo(spare(job.id))) return false;
        if (!part.renameTo(file(job.id))) { settle(job.id); return false; }
        try {
            job.row = new JSONObject(job.row.toString()).put("bytes", job.received).put("job", job.key);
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
                WRITING.add(part.getPath());
            }
            URL url = new URL("https://api.substack.com/api/v1/audio/upload/" + job.sound + "/src");
            for (int hop = 0; ; hop++) {
                if (lapsed(job)) return "";
                HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
                job.connection = connection;
                connection.setInstanceFollowRedirects(false);
                connection.setUseCaches(false);
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(20000);
                int status = connection.getResponseCode();
                if (status >= 301 && status <= 308 && hop < 3) {
                    url = new URL(url, String.valueOf(connection.getHeaderField("Location")));
                    connection.disconnect();
                    if (!url.getProtocol().equals("https") || !url.getAuthority().matches("(?:api\\.)?substack\\.com|substackcdn\\.com"))
                        return "This episode is kept somewhere the applet doesn't download from";
                    continue;
                }
                try {
                    if (status != 200) return "Substack didn't send this episode";
                    long length = connection.getContentLengthLong();
                    if (length > LARGEST) return "This episode is too large to download";
                    if (folder.getUsableSpace() < Math.max(length, 0) + SPARE) return "Your phone is too full for this episode";
                    job.total = Math.max(0, length);
                    copy(connection, part, job);
                    if (job.stopped) return "";
                    if (length > 0 && job.received != length) return "The download stopped early";
                    if (job.received == 0) return "Substack sent an empty recording";
                    if (!audio(part)) return "Substack sent something that isn't a recording";
                } finally { connection.disconnect(); }
                synchronized (Downloads.class) {
                    if (job.stopped) return "";
                    return list(part, job) && conclude(job) ? "" : UNKEPT;
                }
            }
        } catch (IOException | RuntimeException failure) {
            return job.stopped ? "" : "The download didn't finish";
        } finally {
            job.connection = null;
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
        try (InputStream in = connection.getInputStream(); FileOutputStream out = new FileOutputStream(part)) {
            byte[] buffer = new byte[65536];
            long asked = 0;
            for (int n; !job.stopped && (n = in.read(buffer)) != -1;) {
                // The phone can leave Wi-Fi halfway. An automatic download ends there.
                if (job.received - asked >= 1 << 20) { asked = job.received; if (lapsed(job)) return; }
                if (job.received + n > LARGEST) throw new IOException();
                out.write(buffer, 0, n);
                job.received += n;
            }
            out.getFD().sync();
        }
    }
}
