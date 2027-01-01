package applet;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import computer.nirvana.moksha.runtime.ExpandableLinkPanel;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** The article beneath an outside page. Every control stays bound to that original article. */
final class LinkedPost implements ExpandableLinkPanel, View.OnAttachStateChangeListener {
    private final Reader reader;
    private final MainActivity app;
    private final Kit kit;
    private final String owner, path;
    private final long ticket, proof;
    private final LinearLayout panel, heading, controls, thread;
    private final TextView title, publication, discussion;
    private final View mark, arrow;
    private Call comments;
    private boolean closed, checking, returning, expanded, small;

    static LinkedPost forArticle(Reader reader) {
        return reader.article && !reader.note && reader.proven() && reader.page != null && !reader.previewing()
            && !reader.page.has("copied") && reader.destination.equals(reader.page.optString("path"))
            ? new LinkedPost(reader) : null;
    }

    private LinkedPost(Reader reader) {
        this.reader = reader;
        app = reader.app;
        kit = reader.kit;
        owner = app.owner();
        path = reader.destination;
        ticket = app.generation;
        proof = reader.proofs();
        JSONObject row = reader.original();
        panel = kit.column();
        panel.setBackgroundColor(reader.paper);
        panel.addOnAttachStateChangeListener(this);
        heading = kit.row();
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setMinimumHeight(kit.dp(48));
        heading.setPadding(kit.dp(16), 0, kit.dp(6), 0);
        String name = row.optString("pub", row.optString("author"));
        mark = reader.cards.face(row.optString("logo"), name.isBlank() ? "Substack" : name, 34, false);
        heading.addView(mark);
        LinearLayout lines = kit.column();
        String headline = reader.headline();
        title = Kit.clamp(kit.text(headline.isBlank() ? "Original post" : headline, 15, 700, kit.p.heading), 1);
        publication = Kit.clamp(kit.text(name, 13, 400, kit.p.muted), 1);
        lines.addView(title);
        lines.addView(publication);
        lines.setPadding(kit.dp(10), kit.dp(5), kit.dp(6), kit.dp(5));
        heading.addView(lines, new LinearLayout.LayoutParams(0, -2, 1));
        arrow = kit.glyph("cu", kit.p.muted, 18);
        heading.addView(arrow, kit.dp(40), kit.dp(40));
        Kit.role(heading, android.widget.Button.class);
        kit.tap(heading, this::toggle);
        panel.addView(heading, -1, -2);
        controls = kit.row();
        controls.setPadding(kit.dp(8), 0, kit.dp(8), 0);
        Cards.Act like = reader.cards.new Act(kit, Reaction.LIKE, row);
        Cards.Act restack = reader.cards.new Act(kit, Reaction.RESTACK, row);
        discussion = Cards.pair(kit, "comment", reader.hideCounts() ? "" : Cards.amount(row.optInt("comments")));
        Cards.Keep save = reader.cards.new Keep(kit, row);
        kit.tap(like, () -> returnTo(() -> reader.there(Reaction.LIKE, reader.original())));
        kit.tap(discussion, this::toggle);
        kit.tap(restack, () -> returnTo(() -> reader.restack(reader.original())));
        kit.tap(save, () -> act(() -> { reader.saveStory(false); save.draw(); }));
        save.setOnLongClickListener(view -> {
            if (!Panel.left(view)) act(() -> { reader.saveStory(true); save.draw(); });
            return true;
        });
        View share = kit.icon("share", "Share post", kit.p.muted, () -> returnTo(() -> reader.shareRow(reader.original())));
        for (View action : new View[]{like, discussion, restack, save, share})
            controls.addView(action, new LinearLayout.LayoutParams(0, kit.dp(48), 1));
        panel.addView(controls, -1, -2);
        thread = kit.column();
        panel.addView(thread, -1, -2);
        draw();
    }

    @Override public View getView() { return panel; }
    @Override public boolean isExpanded() { return expanded; }

    private boolean current() {
        return app.current(ticket) && proof == reader.proofs() && owner.equals(app.owner()) && reader.proven()
            && path.equals(app.path) && path.equals(reader.destination) && reader.page != null
            && path.equals(reader.page.optString("path")) && !reader.previewing() && !reader.page.has("copied");
    }

    private boolean active() {
        return !closed && !returning && app.linked == this && panel.isAttachedToWindow() && app.inFront() && current();
    }

    /** A private action is meaningful only for the account that opened the article. */
    private void act(Runnable next) {
        if (!active() || checking) return;
        checking = true;
        app.session.accountScope("main").whenCompleteAsync((scope, error) -> {
            checking = false;
            if (!active()) return;
            if (error == null && scope.filter(owner::equals).isPresent()) next.run();
            else revoke();
        }, app.main);
    }

