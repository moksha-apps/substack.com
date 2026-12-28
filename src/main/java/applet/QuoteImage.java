package applet;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;

/** Render only the selected text and its attribution. Never capture a private screen. */
final class QuoteImage {
    static Bitmap render(String excerpt, String source, int paper, int ink, int accent) {
        TextPaint body = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        body.setColor(ink);
        body.setTypeface(Typeface.SERIF);
        body.setTextSize(46);
        StaticLayout quote = layout(excerpt, body);
        TextPaint label = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        label.setColor(accent);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setTextSize(30);
        StaticLayout byline = layout(source,label);
        int height = quote.getHeight() + byline.getHeight() + 210;
        if (height > 3400) return null;
        Bitmap result = Bitmap.createBitmap(1080,height,Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(result);
        canvas.drawColor(paper);
        canvas.drawRect(68,48,186,56,label);
        canvas.translate(68,88);
        quote.draw(canvas);
        canvas.translate(0,quote.getHeight()+60);
        byline.draw(canvas);
        return result;
    }

    private static StaticLayout layout(String text, TextPaint paint) {
        return StaticLayout.Builder.obtain(text,0,text.length(),paint,944)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0,1.15f)
            .build();
    }
}
