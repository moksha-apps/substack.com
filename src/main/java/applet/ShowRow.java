package applet;

import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * "Picked for you" on Podcasts: one row of shows that scrolls sideways. Substack sends its shows late and in parts, so the
 * row has its full height before the first one is there, and later ones only join at its end.
 */
final class ShowRow {
    private static final int COVER = 140;
    private final Reader reader;
    private final MainActivity app;
    private final Kit kit;
    private final Map<String, JSONObject> shows = new LinkedHashMap<>();
    private final LinearLayout strip;
    private final TextView all, none;
    final LinearLayout view;

    ShowRow(Reader reader, MainActivity app) {
        this.reader = reader;
        this.app = app;
        kit = reader.kit;
        view = kit.column();
        view.setPadding(0, 0, 0, kit.dp(12));
        all = kit.button("See all", null, Kit.Look.PLAIN, true, this::list);
        view.addView(kit.section("Picked for you", all));
        Kit.Room room = new Kit.Room(app, card(new JSONObject()));
        strip = kit.row();
        strip.setPadding(kit.dp(16), 0, kit.dp(4), 0);
        HorizontalScrollView scroll = new HorizontalScrollView(app);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(strip);
        room.addView(scroll, -1, -1);
        none = kit.text("Shows that Substack picks for you appear here.", 14, 400, kit.p.muted);
        none.setGravity(Gravity.CENTER_VERTICAL);
        none.setPadding(kit.dp(16), 0, kit.dp(16), 0);
        room.addView(none, -1, -1);
        view.addView(room);
        fill(null);
    }

    /** Takes the shows of one answer. One that is there keeps its place, and a new one goes behind the last. */
    void fill(JSONArray rows) {
        for (int i = 0; rows != null && i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (!"directory".equals(row.optString("kind"))) continue;
            String target = row.optString("target");
            JSONObject before = shows.put(target, row);
            if (before != null && look(before).equals(look(row))) continue;
            int at = before == null ? strip.getChildCount() : new ArrayList<>(shows.keySet()).indexOf(target);
            if (before != null) strip.removeViewAt(at);
            strip.addView(card(row), at);
        }
        none.setVisibility(shows.isEmpty() ? View.VISIBLE : View.GONE);
        all.setVisibility(shows.isEmpty() ? View.INVISIBLE : View.VISIBLE);
    }

    private static String look(JSONObject row) { return row.optString("title") + "\n" + row.optString("src"); }

    private static String name(JSONObject row) { return row.optString("title").split("\n", 2)[0].trim(); }

    private View card(JSONObject row) {
        String name = name(row);
        LinearLayout card = kit.column();
        FrameLayout cover = reader.cards.face(row.optString("src"), name, COVER, false);
        card.addView(cover, kit.dp(COVER), kit.dp(COVER));
        TextView label = Kit.level(kit.text(name, 15, 500, kit.p.ink), 1);
        label.setPadding(0, kit.dp(8), 0, 0);
        card.addView(label, kit.dp(COVER), -2);
        card.setContentDescription(name);
        kit.tap(card, () -> reader.cards.openPlace(row));
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(kit.dp(COVER), -2);
        place.setMarginEnd(kit.dp(12));
        card.setLayoutParams(place);
        return card;
    }

    private void list() {
        if (reader.page == null || app.heldBack()) return;
        Panel.Builder sheet = reader.readerDialog().kind(Panel.Kind.SHEET).setTitle("Picked for you");
        for (JSONObject row : shows.values()) {
            String name = name(row);
            sheet.line(kit.line(reader.cards.face(row.optString("src"), name, 46, false), name, null,
                kit.icon("dots", "Options for " + name, kit.p.muted, () -> reader.placeMenu(row)), kit.p.ink,
                () -> { Panel.closeAll(); reader.cards.openPlace(row); }));
        }
        reader.contents = sheet.show();
    }
}
