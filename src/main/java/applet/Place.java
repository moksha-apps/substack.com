package applet;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import org.json.JSONArray;
import org.json.JSONObject;

/** A publication: its posts, notes, archive, recordings and story, from what it shows to everyone. */
final class Place {
    private static final String[] TABS = {"Posts", "Notes", "Archive", "Listen", "About"};
    static final int POSTS = 0, NOTES = 1, ARCHIVE = 2, LISTEN = 3, ABOUT = 4, FOUND = 5;
    private static final String[] ORDERS = {"Newest", "Top", "Most discussed"}, SORTS = {"new", "top", "community"};
    private static final int PAGE = 20;

    /** One list of rows and how far it has been read. */
    private static final class Part {
        final List<JSONObject> rows = new ArrayList<>();
        final Set<String> seen = new HashSet<>();
        String cursor = "", words = "";
        boolean busy, ended, failed;
    }

    private final Reader reader;
    private final Kit kit;
    final Publication pub;
    private final Part[] shelves = {new Part(), new Part(), new Part(), new Part(), new Part(), new Part()};
    private final List<Object> shown = new ArrayList<>();
    private final Adapter adapter = new Adapter();
    private JSONObject about, home;
    private String name, logo;
    private Boolean subscribed;
    /** "free", "paid" or "founding" when Substack said which, otherwise empty. */
    private final String plan;
    private boolean gone, failed, searching;
    private int tab, order, year;
    private Panel panel;
    private ListView list;
    private LinearLayout top;
    private boolean back;
    private EditText field;
    /** The page this one was left for. Back from there comes back here. */
    private String away;

    Place(Reader reader, Publication pub, String name, String logo, Boolean subscribed, String plan, int tab) {
        this.reader = reader;
        this.pub = pub;
        this.subscribed = subscribed;
        this.plan = plan;
        this.tab = tab;
        kit = reader.kit;
        this.name = name == null || name.isBlank() ? pub.host : name;
        this.logo = logo == null ? "" : logo;
    }

    // Opening, leaving and coming back

