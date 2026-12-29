package applet;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.View;
import android.widget.ImageView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Pictures put into drafts. Each is a copy in the owner's own folder, turned upright and drawn anew, so the place and
 * camera written in the original don't come along. Nothing here goes to Substack.
 */
final class Pictures {
    private static final int EDGE = 2048;
    private static final Executor eyes = Executors.newSingleThreadExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final LruCache<String, Bitmap> seen = new LruCache<>(24 << 20) {
        @Override protected int sizeOf(String key, Bitmap value) { return value.getByteCount(); }
    };
    private Pictures() {}

    static File folder(Context app, String owner) { return new File(app.getNoBackupFilesDir(), "pictures-" + owner); }

    static File file(Context app, String owner, String id) { return new File(folder(app, owner), id); }

    /** Copies one chosen picture and names it. Null when it can't be read or written. Runs on the writer. */
    static String take(Context app, String owner, Uri from) {
        if (Erasure.closed(owner)) return null;
        File folder = folder(app, owner), part = null;
        try {
            Bitmap picture = read(app, from);
            if (picture == null) return null;
            if (!folder.isDirectory() && !folder.mkdirs()) return null;
            String id;
            do { id = String.format("%08x", new java.security.SecureRandom().nextInt()); } while (new File(folder, id).exists());
            part = new File(folder, id + ".part");
            try (FileOutputStream out = new FileOutputStream(part)) {
                if (!picture.compress(picture.hasAlpha() ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 90, out)) return null;
                out.getFD().sync();
            }
            return part.renameTo(new File(folder, id)) ? id : null;
        } catch (IOException | RuntimeException | OutOfMemoryError unreadable) {
            return null;
        } finally {
            if (part != null) part.delete();
        }
    }

