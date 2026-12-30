package applet;

import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Explore, the topics Substack sorts its publications into, and its ranked lists. */
final class Topics {
    record Topic(int id, String slug, String name) { }

    /** Substack's own topics in its own order. */
    static final Topic[] ALL = {
        new Topic(96, "culture", "Culture"), new Topic(4, "technology", "Technology"), new Topic(62, "business", "Business"),
        new Topic(76739, "us-politics", "U.S. Politics"), new Topic(153, "finance", "Finance"), new Topic(13645, "food", "Food & Drink"),
        new Topic(94, "sports", "Sports"), new Topic(15417, "art", "Art & Illustration"), new Topic(76740, "world-politics", "World Politics"),
        new Topic(76741, "health-politics", "Health Politics"), new Topic(103, "news", "News"), new Topic(49715, "fashion", "Fashion"),
        new Topic(11, "music", "Music"), new Topic(223, "faith", "Faith & Spirituality"), new Topic(15414, "climate", "Climate & Environment"),
        new Topic(134, "science", "Science"), new Topic(339, "literature", "Literature"), new Topic(284, "fiction", "Fiction"),
        new Topic(355, "health", "Health & Wellness"), new Topic(61, "design", "Design"), new Topic(109, "travel", "Travel"),
        new Topic(1796, "parenting", "Parenting"), new Topic(114, "philosophy", "Philosophy"), new Topic(387, "comics", "Comics"),
        new Topic(51282, "international", "International"), new Topic(118, "crypto", "Crypto"), new Topic(18, "history", "History"),
        new Topic(49692, "humor", "Humor"), new Topic(34, "education", "Education"), new Topic(76782, "film-and-tv", "Film & TV"),
        new Topic(76866, "home-garden", "Home & Garden"), new Topic(76863, "games", "Games"), new Topic(77148, "beauty", "Beauty"),
        new Topic(76747, "photography", "Photography")};
    static final String FOLLOWING = "/home/base/subscribed", PEOPLE = "/home/suggestions", EVERY = "/leaderboard/for-you";

    private final Reader reader;
    private final MainActivity app;
    private final java.util.Map<String, Ranking> rankings = new java.util.HashMap<>();

    /** The beginning of a ranking on Explore, and the place it is drawn in. */
    private final class Strip {
        final String title, route;
        final Ranking list;
        LinearLayout box;
        /** What the place shows now. Null while it shows no list. */
        List<Ranking.Entry> drawn;
        /** Whether the place says that the list failed. */
        boolean failing;

        Strip(String title, String route) {
            this.title = title;
            this.route = route;
            list = ranking(route);
        }
    }

    private final Strip best = new Strip("Bestsellers", tabs(ALL[0])[1]), rising = new Strip("Rising", tabs(ALL[0])[2]);
    /** Whether Explore was left since its rankings were last looked at. */
    private boolean away;
    /** Which bestsellers were marked as subscribed when they were drawn. */
    private String marked = "";

    Topics(Reader reader, MainActivity app) {
        this.reader = reader;
        this.app = app;
    }

    static boolean feed(String route) { return route.equals("/") || route.equals(FOLLOWING); }
    static boolean topic(String route) { return route.matches("/home/category/[0-9]{1,9}"); }
    /** Substack's newer address of a topic's page. It names the same topic by the same number. */
    static String plain(String route) { return route.replaceFirst("^/explore/category/([0-9]{1,9})$", "/home/category/$1"); }
    static boolean board(String route) { return route.matches("/leaderboard/[a-z0-9-]{1,60}(?:/(?:paid|rising))?"); }

    /** Pages opened from Explore or a feed. They have their own title and go back to where they were opened. */
    static boolean branch(String route) {
        return route.equals("/explore") || route.equals(PEOPLE) || topic(route) || board(route);
    }

    /** Two routes that are tabs, or another choice, of one page. */
    static boolean beside(String from, String to) {
        return board(from) && board(to) || of(from) != null && of(from) == of(to);
    }

    /** The tab a topic's page shows: its notes and posts, its bestsellers, or what is rising. */
    static int tab(String route) { return topic(route) ? 0 : route.endsWith("/rising") ? 2 : 1; }

    static String[] tabs(Topic topic) {
        return new String[]{"/home/category/" + topic.id, "/leaderboard/" + topic.slug + "/paid", "/leaderboard/" + topic.slug + "/rising"};
    }

