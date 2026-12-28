package applet;

import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONObject;

/** One picture on a dark page. Pinch or double tap to zoom, drag down to close. */
final class Photo extends FrameLayout {
    private final ImageView image;
    private final ScaleGestureDetector pinch;
    private final GestureDetector taps;
    private Panel panel;
    private final Reader reader;
    private final android.graphics.drawable.Drawable small;
    private float scale = 1, lastX, lastY, pull;
    private Motion.Spring back;

    static void open(Reader reader, ImageView from, String src, JSONObject row) {
        if (src == null || src.isEmpty()) return;
        Kit kit = reader.kit;
        LinearLayout page = kit.column();
        page.setBackgroundColor(kit.p.night);
        LinearLayout head = kit.row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        Photo photo = new Photo(reader, from, src);
        head.addView(kit.icon("x", "Close picture", kit.p.onNight, () -> photo.panel.dismiss()));
        head.addView(new View(reader.app), new LinearLayout.LayoutParams(0, 1, 1));
        head.addView(kit.icon("download", "Save picture", kit.p.onNight, photo::save));
        if (row != null) head.addView(kit.icon("share", "Share", kit.p.onNight, () -> reader.shareRow(row)));
        page.addView(head, -1, -2);
        page.addView(photo, new LinearLayout.LayoutParams(-1, 0, 1));
        String words = from == null || from.getContentDescription() == null ? "" : from.getContentDescription().toString();
        if (!words.isEmpty() && !words.equalsIgnoreCase("Image") && !words.startsWith("Open")) {
            TextView alt = Kit.clamp(kit.text(words, 14, 400, kit.p.nightMuted), 4);
            alt.setPadding(kit.dp(20), kit.dp(10), kit.dp(20), kit.dp(16));
            page.addView(alt);
        }
        photo.image.setContentDescription(words.isEmpty() ? "Picture" : words);
        photo.panel = reader.readerDialog().kind(Panel.Kind.PAGE).setView(page).show();
    }

    private Photo(Reader reader, ImageView from, String src) {
        super(reader.app);
        this.reader = reader;
        small = from == null ? null : from.getDrawable();
        image = new ImageView(reader.app);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        // The small copy is already loaded, so the page never opens empty.
        image.setImageDrawable(small);
        addView(image, -1, -1);
        reader.artwork.bind(image, src, getResources().getDisplayMetrics().widthPixels);
        back = new Motion.Spring(this, 420, 0, value -> { pull = (float) value; place(); });
        pinch = new ScaleGestureDetector(reader.app, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector of) {
                zoom(scale * of.getScaleFactor());
                return true;
            }
        });
        taps = new GestureDetector(reader.app, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onDoubleTap(MotionEvent e) {
                float next = scale > 1 ? 1 : 2.5f;
                image.animate().scaleX(next).scaleY(next).translationX(0).translationY(0).setDuration(Motion.STATE)
                    .setInterpolator(Motion.EASE).withEndAction(() -> scale = next);
                return true;
            }
        });
    }

    /** The small copy stands in until the picture arrives, so only the loaded one can be saved. */
    private void save() {
        if (image.getDrawable() != small && image.getDrawable() instanceof android.graphics.drawable.BitmapDrawable loaded && loaded.getBitmap() != null)
            reader.app.exportImage(loaded.getBitmap());
        else reader.notice("The picture is still loading. Try again in a moment.");
    }

    private void zoom(float next) {
        scale = Math.max(1, Math.min(5, next));
        image.setScaleX(scale);
        image.setScaleY(scale);
        if (scale == 1) { image.setTranslationX(0); image.setTranslationY(0); }
    }

    private void place() {
        image.setTranslationY(pull);
        float part = Math.min(1, Math.abs(pull) / Math.max(1, getHeight()));
        image.setAlpha(1 - part * .5f);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        pinch.onTouchEvent(event);
        taps.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> { back.stop(); lastX = event.getRawX(); lastY = event.getRawY(); }
            case MotionEvent.ACTION_MOVE -> {
                float dx = event.getRawX() - lastX, dy = event.getRawY() - lastY;
                lastX = event.getRawX();
                lastY = event.getRawY();
                if (pinch.isInProgress() || event.getPointerCount() > 1) return true;
                if (scale > 1) {
                    float wide = getWidth() * (scale - 1) / 2, tall = getHeight() * (scale - 1) / 2;
                    image.setTranslationX(Math.max(-wide, Math.min(wide, image.getTranslationX() + dx)));
                    image.setTranslationY(Math.max(-tall, Math.min(tall, image.getTranslationY() + dy)));
                } else {
                    pull += dy;
                    place();
                }
            }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (scale > 1) return true;
                if (Math.abs(pull) > getHeight() / 5f && event.getActionMasked() == MotionEvent.ACTION_UP) panel.dismiss();
                else { back.snap(pull); back.to(0, 0, null); }
            }
        }
        return true;
    }
}