    void show() {
        list = new ListView(reader.app);
        list.setDivider(null);
        list.setSelector(new android.graphics.drawable.ColorDrawable(0));
        list.setClipToPadding(false);
        list.setPadding(0, 0, 0, kit.dp(24));
        // Header and tabs stay the same views, so the line under a tab can slide.
        top = kit.column();
        top.addView(new android.widget.FrameLayout(reader.app), -1, -2);
        top.addView(kit.tabs(false, tab, this::choose, TABS), -1, -2);
        list.addHeaderView(top, null, false);
        list.setAdapter(adapter);
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView view, int state) { }
            @Override public void onScroll(AbsListView view, int first, int visible, int total) {
                if (total > 0 && first + visible >= total - 4) more();
            }
        });
        panel = reader.readerDialog().kind(Panel.Kind.PAGE).setTitle(name).header(searching ? searchBar() : bar())
            .setView(list).setBack(this::leaveSearch).fades(back).create();
        draw();
        panel.show();
        if (home == null && !gone) load();
    }

    /** Called as another page opens. Returns whether this page was on screen. */
    boolean leave(String target) {
        if (panel == null || !panel.isShowing()) return false;
        away = target;
        position = list.getFirstVisiblePosition();
        View first = list.getChildAt(0);
        offset = first == null ? 0 : first.getTop();
        panel.dismiss();
        return true;
    }

    private int position, offset;

    boolean away() { return away != null; }

    boolean leftFor(String path) { return path.equals(away); }

    void comeBack() {
        away = null;
        back = true;
        show();
        back = false;
        list.setSelectionFromTop(position, offset);
    }

    private boolean live() { return panel != null && panel.isShowing(); }

    // Reading

    private void load() {
        failed = false;
        draw();
        Wire.read(pub.home + "api/v1/homepage_data", reply -> {
            if (reply.data() == null) {
                failed = !reply.gone();
                gone = reply.gone();
                if (gone) head(bar());
                draw();
                return;
            }
            home = reply.data();
            Part posts = shelves[POSTS];
            add(posts, home.optJSONArray("pinnedPosts"), "Pinned");
            add(posts, home.optJSONArray("newPosts"), "Latest");
            draw();
            describe();
        });
    }

    private void describe() {
        JSONObject first = posts("newPosts").optJSONObject(0);
        if (first == null) first = posts("pinnedPosts").optJSONObject(0);
        if (first == null || first.optLong("publication_id") <= 0) return;
        Wire.read("https://substack.com/api/v1/publication/public/" + first.optLong("publication_id"), reply -> {
            if (reply.data() == null || reply.data().optJSONObject("pub") == null) return;
            about = reply.data().optJSONObject("pub");
            for (Part shelf : shelves) for (JSONObject row : shelf.rows) confirm(row, about);
            draw();
        });
    }

    private JSONArray posts(String key) {
        JSONArray found = home == null ? null : home.optJSONArray(key);
        return found == null ? new JSONArray() : found;
    }

    /** Reads the next part of the list on screen. */
    private void more() {
        int at = at();
        Part shelf = shelves[at];
        if (home == null || at == ABOUT || shelf.busy || shelf.ended || shelf.failed) return;
        if (at == NOTES && about == null) return;
        String url = address(at, shelf);
        if (url == null) { shelf.ended = true; list.post(this::draw); return; }
        shelf.busy = true;
        Wire.read(url, reply -> {
            // A new order, year or search replaces its list, so a late answer has nowhere to go.
            if (shelves[at] != shelf) return;
            shelf.busy = false;
            if (reply.data() == null) shelf.failed = true;
            else {
                String next = reply.data().isNull("nextCursor") ? "" : reply.data().optString("nextCursor");
                JSONArray found = reply.data().optJSONArray(at == NOTES ? "items" : "posts");
                int before = shelf.rows.size();
                boolean past = at == NOTES ? notes(shelf, found) : add(shelf, found, null);
                shelf.ended = past || next.isEmpty() || next.equals(shelf.cursor) || found == null || found.length() == 0;
                shelf.cursor = next;
                // Few posts have a recording. Look a little further before showing none.
                if (at == LISTEN && !shelf.ended && shelf.rows.size() < before + 4 && ++looks % 6 != 0) { more(); if (shelf.busy) return; }
            }
            if (at == at()) draw();
        });
    }

    private int looks;

    private String address(int at, Part shelf) {
        if (at == NOTES) {
            long writer = about.optLong("author_id");
            return writer <= 0 ? null : "https://substack.com/api/v1/reader/feed/profile/" + writer + "?types%5B%5D=note" + cursor(shelf);
        }
        String sort = at == ARCHIVE ? SORTS[order] : "new";
        String url = pub.home + "api/v1/archive?sort=" + sort + "&limit=" + PAGE;
        if (at == FOUND) url += "&search=" + encode(shelf.words);
        if (shelf.cursor.isEmpty() && at == POSTS && !shelf.rows.isEmpty())
            shelf.cursor = before(shelf.rows.get(shelf.rows.size() - 1).optString("date"));
        if (shelf.cursor.isEmpty() && at == ARCHIVE && order == 0 && year > 0) shelf.cursor = before((year + 1) + "-01-01T00:00:00.000Z");
        return url + cursor(shelf);
    }

    private static String cursor(Part shelf) { return shelf.cursor.isEmpty() ? "" : "&cursor=" + encode(shelf.cursor); }

    /** The site marks its place in the newest-first list by date. */
    private static String before(String date) {
        return Base64.getEncoder().encodeToString(("{\"post_date\":\"" + date + "\"}").getBytes(StandardCharsets.UTF_8));
    }

    private static String encode(String words) {
        try { return URLEncoder.encode(words, "UTF-8"); }
        catch (java.io.UnsupportedEncodingException impossible) { throw new AssertionError(impossible); }
    }

    /** Returns whether the posts have gone past the chosen year. */
    private boolean add(Part shelf, JSONArray posts, String group) {
        for (int i = 0; posts != null && i < posts.length(); i++) {
            JSONObject post = posts.optJSONObject(i);
            if (post == null || post.optLong("id") <= 0) continue;
            LocalDate day = day(post.optString("post_date"));
            if (shelf == shelves[ARCHIVE] && order == 0 && year > 0 && day != null && day.getYear() != year) {
                if (day.getYear() < year) return true;
                continue;
            }
            JSONObject row = row(post, day);
            if (shelf == shelves[LISTEN] && row.optInt("seconds") == 0 && !row.optBoolean("aloud") && !"episode".equals(row.optString("kind"))) continue;
            if (!shelf.seen.add(row.optString("target"))) continue;
            put(row, "group", group != null ? group : shelf != shelves[ARCHIVE] || order != 0 || day == null ? ""
                : day.format(DateTimeFormatter.ofPattern("MMMM yyyy")));
            shelf.rows.add(row);
        }
        return false;
    }

    private JSONObject row(JSONObject post, LocalDate day) {
        JSONObject row = new JSONObject();
        boolean episode = "podcast".equals(post.optString("type"));
        String audience = text(post, "audience"), sound = text(post, "podcast_upload_id");
        put(row, "kind", episode ? "episode" : "post");
        put(row, "target", "/home/post/p-" + post.optLong("id"));
        put(row, "headline", text(post, "title"));
        put(row, "deck", text(post, "subtitle"));
        put(row, "text", text(post, "title") + "\n" + text(post, "subtitle"));
        put(row, "pub", name);
        put(row, "author", name);
        put(row, "logo", logo());
        put(row, "src", picture(text(post, "cover_image"), 640));
        put(row, "article", post.optString("canonical_url"));
        put(row, "home", pub.home);
        put(row, "date", post.optString("post_date"));
        put(row, "when", when(day));
        if (!audience.isEmpty()) put(row, "paid", !audience.equals("everyone") && !audience.equals("only_free"));
        if (!episode && post.optInt("wordcount") > 0) put(row, "minutes", Math.max(1, Math.round(post.optInt("wordcount") / 230f)));
        if (post.optDouble("podcast_duration", 0) > 0) put(row, "seconds", (int) post.optDouble("podcast_duration"));
        put(row, "audience", audience);
        put(row, "place", Access.id(post, "publication_id"));
        if (episode && sound.matches("[0-9a-f-]{36}")) put(row, "recording", sound);
        JSONObject itself = itself(post);
        confirm(row, itself != null ? itself : about);
        JSONArray audio = post.optJSONArray("audio_items");
        for (int i = 0; audio != null && i < audio.length(); i++)
            if (!text(audio.optJSONObject(i), "audio_url").isEmpty()) put(row, "aloud", true);
        return row;
    }

    /** Offers a title and a recording once the post's own publication is known to be open. Until then neither is. */
    private void confirm(JSONObject row, JSONObject itself) {
        if (row.optBoolean("withheld") || itself == null) return;
        if (!Access.everyone(row.opt("audience"), row.optLong("place"), itself)) {
            // A publication that contradicts an earlier answer closes the post again.
            if (row.optLong("place") == Access.id(itself, "id")) for (String name : new String[]{"openTitle", "openPub", "sound"}) row.remove(name);
            if (row.optLong("place") == Access.id(itself, "id")) put(row, "withheld", true);
            if (reader.app.shelf != null) reader.app.shelf.seen(row, "");
            return;
        }
        if (!row.optString("headline").isEmpty()) {
            put(row, "openTitle", true);
            if (!name.isEmpty() && name.equals(text(itself, "name"))) put(row, "openPub", true);
        }
        if (row.has("recording")) put(row, "sound", row.optString("recording"));
        if (reader.app.shelf != null) reader.app.shelf.seen(row, "");
    }

    /** The post's own publication as its writers list it. One entry that isn't plainly open decides. */
    private static JSONObject itself(JSONObject post) {
        long id = Access.id(post, "publication_id");
        JSONArray writers = post.optJSONArray("publishedBylines");
        JSONObject found = null;
        for (int i = 0; id > 0 && writers != null && i < writers.length(); i++) {
            JSONObject writer = writers.optJSONObject(i);
            JSONArray places = writer == null ? null : writer.optJSONArray("publicationUsers");
            for (int j = 0; places != null && j < places.length(); j++) {
                JSONObject place = places.optJSONObject(j), one = place == null ? null : place.optJSONObject("publication");
                if (one == null || Access.id(one, "id") != id) continue;
                if (!Boolean.FALSE.equals(one.opt("invite_only"))) return one;
                found = one;
            }
        }
        return found;
    }

    private boolean notes(Part shelf, JSONArray items) {
        for (int i = 0; items != null && i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i), note = item == null ? null : item.optJSONObject("comment");
            if (note == null || note.optLong("id") <= 0 || !note.optString("ancestor_path").isEmpty()) continue;
            String handle = text(note, "handle");
            JSONObject row = new JSONObject();
            put(row, "kind", "note");
            put(row, "target", "/@" + handle + "/note/c-" + note.optLong("id"));
            if (!MainActivity.isDetail(row.optString("target")) || !shelf.seen.add(row.optString("target"))) continue;
            put(row, "author", text(note, "name"));
            put(row, "handle", "@" + handle);
            put(row, "avatar", picture(text(note, "photo_url"), 128));
            put(row, "pub", name);
            put(row, "when", when(day(note.optString("date"))));
            put(row, "text", text(note, "body"));
            put(row, "likes", note.optInt("reaction_count"));
            put(row, "comments", note.optInt("children_count"));
            put(row, "restacks", note.optInt("restacks"));
            put(row, "elsewhere", true);
            JSONArray extras = note.optJSONArray("attachments");
            for (int j = 0; extras != null && j < extras.length(); j++) {
                JSONObject extra = extras.optJSONObject(j);
                if (extra == null || !"image".equals(extra.optString("type")) || extra.optBoolean("explicit") || row.has("src")) continue;
                put(row, "src", picture(text(extra, "imageUrl"), 1280));
                if (extra.optInt("imageWidth") > 0) put(row, "ratio", extra.optDouble("imageHeight") / extra.optDouble("imageWidth"));
            }
            shelf.rows.add(row);
        }
        return false;
    }

    static void put(JSONObject row, String key, Object value) {
        try { row.put(key, value); }
        catch (org.json.JSONException impossible) { throw new AssertionError(impossible); }
    }

    static String text(JSONObject from, String key) { return from == null || from.isNull(key) ? "" : from.optString(key).trim(); }

    static LocalDate day(String date) {
        try { return java.time.Instant.parse(date).atZone(ZoneId.systemDefault()).toLocalDate(); }
        catch (java.time.format.DateTimeParseException unknown) { return null; }
    }

    static String when(LocalDate day) {
        if (day == null) return "";
        LocalDate today = LocalDate.now();
        return day.equals(today) ? "Today" : day.format(DateTimeFormatter.ofPattern(day.getYear() == today.getYear() ? "d MMM" : "d MMM yyyy"));
    }

    /** Pictures come only from Substack's image address, which also makes them small. */
    static String picture(String src, int width) {
        if (!src.startsWith("https://")) return "";
        if (src.startsWith("https://substackcdn.com/image/fetch/")) return src;
        return "https://substackcdn.com/image/fetch/w_" + width + ",c_limit,f_auto,q_auto:good,fl_progressive:steep/" + encode(src);
    }

    private String logo() {
        String own = picture(text(about, "logo_url"), 256);
        return own.isEmpty() ? logo : own;
    }

    // Drawing

    private int at() { return searching ? FOUND : tab; }

    private void draw() {
        if (about != null && !text(about, "name").isEmpty()) name = text(about, "name");
        shown.clear();
        android.widget.FrameLayout head = (android.widget.FrameLayout) top.getChildAt(0);
        head.removeAllViews();
        if (!searching && !gone) head.addView(head());
        top.getChildAt(1).setVisibility(searching || gone ? View.GONE : View.VISIBLE);
        if (gone) shown.add((Supplier<View>) () -> kit.empty(true, "This publication isn't here",
            "The writer closed it or moved it. Your saved posts stay on this phone.",
            reader.app.shelf == null ? null : kit.button("Open Saved", Kit.Look.OUTLINED, () -> {
                panel.dismiss();
                reader.app.shelf.browse();
            })));
        else {
            if (failed) shown.add((Supplier<View>) () -> trouble(this::load));
            else if (home == null) shown.add((Supplier<View>) () -> kit.skeleton(5, false, true));
            else if (at() == ABOUT) shown.add((Supplier<View>) this::story);
            else rows();
        }
        adapter.notifyDataSetChanged();
    }

    private void rows() {
        int at = at();
        Part shelf = shelves[at];
        if (at == ARCHIVE) shown.add((Supplier<View>) this::filters);
        if (at == FOUND && shelf.words.isEmpty()) {
            shown.add((Supplier<View>) () -> kit.empty(false, "Search " + name, "Only this publication is searched. It isn't sent with your account."));
            return;
        }
        String group = "";
        for (JSONObject row : shelf.rows) {
            String next = row.optString("group");
            if (!next.isEmpty() && !next.equals(group)) shown.add((Supplier<View>) () -> kit.eyebrow(next));
            group = next;
            shown.add(row);
        }
        if (shelf.failed) shown.add((Supplier<View>) () -> trouble(() -> { shelf.failed = false; more(); draw(); }));
        else if (at == NOTES && about == null || !shelf.ended) {
            shown.add((Supplier<View>) () -> kit.skeleton(shelf.rows.isEmpty() ? 4 : 1, at == NOTES, at != NOTES));
            if (!shelf.busy) more();
        } else if (shelf.rows.isEmpty()) shown.add((Supplier<View>) () -> nothing(at, shelf));
    }

    private View trouble(Runnable again) {
        boolean offline = reader.app.offline();
        return kit.empty(true, offline ? "You're offline" : "This didn't load",
            offline ? "Your saved posts still open." : "The publication didn't answer.", kit.button("Try again", Kit.Look.FILLED, again));
    }

    private View nothing(int at, Part shelf) {
        return switch (at) {
            case FOUND -> kit.empty(false, "Nothing about “" + shelf.words + "”", "Only this publication was searched.",
                kit.button("Search all of Substack", Kit.Look.OUTLINED, () -> go("/search/" + android.net.Uri.encode(shelf.words))));
            case NOTES -> kit.empty(false, "No notes yet", "Short notes from the writer show here.");
            case LISTEN -> kit.empty(false, "Nothing to listen to", "Episodes and posts read aloud show here.");
            case ARCHIVE -> kit.empty(false, year > 0 ? "No posts from " + year : "No posts yet", "Try another year.");
            default -> kit.empty(false, "No posts yet", "New posts show here.");
        };
    }

    private View bar() {
        if (gone) return kit.header("", () -> panel.cancel());
        LinearLayout bar = kit.header("", () -> panel.cancel(),
            kit.icon("search", "Search " + name, kit.p.ink, this::search),
            kit.icon("share", "Share " + name, kit.p.ink, this::share),
            kit.icon("dots", "Options for " + name, kit.p.ink, this::options));
        return bar;
    }

    private View head() {
        LinearLayout box = kit.column();
        box.setPadding(kit.dp(16), kit.dp(8), kit.dp(16), kit.dp(10));
        LinearLayout top = kit.row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        View mark = reader.cards.face(logo(), name, 66, false);
        top.addView(mark);
        LinearLayout names = kit.column();
        names.setPadding(kit.dp(13), 0, 0, 0);
        TextView title = kit.text(name, 22, 700, kit.p.heading);
        title.setLetterSpacing(-.02f);
        androidx.core.view.ViewCompat.setAccessibilityHeading(title, true);
        names.addView(Kit.clamp(title, 3));
        String writer = text(about, "author_name");
        if (!writer.isEmpty() && !writer.equals(name)) names.addView(Kit.clamp(kit.text("By " + writer, 14, 400, kit.p.muted), 1));
        top.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        box.addView(top);
        String words = text(about, "hero_text");
        if (!words.isEmpty()) {
            TextView hero = kit.text(words, 15, 400, kit.p.ink);
            hero.setLineSpacing(0, 1.25f);
            hero.setPadding(0, kit.dp(12), 0, 0);
            box.addView(Kit.clamp(hero, 5));
        }
        String members = text(about, "subscriber_count_string_for_chat").replaceFirst("(?i) members?$", " subscribers");
        if (!members.isEmpty()) {
            TextView count = kit.text(members, 13, 400, kit.p.muted);
            count.setPadding(0, kit.dp(8), 0, 0);
            box.addView(count);
        }
        LinearLayout keys = kit.row();
        keys.setPadding(0, kit.dp(14), 0, 0);
        boolean on = Boolean.TRUE.equals(subscribed), plans = "enabled".equals(text(about, "payments_state"));
        boolean pays = on && (plan.equals("paid") || plan.equals("founding"));
        String standing = !pays ? "Subscribed" : plan.equals("paid") ? "Paid subscriber" : "Founding member";
        keys.addView(on ? kit.button(standing, "check", Kit.Look.OUTLINED, false, this::manage)
            : kit.button("Subscribe", Kit.Look.FILLED, this::subscribe), new LinearLayout.LayoutParams(0, -2, 1));
        if (pays || on && plans) {
            boolean stacked = reader.app.getResources().getConfiguration().fontScale > 1.3f;
            LinearLayout.LayoutParams at = stacked ? new LinearLayout.LayoutParams(-1, -2) : new LinearLayout.LayoutParams(0, -2, 1);
            if (stacked) {
                keys.setOrientation(LinearLayout.VERTICAL);
                keys.getChildAt(0).setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
                at.topMargin = kit.dp(8);
            } else at.setMarginStart(kit.dp(10));
            // Someone whose plan is unknown may already pay, so they are only shown the plans.
            keys.addView(pays ? kit.button("Open chat", Kit.Look.FILLED, () -> site("chat"))
                : kit.button(plan.equals("free") ? "Go paid" : "See plans", Kit.Look.FILLED, this::plans), at);
        }
        box.addView(keys);
        return box;
    }

    private void choose(int next) {
        if (next == tab) return;
        tab = next;
        // The strip slides to the new tab first, so the list is replaced a frame later.
        list.post(() -> { if (live()) { draw(); Motion.fadeIn(list); } });
    }

    private View filters() {
        View sort = kit.chip(ORDERS[order], order != 0, true, this::sort);
        return order != 0 ? kit.chips(sort) : kit.chips(sort, kit.chip(year == 0 ? "Any year" : String.valueOf(year), year != 0, true, this::sort));
    }

    /** Order and year. The site can start only its newest-first list at a date. */
    private void sort() {
        int[] pick = {order, year};
        LocalDate first = day(text(about, "first_post_date"));
        int now = LocalDate.now().getYear(), start = first == null ? now : Math.max(now - 30, first.getYear());
        LinearLayout box = kit.column();
        Runnable[] draw = new Runnable[1];
        draw[0] = () -> {
            box.removeAllViews();
            box.addView(kit.eyebrow("Order"));
            for (int i = 0; i < ORDERS.length; i++) {
                int index = i;
                box.addView(kit.choice(ORDERS[i], null, pick[0] == i, false, () -> { pick[0] = index; draw[0].run(); }));
            }
            if (pick[0] != 0 || start == now) return;
            box.addView(kit.eyebrow("Year"));
            List<View> years = new ArrayList<>();
            years.add(kit.chip("Any", pick[1] == 0, false, () -> { pick[1] = 0; draw[0].run(); }));
            for (int y = now; y >= start; y--) {
                int chosen = y;
                years.add(kit.chip(String.valueOf(y), pick[1] == y, false, () -> { pick[1] = chosen; draw[0].run(); }));
            }
            box.addView(kit.chips(years.toArray(new View[0])));
        };
        draw[0].run();
        reader.readerDialog().kind(Panel.Kind.SHEET).setTitle("Archive").setView(kit.scroll(box))
            .setPositiveButton("Show posts", (d, i) -> {
                order = pick[0];
                year = order == 0 ? pick[1] : 0;
                shelves[ARCHIVE] = new Part();
                draw();
            }).show();
    }

    private View story() {
        LinearLayout box = kit.column();
        if (about == null) { box.addView(kit.skeleton(3, true, false)); return box; }
        LocalDate first = day(text(about, "first_post_date"));
        if (first != null) {
            TextView began = kit.text("First post " + first.format(DateTimeFormatter.ofPattern("MMMM yyyy")), 14, 400, kit.p.muted);
            began.setPadding(kit.dp(16), kit.dp(16), kit.dp(16), kit.dp(10));
            box.addView(began);
        }
        box.addView(kit.line("news", "Read the full About page", "On " + pub.host, kit.chevron(), () -> { panel.dismiss(); reader.app.link(pub.home + "about"); }));
        benefits(box, "Free subscribers get", about.optJSONArray("free_subscription_benefits"));
        if ("enabled".equals(text(about, "payments_state"))) benefits(box, "Paid subscribers get", about.optJSONArray("paid_subscription_benefits"));
        JSONArray writers = about.optJSONArray("contributors");
        if (writers != null && writers.length() > 0) box.addView(kit.eyebrow("Written by"));
        for (int i = 0; writers != null && i < writers.length(); i++) {
            JSONObject writer = writers.optJSONObject(i);
            String path = "/@" + text(writer, "handle"), person = text(writer, "name");
            if (person.isEmpty()) continue;
            boolean known = MainActivity.isProfile(path);
            box.addView(kit.line(reader.cards.face(picture(text(writer, "photo_url"), 128), person, 44, true), person,
                writer.optBoolean("owner") ? "Writer" : "Contributor", known ? kit.chevron() : null, kit.p.ink, known ? () -> go(path) : null));
            box.addView(kit.hairline());
        }
        JSONArray others = home == null ? null : home.optJSONArray("recommendations");
        boolean titled = false;
        for (int i = 0; others != null && i < others.length(); i++) {
            JSONObject entry = others.optJSONObject(i), other = entry == null ? null : entry.optJSONObject("recommendedPublication");
            Publication place = home(other);
            if (place == null) continue;
            if (!titled) box.addView(kit.eyebrow("Recommends"));
            titled = true;
            String title = text(other, "name"), mark = picture(text(other, "logo_url"), 128);
            box.addView(kit.line(reader.cards.face(mark, title, 44, false), title, text(other, "hero_text"), kit.chevron(), kit.p.ink,
                () -> reader.places.open(place, title, mark)));
            box.addView(kit.hairline());
        }
        return box;
    }

    private void benefits(LinearLayout box, String title, JSONArray list) {
        if (list == null || list.length() == 0) return;
        box.addView(kit.eyebrow(title));
        for (int i = 0; i < list.length(); i++) {
            TextView words = kit.text("•  " + list.optString(i), 15, 400, kit.p.ink);
            words.setLineSpacing(0, 1.3f);
            words.setPadding(kit.dp(16), kit.dp(3), kit.dp(16), kit.dp(6));
            box.addView(words);
        }
    }

    static Publication home(JSONObject pub) {
        String own = text(pub, "custom_domain"), sub = text(pub, "subdomain");
        return own.isEmpty() && sub.isEmpty() ? null : Publication.from("https://" + (own.isEmpty() ? sub + ".substack.com" : own) + "/");
    }

    // Search inside

    private void search() {
        searching = true;
        shelves[FOUND] = new Part();
        reopen();
    }

    private boolean leaveSearch() {
        if (!searching) return false;
        searching = false;
        reopen();
        return true;
    }

    /** The header belongs to the panel, so a new one takes its place without moving. */
    private void reopen() {
        head(searching ? searchBar() : bar());
        draw();
        list.setSelection(0);
        Motion.fadeIn(list);
        InputMethodManager keys = reader.app.getSystemService(InputMethodManager.class);
        if (!searching) keys.hideSoftInputFromWindow(list.getWindowToken(), 0);
        else {
            field.requestFocus();
            field.postDelayed(() -> { if (field.isAttachedToWindow()) keys.showSoftInput(field, 0); }, 120);
        }
    }

    private void head(View next) {
        ViewGroup page = (ViewGroup) panel.view();
        page.removeViewAt(0);
        page.addView(next, 0);
    }

    private View searchBar() {
        String before = shelves[FOUND].words;
        field = new EditText(reader.app);
        field.setSingleLine();
        field.setSaveEnabled(false);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_ACTION_SEARCH);
        field.setHint("Search " + name);
        field.setText(before);
        kit.plain(field);
        field.setPadding(0, kit.dp(10), 0, kit.dp(10));
        LinearLayout head = kit.row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(kit.dp(4), kit.dp(6), kit.dp(12), kit.dp(6));
        head.setBackground(kit.ruled(kit.p.paper));
        head.addView(kit.icon("left", "Back", kit.p.ink, () -> panel.cancel()));
        LinearLayout frame = kit.row();
        frame.setGravity(Gravity.CENTER_VERTICAL);
        frame.setPadding(kit.dp(12), 0, 0, 0);
        frame.setBackground(kit.outline(kit.p.card, kit.p.accent, 3));
        frame.addView(kit.glyph("search", kit.p.muted, 18));
        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(0, -2, 1);
        wide.setMarginStart(kit.dp(10));
        frame.addView(field, wide);
        View clear = kit.icon("x", "Clear search", kit.p.muted, () -> field.setText(""));
        clear.setVisibility(before.isEmpty() ? View.GONE : View.VISIBLE);
        frame.addView(clear);
        head.addView(frame, new LinearLayout.LayoutParams(0, -2, 1));
        Runnable ask = this::find;
        field.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) {
                clear.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
                list.removeCallbacks(ask);
                list.postDelayed(ask, 450);
            }
        });
        field.setOnEditorActionListener((v, id, event) -> {
            if (!Kit.entered(id, event)) return false;
            find();
            reader.app.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(field.getWindowToken(), 0);
            return true;
        });
        return head;
    }

    private void find() {
        String words = field.getText().toString().trim();
        if (!searching || words.equals(shelves[FOUND].words) || words.length() > 120) return;
        shelves[FOUND] = new Part();
        shelves[FOUND].words = words;
        draw();
    }

    // Sheets

    private Panel.Builder sheet(String title) { return reader.readerDialog().kind(Panel.Kind.SHEET).setTitle(title); }

    private void share() {
        sheet("Share " + name)
            .item("copy", "Copy link", () -> reader.menus.copy(pub.home, "Link copied"))
            .item("edit", "Share to Notes", "Kept as a draft on this phone", null, false, () -> { panel.dismiss(); reader.app.writeNote(pub.home); })
            .item("card", "Give a subscription", "Opens Substack's page", null, false, () -> site("subscribe?gift=true"))
            .item("share", "Another app", () -> reader.menus.shareUrl(pub.home)).show();
    }

    private void options() {
        sheet(name)
            .item("bell", "Alerts and email", "On Substack", null, false, this::manage)
            .item("list", "Sections", "On Substack", null, false, this::manage)
            .item("eyeoff", "Mute in Home", "On Substack", null, false, () -> profile("Open the menu and choose Mute"))
            .item("globe", "Open in browser", pub.host, null, false, () -> site(""))
            .item("flag", "Report", "On Substack", null, true, () -> profile("Open the menu and choose Report")).show();
    }

    private void subscribe() {
        LinearLayout box = kit.column();
        boolean plans = "enabled".equals(text(about, "payments_state"));
        boolean[] paid = {false};
        Runnable[] draw = new Runnable[1];
        draw[0] = () -> {
            box.removeAllViews();
            JSONArray free = about == null ? null : about.optJSONArray("free_subscription_benefits");
            box.addView(kit.choice("Free", free == null || free.length() == 0 ? "New posts in your inbox" : free.optString(0), !paid[0], false, () -> { paid[0] = false; draw[0].run(); }));
            if (plans) box.addView(kit.choice("Paid", "See plans on Substack's page", paid[0], false, () -> { paid[0] = true; draw[0].run(); }));
            TextView words = kit.note("Substack finishes this on its own page, where you also choose email.");
            words.setPadding(kit.dp(16), kit.dp(12), kit.dp(16), kit.dp(4));
            box.addView(words);
        };
        draw[0].run();
        sheet("Subscribe to " + name).setView(kit.scroll(box))
            .setPositiveButton("Continue", (d, i) -> { if (paid[0]) plans(); else profile("Choose Subscribe, then Free"); })
            .setNegativeButton("Already subscribed? Manage it", (d, i) -> manage()).show();
    }

    private void plans() {
        sheet(plan.equals("free") ? "Go paid" : "Paid plans").setMessage("Plans and payment open on Substack's own page. The applet never handles your card.")
            .setPositiveButton("See plans", (d, i) -> site("subscribe")).setNegativeButton("Not now", null).show();
    }

    private void manage() { panel.dismiss(); reader.app.manageSubscriptions(); }

    /** The writer's profile is the page where Substack knows the account. */
    private void profile(String hint) {
        String path = "/@" + text(about, "author_handle");
        if (!MainActivity.isProfile(path)) { site("subscribe"); return; }
        panel.dismiss();
        reader.app.verifiedVisit(path, hint);
    }

    private void site(String page) { panel.dismiss(); reader.app.outside(pub.home + page); }

    private void go(String path) { reader.app.navigate(path); }

    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int at) { return shown.get(at); }
        @Override public long getItemId(int at) { return at; }
        @Override public int getViewTypeCount() { return 1; }
        @Override public int getItemViewType(int at) { return shown.get(at) instanceof JSONObject ? 0 : IGNORE_ITEM_VIEW_TYPE; }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int at) { return false; }
        @Override public View getView(int at, View old, ViewGroup parent) {
            Object item = shown.get(at);
            return item instanceof JSONObject row ? reader.cards.card(row, old, -1) : (View) ((Supplier<?>) item).get();
        }
    }
}
