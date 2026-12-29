package applet;

import android.graphics.drawable.LayerDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.core.view.ViewCompat;
import computer.nirvana.moksha.runtime.MokshaSettings;
import java.util.Arrays;

/** The header, the tab strip under it and the five tabs at the bottom. */
final class Bars {
    private static final String[] NAMES = {"Home", "Inbox", "Podcasts", "Chat", "Activity"};
    private static final String[] ICONS = {"home", "inbox", "podcast", "chat", "bell"};
    private static final String[] ROUTES = {"/", "/inbox", "/inbox/podcasts", "/chat", "/activity"};
    static final String[] INBOX = {"/inbox", "/inbox/media", "/inbox/paid", "/inbox/saved", "/inbox/history"};
    static final String[] PODCASTS = {"/inbox/podcasts", "/inbox/podcasts/latest", "/inbox/podcasts/saved", "/inbox/podcasts/history"};
    private static final String[] CHAT = {"All", "Direct", "Subscriber", "Unread"};
    private static final String[] ACTIVITY = {"All", "Replies", "Restacks"};
    private static final String[] SHELVES = {"", "/posts", "/replies", "/likes", "/reads"};

    private final Reader reader;
    private final MainActivity app;
    private final LinearLayout header, footer;
    private final FrameLayout strip;
    private final TextView[] labels = new TextView[5];
    private final ImageView[] icons = new ImageView[5];
    private final View[] badges = new View[5];
    private Kit built;
    private int lit = -1;
    private String stripKey = "";
    private boolean searching;

    Bars(Reader reader, MainActivity app, LinearLayout header, FrameLayout strip, LinearLayout footer) {
        this.reader = reader;
        this.app = app;
        this.header = header;
        this.strip = strip;
        this.footer = footer;
    }

    static int tab(String route) {
        if (route.startsWith("/inbox/podcasts")) return 2;
        if (route.startsWith("/inbox")) return 1;
        return switch (route) { case "/", Topics.FOLLOWING -> 0; case "/chat" -> 3; case "/activity" -> 4; default -> -1; };
    }

    void draw() {
        header();
        strip();
        footer();
    }

    private void header() {
        Kit kit = reader.kit;
        header.removeAllViews();
        header.setPadding(0, 0, 0, 0);
        String route = reader.destination;
        boolean ready = reader.page != null;
        if (searching && (ready || reader.confirmed) && !reader.article) {
            LinearLayout box = kit.column();
            box.addView(field(kit), -1, -2);
            if (reader.inbox()) box.addView(narrow(kit), -1, -2);
            header.addView(box, -1, -2);
            return;
        }
        searching = false;
        LinearLayout bar;
        if (reader.article) bar = kit.header(reader.note ? "Note" : "", app::back, reading(kit));
        else if (!ready && !reader.confirmed && app.owner() == null) {
            TextView gear = MokshaSettings.gear(app);
            gear.setTextColor(kit.p.ink);
            gear.setLayoutParams(new LinearLayout.LayoutParams(kit.dp(48), kit.dp(48)));
            bar = kit.header("Substack", null, gear);
        } else if (route.startsWith("/search/")) {
            String query = android.net.Uri.decode(route.split("[?]", 2)[0].substring("/search/".length()));
            bar = kit.header(query, app::back, kit.icon("search", "Search again", kit.p.ink, reader::search));
        } else if (reader.subscriptions()) {
            bar = kit.header("Subscriptions", app::back, kit.icon("sort", "Sort subscriptions", kit.p.ink, reader.menus::subscriptions));
        } else if (MainActivity.isProfile(route) && reader.missed()) {
            bar = kit.header("", app::back);
        } else if (MainActivity.isProfile(route)) {
            boolean own = reader.own();
            bar = kit.header(own ? "" : route.split("/")[1], app::back,
                kit.icon("search", own ? "Search your posts" : "Search their posts", kit.p.ink, this::find),
                // Large text needs the room for the name. Sharing is in the options as well.
                app.getResources().getConfiguration().fontScale > 1.3f ? null
                    : kit.icon("share", own ? "Share your profile" : "Share this profile", kit.p.ink, reader::shareProfile),
                kit.icon("dots", "Options", kit.p.ink, reader::profileMenu));
        } else if (Topics.branch(route)) {
            bar = kit.header(reader.sectionName(), app::back,
                Topics.of(route) != null ? kit.button("Follow", null, Kit.Look.OUTLINED, true, reader.topics::interests) : null,
                route.equals("/explore") ? kit.icon("search", "Search", kit.p.ink, reader::search) : null,
                Topics.board(route) ? kit.icon("search", "Find in this list", kit.p.ink, this::find) : null);
        } else bar = root(kit, route);
        header.addView(bar, -1, -2);
    }

