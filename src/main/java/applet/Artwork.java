package applet;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;
import android.view.View;
import android.widget.ImageView;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.HashMap;
import java.util.HashSet;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.HttpsURLConnection;

/** Only public CDN images. No site cookies, disk cache or redirects. A post kept offline brings its own pictures. */
final class Artwork {
    private static final int MAX_BYTES = 4 * 1024 * 1024;
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(2, 2, 20, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(16), new ThreadPoolExecutor.AbortPolicy());
    private final LruCache<String, Bitmap> images = new LruCache<>(12 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) { return value.getAllocationByteCount(); }
    };
    private long generation;
    /** Pictures of the offline copy on screen. */
    private volatile java.io.File kept;

    void from(java.io.File folder) { kept = folder; }

    static String name(String src) {
        return java.util.UUID.nameUUIDFromBytes(src.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
    }

    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private final HashMap<String, Request> requests = new HashMap<>();

    // The main thread owns subscribers and the cache. A running decode may finish
    // after recycling, but never repopulates a retired owner's cache.
    private final class Request {
        final HashSet<ImageView> listeners = new HashSet<>();
        final FutureTask<Void> task;
        Request(String src, int edge, String key) {
            long ticket = generation;
            task = new FutureTask<>(() -> {
                Bitmap image = fetch(src, edge);
                // Queue texture preparation before the next frame needs this thumbnail.
                if (image != null && !Thread.currentThread().isInterrupted()) image.prepareToDraw();
                main.post(() -> {
                    if (ticket != generation || requests.get(key) != this) return;
                    requests.remove(key);
                    if (image == null) return;
                    images.put(key, image);
                    for (ImageView target : listeners) target.setImageBitmap(image);
                });
            }, null);
        }
    }

    void bind(ImageView view, String src, int pixels) {
        long ticket = generation;
        int edge = pixels <= 160 ? 192 : pixels <= 384 ? 512 : pixels <= 512 ? 640 : 1280;
        String key = edge + ":" + src;
        view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            private final Runnable retry = () -> {
                if (ticket == generation && view.isAttachedToWindow()) onViewAttachedToWindow(view);
            };
            @Override public void onViewAttachedToWindow(View v) {
                if (ticket != generation) return;
                Bitmap cached = images.get(key);
                if (cached != null) { view.setImageBitmap(cached); return; }
                Request request = requests.get(key);
                if (request == null) {
                    request = new Request(src, edge, key);
                    try {
                        workers.execute(request.task);
                    } catch (RejectedExecutionException busy) {
                        if (!workers.isShutdown()) view.postDelayed(retry, 250);
                        return;
                    }
                    requests.put(key, request);
                }
                request.listeners.add(view);
            }
            @Override public void onViewDetachedFromWindow(View v) {
                view.removeCallbacks(retry);
                Request request = requests.get(key);
                if (request != null && request.listeners.remove(view) && request.listeners.isEmpty()
                        && workers.remove(request.task)) requests.remove(key);
                view.setImageDrawable(null);
            }
        });
    }

    /** Reads one picture for something other than a view. Null when it can't be had. */
    void load(String src, int edge, java.util.function.Consumer<Bitmap> done) {
        long ticket = generation;
        try {
            workers.execute(() -> {
                Bitmap image = fetch(src, edge);
                main.post(() -> done.accept(ticket == generation ? image : null));
            });
        } catch (java.util.concurrent.RejectedExecutionException busy) { done.accept(null); }
    }

    private Bitmap fetch(String src, int edge) {
        java.io.File folder = kept, file = folder == null ? null : new java.io.File(folder, name(src));
        byte[] data = null;
        if (file != null && file.isFile() && file.length() <= MAX_BYTES) try { data = java.nio.file.Files.readAllBytes(file.toPath()); }
        catch (IOException unreadable) { /* The network may still have it. */ }
        if (data == null) data = bytes(src);
        return data == null ? null : decode(data, edge);
    }

    /** One picture as it was sent, or null. */
    static byte[] bytes(String src) {
        HttpsURLConnection connection = null;
        try {
            URL url = new URL(src);
            if (!"https".equals(url.getProtocol()) || !"substackcdn.com".equals(url.getAuthority())
                || !url.getPath().startsWith("/image/fetch/") || url.getQuery() != null) return null;
            connection = (HttpsURLConnection) url.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setConnectTimeout(4500);
            connection.setReadTimeout(5000);
            if (connection.getResponseCode() != 200 || connection.getContentLengthLong() > MAX_BYTES) return null;
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (InputStream stream = connection.getInputStream()) {
                byte[] buffer = new byte[16384];
                for (int n; (n = stream.read(buffer)) != -1;) {
                    if (Thread.currentThread().isInterrupted() || bytes.size() + n > MAX_BYTES) return null;
                    bytes.write(buffer, 0, n);
                }
            }
            return bytes.toByteArray();
        } catch (IOException | RuntimeException unavailable) {
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static Bitmap decode(byte[] data, int edge) {
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, options);
            if (options.outWidth < 1 || options.outHeight < 1) return null;
            options.inSampleSize = 1;
            int longest = Math.max(options.outWidth, options.outHeight);
            while (longest / (options.inSampleSize * 2) >= edge) options.inSampleSize *= 2;
            int sampled = longest / options.inSampleSize;
            if (sampled > edge) {
                options.inScaled = true;
                options.inDensity = sampled;
                options.inTargetDensity = edge;
            }
            options.inJustDecodeBounds = false;
            return BitmapFactory.decodeByteArray(data, 0, data.length, options);
        } catch (RuntimeException damaged) { return null; }
    }

    int cachedBytes() { return images.size(); }

    // A manual trim leaves visible images and live requests alone. Only an
    // owner change or shutdown should invalidate the attached view bindings.
    void trimCache() { images.evictAll(); }

    void clear() {
        generation++;
        for (Request request : requests.values()) {
            request.listeners.clear();
            request.task.cancel(true);
        }
        requests.clear();
        workers.getQueue().clear();
        images.evictAll();
    }

    void close() { clear(); workers.shutdownNow(); }
}
