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
    private Snack() {}

    /** What a message offers. It ends once: by the tap, or by the message going away for any reason. */
    private static final class Offer {
        private final Runnable lapsed;
        private boolean over;
        Offer(Runnable lapsed) { this.lapsed = lapsed; }

        boolean take() {
            if (over) return false;
            return over = true;
        }

        void lapse() { if (take() && lapsed != null) lapsed.run(); }
    }

    /** Stays above this much of the window, so it never lies on the small player's buttons. Runs one of the two: what the button does, or what follows when the offer ended without it. */
    static void show(Activity app, Kit kit, int above, String words, String action, Runnable run, Runnable lapsed) {
        Offer offer = new Offer(lapsed);
        if (app.isFinishing() || app.isDestroyed()) { offer.lapse(); return; }
        ViewGroup host = app.findViewById(android.R.id.content);
        clear(app);
        LinearLayout bar = kit.row();
        bar.setTag(offer);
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
            kit.tap(button, () -> {
                if (!offer.take()) return;
                button.setEnabled(false);
                drop(bar);
                run.run();
            });
            bar.addView(button);
        }
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        place.leftMargin = place.rightMargin = kit.dp(12);
        var edges = androidx.core.view.ViewCompat.getRootWindowInsets(host);
        int below = edges == null ? 0 : edges.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars() |
            androidx.core.view.WindowInsetsCompat.Type.ime()).bottom;
        place.bottomMargin = Math.max(below + kit.dp(70), above + kit.dp(8));
        host.addView(bar, place);
        label.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        Motion.fadeIn(bar);
        bar.postDelayed(() -> drop(bar), time(app, action != null));
    }

    private static int time(Activity app, boolean action) {
        int wait = action ? 5000 : 3000;
        AccessibilityManager access = app.getSystemService(AccessibilityManager.class);
        return access == null || android.os.Build.VERSION.SDK_INT < 29 ? wait : access.getRecommendedTimeoutMillis(wait,
            AccessibilityManager.FLAG_CONTENT_TEXT | (action ? AccessibilityManager.FLAG_CONTENT_CONTROLS : 0));
    }

    static void clear(Activity app) {
        ViewGroup host = app.findViewById(android.R.id.content);
        for (int i = host.getChildCount() - 1; i >= 0; i--) {
            View old = host.getChildAt(i);
            if (!(old.getTag() instanceof Offer offer)) continue;
            old.setTag(null);
            host.removeView(old);
            offer.lapse();
        }
    }

    private static void drop(View bar) {
        if (!(bar.getTag() instanceof Offer offer)) return;
        bar.setTag(null);
        offer.lapse();
        // It fades for a moment longer, and by then it offers nothing.
        for (int i = 0; bar instanceof ViewGroup group && i < group.getChildCount(); i++) {
            group.getChildAt(i).setEnabled(false);
            group.getChildAt(i).setClickable(false);
            group.getChildAt(i).setFocusable(false);
        }
        bar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        if (bar.getParent() == null) return;
        Motion.fadeOut(bar, null);
    }
}
