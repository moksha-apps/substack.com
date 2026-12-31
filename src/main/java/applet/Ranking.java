package applet;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * One of Substack's rankings of a topic, as Substack lists it for everyone. Explore and the ranking's own page read it
 * here, so it is asked for once. It keeps what they draw and nothing else of the answer, which is large.
 */
final class Ranking {
    record Entry(Publication pub, String name, String logo, String about, String author) { }

    /** After this long the page of a ranking asks again. */
    private static final long KEEPS = 10 * 60 * 1000;

    /** The number of the topic and the kind of ranking, as in "96/paid". */
    final String name;
    /** Null until Substack has answered with a list. */
    List<Entry> entries;
    private boolean more, asked;
    private long heard;
    /** Whether the last request brought no list, and when that was. */
    boolean failed;
    private long failedAt;
    private JSONArray rows;
    private final Map<String, Runnable> waiting = new LinkedHashMap<>();
    /** The visit whose page asked last. A list that failed isn't asked for again by the same visit. */
    private long visit = -1;

    Ranking(String name) { this.name = name; }

    /** Substack's pages and their addresses say rising. Its own lists have another word for the same ranking. */
    static String kind(String route) { return route.endsWith("/rising") ? "trending" : "paid"; }

    /** Asks Substack, or waits for the answer that is on its way. Of several calls for one place the last one counts. */
    void ask(String place, Runnable then) {
        waiting.put(place, then);
        if (asked) return;
        asked = true;
        Wire.read("https://substack.com/api/v1/category/leaderboard/" + name + "?page=0", reply -> {
            asked = false;
            List<Entry> found = read(reply.data());
            failed = found == null;
            failedAt = android.os.SystemClock.elapsedRealtime();
            if (found != null) {
                entries = found;
                more = reply.data().optBoolean("more");
                heard = android.os.SystemClock.elapsedRealtime();
                rows = null;
            }
            List<Runnable> all = new ArrayList<>(waiting.values());
            waiting.clear();
            for (Runnable one : all) one.run();
        });
    }

    boolean asked() { return asked; }

    /** After a minute a list that failed may be asked for again. */
    void forgive() { if (failed && android.os.SystemClock.elapsedRealtime() - failedAt >= 60_000) failed = false; }

    /** The person asked for a newer list. */
    void renew() { heard = 0; }

    /** Whether the ranking's page can show this list. If it can't, the list is asked for, once in a visit. */
    boolean stands(long visit, Runnable then) {
        if (entries != null && heard > 0 && android.os.SystemClock.elapsedRealtime() - heard < KEEPS) return true;
        if (asked || this.visit != visit) ask("page", then);
        this.visit = visit;
        return false;
    }

    /** Puts this list into a page that has none of its own, in the form the page would have given it. */
    void fill(JSONObject page) {
        try {
            if (rows == null) {
                rows = new JSONArray();
                for (Entry one : entries) rows.put(new JSONObject().put("kind", "directory").put("category", "publication")
                    .put("rank", rows.length() + 1).put("title", one.name).put("avatar", Place.picture(one.logo, 160))
                    .put("text", one.about).put("author", one.author).put("target", one.pub.home));
            }
            JSONArray own = new JSONArray();
            for (int i = 0; i < rows.length(); i++) own.put(rows.opt(i));
            page.put("rows", own).put("ranking", name).put("more", false).put("overflow", more && own.length() > 0)
                .put("empty", own.length() == 0 ? "Nothing is ranked here now" : "");
        } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
    }

    /** Null when this isn't a ranking, or holds publications of which none can be read. */
    private static List<Entry> read(JSONObject data) {
        JSONArray items = data == null ? null : data.optJSONArray("items");
        if (items == null) return null;
        List<Entry> found = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i), about = item == null ? null : item.optJSONObject("publication");
            if (about == null) continue;
            Publication pub = Publication.root(Place.text(about, "base_url"));
            if (pub == null) pub = Place.home(about);
            String name = brief(Place.text(about, "name"), 120), by = Place.text(item.optJSONObject("user"), "name");
            if (pub == null || name.isEmpty() || !seen.add(pub.home)) continue;
            found.add(new Entry(pub, name, Place.text(about, "logo_url"), brief(Place.text(about, "hero_text"), 200),
                brief(by.isEmpty() ? Place.text(about, "author_name") : by, 120)));
        }
        return found.isEmpty() && items.length() > 0 ? null : found;
    }

    private static String brief(String words, int most) { return words.length() > most ? words.substring(0, most) : words; }
}