    private LinearLayout root(Kit kit, String route) {
        int at = tab(route);
        String title = at == 0 ? reader.category.equals("Hidden here") ? "Hidden notes" : route.equals("/") ? "For you" : "Following" : at < 0 ? reader.sectionName() : NAMES[at];
        View first = null, second = null;
        switch (at) {
            case 0 -> {
                first = kit.icon("search", "Explore and search", kit.p.ink, reader::search);
                second = kit.icon("plus", "Create", kit.p.ink, reader::create);
            }
            case 1 -> {
                first = kit.icon("search", "Search the inbox", kit.p.ink, this::find);
                second = kit.icon("dots", "Inbox options", kit.p.ink, reader::inboxOptions);
            }
            case 2 -> {
                first = kit.icon("search", "Search podcasts", kit.p.ink, reader::search);
                second = kit.icon("download", "Downloads", kit.p.ink, reader::downloads);
            }
            case 3 -> {
                first = kit.icon("search", "Search chats", kit.p.ink, this::find);
                second = kit.icon("compose", "New message", kit.p.ink, () ->
                    app.verifiedVisit(null, "Choose New message and check the recipient before sending"));
            }
            case 4 -> second = kit.icon("gear", "Alerts", kit.p.ink, reader::alerts);
            default -> { }
        }
        LinearLayout bar = kit.header(title, null, first, second);
        View me = reader.cards.face(reader.myFace(), reader.myName(), 32, true);
        FrameLayout target = new FrameLayout(app);
        target.addView(me, new FrameLayout.LayoutParams(kit.dp(32), kit.dp(32), Gravity.CENTER));
        target.setContentDescription("You");
        target.setBackground(kit.touch(null, 24));
        Kit.role(target, android.widget.Button.class);
        kit.tap(target, () -> reader.you.open());
        bar.addView(target, 0, new LinearLayout.LayoutParams(kit.dp(48), kit.dp(48)));
        bar.setPadding(kit.dp(8), kit.dp(4), kit.dp(6), kit.dp(4));
        TextView name = (TextView) bar.getChildAt(1);
        name.setPadding(kit.dp(6), 0, 0, 0);
        if (at == 0) {
            name.setCompoundDrawablesRelative(null, null, sized(new Glyph("cd", kit.p.muted, kit.dp(18)), kit.dp(18)), null);
            name.setCompoundDrawablePadding(kit.dp(4));
            name.setLayoutParams(new LinearLayout.LayoutParams(-2, -2));
            name.setMinHeight(kit.dp(48));
            name.setGravity(Gravity.CENTER_VERTICAL);
            name.setContentDescription(title + ", choose what to show");
            Kit.role(name, android.widget.Button.class);
            kit.tap(name, reader::chooseFeed);
            bar.addView(new View(app), 2, new LinearLayout.LayoutParams(0, 1, 1));
        }
        return bar;
    }

    private static android.graphics.drawable.Drawable sized(android.graphics.drawable.Drawable icon, int size) {
        icon.setBounds(0, 0, size, size);
        return icon;
    }

    private View[] reading(Kit kit) {
        if (reader.page == null) return new View[0];
        boolean kept = app.shelf != null && app.shelf.has(reader.currentLink());
        android.widget.ImageButton save = kit.icon("bookmark", kept ? "Saved. Change categories" : "Save", kept ? kit.p.accent : kit.p.ink,
            () -> reader.saveStory(app.shelf != null && app.shelf.has(reader.currentLink())));
        if (kept && save.getDrawable() instanceof Glyph mark) mark.fill(kit.p.accent);
        save.setOnLongClickListener(v -> { Motion.commit(v); reader.saveStory(true); return true; });
        View menu = kit.icon("dots", reader.note ? "Note options" : "Post options", kit.p.ink, reader::storyMenu);
        if (reader.note) return new View[]{save, menu};
        return new View[]{
            kit.icon("play", "Listen", kit.p.ink, reader::listen),
            kit.icon("text", "Text", kit.p.ink, reader::appearance), save, menu};
    }

    /** Finds words in what is already loaded, as they are typed. */
    void find() {
        searching = true;
        header();
        strip();
    }

