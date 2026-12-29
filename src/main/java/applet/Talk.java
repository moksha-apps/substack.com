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
    private boolean settled, failed;
    private int order;
    private final List<JSONObject> ordered = new ArrayList<>();
    /** The whole public thread, or null until it has been read. */
    private List<JSONObject> everyone;
    private String allowed = "", writer = "";
    private LinearLayout foot;
    private TextView sorter;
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

    private static final String[] ORDERS = {"Top", "Newest", "Oldest"};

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
        foot = kit.column();
        whole.addView(foot, -1, -2);
        Panel[] shown = new Panel[1];
        sorter = kit.button(ORDERS[order], "sort", Kit.Look.PLAIN, true, this::sort);
        sorter.setContentDescription("Sort comments, " + ORDERS[order]);
        int total = reader.original().optInt("comments");
        View head = kit.header(total == 0 || reader.hideCounts() ? "Comments" : Cards.amount(total) + (total == 1 ? " comment" : " comments"),
            () -> shown[0].dismiss(), sorter,
            kit.icon("globe", "Open the discussion on Substack", kit.p.ink,
                () -> app.verifiedVisit(null, "Check reply permissions and the parent comment")));
        Panel opened = shown[0] = reader.readerDialog().kind(Panel.Kind.PAGE).header(head).setView(whole).create();
        settled = failed = false;
        everyone = null;
        allowed = "";
        discussion = opened;
        opened.setOnDismissListener(() -> {
            if (discussion == opened) { discussion = null; adapter = null; }
        });
        opened.show();
        update();
        if (!reader.page.has("comments")) app.openComments();
        readAll(opened);
        whole.postDelayed(() -> {
            if (discussion != opened) return;
            settled = true;
            unavailable();
            update();
        }, 9000);
    }

    /** The page lists the first comments. The public list has the whole thread, faces and counts. */
    private void readAll(Panel opened) {
        String key = Reaction.key(reader.destination);
        if (key == null || !key.startsWith("p-")) return;
        String id = key.substring(2);
        Wire.read("https://substack.com/api/v1/posts/by-id/" + id, reply -> {
            if (discussion != opened || reply.data() == null) return;
            JSONObject post = reply.data().optJSONObject("post"), pub = reply.data().optJSONObject("publication");
            if (post == null || pub == null) return;
            allowed = Place.text(post, "write_comment_permissions");
            writer = Place.text(pub, "author_id");
            update();
            String own = Place.text(pub, "custom_domain"), sub = Place.text(pub, "subdomain");
            String host = !own.isEmpty() ? own : sub + ".substack.com";
            if (!host.matches("[a-z0-9-]+(?:\\.[a-z0-9-]+)+")) return;
            Wire.read("https://" + host + "/api/v1/post/" + id + "/comments?all_comments=true&sort=best_first", comments -> {
                JSONArray found = comments.data() == null ? null : comments.data().optJSONArray("comments");
                if (discussion != opened || found == null) return;
                everyone = new ArrayList<>();
                flatten(found, 0, "");
                update();
            });
        });
    }

    private void flatten(JSONArray found, int depth, String parent) {
        for (int i = 0; i < found.length() && everyone.size() < 2000; i++) {
            JSONObject from = found.optJSONObject(i);
            if (from == null || from.optLong("id") <= 0) continue;
            JSONObject row = Crowd.note(from);
            boolean gone = from.optBoolean("deleted") || Place.text(from, "body").isEmpty();
            if (gone) Place.put(row, "text", "This comment was removed.");
            Place.put(row, "gone", gone);
            Place.put(row, "depth", depth);
            Place.put(row, "parent", parent);
            Place.put(row, "pinned", from.optLong("pinned_by_user_id") > 0);
            Place.put(row, "writer", !writer.isEmpty() && writer.equals(Place.text(from, "user_id")));
            JSONArray children = from.optJSONArray("children");
            if (gone && (children == null || children.length() == 0)) continue;
            everyone.add(row);
            if (children != null) flatten(children, depth + 1, row.optString("author"));
        }
    }

    private void sort() {
        reader.readerDialog().setTitle("Sort comments").options(ORDERS, order, (d, i) -> {
            d.dismiss();
            order = i;
            sorter.setText(ORDERS[i]);
            sorter.setContentDescription("Sort comments, " + ORDERS[i]);
            update();
            if (list != null) list.setSelection(0);
        }).show();
    }

    void update() {
        if (adapter == null || reader.page == null) return;
        Kit kit = reader.kit;
        ordered.clear();
        JSONArray source = reader.page.optJSONArray("comments");
        java.util.Set<String> known = new java.util.HashSet<>();
        if (everyone != null) for (JSONObject row : everyone) { ordered.add(row); known.add(row.optString("id")); }
        // A comment just written shows on the page before the public list has it.
        for (int i = 0; source != null && i < source.length(); i++)
            if (!known.contains(source.optJSONObject(i).optString("id"))) ordered.add(source.optJSONObject(i));
        if (order > 0) sortThreads(ordered, order == 2);
        adapter.notifyDataSetChanged();
        boolean off = reader.page.optBoolean("closed") || allowed.equals("none");
        foot(off);
        blank.removeAllViews();
        if (!ordered.isEmpty()) return;
        if (off) blank.addView(kit.empty(false, "Comments are closed", "The writer turned them off for this post."));
        else if (failed && source == null && everyone == null) blank.addView(kit.empty(true, "Comments didn't load", "Substack didn't answer.",
            kit.button("Open original page", "globe", Kit.Look.OUTLINED, false, () -> app.verifiedVisit(null, "Read the discussion here"))));
        else if (everyone != null || source != null && settled) {
            if (allowed.equals("only_paid")) blank.addView(kit.empty(false, "Only paid subscribers can comment", "Nobody has written here yet."));
            else blank.addView(kit.empty(false, "No comments yet", reader.page.optBoolean("locked") ? "Nobody has written here yet." : "Say the first thing.",
                reader.page.optBoolean("open") && selected("original") != null ? kit.button("Write a comment", Kit.Look.FILLED, () -> app.writeReply("original")) : null));
        } else blank.addView(kit.skeleton(5, true, false));
    }

    private void foot(boolean off) {
        Kit kit = reader.kit;
        foot.removeAllViews();
        if (off && ordered.isEmpty() || !off && selected("original") == null) return;
        // Substack showed the box for writing but closed to this account. Words already written stay within reach.
        boolean locked = !off && reader.page.optBoolean("locked");
        foot.addView(kit.hairline());
        LinearLayout box = kit.column();
        box.setBackgroundColor(kit.p.card);
        box.setPadding(kit.dp(16), kit.dp(10), kit.dp(16), kit.dp(10));
        foot.addView(box, -1, -2);
        if (off) { box.addView(kit.note("Comments are closed. You can still read them.")); return; }
        if (locked && !allowed.equals("only_paid")) {
            box.addView(kit.beside(kit.note("Substack doesn't let this account comment here."), kit.button("See why", "globe", Kit.Look.PLAIN, true, () -> app.verifiedVisit(null, "Open the comments to see who can write"))));
        }
        if (allowed.equals("only_paid") && !reader.page.optBoolean("open")) {
            box.addView(kit.note("Only paid subscribers can comment."));
            LinearLayout.LayoutParams under = new LinearLayout.LayoutParams(-1, -2);
            under.topMargin = kit.dp(8);
            box.addView(kit.button("See plans", Kit.Look.OUTLINED, reader.story::plans), under);
            if (!hasDraft("original")) return;
            ((LinearLayout.LayoutParams) under).bottomMargin = kit.dp(8);
        }
        if (locked && !hasDraft("original")) return;
        TextView write = kit.text(hasDraft("original") ? "Continue your comment" : "Write a comment", 16, 400, kit.p.muted);
        write.setGravity(Gravity.CENTER_VERTICAL);
        write.setMinHeight(kit.dp(48));
        write.setPaddingRelative(kit.dp(reader.myName().isEmpty() ? 14 : 46), 0, kit.dp(14), 0);
        write.setBackground(kit.touch(kit.outline(kit.p.paper, kit.p.edge, 3), 3));
        Kit.role(write, android.widget.Button.class);
        kit.tap(write, () -> app.writeReply("original"));
        android.widget.FrameLayout field = new android.widget.FrameLayout(app);
        field.addView(write, -1, -2);
        if (!reader.myName().isEmpty()) {
            View me = reader.cards.face(reader.myFace(), reader.myName(), 24, true);
            me.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            android.widget.FrameLayout.LayoutParams at = new android.widget.FrameLayout.LayoutParams(kit.dp(24), kit.dp(24), Gravity.CENTER_VERTICAL | Gravity.START);
            at.setMarginStart(kit.dp(12));
            field.addView(me, at);
        }
        box.addView(field, -1, -2);
    }

    private View comment(JSONObject row) {
        Kit kit = reader.kit;
        int depth = Math.min(4, row.optInt("depth")), step = kit.dp(18);
        String id = row.optString("id"), author = row.optString("author", "Reader");
        boolean live = selected(id) != null, gone = row.optBoolean("gone");
        LinearLayout box = kit.column();
        box.setPaddingRelative(kit.dp(16) + depth * step, kit.dp(13), kit.dp(4), gone ? kit.dp(13) : kit.dp(2));
        // One line for each comment above this one in the thread.
        android.graphics.Paint rail = new android.graphics.Paint();
        rail.setColor(kit.p.edge);
        box.setBackground(new android.graphics.drawable.ColorDrawable(0) {
            @Override public void draw(android.graphics.Canvas canvas) {
                for (int i = 0; i < depth; i++) {
                    int x = kit.dp(16) + i * step + kit.dp(4);
                    canvas.drawRect(x, getBounds().top, x + Math.max(1, kit.dp(1)), getBounds().bottom, rail);
                }
            }
        });
        if (gone) { box.addView(kit.note(row.optString("text"))); return box; }
        LinearLayout top = kit.row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout who = kit.row();
        who.setGravity(Gravity.CENTER_VERTICAL);
        who.setMinimumHeight(kit.dp(48));
        who.addView(reader.cards.face(row.optString("avatar"), author, depth > 0 ? 32 : 40, true));
        LinearLayout names = kit.column();
        names.setPadding(kit.dp(11), 0, 0, 0);
        names.addView(kit.roomy(kit.text(author, 15, 700, kit.p.heading), 1));
        String about = Cards.join(row.optBoolean("pinned") ? "Pinned" : "", row.optBoolean("writer") ? "Writer" : "", ago(row.optLong("stamp"), System.currentTimeMillis()));
        if (!about.isEmpty()) names.addView(kit.roomy(kit.text(about, 13, 400, kit.p.muted), 1));
        who.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        if (!row.optString("profile").isEmpty()) {
            who.setContentDescription(Cards.join(author, about, "Open profile"));
            kit.tap(who, () -> reader.cards.openPerson(row, null));
        }
        top.addView(who, new LinearLayout.LayoutParams(0, -2, 1));
        if (id.matches("comment-[0-9]{1,24}"))
            top.addView(kit.icon("dots", "More for this comment", kit.p.muted, () -> menu(row, live)), kit.dp(48), kit.dp(48));
        box.addView(top);
        TextView body = kit.text(row.optString("text"), Math.max(15, reader.size - 3), 400, kit.p.ink);
        body.setLineSpacing(0, Story.LEADING[reader.spacing]);
        body.setPadding(0, kit.dp(6), kit.dp(12), kit.dp(live || row.has("likes") ? 4 : 12));
        body.setTextIsSelectable(true);
        box.addView(body);
        // Likes and restacks open the comment on Substack.
        if (live && row.has("target")) box.addView(reader.cards.actions(row, true));
        else if (row.has("target")) {
            LinearLayout line = kit.row();
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.addView(reader.cards.totals(row), new LinearLayout.LayoutParams(0, -2, 1));
            line.addView(kit.button("Open to reply", "reply", Kit.Look.QUIET, true, () -> reader.cards.open(row, null)));
            box.addView(line, -1, -2);
        }
        else if (live) box.addView(kit.button(hasDraft(id) ? "Continue reply" : "Reply", "reply", Kit.Look.QUIET, true, () -> app.writeReply(id)));
        return box;
    }

    static String ago(long stamp, long now) {
        long minutes = (now - stamp) / 60000;
        if (stamp <= 0) return "";
        if (minutes < 1) return "Now";
        if (minutes < 60) return minutes + "m";
        if (minutes < 1440) return minutes / 60 + "h";
        return minutes < 10080 ? minutes / 1440 + "d" : Story.date(stamp);
    }

    private void menu(JSONObject row, boolean live) {
        String id = row.optString("id"), author = row.optString("author", "this person");
        String link = row.has("target") ? "https://substack.com" + row.optString("target") : reader.currentLink();
        boolean mine = !reader.myPath().isEmpty() && reader.myPath().equalsIgnoreCase(row.optString("profile"));
        String target = row.has("target") ? row.optString("target") : null, find = target == null ? "This comment has no link of its own. Find it on this page, open its menu and choose " : "Open the menu and choose ";
        Panel.Builder sheet = reader.readerDialog().setTitle(mine ? "Your comment" : "Comment from " + author);
        if (mine) sheet.item("edit", "Edit", () -> app.verifiedVisit(target, find + "Edit"));
        else if (live) sheet.item("reply", hasDraft(id) ? "Continue reply" : "Reply", () -> app.writeReply(id));
        else if (target != null) sheet.item("reply", "Reply", () -> reader.cards.open(row, null));
        sheet.item("copy", "Copy text", () -> reader.menus.copy(row.optString("text"), "Text copied"))
            .item("link", target == null ? "Copy the page’s link" : "Copy link", target == null ? "This comment has none of its own" : null, null, false,
                () -> reader.menus.copy(link, "Link copied"));
        if (mine) sheet.item("trash", "Delete", null, null, true, () -> app.verifiedVisit(target, find + "Delete"));
        else {
            if (live && target != null) sheet.item("repeat", "Restack", () -> reader.menus.restack(row));
            sheet.item("belloff", "Mute " + author, () -> app.verifiedVisit(target, find + "Mute"))
                .item("warn", "Report", null, null, true, () -> app.verifiedVisit(target, find + "Report"));
        }
        sheet.show();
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
        return owner != null && Prefs.of(app, "replies-" + owner)
            .contains(MainActivity.replyKey(reader.destination, id));
    }

    /** The applet goes to the back. What was typed since the last pause is written now. */
    void flush() { if (editing()) flush.run(); }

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
        // Words whose last write failed come before what the phone holds.
        String held = Prefs.held(drafts, key) instanceof String words ? words : null;
        input.setText(held != null ? held : drafts.getString(key, ""));
        input.setSelection(input.length());
        panel.addView(input, -1, -2);
        TextView status = kit.note(chat ? "Kept on this phone. Opening the chat may mark messages as read."
            : "Kept on this phone. Substack sends it, so you copy it and paste it there.");
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        panel.addView(status);
        LinearLayout tools = kit.row();
        java.util.function.Consumer<String> insert = words -> {
            int start = Math.max(0, Math.min(input.getSelectionStart(), input.getSelectionEnd()));
            input.getText().replace(start, Math.max(start, Math.max(input.getSelectionStart(), input.getSelectionEnd())), words);
        };
        tools.addView(kit.icon("smile", "Add an emoji", kit.p.ink, () -> Emoji.pick(reader, insert::accept)));
        tools.addView(kit.icon("link", "Add a link", kit.p.ink, () -> reader.menus.askLink(url -> insert.accept((input.length() == 0 ? "" : " ") + url))));
        tools.addView(kit.icon("image", "Add a photo", kit.p.ink, () -> reader.readerDialog().setTitle("Substack adds a photo")
            .setMessage("Write your words here first. Then copy them and open Substack, where you paste them, add the photo and send.")
            .setNegativeButton("Keep writing", null).show()));
        panel.addView(tools);
        Panel[] shown = new Panel[1];
        Runnable[] leave = new Runnable[1], after = new Runnable[1];
        java.util.function.Consumer<Runnable>[] keep = new java.util.function.Consumer[1];
        TextView review = kit.button(chat ? "Copy and open chat" : "Copy and reply", null, Kit.Look.FILLED, true, () -> {
            JSONObject live = selected(id);
            if (live == null || !author.equals(live.optString("author", "Comment")) || !excerpt.equals(live.optString("text"))) {
                status.setText("The original changed. Close this and read the conversation again. Your draft is kept.");
                return;
            }
            keep[0].accept(() -> {
                // The page can change while the phone writes.
                JSONObject now = selected(id);
                if (now == null || !author.equals(now.optString("author", "Comment")) || !excerpt.equals(now.optString("text"))) {
                    status.setText("The original changed. Close this and read the conversation again. Your draft is kept.");
                    return;
                }
                reader.menus.copy(input.getText().toString(), null);
                app.reviewReply(id, shown[0]);
            });
        });
        Panel editor = shown[0] = reader.readerDialog().kind(Panel.Kind.PAGE)
            .header(kit.header(chat ? "Message" : "Reply", () -> leave[0].run(), review)).setView(kit.scroll(panel))
            .setBack(() -> { leave[0].run(); return true; }).create();
        reader.contents = editor;
        // Capture the original store. A proof change dismisses the editor and cannot redirect a save.
        int[] revision = {0};
        boolean[] changed = {held != null}, saving = {false};
        String[] taken = {input.getText().toString()};
        Pen pen = new Pen(reader);
        Runnable save = () -> {
            if (!changed[0]) return;
            input.removeCallbacks(flush);
            changed[0] = false;
            saving[0] = true;
            status.setText("Saving…");
            String value = taken[0];
            int version = revision[0];
            worker.execute(() -> {
                SharedPreferences.Editor write = Prefs.spare(drafts, drafts.edit(), key);
                boolean saved = Prefs.settle(drafts, key, value, (value.isEmpty() ? write.remove(key) : write.putString(key, value)).commit());
                app.runOnUiThread(() -> {
                    if (revision[0] != version) return;
                    saving[0] = false;
                    Runnable next = after[0];
                    after[0] = null;
                    if (!editor.isShowing()) {
                        if (!saved) failure.run();
                        return;
                    }
                    changed[0] = !saved;
                    status.setText(saved ? "Saved on this phone. Nothing sent." : "Couldn't save. The text is still here. Copy it, or try again.");
                    if (saved && next != null) next.run();
                });
            });
        };
        // Goes on once the phone has the last words. The editor stays open when it can't write them.
        keep[0] = then -> {
            if (!changed[0] && !saving[0]) { then.run(); return; }
            after[0] = then;
            save.run();
        };
        Runnable enable = () -> Kit.enable(review, !input.getText().toString().isBlank());
        enable.run();
        input.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) { }
            public void afterTextChanged(android.text.Editable value) {
                if (!pen.writes()) return;
                taken[0] = value.toString();
                revision[0]++;
                changed[0] = true;
                // Copying waited for the words as they were. New ones need a new tap.
                after[0] = null;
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
            pen.drop();
        });
        leave[0] = () -> {
            if (input.getText().toString().isBlank()) { editor.dismiss(); return; }
            reader.readerDialog().setTitle(chat ? "Keep this message?" : "Keep this reply?")
                .setMessage("It can wait on this phone until you come back.")
                .setNegativeButton("Delete", (d, which) -> { input.setText(""); editor.dismiss(); })
                .setPositiveButton("Keep draft", (d, which) -> keep[0].accept(editor::dismiss)).show();
        };
        editor.show();
        if (held != null) input.postDelayed(save, 450);
        Keys.open(input, Motion.PAGE);
    }
}
