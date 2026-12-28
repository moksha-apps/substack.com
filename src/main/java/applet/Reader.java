package applet;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ClickableSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.BackgroundColorSpan;
import android.text.method.LinkMovementMethod;
import android.os.Bundle;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import computer.nirvana.moksha.runtime.MokshaSettings;
import computer.nirvana.moksha.runtime.WebsiteSheet;
import org.json.JSONArray;
import org.json.JSONObject;

final class Reader {
    private static final String[] THEMES = {"Moksha theme", "Classic Light", "Classic Dark"};
    private int theme;
    private boolean warm;
    private static final String[] SECTIONS = {"Subscriptions", "Saved on Substack", "Podcasts", "Explore", "Chat", "Activity", "Settings"};
    private static final String[] PATHS = {"/inbox", "/inbox/saved", "/inbox/podcasts", "/explore", "/chat", "/activity", "/settings"};
    final Artwork artwork = new Artwork();
    private final MainActivity app;
    private final SharedPreferences prefs;
    final LinearLayout screen;
    private final LinearLayout header, footer;
    private final FrameLayout content;
    private final HorizontalScrollView filters;
    private String destination = "/";
    private static final String[] PODCAST_NAMES = {"For You", "Latest", "Saved", "History"};
    private static final String[] PODCAST_ROUTES = {"/inbox/podcasts", "/inbox/podcasts/latest",
        "/inbox/podcasts/saved", "/inbox/podcasts/history"};
    private static final String[] INBOX_NAMES = {"All", "Listen", "Paid", "Saved", "History"};
    private static final String[] INBOX_ROUTES = {"/inbox", "/inbox/media", "/inbox/paid", "/inbox/saved", "/inbox/history"};
    private final int slot;
    int ink, muted;
    private int surface, size;
    private int density, widthDp, heightDp;
    private float fontScale;
    private String lastMessage;
    private boolean lastRetry;
    int accent;
    int paper;
    private boolean article, note, confirmed;
    private JSONObject page;
    private JSONArray visibleRows;
    private static final class Filters {
        final String query, category;
        final boolean newest;
        Filters(String query, String category, boolean newest) {
            this.query = query;
            this.category = category;
            this.newest = newest;
        }
    }
    private final java.util.LinkedHashMap<String,Filters> previous = new java.util.LinkedHashMap<>();
    private final RecentSearches recent = new RecentSearches();
    private String localQuery = "", category = "All";
    private boolean newest;
    private JSONObject pendingHome;
    private LinearLayout noticeLine;
    private final Runnable removeNotice = () -> hideNotice();

    private void hideNotice() {
        if (noticeLine == null) return;
        noticeLine.removeCallbacks(removeNotice);
        content.removeView(noticeLine);
        noticeLine = null;
    }

    private void filterRows() {
        JSONArray source = rows();
        if (source != null && note && newest) {
            java.util.List<JSONObject> replies = new java.util.ArrayList<>();
            visibleRows = new JSONArray();
            for (int i=0; i<source.length(); i++) {
                JSONObject block = source.optJSONObject(i);
                if ("reply".equals(block.optString("kind"))) replies.add(block);
                else visibleRows.put(block);
            }
            newestThreadsFirst(replies);
            for (JSONObject reply : replies) visibleRows.put(reply);
            return;
        }
        boolean inInbox = inbox(), home = destination.equals("/");
        String query = localQuery.toLowerCase(java.util.Locale.ROOT);
        if (source == null || article || !inInbox && !home && query.isEmpty() && "All".equals(category) && !newest) {
            visibleRows = source;
            return;
        }
        java.util.ArrayList<JSONObject> matches = new java.util.ArrayList<>();
        for (int i=0; i<source.length(); i++) {
            JSONObject row = source.optJSONObject(i);
            if (inInbox || home) {
                String link = Shelf.link(row);
                if (inInbox && archived.contains(link) != category.equals("Archived here")) continue;
                if (home && hidden.contains(link) != category.equals("Hidden here")) continue;
                if (category.equals("Unread here") && readHere.contains(link)) continue;
            }
            if (!query.isEmpty()) {
                String value = row.optString("author") + " " + row.optString("title") + " " + row.optString("text");
                if (row.has("others")) value += " " + row.optString("others");
                if (!value.toLowerCase(java.util.Locale.ROOT).contains(query)) continue;
            }
            boolean include = switch (category) {
                case "All", "Archived here", "Unread here", "Hidden here" -> true;
                case "Notes" -> row.optString("kind").equals("note");
                case "Posts" -> row.optString("kind").equals("post");
                case "Unread" -> row.optBoolean("unread");
                default -> row.optString("category").equals(category);
            };
            if (include) matches.add(row);
        }
        if (newest) {
            String time = destination.equals("/inbox/history") ? "readAt" : "stamp";
            matches.sort((a,b) -> Long.compare(b.optLong(time),a.optLong(time)));
        }
        if (newest && destination.equals("/activity"))
            matches.sort((a,b) -> Boolean.compare(b.optBoolean("unread"),a.optBoolean("unread")));
        visibleRows = new JSONArray(matches);
    }

    private void refreshFilter() {
        if (page == null || adapter == null) return;
        if (!MainActivity.sensitive(destination)) {
            previous.remove(destination);
            previous.put(destination,new Filters(localQuery,category,newest));
            if (previous.size()>25) previous.remove(previous.keySet().iterator().next());
        }
        if (pendingHome != null) {
            page = pendingHome;
            pendingHome = null;
            hideNotice();
        }
        filterRows();
        adapter.notifyDataSetChanged();
        list.setSelection(0);
        filterBar();
        more.setText(continuation(page));
    }

    private void filterLoaded() {
        EditText query = ArticleDraft.draftField(app, "Search loaded items", 120);
        query.setSingleLine();
        query.setText(localQuery);
        query.setSelectAllOnFocus(true);
        contents = readerDialog().setTitle("Search " + sectionName()).setView(query)
            .setPositiveButton("Apply",(d,i) -> {
                localQuery = query.getText().toString().trim();
                refreshFilter();
            }).setNeutralButton("Clear",(d,i) -> { localQuery = ""; refreshFilter(); })
            .setNegativeButton("Cancel",null).show();
    }

    private void localTabs(LinearLayout strip, String... labels) {
        for (String label : labels) {
            Button tab = button(label, () -> {
                if (label.equals(category)) return;
                rememberAnchor();
                category = label;
                refreshFilter();
                resolveAnchor(destination);
                restoreListPosition();
            });
            if (inbox() && label.equals("All")) tab.setText("All here");
            selection(tab,category.equals(label));
            strip.addView(tab);
        }
    }
    private ListView list;
    private AlertDialog discussion, contents;
    private Runnable flushReply;
    private BaseAdapter commentAdapter;
    private TextView commentStatus;
    private BaseAdapter adapter;
    private Button more;
    private final ProgressBar progress;
    private int pendingPosition, pendingOffset;
    private boolean scrolling;
    private int position, offset;
    // Keep a bounded in-memory history. Never put story text or targets into saved state.
    private static final class Anchor {
        final int index, top, occurrence;
        final String target;
        Anchor(int index, int top, String target, int occurrence) {
            this.index = index;
            this.top = top;
            this.target = target;
            this.occurrence = occurrence;
        }
    }
    private SharedPreferences markStore;
    private ReadingMarks readHere, archived, hidden;
    private EpisodeProgress episodeProgress;
    private boolean progressChanged;
    private long lastProgressWrite;

    private boolean inbox() {
        return java.util.Arrays.asList(INBOX_ROUTES).contains(destination);
    }

    private void loadMarks(String owner) {
        markStore = app.getSharedPreferences("reading-marks-" + owner,android.content.Context.MODE_PRIVATE);
        readHere = new ReadingMarks(markStore.getString("read",""));
        archived = new ReadingMarks(markStore.getString("archive",""));
        hidden = new ReadingMarks(markStore.getString("hidden",""));
        episodeProgress = new EpisodeProgress(markStore.getString("episodes",""));
        progressChanged = false;
        lastProgressWrite = 0;
    }

    void recordProgress(String owner, String route, String previousKey, JSONObject state) {
        if (page == null || !route.equals(page.optString("path")) || !anchorOwner.equals(owner)) return;
        if (episodeProgress.observe(route, previousKey, state.optString("key"), state.optString("endedKey"),
                state.optInt("elapsed",-1), state.optInt("duration",-1))) progressChanged = true;
        if (state.optBoolean("paused") || !state.optString("endedKey").isEmpty() ||
                android.os.SystemClock.elapsedRealtime() - lastProgressWrite >= 15000) saveProgress();
    }

    void saveProgress() {
        if (!progressChanged) return;
        markStore.edit().putString("episodes",episodeProgress.snapshot()).apply();
        lastProgressWrite = android.os.SystemClock.elapsedRealtime();
        progressChanged = false;
    }

    private void updateMarks(ReadingMarks marks, java.util.Collection<String> links, boolean add, String feedback) {
        if (page == null || markStore == null) return;
        String key = marks == readHere ? "read" : marks == archived ? "archive" : "hidden";
        String before = marks.snapshot();
        marks.change(links,add);
        String after = marks.snapshot();
        if (before.equals(after)) return;
        markStore.edit().putString(key,after).apply();
        rememberAnchor();
        refreshFilter();
        resolveAnchor(destination);
        restoreListPosition();
        notice(feedback, "Undo", () -> {
            if (page == null || markStore == null || marks != readHere && marks != archived && marks != hidden) return;
            markStore.edit().putString(key,before).apply();
            loadMarks(anchorOwner);
            refreshFilter();
            resolveAnchor(destination);
            restoreListPosition();
        });
    }

    private void markLoadedRead() {
        if (!inbox() || visibleRows == null) return;
        java.util.List<String> links = new java.util.ArrayList<>();
        for (int i=0; i<visibleRows.length(); i++) {
            String link = Shelf.link(visibleRows.optJSONObject(i));
            if (Library.allowed(link) && !readHere.contains(link)) links.add(link);
        }
        if (links.isEmpty()) { Toast.makeText(app,"No new posts here",Toast.LENGTH_SHORT).show(); return; }
        contents = readerDialog().setTitle("Mark " + links.size() + " posts read here?")
            .setMessage("Only the loaded posts on this phone will change. Substack keeps its own read status.")
            .setPositiveButton("Mark read",(d,i) -> updateMarks(readHere,links,true,"Marked read on phone"))
            .setNegativeButton("Cancel",null).show();
    }

    private String anchorOwner;
    private final java.util.LinkedHashMap<String, Anchor> anchors = new java.util.LinkedHashMap<>();

    void verifyOwner(String owner) {
        if (anchorOwner != null && !anchorOwner.equals(owner)) {
            localQuery = "";
            newest = false;
            category = "All";
            recent.clear();
            previous.clear();
            anchors.clear();
            position = offset = articlePosition = articleOffset = 0;
            listPath = "";
        }
        if (!owner.equals(anchorOwner)) loadMarks(owner);
        anchorOwner = owner;
    }

    private String targetAt(int row) {
        JSONObject block = visibleRows.optJSONObject(row);
        if (block == null) return "";
        String target = block.optString("target");
        if (!target.isEmpty()) return target;
        if (!article) return "";
        // The same paragraph can move when the media strip arrives late.
        return block.optString("kind") + ":" + block.optString("text").hashCode();
    }

    private void rememberAnchor() {
        if (page == null || list == null || list.getChildCount() == 0 || pendingPosition >= 0) return;
        int index = list.getFirstVisiblePosition();
        int row = index - list.getHeaderViewsCount();
        String target = targetAt(row);
        int occurrence = 0;
        if (!target.isEmpty()) {
            for (int i = 0; i < row; i++) if (target.equals(targetAt(i))) occurrence++;
        }
        String key = page.optString("path") + "#" + category;
        anchors.remove(key);
        anchors.put(key, new Anchor(index, list.getChildAt(0).getTop(), target, occurrence));
        if (anchors.size() > 25) anchors.remove(anchors.keySet().iterator().next());
    }

    private void resolveAnchor(String path) {
        Anchor anchor = anchors.get(path + "#" + category);
        if (anchor == null) return;
        pendingPosition = anchor.index;
        pendingOffset = anchor.top;
        if (anchor.target.isEmpty()) return;
        int occurrence = 0;
        for (int i = 0; i < adapter.getCount(); i++) {
            if (anchor.target.equals(targetAt(i)) && occurrence++ == anchor.occurrence) {
                pendingPosition = i + list.getHeaderViewsCount();
                return;
            }
        }
    }
    private String listPath = "";
    private int articlePosition, articleOffset;
    private int spacing;
    private static final float[] LEADING = {1.15f, 1.32f, 1.5f};
    private static final String[] SPACING = {"Compact", "Regular", "Relaxed"};

    void savePosition(Bundle out) {
        capturePosition();
        out.putInt("position", position);
        out.putInt("offset", offset);
        out.putInt("articlePosition", articlePosition);
        out.putInt("articleOffset", articleOffset);
    }

    void restorePosition(Bundle saved, String parent) {
        position = saved.getInt("position");
        offset = saved.getInt("offset");
        articlePosition = saved.getInt("articlePosition");
        articleOffset = saved.getInt("articleOffset");
        listPath = parent;
    }

    void destination(String path) {
        if (!destination.equals(path)) {
            Filters saved = previous.get(path);
            localQuery = saved == null ? "" : saved.query;
            category = saved == null ? "All" : saved.category;
            newest = saved != null && saved.newest;
            articlePosition = articleOffset = 0;
            pendingPosition = -1;
        }
        destination = path;
        article = MainActivity.isDetail(path);
        note = article && path.contains("/note/");
        if (!article) { articlePosition = 0; articleOffset = 0; }
    }

    Reader(MainActivity activity, SharedPreferences settings) {
        app = activity;
        widthDp = app.getResources().getConfiguration().screenWidthDp;
        heightDp = app.getResources().getConfiguration().screenHeightDp;
        density = app.getResources().getConfiguration().densityDpi;
        fontScale = app.getResources().getConfiguration().fontScale;
        prefs = settings;
        slot = prefs.getInt("slot", 1);
        size = prefs.getInt("size", 19);
        spacing = prefs.getInt("spacing", 1);
        screen = column();
        screen.setKeepScreenOn(prefs.getBoolean("keepAwake", false));
        header = bar();
        content = new FrameLayout(app);
        footer = bar();
        filters = new HorizontalScrollView(app);
        filters.setHorizontalScrollBarEnabled(false);
        screen.addView(header, -1, -2);
        progress = new ProgressBar(app, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);
        progress.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        screen.addView(progress, -1, dp(2));
        screen.addView(filters, -1, -2);
        screen.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        screen.addView(footer, -1, -2);
        footer.setElevation(dp(5));
        ViewCompat.setOnApplyWindowInsetsListener(screen, (view, insets) -> {
            var edges = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(edges.left, edges.top, edges.right, edges.bottom);
            return insets;
        });
        palette(prefs.getString("theme", THEMES[0]));
        welcome();
    }

