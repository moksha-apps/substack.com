package applet;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.LinearLayout;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The sign-ins on this phone and the one that is open. Nothing opens and nothing is written until the person chooses,
 * unless they chose before and that sign-in is ready.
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
        return named(all.get("slot")) && sign(all, (Integer) all.get("slot")) == Sign.READY ? (Integer) all.get("slot") : 0;
    }

    /** Nothing was ever written here, so there is no account to choose. Any setting at all shows the applet was used. */
    static boolean untouched(Context app, SharedPreferences prefs) {
        return prefs.getAll().isEmpty() && !Prefs.unreadable(app, "reader");
    }

    private static boolean named(Object slot) { return slot instanceof Integer number && valid(number); }

    private static Sign sign(Map<String, ?> all, int slot) {
        Object profile = all.get("profile-" + slot);
        if (profile == null) return all.containsKey("keeper-" + slot) ? Sign.LOST : Sign.NEW;
        return profile instanceof String id && id.matches("[0-9a-f]{32}") ? Sign.READY : Sign.DAMAGED;
    }

    private static String fresh() {
        byte[] bytes = new byte[16];
        new SecureRandom().nextBytes(bytes);
        StringBuilder id = new StringBuilder();
        for (byte b : bytes) id.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
        return id.toString();
    }

    /** Writes down the person's choice. A file or an entry that can't be read is put aside first, never dropped. */
    static boolean choose(Context app, SharedPreferences prefs, int slot) { return choose(app, prefs, slot, true); }

    /**
     * The person switched to this account from another one. An unused account gets its sign-in now. One whose sign-in
     * can't be read is only named, and the neutral screen asks before anything replaces it.
     */
    static boolean move(Context app, SharedPreferences prefs, int slot, int from) {
        Sign sign = sign(prefs.getAll(), slot);
        Object before = prefs.getAll().get("from");
        if (prefs.edit().putInt("from", from).commit() && choose(app, prefs, slot, sign == Sign.READY || sign == Sign.NEW)) return true;
        restore(prefs.edit(), "from", before).commit();
        return false;
    }

    /** When the phone can't write the choice down, it isn't made: this run goes on with what was there before. */
    private static boolean choose(Context app, SharedPreferences prefs, int slot, boolean open) {
        Map<String, ?> all = prefs.getAll();
        if (!Prefs.preserve(app, "reader")) return false;
        SharedPreferences.Editor edit = prefs.edit().putInt("slot", slot);
        List<String> added = new ArrayList<>();
        if (all.get("slot") != null && !named(all.get("slot"))) added.add(aside(edit, "slot", all.get("slot")));
        String profile = "profile-" + slot, suspended = "suspended-" + slot;
        Sign sign = sign(all, slot);
        if (open && sign != Sign.READY) {
            if (sign == Sign.DAMAGED) added.add(aside(edit, profile, all.get(profile)));
            // A new sign-in proves nobody, so what an earlier account kept here stays closed until Substack answers.
            edit.putString(profile, fresh()).putBoolean(suspended, true);
        }
        if (edit.commit()) return true;
        SharedPreferences.Editor back = prefs.edit();
        for (String key : added) back.remove(key);
        for (String key : new String[]{"slot", profile, suspended}) restore(back, key, all.get(key));
        back.commit();
        return false;
    }

    private static SharedPreferences.Editor restore(SharedPreferences.Editor edit, String key, Object value) {
        if (value instanceof Integer number) return edit.putInt(key, number);
        if (value instanceof Long number) return edit.putLong(key, number);
        if (value instanceof Float number) return edit.putFloat(key, number);
        if (value instanceof Boolean flag) return edit.putBoolean(key, flag);
        if (value instanceof String words) return edit.putString(key, words);
        // Android writes back whatever a set was read with.
        if (value instanceof java.util.Set<?> all) {
            @SuppressWarnings("unchecked") java.util.Set<String> same = (java.util.Set<String>) all;
            return edit.putStringSet(key, same);
        }
        return edit.remove(key);
    }

    /** Copies a value of another type under a name of its own, in the write that replaces it. */
    static void aside(SharedPreferences.Editor edit, Map<String, ?> all, String key, Class<?> usual) {
        Object value = all.get(key);
        if (value != null && !usual.isInstance(value)) aside(edit, key, value);
    }

    private static String aside(SharedPreferences.Editor edit, String key, Object value) {
        String name = "aside-" + key + "-" + System.currentTimeMillis();
        edit.putString(name, String.valueOf(value));
        return name;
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
