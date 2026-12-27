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
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.HttpsURLConnection;

/** Only public CDN images. No site cookies, disk cache or redirects. */
final class Artwork {
    private static final int MAX_BYTES = 4 * 1024 * 1024;
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(2, 2, 20, TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(16), new ThreadPoolExecutor.AbortPolicy());
    private final LruCache<String, Bitmap> images = new LruCache<>(12 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) { return value.getAllocationByteCount(); }
    };
    private long generation;

    void bind(ImageView view, String src) {
        long ticket = generation;
        view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            private FutureTask<Void> pending;
            private final Runnable retry = () -> {
                if (ticket == generation && view.isAttachedToWindow()) onViewAttachedToWindow(view);
            };
            @Override public void onViewAttachedToWindow(View v) {
                if (ticket != generation) return;
                Bitmap cached = images.get(src);
                if (cached != null) { view.setImageBitmap(cached); return; }
                pending = new FutureTask<>(() -> {
                    Bitmap image = fetch(src);
                    if (image == null || Thread.currentThread().isInterrupted()) return;
                    view.post(() -> {
                        if (generation != ticket || !view.isAttachedToWindow()) return;
                        images.put(src, image);
                        view.setImageBitmap(image);
                    });
                }, null);
                try {
                    workers.execute(pending);
                } catch (RejectedExecutionException busy) {
                    if (!workers.isShutdown()) view.postDelayed(retry, 250);
                }
            }
            @Override public void onViewDetachedFromWindow(View v) {
                view.removeCallbacks(retry);
                if (pending != null) {
                    pending.cancel(true);
                    workers.remove(pending);
                }
                view.setImageDrawable(null);
            }
        });
    }

    private static Bitmap fetch(String src) {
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
            byte[] data = bytes.toByteArray();
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, options);
            if (options.outWidth < 1 || options.outHeight < 1) return null;
            options.inSampleSize = 1;
            while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 1280)
                options.inSampleSize *= 2;
            options.inJustDecodeBounds = false;
            return BitmapFactory.decodeByteArray(data, 0, data.length, options);
        } catch (IOException | RuntimeException unavailable) {
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    void clear() {
        generation++;
        workers.getQueue().clear();
        images.evictAll();
    }

    void close() { clear(); workers.shutdownNow(); }
}
