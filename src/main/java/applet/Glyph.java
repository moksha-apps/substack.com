package applet;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import androidx.core.graphics.PathParser;

/** Line icons on a 24 by 24 grid. A filled icon keeps its outline, so on and off states line up. */
final class Glyph extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path;
    private final int side;
    private final boolean solid;
    private int fill;

    Glyph(String name, int color, int pixels) {
        side = pixels;
        solid = name.equals("brand");
        paint.setColor(color);
        paint.setStrokeWidth(1.8f);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);
        path = PathParser.createPathFromPathData(data(name));
        setBounds(0, 0, pixels, pixels);
    }

    /** Fill the shape under its outline. Zero clears it. */
    Glyph fill(int color) {
        fill = color;
        invalidateSelf();
        return this;
    }

    void color(int color) {
        paint.setColor(color);
        invalidateSelf();
    }

    private static String data(String name) {
        return switch (name) {
            case "brand" -> "M3 2H21V4H3Z M3 6H21V8H3Z M3 10H21V23L12 17L3 23Z";
            case "left" -> "M19 12H5M11 6l-6 6 6 6";
            case "right" -> "M5 12h14M13 6l6 6-6 6";
            case "cr" -> "m9 6 6 6-6 6";
            case "cl" -> "m15 6-6 6 6 6";
            case "cd" -> "m6 9 6 6 6-6";
            case "cu" -> "m6 15 6-6 6 6";
            case "search" -> "M4.5 11a6.5 6.5 0 1 0 13 0a6.5 6.5 0 1 0 -13 0M20 20l-4.2-4.2";
            case "copy" -> "M9.5 8h9A1.5 1.5 0 0 1 20 9.5v9a1.5 1.5 0 0 1-1.5 1.5h-9A1.5 1.5 0 0 1 8 18.5v-9A1.5 1.5 0 0 1 9.5 8zM16 8V5.5A1.5 1.5 0 0 0 14.5 4h-9A1.5 1.5 0 0 0 4 5.5v9A1.5 1.5 0 0 0 5.5 16H8";
            case "check" -> "m5 12.5 4.5 4.5L19 7.5";
            case "share" -> "M12 15V4M8 8l4-4 4 4M5 12v6.5A1.5 1.5 0 0 0 6.5 20h11a1.5 1.5 0 0 0 1.5-1.5V12";
            case "plus" -> "M12 5v14M5 12h14";
            case "x" -> "M6 6l12 12M18 6 6 18";
            case "folder" -> "M3.5 7.5A1.5 1.5 0 0 1 5 6h4l2 2h8a1.5 1.5 0 0 1 1.5 1.5v8A1.5 1.5 0 0 1 19 19H5a1.5 1.5 0 0 1-1.5-1.5z";
            case "dots" -> "M11.4 5.5a0.6 0.6 0 1 0 1.2 0a0.6 0.6 0 1 0 -1.2 0M11.4 12a0.6 0.6 0 1 0 1.2 0a0.6 0.6 0 1 0 -1.2 0M11.4 18.5a0.6 0.6 0 1 0 1.2 0a0.6 0.6 0 1 0 -1.2 0";
            case "home" -> "M4 11l8-7 8 7v8.5a1 1 0 0 1-1 1h-4.5V14h-5v6.5H5a1 1 0 0 1-1-1z";
            case "inbox" -> "M4 13l2.5-8h11L20 13v5.5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1zM4 13h4.5a3.5 3.5 0 0 0 7 0H20";
            case "podcast" -> "M10 10a2 2 0 1 0 4 0a2 2 0 1 0 -4 0M8 14a5.5 5.5 0 1 1 8 0M12 13v7M6 17a8.5 8.5 0 1 1 12 0";
            case "chat" -> "M4 5h12v9H9l-3 3v-3H4zM18.5 9H20v9h-2v2.5L15 18h-4.5";
            case "bell" -> "M6 16.5V11a6 6 0 0 1 12 0v5.5l1.5 1.5h-15zM10 20.5h4";
            case "belloff" -> "M6 16.5V11c0-1.3.400-2.4 1-3.4M9.5 5.5A6 6 0 0 1 18 11v4M4.5 18H17M10 20.5h4M4 4l16 16";
            case "bookmark" -> "M6.5 4.5h11V20L12 16l-5.5 4z";
            case "heart" -> "M12 19.5C6 15.5 4 12.5 4 9.3A4.2 4.2 0 0 1 12 7.5a4.2 4.2 0 0 1 8 1.8c0 3.2-2 6.2-8 10.2z";
            case "comment" -> "M4 5h16v11.5h-8L7.5 20v-3.5H4z";
            case "repeat" -> "M5 11V8.5A1.5 1.5 0 0 1 6.5 7H18M15 4l3 3-3 3M19 13v2.5a1.5 1.5 0 0 1-1.5 1.5H6M9 20l-3-3 3-3";
            case "link" -> "M10 14a4 4 0 0 0 5.7 0l3-3A4 4 0 0 0 13 5.3l-1 1M14 10a4 4 0 0 0-5.7 0l-3 3A4 4 0 0 0 11 18.7l1-1";
            case "download" -> "M12 4v11M8 11l4 4 4-4M5 19.5h14";
            case "globe" -> "M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M4 12h16M12 4c-5 5-5 11 0 16M12 4c5 5 5 11 0 16";
            case "flag" -> "M6 21V4.5h11l-2 4 2 4H6";
            case "list" -> "M8.5 6H20M8.5 12H20M8.5 18H20M4 6h.010M4 12h.010M4 18h.010";
            case "back15" -> "M5 9a8 8 0 1 1-1 5M5 4.5V9h4.5M10 10.5V15M13 15h2.3a1.3 1.3 0 0 0 0-2.6H13v-1.9h3";
            case "before" -> "M6.5 6v12M18 6.5v11L10 12z";
            case "fwd15" -> "M19 9a8 8 0 1 0 1 5M19 4.5V9h-4.5M9 10.5V15M12 15h2.3a1.3 1.3 0 0 0 0-2.6H12v-1.9h3";
            case "play" -> "M8 5.5v13l11-6.5z";
            case "pause" -> "M8.5 5.5v13M15.5 5.5v13";
            case "edit" -> "M4 20l1-4L16.5 4.5l3 3L8 19zM14 7l3 3";
            case "compose" -> "M12 5H4.5v14.5H19V12M18.5 3.5l2 2L13 13l-3 1 1-3z";
            case "gear" -> "M9 12a3 3 0 1 0 6 0a3 3 0 1 0 -6 0M12 3.5v3M12 17.5v3M3.5 12h3M17.5 12h3M6 6l2.1 2.1M15.9 15.9 18 18M6 18l2.1-2.1M15.9 8.1 18 6";
            case "lock" -> "M6 11h12v9H6zM8.5 11V8a3.5 3.5 0 0 1 7 0v3";
            case "refresh" -> "M19 9a7.5 7.5 0 1 0 .500 5M19.5 4.5V9H15";
            case "text" -> "M5 6h14M12 6v13M9 19h6";
            case "drag" -> "M5 9.5h14M5 14.5h14";
            case "trash" -> "M5 7h14M9.5 7V4.5h5V7M7 7l.800 13h8.4L17 7M10.5 10.5v6M13.5 10.5v6";
            case "moon" -> "M19.5 14A8 8 0 0 1 10 4.5a8 8 0 1 0 9.5 9.5z";
            case "queue" -> "M4 6h16M4 11h16M4 16h8M16 14v6l4-3z";
            case "lyrics" -> "M5 6h14M5 10h10M5 14h12M5 18h7";
            case "users" -> "M5.7 8.5a3.3 3.3 0 1 0 6.6 0a3.3 3.3 0 1 0 -6.6 0M3 19.5c.500-3.7 2.7-5.5 6-5.5s5.5 1.8 6 5.5M15.5 5.5a3.3 3.3 0 0 1 0 6M17.5 14.3c2 .700 3.2 2.5 3.5 5.2";
            case "user" -> "M8.2 8a3.8 3.8 0 1 0 7.6 0a3.8 3.8 0 1 0 -7.6 0M4.5 20c.700-4 3.5-6 7.5-6s6.8 2 7.5 6";
            case "useradd" -> "M6.4 8a3.6 3.6 0 1 0 7.2 0a3.6 3.6 0 1 0 -7.2 0M3.5 19.5c.600-3.8 3-5.5 6.5-5.5 1.5 0 2.8.300 3.9 1M18 14v6M15 17h6";
            case "userx" -> "M6.4 8a3.6 3.6 0 1 0 7.2 0a3.6 3.6 0 1 0 -7.2 0M3.5 19.5c.600-3.8 3-5.5 6.5-5.5 1.5 0 2.8.300 3.9 1M16 15l4 4M20 15l-4 4";
            case "at" -> "M8.6 12a3.4 3.4 0 1 0 6.8 0a3.4 3.4 0 1 0 -6.8 0M15.4 8.6V13a2.2 2.2 0 0 0 4.6 0v-1a8 8 0 1 0-3.5 6.6";
            case "eye" -> "M3 12c2.5-4.5 5.5-6.5 9-6.5s6.5 2 9 6.5c-2.5 4.5-5.5 6.5-9 6.5S5.5 16.5 3 12zM9.4 12a2.6 2.6 0 1 0 5.2 0a2.6 2.6 0 1 0 -5.2 0";
            case "eyeoff" -> "M9.5 5.9A9 9 0 0 1 12 5.5c3.5 0 6.5 2 9 6.5a17 17 0 0 1-2.6 3.5M6 7.5A16 16 0 0 0 3 12c2.5 4.5 5.5 6.5 9 6.5 1.5 0 2.9-.400 4.2-1.1M4 4l16 16";
            case "image" -> "M4 5h16v14H4zM4 16l5-5 4 4 2-2 5 4M14.3 9a1.2 1.2 0 1 0 2.4 0a1.2 1.2 0 1 0 -2.4 0";
            case "video" -> "M4 6.5h11v11H4zM15 11l5-3v8l-5-3z";
            case "mic" -> "M12 4a2.5 2.5 0 0 1 2.5 2.5v5a2.5 2.5 0 0 1-5 0v-5A2.5 2.5 0 0 1 12 4zM6.5 11.5a5.5 5.5 0 0 0 11 0M12 17v3.5";
            case "poll" -> "M5 5v14M5 7.5h9v3H5zM5 13.5h14v3H5z";
            case "cal" -> "M4 6h16v14H4zM4 10.5h16M8.5 3.5V8M15.5 3.5V8";
            case "offline" -> "M4 4l16 16M7.5 12.5a6.5 6.5 0 0 1 3-1.7M4.5 9.5a11 11 0 0 1 3.8-2.3M12 7a11 11 0 0 1 7.5 2.5M15.5 11.8l1 .700M12 17.5v.010";
            case "swap" -> "M4 9h14M15 5.5 18.5 9 15 12.5M20 16H6M9 12.5 5.5 16 9 19.5";
            case "logout" -> "M14 5H5v14h9M10 12h10M17 9l3 3-3 3";
            case "help" -> "M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M9.7 9.7a2.3 2.3 0 1 1 3.3 2.2c-.700.4-1 .800-1 1.6M12 16v.010";
            case "info" -> "M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M12 11v5M12 8v.010";
            case "subs" -> "M4 9h16v11H4zM6 6h12M8 3.5h8M10.5 12v5l4-2.5z";
            case "draft" -> "M6 3.5h8l4 4v13H6zM14 3.5v4h4M9 12h6M9 15.5h4";
            case "clock" -> "M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M12 7.5V12l3 2";
            case "mail" -> "M4 6.5h16v11.5H4zM4 7l8 6 8-6";
            case "send" -> "M4 12 20 4.5 15 20l-3.5-6.5zM11.5 13.5 20 4.5";
            case "archive" -> "M4 5h16v4H4zM5.5 9v10.5h13V9M10 13h4";
            case "reply" -> "M10 7 4.5 12l5.5 5v-3.2c5 0 7.5 1.2 9.5 4.2 0-6-3.5-9-9.5-9z";
            case "block" -> "M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M6.5 6.5l11 11";
            case "smile" -> "M4 12a8 8 0 1 0 16 0a8 8 0 1 0 -16 0M8.5 14a4 4 0 0 0 7 0M9 9.5v.010M15 9.5v.010";
            case "speed" -> "M4 16a8 8 0 1 1 16 0M12 16l4-5";
            case "card" -> "M4 5h16v14H4zM4 14h16";
            case "open" -> "M13 4h7v7M20 4l-9 9M18 14v6H4V6h6";
            case "warn" -> "M12 4.5 21 19.5H3zM12 10v4.5M12 17v.010";
            case "pin" -> "M9 4h6l-1 6 3 3H7l3-3zM12 13v7";
            case "code" -> "M9 7l-5 5 5 5M15 7l5 5-5 5";
            case "quote" -> "M5 7h5v5c0 2.5-1.5 4-4 5M14 7h5v5c0 2.5-1.5 4-4 5";
            case "bold" -> "M8 5h5a3.3 3.3 0 0 1 0 6.6H8zM8 11.6h6a3.5 3.5 0 0 1 0 7H8z";
            case "italic" -> "M10 5h7M7 19h7M14 5l-4 14";
            case "ol" -> "M10 6h10M10 12h10M10 18h10M4.5 4.5 6 4v4M4 11h2.5L4 14.5h2.5";
            case "radio" -> "M10 12a2 2 0 1 0 4 0a2 2 0 1 0 -4 0M7.5 16.5a6.4 6.4 0 0 1 0-9M16.5 7.5a6.4 6.4 0 0 1 0 9M4.7 19.3a10.4 10.4 0 0 1 0-14.6M19.3 4.7a10.4 10.4 0 0 1 0 14.6";
            case "key" -> "M4.5 15a3.5 3.5 0 1 0 7 0a3.5 3.5 0 1 0 -7 0M10.5 12.5 19 4M15 8l3 3";
            case "minus" -> "M5 12h14";
            case "news" -> "M4 5h13v14H5.5A1.5 1.5 0 0 1 4 17.5zM17 9h3v8.5a1.5 1.5 0 0 1-3 0M7 9h7M7 12.5h7M7 16h4";
            case "filter" -> "M4 7h16M7 12h10M10 17h4";
            case "sort" -> "M7 5v14M4 16l3 3 3-3M13 7h7M13 12h5M13 17h3";
            case "upload" -> "M12 20V9M8 13l4-4 4 4M5 4.5h14";
            case "gift" -> "M4 9h16v4H4zM5.5 13v7h13v-7M12 9v11M12 9c-5 0-5-5-2.5-5C11 4 12 6 12 9c0-3 1-5 2.5-5C17 4 17 9 12 9";
            case "spark" -> "M12 4l1.8 6.2L20 12l-6.2 1.8L12 20l-1.8-6.2L4 12l6.2-1.8z";
            case "camera" -> "M4 8h3.5L9 5.5h6L16.5 8H20v11H4zM8.7 13a3.3 3.3 0 1 0 6.6 0a3.3 3.3 0 1 0 -6.6 0";
            case "up" -> "M12 4l7 8h-4v7.5H9V12H5z";
            case "shield" -> "M12 3.5l7 2.5v5.5c0 4.5-3 7.5-7 9-4-1.5-7-4.5-7-9V6z";
            case "data" -> "M8 4v16M5 7l3-3 3 3M16 20V4M13 17l3 3 3-3";
            case "hash" -> "M9 4 7 20M17 4l-2 16M4.5 9H20M4 15h15.5";
            default -> throw new IllegalArgumentException(name);
        };
    }

    @Override public void draw(Canvas canvas) {
        int save = canvas.save();
        Rect area = getBounds();
        canvas.translate(area.left, area.top);
        canvas.scale(area.width() / 24f, area.height() / 24f);
        if (fill != 0 || solid) {
            int line = paint.getColor();
            if (!solid) paint.setColor(fill);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawPath(path, paint);
            paint.setColor(line);
        }
        if (!solid) {
            paint.setStyle(Paint.Style.STROKE);
            canvas.drawPath(path, paint);
        }
        canvas.restoreToCount(save);
    }

    @Override public int getIntrinsicWidth() { return side; }
    @Override public int getIntrinsicHeight() { return side; }
    @Override public void setAlpha(int value) { paint.setAlpha(value); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
