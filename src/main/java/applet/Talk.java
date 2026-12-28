package applet;

import android.content.SharedPreferences;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The discussion under a post, and private reply drafts. Nothing here sends a reply. */
final class Talk {
    private final Reader reader;
    private final MainActivity app;
    private Panel discussion;
    private BaseAdapter adapter;
    private ListView list;
    private LinearLayout blank;
    private boolean settled, failed, newest;
    private final List<JSONObject> ordered = new ArrayList<>();
    private Runnable flush;

    Talk(Reader reader, MainActivity app) {
        this.reader = reader;
        this.app = app;
    }

    static void newestThreadsFirst(List<JSONObject> rows) { sortThreads(rows, false); }

    static void sortThreads(List<JSONObject> rows, boolean oldest) {
        List<List<JSONObject>> threads = new ArrayList<>();
        for (JSONObject row : rows) {
            if (threads.isEmpty() || row.optInt("depth") == 0) threads.add(new ArrayList<>());
            threads.get(threads.size() - 1).add(row);
        }
        threads.sort((a, b) -> (oldest ? -1 : 1) * Long.compare(b.get(0).optLong("stamp"), a.get(0).optLong("stamp")));
        rows.clear();
        for (List<JSONObject> thread : threads) rows.addAll(thread);
    }

    void clear() {
        // Save before the page and its owner go away.
        if (flush != null) flush.run();
        flush = null;
        if (discussion != null) discussion.dismiss();
        discussion = null;
        adapter = null;
    }

    boolean awaiting() { return discussion != null && reader.page != null && !reader.page.has("comments"); }
    boolean editing() { return flush != null && reader.contents != null && reader.contents.isShowing(); }

    void unavailable() {
        if (discussion == null || reader.page == null || reader.page.has("comments")) return;
        failed = true;
        update();
    }

    // Discussion

    void open() {
        if (reader.page == null || discussion != null) return;
        Kit kit = reader.kit;
        LinearLayout whole = kit.column();
        blank = kit.column();
        whole.addView(blank, -1, -2);
        list = new ListView(app);
        list.setDivider(new android.graphics.drawable.ColorDrawable(kit.p.line));
        list.setDividerHeight(1);
        list.setItemsCanFocus(true);
        list.setSelector(android.R.color.transparent);
        adapter = new BaseAdapter() {
            public int getCount() { return ordered.size(); }
            public JSONObject getItem(int i) { return ordered.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View old, ViewGroup parent) { return comment(getItem(i)); }
        };
        list.setAdapter(adapter);
        whole.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        if (selected("original") != null) {
            TextView write = kit.button(hasDraft("original") ? "Continue your comment" : "Write a comment", "edit", Kit.Look.FILLED, false,
                () -> app.writeReply("original"));
            LinearLayout foot = kit.column();
            foot.setPadding(reader.dp(16), reader.dp(10), reader.dp(16), reader.dp(10));
            foot.addView(write, -1, -2);
            whole.addView(kit.hairline());
            whole.addView(foot, -1, -2);
        }
        Panel[] shown = new Panel[1];
        View head = kit.header("Comments", () -> shown[0].dismiss(),
            kit.icon("sort", "Sort comments", kit.p.ink, this::sort),
            kit.icon("globe", "Open the discussion on Substack", kit.p.ink,
                () -> app.verifiedVisit(null, "Check reply permissions and the parent comment")));
        Panel opened = shown[0] = reader.readerDialog().kind(Panel.Kind.PAGE).header(head).setView(whole).create();
        settled = failed = false;
        discussion = opened;
        opened.setOnDismissListener(() -> {
            if (discussion == opened) { discussion = null; adapter = null; }
        });
        opened.show();
        update();
        if (!reader.page.has("comments")) app.openComments();
        whole.postDelayed(() -> {
            if (discussion != opened) return;
            settled = true;
            unavailable();
            update();
        }, 9000);
    }

    private void sort() {
        reader.readerDialog().setTitle("Sort comments").options(new String[]{"Top", "Newest"}, newest ? 1 : 0, (d, i) -> {
            d.dismiss();
            newest = i == 1;
            update();
            if (list != null) list.setSelection(0);
        }).show();
    }

    void update() {
        if (adapter == null || reader.page == null) return;
        Kit kit = reader.kit;
        ordered.clear();
        JSONArray source = reader.page.optJSONArray("comments");
        for (int i = 0; source != null && i < source.length(); i++) ordered.add(source.optJSONObject(i));
        if (newest) newestThreadsFirst(ordered);
        adapter.notifyDataSetChanged();
        blank.removeAllViews();
        if (!ordered.isEmpty()) return;
        if (failed && source == null) blank.addView(kit.empty(true, "Comments didn't load", "Substack didn't answer.",
            kit.button("Open original page", "globe", Kit.Look.OUTLINED, false, () -> app.verifiedVisit(null, "Read the discussion here"))));
        else if (source != null && settled) blank.addView(kit.empty(false, "No comments yet", "Be the first to say something."));
        else blank.addView(kit.skeleton(5, true, false));
    }