    static Topic of(String route) {
        String[] part = route.split("/");
        for (Topic topic : ALL)
            if (topic(route) && part[3].equals(String.valueOf(topic.id)) || board(route) && part[2].equals(topic.slug)) return topic;
        return null;
    }

    /** What Substack calls the ranking of this page: the number of the topic and the kind. Empty where there is no such ranking. */
    static String ranked(String route) {
        Topic topic = board(route) ? of(route) : null;
        return topic == null ? "" : topic.id + "/" + Ranking.kind(route);
    }

    private Ranking ranking(String route) { return rankings.computeIfAbsent(ranked(route), Ranking::new); }

    /**
     * Substack sends most rankings inside the page, where nothing names them. Such a page gets the public list of the
     * same topic and kind. If that isn't here yet it is asked for, and "again" runs once it has come.
     */
    void complete(String route, JSONObject page, long visit, Runnable again) {
        String name = ranked(route);
        if (name.isEmpty() || !route.equals(page.optString("path")) || page.optBoolean("unsupported")) return;
        JSONArray rows = page.optJSONArray("rows");
        boolean own = rows != null && rows.length() > 0 || !page.optString("empty").isEmpty();
        if (own && name.equals(page.optString("ranking"))) return;
        Ranking list = ranking(route);
        if (list.stands(visit, () -> { if (list.entries != null) again.run(); })) list.fill(page);
    }

    /** The person asked for this page anew. */
    void renew(String route) { if (!ranked(route).isEmpty()) ranking(route).renew(); }

    /** Whether the page names the topic and the ranking that were asked for, where it has to name them. */
    static boolean confirms(String route, JSONObject page) {
        if (page.optBoolean("unconfirmed")) return false;
        if (board(route) && !route.startsWith(EVERY)) {
            JSONArray rows = page.optJSONArray("rows");
            if ((rows == null || rows.length() == 0) && page.optString("empty").isEmpty()) return true; // It claims nothing yet.
            return !ranked(route).isEmpty() && ranked(route).equals(page.optString("ranking"));
        }
        if (!page.has("topic")) return true;
        Topic topic = of(route);
        return topic != null && bare(topic.name).equals(bare(page.optString("topic")));
    }

    /** A name without its punctuation and its "and", which may be written either way. */
    private static String bare(String name) {
        return name.toLowerCase(java.util.Locale.ROOT).replaceAll("\\band\\b|[^\\p{L}\\p{N}]", "");
    }

    String title(String route) {
        Topic topic = of(route);
        if (route.equals("/explore")) return "Explore";
        if (route.equals(PEOPLE)) return "People to follow";
        return topic != null ? topic.name : board(route) ? "Bestsellers" : "Topic";
    }

    /** Above the first row of Explore, of a list, and of a feed that suggests people. */
    void head(LinearLayout box, String route, JSONObject page) {
        Kit kit = reader.kit;
        if (route.equals("/explore")) {
            finder(box);
            returned();
            for (Strip list : new Strip[]{best, rising}) {
                box.addView(room(list));
                fill(list);
            }
            box.addView(kit.hairline());
            box.addView(kit.line("news", "All bestsellers", "In Substack's order", kit.chevron(), () -> app.navigate(EVERY)));
            box.addView(kit.hairline());
            box.addView(kit.line("user", "People to follow", "Substack's suggestions for you", kit.chevron(), () -> app.navigate(PEOPLE)));
            box.addView(kit.hairline());
            box.addView(kit.line("spark", "Your interests", "They tune For you on Substack too", kit.chevron(), this::interests));
            if (reader.visibleRows != null && reader.visibleRows.length() > 0) box.addView(kit.eyebrow("People are passing on"));
        } else if (board(route)) {
            Topic topic = of(route);
            String end = route.endsWith("/rising") ? "/rising" : "/paid";
            box.addView(kit.chips(kit.chip(topic == null ? "All topics" : "Change topic", false, true,
                () -> all("Topic", next -> app.navigate(next == null ? EVERY : "/leaderboard/" + next.slug + end)))));
        } else if (route.startsWith("/search/") && route.contains("?searching=all_posts")) {
            String[] now = Menus.narrowed(route);
            box.addView(kit.chips(kit.chip(now[0], !now[0].equals("Any time"), true, reader.menus::searchFilter),
                kit.chip(now[1], !now[1].equals("All publications"), true, reader.menus::searchFilter)));
        } else if (feed(route) && page != null && page.optJSONArray("people") != null) people(box, page.optJSONArray("people"));
    }

