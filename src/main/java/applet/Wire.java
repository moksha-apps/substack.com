package applet;

import android.os.Handler;
import android.os.Looper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONObject;

/** Reads what a publication shows to everyone. It has no cookies, so it never sees an account. */
final class Wire {
    private static final int MOST = 3 * 1024 * 1024;
    private static final ExecutorService WORKERS = Executors.newFixedThreadPool(2, job -> {
        Thread thread = new Thread(job, "public-pages");
        thread.setDaemon(true);
        return thread;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** What came back. A bare list arrives under "items". Gone means the address answered and has nothing there. */
    record Reply(JSONObject data, boolean gone) { }

    private Wire() { }

    static void read(String url, Consumer<Reply> done) {
        WORKERS.execute(() -> {
            Reply reply = fetch(url, 2);
            MAIN.post(() -> done.accept(reply));
        });
    }

    /** Finds the public address of a person known only by number. Empty when there is none. */
    static void person(long id, Consumer<String> done) {
        WORKERS.execute(() -> {
            String found = "";
            HttpsURLConnection connection = null;
            try {
                connection = connect(new URL("https://substack.com/profile/" + id + "-reader"));
                String next = connection.getHeaderField("Location");
                String path = next == null ? "" : new URL(connection.getURL(), next).getPath();
                if (path.matches("/@[\\w.-]{1,80}")) found = path;
            } catch (IOException | RuntimeException unavailable) { /* Shown as a person without a page. */ }
            finally { if (connection != null) connection.disconnect(); }
            String path = found;
            MAIN.post(() -> done.accept(path));
        });
    }

    /** Reads the words of an episode. They can be long, so they are taken in as they arrive. */
    static void words(String url, Consumer<java.util.List<Episode.Line>> done) {
        WORKERS.execute(() -> {
            java.util.List<Episode.Line> lines = null;
            HttpsURLConnection connection = null;
            try {
                URL address = new URL(url);
                if (allowed(address)) {
                    connection = connect(address);
                    if (connection.getResponseCode() == 200) try (var in = new android.util.JsonReader(
                            new java.io.InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) { lines = Episode.transcript(in); }
                }
            } catch (IOException | RuntimeException unavailable) { /* Shown as words that didn't load. */ }
            finally { if (connection != null) connection.disconnect(); }
            java.util.List<Episode.Line> found = lines;
            MAIN.post(() -> done.accept(found));
        });
    }

    private static HttpsURLConnection connect(URL url) throws IOException {
        HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(10000);
        return connection;
    }

    private static boolean allowed(URL url) {
        return "https".equals(url.getProtocol()) && url.getUserInfo() == null && url.getPort() == -1 && (url.getPath().startsWith("/api/v1/")
            || url.getHost().equals("substackcdn.com") && url.getPath().matches("/video_upload/[\\w/.-]+/transcription\\.json"));
    }

    private static Reply fetch(String address, int hops) {
        HttpsURLConnection connection = null;
        try {
            URL url = new URL(address);
            if (!allowed(url)) return new Reply(null, false);
            connection = connect(url);
            connection.setRequestProperty("Accept", "application/json");
            int code = connection.getResponseCode();
            // A publication that moved to its own address answers with the same path there.
            if (code >= 301 && code <= 308 && hops > 0) {
                String next = connection.getHeaderField("Location");
                if (next == null) return new Reply(null, true);
                URL moved = new URL(url, next);
                if (!moved.getPath().equals(url.getPath())) return new Reply(null, true);
                return fetch(moved.toString(), hops - 1);
            }
            if (code != 200) return new Reply(null, code == 404 || code == 410 || code >= 301 && code <= 308);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream stream = connection.getInputStream()) {
                byte[] buffer = new byte[16384];
                for (int n; (n = stream.read(buffer)) != -1;) {
                    if (bytes.size() + n > MOST) return new Reply(null, false);
                    bytes.write(buffer, 0, n);
                }
            }
            String words = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
            return new Reply(words.startsWith("[") ? new JSONObject().put("items", new JSONArray(words)) : new JSONObject(words), false);
        } catch (IOException | org.json.JSONException | RuntimeException unavailable) {
            return new Reply(null, false);
        } finally {
            if (connection != null) connection.disconnect();
        }
    }
}