    /** The picture the right way up, no longer than the edge. */
    private static Bitmap read(Context app, Uri from) throws IOException {
        BitmapFactory.Options look = new BitmapFactory.Options();
        look.inJustDecodeBounds = true;
        try (InputStream in = app.getContentResolver().openInputStream(from)) { BitmapFactory.decodeStream(in, null, look); }
        int longest = Math.max(look.outWidth, look.outHeight);
        if (longest < 1) return null;
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = 1;
        while (longest / (options.inSampleSize * 2) >= EDGE) options.inSampleSize *= 2;
        Bitmap picture;
        try (InputStream in = app.getContentResolver().openInputStream(from)) { picture = BitmapFactory.decodeStream(in, null, options); }
        if (picture == null) return null;
        Matrix turn = new Matrix();
        float scale = Math.min(1f, EDGE / (float) Math.max(picture.getWidth(), picture.getHeight()));
        turn.setScale(scale, scale);
        switch (turned(app, from)) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> turn.postScale(-1, 1);
            case ExifInterface.ORIENTATION_ROTATE_180 -> turn.postRotate(180);
            case ExifInterface.ORIENTATION_FLIP_VERTICAL -> turn.postScale(1, -1);
            case ExifInterface.ORIENTATION_TRANSPOSE -> { turn.postRotate(90); turn.postScale(-1, 1); }
            case ExifInterface.ORIENTATION_ROTATE_90 -> turn.postRotate(90);
            case ExifInterface.ORIENTATION_TRANSVERSE -> { turn.postRotate(270); turn.postScale(-1, 1); }
            case ExifInterface.ORIENTATION_ROTATE_270 -> turn.postRotate(270);
            default -> { }
        }
        return turn.isIdentity() ? picture : Bitmap.createBitmap(picture, 0, 0, picture.getWidth(), picture.getHeight(), turn, true);
    }

    /** How the camera was held. A picture that doesn't say is taken as upright. */
    private static int turned(Context app, Uri from) {
        try (InputStream in = app.getContentResolver().openInputStream(from)) {
            return in == null ? 0 : new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0);
        } catch (IOException | RuntimeException silent) { return 0; }
    }

    private static final LruCache<String, int[]> sizes = new LruCache<>(200);

    /** Width and height, or null when the picture is gone. A picture never changes, so its start is read once. */
    static int[] size(File file) {
        int[] known = sizes.get(file.getPath());
        if (known != null) return file.isFile() ? known : null;
        BitmapFactory.Options look = new BitmapFactory.Options();
        look.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getPath(), look);
        if (look.outWidth < 1 || look.outHeight < 1) return null;
        int[] size = {look.outWidth, look.outHeight};
        sizes.put(file.getPath(), size);
        return size;
    }

    /** Hands over the picture at about this width, or null when it doesn't open. Always on the main thread. */
    static void load(File file, int width, Consumer<Bitmap> ready) {
        String key = file.getPath() + ":" + width;
        Bitmap known = seen.get(key);
        if (known != null) { ready.accept(known); return; }
        eyes.execute(() -> {
            Bitmap picture = null;
            try {
                int[] size = size(file);
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inSampleSize = 1;
                while (size != null && size[0] / (options.inSampleSize * 2) >= width) options.inSampleSize *= 2;
                if (size != null) picture = BitmapFactory.decodeFile(file.getPath(), options);
                if (picture != null && picture.getWidth() > width)
                    picture = Bitmap.createScaledBitmap(picture, width, Math.max(1, (int) ((long) picture.getHeight() * width / picture.getWidth())), true);
            } catch (OutOfMemoryError big) { /* Shown as a picture that doesn't open. */ }
            Bitmap done = picture;
            if (done != null) seen.put(key, done);
            main.post(() -> ready.accept(done));
        });
    }

    /** The picture across the page, or a line that says it is gone. A very tall one is cut to fit. */
    static View view(Kit kit, File file, String about) {
        int[] size = size(file);
        if (size == null) return kit.note("This picture is no longer on this phone.");
        ImageView picture = new ImageView(kit.context) {
            @Override protected void onMeasure(int width, int height) {
                int wide = MeasureSpec.getSize(width);
                setMeasuredDimension(wide, (int) Math.min(kit.dp(420), Math.max(kit.dp(48), (long) wide * size[1] / size[0])));
            }
        };
        picture.setScaleType(ImageView.ScaleType.CENTER_CROP);
        picture.setBackground(kit.shape(kit.p.fog, 3));
        picture.setClipToOutline(true);
        picture.setContentDescription(about.isEmpty() ? "Picture without a description" : about);
        load(file, Math.min(1080, kit.context.getResources().getDisplayMetrics().widthPixels), drawn -> {
            if (drawn != null) picture.setImageBitmap(drawn);
        });
        return picture;
    }

    /**
     * Removes pictures no draft and no older version names. One added within the spared time stays, because the words
     * that name it may not have reached the phone yet. Runs on the writer, behind every earlier save.
     */
    static void sweep(Context app, String owner, long spared) {
        File[] files = folder(app, owner).listFiles();
        if (files == null || files.length == 0) return;
        StringBuilder named = new StringBuilder();
        for (String store : new String[]{"note-", "article-"}) {
            var all = Prefs.of(app, store + owner).getAll();
            // A drafts file that can't be read comes back empty. It may still name every picture here.
            if (Prefs.unreadable(app, store + owner)) return;
            named.append(Prefs.waiting(store + owner));
            try {
                for (File aside : Prefs.asides(app, store + owner)) named.append(new String(java.nio.file.Files.readAllBytes(aside.toPath()), java.nio.charset.StandardCharsets.UTF_8)).append('\n');
            } catch (IOException unread) { return; }
            for (Object value : all.values()) named.append(value).append('\n');
        }
        long now = System.currentTimeMillis();
        for (File file : files)
            if (named.indexOf(file.getName()) < 0 && now - file.lastModified() >= spared && !file.delete()) file.deleteOnExit();
    }
}
