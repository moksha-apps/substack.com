package applet;

import android.net.Uri;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;

/** The search page: a field, where to look, recent searches and matches from what is already loaded. */
final class Search {
    static final String[] NAMES = {"Top", "Posts", "Notes", "Publications", "People", "Podcasts"};
    private static final String[] SCOPES = {"", "?searching=all_posts", "", "?searching=publication", "?searching=profile", "?searching=podcast"};
    private static final int POSTS = 1, NOTES = 2;
    private final TextView[] chips = new TextView[NAMES.length];

    private final Reader reader;
    private final Kit kit;
    private final EditText query;
    private final LinearLayout matches, past;
    private final Pen pen;
    private Panel panel;
    /** Where the search key looks: everywhere, among podcasts when the person comes from there, or where the open results are from. */
    private int usual;
    private final Runnable update = this::updateMatches;

    static void open(Reader reader, boolean empty) { new Search(reader, empty); }

    private Search(Reader reader, boolean empty) {
        this.reader = reader;
        kit = reader.kit;
        pen = new Pen(reader);
        usual = reader.podcasts() ? NAMES.length - 1 : empty ? 0 : scope(reader);
        query = new EditText(reader.app);
        query.setSingleLine();
        query.setSaveEnabled(false);
        query.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        query.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_ACTION_SEARCH);
        hint();
        kit.plain(query);
        query.setPadding(0, kit.dp(10), 0, kit.dp(10));
        query.setOnEditorActionListener((v, id, event) -> {
            if (!Kit.entered(id, event)) return false;
            submit(usual);
            return true;
        });

