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
    private static final ExecutorService WORKERS = workers("public-pages");
    /** What a press on Play waits for. It never stands behind a publication's pages, which can take long to come. */
    private static final ExecutorService EPISODES = workers("episodes");
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** What came back. A bare list arrives under "items". The code is zero when nothing answered. */
    record Reply(JSONObject data, int code) {
        /** Whether the address answered and has nothing there. */
        boolean gone() { return code == 404 || code == 410; }
    }

    /** A recording that is open, or null and why not. */
    record Source(Stream stream, String why) { }

    private Wire() { }

    private static ExecutorService workers(String name) {
        return Executors.newFixedThreadPool(2, job -> {
            Thread thread = new Thread(job, name);
            thread.setDaemon(true);
            return thread;
        });
    }

    static void read(String url, Consumer<Reply> done) { read(url, new Call(), done); }

    static void read(String url, Call call, Consumer<Reply> done) {
        read(url, call, reply -> reply, done);
    }

    /** Keep parsing large public threads off the UI thread, including when a second layer is on screen. */
    static <T> void read(String url, Call call, java.util.function.Function<Reply, T> parse, Consumer<T> done) {
        WORKERS.execute(() -> {
            if (call.over()) return;
            Reply reply = fetch(url, 2, false, call);
            if (call.over()) return;
            T result = parse.apply(reply);
            MAIN.post(() -> { if (!call.over()) done.accept(result); });
        });
    }

    /** Reads what decides whether something may play. Only Substack itself may answer, wherever it sends the question. */
    static <T> void evidence(String url, Call call, java.util.function.Function<Reply, T> weigh, Consumer<T> done) {
        EPISODES.execute(() -> {
            T found = weigh.apply(fetch(url, 2, true, call));
            MAIN.post(() -> done.accept(found));
        });
    }

    /** Opens the recording of a post where Substack keeps it, unless the call is over by then. Whoever takes the answer closes it. */
    static void source(String post, String sound, Call call, Consumer<Source> done) {
        EPISODES.execute(() -> {
            Source found;
            try { found = new Source(new Stream(post, sound, call), ""); }
            catch (Stream.Refused refused) { found = new Source(null, refused.getMessage()); }
            catch (IOException | RuntimeException unavailable) { found = new Source(null, "The recording didn't answer. Check the connection."); }
            Source answer = found;
            MAIN.post(() -> done.accept(answer));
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

    /** Only Substack's own address can send a question on to a publication's, or take one back. */
    private static boolean related(URL from, URL to) {
        return from.getHost().equals(to.getHost()) || from.getHost().endsWith(".substack.com") || to.getHost().endsWith(".substack.com")
            || to.getHost().equals("www." + from.getHost()) || from.getHost().equals("www." + to.getHost());
    }

    private static Reply fetch(String address, int hops, boolean own, Call call) {
        HttpsURLConnection connection = null;
        try {
            URL url = new URL(address);
            if (!allowed(url) || own && !url.getHost().equals("substack.com")) return new Reply(null, 0);
            connection = connect(url);
            call.begin(connection);
            connection.setRequestProperty("Accept", "application/json");
            int code = connection.getResponseCode();
            // A publication that moved between its own address and Substack's answers with the same path there.
            if (code >= 301 && code <= 308 && hops > 0) {
                String next = connection.getHeaderField("Location");
                URL moved = next == null ? null : new URL(url, next);
                if (moved == null || !moved.getPath().equals(url.getPath())) return new Reply(null, own ? code : 404);
                if (!related(url, moved)) return new Reply(null, code);
                return fetch(moved.toString(), hops - 1, own, call);
            }
            if (code != 200) return new Reply(null, !own && code >= 301 && code <= 308 ? 404 : code);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream stream = connection.getInputStream()) {
                byte[] buffer = new byte[16384];
                for (int n; (n = stream.read(buffer)) != -1;) {
                    if (bytes.size() + n > MOST) return new Reply(null, code);
                    bytes.write(buffer, 0, n);
                }
            }
            String words = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
            return new Reply(words.startsWith("[") ? new JSONObject().put("items", new JSONArray(words)) : new JSONObject(words), code);
        } catch (IOException | org.json.JSONException | RuntimeException unavailable) {
            return new Reply(null, 0);
        } finally {
            if (connection != null) call.shut(connection);
        }
    }
}
