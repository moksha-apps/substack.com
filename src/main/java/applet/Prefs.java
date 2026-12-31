package applet;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * A settings file whose values may have the wrong type. Such a value counts as not set, so no screen fails on it.
 * When Android can't read the whole file, it is copied apart before the first write, and nothing is written when
 * that copy fails.
 */
final class Prefs implements SharedPreferences {
    /** Files this process has read, or has copied apart. */
    private static final Set<String> SOUND = ConcurrentHashMap.newKeySet();
    /** Work whose last write failed. It waits in memory, so an editor that opens again still has it. */
    private static final Map<String, Object> HELD = new ConcurrentHashMap<>();

    private final Context app;
    private final String name;
    private final SharedPreferences file;

    private Prefs(Context app, String name) {
        this.app = app;
        this.name = name;
        file = app.getSharedPreferences(name, Context.MODE_PRIVATE);
    }

    static SharedPreferences of(Context context, String name) { return new Prefs(context, name); }

    // A file that can't be read at all

    private static File place(Context app, String name) { return new File(app.getDataDir(), "shared_prefs/" + name + ".xml"); }

    /** Android answers a settings file it can't read with an empty list, and the next write would replace the file. */
    static boolean unreadable(Context app, String name) {
        File file = place(app, name);
        if (!app.getSharedPreferences(name, Context.MODE_PRIVATE).getAll().isEmpty() || !file.exists()) return false;
        try { return !new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8)
            .matches("\\s*(?:<\\?xml\\s+version\\s*=\\s*(['\"])1\\.0\\1(?:\\s+encoding\\s*=\\s*(['\"])(?i:utf-8)\\2)?"
                + "(?:\\s+standalone\\s*=\\s*(['\"])(?:yes|no)\\3)?\\s*\\?>\\s*)?<map(?:\\s*/>|\\s*>\\s*</map>)\\s*"); }
        catch (IOException error) { return true; }
    }

    /** What this file and its unreadable copies take. */
    static long bytes(Context app, String name) throws IOException {
        long all = Copies.size(place(app, name));
        for (File aside : asides(app, name)) all += Copies.size(aside);
        return all;
    }

    /** The unreadable files of this name that were copied apart, oldest first. */
    static List<File> asides(Context app, String name) {
        File[] found = app.getNoBackupFilesDir().listFiles((folder, one) -> one.startsWith("unreadable-" + name + "-")
            && one.substring(name.length() + 12).matches("[0-9]{1,19}"));
        if (found == null) return List.of();
        Arrays.sort(found);
        return List.of(found);
    }

    /** Copies an unreadable file apart, whole. False when the phone can't. */
    static synchronized boolean preserve(Context app, String name) {
        if (SOUND.contains(name)) return true;
        if (unreadable(app, name)) {
            try {
                byte[] all = Files.readAllBytes(place(app, name).toPath());
                boolean there = false;
                for (File old : asides(app, name)) there |= Arrays.equals(all, Files.readAllBytes(old.toPath()));
                if (!there) {
                    File part = new File(app.getNoBackupFilesDir(), "unreadable.part");
                    try (FileOutputStream out = new FileOutputStream(part)) {
                        out.write(all);
                        out.getFD().sync();
                    }
                    if (!Arrays.equals(all, Files.readAllBytes(part.toPath()))
                        || !part.renameTo(new File(app.getNoBackupFilesDir(), "unreadable-" + name + "-" + System.currentTimeMillis()))) return false;
                }
            } catch (IOException error) { return false; }
        }
        SOUND.add(name);
        return true;
    }

    // Work that didn't reach the phone

    private static String slot(SharedPreferences store, String key) { return ((Prefs) store).name + "\n" + key; }
    static Object held(SharedPreferences store, String key) { return HELD.get(slot(store, key)); }

    /** Runs on the writer. Keeps the work in memory when its write failed and lets go of it when it didn't. */
    static boolean settle(SharedPreferences store, String key, Object work, boolean written) {
        if (written) HELD.remove(slot(store, key)); else if (work != null) HELD.put(slot(store, key), work);
        return written;
    }

    /** Everything that waits in memory for one file, as text. */
    static String waiting(String name) {
        StringBuilder all = new StringBuilder();
        HELD.forEach((key, work) -> { if (key.startsWith(name + "\n")) all.append(work).append('\n'); });
        return all.toString();
    }

    static void forget(String name) { HELD.keySet().removeIf(key -> key.startsWith(name + "\n")); }

    // Values

    /** Android reads a set back with whatever its file holds, also nothing or a number. */
    private static boolean whole(Set<?> all) {
        for (Object one : all) if (!(one instanceof String)) return false;
        return true;
    }

    /** Whether a set may be written here. A value of another type is damaged, and it stays as it is. */
    static boolean holds(SharedPreferences store, String key) {
        Object value = store.getAll().get(key);
        return value == null || value instanceof Set<?> all && whole(all);
    }

    /**
     * Puts a stored text apart that this edit would write over, when it is of another type or the caller can't read
     * all of it. It stays whole under "damaged" until the person deletes it.
     */
    static Editor spare(SharedPreferences store, Editor edit, String... keys) { return spare(store, edit, (key, words) -> false, keys); }

    static Editor spare(SharedPreferences store, Editor edit, java.util.function.BiPredicate<String, String> torn, String... keys) {
        Map<String, ?> all = store.getAll();
        List<String> found = new ArrayList<>();
        for (String key : keys) {
            Object value = all.get(key);
            if (value == null || value instanceof String words && !torn.test(key, words)) continue;
            found.add(String.valueOf(value));
        }
        return found.isEmpty() ? edit : edit.putString("damaged", apart(store, String.join("\n\n", found)));
    }

    /** What is kept apart in this file, whatever its type. */
    static String damaged(SharedPreferences store) {
        Object kept = store.getAll().get("damaged");
        return kept == null ? "" : String.valueOf(kept);
    }

    /** The text for "damaged" with one more part at its end. */
    static String apart(SharedPreferences store, String more) {
        String before = damaged(store);
        return before.isEmpty() ? more : before + "\n\n" + more;
    }

    /** Deletes the text the person saw. Text that came later stays. */
    static boolean dropDamaged(SharedPreferences store, String shown) {
        return shown.isEmpty() || damaged(store).equals(shown) && store.edit().remove("damaged").commit();
    }

    private static <T> T read(Supplier<T> value, T usual) {
        try { return value.get(); } catch (ClassCastException other) { return usual; }
    }

    @Override public Map<String, ?> getAll() { return file.getAll(); }
    @Override public String getString(String key, String usual) { return read(() -> file.getString(key, usual), usual); }
    @Override public Set<String> getStringSet(String key, Set<String> usual) {
        Set<String> stored = read(() -> file.getStringSet(key, usual), usual), good = new java.util.HashSet<>();
        if (stored == null || whole(stored)) return stored;
        for (Object one : (Set<?>) stored) if (one instanceof String words) good.add(words);
        return good;
    }
    @Override public int getInt(String key, int usual) { return read(() -> file.getInt(key, usual), usual); }
    @Override public long getLong(String key, long usual) { return read(() -> file.getLong(key, usual), usual); }
    @Override public float getFloat(String key, float usual) { return read(() -> file.getFloat(key, usual), usual); }
    @Override public boolean getBoolean(String key, boolean usual) { return read(() -> file.getBoolean(key, usual), usual); }
    @Override public boolean contains(String key) { return file.contains(key); }
    @Override public Editor edit() { return new Careful(file.edit()); }
    @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener told) { file.registerOnSharedPreferenceChangeListener(told); }
    @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener told) { file.unregisterOnSharedPreferenceChangeListener(told); }

    /** Stands for a key that has no value. */
    private static final Object NOTHING = new Object();

    /**
     * Android changes its copy in memory before it writes the file, and keeps the change when the file fails. The next
     * write would then bring half of that work along. So what this edit changed goes back, unless something else has
     * changed it since.
     */
    private void undo(Map<String, ?> before, Map<String, Object> changed) {
        Map<String, ?> now = file.getAll();
        Editor back = file.edit();
        changed.forEach((key, value) -> {
            if (value == NOTHING ? now.containsKey(key) : !value.equals(now.get(key))) return;
            Object old = before.get(key);
            if (old instanceof String one) back.putString(key, one);
            else if (old instanceof Integer one) back.putInt(key, one);
            else if (old instanceof Long one) back.putLong(key, one);
            else if (old instanceof Float one) back.putFloat(key, one);
            else if (old instanceof Boolean one) back.putBoolean(key, one);
            else if (old instanceof Set<?> all) {
                @SuppressWarnings("unchecked") Set<String> same = (Set<String>) all;
                back.putStringSet(key, same);
            } else back.remove(key);
        });
        back.apply();
    }

    /** Writes only to a file that was read or copied apart. */
    private final class Careful implements Editor {
        private final Editor edit;
        private final Map<String, Object> changed = new java.util.HashMap<>();
        private boolean cleared;
        Careful(Editor edit) { this.edit = edit; }
        private void note(String key, Object value) { changed.put(key, value == null ? NOTHING : value); }
        @Override public Editor putString(String key, String value) { edit.putString(key, value); note(key, value); return this; }
        @Override public Editor putStringSet(String key, Set<String> value) { edit.putStringSet(key, value); note(key, value == null ? null : new java.util.HashSet<>(value)); return this; }
        @Override public Editor putInt(String key, int value) { edit.putInt(key, value); note(key, value); return this; }
        @Override public Editor putLong(String key, long value) { edit.putLong(key, value); note(key, value); return this; }
        @Override public Editor putFloat(String key, float value) { edit.putFloat(key, value); note(key, value); return this; }
        @Override public Editor putBoolean(String key, boolean value) { edit.putBoolean(key, value); note(key, value); return this; }
        @Override public Editor remove(String key) { edit.remove(key); note(key, null); return this; }
        @Override public Editor clear() { edit.clear(); cleared = true; return this; }
        @Override public boolean commit() {
            if (!preserve(app, name)) return false;
            Map<String, ?> before = file.getAll();
            if (edit.commit()) return true;
            if (!cleared) undo(before, changed); // Only an erasure clears a whole file, and it asks again by itself.
            return false;
        }
        @Override public void apply() { if (preserve(app, name)) edit.apply(); }
    }
}