        LinearLayout head = kit.row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(kit.dp(4), kit.dp(6), kit.dp(12), kit.dp(6));
        head.addView(kit.icon("left", "Back", kit.p.ink, () -> panel.dismiss()));
        LinearLayout field = kit.row();
        field.setGravity(Gravity.CENTER_VERTICAL);
        field.setBackground(kit.outline(kit.p.card, kit.p.accent, 3));
        field.addView(kit.icon("search", "Search Substack", kit.p.ink, () -> submit(usual)));
        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(0, -2, 1);
        field.addView(query, wide);
        ImageButton clear = kit.icon("x", "Clear search", kit.p.muted, () -> { query.setText(""); Keys.open(query, 0); });
        clear.setVisibility(View.GONE);
        field.addView(clear);
        head.addView(field, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout body = kit.column();
        List<View> ordered = new ArrayList<>();
        for (int i = 0; i < NAMES.length; i++) {
            int scope = i;
            // The marked one goes first, where it can be seen on a narrow phone too.
            chips[i] = kit.chip(NAMES[i], i == usual, false, () -> choose(scope));
            ordered.add(i == usual ? 0 : i, chips[i]);
        }
        body.addView(kit.chips(ordered.toArray(new View[0])));
        matches = kit.column();
        past = kit.column();
        body.addView(past);
        body.addView(matches);
        body.addView(kit.line("spark", "Explore", "Browse by subject", kit.chevron(), () -> {
            panel.dismiss();
            reader.app.navigate("/explore");
        }));
        query.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) {
                if (!pen.writes()) return;
                clear.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
                query.removeCallbacks(update);
                matches.removeAllViews();
                boolean blank = s.toString().isBlank();
                past.setVisibility(blank ? View.VISIBLE : View.GONE);
                if (blank || !query.isAttachedToWindow()) suggest();
                else query.postDelayed(update, 80);
            }
        });
        if (!empty && reader.page != null && reader.proven() && reader.destination.startsWith("/search/")) {
            query.setText(Uri.decode(reader.destination.split("[?]", 2)[0].substring("/search/".length())));
            query.selectAll();
        } else suggest();
        history();
        panel = reader.contents = reader.readerDialog().kind(Panel.Kind.PAGE).setTitle("Search Substack")
            .header(head).setView(kit.scroll(body)).setOnDismissListener(() -> {
                pen.drop();
                query.removeCallbacks(update);
            }).show();
        Keys.open(query);
    }

    private void hint() {
        query.setHint(usual == 0 ? "Posts, notes or people" : "Search " + NAMES[usual].toLowerCase(java.util.Locale.ROOT));
    }

    /** A filter can follow Posts. Notes reuses the Top page, with a different local selection. */
    static int scope(Reader reader) {
        String route = reader.destination;
        if (!route.startsWith("/search/")) return 0;
        int options = route.indexOf('?');
        if (options < 0) return reader.category.equals("Notes") ? NOTES : 0;
        String tab = route.substring(options).split("&", 2)[0];
        for (int i = 1; i < SCOPES.length; i++) if (tab.equals(SCOPES[i])) return i;
        return 0;
    }

    private void choose(int scope) {
        if (!pen.acts(query)) return;
        if (!query.getText().toString().isBlank()) { submit(scope); return; }
        if (usual != scope) {
            kit.markChip(chips[usual], false);
            usual = scope;
            kit.markChip(chips[usual], true);
            hint();
        }
        Keys.open(query, 0);
    }

    static void select(Reader reader, int scope) {
        results(reader, reader.destination.split("[?]", 2)[0], scope);
    }

    private static void results(Reader reader, String query, int scope) {
        String path = query + SCOPES[scope];
        if (scope == POSTS && reader.destination.contains(SCOPES[POSTS] + "&"))
            path += reader.destination.substring(reader.destination.indexOf('&'));
        String category = scope == NOTES ? "Notes" : "All";
        if (path.equals(reader.destination) && reader.page != null && reader.proven()) reader.pick(category);
        else {
            reader.nextCategory = category;
            reader.app.navigate(path);
        }
    }

    private void submit(int scope) {
        if (!pen.acts(query)) return; // Words from an earlier proof never go out.
        String value = query.getText().toString().trim();
        if (value.isEmpty()) { query.setError("Enter a search"); return; }
        if (value.length() > 180) { query.setError("Enter up to 180 characters"); return; }
        if (value.equals(".") || value.equals("..") || value.chars().anyMatch(Character::isISOControl)) {
            query.setError("Try a different search");
            return;
        }
        if (reader.page != null && reader.proven()) reader.recent.record(value);
        pen.drop();
        panel.dismiss();
        results(reader, "/search/" + Uri.encode(value), scope);
    }

    /** Only build local matches once a burst of typing settles. A stale panel cannot send words. */
    private void updateMatches() {
        if (pen.writes() && Panel.front(query)) suggest();
    }

    private void suggest() {
        String words = query.getText().toString().trim();
        if (words.length() > 180) return;
        if (!words.isEmpty() && reader.app.shelf != null) matches.addView(kit.line("bookmark", "Search your saved posts for “" + words + "”", null, kit.chevron(),
            () -> { if (reader.app.shelf != null) reader.app.shelf.search(words); }));
        if (reader.page == null || !reader.proven()) return;
        boolean first = true;
        for (JSONObject row : reader.places.matching(words)) {
            if (first) matches.addView(heading("Your subscriptions"));
            first = false;
            String title = row.optString("title");
            matches.addView(kit.line(reader.cards.face(row.optString("logo", row.optString("src")), title, 40, false), title, Reader.plan(row),
                kit.chevron(), kit.p.ink, () -> { panel.dismiss(); reader.cards.openPlace(row); }));
        }
        if (words.isEmpty()) return;
        first = true;
        for (String match : reader.recent.suggestions(words, labels())) {
            if (first) matches.addView(heading("Suggested searches"));
            first = false;
            TextView fill = kit.button(match, "search", Kit.Look.QUIET, false, () -> {
                if (!pen.acts(query)) return;
                query.setText(match);
                query.setSelection(query.length());
                Keys.open(query, 0);
            });
            fill.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            matches.addView(fill, -1, -2);
        }
    }

    private List<String> labels() {
        List<String> labels = new ArrayList<>();
        for (int i = 0; reader.visibleRows != null && i < reader.visibleRows.length() && i < 120; i++) {
            JSONObject row = reader.visibleRows.optJSONObject(i);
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

    private View heading(String words) {
        TextView label = kit.eyebrow(words);
        label.setPadding(kit.dp(16), kit.dp(16), kit.dp(16), kit.dp(8));
        return label;
    }

    private void history() {
        past.removeAllViews();
        if (!reader.proven() || reader.page == null || !reader.recent.hasTerms()) return;
        LinearLayout head = kit.row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(heading("Recent"), new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(kit.button("Clear", null, Kit.Look.PLAIN, true, () -> reader.readerDialog().setTitle("Clear recent searches?")
            .setMessage("Only the list on this phone is cleared.").setNegativeButton("Cancel", null)
            .setPositiveButton("Clear", (d, i) -> { reader.recent.clear(); history(); }).show()));
        past.addView(head);
        for (String value : reader.recent.terms())
            past.addView(kit.line("clock", value, null, kit.icon("x", "Remove " + value, kit.p.muted, () -> {
                reader.recent.remove(value);
                history();
            }), () -> { query.setText(value); submit(usual); }));
    }
}
