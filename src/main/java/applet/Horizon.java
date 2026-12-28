package applet;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.View;

final class Horizon extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path hills = new Path();
    private final int[] colors = {0xffdf743d, 0xffa0322f, 0xff671937, 0xff23141d};
    private LinearGradient sky;

    Horizon(android.content.Context app) {
        super(app);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override protected void onSizeChanged(int w, int h, int oldWidth, int oldHeight) {
        sky = new LinearGradient(0, 0, 0, h, 0xfff2d6c4, 0xffeba985, Shader.TileMode.CLAMP);
    }

    @Override protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        paint.setShader(sky);
        canvas.drawPaint(paint);
        paint.setShader(null);
        paint.setColor(0xfff6ebe0);
        canvas.drawCircle(.49f * w, .2f * h, .125f * h, paint);
        for (int i = 0; i < colors.length; i++) {
            float y = (.51f + i * .13f) * h;
            hills.rewind();
            hills.moveTo(0,y);
            hills.cubicTo(.25f*w,y-.21f*h,.34f*w,y+.17f*h,.65f*w,y);
            hills.quadTo(.85f*w,y-.13f*h,w,y-.04f*h);
            hills.lineTo(w,h);
            hills.lineTo(0,h);
            hills.close();
            paint.setColor(colors[i]);
            canvas.drawPath(hills, paint);
        }
    }
}
