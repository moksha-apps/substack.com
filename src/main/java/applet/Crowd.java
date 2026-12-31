package applet;

import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** The people who liked or restacked a post or note. Substack shows these lists to everyone. */
final class Crowd {
    private static final int RESTACKS = 0, LIKES = 1;

    private static final class Part {
        final List<JSONObject> rows = new ArrayList<>();
        final Set<Long> writers = new HashSet<>();
        boolean asked, ready, failed, missed;
        /** One of the two answers behind the restacks never came, so the people of that one are missing. */
        boolean half;
    }

    private final Reader reader;
    private final MainActivity app;
    private final Part[] parts = {new Part(), new Part()};
    private Panel panel;
    private Kit.Tabs tabs;
    private int[] counts;
    private FrameLayout body;
    private ListView list;
    private BaseAdapter adapter;
    private String key;
    private int tab;

    Crowd(Reader reader) {
        this.reader = reader;
        app = reader.app;
    }

    void open(JSONObject row, boolean restacks) {
        key = Reaction.key(row.optString("target"));
        if (key == null) { app.verifiedVisit(null, "Choose the like or restack count to see who"); return; }
        Kit kit = reader.kit;
        tab = restacks ? RESTACKS : LIKES;
        // A note has both lists on one page. A post has a page for each, named after its count.
        boolean both = key.startsWith("c-");
        LinearLayout whole = kit.column();
        String[] names = {name(row, "restacks", "restack"), name(row, "likes", "like")};
        counts = new int[]{row.optInt("restacks"), row.optInt("likes")};
        tabs = !both ? null : kit.tabs(true, tab, at -> { tab = at; show(true); }, names);
        if (both) whole.addView(tabs, -1, -2);
        body = new FrameLayout(app);
        whole.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        adapter = new BaseAdapter() {
            public int getCount() { return parts[tab].rows.size(); }
            public JSONObject getItem(int i) { return parts[tab].rows.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View old, ViewGroup parent) { return line(getItem(i)); }
        };
        panel = reader.readerDialog().kind(Panel.Kind.PAGE).setTitle(both ? "Reactions" : names[tab]).setView(whole).create();
        panel.show();
        show(false);
    }

    private String name(JSONObject row, String count, String name) {
        String total = reader.hideCounts() ? "" : Cards.amount(row.optInt(count));
        return total.isEmpty() ? name.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + name.substring(1) + "s" : total + " " + name + (total.equals("1") ? "" : "s");
    }

    /** The count came with the page and can be older than the list. Where a full answer disagrees with it, the title goes without a number. */
    private void agree(int at) {
        int people = parts[at].rows.size();
        if (parts[at].failed || counts[at] <= 0 || people > 0 && people <= counts[at]) return;
        counts[at] = 0;
        String name = at == LIKES ? "Likes" : "Restacks";
        if (tabs == null) panel.setTitle(name); else tabs.rename(at, name);
    }

    private void show(boolean moving) {
        Part part = parts[tab];
        if (!part.asked) ask(tab);
        Kit kit = reader.kit;
        body.removeAllViews();
        list = null;
        if (!part.ready) body.addView(kit.skeleton(8, true, false));
        else if (part.failed) body.addView(kit.empty(true, "This list didn't load", "Substack didn't answer.",
            kit.button("Try again", "refresh", Kit.Look.OUTLINED, false, () -> { parts[tab] = new Part(); show(false); })));
        else if (part.rows.isEmpty()) body.addView(tab == LIKES ? kit.empty(false, "No likes yet", "People who like this show here.")
            : kit.empty(false, "No restacks yet", "People who restack this show here."));
        else {
            list = new ListView(app);
            list.setDivider(new android.graphics.drawable.ColorDrawable(kit.p.line));
            list.setDividerHeight(1);
            list.setItemsCanFocus(true);
            list.setSelector(android.R.color.transparent);
            list.setAdapter(adapter);
            LinearLayout both = kit.column();
            if (part.half) both.addView(kit.banner("refresh", "Substack gave only part of this list.", "Try again", () -> { parts[tab] = new Part(); show(false); }));
            both.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
            body.addView(both, -1, -1);
        }
        if (moving || part.ready) Motion.fadeIn(body);
    }

