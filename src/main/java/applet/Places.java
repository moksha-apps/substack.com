package applet;

import java.util.ArrayDeque;
import org.json.JSONObject;

/** Which publications are open, so Back from a post returns to the one it came from. */
final class Places {
    private final Reader reader;
    private final ArrayDeque<Place> open = new ArrayDeque<>();

    Places(Reader reader) { this.reader = reader; }

    /** Opens the publication a row names. A row of the reader's own list says what they get from it. */
    void open(Publication pub, String name, JSONObject row) {
        boolean theirs = reader.subscriptions();
        open(pub, name, row.optString("logo", row.optString("src")), theirs ? true : null, theirs ? row.optString("plan") : "", 0);
    }

    void open(Publication pub, String name, String logo) { open(pub, name, logo, null, "", 0); }

    /** The publication's own options, over its page. */
    void options(Publication pub, String name, String logo) {
        open(pub, name, logo);
        open.getLast().options();
    }

    void archive(Publication pub, String name, String logo) { open(pub, name, logo, null, "", Place.ARCHIVE); }

    private void open(Publication pub, String name, String logo, Boolean subscribed, String plan, int tab) {
        JSONObject about = reader.page == null ? null : reader.page.optJSONObject("about");
        if (about != null && subscribed == null && about.has("subscribed")) {
            Publication here = Publication.from(about.optString("home") + (about.optString("home").endsWith("/") ? "" : "/"));
            if (here != null && here.host.equals(pub.host)) subscribed = about.optBoolean("subscribed");
        }
        if (subscribed == null) subscribed = yours(pub);
        Place place = new Place(reader, pub, name, logo, subscribed, plan, tab);
        if (open.size() == 8) open.removeFirst();
        open.addLast(place);
        place.show();
    }

    /** Another page is opening. Whatever covers the reader gives way. */
    void leave(String target) {
        boolean left = false;
        for (Place place : open) left |= place.leave(target);
        open.removeIf(place -> !place.away());
    }

    /** Back leaves this page. Shows the publications it was opened from. */
    void comeBack(String path) {
        for (Place place : open) if (place.leftFor(path)) place.comeBack();
    }

    /** The reader's own subscriptions, as their list last showed them while the account was proved. */
    private org.json.JSONArray subscriptions = new org.json.JSONArray();

    /** Where those subscriptions live, so a row finds its own without going through them all. */
    private final java.util.Set<String> hosts = new java.util.HashSet<>();

    /** How many there are, once Substack's list was read to its end, and whose they are. */
    private int count = -1;
    private String counted = "";

    void count(int all) {
        count = all;
        counted = String.valueOf(reader.app.owner());
    }

    /** Below 0 while nobody can say. On Substack's own page the person may have changed what they subscribe to. */
    int count() { return reader.proven() && counted.equals(reader.app.owner()) ? count : -1; }

    void subscribed(org.json.JSONArray rows) {
        if (rows == subscriptions) return;
        subscriptions = rows;
        hosts.clear();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            Publication one = row == null ? null : Publication.from(row.optString("target"));
            if (one != null) hosts.add(one.host);
        }
    }

    /** True when the reader's own list holds it. Null when that isn't known, since the list may not have been read. */
    Boolean yours(Publication pub) {
        return reader.proven() && pub != null && hosts.contains(pub.host) ? true : null;
    }

    /** Up to three of them whose name holds these words. */
    java.util.List<JSONObject> matching(String words) {
        java.util.List<JSONObject> found = new java.util.ArrayList<>();
        String looked = words.toLowerCase(java.util.Locale.ROOT);
        for (int i = 0; i < subscriptions.length() && found.size() < 3; i++) {
            JSONObject row = subscriptions.optJSONObject(i);
            if (row != null && row.optString("title").toLowerCase(java.util.Locale.ROOT).contains(looked)) found.add(row);
        }
        return found;
    }

    /** Closes the publications. What the search knows about the reader's own ones stays with the account. */
    void close() { open.clear(); }

    void clear() {
        close();
        subscriptions = new org.json.JSONArray();
        hosts.clear();
    }
}
