package applet;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Rect;
import android.text.Editable;
import android.text.Layout;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.style.ReplacementSpan;
import android.widget.EditText;
import java.io.File;

/** Draws one picture and the words under it where the article names it. The name itself stays in the text. */
final class PictureSpan extends ReplacementSpan {
    final String token, id, under;
    private final EditText host;
    private final Kit kit;
    private final int[] size;
    private final TextPaint words = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private Bitmap picture;

    PictureSpan(Kit kit, EditText host, File file, String token, String id, String under) {
        this.kit = kit;
        this.host = host;
        this.token = token;
        this.id = id;
        this.under = under == null ? "" : under;
        size = Pictures.size(file);
        words.setTypeface(kit.face(400));
        words.setColor(kit.p.muted);
        words.setTextSize(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, 14, host.getResources().getDisplayMetrics()));
        String said = this.under.isEmpty() ? "Picture" : "Picture. " + this.under;
        if (android.os.Build.VERSION.SDK_INT >= 30) setContentDescription(said);
        if (size != null) Pictures.load(file, 1080, drawn -> {
            picture = drawn;
            Editable text = host.getText();
            int at = text.getSpanStart(this);
            // Setting it again makes the text draw this line anew.
            if (at >= 0 && drawn != null) text.setSpan(this, at, text.getSpanEnd(this), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        });
    }

    private int wide() {
        int inner = host.getWidth() - host.getPaddingLeft() - host.getPaddingRight();
        return Math.max(kit.dp(120), inner > 0 ? inner - kit.dp(2) : host.getResources().getDisplayMetrics().widthPixels - kit.dp(38));
    }

    private int high() { return size == null ? kit.dp(72) : (int) Math.min(kit.dp(420), Math.max(kit.dp(48), (long) wide() * size[1] / size[0])); }

    private StaticLayout label;

    /** The words under the picture. They are laid out again only when the page got another width. */
    private StaticLayout label() {
        if (label != null && label.getWidth() == wide()) return label;
        String text = size == null ? "This picture is no longer on this phone" : under.isEmpty() ? "Tap to write words under it" : under;
        return label = StaticLayout.Builder.obtain(text, 0, text.length(), words, wide()).setAlignment(Layout.Alignment.ALIGN_NORMAL).build();
    }

    @Override public int getSize(Paint around, CharSequence text, int start, int end, Paint.FontMetricsInt line) {
        if (line != null) {
            line.ascent = line.top = -(high() + kit.dp(7) + label().getHeight() + kit.dp(4));
            line.descent = line.bottom = kit.dp(6);
        }
        return wide();
    }

    @Override public void draw(Canvas canvas, CharSequence text, int start, int end, float x, int top, int y, int bottom, Paint around) {
        StaticLayout label = label();
        int high = high();
        float from = y - (high + kit.dp(7) + label.getHeight() + kit.dp(4));
        RectF frame = new RectF(x, from, x + wide(), from + high);
        paint.setColor(kit.p.fog);
        canvas.drawRect(frame, paint);
        if (picture != null) {
            float scale = Math.max(frame.width() / picture.getWidth(), frame.height() / picture.getHeight());
            int across = Math.round(frame.width() / scale), down = Math.round(frame.height() / scale);
            int left = (picture.getWidth() - across) / 2, over = (picture.getHeight() - down) / 2;
            canvas.drawBitmap(picture, new Rect(left, over, left + across, over + down), frame, paint);
        }
        canvas.save();
        canvas.translate(x, from + high + kit.dp(7));
        label.draw(canvas);
        canvas.restore();
    }
}
