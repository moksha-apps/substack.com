package applet;

import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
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

    Topics(Reader reader, MainActivity app) {
        this.reader = reader;
        this.app = app;
    }

    static boolean feed(String route) { return route.equals("/") || route.equals(FOLLOWING); }
    static boolean topic(String route) { return route.matches("/home/category/[0-9]{1,9}"); }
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
            View[] chips = new View[9];
            for (int i = 0; i < 8; i++) {
                Topic topic = ALL[i];
                chips[i] = kit.chip(topic.name, false, false, () -> app.navigate("/home/category/" + topic.id));
            }
            chips[8] = kit.chip("More", false, true, () -> all("Topics", topic -> app.navigate("/home/category/" + topic.id)));
            box.addView(kit.chips(chips));
            box.addView(kit.line("news", "Bestsellers", "In Substack's order", kit.chevron(), () -> app.navigate(EVERY)));
            box.addView(kit.hairline());
            box.addView(kit.line("up", "Rising", "Growing now, by topic", kit.chevron(), () -> app.navigate("/leaderboard/culture/rising")));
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
        } else if (feed(route) && page != null && page.optJSONArray("people") != null) people(box, page.optJSONArray("people"));
    }

    void interests() { app.site("/settings", "Choose Interests in your content preferences"); }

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
        LinearLayout head = kit.row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(kit.dp(16), kit.dp(8), kit.dp(6), 0);
        head.addView(kit.text("People to follow", 16, 700, kit.p.heading), new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(kit.button("See all", null, Kit.Look.PLAIN, true, () -> app.navigate(PEOPLE)));
        box.addView(head);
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
            new FrameLayout.LayoutParams(kit.dp(44), kit.dp(44), Gravity.TOP | Gravity.END));
        return card;
    }
}
