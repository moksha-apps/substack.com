package applet;

import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import java.util.ArrayList;
import java.util.List;

/** A short list put in order by its handles. The held line follows the finger and the others step aside. */
final class Order extends ScrollView {
    interface Moved { void run(int from, int to); }

    private final Kit kit;
    private final LinearLayout list;
    private final Moved moved;
    private View held;
    private int from, to;
    private float grabbed;

    Order(Kit kit, List<View> lines, List<String> names, Moved moved) {
        super(kit.context);
        this.kit = kit;
        this.moved = moved;
        list = kit.column();
        list.setClipChildren(false);
        addView(list, -1, -2);
        for (int i = 0; i < lines.size(); i++) add(lines.get(i), names.get(i));
    }

    private void add(View line, String name) {
        LinearLayout row = kit.row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(kit.ruled(kit.p.paper));
        FrameLayout handle = new FrameLayout(kit.context);
        ImageView mark = kit.glyph("drag", kit.p.muted, 21);
        handle.addView(mark, new FrameLayout.LayoutParams(kit.dp(21), kit.dp(21), Gravity.CENTER));
        handle.setContentDescription("Move " + name);
        handle.setFocusable(true);
        handle.setOnTouchListener((v, event) -> drag(row, event));
        handle.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.addAction(new AccessibilityNodeInfo.AccessibilityAction(android.R.id.button1, "Move up"));
                info.addAction(new AccessibilityNodeInfo.AccessibilityAction(android.R.id.button2, "Move down"));
            }
            @Override public boolean performAccessibilityAction(View host, int action, Bundle args) {
                int at = list.indexOfChild(row), step = action == android.R.id.button1 ? -1 : action == android.R.id.button2 ? 1 : 0;
                if (step == 0 || at + step < 0 || at + step >= list.getChildCount()) return super.performAccessibilityAction(host, action, args);
                place(row, at, at + step);
                return true;
            }
        });
        row.addView(handle, new LinearLayout.LayoutParams(kit.dp(48), kit.dp(56)));
        line.setBackground(null);
        row.addView(line, new LinearLayout.LayoutParams(0, -2, 1));
        list.addView(row, -1, -2);
    }

    private boolean drag(View row, MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                if (held != null) return false;
                requestDisallowInterceptTouchEvent(true);
                held = row;
                from = to = list.indexOfChild(row);
                grabbed = event.getRawY() + getScrollY();
                row.setZ(kit.dp(6));
                row.setBackground(kit.outline(kit.p.card, kit.p.edge, 3));
                Motion.commit(row);
            }
            case MotionEvent.ACTION_MOVE -> {
                if (held != row) return false;
                row.setTranslationY(event.getRawY() + getScrollY() - grabbed);
                float middle = row.getY() + row.getHeight() / 2f;
                int next = from;
                for (int i = 0; i < list.getChildCount(); i++) {
                    View other = list.getChildAt(i);
                    float line = other.getTop() + other.getHeight() / 2f;
                    if (i < from && middle < line) { next = i; break; }
                    if (i > from && middle > line) next = i;
                }
                if (next != to) { to = next; Motion.commit(row); part(); }
                float top = row.getY() - getScrollY();
                if (top < 0) scrollBy(0, -kit.dp(6));
                else if (top + row.getHeight() > getHeight()) scrollBy(0, kit.dp(6));
            }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (held != row) return false;
                int end = event.getActionMasked() == MotionEvent.ACTION_UP ? to : from;
                to = end;
                part();
                float goal = end == from ? 0 : end > from
                    ? list.getChildAt(end).getBottom() - row.getBottom() : list.getChildAt(end).getTop() - row.getTop();
                row.animate().translationY(goal).setDuration(Motion.on(kit.context) ? Motion.STATE : 0).setInterpolator(Motion.EASE).withEndAction(() -> {
                    held = null;
                    row.setZ(0);
                    row.setBackground(kit.ruled(kit.p.paper));
                    place(row, from, end);
                }).start();
            }
            default -> { }
        }
        return true;
    }

    private void part() {
        for (int i = 0; i < list.getChildCount(); i++) {
            View other = list.getChildAt(i);
            if (other == held) continue;
            int step = i > from && i <= to ? -held.getHeight() : i < from && i >= to ? held.getHeight() : 0;
            other.animate().translationY(step).setDuration(Motion.on(kit.context) ? Motion.STATE : 0).setInterpolator(Motion.EASE).start();
        }
    }

    private void place(View row, int old, int next) {
        for (int i = 0; i < list.getChildCount(); i++) {
            list.getChildAt(i).animate().cancel();
            list.getChildAt(i).setTranslationY(0);
        }
        if (old == next) return;
        list.removeView(row);
        list.addView(row, next);
        moved.run(old, next);
    }
}