    private void ask(int at) {
        Part part = parts[at];
        part.asked = true;
        String base = "https://substack.com/api/v1/" + (key.startsWith("p-") ? "post/" : "comment/") + key.substring(2);
        if (at == LIKES) { people(part, base + "/reactors", ""); return; }
        // Restacks with words on top come first, then everyone else.
        Wire.read("https://substack.com/api/v1/note/" + key + "/restacks", reply -> {
            JSONArray items = reply.data() == null ? null : reply.data().optJSONArray("items");
            part.half = part.missed = items == null;
            for (int i = 0; items != null && i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i), note = item == null ? null : item.optJSONObject("comment");
                if (note == null || Place.text(note, "handle").isEmpty()) part.missed = true;
                else { part.writers.add(note.optLong("user_id")); part.rows.add(note(note)); }
            }
            people(part, base + "/restackers", "Restacked without a note");
        });
    }

    private void people(Part part, String url, String about) {
        Wire.read(url, reply -> {
            JSONArray items = reply.data() == null ? null : reply.data().optJSONArray("items");
            part.half |= items == null;
            part.missed |= items == null;
            for (int i = 0; items != null && i < items.length(); i++) {
                JSONObject person = items.optJSONObject(i);
                if (person == null || person.optLong("id") <= 0 || Place.text(person, "name").isEmpty()) { part.missed = true; continue; }
                if (!part.writers.add(person.optLong("id"))) continue;
                JSONObject row = new JSONObject();
                Place.put(row, "id", person.optLong("id"));
                Place.put(row, "title", Place.text(person, "name"));
                Place.put(row, "avatar", Place.picture(Place.text(person, "photo_url"), 128));
                String writes = Place.text(person, "writes");
                Place.put(row, "text", !about.isEmpty() ? about : writes.isEmpty() ? "" : "Writes " + writes);
                part.rows.add(row);
            }
            // Nobody is only certain when every part of the list came and none of it was left out.
            part.failed = part.rows.isEmpty() && part.missed;
            part.ready = true;
            for (int at : new int[]{RESTACKS, LIKES}) if (parts[at] == part) agree(at);
            if (panel != null && panel.isShowing() && parts[tab] == part) show(false);
        });
    }

    /** One public note or comment in the shape the note cards use. */
    static JSONObject note(JSONObject from) {
        JSONObject row = new JSONObject();
        String handle = Place.text(from, "handle");
        Place.put(row, "kind", "reply");
        Place.put(row, "id", "comment-" + from.optLong("id"));
        Place.put(row, "author", Place.text(from, "name"));
        Place.put(row, "avatar", Place.picture(Place.text(from, "photo_url"), 128));
        Place.put(row, "text", Place.text(from, "body").replaceAll("\\n{3,}", "\n\n"));
        Place.put(row, "likes", from.optInt("reaction_count"));
        Place.put(row, "restacks", from.optInt("restacks"));
        Place.put(row, "comments", from.optInt("children_count"));
        try { Place.put(row, "stamp", java.time.Instant.parse(Place.text(from, "date")).toEpochMilli()); }
        catch (java.time.format.DateTimeParseException undated) { /* Shown without a date. */ }
        if (handle.matches("[\\w.-]{1,80}")) {
            Place.put(row, "profile", "/@" + handle);
            Place.put(row, "target", "/@" + handle + "/note/c-" + from.optLong("id"));
        }
        return row;
    }

    private View line(JSONObject row) {
        Kit kit = reader.kit;
        if (!"reply".equals(row.optString("kind"))) {
            String name = row.optString("title");
            return kit.line(reader.cards.face(row.optString("avatar"), name, 44, true), name, row.optString("text"), kit.chevron(), kit.p.ink, () -> visit(row));
        }
        LinearLayout box = kit.column();
        box.setPadding(kit.dp(16), kit.dp(14), kit.dp(16), 0);
        LinearLayout top = kit.row();
        top.setGravity(android.view.Gravity.CENTER_VERTICAL);
        top.addView(reader.cards.face(row.optString("avatar"), row.optString("author"), 40, true));
        LinearLayout names = kit.column();
        names.setPadding(kit.dp(12), 0, 0, 0);
        names.addView(kit.roomy(kit.text(row.optString("author"), 15, 700, kit.p.heading), 1));
        if (row.optLong("stamp") > 0) names.addView(kit.text(Story.date(row.optLong("stamp")), 13, 400, kit.p.muted));
        top.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        box.addView(top);
        View words = kit.text(row.optString("text"), 15.5f, 400, kit.p.ink);
        words.setPadding(0, kit.dp(8), 0, kit.dp(8));
        box.addView(words);
        box.addView(reader.cards.totals(row));
        kit.tap(box, () -> { panel.dismiss(); reader.cards.open(row, null); });
        return box;
    }

    private void visit(JSONObject row) {
        Panel shown = panel;
        Wire.person(row.optLong("id"), path -> {
            if (!shown.isShowing()) return;
            if (path.isEmpty()) { reader.notice("This profile didn't open"); return; }
            shown.dismiss();
            app.navigate(path);
        });
    }
}