    boolean leaveSearch() {
        if (!searching) return false;
        searching = false;
        InputMethodManager keys = app.getSystemService(InputMethodManager.class);
        keys.hideSoftInputFromWindow(header.getWindowToken(), 0);
        boolean narrowed = widen();
        if (!reader.localQuery.isEmpty() || narrowed) { reader.localQuery = ""; reader.refreshFilter(); }
        header();
        strip();
        return true;
    }

    void stopSearch() { searching = false; widen(); }

    private boolean widen() {
        boolean narrowed = reader.onlyUnread || reader.onlyPaid || !reader.onlyFrom.isEmpty();
        reader.onlyUnread = reader.onlyPaid = false;
        reader.onlyFrom = "";
        return narrowed;
    }

    /** Which posts a search of the inbox looks through. */
    private View narrow(Kit kit) {
        FrameLayout box = new FrameLayout(app);
        box.setBackgroundColor(kit.p.paper);
        fill(kit, box);
        return box;
    }

    private void fill(Kit kit, FrameLayout box) {
        Runnable again = () -> { reader.refreshFilter(); fill(kit, box); };
        box.removeAllViews();
        box.addView(kit.chips(
            kit.chip(reader.onlyFrom.isEmpty() ? "Any publication" : reader.onlyFrom, !reader.onlyFrom.isEmpty(), true, () -> reader.menus.publications(again)),
            kit.chip("Unread", reader.onlyUnread, false, () -> { reader.onlyUnread = !reader.onlyUnread; again.run(); }),
            kit.chip("Paid", reader.onlyPaid, false, () -> { reader.onlyPaid = !reader.onlyPaid; again.run(); })));
    }

    /** Looks like a field and opens the real one in the header, where the keyboard cannot hide it. */
    View finder() {
        Kit kit = reader.kit;
        LinearLayout box = kit.column();
        box.setPadding(kit.dp(16), kit.dp(12), kit.dp(16), kit.dp(12));
        TextView field = kit.text("Find a publication", 15, 400, kit.p.muted);
        field.setGravity(Gravity.CENTER_VERTICAL);
        field.setMinHeight(kit.dp(48));
        field.setPadding(kit.dp(14), 0, kit.dp(14), 0);
        field.setCompoundDrawablesRelative(sized(new Glyph("search", kit.p.muted, kit.dp(19)), kit.dp(19)), null, null, null);
        field.setCompoundDrawablePadding(kit.dp(10));
        field.setBackground(kit.touch(kit.outline(kit.p.card, kit.p.edge, 3), 3));
        Kit.role(field, android.widget.Button.class);
        kit.tap(field, this::find);
        box.addView(field, -1, -2);
        return box;
    }