    /** The search field and the topics. They need nothing from the page, so they stand while it loads. */
    void finder(LinearLayout box) {
        Kit kit = reader.kit;
        LinearLayout field = kit.row();
        field.setGravity(Gravity.CENTER_VERTICAL);
        field.setPadding(kit.dp(14), 0, kit.dp(14), 0);
        field.setMinimumHeight(kit.dp(48));
        field.addView(kit.glyph("search", kit.p.muted, 18), kit.dp(18), kit.dp(18));
        TextView hint = kit.text("Posts, people, publications", 16, 400, kit.p.muted);
        hint.setPadding(kit.dp(10), 0, 0, 0);
        field.addView(hint);
        field.setBackground(kit.touch(kit.outline(kit.p.card, kit.p.edge, 3), 3));
        field.setContentDescription("Search Substack");
        Kit.role(field, android.widget.Button.class);
        kit.tap(field, reader::search);
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(-1, -2);
        place.setMargins(kit.dp(16), kit.dp(14), kit.dp(16), kit.dp(4));
        box.addView(field, place);
        View[] chips = new View[10];
        chips[0] = kit.chip("All", true, false, reader::toTop);
        for (int i = 0; i < 8; i++) {
            Topic topic = ALL[i];
            chips[i + 1] = kit.chip(topic.name, false, false, () -> app.navigate("/home/category/" + topic.id));
        }
        chips[9] = kit.chip("More", false, false, () -> catalogue(false));
        box.addView(kit.chips(chips));
    }

    private String marks() {
        StringBuilder now = new StringBuilder();
        for (Ranking.Entry one : best.list.entries) now.append(reader.places.yours(one.pub()) != null ? 1 : 0);
        return now.toString();
    }

    /** Explore is back on screen. A ranking changes only if it came meanwhile, may be tried again, or a subscription changed. */
    void again() {
        returned();
        for (Strip strip : new Strip[]{best, rising})
            if (strip.box != null && (strip.drawn != strip.list.entries || strip.failing != strip.list.failed
                || strip.drawn == null && !strip.failing || strip == best && strip.drawn != null && !marks().equals(marked))) fill(strip);
    }

    /** A list that failed stays so while Explore is open. Whoever left and comes back after a minute gets another try. */
    private void returned() {
        if (away) for (Strip strip : new Strip[]{best, rising}) strip.list.forgive();
        away = false;
    }

    /**
     * Asks for the list of a place once it is its turn. Bestsellers come first. Rising follows when they are here or have
     * failed, and its place is on screen or little more than a finger's move below it.
     */
    private void ask(Strip strip) {
        if (strip.box == null || strip.list.entries != null || strip.list.failed) return;
        if (strip == rising) {
            if (best.list.entries == null && !best.list.failed || !reader.destination.equals("/explore")
                || !near(strip.box)) return;
        }
        strip.list.ask("strip", () -> {
            if (strip.box == null) return;
            fill(strip);
            if (strip == best) ask(rising);
        });
    }

    /** Whether a view stands in the list on screen, and not far below its end. */
    private boolean near(View view) {
        int top = 0;
        for (View at = view; at != reader.list; at = (View) at.getParent()) {
            if (!at.isLaidOut() || !(at.getParent() instanceof View)) return false;
            top += at.getTop();
        }
        return top <= reader.list.getHeight() + reader.kit.dp(200);
    }

    /** Explore moved on screen, or was laid out. */
    void moved() { if (!rising.list.asked()) ask(rising); }

    /** A ranking comes after the page. Its place is as tall as it will be, so what stands below doesn't move. */
    private View room(Strip list) {
        Kit kit = reader.kit;
        list.box = kit.column();
        LinearLayout sample = kit.column();
        sample.addView(section(list));
        if (list == rising) sample.addView(kit.chips(cover("", "", "", null)));
        else for (int i = 0; i < 3; i++) {
            sample.addView(leader(reader.cards.face("", "", 44, false), "", "", kit.button("Subscribe", null, Kit.Look.OUTLINED, true, () -> { }), null));
            sample.addView(kit.hairline());
        }
        Kit.Room room = new Kit.Room(app, sample);
        room.addView(list.box, -1, -1);
        return room;
    }

