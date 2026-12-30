package applet;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

/** Draws only the chosen words and their source. Never captures a private screen. */
final class QuoteImage {
    private static final int WIDTH = 1080, EDGE = 84;

    record Look(int fill, int ink, int accent, float shape) { }

    /** Dark enough that light words stay readable over the whitest picture. */
    private static final int SHADE = 0xb0000000;

    /** Null when the words do not fit the shape at a readable size. A photo fills the shape behind the words. */
    static Bitmap render(Context context, String words, String source, Look look, Bitmap photo) {
        int height = Math.round(WIDTH * look.shape);
        TextPaint label = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        label.setColor(look.accent);
        label.setTypeface(Fonts.display(context, 700));
        label.setTextSize(30);
        StaticLayout byline = layout(source, label, 1.2f);
        TextPaint body = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        body.setColor(look.ink);
        body.setTypeface(Fonts.display(context, 500));
        int room = height - byline.getHeight() - EDGE * 2 - 100;
        StaticLayout quote = null;
        for (int size = 66; size >= 26; size -= 4) {
            body.setTextSize(size);
            quote = layout(words, body, 1.35f);
            if (quote.getHeight() <= room) break;
            if (size - 4 < 26) return null;
        }
        Bitmap result = Bitmap.createBitmap(WIDTH, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(result);
        canvas.drawColor(look.fill);
        if (photo != null) {
            float scale = Math.max((float) WIDTH / photo.getWidth(), (float) height / photo.getHeight());
            float wide = photo.getWidth() * scale, tall = photo.getHeight() * scale, left = (WIDTH - wide) / 2, top = (height - tall) / 2;
            canvas.drawBitmap(photo, null, new RectF(left, top, left + wide, top + tall), new Paint(Paint.FILTER_BITMAP_FLAG));
            canvas.drawColor(SHADE);
        }
        canvas.drawRect(EDGE, EDGE, EDGE + 110, EDGE + 7, label);
        canvas.save();
        canvas.translate(EDGE, EDGE + 50 + Math.max(0, (room - quote.getHeight()) / 3f));
        quote.draw(canvas);
        canvas.restore();
        canvas.translate(EDGE, height - EDGE - byline.getHeight());
        byline.draw(canvas);
        return result;
    }

    private static StaticLayout layout(String text, TextPaint paint, float spacing) {
        return StaticLayout.Builder.obtain(text, 0, text.length(), paint, WIDTH - EDGE * 2)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0, spacing).build();
    }
}
