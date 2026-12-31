package applet;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** The small picture on empty pages: a sun over hills, or a lone peak when something failed. */
final class Vista extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Palette p;
    private final boolean failed;

    Vista(Palette palette, boolean failed) {
        p = palette;
        this.failed = failed;
    }

    @Override public void draw(Canvas canvas) {
        int save = canvas.save();
        Rect area = getBounds();
        canvas.translate(area.left, area.top);
        canvas.scale(area.width() / 120f, area.height() / 120f);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(p.cream);
        canvas.drawRoundRect(0, 0, 120, 120, 3, 3, paint);
        canvas.clipRect(0, 0, 120, 120);
        paint.setColor(p.warm ? 0xffeba985 : p.fog);
        canvas.drawCircle(failed ? 82 : 60, failed ? 38 : 56, failed ? 11 : 20, paint);
        Path hill = new Path();
        if (failed) {
            hill.moveTo(8, 120); hill.lineTo(56, 40); hill.lineTo(74, 70); hill.lineTo(84, 60); hill.lineTo(120, 112); hill.lineTo(120, 120);
        } else {
            hill.moveTo(0, 82); hill.cubicTo(28, 58, 46, 72, 66, 80); hill.cubicTo(86, 88, 100, 66, 120, 70); hill.lineTo(120, 120); hill.lineTo(0, 120);
        }
        hill.close();
        paint.setColor(p.warm ? 0xffa0322f : p.muted);
        canvas.drawPath(hill, paint);
        Path near = new Path();
        near.moveTo(0, 104); near.cubicTo(30, 88, 58, 96, 76, 102); near.cubicTo(94, 108, 108, 98, 120, 94); near.lineTo(120, 120); near.lineTo(0, 120); near.close();
        paint.setColor(p.accent);
        canvas.drawPath(near, paint);
        canvas.restoreToCount(save);
    }
    @Override public void setAlpha(int alpha) { }
    @Override public void setColorFilter(ColorFilter filter) { }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
