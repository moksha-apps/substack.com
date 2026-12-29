package applet;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** Puts buttons side by side and starts a new line when the next one doesn't fit. */
final class Wrap extends ViewGroup {
    private final int gap;

    Wrap(Context context, int gap) {
        super(context);
        this.gap = gap;
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int room = MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED ? Integer.MAX_VALUE : MeasureSpec.getSize(widthSpec);
        int limit = room == Integer.MAX_VALUE ? MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED) : MeasureSpec.makeMeasureSpec(room, MeasureSpec.AT_MOST);
        for (int i = 0; i < getChildCount(); i++)
            getChildAt(i).measure(limit, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        int[] size = lines(room, false);
        setMeasuredDimension(resolveSize(size[0], widthSpec), resolveSize(size[1], heightSpec));
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) { lines(right - left, true); }

    /** Goes through the lines once, to measure them or to place the buttons. Returns the width and height they need. */
    private int[] lines(int room, boolean place) {
        boolean mirrored = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        int x = 0, y = 0, tall = 0, wide = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            int width = child.getMeasuredWidth(), height = child.getMeasuredHeight();
            if (x > 0 && x + width > room) {
                x = 0;
                y += tall + gap;
                tall = 0;
            }
            if (place) {
                int from = mirrored ? room - x - width : x;
                child.layout(from, y, from + width, y + height);
            }
            wide = Math.max(wide, x + width);
            tall = Math.max(tall, height);
            x += width + gap;
        }
        return new int[]{wide, y + tall};
    }
}