    private View field(Kit kit) {
        LinearLayout bar = kit.row();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setMinimumHeight(kit.dp(56));
        bar.setPadding(kit.dp(5), kit.dp(4), kit.dp(6), kit.dp(4));
        bar.setBackground(kit.ruled(kit.p.paper));
        bar.addView(kit.icon("left", "Close search", kit.p.ink, this::leaveSearch));
        EditText words = kit.plain(reader.field(reader.subscriptions() ? "Find a publication" : reader.inbox() ? "Search the inbox" : "Find in " + reader.sectionName(), 120));
        words.setSingleLine();
        words.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        words.setText(reader.localQuery);
        words.setSelection(words.length());
        bar.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        View clear = kit.icon("x", "Clear", kit.p.muted, () -> words.setText(""));
        clear.setVisibility(words.length() == 0 ? View.INVISIBLE : View.VISIBLE);
        bar.addView(clear);
        words.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable text) {
                clear.setVisibility(text.length() == 0 ? View.INVISIBLE : View.VISIBLE);
                reader.localQuery = text.toString().trim();
                reader.refreshFilter();
            }
        });
        words.post(() -> {
            words.requestFocus();
            app.getSystemService(InputMethodManager.class).showSoftInput(words, 0);
        });
        return bar;
    }

    /** Tabs under the header. They stay in place while the page below changes, so the line can glide. */
    void strip() {
        String route = reader.destination;
        boolean ready = reader.page != null || reader.confirmed;
        String[] names = null;
        int at = 0;
        java.util.function.IntConsumer choose = null;
        if (reader.article || app.owner() == null || searching && reader.inbox()) { /* no tabs */ }
        else if (route.equals("/chat") || route.equals("/activity")) {
            String[] kinds = route.equals("/chat") ? CHAT : ACTIVITY;
            names = route.equals("/chat") ? new String[]{"All", "Direct", "Subscriber chats", "Unread"} : kinds;
            at = Math.max(0, Arrays.asList(kinds).indexOf(reader.category));
            choose = i -> reader.pick(kinds[i]);
        } else if (route.startsWith("/search/")) {
            String query = route.split("[?]", 2)[0];
            String[] routes = {query, query + "?searching=all_posts", query, query + "?searching=publication",
                query + "?searching=profile", query + "?searching=podcast"};
            names = new String[]{"Top", "Posts", "Notes", "Publications", "People", "Podcasts"};
            at = reader.category.equals("Notes") ? 2 : Math.max(0, Arrays.asList(routes).indexOf(route.split("&", 2)[0]));
            choose = i -> {
                if (routes[i].equals(reader.destination)) reader.pick(i == 2 ? "Notes" : "All");
                else { reader.nextCategory = i == 2 ? "Notes" : "All"; app.navigate(routes[i]); }
            };
        } else if (Arrays.asList(INBOX).contains(route)) {
            names = new String[]{"All", "Listen", "Paid", "Saved", "History"};
            at = Arrays.asList(INBOX).indexOf(route);
            choose = i -> go(INBOX[i]);
        } else if (Arrays.asList(PODCASTS).contains(route)) {
            names = new String[]{"For you", "Latest", "Saved", "History"};
            at = Arrays.asList(PODCASTS).indexOf(route);
            choose = i -> go(PODCASTS[i]);
        } else if (Topics.of(route) != null) {
            String[] routes = Topics.tabs(Topics.of(route));
            names = new String[]{"Top", "Bestsellers", "Rising"};
            at = Topics.tab(route);
            choose = i -> go(routes[i]);
        } else if (MainActivity.isProfile(route) && ready) {
            // Profile tabs scroll with the page, under the name and the numbers.
            names = null;
        }
        if (names == null) {
            stripKey = "";
            strip.removeAllViews();
            strip.setVisibility(View.GONE);
            return;
        }
        String key = System.identityHashCode(reader.kit) + String.join("|", names) + (Topics.of(route) == null ? route.split("[?]", 2)[0].split("/")[1] : "topic");
        strip.setVisibility(View.VISIBLE);
        if (key.equals(stripKey) && strip.getChildAt(0) instanceof Kit.Tabs tabs) {
            if (!tabs.tab(at).isSelected()) tabs.select(at, true);
            return;
        }
        stripKey = key;
        strip.removeAllViews();
        strip.addView(reader.kit.tabs(names.length < 5, at, choose, names), -1, -2);
    }

    Kit.Tabs shelves(String route) {
        String base = "/" + route.split("/")[1];
        int at = Math.max(0, Arrays.asList(SHELVES).indexOf(route.substring(base.length())));
        return reader.kit.tabs(false, at, i -> go(base + SHELVES[i]), "Activity", "Posts", "Replies", "Likes", "Reads");
    }

    private void go(String route) {
        if (!route.equals(reader.destination)) app.navigate(route); else reader.toTop();
    }

    /** The dot belongs to the account that was open. */
    void forget() { if (badges[4] != null) badges[4].setVisibility(View.GONE); }

    private void footer() {
        Kit kit = reader.kit;
        boolean show = !reader.article && (reader.page != null || reader.confirmed || app.owner() != null);
        footer.setVisibility(show ? View.VISIBLE : View.GONE);
        if (built != kit) build(kit);
        int at = tab(reader.destination);
        for (int i = 0; i < 5; i++) {
            boolean on = i == at;
            labels[i].setTextColor(on ? kit.p.accent : kit.p.muted);
            labels[i].setTypeface(kit.face(on ? 700 : 500));
            ((View) labels[i].getParent()).setSelected(on);
            Glyph glyph = (Glyph) icons[i].getDrawable();
            glyph.color(on ? kit.p.accent : kit.p.muted);
            glyph.fill(on ? Palette.fade(kit.p.accent, .16f) : 0);
            if (on && lit >= 0 && lit != i) Motion.pop(icons[i]);
        }
        lit = at;
        if (reader.page != null) badges[4].setVisibility(reader.page.optBoolean("activityBadge") && at != 4 ? View.VISIBLE : View.GONE);
        ((View) labels[4].getParent()).setContentDescription(badges[4].getVisibility() == View.VISIBLE ? "Activity, something new" : "Activity");
        footer.invalidate();
    }

    private void build(Kit kit) {
        built = kit;
        footer.removeAllViews();
        footer.setPadding(0, 0, 0, 0);
        footer.setElevation(0);
        LayerDrawable back = new LayerDrawable(new android.graphics.drawable.Drawable[]{kit.shape(kit.p.line, 0), kit.shape(kit.p.card, 0)});
        back.setLayerInset(1, 0, kit.dp(1), 0, 0);
        footer.setBackground(back);
        for (int i = 0; i < 5; i++) {
            String route = ROUTES[i];
            FrameLayout cell = cell(kit, i);
            View[] parts = (View[]) cell.getTag();
            icons[i] = (ImageView) parts[0];
            labels[i] = (TextView) parts[1];
            badges[i] = parts[2];
            int index = i;
            cell.setOnClickListener(v -> {
                if (route.equals(reader.destination)) reader.toTop();
                else if (tab(reader.destination) == index && index < 3) app.navigate(route);
                else reader.openSection(route);
            });
            footer.addView(cell, new LinearLayout.LayoutParams(0, kit.dp(app.getResources().getConfiguration().fontScale > 1.15f ? 64 : 58), 1));
        }
    }

    /** One tab: its icon above its name, with a dot for something new. */
    private FrameLayout cell(Kit kit, int i) {
        FrameLayout cell = new FrameLayout(app) {
            private final android.graphics.Paint paint = new android.graphics.Paint();
            @Override protected void dispatchDraw(android.graphics.Canvas canvas) {
                super.dispatchDraw(canvas);
                if (!isSelected()) return;
                paint.setColor(kit.p.accent);
                canvas.drawRect(getWidth() * .26f, 0, getWidth() * .74f, kit.dp(2), paint);
            }
        };
        cell.setWillNotDraw(false);
        cell.setBackground(kit.touch(null, 0));
        LinearLayout stack = kit.column();
        stack.setGravity(Gravity.CENTER);
        ImageView icon = kit.glyph(ICONS[i], kit.p.muted, 22);
        stack.addView(icon, kit.dp(22), kit.dp(22));
        TextView label = kit.capped(kit.text(NAMES[i], 11, 500, kit.p.muted), 11, 1.3f);
        label.setPadding(0, kit.dp(3), 0, 0);
        Kit.clamp(label, 1);
        cell.setMinimumHeight(kit.dp(56));
        // The label sits beside the stack so its parent is the tab itself.
        stack.setPadding(0, 0, 0, kit.dp(15));
        cell.addView(stack, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        cell.addView(label, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM));
        ((FrameLayout.LayoutParams) label.getLayoutParams()).bottomMargin = kit.dp(7);
        View dot = new View(app);
        dot.setBackground(kit.shape(kit.p.red, 3));
        dot.setVisibility(View.GONE);
        FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(kit.dp(9), kit.dp(9), Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        corner.leftMargin = kit.dp(12);
        corner.topMargin = kit.dp(9);
        cell.addView(dot, corner);
        cell.setContentDescription(NAMES[i]);
        Kit.role(cell, android.widget.Button.class);
        cell.setTag(new View[]{icon, label, dot});
        return cell;
    }

    /** The same five tabs under a page that lies above the reader. A tap closes that page first. */
    LinearLayout copy() {
        Kit kit = reader.kit;
        LinearLayout row = kit.row();
        row.setBackground(footer.getBackground().getConstantState().newDrawable());
        for (int i = 0; i < 5; i++) {
            FrameLayout cell = cell(kit, i);
            View[] parts = (View[]) cell.getTag();
            View live = (View) labels[i].getParent();
            if (live.isSelected()) {
                cell.setSelected(true);
                ((TextView) parts[1]).setTextColor(kit.p.accent);
                ((TextView) parts[1]).setTypeface(kit.face(700));
                Glyph glyph = (Glyph) ((ImageView) parts[0]).getDrawable();
                glyph.color(kit.p.accent);
                glyph.fill(Palette.fade(kit.p.accent, .16f));
            }
            parts[2].setVisibility(badges[i].getVisibility());
            cell.setContentDescription(live.getContentDescription());
            cell.setOnClickListener(v -> { Panel.closeAll(); live.performClick(); });
            row.addView(cell, new LinearLayout.LayoutParams(0, live.getLayoutParams().height, 1));
        }
        return row;
    }
}