    private View comment(JSONObject row) {
        Kit kit = reader.kit;
        LinearLayout line = kit.row();
        line.setPadding(reader.dp(16 + Math.min(4, row.optInt("depth")) * 18), reader.dp(13), reader.dp(16), reader.dp(11));
        line.addView(reader.cards.face(row.optString("avatar"), row.optString("author", "Reader"), row.optInt("depth") > 0 ? 28 : 36, true));
        LinearLayout words = kit.column();
        words.setPadding(reader.dp(11), 0, 0, 0);
        LinearLayout name = kit.row();
        name.addView(Kit.clamp(kit.text(row.optString("author", "Reader"), 14, 700, kit.p.ink), 1));
        if (row.optLong("stamp") > 0) name.addView(kit.text(" · " + Story.date(row.optLong("stamp")), 13, 400, kit.p.muted));
        words.addView(name);
        if (!row.optString("parent").isEmpty()) words.addView(kit.note("Replying to " + row.optString("parent")));
        TextView body = kit.text(row.optString("text"), Math.max(15, reader.size - 3), 400, kit.p.ink);
        body.setLineSpacing(0, Story.LEADING[reader.spacing]);
        body.setPadding(0, reader.dp(4), 0, 0);
        body.setTextIsSelectable(true);
        words.addView(body);
        String id = row.optString("id");
        if (!reader.page.optBoolean("closed") && !row.optBoolean("closed") && id.matches("comment-[0-9]{1,24}")) {
            LinearLayout acts = kit.row();
            acts.addView(kit.button(hasDraft(id) ? "Continue reply" : "Reply", "reply", Kit.Look.QUIET, true, () -> app.writeReply(id)));
            acts.addView(new View(app), new LinearLayout.LayoutParams(0, 1, 1));
            acts.addView(kit.icon("dots", "More for this comment", kit.p.muted, () -> menu(row)));
            acts.setGravity(Gravity.CENTER_VERTICAL);
            words.addView(acts, -1, -2);
        }
        line.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        return line;
    }

    private void menu(JSONObject row) {
        String id = row.optString("id");
        String link = reader.currentLink() + "/comment/" + id.substring(id.indexOf('-') + 1);
        String author = row.optString("author", "this person");
        reader.readerDialog().setTitle(author)
            .item("reply", "Reply", () -> app.writeReply(id))
            .item("copy", "Copy text", () -> reader.menus.copy(row.optString("text"), "Text copied"))
            .item("copy", "Copy link", () -> reader.menus.copy(link, "Link copied"))
            .item("repeat", "Restack", () -> app.verifiedVisit(null, "Find this comment by " + author + " and choose Restack"))
            .item("mute", "Mute " + author, () -> app.verifiedVisit(null, "Open " + author + "'s comment menu and choose Mute"))
            .item("warn", "Report", null, null, true, () -> app.verifiedVisit(null, "Open " + author + "'s comment menu and choose Report"))
            .show();
    }

    // Replies

    /** The one item a reply would answer. Null when it is gone, repeated or closed. */
    JSONObject selected(String id) {
        if (reader.page == null) return null;
        JSONArray rows = reader.rows();
        boolean chat = reader.destination.equals("/chat") && MainActivity.chatThread(id);
        boolean closed = reader.page.optBoolean("closed");
        try {
            if (chat || reader.note && MainActivity.noteTarget(id) && !closed) {
                JSONObject match = null;
                for (int i = 0; i < rows.length(); i++) {
                    JSONObject row = rows.optJSONObject(i);
                    if (!id.equals(row.optString("target"))) continue;
                    if (match != null || row.optBoolean("closed") ||
                            !(chat ? "accountLink" : "reply").equals(row.optString("kind"))) return null;
                    match = row;
                }
                if (match == null) return null;
                return new JSONObject().put("id", id)
                    .put("author", chat ? match.optString("title") : match.optString("author", "Note"))
                    .put("text", chat ? "Check the conversation on Substack before sending." : match.optString("text"));
            }
            if (reader.article && id.equals("original") && !closed) {
                String author = "", excerpt = "";
                for (int i = 0; i < rows.length(); i++) {
                    JSONObject block = rows.optJSONObject(i);
                    String kind = block.optString("kind");
                    if ("byline".equals(kind)) author = block.optString("author");
                    if (excerpt.isEmpty() && (kind.equals("title") || kind.equals("p") || kind.equals("item"))) excerpt = block.optString("text");
                    if (kind.equals("actions")) break;
                }
                if (excerpt.isEmpty()) return null;
                return new JSONObject().put("id", id).put("author", author.isBlank() ? reader.note ? "Note" : "Article" : author)
                    .put("text", excerpt.substring(0, Math.min(300, excerpt.length())));
            }
        } catch (JSONException invalid) { return null; }
        if (discussion == null || closed) return null;
        JSONArray comments = reader.page.optJSONArray("comments");
        JSONObject found = null;
        for (int i = 0; comments != null && i < comments.length(); i++) {
            JSONObject row = comments.optJSONObject(i);
            if (row == null || !id.equals(row.optString("id"))) continue;
            if (found != null || row.optBoolean("closed")) return null;
            found = row;
        }
        return found;
    }