    // Keep dialogs open across rotations and resize their content in place.
    boolean refreshMetrics() {
        var config = app.getResources().getConfiguration();
        if (density == config.densityDpi && fontScale == config.fontScale &&
                widthDp == config.screenWidthDp && heightDp == config.screenHeightDp) return false;
        widthDp = config.screenWidthDp;
        heightDp = config.screenHeightDp;
        if (discussion != null && discussion.isShowing()) {
            ListView comments = discussion.findViewById(android.R.id.list);
            if (comments != null) {
                comments.getLayoutParams().height = app.getResources().getDisplayMetrics().heightPixels / 2;
                comments.requestLayout();
                if (commentAdapter != null) commentAdapter.notifyDataSetChanged();
            }
        }
        density = config.densityDpi;
        fontScale = config.fontScale;
        for (LinearLayout row : new LinearLayout[]{header, footer}) {
            row.setPadding(dp(8), dp(4), dp(8), dp(4));
        }
        var params = progress.getLayoutParams();
        params.height = dp(2);
        progress.setLayoutParams(params);
        if (page != null && (discussion != null || (contents != null && contents.isShowing()))) {
            if (adapter != null) adapter.notifyDataSetChanged();
        } else if (page != null) show(page);
        else if (lastMessage != null) message(lastMessage, lastRetry, confirmed);
        else reconnect();
        ViewCompat.requestApplyInsets(screen);
        return true;
    }

