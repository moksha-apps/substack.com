package applet;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONObject;

/** The words of the episode that is playing. The current line is marked and a tap on any line plays from there. */
final class Words {
    private final Player player;
    private final Reader reader;
    private final MainActivity app;
    private final Kit kit;
    private final Palette p;
    private final String episode;
    private final List<Integer> shown = new ArrayList<>();
    private List<Episode.Line> lines;
    private Panel page;
    private LinearLayout body;
    private ListView list;
    private BaseAdapter adapter;
    private TextView back;
    private android.widget.ProgressBar progress;
    private String wanted = "";
    private int now = -1;
    private boolean browsing;

    Words(Player player) {
        this.player = player;
        reader = player.reader();
        app = reader.app;
        kit = reader.kit;
        p = kit.p;
        episode = Downloads.id(player.story());
    }

    void open() {
        LinearLayout whole = kit.column();
        whole.setBackgroundColor(p.night);
        LinearLayout head = kit.row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(kit.dp(8), kit.dp(6), kit.dp(8), kit.dp(6));
        head.addView(kit.icon("cd", "Back to the player", p.onNight, () -> page.dismiss()));
        TextView title = kit.text("Transcript", 15, 700, p.onNight);
        title.setGravity(Gravity.CENTER);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        android.widget.EditText field = reader.field("Find words", 80);
        field.setTextColor(p.onNight);
        field.setHintTextColor(p.nightMuted);
        field.setSingleLine(true);
        field.setBackground(null);
        field.setVisibility(View.GONE);
        head.addView(field, new LinearLayout.LayoutParams(0, kit.dp(48), 1));
        android.widget.ImageButton search = kit.icon("search", "Find words", p.onNight, () -> { });
        kit.tap(search, () -> {
            boolean find = field.getVisibility() == View.GONE;
            field.setVisibility(find ? View.VISIBLE : View.GONE);
            title.setVisibility(find ? View.GONE : View.VISIBLE);
            search.setImageDrawable(new Glyph(find ? "x" : "search", p.onNight, kit.dp(21)));
            search.setContentDescription(find ? "Close search" : "Find words");
            var keys = app.getSystemService(android.view.inputmethod.InputMethodManager.class);
            if (find) { field.requestFocus(); keys.showSoftInput(field, 0); }
            else { keys.hideSoftInputFromWindow(field.getWindowToken(), 0); field.setText(""); }
        });
        head.addView(search);
        field.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { find(s.toString()); }
            public void afterTextChanged(android.text.Editable s) { }
        });
        body = kit.column();
        whole.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        progress = new android.widget.ProgressBar(app, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);
        progress.setProgressTintList(android.content.res.ColorStateList.valueOf(p.peach));
        progress.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(Palette.fade(p.onNight, .3f)));
        progress.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-1, kit.dp(3));
        at.setMargins(kit.dp(24), kit.dp(12), kit.dp(24), kit.dp(24));
        whole.addView(progress, at);
        page = reader.readerDialog().kind(Panel.Kind.PAGE).paper(p.night).header(head).setView(whole).create();
        page.setOnDismissListener(() -> page = null);
        page.show();
        load();
    }

    void close() { if (page != null) page.dismiss(); }

    private void load() {
        say("Loading the words…", null);
        Episode.find(episode, found -> {
            if (page == null) return;
            if (!found.reached()) { say("The words didn't load", this::load); return; }
            if (found.words().isEmpty()) { say("Substack has no words for this episode", null); return; }
            Wire.words(found.words(), read -> { if (page != null) show(read); });
        });
    }

    void show(List<Episode.Line> read) {
        if (read == null) { say("The words didn't load", this::load); return; }
        if (read.isEmpty()) { say("Substack has no words for this episode", null); return; }
        lines = read;
        body.removeAllViews();
        list = new ListView(app);
        list.setDivider(null);
        list.setSelector(android.R.color.transparent);
        list.setClipToPadding(false);
        list.setPadding(0, kit.dp(12), 0, kit.dp(80));
        adapter = new BaseAdapter() {
            public int getCount() { return shown.size(); }
            public Object getItem(int i) { return shown.get(i); }
            public long getItemId(int i) { return shown.get(i); }
            public View getView(int i, View old, ViewGroup parent) { return line(shown.get(i), old); }
        };
        list.setAdapter(adapter);
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            public void onScrollStateChanged(AbsListView view, int state) { if (state == SCROLL_STATE_TOUCH_SCROLL) browse(true); }
            public void onScroll(AbsListView view, int first, int visible, int total) { }
        });
        body.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        back = kit.button("Back to the current line", null, Kit.Look.PLAIN, true, () -> { browse(false); follow(true); });
        back.setTextColor(p.peach);
        back.setVisibility(View.GONE);
        body.addView(back, -1, -2);
        find("");
        Motion.fadeIn(list);
        update(player.state());
    }

    private void say(String words, Runnable again) {
        body.removeAllViews();
        TextView note = kit.text(words, 16, 500, p.nightMuted);
        note.setPadding(kit.dp(24), kit.dp(24), kit.dp(24), kit.dp(12));
        body.addView(note);
        if (again == null) return;
        TextView retry = kit.button("Try again", null, Kit.Look.GOLD, true, again);
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-2, -2);
        at.setMarginStart(kit.dp(24));
        body.addView(retry, at);
    }

    private View line(int index, View old) {
        TextView view = old instanceof TextView kept ? kept : kit.text("", 19, 700, p.onNight);
        view.setPadding(kit.dp(24), kit.dp(10), kit.dp(24), kit.dp(10));
        view.setMinHeight(kit.dp(48));
        view.setTextColor(index == now ? p.onNight : Palette.fade(p.onNight, .62f));
        Episode.Line line = lines.get(index);
        if (wanted.isEmpty()) view.setText(line.words());
        else {
            var words = new android.text.SpannableString(line.words());
            String small = line.words().toLowerCase(Locale.ROOT);
            for (int at = small.indexOf(wanted); at >= 0 && at + wanted.length() <= words.length(); at = small.indexOf(wanted, at + wanted.length()))
                words.setSpan(new android.text.style.ForegroundColorSpan(p.peach), at, at + wanted.length(), 0);
            view.setText(words);
        }
        kit.tap(view, () -> {
            browse(false);
            app.playback.seekMedia(app.playback.key(), (int) line.from());
        });
        view.setContentDescription(line.words() + ". Plays from " + EpisodeProgress.stamp((int) line.from()));
        return view;
    }

    private void find(String words) {
        wanted = words.strip().toLowerCase(Locale.ROOT);
        if (lines == null) return;
        shown.clear();
        for (int i = 0; i < lines.size(); i++)
            if (wanted.isEmpty() || lines.get(i).words().toLowerCase(Locale.ROOT).contains(wanted)) shown.add(i);
        adapter.notifyDataSetChanged();
        browse(!wanted.isEmpty());
        if (wanted.isEmpty()) follow(false);
        else list.setSelection(0);
        back.setText(!wanted.isEmpty() ? shown.isEmpty() ? "No line has these words" : shown.size() + (shown.size() == 1 ? " line" : " lines") : "Back to the current line");
        Kit.enable(back, wanted.isEmpty());
    }

    /** While someone reads elsewhere in the text, the marked line no longer pulls the page along. */
    private void browse(boolean away) {
        browsing = away;
        back.setVisibility(away ? View.VISIBLE : View.GONE);
    }

    /** Which line is spoken at this second. */
    static int at(List<Episode.Line> lines, int elapsed) {
        int low = 0, high = lines.size() - 1;
        while (low < high) {
            int middle = (low + high + 1) / 2;
            if (lines.get(middle).from() <= elapsed + .5) low = middle;
            else high = middle - 1;
        }
        return low;
    }

    void update(JSONObject state) {
        if (page == null) return;
        if (state.optBoolean("veiled")) { // No account is proved, so the text doesn't tell how far it got.
            progress.setProgress(0);
            if (now >= 0 && adapter != null) { now = -1; adapter.notifyDataSetChanged(); }
            return;
        }
        int elapsed = state.optInt("elapsed"), length = state.optInt("duration");
        progress.setProgress(length > 0 ? (int) (1000L * elapsed / length) : 0);
        if (lines == null || state.optBoolean("loading")) return;
        int low = at(lines, elapsed);
        if (low == now) return;
        now = low;
        adapter.notifyDataSetChanged();
        if (!browsing) follow(true);
    }

    private void follow(boolean smooth) {
        int at = shown.indexOf(now), above = list.getHeight() / 3;
        if (at < 0) return;
        if (smooth && Motion.on(app) && Math.abs(at - list.getFirstVisiblePosition()) < 12) list.smoothScrollToPositionFromTop(at, above, (int) Motion.PAGE);
        else list.setSelectionFromTop(at, above);
    }
}
