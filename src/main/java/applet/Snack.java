package applet;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** One short message above the tabs, with one thing to do about it. */
final class Snack {
    private static final String TAG = "snack";
    private Snack() {}

    static void show(Activity app, Kit kit, String words) { show(app, kit, words, null, null); }

    static void show(Activity app, Kit kit, String words, String action, Runnable run) {
        if (app.isFinishing() || app.isDestroyed()) return;
        ViewGroup host = app.findViewById(android.R.id.content);
        clear(app);
        LinearLayout bar = kit.row();
        bar.setTag(TAG);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable back = new GradientDrawable();
        back.setColor(kit.p.night);
        back.setCornerRadius(kit.dp(3));
        bar.setBackground(back);
        bar.setPadding(kit.dp(16), kit.dp(4), kit.dp(action == null ? 16 : 6), kit.dp(4));
        bar.setMinimumHeight(kit.dp(48));
        TextView label = kit.text(words, 14, 500, kit.p.onNight);
        label.setPadding(0, kit.dp(8), 0, kit.dp(8));
        bar.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
        if (action != null) {
            TextView button = kit.text(action, 14, 700, kit.p.peach);
            button.setGravity(Gravity.CENTER);
            button.setMinimumHeight(kit.dp(48));
            button.setMinimumWidth(kit.dp(48));
            button.setPadding(kit.dp(12), 0, kit.dp(12), 0);
            Kit.role(button, android.widget.Button.class);
            kit.tap(button, () -> { drop(bar); run.run(); });
            bar.addView(button);
        }
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        place.leftMargin = place.rightMargin = kit.dp(12);
        var edges = androidx.core.view.ViewCompat.getRootWindowInsets(host);
        int below = edges == null ? 0 : edges.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars() |
            androidx.core.view.WindowInsetsCompat.Type.ime()).bottom;
        place.bottomMargin = below + kit.dp(70);
        host.addView(bar, place);
        label.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        Motion.fadeIn(bar);
        bar.postDelayed(() -> drop(bar), time(app, action != null));
    }

    /** How long a notice stays, so work that waits for Undo knows when the offer has ended. */
    static int time(Activity app, boolean action) {
        int wait = action ? 5000 : 3000;
        AccessibilityManager access = app.getSystemService(AccessibilityManager.class);
        return access == null || android.os.Build.VERSION.SDK_INT < 29 ? wait : access.getRecommendedTimeoutMillis(wait,
            AccessibilityManager.FLAG_CONTENT_TEXT | (action ? AccessibilityManager.FLAG_CONTENT_CONTROLS : 0));
    }

    static void clear(Activity app) {
        ViewGroup host = app.findViewById(android.R.id.content);
        View old = host.findViewWithTag(TAG);
        if (old != null) host.removeView(old);
    }

    private static void drop(View bar) {
        if (bar.getParent() == null || bar.getTag() == null) return;
        bar.setTag(null);
        Motion.fadeOut(bar, null);
    }
}
