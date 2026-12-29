package applet;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.LinearLayout;
import java.security.SecureRandom;
import java.util.Map;

/**
 * The sign-ins on this phone and the one that is open. When the choice or a sign-in can't be read, nothing opens and
 * nothing is written until the person chooses.
 */
final class Accounts {
    static final int COUNT = 2;

    private enum Sign { READY, NEW, LOST, DAMAGED }

    private Accounts() {}

    static boolean valid(int slot) { return slot >= 1 && slot <= COUNT; }

    /** The account to open, or 0 when only the person can say. */
    static int selected(Context app, SharedPreferences prefs) {
        Map<String, ?> all = prefs.getAll();
        if (Prefs.unreadable(app, "reader")) return 0;
        Object chosen = all.get("slot");
        if (chosen == null) {
            // Any other setting shows the applet was used here. Only an empty store starts with the first one by itself.
            return all.isEmpty() ? 1 : 0;
        }
        if (!(chosen instanceof Integer slot) || !valid(slot)) return 0;
        Sign sign = sign(all, slot);
        return sign == Sign.READY || sign == Sign.NEW ? slot : 0;
    }

    private static Sign sign(Map<String, ?> all, int slot) {
        Object profile = all.get("profile-" + slot);
        if (profile == null) return all.containsKey("keeper-" + slot) ? Sign.LOST : Sign.NEW;
        return profile instanceof String id && id.matches("[0-9a-f]{32}") ? Sign.READY : Sign.DAMAGED;
    }

    static String fresh() {
        byte[] bytes = new byte[16];
        new SecureRandom().nextBytes(bytes);
        StringBuilder id = new StringBuilder();
        for (byte b : bytes) id.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
        return id.toString();
    }

    /** Writes down the person's choice. A file or an entry that can't be read is put aside first, never dropped. */
    static boolean choose(Context app, SharedPreferences prefs, int slot) {
        Map<String, ?> all = prefs.getAll();
        if (!Prefs.preserve(app, "reader")) return false;
        SharedPreferences.Editor edit = prefs.edit().putInt("slot", slot);
        aside(edit, all, "slot", Integer.class);
        Sign sign = sign(all, slot);
        if (sign == Sign.DAMAGED) edit.putString("aside-profile-" + slot + "-" + System.currentTimeMillis(), String.valueOf(all.get("profile-" + slot)));
        // A new sign-in proves nobody, so what an earlier account kept here stays closed until Substack answers.
        if (sign != Sign.READY) edit.putString("profile-" + slot, fresh()).putBoolean("suspended-" + slot, true);
        return edit.commit();
    }

    /** Copies a value of another type under a name of its own, in the write that replaces it. */
    static void aside(SharedPreferences.Editor edit, Map<String, ?> all, String key, Class<?> usual) {
        Object value = all.get(key);
        if (value != null && !usual.isInstance(value)) edit.putString("aside-" + key + "-" + System.currentTimeMillis(), String.valueOf(value));
    }

    /** A neutral screen. It names no account and opens nothing by itself. */
    static View chooser(MainActivity app, Reader reader, SharedPreferences prefs) {
        Kit kit = reader.kit;
        Map<String, ?> all = prefs.getAll();
        boolean unreadable = Prefs.unreadable(app, "reader");
        LinearLayout box = kit.column();
        box.addView(kit.empty(true, "Which account?", unreadable
            ? "The list of sign-ins on this phone can't be read. Nothing was opened or changed. Close the applet and open it again first. If you choose an account here, the unreadable list is kept aside and you sign in again."
            : "The applet can't tell which account was open last, so it opened none."));
        for (int i = 1; i <= COUNT; i++) {
            int slot = i;
            Sign sign = sign(all, slot);
            String detail = switch (sign) {
                case READY -> "Opens the sign-in kept on this phone";
                case NEW -> unreadable ? "Starts with a new sign-in" : "Not used yet";
                case LOST, DAMAGED -> "Its sign-in can't be read. You would sign in again";
            };
            box.addView(kit.line("user", "Account " + slot, detail, kit.chevron(), () -> {
                if (sign == Sign.READY || sign == Sign.NEW && !unreadable) { app.openAccount(slot); return; }
                reader.readerDialog().setTitle("Start with a new sign-in?")
                    .setMessage("Account " + slot + " gets a new sign-in. What can't be read is kept aside on this phone, and no saved posts, drafts or downloads are removed.")
                    .setNegativeButton("Cancel", null).setPositiveButton("New sign-in", (d, w) -> app.openAccount(slot)).show();
            }));
        }
        View scroll = kit.scroll(box);
        scroll.setBackgroundColor(reader.paper);
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(scroll, (view, insets) -> {
            var edges = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars() | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
            view.setPadding(edges.left, edges.top, edges.right, edges.bottom);
            return insets;
        });
        return scroll;
    }
}