    /** One bestseller. Every one is equally tall, whatever its publication says about itself. */
    private LinearLayout leader(View face, String name, String about, View button, Runnable open) {
        LinearLayout line = reader.kit.offer(face, name, about.isEmpty() ? " " : about, button, open);
        LinearLayout words = (LinearLayout) line.getChildAt(1);
        Kit.level((TextView) words.getChildAt(0), 1);
        Kit.level((TextView) words.getChildAt(1), 2);
        return line;
    }

    /** One rising publication: its picture with its name and a line about it below. */
    private View cover(String logo, String name, String about, Runnable open) {
        Kit kit = reader.kit;
        LinearLayout card = kit.column();
        card.addView(reader.cards.face(logo, name, 140, false));
        TextView title = kit.text(name, 15, 700, kit.p.ink), line = kit.text(about.isEmpty() ? " " : about, 13, 400, kit.p.muted);
        title.setPadding(0, kit.dp(8), 0, 0);
        for (TextView words : new TextView[]{title, line}) {
            Kit.level(words, 1);
            card.addView(words, kit.dp(140), -2);
        }
        if (open == null) return card;
        card.setContentDescription(name + (about.isEmpty() ? "" : ", " + about));
        Kit.role(card, android.widget.Button.class);
        kit.tap(card, open);
        return card;
    }

    /** Both come from one topic, since only a topic's list can be read without the account. */
    private void fill(Strip strip) {
        Kit kit = reader.kit;
        List<Ranking.Entry> all = strip.list.entries;
        if (all == null) {
            strip.drawn = null;
            strip.failing = strip.list.failed;
            if (strip.failing) say(strip, "This list didn't load.", () -> { strip.list.failed = false; fill(strip); });
            else {
                say(strip, "Loading…", null);
                ask(strip);
            }
            return;
        }
        strip.drawn = all;
        strip.failing = strip.list.failed;
        if (strip == best) marked = marks();
        begin(strip);
        List<View> covers = new ArrayList<>();
        for (Ranking.Entry one : all.subList(0, Math.min(all.size(), strip == best ? 3 : 8))) {
            String name = one.name(), says = one.about(), logo = Place.picture(one.logo(), strip == best ? 128 : 424);
            Runnable open = () -> reader.places.open(one.pub(), name, logo);
            if (strip == rising) { covers.add(cover(logo, name, says, open)); continue; }
            strip.box.addView(leader(reader.cards.face(logo, name, 44, false), name, says,
                reader.places.yours(one.pub()) != null ? kit.button("Subscribed", null, Kit.Look.OUTLINED, true, open)
                    : kit.button("Subscribe", null, Kit.Look.OUTLINED, true, () -> app.outside(one.pub().home + "subscribe")), open));
            strip.box.addView(kit.hairline());
        }
        if (!covers.isEmpty()) strip.box.addView(kit.chips(covers.toArray(new View[0])));
        if (strip.box.getChildCount() == 1) say(strip, "Nothing is ranked here now.", null);
    }

    private void begin(Strip list) {
        list.box.removeAllViews();
        list.box.addView(section(list));
    }

    private View section(Strip list) {
        return reader.kit.section(list.title + " in " + ALL[0].name,
            reader.kit.button("See all", null, Kit.Look.PLAIN, true, () -> app.navigate(list.route)));
    }

