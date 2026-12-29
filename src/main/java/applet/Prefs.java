package applet;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/** A settings file whose values may have the wrong type. Such a value counts as not set, so no screen fails on it. */
final class Prefs implements SharedPreferences {
    private final SharedPreferences file;

    private Prefs(SharedPreferences file) { this.file = file; }

    static SharedPreferences of(Context context, String name) {
        return new Prefs(context.getSharedPreferences(name, Context.MODE_PRIVATE));
    }

    /** Whether a set may be written here. A value of another type is damaged, and it stays as it is. */
    static boolean holds(SharedPreferences store, String key) {
        Object value = store.getAll().get(key);
        return value == null || value instanceof Set;
    }

    private static <T> T read(Supplier<T> value, T usual) {
        try { return value.get(); } catch (ClassCastException other) { return usual; }
    }

    @Override public Map<String, ?> getAll() { return file.getAll(); }
    @Override public String getString(String key, String usual) { return read(() -> file.getString(key, usual), usual); }
    @Override public Set<String> getStringSet(String key, Set<String> usual) { return read(() -> file.getStringSet(key, usual), usual); }
    @Override public int getInt(String key, int usual) { return read(() -> file.getInt(key, usual), usual); }
    @Override public long getLong(String key, long usual) { return read(() -> file.getLong(key, usual), usual); }
    @Override public float getFloat(String key, float usual) { return read(() -> file.getFloat(key, usual), usual); }
    @Override public boolean getBoolean(String key, boolean usual) { return read(() -> file.getBoolean(key, usual), usual); }
    @Override public boolean contains(String key) { return file.contains(key); }
    @Override public Editor edit() { return file.edit(); }
    @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener told) { file.registerOnSharedPreferenceChangeListener(told); }
    @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener told) { file.unregisterOnSharedPreferenceChangeListener(told); }
}