    boolean hasDraft(String id) {
        String owner = app.owner();
        return owner != null && app.getSharedPreferences("replies-" + owner, android.content.Context.MODE_PRIVATE)
            .contains(MainActivity.replyKey(reader.destination, id));
    }

    void compose(String id, SharedPreferences drafts, String key, java.util.concurrent.Executor worker, Runnable failure) {
        JSONObject row = selected(id);
        if (row == null || editing()) return;
        Kit kit = reader.kit;
        String author = row.optString("author", "Comment"), excerpt = row.optString("text");
        boolean chat = MainActivity.chatThread(id);
        LinearLayout panel = kit.column();
        panel.setPadding(reader.dp(20), reader.dp(14), reader.dp(20), reader.dp(12));
        LinearLayout quoted = kit.column();
        quoted.setPadding(reader.dp(13), reader.dp(10), reader.dp(13), reader.dp(10));
        quoted.setBackground(kit.outline(kit.p.card, kit.p.line, 3));
        quoted.addView(kit.text(author, 14, 700, kit.p.ink));
        quoted.addView(Kit.clamp(kit.note(excerpt), 3));
        panel.addView(quoted, -1, -2);
        EditText input = reader.field(chat ? "Write a message" : "Write a reply", 5000);
        kit.plain(input);
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setMinLines(6);
        input.setText(drafts.getString(key, ""));
        input.setSelection(input.length());
        panel.addView(input, -1, -2);
        TextView status = kit.note(chat ? "Kept on this phone. Opening the chat may mark messages as read."
            : "Kept on this phone. Substack sends it, so you copy it and paste it there.");
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        panel.addView(status);
        LinearLayout tools = kit.row();
        tools.addView(kit.icon("smile", "Add an emoji", kit.p.ink, () -> Emoji.pick(reader, face -> {
            int start = Math.max(0, Math.min(input.getSelectionStart(), input.getSelectionEnd()));
            input.getText().replace(start, Math.max(start, Math.max(input.getSelectionStart(), input.getSelectionEnd())), face);
        })));
        panel.addView(tools);
        Panel[] shown = new Panel[1];
        TextView review = kit.button(chat ? "Copy and open chat" : "Copy and reply", null, Kit.Look.FILLED, true, () -> {
            JSONObject live = selected(id);
            if (live == null || !author.equals(live.optString("author", "Comment")) || !excerpt.equals(live.optString("text"))) {
                status.setText("The original changed. Close this and read the conversation again. Your draft is kept.");
                return;
            }
            reader.menus.copy(input.getText().toString(), null);
            app.reviewReply(id, shown[0]);
        });
        Panel editor = shown[0] = reader.readerDialog().kind(Panel.Kind.PAGE)
            .header(kit.header(chat ? "Message" : "Reply", () -> shown[0].dismiss(), review)).setView(kit.scroll(panel)).create();
        reader.contents = editor;
        // Capture the original store. A proof change dismisses the editor and cannot redirect a save.
        int[] revision = {0};
        boolean[] changed = {false};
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
                        if (!saved) failure.run();
                        return;
                    }
                    changed[0] = !saved;
                    status.setText(saved ? "Saved on this phone. Nothing sent." : "Couldn't save. Copy the text before you close this.");
                });
            });
        };
        Runnable enable = () -> Kit.enable(review, !input.getText().toString().isBlank());
        enable.run();
        input.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) { }
            public void afterTextChanged(android.text.Editable value) {
                revision[0]++;
                changed[0] = true;
                enable.run();
                input.removeCallbacks(save);
                input.postDelayed(save, 450);
            }
        });
        flush = save;
        editor.setOnDismissListener(() -> {
            input.removeCallbacks(save);
            if (flush == save) flush = null;
            save.run();
        });
        editor.show();
        input.requestFocus();
    }
}