    private void palette(String name) {
        theme = switch (name) {
            case "Dark", "Classic Dark" -> 2;
            case "Light", "Classic Light" -> 1;
            default -> 0;
        };
        boolean dark = theme == 2;
        warm = theme == 0;
        paper = dark ? 0xff121212 : Color.WHITE;
        surface = dark ? 0xff202124 : warm ? 0xfffbf7ef : 0xfff5f5f5;
        ink = dark ? 0xfff5f5f5 : warm ? 0xff22100c : 0xff191c1b;
        muted = dark ? 0xffc4c7c5 : warm ? 0xff65585e : 0xff454746;
        accent = dark ? 0xffa8c7fa : warm ? 0xff5e1a14 : 0xff174ea6;
        header.setBackgroundColor(surface);
        screen.setBackgroundColor(paper);
        int separator = Color.argb(52,Color.red(ink),Color.green(ink),Color.blue(ink));
        android.graphics.drawable.LayerDrawable nav = new android.graphics.drawable.LayerDrawable(
            new android.graphics.drawable.Drawable[]{shape(surface,0),shape(separator,0)});
        nav.setLayerHeight(1,dp(1));
        nav.setLayerGravity(1,Gravity.TOP | Gravity.FILL_HORIZONTAL);
        footer.setBackground(nav);
        progress.setProgressTintList(android.content.res.ColorStateList.valueOf(accent));
        progress.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(surface));
        var bars = dark ? SystemBarStyle.dark(Color.TRANSPARENT) : SystemBarStyle.light(0, 0);
        EdgeToEdge.enable(app, bars, bars);
    }

    int dp(int value) { return Math.round(value * app.getResources().getDisplayMetrics().density); }
    LinearLayout column() {
        LinearLayout group = new LinearLayout(app);
        group.setOrientation(LinearLayout.VERTICAL);
        return group;
    }
    LinearLayout bar() {
        LinearLayout row = new LinearLayout(app);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), dp(4), dp(8), dp(4));
        return row;
    }
    Typeface draftFace(boolean bold) {
        if (warm) return Fonts.display(app, bold ? 700 : 400);
        return bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT;
    }

    TextView text(CharSequence value, int sp, int color, Typeface face) {
        TextView label = new TextView(app);
        label.setText(value);
        label.setTextSize(sp);
        label.setTextColor(color);
        if (warm) {
            if (face == Typeface.DEFAULT) face = Fonts.display(app, 400);
            else if (face == Typeface.DEFAULT_BOLD) face = Fonts.display(app, 700);
            else if (face == Typeface.MONOSPACE) face = Fonts.mono(app);
        }
        label.setTypeface(face);
        label.setIncludeFontPadding(false);
        return label;
    }
    View localPreview(DraftText.Article article) {
        return new ArticlePreview(app, this, article, size, LEADING[spacing], surface).view();
    }

    Button button(String title, Runnable action) {
        Button b = new Button(app, null, android.R.attr.borderlessButtonStyle);
        b.setText(title);
        b.setTextColor(accent);
        b.setTextSize(15);
        if (warm) b.setTypeface(Fonts.display(app, 500));
        b.setAllCaps(false);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinimumHeight(dp(48));
        b.setPadding(dp(10), dp(8), dp(10), dp(8));
        b.setOnClickListener(v -> action.run());
        return b;
    }
    private void selection(Button tab, boolean active) {
        tab.setSelected(active);
        if (!active) return;
        tab.setTypeface(warm ? Fonts.display(app, 700) : Typeface.DEFAULT_BOLD);
        tab.setTextColor(ink);
        GradientDrawable background = new GradientDrawable();
        background.setCornerRadius(dp(warm ? 3 : 15));
        background.setColor(surface);
        tab.setBackground(background);
    }

    private void addOrder(LinearLayout strip) {
        if (destination.equals("/inbox/history") && visibleRows != null) {
            boolean dated = false;
            for (int i=0; i<visibleRows.length(); i++) if (visibleRows.optJSONObject(i).optLong("readAt") > 0) {
                dated = true;
                break;
            }
            if (!dated) return;
        }
        Button order = button(newest ? "Newest first" : "Site order",() -> { newest = !newest; refreshFilter(); });
        selection(order,newest);
        strip.addView(order);
    }

    private void addPlayAll(LinearLayout strip) {
        if (visibleRows == null) return;
        java.util.List<String> links = new java.util.ArrayList<>();
        int total = 0, timed = 0;
        for (int i=0; i<visibleRows.length(); i++) {
            JSONObject row = visibleRows.optJSONObject(i);
            if (!"episode".equals(row.optString("kind"))) continue;
            links.add(Shelf.link(row));
            if (row.optInt("seconds") > 0) { total += row.optInt("seconds"); timed++; }
        }
        if (links.isEmpty()) return;
        String label = "Play all · " + links.size();
        if (total > 0) label += " · " + ((total+59)/60) + " min" + (timed < links.size() ? " known" : "");
        strip.addView(button(label,() -> playAll(links)));
    }

    void playAll(java.util.List<String> links) {
        if (page == null) return;
        contents = readerDialog().setTitle("Play audio in order?")
            .setMessage("Opening each episode may mark it read. Stay in the foreground. If the browser asks, tap Play on the site. Done stops the sequence.")
            .setNegativeButton("Cancel",null).setPositiveButton("Play all",(d,i) -> app.playAll(links)).show();
    }

    private void filterBar() {
        filters.removeAllViews();
        if (page != null && (MainActivity.sensitive(destination) || destination.equals("/") || MainActivity.isPodcastList(destination))) {
            filters.setVisibility(View.VISIBLE);
            LinearLayout strip = bar();
            filters.addView(strip);
            if (destination.equals("/chat")) localTabs(strip,"All","Direct","Subscriber","Unread");
            else if (destination.equals("/activity")) localTabs(strip,"All","Replies","Restacks","Likes","Followers");
            else if (destination.equals("/")) {
                strip.addView(button("For you / Following", () -> app.site(null, "Choose For you or Following in the Home feed selector")));
                localTabs(strip,"All","Notes","Posts","Hidden here");
            }
            if (MainActivity.isPodcastList(destination)) addPlayAll(strip);
            if (!destination.equals("/chat")) addOrder(strip);
            if (destination.equals("/chat")) {
                strip.addView(button("New message", () -> app.verifiedVisit(null,"Choose New message and check the recipient before sending")));
                strip.addView(button("Requests", () -> app.verifiedVisit(null,"Review requests in Chat if available")));
            }
            return;
        }
        if (page == null && !confirmed) { filters.setVisibility(View.GONE); return; }
        if (MainActivity.isProfile(destination)) {
            filters.setVisibility(View.VISIBLE);
            LinearLayout tabs = bar();
            filters.addView(tabs);
            String base = "/" + destination.split("/")[1];
            for (String label : new String[]{"Activity", "Posts", "Reads", "Replies", "Likes"}) {
                String route = label.equals("Activity") ? base : base + "/" + label.toLowerCase(java.util.Locale.ROOT);
                Button tab = button(label, () -> { if (!destination.equals(route)) app.navigate(route); });
                selection(tab, destination.equals(route));
                tabs.addView(tab);
                if (label.equals("Posts") && app.canOpenProfileDrafts())
                    tabs.addView(button("Article drafts", () -> {
                        if (app.canOpenProfileDrafts()) app.writeArticle();
                    }));
                if (tab.isSelected()) tab.post(() -> filters.scrollTo(Math.max(0, tab.getLeft() - dp(24)), 0));
            }
            tabs.addView(button("Full profile", () -> app.site(destination)));
            return;
        }
        boolean search = destination.startsWith("/search/");
        boolean podcasts = java.util.Arrays.asList(PODCAST_ROUTES).contains(destination);
        if (!search && !podcasts && !java.util.Arrays.asList(INBOX_ROUTES).contains(destination)) {
            filters.setVisibility(View.GONE);
            return;
        }
        filters.setVisibility(View.VISIBLE);
        LinearLayout strip = bar();
        filters.addView(strip);

        if (!search && (page != null || confirmed)) strip.addView(button("On phone",() -> { if (app.shelf != null) app.shelf.browse(); }));
        String query = destination.split("[?]", 2)[0];
        String[] labels = search ? new String[]{"Top", "Posts", "Publications", "People", "Podcasts"} : podcasts ? PODCAST_NAMES : INBOX_NAMES;
        String[] routes = search ? new String[]{query, query + "?searching=all_posts", query + "?searching=publication",
            query + "?searching=profile", query + "?searching=podcast"} : podcasts ? PODCAST_ROUTES : INBOX_ROUTES;
        for (int i = 0; i < labels.length; i++) {
            String route = routes[i];
            Button tab = button(labels[i], () -> {
                if (!destination.equals(route)) app.navigate(route);
            });
            strip.addView(tab);
            if (search && i == 0 && destination.equals(query)) {
                tab.setOnClickListener(v -> {
                    if (category.equals("All")) return;
                    rememberAnchor();
                    category = "All";
                    refreshFilter();
                    resolveAnchor(destination);
                    restoreListPosition();
                });
                localTabs(strip,"Notes");
            }
            selection(tab, destination.equals(route) && !category.equals("Notes"));
            if (tab.isSelected()) tab.post(() -> filters.scrollTo(Math.max(0, tab.getLeft() - dp(24)), 0));
        }
        if (destination.equals("/inbox/media") || podcasts) addPlayAll(strip);
        if (inbox() && page != null) {
            localTabs(strip, "All", "Unread here", "Archived here");
            strip.addView(button("Mark read here",this::markLoadedRead));
        }
        if (!search || destination.contains("all_posts")) addOrder(strip);
        if (search && destination.contains("all_posts")) strip.addView(button("Filter",this::filterLoaded));
        if (!localQuery.isEmpty()) strip.addView(button("Clear filter", () -> { localQuery = ""; refreshFilter(); }));
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radius));
        return bg;
    }

    private View rule(LinearLayout parent) {
        View line = new View(app);
        line.setBackgroundColor(Color.argb(warm ? 30 : 42, Color.red(ink), Color.green(ink), Color.blue(ink)));
        parent.addView(line, new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));
        return line;
    }

    private ImageButton icon(String name, int color, Runnable tap) {
        ImageButton key = new ImageButton(app, null, android.R.attr.borderlessButtonStyle);
        key.setContentDescription(name);
        key.setImageDrawable(new Glyph(name, color, dp(24)));
        key.setMinimumWidth(dp(48));
        key.setMinimumHeight(dp(48));
        key.setPadding(dp(12),dp(12),dp(12),dp(12));
        key.setOnClickListener(view -> tap.run());
        return key;
    }

    private String sectionName() {
        if (destination.startsWith("/search/")) return "Search";
        if (destination.startsWith("/inbox/podcasts")) return "Podcasts";
        if (destination.startsWith("/inbox")) return "Inbox";
        if (MainActivity.isProfile(destination)) return page == null ? "Profile" : destination.split("/")[1];
        for (int i=0; i<PATHS.length; i++) if (PATHS[i].equals(destination)) return SECTIONS[i];
        return "Substack";
    }

    // An outside sheet can outlive the account proof for the page beneath it.
    // Only a public article can contribute its title and publication.
    WebsiteSheet outsideSheet() {
        String section = article ? note ? "Note" : "Article"
            : MainActivity.isProfile(destination) ? "Profile" : destination.equals("/") ? "Home" : sectionName();
        String title = "Substack".equals(section) ? section : "Substack · " + section;
        String detail = "Separate session · Reader in Page options";
        if (article && !note && page != null) {
            Publication source = Publication.from(page.optString("source"));
            if (source != null && !page.optString("offlineText").isBlank()) {
                detail = source.host + " · Separate session";
                String headline = "";
                for (int i = 0; i < rows().length(); i++) {
                    JSONObject row = rows().optJSONObject(i);
                    if ("title".equals(row.optString("kind"))) { headline = row.optString("text"); break; }
                }
                title = source.returnTitle(headline);
            }
        }
        return new WebsiteSheet(title,detail,paper,accent);
    }

    private void bars() {
        filterBar();
        header.removeAllViews();
        footer.removeAllViews();
        boolean back = article || MainActivity.isProfile(destination) || MainActivity.isPodcastList(destination);
        if (back) header.addView(icon("Back", ink, app::back));
        if (destination.equals("/") && page != null) {
            ImageView mark = new ImageView(app);
            mark.setImageDrawable(new Glyph("brand", 0xffff6719, dp(24)));
            mark.setPadding(dp(6),0,0,0);
            header.addView(mark,dp(34),dp(48));
        }
        TextView title = text(article ? "" : sectionName(), 24, ink, Typeface.DEFAULT_BOLD);
        title.setLetterSpacing(-.035f);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setPadding(dp(5), 0, 0, 0);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        if (article && page != null) {
            Button save = button("Save", () -> saveStory(false));
            save.setOnLongClickListener(v -> { saveStory(true); return true; });
            header.addView(save);
        }
        if (article && !note && page != null) header.addView(icon("Comments", ink, this::comments));
        if (article && page != null) {
            Button type = button("Aa", this::appearance);
            type.setContentDescription("Reading & appearance");
            type.setTextColor(ink);
            type.setTextSize(19);
            type.setMinimumWidth(dp(48));
            header.addView(type);
        } else if (page != null && (MainActivity.sensitive(destination) || destination.startsWith("/inbox")
                || destination.equals("/settings") || MainActivity.isProfile(destination))) {
            header.addView(icon("Search", ink, this::filterLoaded));
        } else if (page != null || confirmed) header.addView(icon("Search", ink, this::search));
        if (page != null && !article) {
            ImageButton create = icon("Note", accent, this::create);
            create.setContentDescription("Create");
            header.addView(create);
        }
        header.addView(icon("Menu", ink, this::menu));
        if (!confirmed && page == null) {
            Button gear = MokshaSettings.gear(app);
            gear.setTextColor(ink);
            header.addView(gear,dp(48),dp(48));
        }
        footer.setVisibility(article || (!confirmed && page == null) ? View.GONE : View.VISIBLE);
        progress.setVisibility(article && !note && page != null ? View.VISIBLE : View.GONE);
        if (article) return;
        String[] names = {"Home", "Inbox", "Podcasts", "Chat", "Activity"};
        String[] paths = {"/", "/inbox", "/inbox/podcasts", "/chat", "/activity"};
        for (int i = 0; i < names.length; i++) {
            String route = paths[i];
            boolean active = route.equals(destination) || route.equals("/inbox/podcasts") && destination.startsWith("/inbox/podcasts/")
                || route.equals("/inbox") && destination.startsWith("/inbox/") && !destination.startsWith("/inbox/podcasts");
            Button tab = button(names[i], () -> openSection(route));
            if (route.equals("/activity") && page != null && page.optBoolean("activityBadge")) {
                tab.setText("Activity •");
                tab.setContentDescription("Activity, unread notifications");
            }
            tab.setSelected(active);
            tab.setTextColor(active ? ink : muted);
            tab.setTextSize(12);
            tab.setTypeface(warm ? Fonts.display(app, active ? 700 : 400) : active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            tab.setCompoundDrawables(null, new Glyph(names[i], active ? accent : muted, dp(22)), null, null);
            tab.setCompoundDrawablePadding(dp(3));
            tab.setPadding(0,dp(5),0,dp(3));
            footer.addView(tab, new LinearLayout.LayoutParams(0,-2,1));
        }
    }

    // Dialogs own separate windows, even when the activity already protects its content.
    AlertDialog.Builder readerDialog() {
        return new AlertDialog.Builder(app, theme == 2 ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert) {
            @Override public AlertDialog create() {
                AlertDialog dialog = super.create();
                dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
                return dialog;
            }
        };
    }

    void confirmReadLink(String route) {
        String original = destination;
        if (page == null) return;
        contents = readerDialog().setTitle("Open this link on Substack?")
            .setMessage("Substack may mark items read when this page loads.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Open", (dialog, which) -> {
                if (page != null && original.equals(destination)) app.site(route);
            }).show();
    }

    void openSection(String route) {
        if (!MainActivity.sensitive(route)) { app.navigate(route); return; }
        String original = destination;
        contents = readerDialog().setTitle(route.equals("/chat") ? "Open Chat?" : "Open Activity?")
            .setMessage("Substack may mark items read when this page loads.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Open", (dialog, which) -> {
                if (original.equals(destination)) app.openConfirmed(route);
            }).show();
    }

    private void capturePosition() {
        rememberAnchor();
        if (list == null || list.getChildCount() == 0) return;
        if (article) {
            articlePosition = list.getFirstVisiblePosition();
            articleOffset = list.getChildAt(0).getTop();
        } else {
            position = list.getFirstVisiblePosition();
            offset = list.getChildAt(0).getTop();
        }
    }

    JSONArray rows() { return page == null ? null : page.optJSONArray("rows"); }

    void notice(String message, String action, Runnable tap) {
        hideNotice();
        LinearLayout line = noticeLine = bar();
        line.setBackgroundColor(surface);
        line.addView(text(message,15,ink,Typeface.DEFAULT),new LinearLayout.LayoutParams(0,-2,1));
        line.addView(button(action,() -> { hideNotice(); tap.run(); }));
        content.addView(line,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
        if (pendingHome == null || !action.equals("Show")) line.postDelayed(removeNotice,5000);
    }

    private void saveStory(boolean choose) {
        if (app.shelf == null || page == null) return;
        StringBuilder excerpt = new StringBuilder();
        String author = "";
        for (int i=0;i<rows().length() && excerpt.length()<4000;i++) {
            JSONObject row = rows().optJSONObject(i);
            String kind = row.optString("kind");
            if (kind.equals("byline")) author = row.optString("author");
            if (kind.equals("actions")) break;
            if (!kind.equals("player") && !kind.equals("embed") && !row.optString("text").isEmpty())
                excerpt.append(row.optString("text")).append('\n');
        }
        String copy = excerpt.toString().trim();
        app.shelf.save(new Library.Item("https://substack.com" + destination,author,
            copy.substring(0, Math.min(copy.length(),4000)), System.currentTimeMillis()),choose);
    }

    void clear() {
        capturePosition();
        if (flushReply != null) flushReply.run();
        flushReply = null;
        if (contents != null) contents.dismiss();
        contents = null;
        searchPhrase = "";
        matchRow = matchOffset = -1;
        if (discussion != null) discussion.dismiss();
        discussion = null;
        commentAdapter = null;
        orderedComments.clear();
        commentStatus = null;
        if (list != null) list.setAdapter(null);
        list = null;
        scrolling = false;
        adapter = null;
        more = null;
        page = null;
        pendingHome = null;
        hideNotice();
        visibleRows = null;
        confirmed = false;
        content.removeAllViews();
    }

    boolean hasRows() { return page != null || confirmed; }

    boolean waitingForFirstPage() { return "Opening Substack…".equals(lastMessage); }

    void message(String status, boolean retry) {
        message(status, retry, false);
    }

    void message(String status, boolean retry, boolean verified) {
        if ("Welcome".equals(status)) { welcome(); return; }
        clear();
        lastMessage = status;
        lastRetry = retry;
        confirmed = verified;
        bars();
        LinearLayout box = column();
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(dp(26), dp(16), dp(26), dp(16));
        if (!retry) {
            ProgressBar spinner = new ProgressBar(app);
            spinner.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(accent));
            box.addView(spinner,dp(30),dp(30));
        } else if (!verified) box.addView(text("Profile " + slot, 14, muted, Typeface.DEFAULT_BOLD));
        TextView prompt = text(status, retry ? 23 : 18, ink, retry ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        prompt.setPadding(0, dp(12), 0, dp(20));
        box.addView(prompt);
        Button login = button("Sign in on Substack", () -> app.site("/sign-in"));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(accent);
        shape.setCornerRadius(dp(14));
        login.setBackground(shape);
        login.setTextColor(paper);
        if (!confirmed && retry) {
            box.addView(login);
            box.addView(button("Explore on Substack", () -> app.site("/explore")));
        }
        if (retry) box.addView(button("Open website", () -> app.site(null)));
        if (retry) box.addView(button("Reload", () -> {
            if (MainActivity.sensitive(destination)) openSection(destination); else app.reload();
        }));
        ScrollView scroll = new ScrollView(app);
        scroll.setFillViewport(true);
        scroll.addView(box);
        content.addView(scroll);
    }

    void welcome() {
        clear();
        destination("/");
        lastMessage = "Welcome";
        bars();
        content.addView(new WelcomeView(app,warm,paper,surface,ink,muted,accent,
            () -> app.startVisit("/sign-in"), () -> app.startVisit("/explore")));
    }

    boolean showingWelcome() { return "Welcome".equals(lastMessage) && content.getChildCount() > 0; }

    void reconnect() {
        clear();
        destination("/");
        bars();
        lastMessage = null;
        content.addView(button("Reader disconnected · Reconnect", app::recreate), new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
    }

    void expansion(boolean pending) {
        if (more == null) return;
        more.setEnabled(!pending);
        more.setText(pending ? "Loading more…" : "Retry loading more");
    }

    private String continuation(JSONObject data) {
        if (visibleRows != null && visibleRows.length() == 0)
            return data.optBoolean("more") ? "No matches yet · Load more" : "No matches here · Check on Substack";
        if (data.optBoolean("truncated")) return "Shortened for this view · Continue on Substack";
        if (data.optBoolean("more")) return "Show more";
        return data.optBoolean("overflow") ? "Continue on Substack" : "View on Substack";
    }

    void show(JSONObject data) {
        JSONArray rows = data.optJSONArray("rows");
        if (rows == null || rows.length() == 0) {
            String empty = data.optString("empty");
            if (empty.isEmpty() && !hasRows()) return;
            message(empty.isEmpty() ? "No readable items yet" : empty, true, true);
            return;
        }
        String path = data.optString("path");
        boolean same = page != null && path.equals(page.optString("path"));
        if (same && data != page) {
            if (path.equals("/") && (scrolling || list.canScrollVertically(-1))
                    && !rows.optJSONObject(0).optString("target").equals(rows().optJSONObject(0).optString("target"))) {
                pendingHome = data;
                notice("New items available","Show",() -> {
                    if (pendingHome == null || list == null) return;
                    JSONObject replacement = pendingHome;
                    pendingHome = null;
                    list.setSelection(0);
                    scrolling = false;
                    page = replacement;
                    filterRows();
                    adapter.notifyDataSetChanged();
                    more.setText(continuation(page));
                });
                return;
            }
            if (pendingHome != null) hideNotice();
            pendingHome = null;
            if (matchRow >= 0) relocateMatch(page.optJSONArray("rows"), rows);
            boolean restore = !scrolling && list.getChildCount() > 0;
            if (restore) rememberAnchor();
            boolean badgeChanged = page.optBoolean("activityBadge") != data.optBoolean("activityBadge");
            page = data;
            filterRows();
            if (badgeChanged && !article) bars();
            else if (path.equals("/inbox/media") || path.equals("/inbox/history") || path.startsWith("/inbox/podcasts")) filterBar();
            if (restore) resolveAnchor(path);
            more.setEnabled(true);
            more.setText(continuation(data));
            app.restoreExpansion();
            adapter.notifyDataSetChanged();
            if (commentAdapter != null) updateComments();
            restoreListPosition();
            return;
        }
        int first = same ? list.getFirstVisiblePosition() : 0;
        int top = same && list.getChildCount() > 0 ? list.getChildAt(0).getTop() : 0;
        // Preserve Find only on a redraw of this very page. Account loss calls clear directly.
        String phrase = same ? searchPhrase : "";
        int row = matchRow, offsetInRow = matchOffset;
        clear();
        if (!phrase.isEmpty()) {
            searchPhrase = phrase;
            matchRow = row;
            matchOffset = offsetInRow;
        }
        page = data;
        lastMessage = null;
        article = MainActivity.isDetail(path);
        note = article && path.contains("/note/");
        filterRows();
        if (article && !same) { first = articlePosition; top = articleOffset; }
        if (!article && !same && path.equals(listPath)) { first = position; top = offset; }
        if (!article) listPath = path;
        bars();
        list = new ListView(app);
        list.setItemsCanFocus(true);
        list.setDivider(new android.graphics.drawable.ColorDrawable(Color.argb(40,Color.red(ink),Color.green(ink),Color.blue(ink))));
        list.setDividerHeight(article ? 0 : dp(1));
        list.setVerticalScrollBarEnabled(false);
        list.setCacheColorHint(Color.TRANSPARENT);
        if (path.startsWith("/search/")) {
            String query = Uri.decode(path.split("[?]",2)[0].substring("/search/".length()));
            TextView section = text(query, 20, ink, Typeface.DEFAULT_BOLD);
            section.setMaxLines(2);
            section.setEllipsize(android.text.TextUtils.TruncateAt.END);
            ViewCompat.setAccessibilityHeading(section,true);
            section.setPadding(dp(20), dp(8), dp(20), dp(8));
            list.addHeaderView(section, null, false);
        }
        more = button(continuation(data), () -> {
            if (page == null) return;
            if (page.optBoolean("more")) app.showMore();
            else app.site(null);
        });
        if (article) {
            more.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            more.setPadding(dp(20),dp(10),dp(20),dp(18));
        }
        app.restoreExpansion();
        if (!article) more.setPadding(dp(12),dp(10),dp(12),dp(26));
        list.addFooterView(more, null, false);
        adapter = new BaseAdapter() {
            private JSONArray rows() { return visibleRows; }
            public int getCount() { return rows().length(); }
            public Object getItem(int index) { return rows().optJSONObject(index); }
            public long getItemId(int index) { return index; }
            public View getView(int index, View convert, ViewGroup parent) {
                JSONObject row = rows().optJSONObject(index);
                return article ? paragraph(row, convert, index) : card(row, convert, index);
            }
        };
        list.setAdapter(adapter);
        content.addView(list);
        pendingPosition = first;
        pendingOffset = top;
        resolveAnchor(path);
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            public void onScrollStateChanged(AbsListView view, int state) {
                if (view != list) return;
                scrolling = state != SCROLL_STATE_IDLE;
                if (state == SCROLL_STATE_TOUCH_SCROLL) pendingPosition = -1;
            }
            public void onScroll(AbsListView view, int first, int visible, int total) {
                if (view != list || !article || note || visible == 0) return;
                View firstChild = view.getChildAt(0);
                float fraction = firstChild == null ? 0 : -firstChild.getTop() / (float) Math.max(1, firstChild.getHeight());
                boolean scrollable = view.canScrollVertically(-1) || view.canScrollVertically(1);
                progress.setVisibility(scrollable ? View.VISIBLE : View.INVISIBLE);
                progress.setProgress(view.canScrollVertically(1)
                    ? Math.min(999, Math.round(1000 * (first + fraction) / Math.max(1, total - 1))) : 1000);
            }
        });
        restoreListPosition();
    }

    private void restoreListPosition() {
        if (pendingPosition < 0) return;
        if (pendingPosition > adapter.getCount()) {
            pendingPosition = -1;
            return;
        }
        list.setSelectionFromTop(pendingPosition, pendingOffset);
        pendingPosition = -1;
    }

    private static String historyDay(JSONObject row) {
        long time = row.optLong("readAt");
        return time > 0 ? java.text.DateFormat.getDateInstance().format(new java.util.Date(time)) : "";
    }

    private View card(JSONObject row, View convert, int index) {
        LinearLayout box = convert instanceof LinearLayout ? (LinearLayout) convert : column();
        box.removeAllViews();
        box.setAccessibilityDelegate(null);
        box.setOnLongClickListener(null);
        box.setLongClickable(false);
        box.setFocusable(true);
        android.util.TypedValue focus = new android.util.TypedValue();
        if (app.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, focus, true) && focus.resourceId != 0)
            box.setBackgroundResource(focus.resourceId);
        box.setPadding(dp(20), dp(10), dp(20), dp(12));
        if (destination.equals("/inbox/history")) {
            String day = historyDay(row);
            if (index == 0 || !day.equals(historyDay(visibleRows.optJSONObject(index-1)))) {
                TextView heading = text(day.isEmpty() ? "Read date unavailable" : day,19,ink,Typeface.DEFAULT_BOLD);
                heading.setPadding(0,dp(8),0,dp(8));
                ViewCompat.setAccessibilityHeading(heading,true);
                box.addView(heading);
            }
        }
        if ("accountLink".equals(row.optString("kind"))) {
            TextView subject = text(row.optString("title"), 17, ink, Typeface.DEFAULT_BOLD);
            subject.setLineSpacing(0,1.1f);
            subject.setPadding(0, dp(6), 0, dp(6));
            boolean unread = row.optBoolean("unread");
            if (destination.equals("/activity") && visibleRows.optJSONObject(0).optBoolean("unread")
                    && (index == 0 || visibleRows.optJSONObject(index-1).optBoolean("unread") != unread)) {
                TextView section = text(unread ? "New" : "Earlier",21,ink,Typeface.DEFAULT_BOLD);
                section.setPadding(0,dp(8),0,dp(12));
                ViewCompat.setAccessibilityHeading(section,true);
                box.addView(section);
            }
            if (unread) box.addView(text("Unread",13,accent,Typeface.DEFAULT_BOLD));
            String kind = row.optBoolean("mention") ? "Mention" : row.optString("category");
            JSONArray others = row.optJSONArray("others");
            if (others != null) kind = prefs.getBoolean("hideCounts",false)
                ? "Likes" : (1 + others.length()) + " like notifications";
            if (!row.optString("when").isEmpty()) kind += (kind.isEmpty() ? "" : " · ") + row.optString("when");
            if (!kind.isEmpty()) box.addView(text(kind,13,muted,Typeface.DEFAULT));
            box.addView(subject);
            if (others != null) {
                TextView details = text("",15,ink,Typeface.DEFAULT);
                StringBuilder lines = new StringBuilder();
                for (int i=0; i<others.length(); i++) lines.append(others.optString(i)).append('\n');
                details.setText(lines.toString().trim());
                details.setVisibility(View.GONE);
                Button expand = button("Show other likes",() -> {});
                expand.setOnClickListener(v -> {
                    boolean show = details.getVisibility() == View.GONE;
                    details.setVisibility(show ? View.VISIBLE : View.GONE);
                    expand.setText(show ? "Hide other likes" : "Show other likes");
                });
                box.addView(expand);
                box.addView(details);
            }
            String target = row.optString("target");
            String route = destination;
            if (route.equals("/chat") && MainActivity.chatThread(target))
                box.addView(button("Private message draft", () -> app.writeReply(target)));
            boolean articleLink = route.equals("/activity") && (MainActivity.isDetail(target) || MainActivity.isProfile(target));
            box.addView(text(articleLink ? "Open in reader" : "Review on Substack", 14, accent, Typeface.DEFAULT_BOLD));
            box.setOnClickListener(v -> {
                if (!route.equals(destination) || page == null) return;
                contents = readerDialog().setTitle(articleLink ? "Open in reader?" : "Continue on Substack?")
                    .setMessage(route.equals("/settings") ? "Review this section on the website. Changes require your action."
                        : "Opening this item may mark it read. Nothing will be sent automatically.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Continue", (dialog, which) -> {
                        if (!route.equals(destination) || page == null) return;
                        JSONArray rows = page.optJSONArray("rows");
                        for (int i = 0; i < rows.length(); i++) {
                            JSONObject live = rows.optJSONObject(i);
                            if (target.equals(live.optString("target")) && row.optString("title").equals(live.optString("title"))) {
                                app.openAccountLink(target, row.optString("title"));
                                return;
                            }
                        }
                    }).show();
            });
            return box;
        }
        if ("directory".equals(row.optString("kind"))) {
            LinearLayout heading = bar();
            heading.setPadding(0,dp(5),0,dp(5));
            String title = row.optString("title");
            if (!title.isBlank()) {
                TextView badge = text(title.substring(0,title.offsetByCodePoints(0,1)),20,accent,Typeface.SERIF);
                badge.setGravity(Gravity.CENTER);
                badge.setBackground(shape(surface,"profile".equals(row.optString("category")) ? 24 : 9));
                badge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                heading.addView(badge,dp(46),dp(46));
            }
            TextView headingText = text(title,19,ink,Typeface.DEFAULT_BOLD);
            headingText.setPadding(dp(12),0,0,0);
            heading.addView(headingText,new LinearLayout.LayoutParams(0,-2,1));
            box.addView(heading);
            String summary = row.optString("text");
            if (!summary.isEmpty()) {
                TextView description = text(summary, 16, muted, Typeface.DEFAULT);
                description.setLineSpacing(0, 1.18f);
                description.setPadding(0, dp(6), 0, dp(8));
                box.addView(description);
            }
            String label = "Open " + row.optString("category");
            if (row.optBoolean("external")) label += " · separate session";
            box.addView(text(label, 14, accent, Typeface.DEFAULT_BOLD));
            if ("publication".equals(row.optString("category"))) {
                Publication pub = Publication.from(row.optString("target"));
                if (pub != null) box.addView(button("Publication options",() -> publication(pub)));
            }
            box.setOnClickListener(v -> {
                String target = row.optString("target");
                if ("profile".equals(row.optString("category"))) app.navigate(android.net.Uri.parse(target).getPath());
                else if (MainActivity.isPodcastList(target)) app.navigate(target);
                else app.link(target);
            });
            return box;
        }
        boolean publication = "publication".equals(row.optString("kind"));
        boolean post = publication || "post".equals(row.optString("kind"));
        boolean reply = "reply".equals(row.optString("kind"));
        if (reply) {
            box.setPaddingRelative(dp(20 + row.optInt("depth") * 12), dp(10), dp(20), dp(12));
            String parent = row.optString("parent");
            if (!parent.isBlank()) box.addView(text("Reply to " + parent, 13, muted, Typeface.DEFAULT));
        }
        boolean episode = "episode".equals(row.optString("kind"));
        String author = row.optString("author");
        if (!author.isBlank()) {
            LinearLayout byline = bar();
            byline.setPadding(0,0,0,0);
            byline.addView(identity(row),new LinearLayout.LayoutParams(0,-2,1));
            if (!post && !episode && !reply) {
                ImageView discussion = new ImageView(app);
                discussion.setImageDrawable(new Glyph("Comments",muted,dp(18)));
                discussion.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                LinearLayout.LayoutParams cue = new LinearLayout.LayoutParams(dp(20),dp(24));
                cue.setMarginStart(dp(10));
                byline.addView(discussion,cue);
            }
            box.addView(byline);
        }
        if (inbox()) {
            java.util.List<String> metadata = new java.util.ArrayList<>();
            if (author.isBlank() && !row.optString("when").isBlank()) metadata.add(row.optString("when"));
            if (row.optBoolean("paid")) metadata.add("Paid");
            if (!row.optString("reading").isBlank()) metadata.add(row.optString("reading"));
            if (readHere.contains(Shelf.link(row))) metadata.add("Read on this phone");
            if (!metadata.isEmpty()) box.addView(text(String.join(" · ",metadata),13,muted,Typeface.DEFAULT));
        }
        String[] parts = row.optString("text").split("\\n+", 2);
        if (post || episode) {
            LinearLayout lead = bar();
            lead.setPadding(0,dp(6),0,dp(8));
            LinearLayout words = column();
            TextView title = text(parts[0], 22, ink, Typeface.create(Typeface.SERIF, Typeface.BOLD));
            title.setMaxLines(4);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            words.addView(title);
            if (parts.length > 1) {
                String detail = parts[1];
                if (inbox() && (row.optBoolean("paid") || !row.optString("reading").isEmpty())) {
                    java.util.List<String> lines = new java.util.ArrayList<>();
                    for (String line : detail.split("\n")) {
                        if (row.optBoolean("paid") && line.trim().matches("(?i)paid|paid subscribers only")) continue;
                        if (!line.trim().equals(row.optString("reading"))) lines.add(line);
                    }
                    detail = String.join("\n",lines);
                }
                TextView deck = text(detail, 15, muted, Typeface.DEFAULT);
                if (detail.isBlank()) deck.setVisibility(View.GONE);
                deck.setMaxLines(2);
                deck.setEllipsize(android.text.TextUtils.TruncateAt.END);
                deck.setPadding(0,dp(5),0,0);
                words.addView(deck);
            }
            lead.addView(words,new LinearLayout.LayoutParams(0,-2,1));
            if (!row.optString("src").isEmpty()) {
                ImageView art = picture(row, 10, dp(90));
                art.setScaleType(ImageView.ScaleType.CENTER_CROP);
                LinearLayout.LayoutParams thumbnail = new LinearLayout.LayoutParams(dp(90),dp(90));
                thumbnail.setMarginStart(dp(14));
                lead.addView(art,thumbnail);
            }
            box.addView(lead);
            if (episode && episodeProgress != null) {
                EpisodeProgress.Position mark = episodeProgress.get(row.optString("target"), row.optInt("seconds"));
                if (mark != null) {
                    box.addView(text(mark.label(), 13, muted, Typeface.DEFAULT));
                    ProgressBar heard = new ProgressBar(app, null, android.R.attr.progressBarStyleHorizontal);
                    heard.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                    heard.setProgressTintList(android.content.res.ColorStateList.valueOf(accent));
                    heard.setMax(mark.duration());
                    heard.setProgress(mark.ended() ? mark.duration() : mark.elapsed());
                    box.addView(heard, -1, dp(6));
                }
            }
        } else {
            TextView body = text(row.optString("text"), reply ? size : 17, ink, Typeface.DEFAULT);
            body.setLineSpacing(0, reply ? LEADING[spacing] : 1.16f);
            body.setPadding(0,dp(5),0,dp(12));
            box.addView(body);
            addArtwork(box,row);
        }
        if (!row.optString("article").isEmpty()) {
            Button attached = button(row.optString("articleTitle","Read article") + " · separate session",
                () -> app.link(row.optString("article")));
            attached.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            attached.setBackground(shape(surface,3));
            box.addView(attached,-1,-2);
        }
        if (row.optBoolean("poll"))
            box.addView(button("View poll",() -> app.navigate(row.optString("target"))));
        if (reply && !page.optBoolean("closed") && !row.optBoolean("closed"))
            box.addView(button("Draft reply",() -> app.writeReply(row.optString("target"))));
        if (!reply) {
            Button save = button("Save on phone", () -> {
                if (app.shelf != null) app.shelf.save(Shelf.item(row),false);
            });
            save.setOnLongClickListener(v -> {
                if (app.shelf != null) app.shelf.save(Shelf.item(row),true);
                return true;
            });
            LinearLayout actions = bar();
            actions.setPadding(0,0,0,0);
            actions.addView(save);
            if (episode) actions.addView(button("Queue", () -> {
                if (app.shelf != null) app.shelf.enqueue(row);
            }));
            actions.addView(button("Share", () -> shareUrl(Shelf.link(row))));
            actions.addView(icon("Menu",ink,() -> rowMenu(row)));
            box.addView(actions);
            box.setOnLongClickListener(v -> { rowMenu(row); return true; });
        }
        String action = publication ? "Open publication · separate session" : post ? "Read article" :
            episode ? "Open episode" : reply ? "Read reply" : "Open discussion";
        if (publication || reply || episode) box.addView(text(action,14,accent,Typeface.DEFAULT_BOLD));
        else {
            box.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View view, android.view.accessibility.AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(view,info);
                    info.addAction(new android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                        android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, action));
                }
            });
        }
        box.setOnClickListener(v -> {
            String target = row.optString("target");
            if (publication) app.link(target);
            else if (episode || post || reply || "note".equals(row.optString("kind"))) app.navigate(target); else app.site(target);
        });
        return box;
    }

    private View identity(JSONObject row) {
        String author = row.optString("author");
        LinearLayout team = bar();
        team.setPadding(0,0,0,0);
        team.setMinimumHeight(dp(48));
        String avatar = row.optString("avatar");
        View face;
        if (!avatar.isBlank()) {
            ImageView photo = new ImageView(app);
            photo.setScaleType(ImageView.ScaleType.CENTER_CROP);
            artwork.bind(photo, avatar, dp(40));
            face = photo;
        } else {
            String initial = author.isBlank() ? "•" : author.substring(0,author.offsetByCodePoints(0,1));
            TextView badge = text(initial,17,accent,Typeface.create(Typeface.SERIF,Typeface.BOLD));
            badge.setGravity(Gravity.CENTER);
            face = badge;
        }
        face.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        face.setBackground(shape(surface,20));
        face.setClipToOutline(true);
        team.addView(face,dp(36),dp(36));
        TextView label = text(author,15,ink,Typeface.DEFAULT_BOLD);
        label.setPadding(dp(10),0,dp(8),0);
        team.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        String time = row.optString("when");
        if (!time.isBlank()) {
            TextView age = text(time,13,muted,Typeface.DEFAULT);
            age.setMaxWidth(dp(92));
            age.setMaxLines(2);
            age.setEllipsize(android.text.TextUtils.TruncateAt.END);
            team.addView(age);
        }
        String path = row.optString("profile");
        if (MainActivity.isProfile(path) || path.matches("/profile/[0-9]+-[a-zA-Z0-9_-]+")) {
            boolean local = MainActivity.isProfile(path);
            team.setContentDescription((local ? "View profile · " : "View profile on Substack · ") + author + (time.isEmpty() ? "" : " · " + time));
            team.setFocusable(true);
            team.setOnClickListener(v -> { if (local) app.navigate(path); else app.site(path); });
        }
        return team;
    }

    private ImageView picture(JSONObject row, int radius, int edge) {
        ImageView view = new ImageView(app);
        view.setBackground(shape(surface,radius));
        view.setClipToOutline(true);
        view.setContentDescription(row.optString("alt"));
        artwork.bind(view,row.optString("src"),edge);
        return view;
    }

    private void addArtwork(LinearLayout box, JSONObject row) {
        String url = row.optString("src");
        if (url.isEmpty()) return;
        ImageView view = picture(row, article ? 3 : 12, 1280);
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        double ratio = Math.max(0.35, Math.min(1.4, row.optDouble("ratio", 0.58)));
        int width = Math.max(dp(160), screen.getWidth() - dp(40));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, (int) (width * ratio));
        params.bottomMargin = dp(10);
        view.setOnClickListener(v -> {
            if (view.getDrawable() instanceof android.graphics.drawable.BitmapDrawable drawable)
                previewImage(drawable.getBitmap(),"Photo preview");
            else Toast.makeText(app,"Image unavailable. Check the original on Substack.",Toast.LENGTH_SHORT).show();
        });
        if (view.getContentDescription() == null || view.getContentDescription().length() == 0)
            view.setContentDescription("Open photo");
        box.addView(view, params);
    }

    private void previewImage(android.graphics.Bitmap image, String title) {
        if (page == null) return;
        if (image == null) {
            Toast.makeText(app,"Select a shorter quote",Toast.LENGTH_SHORT).show();
            return;
        }
        ImageView preview = new ImageView(app);
        preview.setImageBitmap(image);
        preview.setAdjustViewBounds(true);
        preview.setMaxHeight(app.getResources().getDisplayMetrics().heightPixels * 2 / 3);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        contents = readerDialog().setTitle(title).setView(preview).setNegativeButton("Close",null)
            .setPositiveButton("Save PNG",(d,i) -> app.exportImage(image)).show();
    }

    private void quote(String value,String source) {
        if (value.length() > 1200 || value.isBlank()) {
            Toast.makeText(app,"Select up to 1,200 characters",Toast.LENGTH_SHORT).show();
            return;
        }
        app.prepareQuote(value,source,paper,ink,accent,image -> {
            if (contents == null || !contents.isShowing()) previewImage(image,"Quote preview");
        });
    }

    private View profile(JSONObject row) {
        String name = row.optString("author", "View Note");
        String path = row.optString("profile");
        Button open = button(name, () -> {
            if (MainActivity.isProfile(path)) app.navigate(path);
            else app.site(path.isEmpty() ? null : path);
        });
        open.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        open.setPadding(dp(2), 0, dp(2), 0);
        open.setContentDescription(path.isEmpty() ? name : "View profile · " + name);
        return open;
    }

    private View paragraph(JSONObject row, View convert, int index) {
        String kind = row.optString("kind");
        String value = row.optString("text");
        if (kind.equals("poll")) {
            LinearLayout poll = column();
            poll.setPadding(dp(20),dp(10),dp(20),dp(10));
            poll.addView(text(row.optBoolean("closed") ? "Poll closed" : "Poll",17,ink,Typeface.DEFAULT_BOLD));
            JSONArray options = row.optJSONArray("options");
            for (int i=0; options != null && i<options.length(); i++) {
                TextView choice = text(options.optString(i),16,ink,Typeface.DEFAULT);
                choice.setPadding(dp(12),dp(10),dp(12),dp(10));
                choice.setBackgroundColor(surface);
                poll.addView(choice);
            }
            poll.addView(button("Review poll on Substack",() -> app.verifiedVisit(null,"Review the poll and voting options on the original Note")));
            return poll;
        }
        if (kind.equals("player")) return button("Open " + value.toLowerCase(java.util.Locale.ROOT), app::playMedia);
        if (kind.equals("reply")) return card(row, convert, index);
        if (kind.equals("byline") || kind.equals("actions")) {
            LinearLayout box = column();
            box.setPadding(dp(20), 0, dp(20), dp(6));
            if (kind.equals("byline")) box.addView(row.optString("author").isBlank() ? profile(row) : identity(row));
            else {
                if (selectedComment("original") != null)
                    box.addView(button("Draft a reply", () -> app.writeReply("original")));
                else if (page.optBoolean("closed")) box.addView(text("Replies closed",15,muted,Typeface.DEFAULT));
                box.addView(button("Note options on Substack", () -> app.verifiedVisit(null,"Review available actions on the original Note")));
                box.addView(button(newest ? "Replies · newest first" : "Replies · site order", () -> {
                    rememberAnchor();
                    newest = !newest;
                    refreshFilter();
                    resolveAnchor(destination);
                    restoreListPosition();
                }));
            }
            return box;
        }
        if (kind.equals("hr")) {
            LinearLayout rule = column();
            rule.setPadding(dp(70), dp(18), dp(70), dp(18));
            View line = new View(app);
            line.setBackgroundColor(muted);
            rule.addView(line, -1, dp(1));
            return rule;
        }
        if (kind.equals("deck")) {
            TextView subtitle = text(value,Math.max(16,size - 1),muted,Typeface.DEFAULT);
            subtitle.setPadding(dp(21),0,dp(21),dp(12));
            subtitle.setLineSpacing(0,1.16f);
            return subtitle;
        }
        if (kind.equals("lead")) {
            LinearLayout hero = column();
            hero.setPadding(dp(20),dp(10),dp(20),0);
            addArtwork(hero,row);
            hero.setContentDescription(row.optString("alt") + " · View original on Substack");
            hero.setOnClickListener(v -> app.site(null));
            return hero;
        }
        if (kind.equals("embed")) {
            LinearLayout media = column();
            media.setPadding(dp(20), dp(8), dp(20), dp(8));
            addArtwork(media, row);
            media.addView(button(value, () -> app.site(null)));
            return media;
        }
        boolean heading = kind.equals("title") || kind.equals("heading");
        TextView label = convert instanceof TextView && !(convert instanceof Button) ? (TextView) convert : new TextView(app);
        label.setTextSize(size + (kind.equals("title") ? 12 : heading ? 5 : 0));
        label.setTypeface(note ? Typeface.DEFAULT : Typeface.SERIF, heading ? Typeface.BOLD : kind.equals("blockquote") ? Typeface.ITALIC : Typeface.NORMAL);
        label.setTextColor(kind.equals("blockquote") ? muted : ink);
        label.setLineSpacing(0, heading ? 1.1f : LEADING[spacing]);
        boolean caption = kind.equals("figcaption");
        boolean code = kind.equals("pre");
        label.setGravity(caption ? Gravity.CENTER_HORIZONTAL : Gravity.START);
        label.setBackgroundColor(code ? surface : Color.TRANSPARENT);
        ViewCompat.setAccessibilityHeading(label, heading);
        if (code || caption) {
            label.setTypeface(code ? Typeface.MONOSPACE : Typeface.DEFAULT);
            label.setTextSize(Math.max(14, size - 3));
            if (caption) label.setTextColor(muted);
        }
        int x = dp(kind.equals("blockquote") ? 36 : 21);
        int gap = Math.max(dp(8), Math.round(label.getTextSize() * .4f));
        label.setPadding(x, heading ? dp(kind.equals("title") ? 24 : 18) : gap, x, gap);
        label.setLetterSpacing(heading ? -.025f : 0f);
        label.setTextIsSelectable(true);
        label.setCustomSelectionActionModeCallback(new android.view.ActionMode.Callback() {
            public boolean onCreateActionMode(android.view.ActionMode mode, android.view.Menu menu) {
                menu.add(0, 1001, 0, "Share quote");
                menu.add(0, 1002, 1, "Save quote image");
                return true;
            }
            public boolean onPrepareActionMode(android.view.ActionMode mode, android.view.Menu menu) { return false; }
            public boolean onActionItemClicked(android.view.ActionMode mode, android.view.MenuItem item) {
                if ((item.getItemId() != 1001 && item.getItemId() != 1002) || page == null || !article) return false;
                int a = label.getSelectionStart(), b = label.getSelectionEnd();
                if (a < 0 || b < 0 || a == b) return false;
                String quote = label.getText().subSequence(Math.min(a,b),Math.max(a,b)).toString();
                mode.finish();
                if (item.getItemId() == 1002) quote(quote, "substack.com" + destination);
                else shareUrl("“" + quote + "”\nhttps://substack.com" + destination);
                return true;
            }
            public void onDestroyActionMode(android.view.ActionMode mode) {}
        });
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            label.setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE);
        }
        label.setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE);
        JSONArray rich = row.optJSONArray("rich");
        boolean links = false;
        boolean highlight = index == matchRow && matchOffset >= 0 && !searchPhrase.isEmpty() &&
            searchable(value).regionMatches(true, matchOffset, searchPhrase, 0, searchPhrase.length());
        if (!highlight && (rich == null || rich.length() == 0)) {
            label.setMovementMethod(android.text.method.ArrowKeyMovementMethod.getInstance());
            label.setText(value);
            return label;
        }
        SpannableString styled = new SpannableString(value);
        for (int i = 0; rich != null && i < rich.length(); i++) {
            JSONArray span = rich.optJSONArray(i);
            int start = span.optInt(1, -1), end = span.optInt(2, -1);
            if (start < 0 || end > value.length() || end <= start) continue;
            if ("A".equals(span.optString(0))) links = true;
            Object style = switch (span.optString(0)) {
                case "A" -> new ClickableSpan() {
                    @Override public void onClick(View view) { app.link(span.optString(3)); }
                };
                case "DEL", "S" -> new StrikethroughSpan();
                case "MARK" -> new BackgroundColorSpan(surface);
                case "CODE" -> new TypefaceSpan("monospace");
                case "EM", "I" -> new StyleSpan(Typeface.ITALIC);
                default -> new StyleSpan(Typeface.BOLD);
            };
            styled.setSpan(style, start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if (highlight) {
            int end = matchOffset + searchPhrase.length();
            styled.setSpan(new BackgroundColorSpan(0xffffdf72), matchOffset, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            styled.setSpan(new android.text.style.ForegroundColorSpan(Color.BLACK), matchOffset, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        label.setLinkTextColor(accent);
        label.setMovementMethod(links ? LinkMovementMethod.getInstance()
            : android.text.method.ArrowKeyMovementMethod.getInstance());
        label.setText(styled);
        return label;
    }

    boolean awaitingComments() {
        return discussion != null && page != null && !page.has("comments");
    }

    void commentsUnavailable() {
        if (commentStatus != null && commentAdapter.getCount() == 0 && !page.has("comments"))
            commentStatus.setText("Open Substack to check this discussion.");
    }

    private boolean discussionSettled;

    private boolean newestComments;
    private final java.util.ArrayList<JSONObject> orderedComments = new java.util.ArrayList<>();

    private static void newestThreadsFirst(java.util.List<JSONObject> rows) {
        java.util.ArrayList<java.util.ArrayList<JSONObject>> threads = new java.util.ArrayList<>();
        for (JSONObject row : rows) {
            if (threads.isEmpty() || row.optInt("depth") == 0) threads.add(new java.util.ArrayList<>());
            threads.get(threads.size() - 1).add(row);
        }
        threads.sort((a,b) -> Long.compare(b.get(0).optLong("stamp"), a.get(0).optLong("stamp")));
        rows.clear();
        for (var thread : threads) rows.addAll(thread);
    }

    private void updateComments() {
        orderedComments.clear();
        JSONArray source = page.optJSONArray("comments");
        if (source != null) {
            for (int i=0; i<source.length(); i++) orderedComments.add(source.optJSONObject(i));
            if (newestComments) newestThreadsFirst(orderedComments);
        }
        int count = commentAdapter.getCount();
        if (count > 0) commentStatus.setText(prefs.getBoolean("hideCounts",false)
            ? "Comments and replies" : "Showing " + count + " visible comments and replies");
        else if (page.has("comments")) commentStatus.setText(discussionSettled ? "No visible comments yet" : "Checking for visible comments…");
        commentAdapter.notifyDataSetChanged();
    }

    boolean editingReply() {
        return flushReply != null && contents != null && contents.isShowing();
    }

    JSONObject selectedComment(String id) {
        if (page == null) return null;
        boolean chat = destination.equals("/chat") && MainActivity.chatThread(id);
        if (chat || note && MainActivity.noteTarget(id) && !page.optBoolean("closed")) {
            JSONObject match = null;
            for (int i=0; i<rows().length(); i++) {
                JSONObject row = rows().optJSONObject(i);
                if (!id.equals(row.optString("target"))) continue;
                if (match != null || row.optBoolean("closed") ||
                        !(chat ? "accountLink" : "reply").equals(row.optString("kind"))) return null;
                match = row;
            }
            if (match == null) return null;
            try {
                return new JSONObject().put("id",id)
                    .put("author",chat ? match.optString("title") : match.optString("author","Note"))
                    .put("text",chat ? "Check the conversation on Substack before sending." : match.optString("text"));
            } catch (org.json.JSONException invalid) { return null; }
        }
        if (article && id.equals("original") && !page.optBoolean("closed")) {
            String author = "", excerpt = "";
            for (int i=0; i<rows().length(); i++) {
                JSONObject block = rows().optJSONObject(i);
                String kind = block.optString("kind");
                if ("byline".equals(kind)) author = block.optString("author");
                if (excerpt.isEmpty() && (kind.equals("title") || kind.equals("p") || kind.equals("item")))
                    excerpt = block.optString("text");
                if (kind.equals("actions")) break;
            }
            if (excerpt.isEmpty()) return null;
            try {
                return new JSONObject().put("id",id).put("author",author.isBlank() ? (note ? "Note" : "Article") : author)
                    .put("text", excerpt.substring(0,Math.min(300,excerpt.length())));
            } catch (org.json.JSONException invalid) { return null; }
        }
        if (discussion == null || page.optBoolean("closed")) return null;
        JSONArray rows = page.optJSONArray("comments");
        JSONObject found = null;
        for (int i = 0; rows != null && i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row != null && id.equals(row.optString("id"))) {
                if (found != null || row.optBoolean("closed")) return null;
                found = row;
            }
        }
        return found;
    }

    void composeReply(String id, android.content.SharedPreferences drafts, String key,
            java.util.concurrent.Executor worker, Runnable failed) {
        JSONObject row = selectedComment(id);
        if (row == null || (contents != null && contents.isShowing())) return;
        String author = row.optString("author", "Comment");
        String excerpt = row.optString("text");
        LinearLayout panel = column();
        panel.setBackgroundColor(paper);
        panel.setPadding(dp(20), dp(12), dp(20), dp(12));
        TextView context = text(author + "\n" + excerpt, 15, muted, Typeface.DEFAULT);
        context.setMaxLines(3);
        panel.addView(context);
        boolean chat = MainActivity.chatThread(id);
        EditText input = ArticleDraft.draftField(app, chat ? "Draft a message" : "Write a private reply draft", 5000);
        input.setTextColor(ink);
        input.setHintTextColor(muted);
        input.setMinLines(3);
        input.setMaxLines(7);
        input.setText(drafts.getString(key, ""));
        input.setSelection(input.length());
        panel.addView(input);
        TextView status = text(chat ? "Private draft on this phone. Opening Chat may mark messages read. Copy and send manually."
            : "Private draft on this device. Copy manually to reply on Substack.", 14, muted, Typeface.DEFAULT);
        panel.addView(status);
        AlertDialog editor = readerDialog().setTitle(chat ? "Private message draft" : "Private reply draft").setView(panel)
            .setNegativeButton("Close", null).setNeutralButton("Select text", null)
            .setPositiveButton("Review on site", null).create();
        contents = editor;
        // Capture the original store. A proof change dismisses the editor and cannot redirect a save.
        int[] revision = { 0 };
        boolean[] changed = { false };
        Runnable save = () -> {
            if (!changed[0]) return;
            changed[0] = false;
            String value = input.getText().toString();
            int version = revision[0];
            worker.execute(() -> {
                boolean saved = (value.isEmpty() ? drafts.edit().remove(key) : drafts.edit().putString(key, value)).commit();
                app.runOnUiThread(() -> {
                    if (revision[0] != version) return;
                    if (!editor.isShowing()) {
                        if (!saved) failed.run();
                        return;
                    }
                    changed[0] = !saved;
                    status.setText(saved ? "Saved privately on this device. Nothing sent."
                        : "Save failed. Copy the text before closing.");
                });
            });
        };
        input.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(android.text.Editable value) {
                revision[0]++;
                changed[0] = true;
                status.setText("Editing private draft…");
                input.removeCallbacks(save);
                input.postDelayed(save, 450);
            }
        });
        flushReply = save;
        editor.setOnDismissListener(d -> {
            input.removeCallbacks(save);
            if (flushReply == save) flushReply = null;
            save.run();
        });
        editor.setOnCancelListener(d -> save.run());
        editor.show();
        editor.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            input.requestFocus();
            input.selectAll();
        });
        editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            JSONObject live = selectedComment(id);
            if (live == null || !author.equals(live.optString("author", "Comment")) ||
                    !excerpt.equals(live.optString("text"))) {
                status.setText("The original changed. Close this draft and review the conversation.");
                return;
            }
            app.reviewReply(id, editor);
        });
    }

    private void comments() {
        if (page == null || discussion != null) return;
        LinearLayout panel = column();
        panel.setBackgroundColor(paper);
        commentStatus = text("Looking for comments…", 15, muted, Typeface.DEFAULT);
        commentStatus.setPadding(dp(16), dp(16), dp(16), dp(16));
        LinearLayout sort = bar();
        sort.addView(commentStatus,new LinearLayout.LayoutParams(0,-2,1));
        Button order = button(newestComments ? "Newest" : "Site order", () -> {});
        order.setOnClickListener(v -> {
            newestComments = !newestComments;
            order.setText(newestComments ? "Newest" : "Site order");
            updateComments();
        });
        sort.addView(order);
        panel.addView(sort);
        ListView comments = new ListView(app);
        comments.setId(android.R.id.list);
        comments.setItemsCanFocus(true);
        commentAdapter = new BaseAdapter() {
            public int getCount() { return orderedComments.size(); }
            public JSONObject getItem(int i) { return orderedComments.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View recycled, ViewGroup parent) {
                JSONObject row = getItem(i);
                LinearLayout box = recycled instanceof LinearLayout ? (LinearLayout) recycled : column();
                box.removeAllViews();
                box.setPadding(dp(16 + row.optInt("depth") * 12), dp(12), dp(16), dp(12));
                box.addView(identity(row));
                if (!row.optString("parent").isEmpty()) box.addView(text("Reply to " + row.optString("parent"),13,muted,Typeface.DEFAULT));
                TextView body = text(row.optString("text"), Math.max(16, size - 2), ink, Typeface.DEFAULT);
                body.setPadding(0, dp(5), 0, 0);
                body.setLineSpacing(0, LEADING[spacing]);
                body.setTextIsSelectable(true);
                box.addView(body);
                String id = row.optString("id");
                if (!page.optBoolean("closed") && !row.optBoolean("closed") && id.matches("comment-[0-9]{1,24}")) {
                    box.addView(button("Draft reply", () -> app.writeReply(id)));
                }
                return box;
            }
        };
        comments.setAdapter(commentAdapter);
        int available = app.getResources().getDisplayMetrics().heightPixels;
        panel.addView(comments, new LinearLayout.LayoutParams(-1, available / 2));
        if (selectedComment("original") != null)
            panel.addView(button("Draft a comment", () -> app.writeReply("original")));
        panel.addView(button("Review discussion on Substack", () -> app.verifiedVisit(null,"Check reply permissions and the parent comment")));
        AlertDialog opened = readerDialog().setView(panel).setNegativeButton("Close", null).create();
        discussionSettled = false;
        discussion = opened;
        opened.setOnDismissListener(d -> {
            comments.setAdapter(null);
            if (discussion == opened) { discussion = null; commentAdapter = null; commentStatus = null; }
        });
        opened.show();
        updateComments();
        if (!page.has("comments")) app.openComments();
        panel.postDelayed(() -> {
            if (discussion != opened) return;
            discussionSettled = true;
            if (commentAdapter.getCount() == 0 && page.has("comments")) commentStatus.setText("No visible comments yet");
            else commentsUnavailable();
        }, 9000);
    }

    private final class Position extends SeekBar implements SeekBar.OnSeekBarChangeListener {
        private String key = "", dragging;
        private final TextView clock = text("", 13, muted, Typeface.DEFAULT);
        void display(int elapsed, int length) {
            String time = EpisodeProgress.stamp(elapsed);
            clock.setText(length > 0 ? time + "  /  " + EpisodeProgress.stamp(length) : time);
        }
        Position() {
            super(app);
            setContentDescription("Episode position");
            setProgressTintList(android.content.res.ColorStateList.valueOf(accent));
            setThumbTintList(android.content.res.ColorStateList.valueOf(accent));
            clock.setGravity(Gravity.CENTER);
            clock.setTextDirection(View.TEXT_DIRECTION_LTR);
            setMinimumHeight(dp(48));
            setVisibility(GONE);
            setOnSeekBarChangeListener(this);
        }
        void update(JSONObject state, boolean compact) {
            int length = state.optInt("duration");
            key = state.optString("key");
            boolean allowed = !key.isEmpty() && length > 0 && state.optBoolean("seekable");
            setVisibility(allowed && !compact ? VISIBLE : GONE);
            if (dragging != null && !dragging.equals(key)) dragging = "";
            if (dragging == null || !allowed) display(state.optInt("elapsed"),length);
            if (!allowed) { if (dragging != null) dragging = ""; return; }
            if (dragging == null) {
                setMax(length);
                setProgress(state.optInt("elapsed"));
            }
        }
        public void onStartTrackingTouch(SeekBar bar) { if (dragging == null) dragging = key; }
        public void onProgressChanged(SeekBar bar, int seconds, boolean user) {
            if (user) display(seconds,getMax());
            if (user && dragging == null) app.seekMedia(key, seconds);
        }
        public void onStopTrackingTouch(SeekBar bar) {
            if (dragging != null && dragging.equals(key)) app.seekMedia(key, getProgress());
            dragging = null;
        }
        @Override public boolean onTouchEvent(android.view.MotionEvent event) {
            if (event.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) dragging = key;
            if (event.getActionMasked() == android.view.MotionEvent.ACTION_CANCEL) dragging = "";
            boolean handled = super.onTouchEvent(event);
            if (event.getActionMasked() == android.view.MotionEvent.ACTION_CANCEL ||
                event.getActionMasked() == android.view.MotionEvent.ACTION_UP) dragging = null;
            return handled;
        }
    }

    final class PlayerBar extends LinearLayout {
        private final Position position = new Position();
        private final LinearLayout controls = bar(), extras = bar();
        private final Button done = button("Done", app::stopMedia);
        private final Button timer = button("Timer", this::chooseTimer);
        private final Button pause = button("Pause", () -> app.mediaCommand("pause"));
        private final Button rewind = button("−15s", () -> app.mediaCommand("rewind"));
        private final Button forward = button("+15s", () -> app.mediaCommand("forward"));
        private final Button sizeButton = button("Minimize", app::togglePlayer);
        private final Button captions = button("Captions", () -> app.mediaCommand("captions"));
        private final Button rate = button("Speed", this::chooseSpeed);
        private final TextView caption = text("",16,ink,Typeface.DEFAULT);
        private boolean seekable;
        boolean compact, changingSize;

        PlayerBar() {
            super(Reader.this.app);
            setOrientation(VERTICAL);
            setBackgroundColor(paper);
            addView(position, -1, -2);
            for (Button control : new Button[]{rewind, pause, forward, sizeButton, rate}) control.setEnabled(false);
            controls.addView(done, new LinearLayout.LayoutParams(0, -2, 1));
            controls.addView(rewind, new LinearLayout.LayoutParams(0, -2, 1));
            controls.addView(pause, new LinearLayout.LayoutParams(0, -2, 1.25f));
            controls.addView(forward, new LinearLayout.LayoutParams(0, -2, 1));
            addView(controls, -1, -2);
            LinearLayout timing = bar();
            timing.setPadding(dp(8),0,dp(8),0);
            timing.addView(position.clock,new LinearLayout.LayoutParams(0,-2,1));
            sizeButton.setContentDescription("Minimize player");
            timing.addView(sizeButton);
            addView(timing,-1,-2);
            extras.addView(rate,new LinearLayout.LayoutParams(0,-2,1));
            extras.addView(timer,new LinearLayout.LayoutParams(0,-2,1));
            captions.setVisibility(GONE);
            extras.addView(captions,new LinearLayout.LayoutParams(0,-2,1));
            addView(extras,-1,-2);
            caption.setGravity(Gravity.CENTER);
            caption.setMaxLines(3);
            caption.setVisibility(GONE);
            addView(caption,-1,-2);
            ViewCompat.setOnApplyWindowInsetsListener(this, (v, insets) -> {
                if (compact) return insets; // The reader already pads for system bars.
                var bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
                v.setPadding(dp(6) + bars.left, dp(4), dp(6) + bars.right, dp(4) + bars.bottom);
                return insets;
            });
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            ViewCompat.requestApplyInsets(this);
        }

        void refreshMetrics() {
            position.setMinimumHeight(dp(48));
            position.clock.setTextSize(13);
            for (Button control : new Button[]{done, rewind, pause, forward, sizeButton, rate, timer, captions}) {
                control.setMinimumHeight(dp(48));
                control.setTextSize(15);
            }
            ViewCompat.requestApplyInsets(this);
        }

        private void chooseSpeed() {
            String[] speeds = {"0.75","1","1.25","1.5","1.75","2"};
            contents = readerDialog().setTitle("Playback speed").setItems(speeds,
                (d,i) -> app.speed(Double.parseDouble(speeds[i]))).show();
        }

        private void chooseTimer() {
            int[] minutes = {0, 10, 20, 30, 60};
            contents = readerDialog().setTitle("Pause after").setItems(
                new String[]{"Off","10 minutes","20 minutes","30 minutes","An hour"},(d,i) -> app.sleepTimer(minutes[i])).show();
        }

        void resize(boolean collapse) {
            compact = collapse;
            sizeButton.setText(compact ? "Expand" : "Minimize");
            sizeButton.setContentDescription(compact ? "Expand player" : "Minimize player");
            rewind.setVisibility(compact ? GONE : VISIBLE);
            forward.setVisibility(compact ? GONE : VISIBLE);
            extras.setVisibility(compact ? GONE : VISIBLE);
            position.setVisibility(!compact && seekable ? VISIBLE : GONE);
            caption.setVisibility(!compact && caption.length() > 0 ? VISIBLE : GONE);
            if (compact) {
                setPadding(0,0,0,0);
                screen.addView(this,screen.indexOfChild(footer),new LinearLayout.LayoutParams(-1,-2));
            }
        }

        void update(JSONObject state) {
            boolean bound = !state.optString("key").isEmpty();
            sizeButton.setEnabled(bound);
            position.update(state,compact);
            rate.setText(state.optString("rate","1") + "×");
            rate.setEnabled(bound);
            captions.setVisibility(state.optBoolean("available") ? VISIBLE : GONE);
            captions.setText(state.optBoolean("captions") ? "Hide text" : "Captions");
            caption.setText(state.optString("caption"));
            caption.setVisibility(!compact && caption.length() > 0 ? VISIBLE : GONE);
            seekable = bound && state.optBoolean("seekable") && state.optInt("duration") > 0;
            rewind.setEnabled(seekable);
            forward.setEnabled(seekable);
            boolean paused = state.optBoolean("paused", true);
            boolean resume = paused && bound;
            pause.setText(resume ? "Resume" : paused ? "Paused" : "Pause");
            pause.setEnabled(!paused || resume);
            pause.setContentDescription(resume ? "Resume" : paused ? "Use the website player to start." : "Pause");
            pause.setOnClickListener(v -> app.mediaCommand(resume ? "resume" : "pause"));
        }
    }

    boolean jumpToFragment(String fragment) {
        if (page == null || list == null || !article || fragment.isEmpty()) return false;
        JSONArray rows = page.optJSONArray("rows");
        for (int i = 0; i < rows.length(); i++) {
            JSONArray anchors = rows.optJSONObject(i).optJSONArray("anchors");
            if (anchors == null) continue;
            for (int j = 0; j < anchors.length(); j++) {
                if (!fragment.equals(anchors.optString(j))) continue;
                pendingPosition = -1;
                list.setSelectionFromTop(i + list.getHeaderViewsCount(), 0);
                return true;
            }
        }
        return false;
    }

    private String searchPhrase = "";
    private int matchRow = -1, matchOffset = -1;

    // Preserve UTF-16 offsets so spans and line positions still point at the original text.
    private String searchable(String value) {
        return value.replace('’', (char) 39).replace('‘', (char) 39).replace('“', '"').replace('”', '"')
            .replace('–', '-').replace('—', '-').replace((char) 160, ' ').replace((char) 8239, ' ');
    }

    private int occurrence(String value, String term, int from) {
        String normalized = searchable(value);
        for (int i = from; i <= normalized.length() - term.length(); i++)
            if (normalized.regionMatches(true, i, term, 0, term.length())) return i;
        return -1;
    }

    private void relocateMatch(JSONArray before, JSONArray after) {
        JSONObject selected = before.optJSONObject(matchRow);
        if (selected == null) { matchRow = matchOffset = -1; return; }
        String kind = selected.optString("kind"), value = selected.optString("text");
        int occurrence = 0;
        for (int i = 0; i < matchRow; i++) {
            JSONObject block = before.optJSONObject(i);
            if (kind.equals(block.optString("kind")) && value.equals(block.optString("text"))) occurrence++;
        }
        for (int i = 0; i < after.length(); i++) {
            JSONObject block = after.optJSONObject(i);
            if (kind.equals(block.optString("kind")) && value.equals(block.optString("text")) && occurrence-- == 0) {
                matchRow = i;
                return;
            }
        }
        matchRow = matchOffset = -1;
    }

    private boolean findNext(String term) {
        if (page == null || list == null || !article || note || term.isEmpty()) return false;
        ListView current = list;
        JSONArray rows = page.optJSONArray("rows");
        int start = term.equals(searchPhrase) && matchRow >= 0 && matchRow < rows.length() ? matchRow : 0;
        int from = term.equals(searchPhrase) && start == matchRow ? matchOffset + term.length() : 0;
        for (int step = 0; step <= rows.length() && rows.length() > 0; step++) {
            int index = (start + step) % rows.length();
            JSONObject block = rows.optJSONObject(index);
            if ("embed".equals(block.optString("kind")) || "player".equals(block.optString("kind"))) continue;
            int offset = occurrence(block.optString("text"), term, step == 0 ? from : 0);
            if (offset < 0) continue;
            searchPhrase = term;
            matchRow = index;
            matchOffset = offset;
            pendingPosition = -1;
            adapter.notifyDataSetChanged();
            int position = index + current.getHeaderViewsCount();
            current.setSelectionFromTop(position, 0);
            current.post(() -> {
                if (list != current || matchRow != index || matchOffset != offset ||
                        page.optJSONArray("rows").optJSONObject(index) != block) return;
                View row = current.getChildAt(position - current.getFirstVisiblePosition());
                if (row instanceof TextView label && label.getLayout() != null) {
                    android.text.Layout layout = label.getLayout();
                    int top = layout.getLineTop(layout.getLineForOffset(offset));
                    current.setSelectionFromTop(position, -Math.max(0, top - dp(24)));
                }
            });
            return true;
        }
        return false;
    }

    private void findInArticle() {
        if (page == null || list == null || !article || note) return;
        ListView current = list;
        EditText field = new EditText(app);
        field.setHint("Text in loaded paragraphs");
        field.setText(searchPhrase);
        field.selectAll();
        field.setSingleLine();
        field.setSaveEnabled(false);
        field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(150)});
        contents = readerDialog().setTitle("Find in article").setView(field)
            .setPositiveButton("Find", null).setNegativeButton("Cancel", null).show();
        AlertDialog prompt = contents;
        prompt.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (list != current || page == null) { prompt.dismiss(); return; }
            String term = searchable(field.getText().toString()).trim();
            if (term.isEmpty()) { field.setError("Enter a word or phrase"); return; }
            if (findNext(term)) { prompt.dismiss(); return; }
            field.setError("No match in the loaded text");
        });
    }

    private void tableOfContents() {
        if (page == null || list == null || !article || note) return;
        JSONArray rows = page.optJSONArray("rows");
        java.util.ArrayList<String> titles = new java.util.ArrayList<>();
        java.util.ArrayList<Integer> positions = new java.util.ArrayList<>();
        titles.add("Beginning");
        positions.add(0);
        for (int i = 0; i < rows.length(); i++) {
            JSONObject block = rows.optJSONObject(i);
            if (!"heading".equals(block.optString("kind"))) continue;
            String title = block.optString("text").trim();
            if (title.isEmpty()) continue;
            titles.add(title.length() > 120 ? title.substring(0, 119) + "…" : title);
            positions.add(i + list.getHeaderViewsCount());
        }
        titles.add("End of available text");
        positions.add(rows.length() + list.getHeaderViewsCount());
        ListView current = list;
        JSONArray original = rows;
        contents = readerDialog().setTitle("Jump to section")
            .setItems(titles.toArray(new String[0]), (dialog, which) -> {
                if (list != current || page == null) return;
                JSONArray latest = page.optJSONArray("rows");
                int position = positions.get(which);
                if (which == titles.size() - 1) position = latest.length() + current.getHeaderViewsCount();
                else if (which > 0) {
                    int index = position - current.getHeaderViewsCount();
                    JSONObject now = latest.optJSONObject(index);
                    if (now == null || !"heading".equals(now.optString("kind")) ||
                            !now.optString("text").equals(original.optJSONObject(index).optString("text"))) {
                        tableOfContents();
                        return;
                    }
                }
                pendingPosition = -1;
                current.setSelectionFromTop(position, 0);
            }).setNegativeButton("Cancel", null).show();
    }

    private void publication(Publication pub) {
        if (page == null) return;
        java.util.List<String> options = new java.util.ArrayList<>();
        options.add("Publication home");
        if (pub.hosted) java.util.Collections.addAll(options, "Search archive", "Archive", "About", "Review subscription options");
        options.add("Share publication");
        options.add("Manage subscriptions on Substack");
        contents = readerDialog().setTitle(pub.host + " · separate session")
            .setItems(options.toArray(new String[0]), (dialog,i) -> {
                if (page == null) return;
                switch (options.get(i)) {
                    case "Search archive" -> {
                        EditText input = ArticleDraft.draftField(app,"Search this publication",120);
                        input.setSingleLine();
                        contents = readerDialog().setTitle("Search " + pub.host).setView(input)
                            .setMessage("Open the archive in a separate session. The publication receives this search.")
                            .setNegativeButton("Cancel",null)
                            .setPositiveButton("Search",(d,n) -> {
                                String url = pub.search(input.getText().toString());
                                if (url != null && page != null) app.link(url);
                            }).show();
                    }
                    case "Archive" -> app.link(pub.home + "archive");
                    case "About" -> app.link(pub.home + "about");
                    case "Review subscription options" -> app.link(pub.home + "subscribe");
                    case "Share publication" -> shareUrl(pub.home);
                    case "Manage subscriptions on Substack" -> app.manageSubscriptions();
                    default -> app.link(pub.home);
                }
            }).setNegativeButton("Cancel",null).show();
    }

    private void rowMenu(JSONObject row) {
        String link = Shelf.link(row);
        java.util.List<String> labels = new java.util.ArrayList<>(java.util.Arrays.asList(
            "Copy link","Share link","Open original on Substack"));
        Publication pub = Publication.from(row.optString("source",row.optString("article")));
        if (pub == null) pub = Publication.from(row.optString("article"));
        Publication publication = pub;
        if (publication != null) labels.add("Publication options");
        if ("note".equals(row.optString("kind"))) labels.add("Save Note excerpt as image");
        if (inbox() && Library.allowed(link)) {
            labels.add(readHere.contains(link) ? "Mark unread here" : "Mark read here");
            labels.add(archived.contains(link) ? "Restore to Inbox here" : "Archive on phone");
        }
        if (destination.equals("/") && Library.allowed(link)) labels.add(hidden.contains(link) ? "Show here" : "Hide on phone");
        contents = readerDialog().setTitle("Post options").setItems(labels.toArray(new String[0]), (d,i) -> {
            if (page == null) return;
            java.util.Set<String> one = java.util.Collections.singleton(link);
            switch (labels.get(i)) {
                case "Publication options" -> publication(publication);
                case "Copy link" -> copyLink(link);
                case "Share link" -> shareUrl(link);
                case "Save Note excerpt as image" -> quote(row.optString("text"),row.optString("author") + " · " + link);
                case "Mark read here" -> updateMarks(readHere,one,true,"Read on phone");
                case "Mark unread here" -> updateMarks(readHere,one,false,"Unread on phone");
                case "Restore to Inbox here" -> updateMarks(archived,one,false,"Restored to Inbox");
                case "Archive on phone" -> updateMarks(archived,one,true,"Archived on phone");
                case "Show here" -> updateMarks(hidden,one,false,"Restored to Home");
                case "Hide on phone" -> updateMarks(hidden,one,true,"Hidden on phone");
                default -> {
                    if (link.startsWith("https://substack.com/")) app.site(row.optString("target"));
                    else app.link(link);
                }
            }
        }).show();
    }

    private void copyLink(String link) {
        app.getSystemService(android.content.ClipboardManager.class).setPrimaryClip(
            android.content.ClipData.newPlainText("Substack",link));
        Toast.makeText(app,"Link copied",Toast.LENGTH_SHORT).show();
    }

    private void share(String route) {
        if (page == null || !route.equals(destination) || !MainActivity.isDetail(route)) return;
        shareUrl("https://substack.com" + route);
    }

    private void shareUrl(String link) {
        android.content.Intent send = new android.content.Intent(android.content.Intent.ACTION_SEND)
            .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, link);
        app.startActivity(android.content.Intent.createChooser(send, "Share link"));
    }

    private void create() {
        contents = readerDialog().setTitle("Create").setItems(new String[]{"Write a Note", "Article drafts",
            "Video, podcast or live studio on Substack", "Start a publication on Substack",
            "Poll, reply audience or schedule on Substack"}, (dialog, i) -> {
                if (i == 0) app.writeNote();
                if (i == 1) app.writeArticle();
                if (i == 2) app.createOnSite();
                if (i == 3) app.verifiedVisit("/settings","Choose Start a Substack to review publication setup");
                if (i == 4) app.verifiedVisit("/","Choose Create, then Note. Review poll, reply and scheduling options before posting.");
            }).show();
    }

    private void offlineFile() {
        JSONObject selected = page;
        if (selected == null || note || !article || selected.optBoolean("truncated")) return;
        String source = selected.optString("source"), text = selected.optString("offlineText");
        if (!Library.allowed(source) || text.isBlank()) return;
        contents = readerDialog().setTitle("Save public text for offline reading?")
            .setMessage("This file contains the visible article text and source link. Media and comments stay on Substack. Choose a local folder to read it offline in Files. The copy stays there after sign-out or uninstall.")
            .setNegativeButton("Cancel",null)
            .setPositiveButton("Choose folder",(dialog,which) -> {
                if (page == selected) app.exportArticle(text + "\n\n" + source + "\n");
                else Toast.makeText(app,"The post changed. Open the menu again.",Toast.LENGTH_SHORT).show();
            }).show();
    }

    private void menu() {
        java.util.ArrayList<String> labels = new java.util.ArrayList<>();
        java.util.ArrayList<Runnable> actions = new java.util.ArrayList<>();
        java.util.function.BiConsumer<String, Runnable> add = (name, action) -> {
            labels.add(name);
            actions.add(action);
        };
        if (article && page != null) {
            String route = destination;
            if (!note) {
                Publication pub = Publication.from(page.optString("source"));
                if (pub != null) add.accept("Publication · " + pub.host,() -> publication(pub));
                if (!page.optString("offlineText").isBlank() && !page.optBoolean("truncated"))
                    add.accept("Save offline text file",this::offlineFile);
                add.accept("Jump to section", this::tableOfContents);
                add.accept("Find in article", this::findInArticle);
                if (!searchPhrase.isEmpty()) add.accept("Next match", () -> {
                    if (!findNext(searchPhrase)) findInArticle();
                });
            }
            if (selectedComment("original") != null)
                add.accept(note ? "Draft a reply" : "Draft a comment", () -> app.writeReply("original"));
            add.accept("Share link", () -> share(route));
            add.accept("Copy link", () -> copyLink("https://substack.com" + route));
            add.accept(note ? "Note options on Substack" : "Save or react on Substack", () -> {
                if (page != null && route.equals(destination))
                    app.verifiedVisit(null,"Review available actions on the original item");
            });
        }
        if (app.shelf != null) add.accept("Saved on this phone", () -> {
            if (app.shelf != null) app.shelf.browse();
        });
        if (page != null && MainActivity.isProfile(destination)) {
            add.accept("Share profile",() -> shareUrl("https://substack.com/" + destination.split("/")[1]));
            add.accept("Followers, messages & profile options",() -> app.site(null));
        }
        if (destination.startsWith("/inbox")) {
            if (app.shelf != null) add.accept("Episode queue", () -> { if (app.shelf != null) app.shelf.queue(); });
            if (page != null && MainActivity.isProfile(page.optString("profile")))
                add.accept("My subscriptions",() -> { if (page != null) app.navigate(page.optString("profile") + "/reads"); });
            if (page != null) add.accept("Manage subscriptions", app::manageSubscriptions);
            if (inbox() && page != null) add.accept("Mark loaded posts read on phone",this::markLoadedRead);
            add.accept("Read or archive on Substack", () -> app.site(null));
        }
        if (pendingHome != null) add.accept("Show new items",this::refreshFilter);
        if (app.needsSoundRestore()) add.accept("Restore browser sound", app::restoreSound);
        add.accept("Reading & appearance", this::appearance);
        if (page != null) add.accept("Local article draft", app::writeArticle);
        int other = slot == 1 ? 2 : 1;
        add.accept("Switch to account " + other, () -> app.switchAccount(other));
        if (page != null && !page.optString("profile").isEmpty()) {
            add.accept("My profile", () -> {
                if (page != null && !page.optString("profile").isEmpty()) app.navigate(page.optString("profile"));
            });
            add.accept("Create on Substack", app::createOnSite);
        }
        add.accept("Open Substack", () -> app.site(null));
        for (int i = 0; i < PATHS.length; i++) {
            String route = PATHS[i];
            if (route.equals("/settings")) add.accept(SECTIONS[i], this::settings);
            else add.accept(SECTIONS[i], () -> openSection(route));
        }
        add.accept("Phone alerts", this::alerts);
        add.accept("About this app", this::about);
        if (app.shelf != null) add.accept("Sign out on Substack", () -> app.site("/", "Open your profile menu and choose Sign out"));
        add.accept("Moksha Settings", () -> MokshaSettings.show(app));
        LinearLayout choices = column();
        choices.setBackgroundColor(paper);
        for (int i = 0; i < labels.size(); i++) {
            String label = labels.get(i);
            String group = i == 0 ? article ? "This story" : "Substack" :
                label.equals("Reading & appearance") ? "Reading and writing" :
                label.startsWith("Switch to") ? "Account " + slot :
                label.equals("Subscriptions") ? "Explore" : "";
            if (!group.isEmpty()) {
                TextView heading = text(group,14,muted,Typeface.DEFAULT_BOLD);
                heading.setPadding(dp(20),dp(18),dp(20),dp(5));
                ViewCompat.setAccessibilityHeading(heading,true);
                choices.addView(heading);
            }
            Runnable action = actions.get(i);
            Button choice = button(label, () -> {
                contents.dismiss();
                action.run();
            });
            choice.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            choice.setPadding(dp(20),dp(6),dp(20),dp(6));
            choice.setTextColor(ink);
            choices.addView(choice, -1, -2);
        }
        ScrollView sheet = new ScrollView(app);
        sheet.addView(choices);
        contents = readerDialog().setView(sheet).show();
        contents.getWindow().setGravity(Gravity.BOTTOM);
        contents.getWindow().setLayout(-1, app.getResources().getDisplayMetrics().heightPixels * 3 / 4);
    }

    private void settings() {
        LinearLayout panel = column();
        panel.setBackgroundColor(paper);
        panel.setPadding(dp(16),dp(8),dp(16),0);
        EditText query = ArticleDraft.draftField(app,"Find a setting",80);
        query.setSingleLine();
        query.setTextColor(ink);
        query.setHintTextColor(muted);
        panel.addView(query,-1,-2);
        LinearLayout results = column();
        ScrollView scroll = new ScrollView(app);
        scroll.addView(results);
        panel.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        AlertDialog dialog = readerDialog().setTitle("Settings").setView(panel)
            .setNegativeButton("Close",null).create();
        for (ReaderSetting option : ReaderSetting.values()) {
            Button row = button(option.title, () -> {
                if (contents != dialog || !dialog.isShowing()) return;
                dialog.dismiss();
                switch (option) {
                    case READING -> appearance();
                    case ALERTS -> alerts();
                    case STORAGE -> temporaryImages();
                    case BROWSER -> MokshaSettings.show(app);
                    case ABOUT -> about();
                    case SITE -> openSection("/settings");
                }
            });
            row.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            row.setTextColor(ink);
            results.addView(row,-1,-2);
        }
        TextView empty = text("No matching settings",16,muted,Typeface.DEFAULT);
        empty.setVisibility(View.GONE);
        results.addView(empty);
        query.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            public void afterTextChanged(android.text.Editable s) {}
            public void onTextChanged(CharSequence s,int start,int before,int count) {
                boolean found = false;
                for (ReaderSetting option : ReaderSetting.values()) {
                    boolean show = option.matches(s.toString());
                    results.getChildAt(option.ordinal()).setVisibility(show ? View.VISIBLE : View.GONE);
                    found |= show;
                }
                empty.setVisibility(found ? View.GONE : View.VISIBLE);
                scroll.scrollTo(0,0);
            }
        });
        contents = dialog;
        dialog.show();
    }

    private void temporaryImages() {
        String size = android.text.format.Formatter.formatFileSize(app,artwork.cachedBytes());
        AlertDialog.Builder prompt = readerDialog().setTitle("Temporary images")
            .setMessage(size + " in the image cache. Clearing it leaves images on screen, drafts, local saves and exported files alone. Images can load again as you read.")
            .setNegativeButton("Close",null);
        if (artwork.cachedBytes() > 0) prompt.setPositiveButton("Clear cache",(dialog,which) -> {
            artwork.trimCache();
            Toast.makeText(app,"Image cache cleared",Toast.LENGTH_SHORT).show();
        });
        contents = prompt.show();
    }

    private void alerts() {
        android.content.Intent intent = new android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, app.getPackageName());
        try { app.startActivity(intent); }
        catch (android.content.ActivityNotFoundException missing) {
            Toast.makeText(app,"Open Android notification settings for Substack", Toast.LENGTH_LONG).show();
        }
    }

    private void about() {
        String version = "";
        try { version = app.getPackageManager().getPackageInfo(app.getPackageName(),0).versionName; }
        catch (android.content.pm.PackageManager.NameNotFoundException ignored) {}
        contents = readerDialog().setTitle("Substack · " + (version == null || version.isBlank() ? "Development build" : version))
            .setMessage("Read and draft on this device. Substack handles your account, payments and publishing. Browser profiles have separate sign-ins. Uninstalling removes local saves and drafts.")
            .setPositiveButton("Close",null).setNeutralButton("Terms",(d,i) -> app.site("/tos"))
            .setNegativeButton("Check site",(d,i) -> checkSite()).show();
    }

    private void checkSite() {
        AlertDialog check = readerDialog().setTitle("Check site").setMessage("Checking this page…")
            .setPositiveButton("Done",null)
            .setNeutralButton("Open Substack",(d,i) -> app.site(null)).show();
        contents = check;
        app.checkSite(message -> {
            if (contents == check && check.isShowing()) check.setMessage(message);
        });
    }

    void firstUse(String owner) {
        String key = "welcome-" + owner;
        if (prefs.getBoolean(key,false) || contents != null && contents.isShowing()) return;
        prefs.edit().putBoolean(key,true).apply();
        contents = readerDialog().setTitle("Make Substack yours")
            .setItems(new String[]{"Choose interests on Substack", "Discover publications", "Phone alerts"}, (d,i) -> {
                if (i == 0) app.site("/settings","Choose Interests in your content preferences");
                else if (i == 1) app.navigate("/explore");
                else alerts();
            }).setNegativeButton("Skip",null).show();
    }

    private void appearance() {
        String[] options = {THEMES[0], THEMES[1], THEMES[2], "Smaller text", "Larger text",
            "Line spacing · " + SPACING[spacing], screen.getKeepScreenOn() ? "Allow screen sleep" : "Keep screen awake",
            prefs.getBoolean("hideCounts",false) ? "Show like and comment counts" : "Hide like and comment counts"};
        options[theme] += "  ✓";
        contents = readerDialog().setTitle("Appearance · " + size + " sp").setItems(options, (dialog, i) -> {
            if (i < 3) {
                prefs.edit().putString("theme", THEMES[i]).apply();
                palette(THEMES[i]);
            } else if (i == 7) {
                prefs.edit().putBoolean("hideCounts",!prefs.getBoolean("hideCounts",false)).apply();
            } else if (i == 6) {
                screen.setKeepScreenOn(!screen.getKeepScreenOn());
                prefs.edit().putBoolean("keepAwake", screen.getKeepScreenOn()).apply();
            } else if (i == 5) {
                contents = readerDialog().setTitle("Line spacing")
                    .setSingleChoiceItems(SPACING, spacing, (picker, choice) -> {
                        spacing = choice;
                        prefs.edit().putInt("spacing", spacing).apply();
                        picker.dismiss();
                        if (page != null) show(page);
                    }).show();
                return;
            } else {
                size = Math.max(15, Math.min(31, size + (i == 3 ? -2 : 2)));
                prefs.edit().putInt("size", size).apply();
            }
            if (page != null) show(page);
            else if (lastMessage == null) reconnect();
            else message(lastMessage, lastRetry, confirmed);
        }).show();
    }

    private java.util.List<String> suggestionLabels() {
        java.util.List<String> labels = new java.util.ArrayList<>();
        if (page == null || visibleRows == null) return labels;
        for (int i = 0; i < visibleRows.length() && i < 120; i++) {
            JSONObject row = visibleRows.optJSONObject(i);
            switch (row.optString("kind")) {
                case "directory" -> labels.add(row.optString("title"));
                case "note", "post", "episode", "byline" -> {
                    labels.add(row.optString("author"));
                    labels.add(row.optString("articleTitle"));
                    labels.add(RecentSearches.cardTitle(row.optString("kind"), row.optString("text")));
                }
                case "title" -> labels.add(row.optString("text"));
            }
        }
        return labels;
    }

    private void search() {
        final EditText query = new EditText(app);
        query.setSingleLine();
        query.setSaveEnabled(false);
        query.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        query.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            | android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        query.setHint("Posts, publications or people");
        query.setBackground(null);
        query.setTextColor(ink);
        query.setHintTextColor(muted);
        query.setTextSize(17);
        if (warm) query.setTypeface(Fonts.display(app, 400));
        query.setPadding(dp(6), dp(12), dp(6), dp(12));

        final LinearLayout body = column();
        body.setBackgroundColor(paper);

        String[] names = {"Top","Posts","Publications","People","Podcasts"};
        String[] suffix = {"","?searching=all_posts","?searching=publication","?searching=profile","?searching=podcast"};
        java.util.function.IntConsumer submit = index -> {
            String value = query.getText().toString().trim();
            if (value.isEmpty()) { query.setError("Enter a search"); return; }
            if (value.equals(".") || value.equals("..") || value.length() > 180) { query.setError("Try a shorter search"); return; }
            if (page != null) recent.record(value);
            contents.dismiss();
            app.navigate("/search/" + Uri.encode(value) + suffix[index]);
        };

        // Inline cream search field: back arrow, leading magnifier (submit), text, trailing clear.
        LinearLayout top = bar();
        top.addView(icon("Back", ink, () -> contents.dismiss()));
        LinearLayout field = new LinearLayout(app);
        field.setOrientation(LinearLayout.HORIZONTAL);
        field.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable fieldBg = new GradientDrawable();
        fieldBg.setColor(surface);
        fieldBg.setCornerRadius(dp(warm ? 3 : 10));
        fieldBg.setStroke(dp(warm ? 2 : 1), warm ? accent
            : Color.argb(92, Color.red(ink), Color.green(ink), Color.blue(ink)));
        field.setBackground(fieldBg);
        ImageButton lead = icon("Search", muted, () -> submit.accept(0));
        lead.setPadding(dp(12), dp(12), dp(4), dp(12));
        field.addView(lead);
        field.addView(query, new LinearLayout.LayoutParams(0, -2, 1));
        final ImageButton clear = icon("Close", muted, () -> { query.setText(""); query.requestFocus(); });
        clear.setContentDescription("Clear search");
        clear.setPadding(dp(4), dp(12), dp(12), dp(12));
        clear.setVisibility(View.GONE);
        field.addView(clear);
        LinearLayout suggestions = column();
        Runnable refresh = () -> {
            suggestions.removeAllViews();
            if (page == null || query.length() == 0) return;
            for (String match : recent.suggestions(query.getText().toString(), suggestionLabels())) {
                if (suggestions.getChildCount() == 0) {
                    TextView heading = text("SUGGESTIONS",11,accent,Typeface.MONOSPACE);
                    heading.setPadding(dp(16),dp(14),dp(16),dp(6));
                    ViewCompat.setAccessibilityHeading(heading,true);
                    suggestions.addView(heading);
                }
                Button suggestion = button(match, () -> {
                    query.setText(match);
                    query.setSelection(query.length());
                    query.requestFocus();
                });
                suggestion.setContentDescription("Use search suggestion " + match);
                suggestion.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                suggestion.setTextColor(ink);
                suggestion.setPadding(dp(16),dp(8),dp(16),dp(8));
                suggestions.addView(suggestion, -1, -2);
            }
        };
        query.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(android.text.Editable s) {
                clear.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
                refresh.run();
            }
        });
        query.setOnEditorActionListener((v,id,event) -> {
            if (id != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) return false;
            submit.accept(0);
            return true;
        });
        LinearLayout.LayoutParams fieldBounds = new LinearLayout.LayoutParams(0, -2, 1);
        fieldBounds.setMargins(dp(4), dp(8), dp(12), dp(8));
        top.addView(field, fieldBounds);
        body.addView(top);
        if (page != null && destination.startsWith("/search/")) {
            query.setText(Uri.decode(destination.split("[?]",2)[0].substring("/search/".length())));
            query.selectAll();
        }
        rule(body);

        // Labelled scope chips for the existing scope actions.
        HorizontalScrollView scopeScroll = new HorizontalScrollView(app);
        scopeScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout scope = new LinearLayout(app);
        scope.setOrientation(LinearLayout.HORIZONTAL);
        scope.setPadding(dp(12), dp(10), dp(12), dp(10));
        for (int i=0;i<names.length;i++) {
            int index = i;
            Button chip = button(names[i], () -> submit.accept(index));
            chip.setTextColor(ink);
            chip.setTextSize(14);
            chip.setPadding(dp(16), dp(6), dp(16), dp(6));
            GradientDrawable chipBg = new GradientDrawable();
            chipBg.setColor(warm ? surface : paper);
            chipBg.setCornerRadius(dp(warm ? 3 : 18));
            chipBg.setStroke(dp(1), Color.argb(70, Color.red(ink), Color.green(ink), Color.blue(ink)));
            chip.setBackground(chipBg);
            LinearLayout.LayoutParams chipBounds = new LinearLayout.LayoutParams(-2, -2);
            chipBounds.setMargins(dp(4), 0, dp(4), 0);
            scope.addView(chip, chipBounds);
        }
        scopeScroll.addView(scope);
        body.addView(scopeScroll);
        rule(body);

        body.addView(suggestions);
        // Recent searches: left-aligned history rows with accessible remove.
        if (page != null && recent.hasTerms()) {
            LinearLayout historyRows = column();
            body.addView(historyRows);
            LinearLayout head = bar();
            head.setPadding(dp(16), dp(14), dp(8), dp(6));
            TextView label = text("RECENT", 11, accent, Typeface.MONOSPACE);
            label.setAllCaps(true);
            label.setLetterSpacing(.12f);
            head.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
            head.addView(button("Clear", () -> {
                recent.clear();
                body.removeView(historyRows);
                refresh.run();
            }));
            historyRows.addView(head);
            for (String value : recent.terms()) {
                LinearLayout item = column();
                LinearLayout line = bar();
                line.setPadding(dp(16), dp(2), dp(8), dp(2));
                ImageView history = new ImageView(app);
                history.setImageDrawable(new Glyph("Clock", muted, dp(20)));
                history.setPadding(0, dp(12), dp(14), dp(12));
                line.addView(history);
                Button term = button(value, () -> { query.setText(value); submit.accept(0); });
                term.setTextColor(ink);
                term.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                term.setPadding(0, dp(8), dp(10), dp(8));
                line.addView(term, new LinearLayout.LayoutParams(0, -2, 1));
                ImageButton drop = icon("Close", muted, () -> {
                    recent.remove(value);
                    if (recent.hasTerms()) historyRows.removeView(item);
                    else body.removeView(historyRows);
                    refresh.run();
                });
                drop.setContentDescription("Remove " + value);
                line.addView(drop);
                item.addView(line);
                rule(item);
                historyRows.addView(item);
            }
        }

        // Entry into topic browsing.
        LinearLayout exploreRow = bar();
        exploreRow.setPadding(dp(8), dp(4), dp(8), dp(4));
        Button explore = button("Explore topics", () -> { contents.dismiss(); app.navigate("/explore"); });
        explore.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        explore.setCompoundDrawables(new Glyph("Search", accent, dp(20)), null, null, null);
        explore.setCompoundDrawablePadding(dp(14));
        explore.setPadding(dp(14), dp(8), dp(14), dp(8));
        exploreRow.addView(explore, new LinearLayout.LayoutParams(0, -2, 1));
        body.addView(exploreRow);

        ScrollView scroll = new ScrollView(app);
        scroll.setFillViewport(true);
        scroll.addView(body);
        contents = readerDialog().setView(scroll).show();
        contents.getWindow().setLayout(-1,-1);
        contents.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE |
            android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        query.requestFocus();
    }
}
