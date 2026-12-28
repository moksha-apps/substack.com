package applet;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import androidx.core.graphics.PathParser;

final class Glyph extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path;
    private final int side;

    Glyph(String name, int color, int pixels) {
        side = pixels;
        paint.setColor(color);
        paint.setStyle(name.equals("brand") ? Paint.Style.FILL : Paint.Style.STROKE);
        paint.setStrokeWidth(1.85f);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);
        path = PathParser.createPathFromPathData(switch (name) {
            case "brand" -> "M3 2H21V4H3Z M3 6H21V8H3Z M3 10H21V23L12 17L3 23Z";
            case "Home" -> "M3 10L12 2.8L21 10V20Q21 21 20 21H15V14H9V21H4Q3 21 3 20Z";
            case "Inbox" -> "M2 14L5.5 4H18.5L22 14V19Q22 20 21 20H3Q2 20 2 19Z M2 14H8Q12 21 16 14H22";
            case "Chat" -> "M4 17Q2 15 2 11Q2 3 12 3Q22 3 22 11Q22 19 12 19L9 18.8L3 21Z M7 10H17 M7 13.5H13";
            case "Activity" -> "M3 17Q5 15 5 10Q5 4 12 3Q19 4 19 10Q19 15 21 17Z M10 20Q12 23 14 20 M12 2V3";
            case "Podcasts" -> "M8 17A9 9 0 1 1 16 17 M9 13A5 5 0 1 1 15 13 M12 10V10.1 M10.5 15Q12 14 13.5 15L13 21H11Z";
            case "Note" -> "M12 5V19 M5 12H19";
            case "Search" -> "M18 10.5A7.5 7.5 0 1 1 3 10.5A7.5 7.5 0 1 1 18 10.5 M16 16L21 21";
            case "Clock" -> "M21 12A9 9 0 1 1 3 12A9 9 0 1 1 21 12 M12 7.5V12L15.5 14";
            case "Close" -> "M6 6L18 18 M18 6L6 18";
            case "Back" -> "M20 12H4 M11 5L4 12L11 19";
            case "Menu" -> "M4 12H4.8 M11.6 12H12.4 M19.2 12H20";
            case "Comments" -> "M4 17Q2 15 2 11Q2 3 12 3Q22 3 22 11Q22 19 12 19L9 18.8L3 21Z";
            default -> throw new IllegalArgumentException(name);
        });
        if (name.equals("Menu")) paint.setStrokeWidth(3.4f);
        setBounds(0,0,pixels,pixels);
    }
    @Override public void draw(Canvas canvas) {
        int save = canvas.save();
        Rect area = getBounds();
        canvas.translate(area.left, area.top);
        canvas.scale(area.width()/24f, area.height()/24f);
        canvas.drawPath(path, paint);
        canvas.restoreToCount(save);
    }
    @Override public int getIntrinsicWidth() { return side; }
    @Override public int getIntrinsicHeight() { return side; }
    @Override public void setAlpha(int value) { paint.setAlpha(value); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
