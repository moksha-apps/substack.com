package applet;

import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Locale;
import org.json.JSONObject;

/** Chooses one existing conversation for a private draft. Only the live Chat list can supply a target. */
final class MessagePicker {
    private final MainActivity app;
    private final Reader reader;
    private final String owner;
    private final long ticket, proof;
    private final String target;
    private final ArrayList<JSONObject> choices = new ArrayList<>();
    private final ArrayList<JSONObject> visible = new ArrayList<>();
    private JSONObject chosen;
    private Panel sheet;
    private TextView review, status, retry;
    private EditText query;
    private ListView list;

    MessagePicker(MainActivity app, String owner, String target) {
        this.app = app;
        this.reader = app.reader;
        this.owner = owner;
        this.target = target;
        ticket = app.generation;
        proof = reader.proofs();
    }

    private boolean current() {
        return app.current(ticket) && proof == reader.proofs() && owner != null && owner.equals(app.owner()) && "/chat".equals(app.path) &&
            "/chat".equals(reader.destination) && reader.proven() && !reader.previewing();
    }

    /** An empty link means a new message started in Chat. */
    String link() { return target == null ? "" : "https://substack.com" + target; }

    void show() {
        if (!current() || !app.inFront() || sheet != null) return;
        if (Panel.any()) { Panel.after(this::show); return; }
        Kit kit = reader.kit;
        LinearLayout heading = kit.column();
        heading.setPadding(kit.dp(16), kit.dp(8), kit.dp(16), kit.dp(10));
        String title = target == null ? "New message" : "Send to";
        heading.addView(kit.text(title, 18, 700, kit.p.heading));
        query = kit.box(reader.field("Find people or groups", 120));
        query.setSingleLine(true);
        query.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        heading.addView(new View(app), 1, kit.dp(12));
        heading.addView(query, -1, -2);
        list = new ListView(app);
        list.setItemsCanFocus(true);
        list.setAdapter(new BaseAdapter() {
            public int getCount() { return visible.size(); }
            public JSONObject getItem(int index) { return visible.get(index); }
            public long getItemId(int index) { return index; }
            public View getView(int index, View old, ViewGroup parent) {
                JSONObject row = getItem(index);
                boolean selected = chosen == row;
                if (old != null && old.getTag() == row && old.isSelected() == selected) return old;
                String name = row.optString("title"), detail = row.optString("detail");
                if (detail.isBlank()) detail = row.optString("category");
                View face = reader.cards.face(row.optString("avatar"), name, 40, !"Subscriber".equals(row.optString("category")));
                View one = kit.line(face, name, detail, kit.mark(selected, false), kit.p.ink, () -> pick(row));
                one.setTag(row);
                one.setSelected(selected);
                one.setContentDescription(name + (detail.isBlank() ? "" : ", " + detail) + (selected ? ", selected" : ""));
                return one;
            }
        });
        LinearLayout footer = kit.column();
        footer.setPadding(kit.dp(16), kit.dp(8), kit.dp(16), kit.dp(12));
        status = kit.note("");
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        footer.addView(status);
        review = kit.button(target == null ? "Write message" : "Review link in draft", "edit", Kit.Look.FILLED, false, this::draft);
        footer.addView(review, -1, -2);
        retry = kit.button("Check Chat again", Kit.Look.OUTLINED, () -> {
            if (!current() || !choices.isEmpty()) return;
            sheet.dismiss();
            app.retryPicker(target);
        });
        footer.addView(retry, -1, -2);
        footer.addView(kit.button("Find someone else on Substack", Kit.Look.QUIET, () -> {
            if (!current()) return;
            sheet.dismiss();
            if (target == null) app.verifiedVisit(null, "Choose New message and check the recipient before sending");
            else app.verifiedVisit(target, "Choose Share, then Send as message");
        }), -1, -2);
        sheet = reader.readerDialog().kind(Panel.Kind.SHEET).setTitle(title).header(heading).setView(list).footer(footer)
            .setOnDismissListener(() -> { if (app.activePicker == this) app.activePicker = null; })
            .setOnCancelListener(() -> {
                if (target != null) Panel.after(() -> { if (current() && !Panel.up()) app.back(); });
            }).create();
        Saved.changed(query, this::find);
        sheet.show();
        app.activePicker = this;
        refresh();
    }

    /** Account proof can arrive before the conversation rows. Keep search text while the live list settles. */
    void refresh() {
        if (!current() || app.activePicker != this || !sheet.isShowing()) return;
        ArrayList<JSONObject> next = new ArrayList<>();
        var rows = reader.rows();
        for (int i = 0; rows != null && i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row == null) continue;
            String id = row.optString("target");
            if (!row.optString("title").isBlank() && MainActivity.chatThread(id) && reader.talk.selected(id) != null)
                next.add(row);
        }
        if (!next.isEmpty() && next.equals(choices)) return;
        choices.clear();
        choices.addAll(next);
        retry.setVisibility(choices.isEmpty() ? View.VISIBLE : View.GONE);
        review.setVisibility(choices.isEmpty() ? View.GONE : View.VISIBLE);
        query.setVisibility(choices.isEmpty() && query.length() == 0 ? View.GONE : View.VISIBLE);
        filter(query.getText().toString(), false);
    }

    private void find(String query) { filter(query, true); }

    private void filter(String query, boolean typing) {
        visible.clear();
        String part = query.strip().toLowerCase(Locale.ROOT);
        for (JSONObject row : choices)
            if (row.optString("title").toLowerCase(Locale.ROOT).contains(part)) visible.add(row);
        if (!visible.contains(chosen)) chosen = null;
        if (typing) list.setSelection(0);
        changed();
    }

    private void pick(JSONObject row) {
        if (!current() || !visible.contains(row)) return;
        chosen = row == chosen ? null : row;
        changed();
    }

    private void changed() {
        ((BaseAdapter) list.getAdapter()).notifyDataSetChanged();
        Kit.enable(review, chosen != null);
        status.setText(choices.isEmpty() ? "No conversations are available in this list." :
            visible.isEmpty() ? "No matching chats. Try a different name." :
            chosen == null ? "Choose one conversation. Nothing is sent here." :
            "Draft for " + chosen.optString("title") + ". Add your message on the next screen.");
    }

    private void draft() {
        if (!current() || chosen == null) return;
        String id = chosen.optString("target");
        JSONObject live = reader.talk.selected(id);
        if (live == null || !chosen.optString("title").equals(live.optString("author"))) {
            status.setText("This conversation changed. Check the list before choosing again.");
            return;
        }
        app.writeReply(id, this);
    }

    /** The picker can close or change selection while the app verifies the account. */
    boolean accepts(String id, JSONObject live) {
        return current() && app.inFront() && sheet != null && sheet.isShowing() && chosen != null && live != null &&
            id.equals(chosen.optString("target")) && chosen.optString("title").equals(live.optString("author"));
    }

    void close() { if (sheet != null) sheet.dismiss(); }
}
