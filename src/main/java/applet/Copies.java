package applet;

import android.os.Handler;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Whole posts one account chose to keep on this phone, with their pictures. Only posts open to everyone. */
final class Copies {
    private static final int PICTURES = 40;
    private final File folder;
    private final Executor worker;
    private final Handler handler;
    private final Set<String> writing = new LinkedHashSet<>();
    /** When an account's files were last erased. A copy begun before that is never put in place. */
    static volatile long erased = System.nanoTime();

    Copies(File home, String owner, Executor worker, Handler handler) {
        folder = new File(home, "copies-" + owner);
        this.worker = worker;
        this.handler = handler;
    }

    static boolean allowed(JSONObject page) {
        return page != null && !page.optString("offlineText").isBlank() && !page.optBoolean("truncated");
    }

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
        return place != null && new File(place, "page").isFile();
    }

    boolean busy(String link) { return writing.contains(link); }

    /** Writes the post with the pictures it shows. A copy without some pictures still counts. */
    void keep(String link, JSONObject page, Consumer<Boolean> done) {
        File place = place(link);
        if (place == null || !allowed(page) || !writing.add(link)) return;
        String words;
        Set<String> pictures = new LinkedHashSet<>();
        try {
            JSONObject about = page.optJSONObject("about");
            if (about != null) for (String name : new String[]{"cover", "logo", "face", "avatar"}) pictures.add(about.optString(name));
            // Comments follow the actions. They belong to other people and stay on Substack.
            JSONArray rows = page.getJSONArray("rows"), own = new JSONArray();
            for (int i = 0; i < rows.length() && !rows.getJSONObject(i).optString("kind").equals("actions"); i++) {
                own.put(rows.getJSONObject(i));
                if (pictures.size() < PICTURES) for (String name : new String[]{"src", "avatar"}) pictures.add(rows.getJSONObject(i).optString(name));
            }
            words = new JSONObject(page.toString()).put("rows", own).put("more", false).put("copied", System.currentTimeMillis()).toString();
            pictures.remove("");
        } catch (JSONException damaged) { writing.remove(link); done.accept(false); return; }
        long started = System.nanoTime();
        // Pictures come over the network, so they never hold up the line that writes saved posts.
        Thread thread = new Thread(() -> {
            boolean ready = false;
            File part = new File(folder, place.getName() + ".part");
            try {
                delete(part);
                if (!part.mkdirs()) throw new IOException("No room");
                for (String src : pictures) {
                    byte[] image = Artwork.bytes(src);
                    if (image != null) Files.write(new File(part, Artwork.name(src)).toPath(), image);
                }
                Files.write(new File(part, "page").toPath(), words.getBytes(StandardCharsets.UTF_8));
                ready = true;
            } catch (IOException full) { /* Reported below. */ }
            boolean whole = ready;
            worker.execute(() -> {
                if (whole && started - erased > 0) delete(place);
                boolean kept = whole && started - erased > 0 && part.renameTo(place);
                if (!kept) delete(part);
                handler.post(() -> { writing.remove(link); done.accept(kept); });
            });
        }, "offline-copy");
        thread.setDaemon(true);
        thread.start();
    }

    /** Null when the copy can't be read. It is then removed, so nobody is sent to it again. */
    void read(String link, Consumer<JSONObject> done) {
        File place = place(link);
        worker.execute(() -> {
            JSONObject page = null;
            try { page = new JSONObject(new String(Files.readAllBytes(new File(place, "page").toPath()), StandardCharsets.UTF_8)); }
            catch (IOException | JSONException damaged) { delete(place); }
            JSONObject found = page;
            handler.post(() -> done.accept(found));
        });
    }

    File pictures(String link) { return place(link); }

    void remove(String link) {
        File place = place(link);
        if (place != null) worker.execute(() -> delete(place));
    }

    /** Drops copies whose saved post is gone. */
    void tidy(Set<String> links) {
        Set<String> names = new LinkedHashSet<>();
        for (String link : links) names.add(id(link));
        worker.execute(() -> {
            File[] places = folder.listFiles();
            if (places != null) for (File place : places) if (!names.contains(place.getName())) delete(place);
        });
    }

    long bytes() { return size(folder); }

    private static long size(File at) {
        File[] inside = at.listFiles();
        if (inside == null) return at.length();
        long total = 0;
        for (File file : inside) total += size(file);
        return total;
    }

    static void delete(File at) {
        File[] inside = at.listFiles();
        if (inside != null) for (File file : inside) delete(file);
        at.delete();
    }
}
