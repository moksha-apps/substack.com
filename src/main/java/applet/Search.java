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
    private static final String[] NAMES = {"Top", "Posts", "Publications", "People", "Podcasts"};
    private static final String[] SCOPES = {"", "?searching=all_posts", "?searching=publication", "?searching=profile", "?searching=podcast"};

    private final Reader reader;
    private final Kit kit;
    private final EditText query;
    private final LinearLayout matches, past;
    private final Pen pen;
    private Panel panel;
    /** Where the search key looks: everywhere, among podcasts when the person comes from there, or where the open results are from. */
    private final int usual;

    static void open(Reader reader, boolean empty) { new Search(reader, empty); }

    private Search(Reader reader, boolean empty) {
        this.reader = reader;
        kit = reader.kit;
        pen = new Pen(reader);
        usual = reader.podcasts() ? NAMES.length - 1 : empty ? 0 : scope(reader.destination);
        query = new EditText(reader.app);
        query.setSingleLine();
        query.setSaveEnabled(false);
        query.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        query.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_ACTION_SEARCH);
        query.setHint(NAMES[usual].equals("Podcasts") ? "Podcasts" : "Posts, publications or people");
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
        field.setPadding(kit.dp(12), 0, 0, 0);
        field.setBackground(kit.outline(kit.p.card, kit.p.accent, 3));
        field.addView(kit.glyph("search", kit.p.muted, 18));
        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(0, -2, 1);
        wide.setMarginStart(kit.dp(10));
        field.addView(query, wide);
        ImageButton clear = kit.icon("x", "Clear search", kit.p.muted, () -> { query.setText(""); Keys.open(query, 0); });
        clear.setVisibility(View.GONE);
        field.addView(clear);
        head.addView(field, new LinearLayout.LayoutParams(0, -2, 1));

        LinearLayout body = kit.column();
        List<View> chips = new ArrayList<>();
        for (int i = 0; i < NAMES.length; i++) {
            int scope = i;
            // The marked one goes first, where it can be seen on a narrow phone too.
            chips.add(i == usual ? 0 : i, kit.chip(NAMES[i], i == usual, false, () -> submit(scope)));
        }
        body.addView(kit.chips(chips.toArray(new View[0])));
        matches = kit.column();
        past = kit.column();
        body.addView(matches);
        body.addView(past);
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
                suggest();
            }
        });
        if (!empty && reader.page != null && reader.destination.startsWith("/search/")) {
            query.setText(Uri.decode(reader.destination.split("[?]", 2)[0].substring("/search/".length())));
            query.selectAll();
        }
        history();
        panel = reader.contents = reader.readerDialog().kind(Panel.Kind.PAGE).header(head).setView(kit.scroll(body)).show();
        Keys.open(query);
    }

    private static int scope(String route) {
        for (int i = 1; i < SCOPES.length; i++) if (route.startsWith("/search/") && route.endsWith(SCOPES[i])) return i;
        return 0;
    }

    private void submit(int scope) {
        if (!pen.acts(query)) return; // Words from an earlier proof never go out.
        String value = query.getText().toString().trim();
        if (value.isEmpty()) { query.setError("Enter a search"); return; }
        if (value.equals(".") || value.equals("..") || value.length() > 180) { query.setError("Try a shorter search"); return; }
        if (reader.page != null) reader.recent.record(value);
        pen.drop();
        panel.dismiss();
        reader.app.navigate("/search/" + Uri.encode(value) + SCOPES[scope]);
    }

    private void suggest() {
        matches.removeAllViews();
        String words = query.getText().toString().trim();
        if (words.isEmpty()) return;
        if (reader.app.shelf != null) matches.addView(kit.line("bookmark", "Search your saved posts for “" + words + "”", null, kit.chevron(),
            () -> { if (reader.app.shelf != null) reader.app.shelf.search(words); }));
        if (reader.page == null) return;
        boolean first = true;
        if (reader.proven()) for (JSONObject row : reader.places.matching(words)) {
            if (first) matches.addView(heading("Your subscriptions"));
            first = false;
            String title = row.optString("title");
            matches.addView(kit.line(reader.cards.face(row.optString("logo", row.optString("src")), title, 40, false), title, Reader.plan(row),
                kit.chevron(), kit.p.ink, () -> { panel.dismiss(); reader.cards.openPlace(row); }));
        }
        first = true;
        for (String match : reader.recent.suggestions(query.getText().toString(), labels())) {
            if (first) matches.addView(heading("On this page"));
            first = false;
            TextView fill = kit.button(match, "search", Kit.Look.QUIET, false, () -> { query.setText(match); submit(usual); });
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
        if (reader.page == null || !reader.recent.hasTerms()) return;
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
