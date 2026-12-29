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
        private volatile HttpsURLConnection connection;
        Job(String id, JSONObject row) { this.id = id; this.row = row; }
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
                for (Map.Entry<String, ?> entry : index.getAll().entrySet()) try {
                    if (file(entry.getKey()).isFile()) found.put(entry.getKey(), new JSONObject((String) entry.getValue()));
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
            });
        });
    }

    /** Recordings here that the list doesn't name. They stay until the person deletes them, as the list may be what is missing. */
    private File[] unlisted() {
        File[] found = folder.listFiles((at, name) -> name.endsWith(".audio") && !index.contains(name.substring(0, name.length() - 6)));
        return found == null ? new File[0] : found;
    }

    void unlisted(java.util.function.Consumer<Integer> done) {
        worker.execute(() -> {
            int count;
            synchronized (Downloads.class) { count = unlisted().length; }
            handler.post(() -> { if (!closed) done.accept(count); });
        });
    }

    /** Only the person's own choice may run this. */
    void dropUnlisted(java.util.function.Consumer<Boolean> done) {
        worker.execute(() -> {
            boolean gone = true;
            synchronized (Downloads.class) { for (File one : unlisted()) gone &= one.delete(); }
            boolean clean = gone;
            handler.post(() -> { if (!closed) done.accept(clean); });
        });
    }

    static String id(JSONObject row) { return id(row.optString("target")); }

    static String id(String target) {
        return target.matches("(?:https://substack\\.com)?/(?:home|inbox)/post/(?:p-)?[0-9]{1,24}")
            ? target.substring(target.lastIndexOf('/') + 1).replaceFirst("^p-", "") : "";
    }

    private File file(String id) { return new File(folder, id + ".audio"); }

    static File file(android.content.Context app, String owner, String id) {
        return new File(new File(app.getNoBackupFilesDir(), "episodes-" + owner), id + ".audio");
    }

    /** One finished download, looked up on the phone itself so it can be played while no page is open. */
    static JSONObject find(android.content.Context app, String owner, String id) {
        if (id.isEmpty() || !file(app, owner, id).isFile()) return null;
        try {
            String saved = app.getSharedPreferences("downloads-" + owner, android.content.Context.MODE_PRIVATE).getString(id, null);
            return saved == null ? null : new JSONObject(saved);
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

    void start(JSONObject row, boolean quietly) {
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
        jobs.put(id, new Job(id, copy));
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
        // An episode can close or get another recording after it was listed, so every download asks again.
        Episode.find(job.id, found -> {
            if (closed || job.stopped) { finish(job, ""); return; }
            if (found.row() == null) {
                finish(job, found.reached() ? "Substack doesn't offer this recording to everyone, so it can't be downloaded" : "Substack didn't answer. The episode wasn't downloaded.");
                return;
            }
            // The name and the recording come from the same answer. What the list said about it is not kept.
            try { job.row = found.row().put("target", job.row.optString("target")).put("everyone", true).put("whole", true); }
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
        if (job.stopped || closed) discard(job);
        else if (!problem.isEmpty()) reader.notice(problem, "Try again", () -> start(job.row, false));
        else {
            kept.put(job.id, job.row);
            reader.notice("Downloaded", "View", reader::downloads);
        }
        reader.downloaded();
        next();
        changed();
    }

    /** Takes back what a stopped download listed. The same episode from another download stays. */
    private void discard(Job job) {
        synchronized (Downloads.class) {
            JSONObject listed = find(reader.app, owner, job.id);
            if (listed == null || !job.key.equals(listed.optString("job"))) return;
            index.edit().remove(job.id).apply();
            file(job.id).delete();
        }
    }

    /**
     * Puts the file that arrived in its place and lists it, under the lock a removal takes. One that can't be listed
     * is not kept, as nothing could play or remove it. An episode that another download listed first is used as it is.
     */
    private boolean list(File part, Job job) {
        JSONObject listed = find(reader.app, owner, job.id);
        if (listed != null) { job.row = listed; return true; }
        if (!part.renameTo(file(job.id))) return false;
        try {
            job.row = new JSONObject(job.row.toString()).put("bytes", job.received).put("job", job.key);
            if (index.edit().putString(job.id, job.row.toString()).commit()) return true;
        } catch (JSONException impossible) { /* Treated as unlisted. */ }
        index.edit().remove(job.id).apply();
        file(job.id).delete();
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
                } finally { connection.disconnect(); }
                synchronized (Downloads.class) {
                    if (job.stopped) return "";
                    return list(part, job) ? "" : "This phone couldn't keep the episode";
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

    private static void copy(HttpsURLConnection connection, File part, Job job) throws IOException {
        try (InputStream in = connection.getInputStream(); FileOutputStream out = new FileOutputStream(part)) {
            byte[] buffer = new byte[65536];
            for (int n; !job.stopped && (n = in.read(buffer)) != -1;) {
                if (job.received + n > LARGEST) throw new IOException();
                out.write(buffer, 0, n);
                job.received += n;
            }
        }
    }
}
