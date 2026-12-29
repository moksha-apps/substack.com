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
        open(pub, name, row.optString("logo", row.optString("src")), theirs ? true : null, theirs ? row.optString("plan") : "");
    }

    void open(Publication pub, String name, String logo) { open(pub, name, logo, null, ""); }

    private void open(Publication pub, String name, String logo, Boolean subscribed, String plan) {
        JSONObject about = reader.page == null ? null : reader.page.optJSONObject("about");
        if (about != null && subscribed == null && about.has("subscribed")) {
            Publication here = Publication.from(about.optString("home") + (about.optString("home").endsWith("/") ? "" : "/"));
            if (here != null && here.host.equals(pub.host)) subscribed = about.optBoolean("subscribed");
        }
        Place place = new Place(reader, pub, name, logo, subscribed, plan);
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

    void clear() { open.clear(); }
}
