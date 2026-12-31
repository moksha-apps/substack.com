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
    private static final int WIDTH = 1080, EDGE = 84, GAP = 70;

    /** Who wrote the words. The handle and the face may be missing. */
    record Who(String name, String handle, Bitmap face) { }

    private static final int FACE = 118;

    record Look(int fill, int ink, int accent, float shape) { }

    /** Dark enough that light words stay readable over the whitest picture. */
    private static final int SHADE = 0xb0000000;

    /** Null when the words do not fit the shape at a readable size. A photo fills the shape behind the words. A writer stands above them, a source below. */
    static Bitmap render(Context context, String words, String source, Who who, Look look, Bitmap photo) {
        int height = Math.round(WIDTH * look.shape);
        TextPaint label = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        label.setColor(look.accent);
        label.setTypeface(Fonts.display(context, 400));
        label.setTextSize(40);
        StaticLayout byline = layout(source, label, 1.2f);
        TextPaint body = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        body.setColor(look.ink);
        body.setTypeface(Fonts.display(context, 700));
        int above = who == null ? 0 : FACE + GAP - 14, below = source.isEmpty() ? 0 : byline.getHeight() + GAP;
        int room = height - above - below - EDGE * 2;
        StaticLayout quote = null;
        for (int size = 72; size >= 26; size -= 4) {
            body.setTextSize(size);
            quote = layout(words, body, 1.05f);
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
        // Everything stands together in the middle of the shape.
        canvas.translate(EDGE, EDGE + Math.max(0, room - quote.getHeight()) / 2f);
        if (who != null) {
            writer(canvas, who, look, new TextPaint(body), label);
            canvas.translate(0, above);
        }
        quote.draw(canvas);
        canvas.translate(0, quote.getHeight() + GAP);
        if (below > 0) byline.draw(canvas);
        return result;
    }

    private static void writer(Canvas canvas, Who who, Look look, TextPaint bold, TextPaint plain) {
        Paint round = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        float half = FACE / 2f;
        bold.setTextSize(46);
        if (who.face != null) {
            var shader = new android.graphics.BitmapShader(who.face, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP);
            var fit = new android.graphics.Matrix();
            float scale = (float) FACE / Math.min(who.face.getWidth(), who.face.getHeight());
            fit.setScale(scale, scale);
            fit.postTranslate((FACE - who.face.getWidth() * scale) / 2, (FACE - who.face.getHeight() * scale) / 2);
            shader.setLocalMatrix(fit);
            round.setShader(shader);
            canvas.drawCircle(half, half, half, round);
        } else {
            round.setColor(look.accent);
            canvas.drawCircle(half, half, half, round);
            String first = Kit.initial(who.name);
            bold.setColor(look.fill);
            canvas.drawText(first, half - bold.measureText(first) / 2, half - (bold.ascent() + bold.descent()) / 2, bold);
            bold.setColor(look.ink);
        }
        float left = FACE + 32, wide = WIDTH - EDGE * 2 - left;
        boolean two = !who.handle.isEmpty();
        canvas.drawText(cut(who.name, bold, wide), left, two ? 50 : half - (bold.ascent() + bold.descent()) / 2, bold);
        if (two) canvas.drawText(cut("@" + who.handle, plain, wide), left, 104, plain);
    }

    private static String cut(String text, TextPaint paint, float wide) {
        return android.text.TextUtils.ellipsize(text, paint, wide, android.text.TextUtils.TruncateAt.END).toString();
    }

    private static StaticLayout layout(String text, TextPaint paint, float spacing) {
        return StaticLayout.Builder.obtain(text, 0, text.length(), paint, WIDTH - EDGE * 2)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0, spacing).build();
    }
}
