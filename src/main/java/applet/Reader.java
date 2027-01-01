package applet;

import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import computer.nirvana.moksha.runtime.WebsiteSheet;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/** Holds the page on screen: what it shows, what is filtered, where it is scrolled and how the next one arrives. */
final class Reader {
    static final String[] THEMES = {"Moksha theme", "Classic Light", "Classic Dark"};
    private static final String LOADING = "Opening Substack…";

    final Artwork artwork = new Artwork();
    final MainActivity app;
    final SharedPreferences prefs;
    final Grasp screen;
    final LinearLayout top, header, footer;
    final FrameLayout strip, dock;
    final Stage stage;
    final ProgressBar progress;
    final Bars bars;
    final Cards cards;
    final Topics topics;
    final Story story;
    final Talk talk;
    final Menus menus;
    final Places places = new Places(this);
    final You you;
    Kit kit;
    int theme, ink, muted, accent, paper, size, spacing;
    boolean warm;
    private int density, widthDp, heightDp;
    private float fontScale;

    String destination = "/";
    boolean article, note, confirmed;
    /** An earlier copy of this page is on screen while the live one loads. */
    boolean preview;
    JSONObject page, pendingHome;
    JSONArray visibleRows;
    String localQuery = "", category = "All", nextCategory;
    /** What narrows a search of the inbox. It lasts as long as the search field is open. */
    String onlyFrom = "";
    boolean onlyUnread, onlyPaid;
    boolean newest;
    private String lastMessage;
    private boolean lastRetry;
    /** The page answered, and there is nothing on it. Its words differ from list to list, so they can't tell. */
    private boolean nothing;

    ListView list;
    BaseAdapter adapter;
    private TextView more, pill;
    private LinearLayout blank;
    Panel contents;
    int pendingPosition = -1, pendingOffset;
    private boolean scrolling;
    private int position, offset, articlePosition, articleOffset;
    private String listPath = "";

    private Rect card;
    private final LinkedHashMap<String, Rect> origins = new LinkedHashMap<>();
    private final LinkedHashMap<String, JSONObject> kept = new LinkedHashMap<>();

    private record Filters(String query, String category, boolean newest) { }
    private final LinkedHashMap<String, Filters> previous = new LinkedHashMap<>();
    final RecentSearches recent = new RecentSearches();

    // Keep a bounded in-memory history. Never put story text or targets into saved state.
    private record Anchor(int index, int top, String target, int occurrence) { }
    private final LinkedHashMap<String, Anchor> anchors = new LinkedHashMap<>();

    private String anchorOwner;
    SharedPreferences markStore;
    ReadingMarks readHere, archived, hidden;
    private Positions positions;
    private String myFace = "", myName = "", myPath = "";
    private JSONObject myPublication;

