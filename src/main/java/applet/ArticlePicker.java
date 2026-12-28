package applet;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.*;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.function.BiConsumer;

/** Only current drafts from one proven owner's store, never website or scheduled posts. */
final class ArticlePicker {
    private final List<DraftText.Entry> entries = new ArrayList<>();
    private int empty = -1;

    ArticlePicker(SharedPreferences storage) {
        for (int i = 0; i < ArticleDraft.COUNT; i++) {
            String key = ArticleDraft.prefix(i);
            DraftText.Article article = ArticleDraft.read(storage, key);
            // A cleared article can still have recoverable versions.
            if (article.empty() && !storage.contains(key + "version-current")) {
                if (empty == -1) empty = i;
            } else {
                entries.add(new DraftText.Entry(i, article, storage.getLong(key + "modified", 0)));
            }
        }
        entries.sort(Comparator.comparingLong(DraftText.Entry::modified).reversed());
    }

    AlertDialog dialog(MainActivity app, Reader reader, BiConsumer<AlertDialog, Integer> open) {
        LinearLayout panel = reader.column();
        panel.setBackgroundColor(reader.paper);
        int pad = reader.dp(16);
        panel.setPadding(pad, pad, pad, pad);
        LinearLayout bar = reader.bar();
        EditText search = ArticleDraft.field(app, reader, "Search private drafts", 120, 16, false);
        search.setSingleLine(true);
        bar.addView(search, new LinearLayout.LayoutParams(0, -2, 1));
        bar.addView(reader.button("Clear", () -> search.setText("")));
        if (!entries.isEmpty()) panel.addView(bar);
        LinearLayout results = reader.column();
        ScrollView scroll = new ScrollView(app);
        scroll.addView(results);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));
        TextView none = reader.text(entries.isEmpty() ? "No private articles yet." : "No drafts match your search.",
            16, reader.muted, Typeface.DEFAULT);
        none.setPadding(0, pad, 0, pad);
        results.addView(none);
        if (!entries.isEmpty()) none.setVisibility(View.GONE);
        AlertDialog.Builder builder = reader.readerDialog().setTitle("Article drafts")
            .setView(panel).setNegativeButton("Close", null);
        if (empty >= 0) builder.setPositiveButton("New article", (d, which) -> open.accept((AlertDialog) d, empty));
        else panel.addView(reader.text("All five drafts are in use on this phone.", 14, reader.muted, Typeface.DEFAULT));
        AlertDialog picker = builder.create();
        DateFormat date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);
        for (DraftText.Entry entry : entries) {
            LinearLayout row = reader.column();
            row.setPadding(reader.dp(8), reader.dp(12), reader.dp(8), reader.dp(12));
            TextView title = reader.text(entry.title(), 18, reader.ink, Typeface.DEFAULT_BOLD);
            title.setMaxLines(2);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(title);
            String stamp = entry.modified() > 0 ? date.format(new Date(entry.modified())) + " · " : "";
            row.addView(reader.text("Draft " + (entry.index() + 1) + " · " + stamp + entry.count(), 14, reader.muted, Typeface.DEFAULT));
            row.setFocusable(true);
            row.setOnClickListener(v -> open.accept(picker, entry.index()));
            results.addView(row);
        }
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void afterTextChanged(Editable value) {}
            public void onTextChanged(CharSequence query, int start, int before, int count) {
                boolean any = false;
                String term = query.toString();
                for (int i = 0; i < entries.size(); i++) {
                    boolean match = entries.get(i).matches(term);
                    results.getChildAt(i + 1).setVisibility(match ? View.VISIBLE : View.GONE);
                    any |= match;
                }
                none.setVisibility(any ? View.GONE : View.VISIBLE);
                scroll.scrollTo(0, 0);
            }
        });
        return picker;
    }
}
