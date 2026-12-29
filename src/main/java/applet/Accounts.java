package applet;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.LinearLayout;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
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
        if (unreadable(app, all)) return 0;
        Object chosen = all.get("slot");
        if (chosen == null) {
            // Only a phone that never had an account starts with the first one by itself.
            for (int slot = 1; slot <= COUNT; slot++) if (sign(all, slot) != Sign.NEW) return 0;
            return 1;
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

    private static File file(Context app) { return new File(app.getDataDir(), "shared_prefs/reader.xml"); }

    /** Android answers a settings file it can't read with an empty list, and the next write would replace the file. */
    private static boolean unreadable(Context app, Map<String, ?> all) {
        File file = file(app);
        if (!all.isEmpty() || !file.exists()) return false;
        try { return !new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)
            .matches("\\s*(?:<\\?xml\\s+version\\s*=\\s*(['\"])1\\.0\\1(?:\\s+encoding\\s*=\\s*(['\"])(?i:utf-8)\\2)?"
                + "(?:\\s+standalone\\s*=\\s*(['\"])(?:yes|no)\\3)?\\s*\\?>\\s*)?<map(?:\\s*/>|\\s*>\\s*</map>)\\s*"); }
        catch (IOException error) { return true; }
    }

    /** Writes down the person's choice. An entry that can't be read is put aside first, never dropped. */
    static boolean choose(Context app, SharedPreferences prefs, int slot) {
        Map<String, ?> all = prefs.getAll();
        if (unreadable(app, all)) {
            File from = file(app), aside = new File(app.getNoBackupFilesDir(), "reader-unreadable-" + System.currentTimeMillis());
            try {
                Files.copy(from.toPath(), aside.toPath());
                if (aside.length() != from.length()) return false;
            } catch (IOException error) { return false; }
        }
        SharedPreferences.Editor edit = prefs.edit().putInt("slot", slot);
        Sign sign = sign(all, slot);
        if (sign == Sign.DAMAGED) edit.putString("aside-profile-" + slot + "-" + System.currentTimeMillis(), String.valueOf(all.get("profile-" + slot)));
        // A new sign-in proves nobody, so what an earlier account kept here stays closed until Substack answers.
        if (sign != Sign.READY) edit.putString("profile-" + slot, fresh()).putBoolean("suspended-" + slot, true);
        return edit.commit();
    }

    /** A neutral screen. It names no account and opens nothing by itself. */
    static View chooser(MainActivity app, Reader reader, SharedPreferences prefs) {
        Kit kit = reader.kit;
        Map<String, ?> all = prefs.getAll();
        boolean unreadable = unreadable(app, all);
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
