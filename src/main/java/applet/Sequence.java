package applet;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The order in which one list was shown. Posts that come again keep their places among each other, so none moves under a
 * finger. Posts that weren't there before stay where Substack puts them.
 */
final class Sequence {
    private static final int MOST = 400;
    /** The posts as they were shown, and as Substack gave them last. */
    private List<String> held = new ArrayList<>(), given = List.of();
    /** Every name a post went by. Its link changes once Substack's own answer has named it. */
    private final Map<String, String> names = new HashMap<>();
    /** Which kinds of link a post is known by: 1 is Substack's own number, 2 the publication's address. */
    private final Map<String, Integer> kinds = new HashMap<>();

    /** Whether Substack's last answer had another order than the one shown. */
    boolean differs() {
        List<String> shown = new ArrayList<>(held);
        shown.retainAll(new HashSet<>(given));
        return !shown.equals(given);
    }

    /** The name of a row that was in one of the answers. */
    String key(JSONObject row) {
        String link = Shelf.link(row);
        return names.getOrDefault(link, link);
    }

    /** Puts the rows of a new answer into the order that was shown. */
    void hold(JSONArray rows) {
        List<String> keys = keys(rows);
        given = List.copyOf(keys);
        Set<String> here = new HashSet<>(keys), before = new HashSet<>(held);
        List<String> kept = new ArrayList<>(held);
        kept.retainAll(here);
        List<String> now = new ArrayList<>(keys);
        int next = 0;
        for (int i = 0; i < now.size(); i++) if (before.contains(now.get(i))) now.set(i, kept.get(next++));
        arrange(rows, keys, now);
        // A post that is missing for a moment finds its place again.
        for (int i = 0; i < now.size(); i++)
            if (!before.contains(now.get(i))) held.add(i == 0 ? 0 : held.indexOf(now.get(i - 1)) + 1, now.get(i));
        if (held.size() > MOST) { held = now; names.values().retainAll(here); kinds.keySet().retainAll(here); }
    }

    /**
     * Takes the order of Substack's last answer, because the person asked for the top of the list. False when the rows
     * aren't the ones of that answer.
     */
    boolean release(JSONArray rows) {
        List<String> keys = keys(rows), now = new ArrayList<>(given);
        now.retainAll(new HashSet<>(keys));
        if (now.size() != keys.size()) return false;
        arrange(rows, keys, now);
        held = now;
        return true;
    }

    private static void arrange(JSONArray rows, List<String> keys, List<String> now) {
        if (keys.equals(now)) return;
        Map<String, Object> by = new HashMap<>();
        for (int i = 0; i < keys.size(); i++) by.put(keys.get(i), rows.opt(i));
        try { for (int i = 0; i < now.size(); i++) rows.put(i, by.get(now.get(i))); }
        catch (JSONException never) { throw new IllegalStateException(never); }
    }

    /**
     * One key for each row. The links decide first. Title and publication only join a row to a post that was known by the
     * other kind of link, so a new post with the title of an old one stays a new post.
     */
    private List<String> keys(JSONArray rows) {
        String[] keys = new String[rows.length()];
        Set<String> taken = new HashSet<>();
        for (int i = 0; i < keys.length; i++) {
            JSONObject row = rows.optJSONObject(i);
            keys[i] = free(names.get(Shelf.link(row)), taken);
            if (keys[i] == null) keys[i] = free(names.get(row.optString("source")), taken);
            if (keys[i] != null) taken.add(keys[i]);
        }
        for (int i = 0; i < keys.length; i++) {
            JSONObject row = rows.optJSONObject(i);
            String title = title(row), link = Shelf.link(row), source = row.optString("source");
            int kind = (link.startsWith("https://substack.com/") ? 1 : 2) | (source.isEmpty() ? 0 : 2);
            if (keys[i] == null && (kinds.getOrDefault(names.get(title), 3) & kind) == 0) keys[i] = free(names.get(title), taken);
            if (keys[i] == null) keys[i] = free(link, taken);
            if (keys[i] == null) keys[i] = link + "#" + i;
            taken.add(keys[i]);
            names.put(link, keys[i]);
            if (!source.isEmpty()) names.put(source, keys[i]);
            if (!title.isEmpty()) names.put(title, keys[i]);
            kinds.merge(keys[i], kind, (one, other) -> one | other);
        }
        return new ArrayList<>(List.of(keys));
    }

    private static String free(String key, Set<String> taken) { return key == null || taken.contains(key) ? null : key; }

    private static String title(JSONObject row) {
        String title = row.optString("headline", row.optString("text").split("\n", 2)[0]).trim();
        return title.isEmpty() ? "" : "=" + title + "\n" + row.optString("pub", row.optString("author"));
    }
}