    /** Leave the outside browser before a menu, an editor or an operation that moves the main page. */
    private void returnTo(Runnable next) {
        if (!active()) return;
        returning = true;
        app.session.showWebsite("main", false).whenCompleteAsync((hidden, error) -> {
            if (!current() || !app.inFront()) return;
            if (error != null || !Boolean.TRUE.equals(hidden)) { returning = false; return; }
            app.session.accountScope("main").whenCompleteAsync((scope, failure) -> {
                if (app.linked == null && current() && app.inFront() && !Panel.up() &&
                        failure == null && scope.filter(owner::equals).isPresent()) next.run();
            }, app.main);
        }, app.main);
    }

    @Override public void compact(boolean shortRow) {
        if (closed || expanded || shortRow == small) return;
        small = shortRow;
        draw();
    }

    /** A second upward drag leaves an already open discussion in place. */
    @Override public void expand() {
        if (!active() || expanded) return;
        compact(false);
        toggle();
    }

    private void draw() {
        mark.setVisibility(small ? View.GONE : View.VISIBLE);
        publication.setVisibility(small || publication.length() == 0 ? View.GONE : View.VISIBLE);
        controls.setVisibility(small ? View.GONE : View.VISIBLE);
        thread.setVisibility(expanded ? View.VISIBLE : View.GONE);
        arrow.setRotation(expanded ? 180 : 0);
        discussion.setContentDescription(expanded ? "Hide comments" : "Show comments");
        heading.setContentDescription(title.getText() + (small ? ", show post actions" : expanded ? ", hide comments" : ", show comments"));
    }

    private void toggle() {
        if (!active()) return;
        if (small) { compact(false); return; }
        if (back()) return;
        expanded = true;
        draw();
        LinearLayout head = kit.row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(kit.dp(16), 0, kit.dp(4), 0);
        int count = reader.original().optInt("comments");
        String label = count <= 0 || reader.hideCounts() ? "Comments" : Cards.amount(count) + (count == 1 ? " comment" : " comments");
        head.addView(kit.text(label, 15, 700, kit.p.heading), new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(kit.icon("open", "Open full discussion", kit.p.ink, () -> returnTo(reader::comments)));
        thread.addView(kit.hairline());
        thread.addView(head);
        thread.addView(kit.hairline());
        LinearLayout body = kit.column();
        thread.addView(body);
        JSONArray visible = reader.page.optJSONArray("comments");
        if (visible != null && visible.length() > 0) {
            List<JSONObject> rows = new ArrayList<>();
            for (int i = 0; i < visible.length(); i++) if (visible.optJSONObject(i) != null) rows.add(visible.optJSONObject(i));
            populate(body, rows);
        } else {
            body.addView(kit.line("comment", "Loading comments…", null, null, null));
            Call call = comments = new Call();
            Discussion.read(path, call, ignored -> { }, rows -> {
                if (comments == call && expanded && current()) populate(body, rows);
            });
        }
        boolean write = reader.page.optBoolean("open") && reader.talk.selected("original") != null;
        thread.addView(kit.button(write ? "Write a comment" : "Open discussion", "comment", Kit.Look.QUIET, false,
            () -> returnTo(write ? () -> app.writeReply("original") : reader::comments)));
    }

    private void populate(LinearLayout body, List<JSONObject> rows) {
        body.removeAllViews();
        if (rows == null || rows.isEmpty()) {
            body.addView(kit.line("comment", rows == null ? "Comments didn't load" : "No public comments yet", null, null, null));
            return;
        }
        ListView list = new ListView(app);
        list.setItemsCanFocus(true);
        list.setAdapter(new BaseAdapter() {
            public int getCount() { return rows.size(); }
            public JSONObject getItem(int i) { return rows.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View old, ViewGroup parent) {
                JSONObject row = getItem(i);
                if (old != null && old.getTag() == row) return old;
                View one = reader.talk.comment(row, () -> returnTo(reader::comments));
                one.setTag(row);
                return one;
            }
        });
        int room = app.getResources().getDisplayMetrics().heightPixels;
        body.addView(list, -1, Math.max(kit.dp(88), Math.min(room * 2 / 5, room * 4 / 5 - kit.dp(240))));
    }

    @Override public boolean back() {
        if (closed || !expanded) return false;
        if (comments != null) comments.end();
        comments = null;
        thread.removeAllViews();
        expanded = false;
        draw();
        return true;
    }

    /** A separate browser can remain open after proof disappears. Remove the title and all actions immediately. */
    void revoke() {
        if (closed) return;
        closed = true;
        expanded = false;
        if (comments != null) comments.end();
        if (app.linked == this) app.linked = null;
        panel.removeOnAttachStateChangeListener(this);
        panel.removeAllViews();
        if (panel.isAttachedToWindow()) panel.addView(kit.button("Return to Substack", Kit.Look.QUIET,
            () -> { if (app.session != null) app.session.showWebsite("main", false); }));
    }

    @Override public void onViewAttachedToWindow(View view) { if (!current()) revoke(); }
    @Override public void onViewDetachedFromWindow(View view) { revoke(); }
}