    Reader(MainActivity activity, SharedPreferences settings) {
        app = activity;
        prefs = settings;
        remember();
        size = prefs.getInt("size", 19);
        spacing = Math.max(0, Math.min(2, prefs.getInt("spacing", 1)));
        screen = new Grasp(app);
        screen.setKeepScreenOn(prefs.getBoolean("keepAwake", false));
        top = column();
        header = column();
        top.addView(header, -1, -2);
        progress = new ProgressBar(app, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);
        progress.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        strip = new FrameLayout(app);
        stage = new Stage(app);
        dock = new FrameLayout(app);
        footer = new LinearLayout(app);
        screen.addView(top, -1, -2);
        // The line lies over the page. If it took room, a list would lay out all its rows again whenever it comes or goes.
        progress.setTranslationZ(1);
        progress.setOutlineProvider(null);
        screen.addView(progress, new LinearLayout.LayoutParams(-1, dp(2)));
        thin();
        screen.addView(strip, -1, -2);
        screen.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));
        screen.addView(dock, -1, -2);
        screen.addView(footer, -1, -2);
        ViewCompat.setOnApplyWindowInsetsListener(screen, (view, insets) -> {
            var edges = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(edges.left, edges.top, edges.right, 0);
            footer.setPadding(0, 0, 0, edges.bottom);
            dock.setPadding(0, 0, 0, footer.getVisibility() == View.VISIBLE ? 0 : edges.bottom);
            return insets;
        });
        bars = new Bars(this, app, header, strip, footer);
        cards = new Cards(this, app);
        topics = new Topics(this, app);
        story = new Story(this, app);
        talk = new Talk(this, app);
        menus = new Menus(this, app);
        you = new You(this, app);
        palette(prefs.getString("theme", THEMES[0]));
    }

    // Look

    private void thin() {
        LinearLayout.LayoutParams line = (LinearLayout.LayoutParams) progress.getLayoutParams();
        line.height = dp(2);
        line.bottomMargin = -dp(2);
    }

    private void remember() {
        var config = app.getResources().getConfiguration();
        density = config.densityDpi;
        fontScale = config.fontScale;
        widthDp = config.screenWidthDp;
        heightDp = config.screenHeightDp;
    }

    /** True when the screen changed shape and the page was drawn again. Open panels stay open. */
    boolean refreshMetrics() {
        var config = app.getResources().getConfiguration();
        if (density == config.densityDpi && fontScale == config.fontScale &&
                widthDp == config.screenWidthDp && heightDp == config.screenHeightDp) return false;
        remember();
        thin();
        kit = new Kit(app, kit.p);
        redraw();
        app.remeasure();
        ViewCompat.requestApplyInsets(screen);
        return true;
    }

    void palette(String name) {
        Palette p = new Palette(name);
        kit = new Kit(app, p);
        theme = p.theme;
        warm = p.warm;
        paper = p.paper;
        ink = p.ink;
        muted = p.muted;
        accent = p.accent;
        screen.setBackgroundColor(paper);
        footer.setBackgroundColor(p.card);
        dock.setBackgroundColor(p.card);
        progress.setProgressTintList(ColorStateList.valueOf(accent));
        progress.setProgressBackgroundTintList(ColorStateList.valueOf(p.fog));
        var system = p.dark ? SystemBarStyle.dark(Color.TRANSPARENT) : SystemBarStyle.light(0, 0);
        EdgeToEdge.enable(app, system, system);
    }

    /** Draws the same page again after a change of theme, text or screen size. */
    void redraw() {
        unbuild();
        if (page != null) {
            JSONObject same = page;
            stage.prepare(Stage.Move.NONE, null);
            show(same);
        } else if (showingWelcome()) welcome();
        else if (lastMessage != null) message(lastMessage, lastRetry, confirmed, nothing);
        else if (unmuted) loud(); else reconnect();
    }

    int dp(double value) { return (int) Math.round(value * app.getResources().getDisplayMetrics().density); }

    LinearLayout column() {
        LinearLayout group = new LinearLayout(app);
        group.setOrientation(LinearLayout.VERTICAL);
        return group;
    }

    View localPreview(DraftText.Article article) { return new ArticlePreview(app, this, article).view(); }
    /** Whatever covers the small player keeps a Stop of its own for as long as something can be heard. */
    Panel.Builder readerDialog() { return new Panel.Builder(app, kit); }
    /** A field for private words: never saved by Android, filled in or learned by the keyboard. */
    android.widget.EditText field(String hint, int max) {
        android.widget.EditText input = kit.plain(new android.widget.EditText(app));
        input.setHint(hint);
        input.setSaveEnabled(false);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        android.text.InputFilter limit = new android.text.InputFilter.LengthFilter(max);
        input.setFilters(new android.text.InputFilter[]{(source, start, end, dest, left, right) -> {
            CharSequence allowed = limit.filter(source, start, end, dest, left, right);
            if (allowed != null && allowed.length() < end - start) notice("Only " + String.format("%,d", max) + " characters fit here. The rest was left out.");
            return allowed;
        }});
        return input;
    }

    boolean hideCounts() { return prefs.getBoolean("hideCounts", false); }

    void notice(String words) { notice(words, null, null, null); }
    void notice(String words, String action, Runnable tap) { notice(words, action, tap, null); }
    /** What follows runs when the message goes away without a tap. */
    void notice(String words, String action, Runnable tap, Runnable lapsed) { Snack.show(app, kit, covered(), words, action, tap, lapsed); }

    /** How far the small player reaches up from the bottom of the window, unless a panel covers it. */
    private int covered() {
        View bar = Panel.any() ? null : voice != null ? voice.bar : app.playback == null ? null : app.playback.bar();
        if (bar == null || !bar.isShown() || bar.getHeight() == 0) return 0;
        int[] at = new int[2], host = new int[2];
        View content = app.findViewById(android.R.id.content);
        bar.getLocationInWindow(at);
        content.getLocationInWindow(host);
        return Math.max(0, host[1] + content.getHeight() - at[1]);
    }

    // Who is signed in

    /** Nobody is named while no account is proved. */
    private boolean known() { return page != null || app.owner() != null; }
    String myFace() { return known() ? myFace : ""; }
    String myName() { return myName.isEmpty() || !known() ? "You" : myName; }
    String myPath() { return myPath; }
    /** The publication Substack names on this account's own profile, once it has said so. */
    JSONObject myPublication() { return proven() ? myPublication : null; }
    /** Whether an episode's words show while it plays. */
    boolean captions() { return prefs.getBoolean("captions", true); }

    boolean own() {
        return !myPath.isEmpty() && MainActivity.isProfile(destination) &&
            destination.split("/")[1].equalsIgnoreCase(myPath.substring(1));
    }

    private void learnMe(JSONObject data) {
        JSONObject me = data.optJSONObject("me");
        String profile = data.optString("profile");
        if (MainActivity.isProfile(profile)) myPath = "/" + profile.split("/")[1];
        if (me == null) return;
        if (!me.optString("face").isEmpty()) myFace = me.optString("face");
        if (me.has("home")) myPublication = me.optString("home").isEmpty() ? null : me;
        if (!me.optString("name").isEmpty()) myName = me.optString("name");
    }

    void verifyOwner(String owner) {
        if (anchorOwner != null && !anchorOwner.equals(owner)) forget();
        if (!owner.equals(anchorOwner)) loadMarks(owner);
        anchorOwner = owner;
    }

    /** Its files were removed, so what was read from them goes too. */
    void forget(String owner) { if (owner.equals(anchorOwner)) forget(); }

    /** Drops everything remembered about the account that was open. What it saved on the phone is not touched. */
    void forget() {
        saveProgress();
        anchorOwner = null;
        markStore = null;
        readHere = archived = hidden = null;
        positions = null;
        localQuery = "";
        newest = false;
        category = "All";
        recent.clear();
        previous.clear();
        anchors.clear();
        kept.clear();
        orders.clear();
        opened.clear();
        addresses.clear();
        disputed.clear();
        unbuild();
        origins.clear();
        card = null;
        position = offset = articlePosition = articleOffset = 0;
        listPath = gone = asked = unreadable = "";
        origin = null;
        myFace = myName = myPath = "";
        myPublication = null;
        bars.forget();
        artwork.clear();
        artwork.from(null);
    }

    // Marks that live on the phone

    /** People taken out of the suggestions on this phone. */
    boolean dismissed(JSONObject person) {
        return markStore != null && markStore.getStringSet("people", java.util.Set.of()).contains(person.optString("person"));
    }

    void dismiss(JSONObject person, View card) {
        if (markStore == null || !confirmed()) return;
        if (!remove(person, true)) return;
        Motion.slot(card, dp(168), false);
        String owner = anchorOwner;
        notice("Removed from suggestions", "Undo", () -> {
            if (markStore == null || !owner.equals(anchorOwner) || !confirmed()) return;
            if (!remove(person, false)) return;
            // The row may have been drawn again without this card since.
            if (card.isAttachedToWindow()) Motion.slot(card, dp(168), true);
            else if (page != null && page.optJSONArray("people") != null) redraw();
        });
    }

    private boolean remove(JSONObject person, boolean gone) {
        if (!Prefs.holds(markStore, "people")) {
            notice("This list is damaged on this phone, so it stays as it is");
            return false;
        }
        java.util.Set<String> all = new java.util.HashSet<>(markStore.getStringSet("people", java.util.Set.of()));
        String id = person.optString("person");
        if (gone) all.add(id); else all.remove(id);
        markStore.edit().putStringSet("people", all).apply();
        unbuild(); // A covered page may suggest the same person.
        return true;
    }

    boolean inbox() { return java.util.Arrays.asList(Bars.INBOX).contains(destination); }
    /**
     * Whether this post is marked as read, by any link it is known by. The cards, the menu and the filters all ask here,
     * so they can't disagree. The marks are those of the account whose rows are on screen. Its earlier copy shows them
     * too, so no post looks new until the proof. Changing them still needs the proof.
     */
    boolean isRead(JSONObject row) {
        if (readHere == null) return false;
        for (String link : links(row)) if (hasRead(link)) return true;
        return false;
    }

    private boolean hasRead(String link) {
        for (String form : forms(link)) if (readHere.contains(form)) return true;
        return false;
    }

    /** Whether this inbox shows which posts are new. Saved and already read posts aren't. */
    boolean marksNew() { return inbox() && !destination.equals("/inbox/history") && !destination.equals("/inbox/saved"); }

    /** Posts read by opening them. In a list of unread posts they stay where they are until the person asks for another list. */
    private final java.util.Set<String> opened = new java.util.HashSet<>();
    /**
     * The other link of a post that is known by two, for both of them. Only Substack's or the publication's own answer
     * puts a pair here, because it names the post by its number.
     */
    private final LinkedHashMap<String, String> addresses = new LinkedHashMap<>();
    /** Links that were given to two posts. They stand for no other link any more, because nobody can tell which is right. */
    private final java.util.Set<String> disputed = new java.util.HashSet<>();

    void address(String route, String url) {
        String number = numbered(route);
        if (!Library.allowed(number) || !Library.allowed(url)) return;
        String was = addresses.get(number), whose = addresses.get(url);
        if (url.equals(was) && number.equals(whose)) return;
        if (was != null) dispute(number);
        if (whose != null) dispute(url);
        if (disputed.contains(number) || disputed.contains(url) || disputed.size() >= 400) return;
        while (addresses.size() >= 800) unpair(addresses.keySet().iterator().next());
        addresses.put(number, url);
        addresses.put(url, number);
    }

    /** Both posts lose what they had in common. A mark that one of them has then says nothing about the other. */
    private void dispute(String link) {
        unpair(link);
        disputed.add(link);
    }

    /** A link already paired with its post can open without asking the publication again. */
    String postPath(String url) {
        String address = proven() ? addresses.get(url) : null;
        return address != null && NUMBERED.matcher(address).matches() ? address.substring("https://substack.com".length()) : null;
    }

    /** Pairs only come and go whole, so no half of one is left to lead to the wrong post. */
    private void unpair(String link) {
        String other = addresses.remove(link);
        if (other != null) addresses.remove(other);
    }

    private static final java.util.regex.Pattern NUMBERED =
        java.util.regex.Pattern.compile("(?:https://substack\\.com)?/(?:home|inbox)/post/(?:p-)?(\\d+)");

    /** Substack writes one post by its number in four ways. Pairs and new marks use only this one. */
    private static String numbered(String link) {
        var post = NUMBERED.matcher(link);
        if (post.matches()) return "https://substack.com/home/post/p-" + post.group(1);
        return link.startsWith("/") ? "https://substack.com" + link : link;
    }

    /** The ways this link may stand in the marks. Older versions kept a post's number as the page happened to write it. */
    private static List<String> forms(String link) {
        var post = NUMBERED.matcher(link);
        if (!post.matches()) return List.of(link);
        String home = "https://substack.com/home/post/", inbox = "https://substack.com/inbox/post/", id = post.group(1);
        return List.of(home + "p-" + id, home + id, inbox + "p-" + id, inbox + id);
    }

    /** Every link the inbox may name this post by. */
    java.util.Set<String> links(JSONObject row) { return links(numbered(Shelf.link(row))); }

    private java.util.Set<String> links(String link) {
        java.util.Set<String> links = new java.util.LinkedHashSet<>(List.of(link));
        String other = addresses.get(link);
        if (other != null) links.add(other);
        return links;
    }

    /** An opened post is no longer new. Only this phone knows. Nothing goes to Substack. */
    private void readNow(String path) {
        if (note || readHere == null || markStore == null || !proven() || Erasure.closed(anchorOwner)) return;
        // A link in the post's header can lead to another post, so it counts only once the page says that it is this one.
        if (page.optBoolean("same")) address(path, page.optString("source"));
        List<String> links = new ArrayList<>();
        for (String link : links(numbered(path))) if (Library.allowed(link) && !hasRead(link)) links.add(link);
        if (links.isEmpty() || !intact("read")) return;
        readHere.change(links, true);
        opened.addAll(links);
        markStore.edit().putString("read", readHere.snapshot()).apply();
    }

    /** Another order or list was asked for, so opened posts count as read in it. */
    void settleRead() { opened.clear(); }

    /** Read, but opened from this very list, so it may stay in it. */
    private boolean openedHere(JSONObject row) {
        for (String link : links(row)) if (opened.contains(link)) return true;
        return false;
    }

    private boolean unreadHere(JSONObject row) { return !isRead(row) || openedHere(row); }

    /** Marks and listening history show and change only while Substack confirms whose they are. */
    boolean proven() { return anchorOwner != null && anchorOwner.equals(app.owner()); }

    boolean confirmed() {
        if (!proven()) notice(Shelf.UNCONFIRMED);
        return proven();
    }

    /** Whether the name of this episode may show. Without an account a kept one needs Substack's own word that it is open. */
    boolean named(JSONObject row) {
        if (proven() || Access.marked(row)) return true;
        Tape tape = app.playback.tape;
        boolean playing = tape.playing(Downloads.id(row));
        return playing ? tape.open() : !app.kept(row);
    }

    private void loadMarks(String owner) {
        if (app.shut(owner)) {
            markStore = null;
            positions = null;
            readHere = new ReadingMarks("");
            archived = new ReadingMarks("");
            hidden = new ReadingMarks("");
            return;
        }
        markStore = Prefs.of(app, "reading-marks-" + owner);
        readHere = new ReadingMarks(markStore.getString("read", ""));
        archived = new ReadingMarks(markStore.getString("archive", ""));
        hidden = new ReadingMarks(markStore.getString("hidden", ""));
        positions = Positions.of(app.getApplicationContext(), owner);
    }

    void recordProgress(String owner, String route, String previousKey, JSONObject state) {
        if (page == null || !route.equals(page.optString("path")) || !owner.equals(anchorOwner) || positions == null) return;
        positions.observe(route, previousKey, state);
    }

    void saveProgress() { if (positions != null) positions.save(); }

    void markPlayed(JSONObject row, boolean played) {
        if (positions == null || !confirmed() || !positions.mark(row, played)) return;
        refilter();
        notice(played ? "Marked as played" : "Marked as not played", "Undo", () -> markPlayed(row, !played));
    }

    boolean played(JSONObject row) {
        EpisodeProgress.Position at = position(row);
        return at != null && at.ended();
    }

    EpisodeProgress.Position position(JSONObject row) {
        return positions == null || !proven() ? null : positions.get(row);
    }

    String heard(JSONObject row) {
        EpisodeProgress.Position at = "episode".equals(row.optString("kind")) ? position(row) : null;
        return (at == null ? "" : at.toString()) + (app.shelf != null && app.shelf.downloads.has(row));
    }

    /** Damaged marks can be read and stay on the phone as they are. Nothing is written over them. */
    private boolean intact(String key) { return ReadingMarks.whole(markStore.getAll().get(key)); }

    private boolean changeable(String key) {
        if (intact(key)) return true;
        notice("These marks are damaged on this phone, so they stay as they are");
        return false;
    }

    void updateMarks(ReadingMarks marks, Collection<String> links, boolean add, String feedback) {
        if (page == null || app.heldBack() || markStore == null || !confirmed()) return;
        String key = marks == readHere ? "read" : marks == archived ? "archive" : "hidden";
        if (!changeable(key)) return;
        String before = marks.snapshot();
        if (add) marks.change(links, true);
        else if (marks != readHere) marks.change(links, false); // These lists look a post up by its one stored link.
        else for (String link : links) marks.change(forms(link), false); // An older mark would leave the post read.
        String after = marks.snapshot();
        if (before.equals(after)) return;
        markStore.edit().putString(key, after).apply();
        refilter();
        if (feedback != null) notice(feedback, "Undo", () -> {
            if (page == null || markStore == null || !confirmed() || marks != readHere && marks != archived && marks != hidden || !changeable(key)) return;
            markStore.edit().putString(key, before).apply();
            loadMarks(anchorOwner);
            refilter();
        });
    }

    /** What the person has just hidden. A line stands in its place until the list is drawn anew, so nothing moves under the finger. */
    private final java.util.Set<String> putAway = new java.util.HashSet<>();

    /** Whether a line stands here for a row that was hidden a moment ago. */
    boolean putAway(JSONObject row) {
        if (putAway.isEmpty() || category.equals("Hidden here") || !Topics.feed(destination)) return false;
        String link = Shelf.link(row);
        return putAway.contains(link) && hidden != null && hidden.contains(link);
    }

    /** Hides a row of a feed, or brings it back, in the place where it stands. */
    void hide(String link, boolean gone) {
        if (gone) putAway.add(link);
        updateMarks(hidden, Collections.singleton(link), gone, null);
    }

    void markLoadedRead() {
        if (!inbox() || visibleRows == null || app.heldBack() || markStore == null || !changeable("read")) return;
        List<String> links = new ArrayList<>();
        int posts = 0;
        for (int i = 0; i < visibleRows.length(); i++) {
            JSONObject row = visibleRows.optJSONObject(i);
            if (!Library.allowed(Shelf.link(row)) || isRead(row)) continue;
            links.addAll(links(row));
            posts++;
        }
        if (links.isEmpty()) { notice("Everything here is read"); return; }
        contents = readerDialog().setTitle(posts == 1 ? "Mark 1 post as read?" : "Mark " + posts + " posts as read?")
            .setMessage("They stay in the inbox. This changes them on this phone only.")
            .setPositiveButton("Mark as read", (d, i) -> updateMarks(readHere, links, true, "Marked as read"))
            .setNegativeButton("Cancel", null).show();
    }

    // Filters

    private void filterRows() {
        Listed now = filtered(rows());
        visibleRows = now.rows;
        begun = now.begun;
    }

    /** What the filters, the order and the search of this list leave of some rows. */
    private Listed filtered(JSONArray source) {
        if (source != null && note && (newest || category.equals("Oldest"))) {
            List<JSONObject> replies = new ArrayList<>();
            JSONArray sorted = new JSONArray();
            for (int i = 0; i < source.length(); i++) {
                JSONObject block = source.optJSONObject(i);
                if ("reply".equals(block.optString("kind"))) replies.add(block);
                else sorted.put(block);
            }
            Talk.sortThreads(replies, !newest);
            for (JSONObject reply : replies) sorted.put(reply);
            return new Listed(sorted, 0);
        }
        boolean inInbox = inbox(), home = Topics.feed(destination);
        String query = localQuery.toLowerCase(Locale.ROOT);
        if (source != null && subscriptions()) { if (proven()) places.subscribed(source); return new Listed(subscribed(source, query), 0); }
        if (source == null || article || !inInbox && !home && query.isEmpty() && "All".equals(category) && !newest && !destination.startsWith("/inbox/podcasts")) {
            return new Listed(source, 0);
        }
        ArrayList<JSONObject> matches = new ArrayList<>();
        int going = 0;
        for (int i = 0; i < source.length(); i++) {
            JSONObject row = source.optJSONObject(i);
            if (inInbox || home) {
                String link = Shelf.link(row);
                if (inInbox && archived.contains(link) != category.equals("Archived here")) continue;
                if (home && hidden.contains(link) != category.equals("Hidden here") && !putAway(row)) continue;
                if ((category.equals("Unread here") || onlyUnread) && !unreadHere(row)) continue;
                if (onlyPaid && !row.optBoolean("paid") || !onlyFrom.isEmpty() && !onlyFrom.equals(source(row))) continue;
            }
            if (!query.isEmpty()) {
                String value = row.optString("author") + " " + row.optString("title") + " " + row.optString("text") + " " +
                    row.optString("pub") + " " + row.optString("others");
                if (!value.toLowerCase(Locale.ROOT).contains(query)) continue;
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
            matches.sort((a, b) -> Long.compare(b.optLong(time), a.optLong(time)));
        }
        if (destination.equals("/activity") || marksNew() && prefs.getBoolean("unreadFirst", false)) {
            // Looking up a read mark checks several URL forms. Do it once per item and keep both groups stable.
            ArrayList<JSONObject> unread = new ArrayList<>(matches.size()), read = new ArrayList<>();
            for (JSONObject row : matches) (fresh(row) ? unread : read).add(row);
            unread.addAll(read);
            matches = unread;
        }
        if (MainActivity.isPodcastList(destination)) {
            if (prefs.getBoolean("hidePlayed", false)) matches.removeIf(this::played);
            if (prefs.getBoolean("oldestFirst", false)) Collections.reverse(matches);
        }
        if (destination.equals("/inbox/podcasts")) {
            // The shows stand in their own row above, unless the person looks for one.
            if (query.isEmpty()) matches.removeIf(Reader::directory);
            ArrayList<JSONObject> begun = new ArrayList<>(), others = new ArrayList<>();
            for (JSONObject row : matches) (started(row) ? begun : others).add(row);
            going = begun.size();
            begun.addAll(others);
            matches = begun;
        }
        return new Listed(new JSONArray(matches), going);
    }

    private static boolean directory(JSONObject row) { return "directory".equals(row.optString("kind")); }

    static String source(JSONObject row) { return row.optString("pub", row.optString("author")); }

    /** The reader's own list of publications, which Substack keeps under their profile. */
    boolean subscriptions() { return own() && destination.endsWith("/reads"); }

    /** Paid first, then free, then those Substack's page gave no plan for. */
    private JSONArray subscribed(JSONArray source, String query) {
        ArrayList<JSONObject> found = new ArrayList<>();
        for (int i = 0; i < source.length(); i++) {
            JSONObject row = source.optJSONObject(i);
            if ((row.optString("title") + " " + row.optString("text")).toLowerCase(Locale.ROOT).contains(query)) found.add(row);
        }
        if (prefs.getBoolean("subscriptionsByName", false)) {
            java.text.Collator names = java.text.Collator.getInstance();
            found.sort((a, b) -> names.compare(a.optString("title"), b.optString("title")));
        }
        found.sort(java.util.Comparator.comparingInt(row -> List.of("Paid", "Free", "").indexOf(plan(row))));
        return new JSONArray(found);
    }

    static String plan(JSONObject row) {
        return switch (row.optString("plan")) { case "paid", "founding" -> "Paid"; case "free" -> "Free"; default -> ""; };
    }

    /** An episode that was begun and not finished. */
    boolean started(JSONObject row) {
        EpisodeProgress.Position at = "episode".equals(row.optString("kind")) ? position(row) : null;
        return at != null && !at.ended();
    }

    /** Substack's inbox doesn't say which posts are new, so there it's every post that wasn't read here. */
    private boolean fresh(JSONObject row) { return row.optBoolean("unread", inbox()) && (!inbox() || unreadHere(row)); }

    /** Shows the loaded items again after a filter changed, from the top. */
    void refreshFilter() { refreshFilter(true); }

    private void refreshFilter(boolean latest) {
        if (page == null || adapter == null) return;
        if (!MainActivity.sensitive(destination)) {
            previous.remove(destination);
            previous.put(destination, new Filters(localQuery, category, newest));
            trim(previous, 25);
        }
        if (latest) { putAway.clear(); takePending(); }
        filterRows();
        if (pendingHome != null) offerNew(visibleRows, filtered(pendingHome.optJSONArray("rows")).rows);
        adapter.notifyDataSetChanged();
        fillEpisodes();
        fillPicks();
        if (requests != null) requests.setVisibility(category.equals("All") ? View.VISIBLE : View.GONE);
        list.setSelection(0);
        settleMore();
        bars.strip();
    }

    /** The same after the person marked or put away a row, but they stay where they were. A list that waits goes on waiting. */
    private void refilter() {
        rememberAnchor();
        refreshFilter(false);
        resolveAnchor(destination);
        restoreListPosition();
    }

    void pick(String choice) {
        if (choice.equals(category)) { toTop(); return; }
        app.unask();
        rememberAnchor();
        opened.clear();
        category = choice;
        refreshFilter();
        if (list != null) Motion.fadeIn(list);
        if (page != null) {
            resolveAnchor(destination);
            restoreListPosition();
        }
        bars.draw();
    }

    void order(boolean newestFirst) {
        newest = newestFirst;
        refreshFilter();
    }

    private static <K> void trim(LinkedHashMap<K, ?> map, int most) {
        while (map.size() > most) map.remove(map.keySet().iterator().next());
    }

    // Where the reader is

    private String targetAt(int row) {
        JSONObject block = visibleRows.optJSONObject(row);
        if (block == null) return "";
        String target = block.optString("target");
        if (!target.isEmpty()) return target;
        if (!article) return "";
        // The same paragraph can move when the media strip arrives late.
        return block.optString("kind") + ":" + block.optString("text").hashCode();
    }

    void rememberAnchor() {
        if (page == null || list == null || list.getChildCount() == 0 || pendingPosition >= 0) return;
        int index = list.getFirstVisiblePosition();
        int row = index - list.getHeaderViewsCount();
        String target = targetAt(row);
        int occurrence = 0;
        if (!target.isEmpty()) for (int i = 0; i < row; i++) if (target.equals(targetAt(i))) occurrence++;
        String key = page.optString("path") + "#" + category;
        anchors.remove(key);
        anchors.put(key, new Anchor(index, list.getChildAt(0).getTop(), target, occurrence));
        trim(anchors, 25);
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
                // Someone at the very top stays there, so a line that now stands above the first row is seen.
                if (i == 0 && anchor.index == 0 && anchor.top >= 0) pendingPosition = pendingOffset = 0;
                return;
            }
        }
    }

    private void restoreListPosition() {
        if (pendingPosition < 0 || list == null) return;
        if (pendingPosition <= adapter.getCount() + list.getHeaderViewsCount()) list.setSelectionFromTop(pendingPosition, pendingOffset);
        pendingPosition = -1;
    }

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

    void scrollTo(int row, int from) {
        if (list == null) return;
        if (Math.abs(row - list.getFirstVisiblePosition()) > 12) list.setSelection(row + (row > list.getFirstVisiblePosition() ? -3 : 3));
        list.smoothScrollToPositionFromTop(row, from, 320);
    }

    /** The order each part of the inbox was shown in. */
    private final java.util.Map<String, Sequence> orders = new java.util.HashMap<>();

    private static boolean steady(String path) { return java.util.Arrays.asList(Bars.INBOX).contains(path); }

    /** Asking for the top of the inbox takes the order of Substack's last answer. */
    private void settleOrder() {
        Sequence order = page == null || preview || list == null ? null : orders.get(page.optString("path"));
        if (order == null || !order.differs()) return;
        JSONArray rows = new JSONArray();
        for (int i = 0; i < rows().length(); i++) rows.put(rows().opt(i));
        if (!order.release(rows)) return;
        turn(with(page, rows));
        keep(page);
        filterRows();
        adapter.notifyDataSetChanged();
    }

    void toTop() {
        app.unask();
        arrive();
        if (pendingHome != null) showNew(true);
        settleOrder();
        if (!opened.isEmpty() && inbox() && !preview) {
            opened.clear();
            freshen();
        }
        if (list != null) scrollTo(0, 0);
    }

    void destination(String path) {
        you.moved(path);
        if (!destination.equals(path)) {
            Filters saved = previous.get(path);
            localQuery = saved == null ? "" : saved.query;
            category = saved == null ? "All" : saved.category;
            newest = saved != null && saved.newest;
            articlePosition = articleOffset = 0;
            pendingPosition = -1;
            bars.stopSearch();
        }
        if (nextCategory != null) { category = nextCategory; nextCategory = null; }
        destination = path;
        article = MainActivity.isDetail(path);
        note = article && path.contains("/note/");
        if (!article) { articlePosition = 0; articleOffset = 0; }
    }

    JSONArray rows() { return page == null ? null : page.optJSONArray("rows"); }

    /** The article or note on screen, as a row that can be liked, saved and shared. */
    JSONObject original() {
        try {
            JSONObject about = page == null ? null : page.optJSONObject("about");
            JSONObject row = about == null ? new JSONObject() : new JSONObject(about.toString());
            row.put("target", destination).put("kind", note ? "note" : "post");
            // What Substack knows of the page itself names its time otherwise than a row in a list.
            if (!row.has("stamp") && row.has("date")) row.put("stamp", row.optLong("date"));
            String text = "", author = row.optString("author", row.optString("by"));
            for (int i = 0; rows() != null && i < rows().length(); i++) {
                JSONObject block = rows().optJSONObject(i);
                String kind = block.optString("kind");
                if (kind.equals("actions")) break;
                if (kind.equals("byline") && author.isEmpty()) author = block.optString("author");
                if (text.isEmpty() && (kind.equals("title") || kind.equals("p") || kind.equals("item"))) text = block.optString("text");
            }
            if (row.optString("text").isEmpty()) row.put("text", text);
            return row.put("author", author);
        } catch (org.json.JSONException invalid) { return new JSONObject(); }
    }

    String currentLink() { return "https://substack.com" + destination; }

    int countReplies() {
        int count = 0;
        for (int i = 0; rows() != null && i < rows().length(); i++) if ("reply".equals(rows().optJSONObject(i).optString("kind"))) count++;
        return count;
    }

    void sortReplies() {
        contents = readerDialog().setTitle("Sort replies")
            .options(new String[]{"Top", "Newest", "Oldest"}, newest ? 1 : category.equals("Oldest") ? 2 : 0, (d, i) -> {
                d.dismiss();
                category = i == 2 ? "Oldest" : "All";
                order(i == 1);
            }).show();
    }

    String sectionName() {
        if (destination.startsWith("/search/")) return "Search";
        if (destination.startsWith("/inbox/podcasts/show/")) {
            JSONObject first = rows() == null ? null : rows().optJSONObject(0);
            String show = first == null ? "" : first.optString("pub", first.optString("author"));
            return show.isEmpty() ? "Show" : show;
        }
        if (destination.startsWith("/inbox/podcasts")) return "Podcasts";
        if (destination.startsWith("/inbox")) return "Inbox";
        if (subscriptions()) return "Subscriptions";
        if (MainActivity.isProfile(destination)) return page == null ? "Profile" : destination.split("/")[1];
        if (Topics.branch(destination)) return topics.title(destination);
        return switch (destination) {
            case Topics.FOLLOWING -> "Following";
            case "/chat" -> "Chat";
            case "/activity" -> "Activity";
            case "/settings" -> "Settings";
            default -> "Substack";
        };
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
                title = source.returnTitle(headline());
            }
        }
        return new WebsiteSheet(title, detail, paper, accent);
    }

    String headline() {
        for (int i = 0; rows() != null && i < rows().length(); i++)
            if ("title".equals(rows().optJSONObject(i).optString("kind"))) return rows().optJSONObject(i).optString("text");
        return "";
    }

    // Moving between pages

    /** Remembers the card a page is opened from, so the page can grow out of it. */
    void travel(View from) { card = from == null ? null : Motion.bounds(from, stage); }

    void arrive(Stage.Move move, String target, String leaving) {
        Rect from = null;
        unreadable = "";
        if (move == Stage.Move.PUSH && card != null) {
            origins.remove(target);
            origins.put(target, card);
            trim(origins, 24);
            from = card;
        } else if (move == Stage.Move.POP) from = origins.remove(leaving);
        card = null;
        stage.prepare(move, from);
    }

    /** When Substack first gave a page that is still held. One that comes again unchanged was there then too. */
    private final java.util.Map<JSONObject, Long> loaded = new java.util.WeakHashMap<>();

    /** Puts new content on the page that is open. Rows that stay from before make it as old as they are. */
    private void turn(JSONObject next) {
        Long since = loaded.get(page);
        if (since != null) loaded.putIfAbsent(next, since);
        page = next;
    }

    private String lastLoaded() {
        Long at = loaded.get(page);
        if (at == null) return "You're offline. This is what was loaded last.";
        java.time.ZoneId zone = java.time.ZoneId.systemDefault();
        boolean today = java.time.Instant.ofEpochMilli(at).atZone(zone).toLocalDate().equals(java.time.LocalDate.now(zone));
        return "You're offline. Showing what was here " + (today ? "at " : "on ") + android.text.format.DateUtils.formatDateTime(app, at,
            android.text.format.DateUtils.FORMAT_SHOW_TIME | (today ? 0 : android.text.format.DateUtils.FORMAT_SHOW_DATE | android.text.format.DateUtils.FORMAT_ABBREV_MONTH)) + ".";
    }

    /** An earlier copy of the page, shown while the live one loads. The caller proves the account first. */
    JSONObject keptPage(String path) { return MainActivity.sensitive(path) ? null : kept.get(path); }

    private void keep(JSONObject data) {
        String path = data.optString("path");
        if (MainActivity.sensitive(path) || path.equals("/settings")) return;
        kept.remove(path);
        kept.put(path, data);
        trim(kept, 8);
    }

    void preview(JSONObject data) {
        String part = part(data.optString("path")), said = health.get(part);
        show(data, true);
        // An earlier copy says nothing about how the site reads now.
        if (said == null) health.remove(part); else health.put(part, said);
        preview = true;
        refreshing(true);
    }

    /** Whether an earlier copy stands in for a page that is still loading. */
    boolean previewing() { return preview; }

    void refreshing(boolean on) {
        progress.setIndeterminate(on);
        if (on) unanswered = false;
        if (on) progress.setVisibility(View.VISIBLE);
        else progress.setVisibility(article && !note && page != null ? View.VISIBLE : View.GONE);
    }

    // Pages that stay built

    /** One page as it was drawn, and what it needs to go on from there. */
    private static final class Built {
        final View sheet;
        final Kit kit;
        final JSONObject drawn;
        final boolean offline;
        ListView list;
        BaseAdapter adapter;
        JSONObject page, pending;
        JSONArray rows;
        int begun;
        TextView more, pill;
        LinearLayout blank;
        /** The number of drafts below the person's own posts. */
        TextView drafts;
        LinearLayout episodes;
        ShowRow picks;
        FrameLayout picksTop, picksEnd;
        boolean picksStay;
        View requests;
        String category;
        boolean newest;
        /** The list asked for a row while the page was covered and got an empty one. */
        boolean gaps;

        Built(View sheet, Kit kit, JSONObject drawn, boolean offline) {
            this.sheet = sheet;
            this.kit = kit;
            this.drawn = drawn;
            this.offline = offline;
        }

        /** What sits above and below the rows is drawn once, so a page whose own facts changed has to be drawn again. */
        boolean whole() {
            for (String fact : new String[]{"about", "people", "end"})
                if (drawn != page && !String.valueOf(drawn.opt(fact)).equals(String.valueOf(page.opt(fact)))) return false;
            return true;
        }
    }

    private Built open;
    private final LinkedHashMap<String, Built> built = new LinkedHashMap<>();

    /** The person moves on. The page is dropped, but it stays built under the next one. */
    void leave() {
        hold();
        clear();
    }

    /**
     * Keeps the page as it is for when the person comes back. It is hidden until the same account has answered again.
     * Private areas, articles and a list that is being searched are not kept.
     */
    private void hold() {
        Built one = open;
        if (one == null || page == null || article || copied() != null || subscriptions() || MainActivity.sensitive(page.optString("path"))
            || destination.equals("/settings") || !localQuery.isEmpty() || !onlyFrom.isEmpty() || onlyUnread || onlyPaid) return;
        list.smoothScrollBy(0, 0); // Ends a fling.
        one.list = list;
        one.adapter = adapter;
        one.page = page;
        one.pending = pendingHome;
        one.rows = visibleRows;
        one.begun = begun;
        one.more = more;
        one.pill = pill;
        one.blank = blank;
        one.episodes = episodesLine;
        one.picks = picks;
        one.picksTop = picksTop;
        one.picksEnd = picksEnd;
        one.picksStay = picksStay;
        one.requests = requests;
        one.category = category;
        one.newest = newest;
        if (!one.whole()) return;
        String path = page.optString("path");
        unbuild(path);
        built.put(path, one);
        stage.keep(one.sheet);
        if (built.size() > 3) unbuild(built.keySet().iterator().next());
    }

    private void unbuild(String path) {
        Built one = built.remove(path);
        if (one != null) stage.drop(one.sheet);
    }

    /** Lets go of every covered page. */
    void unbuild() {
        for (Built one : built.values()) stage.drop(one.sheet);
        built.clear();
    }

    /** Shows a page that stayed built, at the row where it was left. False when it has to be drawn. */
    private boolean bringBack(String path) {
        Built one = built.get(path);
        if (one == null) return false;
        if (one.kit != kit || one.sheet.getParent() != stage || one.offline != app.offline() || !one.category.equals(category)
            || one.newest != newest || !localQuery.isEmpty()) { unbuild(path); return false; }
        clear();
        built.remove(path);
        open = one;
        page = one.page;
        pendingHome = one.pending;
        list = one.list;
        adapter = one.adapter;
        visibleRows = one.rows;
        begun = one.begun;
        more = one.more;
        pill = one.pill;
        blank = one.blank;
        episodesLine = one.episodes;
        picks = one.picks;
        picksTop = one.picksTop;
        picksEnd = one.picksEnd;
        picksStay = one.picksStay;
        requests = one.requests;
        lastMessage = null;
        article = note = false;
        listPath = path;
        pendingPosition = -1;
        bars.draw();
        showRows(one.sheet);
        settleMore();
        countDrafts();
        app.restoreExpansion();
        if (one.gaps) {
            one.gaps = false;
            adapter.notifyDataSetChanged();
            resolveAnchor(path);
            restoreListPosition();
        }
        if (path.equals("/explore")) topics.again();
        dock();
        refreshing(false);
        return true;
    }

    /** Draws again only what no longer fits: rows that were marked or moved since, and cards that say something else now. */
    private void freshen() {
        if (article || page == null || list == null) return;
        boolean restore = !scrolling && list.getChildCount() > 0;
        if (restore) rememberAnchor();
        JSONArray before = visibleRows;
        int going = begun;
        Listed now = filtered(rows());
        // Rows the person put away are gone at once. Any other change on screen waits like one that Substack sends.
        if (before != null && !fits(now) && !fewer(before, now.rows)) {
            if (pendingHome == null) pendingHome = page;
            offerNew(before, filtered(pendingHome.optJSONArray("rows")).rows);
        } else { visibleRows = now.rows; begun = now.begun; }
        if (!alike(before, visibleRows)) {
            adapter.notifyDataSetChanged();
            fillEpisodes();
            settleMore();
            if (restore) { resolveAnchor(page.optString("path")); restoreListPosition(); }
        } else {
            visibleRows = before;
            begun = going;
            if (stale()) adapter.notifyDataSetChanged();
        }
        if (destination.equals("/explore")) topics.again();
    }

    /** Whether a list is an earlier one without some of its rows. */
    private static boolean fewer(JSONArray before, JSONArray now) {
        int next = 0;
        for (int i = 0; i < before.length() && next < now.length(); i++) if (before.opt(i) == now.opt(next)) next++;
        return next == now.length();
    }

    private static boolean alike(JSONArray one, JSONArray other) {
        if (one == other) return true;
        if (one == null || other == null || one.length() != other.length()) return false;
        for (int i = 0; i < one.length(); i++) if (one.opt(i) != other.opt(i)) return false;
        return true;
    }

    private boolean stale() {
        int from = list.getFirstVisiblePosition() - list.getHeaderViewsCount();
        for (int i = 0; i < list.getChildCount(); i++) {
            int index = from + i;
            if (index >= 0 && index < visibleRows.length() && cards.stale(list.getChildAt(i), visibleRows.optJSONObject(index), index)) return true;
        }
        return false;
    }

    /** Drops the page. What is on stage stays there until the next page takes its place. */
    void clear() {
        coming = lacking = null;
        putAway.clear();
        capturePosition();
        talk.clear();
        stopVoice();
        if (contents != null && !contents.plain()) { contents.dismiss(); contents = null; } // A plain menu belongs to no page.
        story.clear();
        scrolling = false;
        list = null;
        episodesLine = null;
        picks = null;
        picksTop = picksEnd = null;
        picksStay = false;
        adapter = null;
        more = null;
        blank = null;
        open = null;
        page = null;
        pendingHome = null;
        pill = null;
        visibleRows = null;
        confirmed = preview = false;
        refreshing(false);
        if (dock.getChildCount() != 0) dock.removeAllViews();
    }

    /** Ends a move now, so the page that was open is off the screen. */
    void settle() { coming = null; stage.finish(); }

    /** How often the proof behind the screen ended. An editor that was opened before the last time takes nothing more. */
    private long proofs;
    long proofs() { return proofs; }
    void expire() { proofs++; }

    /** Takes everything private off the screen at once. The page may stay built, and then it is hidden. */
    void wipe() { wipe(false); }

    void wipe(boolean asks) {
        expire();
        hush();
        screen.letGo();
        leave();
        Panel.takeAway(asks);
        places.clear();
        Snack.clear(app);
        stage.wipe(shapes);
    }

    /**
     * Whether the header, the tabs and the footer belong on the screen. They stay while the account that was open is
     * checked again. Without an account, and once the check has failed, the page stands alone.
     */
    boolean framed() {
        if (page != null || confirmed || app.owner() != null) return true;
        return app.expected() && lastMessage != null && !java.util.Set.of("Welcome", "Signed out", "Unsure").contains(lastMessage)
            && (!lastRetry || app.offline() || !nameless(lastMessage));
    }

    /** Whether the page has given up and offers to try again. */
    boolean stuck() { return lastRetry; }

    /** Draws the bars again. They change only where they say something new. */
    void frame() { bars.draw(); }

    /** The placeholders on stage, and what they were made for. They hold nothing private, so they may stay through a check. */
    private View shapes;
    private String shapesFor = "";

    boolean hasRows() { return page != null || confirmed; }
    static final String UNFINISHED = "Sign-in didn't finish";
    /** No page named the account in time. That says nothing about being signed in or out. */
    static final String UNCONFIRMED = "Your account couldn't be confirmed";
    private static boolean nameless(String status) { return status.equals(UNFINISHED) || status.equals(UNCONFIRMED); }
    boolean waitingForFirstPage() { return LOADING.equals(lastMessage); }
    void message(String status, boolean retry) { message(status, retry, false); }

    /** The address Substack says holds nothing, and the last one asked about. */
    private String gone = "", asked = "";
    private record Origin(String target, Publication pub, String name, String logo) { }
    /** Whose post was opened last, as its row said. A post that was removed can no longer say it. */
    private Origin origin;

    void leftFor(String target, JSONObject row) {
        Publication pub = Publication.from(row.optString("home", row.optString("source")));
        String name = row.optString("pub");
        origin = pub == null || name.isBlank() ? null : new Origin(target, pub, name, row.optString("logo"));
    }

    /** The saved copy that could not be read, so it is not tried again on its own. */
    private String unreadable = "";

    /** Substack shows something in the list of paid episodes, and nobody knows yet how to read it. */
    private static final String UNCLEAR = "Open this list on Substack";
    /** Substack's page didn't name the topic or ranking that was asked for, so its list may be another one. */
    static final String UNNAMED = "This list couldn't be confirmed";
    private static final String HELD = "This copy can't open offline yet", WITHHELD = "This copy shows once Substack confirms your account";

    private static boolean held(String status) { return status.equals(HELD) || status.equals(WITHHELD); }

    /** Whether what is open is the copy kept on this phone. */
    boolean opensCopy() { return copied() != null; }
    private JSONObject copied() { return page != null && page.has("copied") ? page : null; }

    /** Shows the copy kept on this phone. False when there is none. */
    boolean openCopy() {
        Shelf shelf = app.shelf;
        String link = currentLink();
        if (shelf == null || link.equals(unreadable) || !shelf.copies.has(link) || shelf.opened() && !shelf.has(link)) return false;
        message(LOADING, false);
        // A copy whose post was taken out of Saved may still be on its way out. The list decides.
        shelf.whenOpen(opened -> {
            if (app.shelf != shelf || !link.equals(currentLink()) || page != null) return;
            if (!opened || !shelf.has(link)) { unreadable = link; message("The copy on this phone can't be read", true); return; }
            shelf.copies.read(link, copy -> {
                if (app.shelf != shelf || !link.equals(currentLink()) || page != null) return;
                if (copy == null) { unreadable = link; message("The copy on this phone can't be read", true); return; }
                if (!shelf.mine() && (!Copies.everyone(copy) || shelf.withheld(link))) { unreadable = link; message(shelf.withheld(link) ? WITHHELD : HELD, true); return; }
                artwork.clear();
                artwork.from(shelf.copies.pictures(link));
                show(copy);
            });
        });
        return true;
    }

    /** A page that didn't open may be slow, or it may not exist. Substack's public answer tells which. */
    private void lookFor(String target) {
        if (target.equals(asked)) return;
        asked = target;
        String last = target.substring(target.lastIndexOf('/') + 1), number = last.replaceFirst("^[pc]-", "");
        boolean person = MainActivity.isProfile(target);
        if (person) last = target.split("/")[1].replaceFirst("^@", "");
        if (person ? !last.matches("[\\w.-]{1,80}") || target.startsWith("/profile/") : !number.matches("[0-9]{1,24}")) return;
        Wire.read("https://substack.com/api/v1/" + (person ? "user/" + last + "/public_profile"
            : (target.contains("/note/") ? "reader/comment/" : "posts/by-id/") + number), reply -> {
            if (reply.data() == null && !reply.gone()) asked = "";
            if (!reply.gone() || !target.equals(destination) || page != null) return;
            gone = target;
            if (lastRetry) message(lastMessage, true, confirmed, nothing);
        });
    }

    /** Substack says nothing is at the open address. */
    boolean missed() { return page == null && !gone.isEmpty() && gone.equals(destination); }

    private View missing() {
        String link = currentLink();
        Origin whose = origin;
        TextView saved = app.shelf != null && (app.shelf.mine() && app.shelf.has(link) || app.shelf.copies.has(link))
            ? kit.button("Read your saved copy", "bookmark", Kit.Look.OUTLINED, false, () -> { if (app.shelf != null && !openCopy()) app.shelf.copy(link); }) : null;
        if (MainActivity.isProfile(destination)) return kit.empty(true, "Nobody here", "The profile was removed, or the handle changed.");
        if (note) return kit.empty(true, "This note isn't here", "The writer removed it, or it was never public.",
            kit.button("Back to Home", null, Kit.Look.FILLED, false, () -> app.navigate("/")), saved);
        return kit.empty(true, "This post isn't here any more", "Substack has nothing at this address now.",
            proven() && whose != null && whose.target.equals(destination)
                ? kit.button("Go to " + whose.name, null, Kit.Look.FILLED, false, () -> places.open(whose.pub, whose.name, whose.logo)) : null, saved);
    }

    void message(String status, boolean retry, boolean verified) { message(status, retry, verified, false); }

    private void message(String status, boolean retry, boolean verified, boolean empty) {
        if ("Welcome".equals(status)) { welcome(); return; }
        clear();
        lastMessage = status;
        lastRetry = retry;
        confirmed = verified;
        nothing = empty;
        bars.draw();
        if (!retry) {
            String now = System.identityHashCode(kit) + destination;
            if (shapes != null && now.equals(shapesFor) && stage.holds(shapes)) return;
            shapesFor = now;
            // A new tab is already selected in the bars. Avoid overlapping two full-screen layers while
            // the browser is laying out its next document. Details still keep their push and Back motion.
            if (stage.prepared() == Stage.Move.NEXT || stage.prepared() == Stage.Move.PREVIOUS)
                stage.prepare(Stage.Move.NONE, null);
            stage.show(shapes = waiting());
            return;
        }
        boolean offline = app.offline();
        if (offline && article && openCopy()) return;
        if (!offline && (article || MainActivity.isProfile(destination))) {
            if (destination.equals(gone)) { stage.show(kit.scroll(missing())); return; }
            lookFor(destination);
        }
        // Without an account there is nobody to open Chat or Activity for.
        boolean home = !offline && MainActivity.sensitive(destination) && !app.expected();
        TextView again = kit.button(home ? "Go to Home" : "Try again", home ? "home" : "refresh", Kit.Look.FILLED, false, app::again);
        TextView site = kit.button("Open original page", "globe", Kit.Look.OUTLINED, false, () -> app.site(null));
        noteHealth(status);
        String[] words = words(status, offline);
        TextView saved = app.hasKept() ? kit.button("Open Saved", "bookmark", Kit.Look.OUTLINED, false, app::openSaved) : null;
        TextView episodes = app.shelf == null || app.shelf.downloads.list().isEmpty() ? null
            : kit.button("Open Downloads", "download", Kit.Look.OUTLINED, false, this::downloads);
        View[] actions = verified && !words[2].isEmpty() ? blankActions(words[2]) :
            offline ? new View[]{again, saved, episodes} :
            status.equals(UNFINISHED) ? new View[]{kit.button("Sign in on Substack", Kit.Look.FILLED, () -> app.site("/sign-in")),
                kit.button("Look around first", Kit.Look.OUTLINED, () -> app.startVisit("/explore")), saved, site} :
            status.equals(UNCONFIRMED) ? new View[]{again,
                home || destination.equals("/") ? null : kit.button("Go to Home", "home", Kit.Look.OUTLINED, false, () -> app.navigate("/")),
                kit.button("Sign in on Substack", Kit.Look.OUTLINED, () -> app.site("/sign-in")), saved, site} :
            status.equals(UNCLEAR) ? new View[]{kit.button("Open original page", "globe", Kit.Look.FILLED, false, () -> app.site(null)), episodes,
                kit.button("Try again", "refresh", Kit.Look.OUTLINED, false, app::again)} :
            new View[]{again,
                Topics.branch(destination) ? kit.button("Search", "search", Kit.Look.OUTLINED, false, this::search) : null,
                podcasts() ? episodes : null, podcasts() || MainActivity.sensitive(destination) ? null : saved, site};
        LinearLayout box = kit.empty(!verified || words[2].isEmpty() && !status.equals(UNCLEAR), words[0], words[1], actions);
        LinearLayout whole = kit.column();
        if (offline) whole.addView(kit.banner("offline", "You're offline.", "Retry", app::again));
        if (MainActivity.isProfile(destination) && verified) whole.addView(bars.shelves(destination));
        whole.addView(kit.scroll(box), new LinearLayout.LayoutParams(-1, 0, 1));
        whole.setBackgroundColor(paper);
        stage.show(whole);
    }

    private View[] blankActions(String kind) {
        return switch (kind) {
            case "explore" -> new View[]{kit.button("Explore", "search", Kit.Look.FILLED, false, () -> app.navigate("/explore"))};
            case "podcasts" -> new View[]{kit.button("Find podcasts", "search", Kit.Look.FILLED, false, this::search)};
            case "saved" -> new View[]{kit.button("Open Saved", "bookmark", Kit.Look.FILLED, false, app::openSaved),
                kit.button("Check on Substack", "globe", Kit.Look.OUTLINED, false, () -> app.site(null))};
            case "write" -> new View[]{kit.button("Write a note", "edit", Kit.Look.FILLED, false, () -> app.writeNote())};
            case "message" -> new View[]{kit.button("New message", "compose", Kit.Look.FILLED, false, menus::newMessage)};
            case "people" -> new View[]{kit.button("Find people", "user", Kit.Look.FILLED, false, () -> app.navigate(Topics.PEOPLE))};
            case "search" -> new View[]{kit.button("Search again", "search", Kit.Look.FILLED, false, this::search)};
            default -> new View[]{kit.button("Check on Substack", "globe", Kit.Look.OUTLINED, false, () -> app.site(null))};
        };
    }

    boolean podcasts() { return destination.startsWith("/inbox/podcasts") || MainActivity.isPodcastList(destination); }

    /** Title, detail and what to offer. An empty third part means something went wrong. */
    private String[] words(String status, boolean offline) {
        if (offline && !held(status)) return new String[]{"You're offline", !app.hasKept() ? "Your saved posts and drafts are safe on this phone." : "Saved posts and downloads still open.", ""};
        if (nothing) {
            if (destination.equals("/inbox/podcasts/saved")) return new String[]{"Nothing saved yet", "Save an episode on Substack to come back to it here.", "podcasts"};
            if (destination.equals("/inbox/podcasts/paid")) return new String[]{"No paid episodes", "Substack's list is empty now.", "podcasts"};
            if (destination.equals("/inbox/podcasts/history")) return new String[]{"Nothing played yet", "Episodes you play show here.", "podcasts"};
            if (podcasts()) return new String[]{"No episodes yet", "Subscribe to a publication with a podcast and new episodes land here.", "podcasts"};
            if (destination.equals("/inbox/saved")) return new String[]{"Nothing saved on Substack", "This is Substack's own list. Posts you save in the applet are in Saved, on this phone.", "saved"};
            if (destination.equals(Topics.FOLLOWING)) return new String[]{"Nothing from people you follow yet", "Notes from people you follow show here in order.", "people"};
            if (destination.equals("/inbox/paid")) return new String[]{"You're all caught up", "Paid posts from publications you pay for show here.", "explore"};
            if (destination.equals("/inbox/history")) return new String[]{"Nothing read yet", "Posts you open show here.", "explore"};
            if (inbox()) return new String[]{"No letters yet", "Subscribe to a publication and its posts arrive here.", "explore"};
            if (destination.equals("/chat")) return new String[]{"No chats yet", "Write to someone, or join a chat from a publication you read.", "message"};
            if (destination.equals("/activity")) return new String[]{"You don't have any activity yet", "Replies, likes and new followers show here.", "write"};
            if (destination.startsWith("/search/")) return new String[]{"Nothing found", "Try fewer words, or another tab.", "search"};
            if (subscriptions()) return new String[]{"No subscriptions yet", "Publications you subscribe to show here.", "explore"};
            if (MainActivity.isProfile(destination)) return new String[]{"Nothing here yet", "Notes, likes and restacks show here.", own() ? "write" : "site"};
            return new String[]{"Nothing here yet", status, "site"};
        }
        if (status.equals(HELD)) return new String[]{HELD, "It is still on this phone. It was kept before the applet noted which posts are open to everyone, so it waits until Substack confirms your account. Then open the post's menu and choose Keep a fresh copy. That one opens offline.", ""};
        if (status.equals(WITHHELD)) return new String[]{WITHHELD, "It is still on this phone. Substack said last that this post is no longer open to everyone.", ""};
        if (status.equals(UNFINISHED))
            return new String[]{UNFINISHED, "The link or code may be old, or it was opened somewhere else. You can ask for a new one.", ""};
        if (status.equals(UNCONFIRMED))
            return new String[]{UNCONFIRMED, "Substack's page didn't say who is signed in. You may still be. Your saved posts and drafts are still on this phone.", ""};
        if (article && !confirmed) return new String[]{note ? "This note didn't open" : "This post didn't open", "Substack didn't answer.", ""};
        if (destination.equals("/chat")) return new String[]{"Chat didn't connect", "Messages you wrote are kept.", ""};
        if (destination.equals("/activity")) return new String[]{"Activity didn't load", "Substack didn't answer.", ""};
        if (Topics.feed(destination) && app.hasKept())
            return new String[]{"Substack didn't answer", "Your saved posts and downloaded episodes still open.", ""};
        if (destination.startsWith("/search/")) return new String[]{"Search didn't answer", "Try again in a moment.", ""};
        if (status.equals(UNNAMED)) return new String[]{UNNAMED, "Substack's page didn't say for certain that this is the list you asked for, so none of it is shown.", ""};
        if (Topics.branch(destination)) return new String[]{sectionName() + " didn't load", "Search may still work.", ""};
        if (inbox()) return new String[]{"Your inbox didn't load", "Nothing is lost. Substack didn't answer.", ""};
        if (status.equals(UNCLEAR)) return new String[]{UNCLEAR, "The applet can't read it for certain, so it shows none of it here.", ""};
        if (destination.equals("/inbox/podcasts/paid"))
            return new String[]{"Paid episodes couldn't be read", "Try again, or look at the list on Substack. Episodes you downloaded still play.", ""};
        if (podcasts()) return new String[]{"Podcasts didn't load", "Episodes you downloaded still play.", ""};
        if (status.startsWith("Waiting") || status.startsWith("Still") || status.startsWith("Couldn"))
            return new String[]{"Substack didn't answer", "Try again, or open the original page.", ""};
        return new String[]{status, "", ""};
    }

    /** Shapes that match the page about to arrive. They name nothing, because nobody is proved yet. */
    private View waiting() {
        LinearLayout box = kit.column();
        box.setBackgroundColor(paper);
        boolean post = article && !note;
        if (post || Topics.feed(destination)) {
            box.addView(kit.covers(post ? 2 : 3), -1, -2);
            return box;
        }
        boolean explore = destination.equals("/explore");
        if (explore) topics.finder(box);
        box.addView(kit.skeleton(article ? 5 : 7, true, false), -1, -2);
        return explore ? kit.scroll(box) : box;
    }

    void welcome() {
        clear();
        destination("/");
        lastMessage = "Welcome";
        lastRetry = false;
        bars.draw();
        int from = app.cameFrom();
        stage.show(new WelcomeView(app, warm, paper, kit.p.card, ink, muted, accent,
            () -> app.startVisit("/sign-in"), () -> app.startVisit("/explore"),
            "Back to account " + from, from == 0 ? null : () -> app.switchAccount(from)));
    }

    enum Left { KEPT, REMOVING, REMOVED, PARTLY, UNSTARTED }

    /** Substack said nobody is signed in. Tells what became of the files here, and never more than was checked. */
    void signedOut(Left left, Runnable again) {
        clear();
        destination("/");
        lastMessage = "Signed out";
        bars.draw();
        boolean kept = left == Left.KEPT && app.hasKept();
        boolean unfinished = left == Left.PARTLY || left == Left.UNSTARTED;
        int from = app.cameFrom();
        String words = switch (left) {
            case KEPT -> kept ? "Your saved posts are still here." : "Your saved posts and drafts stay on this phone.";
            case REMOVING -> "Removing saved posts, drafts and downloads…";
            case REMOVED -> "Saved posts, drafts and downloads were removed from this phone.";
            case PARTLY -> "Some saved posts, drafts or downloads couldn't be removed from this phone. Try again, or sign in to that account later to be asked again.";
            case UNSTARTED -> "The phone couldn't write the request down. Nothing was removed.";
        };
        stage.show(kit.scroll(kit.empty(unfinished, "Signed out", words,
            unfinished ? kit.button("Try again", "refresh", Kit.Look.FILLED, false, again) : null,
            left == Left.REMOVING ? null : kit.button("Sign in", unfinished ? Kit.Look.OUTLINED : Kit.Look.FILLED, () -> app.site("/sign-in")),
            kept ? kit.button("Open Saved", "bookmark", Kit.Look.OUTLINED, false, app::openSaved) : null,
            left == Left.REMOVING ? null : kit.button("Read signed out", Kit.Look.PLAIN, () -> app.startVisit("/explore")),
            from == 0 || left == Left.REMOVING ? null : kit.button("Go to account " + from, Kit.Look.PLAIN, () -> app.switchAccount(from)))));
    }

    /** Neither an account nor a signed-out page was seen after the person went to sign out. */
    void unsure(boolean erase) {
        clear();
        lastMessage = "Unsure";
        bars.draw();
        stage.show(kit.scroll(kit.empty(true, "Can't tell if you signed out",
            erase ? "Substack didn't say. Nothing was removed from this phone." : "Substack didn't say. Your saved posts and drafts are still on this phone.",
            kit.button("Try again", "refresh", Kit.Look.FILLED, false, app::reload),
            kit.button("Open Substack", "globe", Kit.Look.OUTLINED, false, () -> app.site("/")),
            app.hasKept() ? kit.button("Open Saved", "bookmark", Kit.Look.OUTLINED, false, app::openSaved) : null)));
    }

    /** How each part of the site read the last time it was opened here. */
    final java.util.Map<String, String> health = new java.util.HashMap<>();

    static String part(String route) {
        return Topics.feed(route) ? "Home" : route.startsWith("/inbox/podcasts") ? "Podcasts" : route.startsWith("/inbox") ? "Inbox"
            : route.startsWith("/chat") ? "Chat" : Topics.branch(route) ? "Explore" : "";
    }

    private void noteHealth(String status) {
        if (app.offline() || nameless(status)) return;
        health.put(part(destination), nothing ? "Working" : status.startsWith("Open")
            ? "Can't be read here now. Original page for now." : "Substack didn't answer last time");
    }

    /** Whether nothing at all is on the screen, not even a message. */
    boolean bare() { return stage.empty(); }

    boolean showingWelcome() { return "Welcome".equals(lastMessage) && page == null; }

    void reconnect() { stopped("The reader stopped", "Your drafts and saved posts are still on this phone.", "Start again"); }

    void loud() {
        stopped("This browser can't be muted", "Substack's page could make a sound behind the reader, so it was closed. An update of Android System WebView may help. Your drafts and saved posts are still on this phone.", "Try again");
        unmuted = true;
    }

    private boolean unmuted;

    private void stopped(String title, String words, String again) {
        clear();
        destination("/");
        lastMessage = null;
        unmuted = false;
        bars.draw();
        stage.show(kit.empty(true, title, words, kit.button(again, "refresh", Kit.Look.FILLED, false, app::recreate)));
    }

    // The end of a list

    void expansion(boolean pending) {
        if (more == null) return;
        more.setEnabled(!pending);
        more.setText(pending ? "Loading more…" : "Couldn't load more. Try again");
    }

    private void settleMore() {
        if (more == null || page == null) return;
        more.setEnabled(true);
        String words = continuation(page);
        if (!words.contentEquals(more.getText())) {
            more.setText(words);
            // A finger that is on it pressed what it said before.
            more.setPressed(false);
            more.cancelPendingInputEvents();
        }
        fillBlank();
    }

    /** Counts the drafts below the person's own posts anew. Nobody sees how many there are while the account isn't proven. */
    void countDrafts() {
        if (open != null && open.drafts != null) open.drafts.setText(proven() ? Integer.toString(Drafts.count(app, app.owner())) : "");
    }

    /** What the list says when a tab, a filter or a search leaves nothing of what is loaded. */
    private void fillBlank() {
        if (blank == null) return;
        if (blank.getChildCount() != 0) blank.removeAllViews();
        if (article || visibleRows == null || rows() == null) return;
        // Substack's page holds only the latest, so a search on a profile can't promise more than that.
        boolean searched = !localQuery.isEmpty() && MainActivity.isProfile(destination) && !subscriptions();
        if (visibleRows.length() > 0) {
            if (searched && (page.optBoolean("more") || page.optBoolean("overflow"))) blank.addView(kit.banner("info",
                "Only what is loaded here was searched. " + (page.optBoolean("more") ? "Show more to look further back." : "Substack may have older ones."), null, null));
            return;
        }
        if (rows().length() == 0) {
            if (bare(page) && !page.optJSONObject("about").optBoolean("blocked")) blank.addView(kit.empty(false, "Nothing here yet", page.optString("empty"),
                // The first tab holds what the person writes. The others fill in other ways.
                own() && destination.indexOf('/', 1) < 0 ? kit.button("Write a note", null, Kit.Look.OUTLINED, false, () -> app.writeNote()) : null));
            return;
        }
        boolean whole = localQuery.isEmpty() && onlyFrom.isEmpty() && !onlyPaid;
        String[] words = page.optBoolean("more") ? new String[]{"Nothing here so far", "Only part of this list is loaded. Load more to keep looking."}
            : searched && page.optBoolean("overflow") ? new String[]{"Nothing matches here", "Only what is loaded was searched. Substack may have older ones."}
            : !whole ? new String[]{"Nothing matches", "Try fewer words, or take a filter off."}
            : switch (category) {
                case "Unread", "Unread here" -> new String[]{"You're all caught up", destination.equals("/chat") ? "New messages show here." : "Every post here is read."};
                case "Replies" -> new String[]{"No replies yet", "Replies to you and notes that mention you show here."};
                case "Restacks" -> new String[]{"No restacks yet", "When someone passes your words on, it shows here."};
                case "Archived here" -> new String[]{"Nothing archived", "Posts you archive on this phone wait here."};
                case "Hidden here" -> new String[]{"Nothing hidden", "Notes you hide on this phone wait here."};
                default -> inbox() && category.equals("All") ? new String[]{"You're all caught up", "Posts you archived are in the inbox options."}
                    : new String[]{"Nothing here yet", "Pick another tab to see the rest."};
            };
        // Substack never says that this list is empty, so shows without episodes are an answer that is still missing.
        if (whole && destination.equals("/inbox/podcasts") && !page.optBoolean("more"))
            blank.addView(kit.empty(true, "The episodes didn't load", "Your shows are here, but Substack's list of episodes isn't.",
                kit.button("Try again", "refresh", Kit.Look.FILLED, false, app::again)));
        else blank.addView(kit.empty(false, words[0], words[1]));
    }

    private String continuation(JSONObject data) {
        if (visibleRows != null && visibleRows.length() == 0)
            return data.optBoolean("more") ? "Load more" : "Open original page";
        if (data.optBoolean("truncated")) return "Read the rest on Substack";
        if (data.optBoolean("more")) return "Show more";
        return data.optBoolean("overflow") ? "Continue on Substack" : "Open original page";
    }

    private void tapMore() {
        if (page == null) return;
        // More of the list is more of Substack's latest one, so that one goes in first. The row on top stays there.
        if (pendingHome != null) {
            boolean goesOn = page.optBoolean("more");
            if (java.util.Collections.disjoint(keys(visibleRows), keys(pendingHome.optJSONArray("rows")))) { showNew(false); return; }
            rememberAnchor();
            takePending();
            filterRows();
            adapter.notifyDataSetChanged();
            fillEpisodes();
            fillPicks();
            settleMore();
            resolveAnchor(destination);
            restoreListPosition();
            if (page.optBoolean("more") != goesOn) return; // The button does something else now, so that needs its own press.
        }
        if (page.optBoolean("more")) app.showMore(); else app.site(null);
    }

    // Showing a page

    /** A profile keeps its head and tabs when the open tab has nothing in it. */
    private static boolean bare(JSONObject data) {
        JSONObject about = data.optJSONObject("about");
        return about != null && MainActivity.isProfile(data.optString("path"))
            && (about.optBoolean("blocked") || !data.optString("empty").isEmpty());
    }

    void show(JSONObject data) { show(data, false); }

    /** An earlier copy counts as one from the start, so nothing that needs the account's answer begins on it. */
    private void show(JSONObject data, boolean earlier) {
        JSONArray rows = data.optJSONArray("rows");
        if (rows == null || rows.length() == 0 && !bare(data)) {
            boolean unclear = data.optBoolean("unclear");
            String empty = unclear ? UNCLEAR : data.optString("empty");
            if (empty.isEmpty() && !hasRows() || copied() != null) return;
            if (empty.isEmpty()) { unread(data.optBoolean("unconfirmed")); return; }
            // Substack shows something else here now, so the earlier page may not come back either.
            kept.remove(data.optString("path"));
            unbuild(data.optString("path"));
            message(empty, true, true, !unclear);
            return;
        }
        String path = data.optString("path");
        boolean same = page != null && path.equals(page.optString("path"));
        if (!MainActivity.isDetail(path) && !path.equals(listPath)) opened.clear();
        if (steady(path) && data != page) {
            // What was read last belongs on top, so a new visit takes the history as it is.
            if (path.equals("/inbox/history") && (!same || preview)) orders.remove(path);
            orders.computeIfAbsent(path, any -> new Sequence()).hold(rows);
        }
        if (!earlier && !app.offline()) loaded.putIfAbsent(data, System.currentTimeMillis());
        if (!earlier) count(data);
        if (!data.has("copied")) learn(data, rows);
        if (preview) refreshing(false);
        preview = earlier;
        if (same && data != page) { replace(data); return; }
        if (!same && !data.has("copied") && bringBack(path)) {
            preview = earlier;
            if (data != page && data != pendingHome) replace(data);
            else if (proven()) freshen();
            return;
        }
        int first = same ? list.getFirstVisiblePosition() : 0;
        int from = same && list.getChildCount() > 0 ? list.getChildAt(0).getTop() : 0;
        clear();
        preview = earlier;
        page = data;
        lastMessage = null;
        article = MainActivity.isDetail(path);
        note = article && path.contains("/note/");
        if (article && !note && copied() == null && app.shelf != null) app.shelf.copies.look("https://substack.com" + path);
        filterRows();
        if (article && !same) { first = articlePosition; from = articleOffset; }
        if (!article && !same && path.equals(listPath)) { first = position; from = offset; }
        if (!article) listPath = path;
        bars.draw();
        build(path);
        pendingPosition = first;
        pendingOffset = from;
        resolveAnchor(path);
        restoreListPosition();
        dock();
        refreshing(false);
        if (article) begin(path);
    }

    /** The page answered without a row and without saying that the list is empty. Rows that are shown already stay. */
    private void unread(boolean unnamed) {
        refreshing(false);
        if (page == null) { message(unnamed ? UNNAMED : "Couldn't read this list", true, true); return; }
        if (unanswered) return;
        unanswered = true;
        notice("Couldn't read Substack's list. This is the one from before.", "Try again", app::again);
    }

    /** Says so about the rows on screen, unless they are the copy kept on this phone. */
    void stale(boolean unnamed) { if (hasRows() && copied() == null) unread(unnamed); }

    /** Whether the person has heard that the newer list could not be read. */
    boolean unanswered;

    /** A page that still slides in keeps its rows until it has arrived. Only the last answer is drawn then. */
    private void replace(JSONObject data) {
        coming = data;
        stage.after(() -> { if (coming == data) arrive(); });
    }

    /** Draws the answer that waits for the page to arrive, if there is one. Whoever asks for the top wants the newest rows. */
    private void arrive() {
        JSONObject data = coming;
        coming = null;
        if (data == null || page == null || !data.optString("path").equals(page.optString("path"))) return;
        update(page.optString("path"), data, data.optJSONArray("rows"));
    }

    /** The person's own list of subscriptions says how many there are, if it was read to its end. */
    private void count(JSONObject data) {
        if (data.optBoolean("ownProfile") && data.optString("path").endsWith("/reads"))
            places.count(data.optBoolean("whole") ? data.optJSONArray("rows").length() : -1);
    }

    /** What an answer from Substack says besides the page itself. */
    private void learn(JSONObject data, JSONArray rows) {
        learnMe(data);
        keep(data);
        // The page gives a numbered post its publication's address only when Substack's answer had both.
        boolean inbox = data.optString("path").startsWith("/inbox");
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row.optBoolean("articleDisputed")) dispute(row.optString("article"));
            else if (row.has("articlePath")) address(row.optString("articlePath"), row.optString("article"));
            if (!inbox) continue;
            if (row.optBoolean("disputed")) dispute(numbered(Shelf.link(row)));
            else if (row.optString("target").startsWith("/home/post/")) address(row.optString("target"), row.optString("source"));
        }
        if (app.shelf != null) {
            app.shelf.seen(data.optJSONObject("about"), "https://substack.com" + data.optString("path"));
            for (int i = 0; i < rows.length(); i++) app.shelf.seen(rows.optJSONObject(i), "");
        }
        health.put(part(data.optString("path")), "Working");
        you.compare(data.optString("path"), data.optJSONObject("about"));
        artwork.from(null);
        gone = asked = "";
        unanswered = false;
    }

    /** Substack answered with exactly the copy on screen. The page stays as it is, and only the account's own marks may join it. */
    void confirm() {
        count(page);
        learn(page, rows());
        preview = false;
        refreshing(false);
        if (subscriptions()) places.subscribed(rows());
        freshen();
        if (article) begin(page.optString("path"));
    }

    private JSONObject coming;

    /** New content for the page already on screen. */
    private void update(String path, JSONObject data, JSONArray rows) {
        // Rows on screen, and those above them, change only when the person asks. An answer that would move one waits whole
        // behind a button. A list that shows no row takes the new content as it is.
        Listed next = article || visibleRows == null || visibleRows.length() == 0 ? null : filtered(rows);
        if (next != null && lacksEpisodes(path, rows, next)) {
            if (picks != null) picks.fill(rows);
            settleMore();
            lacking = data;
            JSONObject came = data;
            list.postDelayed(() -> { if (lacking == came && page != null && path.equals(page.optString("path"))) unread(false); }, 4000);
            return;
        }
        lacking = null;
        boolean held = next != null && !fits(next);
        pendingHome = held ? data : null;
        if (!held) hidePill();
        else {
            JSONObject joined = joined(data, rows);
            offerNew(joined == null ? visibleRows : filtered(joined.optJSONArray("rows")).rows, next.rows);
            if (joined == null) { // Not even the known rows can take their new content without moving.
                if (picks != null) picks.fill(rows);
                app.restoreExpansion();
                settleMore();
                return;
            }
            data = joined;
            rows = joined.optJSONArray("rows");
        }
        if (story.matchRow >= 0) story.relocate(page.optJSONArray("rows"), rows);
        boolean restore = !scrolling && list.getChildCount() > 0;
        if (restore) rememberAnchor();
        JSONArray previous = visibleRows;
        int started = begun;
        turn(data);
        boolean none = previous == null || previous.length() == 0;
        // Reuse the exact list already checked for movement. A held update can have joined rows,
        // and a profile's filter may depend on the new page's account marker.
        if (next != null && !held && !MainActivity.isProfile(path)) {
            visibleRows = next.rows;
            begun = next.begun;
        } else filterRows();
        if (none && picks != null) picksStay = begun > 0;
        // Filtered-out rows and metadata can change without affecting any card. In that case preserve
        // the visible list, focus and scroll offset. Changed rows still use the usual anchor restoration.
        boolean redraw = article || none || started != begun || !alike(previous, visibleRows) || stale();
        if (!redraw) visibleRows = previous;
        bars.draw();
        if (redraw && restore) resolveAnchor(path);
        fillEpisodes();
        fillPicks();
        settleMore();
        app.restoreExpansion();
        if (redraw) adapter.notifyDataSetChanged();
        talk.update();
        if (redraw) restoreListPosition();
        dock();
        if (article) begin(path);
    }

    /** The rows that a page draws, and how many of them stand under "Carry on". */
    private record Listed(JSONArray rows, int begun) { }

    /** How many of the drawn rows stand under "Carry on". An episode that is begun meanwhile joins them with the next list. */
    int begun;

    /** The shows of an answer that came without its episodes, although some are drawn. */
    private JSONObject lacking;

    private static boolean lacksEpisodes(String path, JSONArray rows, Listed next) {
        if (!path.equals("/inbox/podcasts") || next.rows.length() > 0) return false;
        for (int i = 0; i < rows.length(); i++) if (!directory(rows.optJSONObject(i))) return false;
        return true;
    }

    /** One name for each row. In the inbox a post keeps its name when its link changes. */
    private String key(JSONObject row) {
        Sequence order = page == null ? null : orders.get(page.optString("path"));
        String target = row.optString("target");
        if (order != null) return order.key(row);
        // Several events can lead to one note.
        return !target.isEmpty() && !destination.equals("/activity") ? target
            : target + "\n" + row.optString("kind") + "\n" + row.optString("title") + row.optString("text");
    }

    /** The names of all rows. One that comes twice has its number behind it. */
    private List<String> keys(JSONArray rows) {
        List<String> names = new ArrayList<>();
        java.util.Set<String> taken = new java.util.HashSet<>();
        for (int i = 0; i < rows.length(); i++) {
            String name = key(rows.optJSONObject(i)), own = name;
            for (int again = 2; !taken.add(own); again++) own = name + "#" + again;
            names.add(own);
        }
        return names;
    }

    /** The last row that can be seen. Before the list was laid out, any of its rows may be the one. */
    private int lastSeen() {
        int most = visibleRows.length() - 1;
        return list.getChildCount() == 0 ? most : Math.min(most, list.getLastVisiblePosition() - list.getHeaderViewsCount());
    }

    /** Whether other rows can take the place of the drawn ones with nothing on screen, or above it, moving. */
    private boolean fits(Listed next) {
        int last = lastSeen();
        // The row of shows stands above all rows only while no episode is begun.
        if (picks != null && !picksStay && localQuery.isEmpty() && (begun == 0) != (next.begun == 0)) return false;
        if (next.begun != begun && last >= Math.min(next.begun, begun)) return false; // A heading would come, go or move.
        return last < 0 || last < next.rows.length() && keys(next.rows).subList(0, last + 1).equals(keys(visibleRows).subList(0, last + 1));
    }

    /** The most rows that a list grows to by itself, twice what Substack's page is ever read for. */
    private static final int GROWN = 240;

    /**
     * The drawn list with what may join it now: the new content of known rows, and the rows that follow the last known one.
     * When rows join, those below the screen that the answer no longer has go, so the list stays as short as what was
     * read plus one answer. Beyond the most rows, new ones wait for the person. Null when the order or the filter of this
     * list would let even that move something.
     */
    private JSONObject joined(JSONObject data, JSONArray rows) {
        LinkedHashMap<String, JSONObject> known = new LinkedHashMap<>();
        List<String> before = keys(rows()), now = keys(rows);
        java.util.Set<JSONObject> read = new java.util.HashSet<>(); // Down to the last one that can be seen.
        for (int i = 0, last = lastSeen(); i <= last; i++) read.add(visibleRows.optJSONObject(i));
        java.util.Set<String> stays = new java.util.HashSet<>(now);
        for (int i = 0; i < before.size(); i++) {
            JSONObject row = rows().optJSONObject(i);
            known.put(before.get(i), row);
            if (read.contains(row)) stays.add(before.get(i));
        }
        List<JSONObject> after = new ArrayList<>();
        boolean met = false;
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (known.replace(now.get(i), row) != null) { met = true; after.clear(); } else after.add(row);
        }
        for (boolean longer : new boolean[]{true, false}) {
            if (longer && (!met || after.isEmpty())) continue;
            ArrayList<JSONObject> all = new ArrayList<>();
            known.forEach((name, row) -> { if (!longer || stays.contains(name)) all.add(row); });
            if (longer) all.addAll(after);
            if (longer && all.size() > GROWN) continue;
            JSONArray whole = new JSONArray(all);
            if (fits(filtered(whole))) return with(data, whole);
        }
        return null;
    }

    /** The same page with other rows. The first one may still be compared with a later answer, so it stays as it is. */
    private static JSONObject with(JSONObject page, JSONArray rows) {
        JSONObject now = new JSONObject();
        try {
            for (java.util.Iterator<String> names = page.keys(); names.hasNext(); ) { String name = names.next(); now.put(name, page.opt(name)); }
            return now.put("rows", rows);
        } catch (org.json.JSONException never) { throw new IllegalStateException(never); }
    }

    /** The day of the last note in Following, when Substack gave its time. The list runs from new to old. */
    private String since() {
        long oldest = rows().length() == 0 ? 0 : rows().optJSONObject(rows().length() - 1).optLong("stamp");
        if (oldest <= 0) return "";
        java.time.ZoneId zone = java.time.ZoneId.systemDefault();
        java.time.LocalDate day = java.time.Instant.ofEpochMilli(oldest).atZone(zone).toLocalDate();
        long ago = java.time.temporal.ChronoUnit.DAYS.between(day, java.time.Instant.ofEpochMilli(System.currentTimeMillis()).atZone(zone).toLocalDate());
        if (ago < 0) return "";
        return ", back to " + (ago == 0 ? "today" : ago == 1 ? "yesterday"
            : day.format(java.time.format.DateTimeFormatter.ofPattern(ago < 7 ? "EEEE" : ago < 300 ? "d MMMM" : "d MMMM yyyy")));
    }

    /** The button counts only what this list would really draw. Without a new row it just offers Substack's latest list. */
    private void offerNew(JSONArray drawn, JSONArray next) {
        if (pill == null) return;
        java.util.Set<String> known = new java.util.HashSet<>(keys(drawn));
        List<String> names = keys(next);
        int count = 0;
        String noun = "";
        for (int i = 0; i < next.length(); i++) {
            JSONObject row = next.optJSONObject(i);
            if (known.contains(names.get(i))) continue;
            count++;
            String one = noun(row);
            noun = noun.isEmpty() || noun.equals(one) ? one : "item";
        }
        if (count > 0) { offer(count + " new " + noun + (count == 1 ? "" : "s")); return; }
        // A page that is still loading leaves rows out for a moment.
        JSONObject waiting = pendingHome;
        if (pill.getVisibility() == View.VISIBLE) offer("Update the list");
        else pill.postDelayed(() -> { if (waiting != null && pendingHome == waiting) offer("Update the list"); }, 1500);
    }

    private void offer(String words) {
        if (!words.contentEquals(pill.getText())) pill.setText(words);
        if (pill.getVisibility() != View.VISIBLE) { pill.setVisibility(View.VISIBLE); Motion.fadeIn(pill); }
    }

    private static String noun(JSONObject row) {
        return switch (row.optString("kind")) {
            case "note" -> "note";
            case "episode" -> "episode";
            case "post", "publication" -> "post";
            case "directory" -> switch (row.optString("category")) { case "show" -> "show"; case "topic" -> "topic"; default -> "item"; };
            default -> "item";
        };
    }

    private void hidePill() { if (pill != null) pill.setVisibility(View.GONE); }

    private void takePending() {
        if (pendingHome != null) { page = pendingHome; pendingHome = null; }
        picksStay = false;
        hidePill();
    }

    private void showNew(boolean top) {
        if (pendingHome == null || list == null) return;
        takePending();
        scrolling = false;
        filterRows();
        adapter.notifyDataSetChanged();
        fillEpisodes();
        fillPicks();
        settleMore();
        // A feed begins with its notes. Elsewhere other things stand above the rows.
        list.setSelection(top || Topics.feed(destination) ? 0 : list.getHeaderViewsCount());
        Motion.fadeIn(list);
    }

    /** A page arrives once. Its first live rows replace the placeholders without a second fade. */
    private void showRows(View sheet) {
        if (shapes != null && stage.holds(shapes)) stage.prepare(Stage.Move.NONE, null);
        stage.show(sheet);
    }

    private void build(String path) {
        ListView view = list = new ListView(app);
        view.setItemsCanFocus(true);
        view.setDivider(new android.graphics.drawable.ColorDrawable(kit.p.line));
        view.setDividerHeight(article ? 0 : 1);
        view.setHeaderDividersEnabled(false);
        view.setFooterDividersEnabled(false);
        view.setSelector(android.R.color.transparent);
        view.setVerticalScrollBarEnabled(false);
        view.setCacheColorHint(Color.TRANSPARENT);
        View head = head(path);
        if (head != null) view.addHeaderView(head, null, false);
        if (article && !note) view.addFooterView(story.ending(), null, false);
        if (picksEnd != null) view.addFooterView(picksEnd, null, false);
        more = kit.button(continuation(page), null, Kit.Look.PLAIN, false, this::tapMore);
        LinearLayout foot = kit.column();
        foot.setPadding(0, dp(10), 0, dp(Topics.feed(path) ? 84 : 26));
        if (path.equals(Topics.FOLLOWING) && page.optBoolean("end")) foot.addView(kit.empty(false, "That's everyone" + since(), "Older notes are on each person's page.",
            kit.button("Go to For you", null, Kit.Look.OUTLINED, true, () -> app.navigate("/"))));
        blank = kit.column();
        foot.addView(blank, -1, -2);
        fillBlank();
        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(-1, -2);
        wide.setMargins(dp(16), 0, dp(16), 0);
        foot.addView(more, wide);
        TextView drafts = kit.mono("", kit.p.muted);
        boolean mineToo = own() && path.endsWith("/posts");
        if (mineToo) foot.addView(kit.line("draft", "Drafts", "Notes, articles and replies on this phone", kit.count(drafts), () -> { if (confirmed()) app.showDrafts(1); }));
        view.addFooterView(foot, null, false);
        app.restoreExpansion();
        boolean words = article;
        FrameLayout sheet = new FrameLayout(app);
        Built mine = open = new Built(sheet, kit, page, app.offline());
        if (mineToo) mine.drafts = drafts;
        countDrafts();
        // The list recycles by place, and no card fits another row. These are found again by their row.
        LinkedHashMap<JSONObject, View> drawn = new LinkedHashMap<>(32, .75f, true);
        adapter = new BaseAdapter() {
            // A page on its way out keeps drawing its own rows.
            private JSONArray rows = visibleRows;
            @Override public void notifyDataSetChanged() {
                if (adapter == this && visibleRows != null) rows = visibleRows;
                super.notifyDataSetChanged();
            }
            public int getCount() { return rows.length(); }
            public Object getItem(int index) { return rows.optJSONObject(index); }
            public long getItemId(int index) { return index; }
            @Override public int getItemViewType(int index) { return words ? 0 : IGNORE_ITEM_VIEW_TYPE; }
            public View getView(int index, View convert, ViewGroup parent) {
                if (page == null || adapter != this) {
                    mine.gaps = true;
                    return convert == null ? new View(app) : convert;
                }
                JSONObject row = rows.optJSONObject(index);
                if (words) return story.paragraph(row, convert, index);
                View before = drawn.get(row), card = cards.card(row, before == null || before.getParent() != null ? null : before, index);
                if (card != before) drawn.put(row, card);
                trim(drawn, 24);
                return card;
            }
        };
        view.setAdapter(adapter);
        sheet.setBackgroundColor(paper);
        sheet.addView(view, -1, -1);
        if (Topics.feed(path)) write(sheet);
        if (!words) {
            pill(sheet, Topics.feed(path));
            if (!Topics.feed(path)) { // The last lines of the list can always be moved out from under the button.
                pill.measure(0, 0);
                foot.setPadding(0, dp(10), 0, pill.getMeasuredHeight() + dp(26));
            }
        }
        showRows(sheet);
        view.setOnScrollListener(new AbsListView.OnScrollListener() {
            public void onScrollStateChanged(AbsListView of, int state) {
                if (of != list) return;
                scrolling = state != SCROLL_STATE_IDLE;
                if (state == SCROLL_STATE_TOUCH_SCROLL) pendingPosition = -1;
            }
            public void onScroll(AbsListView of, int first, int visible, int total) {
                if (of == list && destination.equals("/explore")) topics.moved();
                if (of != list || !article || note || visible == 0 || progress.isIndeterminate()) return;
                View child = of.getChildAt(0);
                float part = child == null ? 0 : -child.getTop() / (float) Math.max(1, child.getHeight());
                progress.setProgress(of.canScrollVertically(1)
                    ? Math.min(999, Math.round(1000 * (first + part) / Math.max(1, total - 1))) : 1000);
            }
        });
    }

    /** The button for new rows: over the top of a feed, and at the bottom where something to press stands on top. */
    private void pill(FrameLayout sheet, boolean feed) {
        pill = kit.button("New notes", "up", Kit.Look.FILLED, true, () -> showNew(false));
        pill.setVisibility(View.GONE);
        pill.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        FrameLayout.LayoutParams above = new FrameLayout.LayoutParams(-2, -2, (feed ? Gravity.TOP : Gravity.BOTTOM) | Gravity.CENTER_HORIZONTAL);
        above.topMargin = above.bottomMargin = dp(12);
        sheet.addView(pill, above);
    }

    private void write(FrameLayout sheet) {
        TextView write = kit.button("Write", "edit", Kit.Look.FILLED, false, () -> app.writeNote());
        write.setContentDescription("Write a note");
        FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        corner.bottomMargin = corner.rightMargin = dp(16);
        sheet.addView(write, corner);
    }

    /** What sits above the first row and scrolls away with it. */
    private View head(String path) {
        if (subscriptions()) return bars.finder();
        if (MainActivity.isProfile(path)) return you.profile(page);
        LinearLayout box = kit.column();
        if (copied() != null) {
            boolean lost = path.equals(gone);
            String day = java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG).format(new java.util.Date(page.optLong("copied")));
            box.addView(kit.banner(lost ? "info" : "offline", lost ? "The original is gone from substack.com. This is the text you saved."
                : "Saved copy from " + day + "." + (app.offline() ? " You're offline." : ""), lost ? null : "Retry", app::reload));
        } else if (app.offline()) box.addView(kit.banner("offline", lastLoaded(), "Retry", app::reload));
        if (path.equals("/activity") && proven() && !prefs.getBoolean("toldAlerts", false))
            box.addView(kit.banner("belloff", "The applet can't send alerts to this phone.", "Choose", you::told));
        if (path.equals("/inbox/saved") || path.equals("/inbox/podcasts/saved"))
            box.addView(kit.banner("folder", "This is Substack's own list. Categories and notes live in Saved, on this phone.", "Open Saved",
                () -> { if (app.shelf != null) app.shelf.browse(); }));
        requests = null;
        if (path.equals("/chat")) {
            requests = kit.line("mail", "Message requests", "From people you don't follow", kit.chevron(),
                () -> app.verifiedVisit(null, "Open Requests in Chat to review them"));
            requests.setVisibility(category.equals("All") ? View.VISIBLE : View.GONE);
            box.addView(requests);
        }
        topics.head(box, path, page);
        if (path.equals("/inbox/media") || path.startsWith("/inbox/podcasts")) {
            episodesLine = kit.column();
            fillEpisodes();
            box.addView(episodesLine);
            if (path.equals("/inbox/podcasts")) {
                picks = new ShowRow(this, app);
                picksTop = new FrameLayout(app);
                picksEnd = new FrameLayout(app);
                box.addView(picksTop);
                fillPicks();
            }
        }
        return box.getChildCount() == 0 ? null : box;
    }

    private LinearLayout episodesLine;
    private ShowRow picks;
    /** Where the row of shows stands when it isn't between two groups of episodes: above all rows, or below the last one. */
    private FrameLayout picksTop, picksEnd;
    /** The shows came before the episodes, so they stay on top until the person changes the list. */
    private boolean picksStay;
    private View requests;

    /** The number of episodes is the number that is drawn, so it is taken again whenever the rows change. */
    private void fillEpisodes() {
        if (episodesLine == null) return;
        View play = playAllLine(), shown = episodesLine.getChildAt(0);
        // The same words stay as they are, since a finger may be on the button.
        if (play != null && shown != null && play.getTag().equals(shown.getTag())) return;
        episodesLine.removeAllViews();
        if (play != null) episodesLine.addView(play);
    }

    /** The row of shows takes what came. A search looks through the shows as well, so then they stand among its rows. */
    private void fillPicks() {
        if (picks == null) return;
        picks.fill(rows());
        picks.view.setVisibility(localQuery.isEmpty() ? View.VISIBLE : View.GONE);
        boolean top = picksStay || begun == 0 || !localQuery.isEmpty();
        FrameLayout place = top ? picksTop : begun == visibleRows.length() ? picksEnd : null;
        android.view.ViewParent now = picks.view.getParent();
        if (place != null && now != place) place.addView(loose(picks.view));
        else if (place == null && (now == picksTop || now == picksEnd)) loose(picks.view); // The card below "Carry on" takes it.
    }

    /** The row of shows for the card that begins the new episodes, or null for any other card. */
    View picksBefore(int index) {
        return picks != null && index > 0 && index == begun && !picksStay && localQuery.isEmpty() ? picks.view : null;
    }

    static View loose(View view) {
        if (view.getParent() instanceof ViewGroup box) box.removeView(view);
        return view;
    }

    private void showOrder() {
        Panel.Builder sheet = readerDialog().kind(Panel.Kind.SHEET).setTitle("Episodes");
        boolean oldest = prefs.getBoolean("oldestFirst", false);
        for (boolean way : new boolean[]{false, true})
            sheet.line(kit.choice(way ? "Oldest first" : "Newest first", null, way == oldest, false, () -> {
                Panel.closeAll();
                prefs.edit().putBoolean("oldestFirst", way).apply();
                refreshFilter();
            }));
        sheet.line(kit.toggle("check", "Hide played", "Episodes you finished here", prefs.getBoolean("hidePlayed", false), on -> {
            prefs.edit().putBoolean("hidePlayed", on).apply();
            refreshFilter();
        })).show();
    }

    private View playAllLine() {
        List<String> links = new ArrayList<>();
        int total = 0, timed = 0;
        for (int i = 0; i < visibleRows.length(); i++) {
            JSONObject row = visibleRows.optJSONObject(i);
            if (!"episode".equals(row.optString("kind"))) continue;
            links.add(Shelf.link(row));
            if (row.optInt("seconds") > 0) { total += row.optInt("seconds"); timed++; }
        }
        boolean show = MainActivity.isPodcastList(destination);
        boolean always = show || destination.equals("/inbox/podcasts");
        if (links.isEmpty() && !always) return null;
        String label = links.isEmpty() ? show ? "Nothing left to play" : "No episodes here yet" : links.size() + " to play";
        if (total > 0) label += " · " + (timed < links.size() ? "at least " : "") + Cards.minutes((total + 59) / 60);
        LinearLayout line = kit.row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(dp(16), dp(8), dp(12), dp(8));
        line.setTag(label + links);
        line.setBackground(kit.ruled(paper));
        TextView count = Kit.level(kit.text(label, 14, 500, muted), kit.large() ? 2 : 1);
        count.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(count, new LinearLayout.LayoutParams(0, -2, 1));
        if (show) line.addView(kit.icon("sort", "Order", kit.p.ink, this::showOrder));
        // The button keeps its place while there is nothing to play, so the line is as tall as it will be.
        View all = kit.button("Play all", "play", Kit.Look.FILLED, true, () -> playAll(links));
        all.setVisibility(links.isEmpty() ? View.INVISIBLE : View.VISIBLE);
        line.addView(all);
        return line;
    }

    void playAll(List<String> links) {
        if (page == null) return;
        contents = readerDialog().setTitle("Play these in order?")
            .setMessage("They play here while you read, one after another. The list stops at an episode that only plays on Substack's own page.")
            .setNegativeButton("Cancel", null).setPositiveButton("Play all", (d, i) -> { if (!app.heldBack()) app.playback.playAll(links); }).show();
    }

    /** The bar under an open article or note. */
    private void dock() {
        if (dock.getChildCount() != 0) dock.removeAllViews();
        if (!article || page == null) return;
        LinearLayout bar = kit.column();
        bar.addView(kit.hairline());
        if (!note) {
            View actions = cards.actions(original(), true);
            actions.setPadding(dp(8), dp(3), dp(4), dp(3));
            bar.addView(actions);
        } else if (talk.selected("original") != null) {
            LinearLayout line = kit.row();
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setPadding(dp(14), dp(7), dp(14), dp(7));
            line.addView(cards.face(myFace, myName(), 32, true));
            TextView field = kit.text(talk.hasDraft("original") ? "Continue your reply" : "Write a reply", 15, 400, muted);
            field.setGravity(Gravity.CENTER_VERTICAL);
            field.setPadding(dp(14), 0, dp(14), 0);
            field.setMinHeight(dp(48));
            field.setBackground(kit.touch(kit.outline(paper, kit.p.edge, 3), 3));
            Kit.role(field, android.widget.Button.class);
            kit.tap(field, () -> app.writeReply("original"));
            LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(0, -2, 1);
            at.setMarginStart(dp(10));
            line.addView(field, at);
            bar.addView(line);
        } else return;
        dock.addView(bar, -1, -2);
        ViewCompat.requestApplyInsets(screen);
    }

    // Pictures

    void photo(ImageView from, String src, JSONObject row) { Photo.open(this, from, src, row, caption(row)); }

    /** The words the writer put under this picture. */
    private String caption(JSONObject row) {
        JSONArray rows = article ? rows() : null;
        for (int i = 0; rows != null && i + 1 < rows.length(); i++) if (rows.opt(i) == row) {
            JSONObject next = rows.optJSONObject(i + 1);
            return next.optString("kind").equals("figcaption") ? next.optString("text") : "";
        }
        return "";
    }

    /** A picture of words from the article, signed with who wrote them and where. */
    void quote(String words) {
        Library.Item from = item();
        String by = java.util.stream.Stream.of(from.author, from.pub).filter(name -> name != null && !name.isBlank())
            .distinct().collect(java.util.stream.Collectors.joining(", "));
        Poster.quote(this, words, by.isEmpty() ? "substack.com" + destination : by, lead());
    }

    // Likes and restacks

    void there(Reaction kind, JSONObject row) {
        if (kind == Reaction.LIKE && app.likes.choose(row)) return;
        app.verifiedVisit(row.optString("target"), "Choose " + (kind == Reaction.LIKE ? "Like" : "Restack") + " here, then close");
    }

    // Shortcuts to the menus

    void openSection(String route) { menus.openSection(route); }
    void rowMenu(JSONObject row) { menus.row(row); }
    void placeMenu(JSONObject row) { menus.place(row); }
    void chatMenu(JSONObject row) { menus.chat(row); }
    void shareRow(JSONObject row) { menus.share(row); }
    void restack(JSONObject row) { menus.restack(row); }
    /** The publication of the page on screen. */
    void publication(Publication pub) { menus.publication(pub, page == null ? null : page.optJSONObject("about")); }
    void create(View from) { menus.create(from); }
    void inboxOptions() { menus.inbox(); }
    void chooseFeed() { menus.feed(); }
    void storyMenu() { menus.story(); }
    void profileMenu() { menus.profile(); }
    void shareProfile() { menus.shareProfile(); }
    void appearance() { menus.text(); }
    void shareUrl(String link) { menus.shareUrl(link); }
    void search() { Search.open(this, false); }
    void searchAnew() { Search.open(this, true); }
    void comments() {
        if (copied() == null && note) {
            if (page != null && page.optBoolean("closed")) notice("Replies are closed on this note");
            else if (talk.selected("original") != null) app.writeReply("original");
            else app.site(null);
        } else if (copied() == null) talk.open();
        else notice("Comments stay on Substack", app.offline() ? null : "Open", () -> app.site(null));
    }

    /** Keeps the whole post for reading without a connection. It joins the saved posts, so it can be found there. */
    void keepOffline() {
        Shelf shelf = app.shelf;
        JSONObject post = page;
        if (shelf == null || !shelf.ready() || !shelf.mine() || post == null || !article || note) return;
        String link = currentLink();
        if (!shelf.has(link) && !shelf.hold(item())) return;
        boolean earlier = shelf.copies.has(link);
        notice(earlier ? "Keeping a fresh copy…" : "Keeping this post…");
        shelf.copies.keep(link, post, kept -> {
            // The person may have moved on, or left the account, before the pictures arrived.
            if (app.isDestroyed() || app.shelf == null || !app.shelf.owner.equals(shelf.owner)) return;
            if (kept && link.equals(unreadable)) unreadable = "";
            app.shelf.copied();
            notice(kept ? earlier ? "Fresh copy kept on this phone" : "Kept on this phone"
                : earlier && shelf.copies.has(link) ? "The fresh copy couldn't be kept. Your earlier copy is still here."
                : "That couldn't be kept. Your phone may be full.");
        });
    }
    void alerts() { you.alerts(); }

    boolean leaveFind() {
        if (story.finding()) { story.closeFinder(true); return true; }
        return bars.leaveSearch();
    }

    private Voice voice;

    /** A row's Listen opens the post and presses its play button once, unless that takes long or something else happens first. */
    void openAloud(String target) {
        String owner = app.owner();
        int calms = Sound.of(app).calms();
        app.navigate(target);
        if (owner != null) aloud = new Aloud(target, owner, calms, android.os.SystemClock.elapsedRealtime() + 15000);
    }

    /**
     * One press on Listen that waits for its article: which one, who pressed it and until when it counts. A Stop or a
     * Pause after it ends it, also one for something else that is still heard, or from outside the applet.
     */
    private record Aloud(String target, String owner, int calms, long until) {}
    private Aloud aloud;

    /** Whatever ends the wait ends it for good. Coming back to the article plays nothing. */
    void hush() { aloud = null; }

    /** Something else comes in front, or the whole window is gone. */
    void leaving() {
        hush();
        if (voice != null) voice.pause();
    }

    private void begin(String path) {
        if (!previewing()) readNow(path);
        Aloud one = aloud;
        if (one == null || previewing()) return; // A kept copy proves nobody. The wait goes on until the account answers.
        if (!one.target.equals(path)) { hush(); return; }
        list.post(() -> sound(one));
    }

    /** The menu with Listen may still slide away. The press waits for that, and everything is looked at after it. */
    private void sound(Aloud one) {
        if (one != aloud) return;
        if (Panel.any() && !Panel.up()) { Panel.after(() -> sound(one)); return; }
        hush();
        if (page != null && !previewing() && one.target.equals(page.optString("path")) && one.target.equals(app.path)
            && one.owner.equals(app.owner()) && one.calms == Sound.of(app).calms() && android.os.SystemClock.elapsedRealtime() < one.until
            && app.inFront() && !Panel.any() && !app.heldBack()) listen();
    }

    void startVoice() {
        if (page == null || !article || note) return;
        stopVoice();
        app.playback.stop();
        voice = new Voice(this);
        voice.begin();
    }

    /** The open page plays sound without a picture. */
    boolean hearing() { return page != null && "Audio".equals(page.optString("media")); }

    void stopVoice() {
        if (voice != null) voice.close();
        voice = null;
        if (app.playback != null) app.playback.tell();
    }

    /** The bar of the phone's voice, while it reads the open article or gets ready to. */
    View voice() { return voice == null ? null : voice.bar; }

    void listen() {
        if (page == null) return;
        if (hearing()) { play(original()); return; }
        if (!page.optString("media").isEmpty()) { app.playback.playMedia(); return; }
        menus.noRecording();
    }

    void download(JSONObject row) {
        if (app.shelf == null) return;
        if (app.shelf.downloads.busy(row)) downloads(); else app.shelf.downloads.start(row, false);
    }

    /** A finished or removed download changes the rows that mention it. */
    void downloaded() { if (adapter != null) adapter.notifyDataSetChanged(); }

    /** The list of episodes on this phone just became known. Only a page with one of them, or with a player, shows it. */
    void downloads(Downloads known) {
        JSONArray rows = rows();
        for (int i = 0; rows != null && i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (!known.has(row) && !row.optString("kind").equals("player")) continue;
            downloaded();
            return;
        }
    }

    void downloads() { if (app.shelf != null) new Listening(this).downloads(); }

    void play(JSONObject row) { play(row, -1); }

    /** Plays an episode, from a time when it is not negative. A free or downloaded one needs no page. */
    void play(JSONObject row, int from) {
        Playback playback = app.playback;
        // An episode heard to its end plays again. In a sequence, resuming would go on to the next one.
        boolean replay = playback.tape.playing(Downloads.id(row)) && playback.tape.over();
        if (!replay && playback.holds(Downloads.id(row))) {
            if (from >= 0) playback.seekMedia(playback.key(), from);
            playback.mediaCommand("resume");
        } else if (app.heldBack()) {
            return;
        } else if (!Downloads.id(row).isEmpty()) {
            // Whatever a list or the open page says, Substack is asked about this one episode.
            playback.play(row, from);
        } else {
            playback.playAll(Collections.singletonList(Shelf.link(row)));
        }
    }

    void openAccountRow(JSONObject row) {
        String target = row.optString("target"), title = row.optString("title");
        // The list can change while a finger is down. Open only the row that is still there.
        for (int i = 0; rows() != null && i < rows().length(); i++) {
            JSONObject live = rows().optJSONObject(i);
            if (target.equals(live.optString("target")) && title.equals(live.optString("title"))) { app.openAccountLink(target, title); return; }
        }
        notice("This list changed. Try again.");
    }

    void saveStory(boolean choose) {
        if (app.heldBack()) return;
        if (app.shelf != null && page != null) app.shelf.save(item(), choose);
    }

    /** The picture at the top of the open post, or nothing. */
    private String lead() {
        for (int i = 0; i < rows().length(); i++)
            if (rows().optJSONObject(i).optString("kind").equals("lead")) return rows().optJSONObject(i).optString("src");
        return "";
    }

    private Library.Item item() {
        StringBuilder excerpt = new StringBuilder();
        String author = "";
        for (int i = 0; i < rows().length() && excerpt.length() < 4000; i++) {
            JSONObject row = rows().optJSONObject(i);
            String kind = row.optString("kind");
            if (kind.equals("byline")) author = row.optString("author");
            if (kind.equals("actions")) break;
            if (!kind.equals("player") && !kind.equals("embed") && !row.optString("text").isEmpty())
                excerpt.append(row.optString("text")).append('\n');
        }
        String copy = excerpt.toString().trim();
        Library.Item item = new Library.Item(currentLink(), author, copy.substring(0, Math.min(copy.length(), 4000)), System.currentTimeMillis());
        JSONObject about = page.optJSONObject("about");
        if (article && !note && about != null) Shelf.name(item, about);
        if (about != null) try {
            JSONObject look = new JSONObject().put("minutes", about.optInt("minutes")).put("stamp", about.optLong("date")).put("paid", about.optBoolean("paid"));
            look.put("src", lead().isEmpty() ? about.optString("cover") : lead());
            item.look = Shelf.look(look);
        } catch (org.json.JSONException impossible) { /* It is saved without its looks. */ }
        return item;
    }
}
