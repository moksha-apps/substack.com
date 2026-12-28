package applet;

import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** A small emoji sheet. Names come from Unicode, so search needs no word list. */
final class Emoji {
    private static final String[] GROUPS = {"Recent", "Faces", "Nature", "Food", "Travel", "Things"};
    // First and last character of each run.
    private static final int[][] RUNS = {
        {}, {0x1F600, 0x1F644, 0x1F910, 0x1F92F, 0x1F44A, 0x1F450, 0x1F64B, 0x1F64F},
        {0x1F400, 0x1F43E, 0x1F330, 0x1F33F, 0x1F300, 0x1F30A},
        {0x1F345, 0x1F37F, 0x1F950, 0x1F96F},
        {0x1F680, 0x1F69F, 0x1F3E0, 0x1F3F0, 0x1F5FB, 0x1F5FF, 0x1F303, 0x1F309},
        {0x1F3A0, 0x1F3C4, 0x1F380, 0x1F393, 0x1F4A0, 0x1F4BF, 0x1F4D0, 0x1F4E0, 0x1F493, 0x1F49F}};
    private static final List<String> RECENT = new ArrayList<>();

    private Emoji() { }

    static void pick(Reader reader, Consumer<String> chosen) {
        Kit kit = reader.kit;
        EditText find = kit.box(reader.field("Search emoji", 40));
        find.setSingleLine(true);
        LinearLayout chips = kit.column(), page = kit.column();
        GridLayout grid = new GridLayout(kit.context);
        grid.setPadding(kit.dp(12), kit.dp(6), kit.dp(12), kit.dp(16));
        page.setPadding(0, 0, 0, kit.dp(4));
        LinearLayout.LayoutParams inset = new LinearLayout.LayoutParams(-1, -2);
        inset.setMargins(kit.dp(16), kit.dp(4), kit.dp(16), kit.dp(8));
        page.addView(find, inset);
        page.addView(chips);
        page.addView(kit.scroll(grid), new LinearLayout.LayoutParams(-1, kit.dp(280)));
        Panel sheet = reader.readerDialog().kind(Panel.Kind.SHEET).setTitle("Emoji").setView(page).create();
        Consumer<List<String>> fill = faces -> {
            grid.removeAllViews();
            int wide = kit.context.getResources().getDisplayMetrics().widthPixels - kit.dp(24);
            int columns = Math.max(5, wide / kit.dp(48));
            grid.setColumnCount(columns);
            if (faces.isEmpty()) grid.addView(kit.note("Nothing here yet."));
            for (String face : faces) {
                TextView key = kit.text(face, 25, 400, kit.p.ink);
                key.setGravity(Gravity.CENTER);
                key.setContentDescription(Character.getName(face.codePointAt(0)).toLowerCase(Locale.ROOT));
                Kit.role(key, android.widget.Button.class);
                kit.tap(key, () -> {
                    RECENT.remove(face);
                    RECENT.add(0, face);
                    if (RECENT.size() > 32) RECENT.remove(32);
                    sheet.dismiss();
                    chosen.accept(face);
                });
                grid.addView(key, Math.min(wide, kit.dp(640)) / columns, kit.dp(48));
            }
        };
        class Groups {
            void show(int at) {
                View[] all = new View[GROUPS.length];
                for (int i = 0; i < GROUPS.length; i++) {
                    int to = i;
                    all[i] = kit.chip(GROUPS[i], i == at, false, () -> show(to));
                }
                chips.removeAllViews();
                chips.addView(kit.chips(all));
                fill.accept(at == 0 ? RECENT : group(at));
            }
        }
        Groups groups = new Groups();
        groups.show(RECENT.isEmpty() ? 1 : 0);
        find.addTextChangedListener(new Drafts.Typed(words -> {
            String term = words.trim().toUpperCase(Locale.ROOT);
            if (term.isEmpty()) { groups.show(1); return; }
            List<String> found = new ArrayList<>();
            for (int i = 1; i < GROUPS.length; i++) for (String face : group(i))
                if (found.size() < 80 && Character.getName(face.codePointAt(0)).contains(term)) found.add(face);
            fill.accept(found);
        }));
        sheet.show();
    }

    private static List<String> group(int index) {
        List<String> faces = new ArrayList<>();
        android.graphics.Paint paint = new android.graphics.Paint();
        int[] runs = RUNS[index];
        for (int i = 0; i < runs.length; i += 2) for (int code = runs[i]; code <= runs[i + 1]; code++) {
            String face = new String(Character.toChars(code));
            // An older phone may not have every picture.
            if (Character.getName(code) != null && paint.hasGlyph(face)) faces.add(face);
        }
        return faces;
    }
}