    /** What stands in the place of a ranking while there is none. */
    private void say(Strip list, String words, Runnable retry) {
        begin(list);
        TextView label = reader.kit.note(words);
        label.setPadding(reader.kit.dp(16), reader.kit.dp(12), reader.kit.dp(16), 0);
        list.box.addView(label);
        if (retry == null) return;
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-2, -2);
        at.setMarginStart(reader.kit.dp(6));
        list.box.addView(reader.kit.button("Try again", null, Kit.Look.PLAIN, true, retry), at);
    }

    void interests() { app.site("/settings", "Choose Interests in your content preferences"); }

    /** Every topic on a page of its own. Back from one of them comes back here, at the same place. */
    private void catalogue(boolean again) {
        Kit kit = reader.kit;
        LinearLayout rows = kit.column();
        ScrollView scroll = kit.scroll(rows);
        if (again) Kit.scrolled(scroll, 0, visited.scroll);
        Panel[] shown = new Panel[1];
        for (Topic topic : ALL) rows.addView(kit.line((View) null, topic.name, null, kit.chevron(), kit.p.ink, () -> {
            if (shown[0] == null || !shown[0].isShowing()) return;
            Visit visit = new Visit(app.path, topic, scroll.getScrollY());
            shown[0].dismiss();
            app.navigate("/home/category/" + topic.id);
            visited = visit;
        }));
        shown[0] = reader.contents = reader.readerDialog().kind(Panel.Kind.PAGE).setTitle("Topics").setView(scroll).fades(again).plain().show();
    }

    /** The topic that was opened from that page, where the page was opened, and how far down it was. */
    private record Visit(String from, Topic topic, int scroll) { }
    private Visit visited;

    /** Another page is opening. From the same place, it wasn't chosen there. */
    void leave(String from) {
        if (from.equals("/explore")) away = true;
        if (visited != null && visited.from.equals(from)) visited = null;
    }

    /** Back led from one page to another. */
    void comeBack(String left, String to) {
        if (visited != null && visited.from.equals(to) && visited.topic == of(left)) catalogue(true);
    }

    private void all(String title, java.util.function.Consumer<Topic> open) {
        Panel.Builder page = reader.readerDialog().kind(Panel.Kind.SHEET).setTitle(title);
        Topic now = of(reader.destination);
        if (board(reader.destination))
            page.line(reader.kit.choice("All topics", "Bestsellers only", now == null, false, () -> { Panel.closeAll(); open.accept(null); }));
        for (Topic topic : ALL)
            page.line(reader.kit.choice(topic.name, null, topic == now, false, () -> { Panel.closeAll(); open.accept(topic); }));
        reader.contents = page.show();
    }

    /** One row of suggestions that scrolls sideways. A cross takes a person out on this phone. */
    private void people(LinearLayout box, JSONArray list) {
        Kit kit = reader.kit;
        List<View> cards = new ArrayList<>();
        for (int i = 0; i < list.length(); i++) {
            JSONObject person = list.optJSONObject(i);
            if (!reader.dismissed(person)) cards.add(person(person));
        }
        if (cards.isEmpty()) return;
        box.addView(kit.section("People to follow", kit.button("See all", null, Kit.Look.PLAIN, true, () -> app.navigate(PEOPLE))));
        HorizontalScrollView row = kit.chips(cards.toArray(new View[0]));
        for (View card : cards) card.getLayoutParams().width = kit.dp(168);
        box.addView(row);
        box.addView(kit.hairline());
    }

    private View person(JSONObject row) {
        Kit kit = reader.kit;
        String name = row.optString("title");
        FrameLayout card = new FrameLayout(app);
        card.setBackground(kit.touch(kit.outline(kit.p.card, kit.p.line, 3), 3));
        kit.tap(card, () -> reader.cards.openPlace(row));
        card.setContentDescription(name + ", open profile");
        LinearLayout words = kit.column();
        words.setGravity(Gravity.CENTER_HORIZONTAL);
        words.setPadding(kit.dp(12), kit.dp(16), kit.dp(12), kit.dp(12));
        words.addView(reader.cards.face(row.optString("avatar"), name, 52, true), kit.dp(52), kit.dp(52));
        TextView label = kit.text(name, 15, 700, kit.p.ink), about = kit.text(row.optString("text").replaceAll("\\s+", " "), 13, 400, kit.p.muted);
        for (TextView text : new TextView[]{label, about}) text.setGravity(Gravity.CENTER);
        Kit.clamp(label, 1);
        Kit.clamp(about, 2);
        about.setMinLines(2);
        label.setPadding(0, kit.dp(8), 0, 0);
        words.addView(label, -1, -2);
        words.addView(about, -1, -2);
        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(-1, -2);
        wide.topMargin = kit.dp(10);
        words.addView(row.has("follows") ? reader.cards.followButton(row) : kit.button("View", null, Kit.Look.OUTLINED, true, () -> reader.cards.openPlace(row)), wide);
        card.addView(words, new FrameLayout.LayoutParams(kit.dp(168), -1));
        card.addView(kit.icon("x", "Remove " + name + " from suggestions", kit.p.muted, () -> reader.dismiss(row, card)),
            new FrameLayout.LayoutParams(kit.dp(48), kit.dp(48), Gravity.TOP | Gravity.END));
        return card;
    }
}
