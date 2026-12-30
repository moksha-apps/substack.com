package applet;

import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import org.json.JSONObject;
import java.util.*;
import java.util.function.Consumer;

/** The Saved pages: home, lists, categories, search and the sheets that sort them. */
final class Saved {
    /** One open page. It draws itself again whenever the library changes. */
    private static final class Page {
        Panel panel;
        FrameLayout top, foot;
        FrameLayout body;
        Runnable draw;
    }

    private static final String[] ORDERS = {"Newest saved", "Oldest saved", "Newest post", "Longest read", "Author A to Z"};
    private static final String[] TYPES = {"Any type", "Posts", "Notes"};

    private final Shelf shelf;
    private final Reader reader;
    private final MainActivity app;
    private final List<Page> pages = new ArrayList<>();
    private final RecentSearches recent = new RecentSearches();
    private final List<Panel> sheets = new ArrayList<>();

    Saved(Shelf shelf) {
        this.shelf = shelf;
        reader = shelf.reader;
        app = shelf.app;
    }

    private Library book() { return shelf.book; }
    private Kit kit() { return reader.kit; }

    void close() {
        for (Page page : new ArrayList<>(pages)) page.panel.dismiss();
        for (Panel sheet : new ArrayList<>(sheets)) sheet.dismiss();
        pages.clear();
        lists.clear();
        sheets.clear();
        recent.clear();
    }

    void redraw() { for (Page page : new ArrayList<>(pages)) if (page.panel.isShowing()) page.draw.run(); }

    private Page open(String name, Consumer<Page> draw, java.util.function.Predicate<Page> back) {
        Page page = new Page();
        page.top = new FrameLayout(app);
        page.body = new FrameLayout(app);
        page.foot = new FrameLayout(app);
        page.draw = () -> draw.accept(page);
        Panel.Builder spec = reader.readerDialog().kind(Panel.Kind.PAGE).setTitle(name).header(page.top).setView(page.body).footer(page.foot)
            .setOnDismissListener(() -> pages.remove(page));
        if (back != null) spec.setBack(() -> back.test(page));
        page.panel = spec.create();
        pages.add(page);
        page.draw.run();
        page.panel.show();
        return page;
    }

    private static void fill(FrameLayout slot, View view) {
        slot.removeAllViews();
        slot.addView(view, -1, -2);
    }

    private Panel sheet(Panel.Builder spec) {
        sheets.removeIf(old -> !old.isShowing());
        Panel panel = spec.create();
        sheets.add(panel);
        panel.show();
        return panel;
    }

    private Panel.Builder sheet(String title) { return reader.readerDialog().kind(Panel.Kind.SHEET).setTitle(title); }

    private static String posts(int count) { return count == 1 ? "1 post" : String.format(Locale.getDefault(), "%,d posts", count); }

    private int inside(String tag) {
        int count = 0;
        for (Library.Item item : book().items.values()) if (tag == null || (tag.isEmpty() ? item.tags.isEmpty() : item.tags.contains(tag))) count++;
        return count;
    }

    private static String name(String tag) { return tag == null ? "All saved" : tag.isEmpty() ? "No category" : tag; }

    private View folder(String tag, int size) {
        Kit kit = kit();
        FrameLayout square = new FrameLayout(app);
        int color = Shelf.TINTS[book().colors.getOrDefault(tag, 0)];
        square.setBackground(kit.shape(color, 3));
        int ink = androidx.core.graphics.ColorUtils.calculateLuminance(color) > .3 ? 0xff2a1406 : 0xffffffff;
        square.addView(kit.glyph("folder", ink, size / 2), new FrameLayout.LayoutParams(kit.dp(size / 2), kit.dp(size / 2), Gravity.CENTER));
        square.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        square.setLayoutParams(new LinearLayout.LayoutParams(kit.dp(size), kit.dp(size)));
        return square;
    }

    // Without a proven account

    /**
     * Nobody proved whose list this is. Then a row shows only a title Substack itself gave as open to everyone, and
     * every other row looks the same. Saved text, people, notes, categories and dates wait, and so does every change.
     */
    private boolean unproven() { return !shelf.mine(); }

    /** The name a row may show now. */
    private String label(Library.Item item) {
        return !unproven() ? headline(item) : !shelf.open(item) ? "Saved post" : item.title;
    }

    // Home

    void home() {
        if (unproven()) { list(null); return; }
        open("Saved", page -> {
            Kit kit = kit();
            fill(page.top, kit.header("Saved", () -> page.panel.cancel(),
                kit.icon("search", "Search saved posts", kit.p.ink, () -> find(null)),
                kit.icon("gear", "Saved settings", kit.p.ink, this::settings)));
            LinearLayout box = kit.column();
            if (shelf.missing() != null) {
                box.addView(kit.banner("warn", shelf.missing() + " The file is as it was. Nothing here can change until you choose to keep the rest. The original is copied first.", null, null));
                LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-1, -2);
                at.setMargins(kit.dp(16), kit.dp(12), kit.dp(16), 0);
                box.addView(kit.button(Shelf.KEEP, Kit.Look.FILLED, shelf::recover), at);
            }
            if (book().items.isEmpty() && book().categories.isEmpty()) {
                box.addView(kit.empty(false, "Nothing saved yet", "Tap the bookmark on any post. Or bring over what you already keep on substack.com.",
                    kit.button("Bring them over", Kit.Look.FILLED, this::bring), kit.button("New category", Kit.Look.OUTLINED, () -> edit(null, null))));
            } else {
                LinearLayout tiles = kit.row();
                tiles.setPadding(kit.dp(16), kit.dp(16), kit.dp(16), kit.dp(4));
                tiles.addView(tile("bookmark", null), new LinearLayout.LayoutParams(0, -2, 1));
                tiles.addView(kit.gap(1), kit.dp(10), 1);
                tiles.addView(tile("inbox", ""), new LinearLayout.LayoutParams(0, -2, 1));
                box.addView(tiles);
                LinearLayout head = kit.row();
                head.setGravity(Gravity.CENTER_VERTICAL);
                head.addView(kit.eyebrow("Categories"), new LinearLayout.LayoutParams(0, -2, 1));
                if (book().categories.size() > 1) head.addView(kit.button("Reorder", null, Kit.Look.PLAIN, true, this::reorder));
                box.addView(head);
                for (String tag : book().categories) {
                    LinearLayout line = kit.line(folder(tag, 40), tag, posts(inside(tag)),
                        kit.icon("dots", "Options for " + tag, kit.p.muted, () -> category(tag)), kit.p.ink, () -> list(tag));
                    line.setPadding(kit.dp(16), kit.dp(9), kit.dp(4), kit.dp(9));
                    line.setOnLongClickListener(v -> { if (Panel.left(v)) return true; Motion.commit(v); category(tag); return true; });
                    box.addView(line);
                }
                box.addView(kit.line("plus", "New category", null, null, () -> edit(null, null)));
                box.addView(kit.eyebrow("From substack.com"));
                box.addView(kit.line("download", "Saved on Substack", "Posts and notes you saved on the site before", kit.chevron(), this::bring));
            }
            swap(page, box);
            tabs(page, true);
        }, null);
    }

    /** The reader's tabs under a list. They leave while posts are being picked. */
    private void tabs(Page page, boolean on) {
        page.foot.removeAllViews();
        boolean show = on && !unproven();
        page.foot.setBackgroundColor(show ? kit().p.card : 0);
        if (show) page.foot.addView(reader.bars.copy(), -1, -2);
    }

    /** Replaces the page's words and keeps its place. */
    private void swap(Page page, View content) {
        int at = page.body.getChildCount() > 0 && page.body.getChildAt(0) instanceof android.widget.ScrollView old ? old.getScrollY() : 0;
        android.widget.ScrollView scroll = kit().scroll(content);
        page.body.removeAllViews();
        page.body.addView(scroll, -1, -1);
        if (at > 0) scroll.post(() -> scroll.scrollTo(0, at));
    }

    private View tile(String icon, String tag) {
        Kit kit = kit();
        LinearLayout tile = kit.column();
        tile.setPadding(kit.dp(14), kit.dp(14), kit.dp(14), kit.dp(14));
        tile.setBackground(kit.outline(kit.p.card, kit.p.line, 3));
        LinearLayout above = kit.row();
        above.setGravity(Gravity.CENTER_VERTICAL);
        above.addView(kit.glyph(icon, kit.p.accent, 21), new LinearLayout.LayoutParams(kit.dp(21), kit.dp(21)));
        TextView count = kit.text(String.format(Locale.getDefault(), "%,d", inside(tag)), 24, 700, kit.p.heading);
        count.setGravity(Gravity.END);
        above.addView(count, new LinearLayout.LayoutParams(0, -2, 1));
        tile.addView(above);
        TextView name = kit.text(tag == null ? "All" : "No category", 15, 700, kit.p.ink);
        name.setPadding(0, kit.dp(8), 0, 0);
        tile.addView(name);
        Kit.role(tile, android.widget.Button.class);
        kit.tap(tile, () -> list(tag));
        return Motion.press(tile);
    }

    // Lists

    /** How one list is shown. It lives as long as its page. */
    private static final class Filter {
        String tag;
        int order, type;
        boolean notes, kept, selecting;
        /** The posts with a copy, once they were looked up. */
        Set<String> copies;
        boolean asking, askAgain, unread;
        final Set<String> picked = new LinkedHashSet<>();
    }

    private final List<Filter> lists = new ArrayList<>();

    private List<Library.Item> pick(Filter view) {
        List<Library.Item> found = new ArrayList<>();
        boolean mine = !unproven();
        for (Library.Item item : book().items.values()) {
            if (!mine) { found.add(item); continue; }
            if (view.tag != null && !(view.tag.isEmpty() ? item.tags.isEmpty() : item.tags.contains(view.tag))) continue;
            if (view.kept && (view.copies == null || !Copies.among(view.copies, item.link))) continue;
            if (view.notes && item.note.isEmpty() || view.type == 1 && note(item) || view.type == 2 && !note(item)) continue;
            found.add(item);
        }
        Comparator<Library.Item> newest = Comparator.comparingLong((Library.Item item) -> item.saved).reversed();
        found.sort(switch (mine ? view.order : 0) {
            case 1 -> newest.reversed();
            // A post that came without a date stands last.
            case 2 -> Comparator.comparingLong((Library.Item item) -> published(item)).reversed().thenComparing(newest);
            case 3 -> Comparator.comparingInt((Library.Item item) -> item.text.length()).reversed().thenComparing(newest);
            case 4 -> Comparator.comparing((Library.Item item) -> item.author.toLowerCase(Locale.ROOT)).thenComparing(newest);
            default -> newest;
        });
        return found;
    }

    private void narrow(Filter view, boolean kept) {
        view.kept = kept;
        view.copies = null;
        view.unread = false;
    }

    /** Looks up the copies away from the screen. The list keeps the last answer until the next one, and one look runs at a time. */
    private void ask(Filter view, Page page) {
        if (view.asking) { view.askAgain = true; return; }
        view.asking = true;
        view.askAgain = false;
        shelf.copies.here(names -> {
            view.asking = false;
            if (!view.kept || app.shelf != shelf || !shelf.opened() || unproven() || !page.panel.isShowing()) return;
            // Something changed while this look ran, so only the next one counts.
            if (view.askAgain) { ask(view, page); return; }
            view.copies = names;
            view.unread = names == null;
            // Drawing asks for a look, but not when it only shows the answer to one.
            view.asking = true;
            page.draw.run();
            view.asking = false;
        });
    }

    private long published(Library.Item item) { return shelf.look(item).optLong("stamp"); }

    /** Before the account is proved a search only finds public titles. A match on hidden words would tell what they say. */
    private boolean finds(Library.Item item, String words) {
        return shelf.open(item) && (item.title + "\n" + item.pub).toLowerCase(Locale.ROOT).contains(words.toLowerCase(Locale.ROOT));
    }

    private static boolean note(Library.Item item) { return item.link.contains("/note/"); }

    void list(String tag) { list(tag, null); }
    /** The posts whose copies open without a connection. */
    void kept() { list(null, null, true); }

    private void list(String asked, String choose) { list(asked, choose, false); }

    private void list(String asked, String choose, boolean kept) {
        String tag = unproven() ? null : asked;
        Filter view = new Filter();
        view.tag = tag;
        view.selecting = choose != null;
        narrow(view, kept && !unproven());
        lists.add(view);
        List<Library.Item> found = new ArrayList<>();
        Rows rows = new Rows(found, view);
        ListView list = new ListView(app);
        list.setDivider(null);
        list.setSelector(new android.graphics.drawable.ColorDrawable(0));
        list.setAdapter(rows);
        FrameLayout chips = new FrameLayout(app), blank = new FrameLayout(app), bottom = new FrameLayout(app);
        LinearLayout box = kit().column();
        box.addView(chips, -1, -2);
        box.addView(blank, -1, -2);
        box.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        box.addView(bottom, -1, -2);
        open(name(tag), page -> {
            Kit kit = kit();
            if (view.tag != null && !view.tag.isEmpty() && !book().colors.containsKey(view.tag)) { page.panel.dismiss(); return; }
            if (view.kept && !unproven()) ask(view, page);
            boolean looking = view.kept && view.copies == null && !unproven();
            found.clear();
            found.addAll(pick(view));
            view.picked.retainAll(book().items.keySet());
            if (page.body.getChildCount() == 0) page.body.addView(box, -1, -1);
            rows.redraw = page.draw;
            if (view.selecting && !unproven()) {
                String count = view.picked.isEmpty() ? "Choose posts" : view.picked.size() + " selected";
                View add = kit.icon("folder", "Add to a category", kit.p.ink, () -> { if (choose == null) choose(new LinkedHashSet<>(view.picked), false); });
                View share = kit.icon("share", "Share the links", kit.p.ink, () -> share(view.picked));
                View bin = kit.icon("trash", "Remove from saved", kit.p.red, () -> removeMany(new LinkedHashSet<>(view.picked), () -> { view.selecting = false; view.picked.clear(); }));
                for (View key : List.of(add, share, bin)) Kit.enable(key, !view.picked.isEmpty());
                LinearLayout head = choose == null ? kit.header(count, () -> page.panel.cancel(), add, share, bin) : kit.header(count, () -> page.panel.cancel());
                ((android.widget.ImageButton) head.getChildAt(0)).setImageDrawable(new Glyph("x", kit.p.ink, kit.dp(24)));
                head.getChildAt(0).setContentDescription("Stop selecting");
                fill(page.top, head);
                bottom.removeAllViews();
                if (choose != null) {
                    TextView done = kit.button(view.picked.isEmpty() ? "Add posts" : "Add " + posts(view.picked.size()), Kit.Look.FILLED, () -> {
                        if (!shelf.writable()) return;
                        for (String link : view.picked) book().items.get(link).tags.add(choose);
                        page.panel.dismiss();
                        shelf.changed();
                        shelf.tell("Added to " + choose, null, null);
                    });
                    Kit.enable(done, !view.picked.isEmpty());
                    FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(-1, -2);
                    at.setMargins(kit.dp(16), kit.dp(10), kit.dp(16), kit.dp(14));
                    bottom.addView(done, at);
                }
            } else if (unproven()) {
                fill(page.top, kit.header("Saved", () -> page.panel.cancel(), kit.icon("search", "Search saved posts", kit.p.ink, () -> find(null))));
                bottom.removeAllViews();
            } else {
                LinearLayout head = kit.header(name(view.tag), () -> page.panel.cancel(),
                    kit.icon("search", "Search in " + name(view.tag), kit.p.ink, () -> find(view.tag)),
                    kit.icon("dots", "List options", kit.p.ink, () -> options(view, page)));
                TextView title = (TextView) head.getChildAt(1);
                android.text.SpannableStringBuilder words = new android.text.SpannableStringBuilder(name(view.tag)).append("\n")
                    .append(looking || found.size() == inside(view.tag) ? posts(inside(view.tag)) : found.size() + " of " + posts(inside(view.tag)));
                int from = name(view.tag).length();
                words.setSpan(new android.text.style.RelativeSizeSpan(.74f), from, words.length(), 0);
                words.setSpan(new android.text.style.ForegroundColorSpan(kit.p.muted), from, words.length(), 0);
                words.setSpan(new android.text.style.StyleSpan(0), from, words.length(), 0);
                title.setText(words);
                fill(page.top, head);
                bottom.removeAllViews();
            }
            tabs(page, choose == null);
            boolean none = inside(view.tag) == 0;
            chips.removeAllViews();
            if (!none && choose == null && !unproven()) {
                List<View> choices = new ArrayList<>();
                TextView sort = kit.chip(ORDERS[view.order], false, true, () -> order(view, page));
                Glyph lines = new Glyph("sort", kit.p.muted, kit.dp(16));
                sort.setCompoundDrawables(lines, null, sort.getCompoundDrawables()[2], null);
                choices.add(sort);
                if (view.tag == null) choices.add(kit.chip(TYPES[view.type], view.type > 0, true, () ->
                    sheet(sheet("Show").options(TYPES, view.type, (d, i) -> { view.type = i; page.draw.run(); }))));
                choices.add(kit.chip("With notes", view.notes, false, () -> { view.notes = !view.notes; page.draw.run(); }));
                // The one that narrows the list stands where it is seen.
                choices.add(view.kept ? 1 : choices.size(), kit.chip("Kept offline", view.kept, false, () -> { narrow(view, !view.kept); page.draw.run(); }));
                chips.addView(kit.chips(choices.toArray(new View[0])));
            }
            blank.removeAllViews();
            if (none && view.tag != null && !view.tag.isEmpty()) blank.addView(kit.empty(false, "Nothing in here yet", "Choose this category when you save, or move something in.",
                book().items.isEmpty() ? null : kit.button("Choose from saved", Kit.Look.FILLED, () -> { if (shelf.writable()) list(null, view.tag); })));
            else if (none) blank.addView(kit.empty(false, view.tag == null ? "Nothing saved yet" : "Everything is sorted",
                view.tag == null ? "Tap the bookmark on any post." : "Posts you save without a category wait here."));
            else if (looking) blank.addView(view.unread ? kit.empty(false, "Kept posts can't be looked up", "Your phone didn't list the offline copies. Nothing was changed.",
                kit.button("Try again", Kit.Look.OUTLINED, () -> { narrow(view, true); page.draw.run(); })) : kit.skeleton(4, false, true));
            else if (found.isEmpty() && view.kept && !view.notes && view.type == 0) blank.addView(kit.empty(false, "No posts kept offline",
                "Open a post that is free for everyone and choose Keep offline from its menu.",
                kit.button("Show everything", Kit.Look.OUTLINED, () -> { narrow(view, false); page.draw.run(); })));
            else if (found.isEmpty()) blank.addView(kit.empty(false, "Nothing matches", "Take a filter off to see more.",
                kit.button("Show everything", Kit.Look.OUTLINED, () -> { view.type = 0; view.notes = false; narrow(view, false); page.draw.run(); })));
            else if (unproven()) blank.addView(kit.banner("info", "Only titles that are open to everyone show here. The rest, with your notes and categories, shows once Substack confirms your account.", null, null));
            else if (view.order == 2 && found.stream().anyMatch(item -> published(item) == 0))
                blank.addView(kit.banner("info", "Some posts were saved without their date. They stand last.", null, null));
            else if ("".equals(view.tag) && !view.selecting) blank.addView(kit.banner("folder", "Sort these when you have a minute.", "Select",
                () -> { view.selecting = true; page.draw.run(); }));
            rows.notifyDataSetChanged();
        }, page -> {
            if (!view.selecting || choose != null) return false;
            view.selecting = false;
            view.picked.clear();
            page.draw.run();
            return true;
        });
    }

    private void order(Filter view, Page page) {
        sheet(sheet("Sort by").options(ORDERS, view.order, (d, i) -> { view.order = i; page.draw.run(); }));
    }

    private void options(Filter view, Page page) {
        Panel.Builder menu = sheet(name(view.tag)).item("sort", "Sort", ORDERS[view.order], kit().chevron(), false, () -> order(view, page));
        if (inside(view.tag) > 0) menu.item("check", "Select", () -> { view.selecting = true; page.draw.run(); });
        if (view.tag != null && !view.tag.isEmpty()) menu.item("folder", "Category options", () -> category(view.tag));
        sheet(menu.item("upload", "Save a copy as a file", this::export).item("gear", "Saved settings", this::settings));
    }

    private final class Rows extends BaseAdapter {
        private final List<Library.Item> found;
        private final Filter view;
        Runnable redraw;

        Rows(List<Library.Item> found, Filter view) { this.found = found; this.view = view; }
        public int getCount() { return found.size(); }
        public Library.Item getItem(int index) { return found.get(index); }
        public long getItemId(int index) { return found.get(index).link.hashCode(); }
        @Override public boolean hasStableIds() { return true; }

        public View getView(int index, View old, ViewGroup parent) {
            Library.Item item = found.get(index);
            Kit kit = kit();
            LinearLayout line = kit.row();
            boolean mine = !unproven(), note = mine && note(item), selecting = mine && view.selecting, on = selecting && view.picked.contains(item.link);
            String from = mine ? item.author : shelf.open(item) ? item.pub : "";
            line.setBackground(kit.ruled(on ? kit.p.cream : 0));
            line.setPadding(kit.dp(16), kit.dp(13), kit.dp(selecting ? 16 : 4), kit.dp(13));
            if (selecting) {
                View mark = kit.mark(on, true);
                LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(kit.dp(21), kit.dp(21));
                at.setMarginEnd(kit.dp(14));
                at.topMargin = kit.dp(2);
                line.addView(mark, at);
            }
            LinearLayout words = kit.column();
            if (!from.isEmpty()) {
                LinearLayout who = kit.row();
                who.setGravity(Gravity.CENTER_VERTICAL);
                who.setPadding(0, 0, 0, kit.dp(5));
                who.addView(kit.avatar(from, 20, note));
                TextView name = Kit.clamp(kit.text(from, 13, 500, kit.p.soft), 1);
                name.setPadding(kit.dp(8), 0, 0, 0);
                who.addView(name);
                words.addView(who);
            }
            TextView title = Kit.clamp(kit.text(label(item), note ? 15 : 16, note ? 400 : 700, kit.p.heading), 3);
            title.setLineSpacing(0, 1.15f);
            words.addView(title);
            String src = "";
            if (mine) {
                JSONObject look = shelf.look(item);
                src = selecting ? "" : look.optString("src");
                TextView when = kit.note(Cards.join(view.order != 2 ? ago(item.saved) : published(item) == 0 ? "No date" : "Published " + day(published(item)), note ? "Note" : look.optString("length"), look.optBoolean("paid") ? "Paid" : ""));
                if (look.optBoolean("paid")) {
                    Glyph lock = new Glyph("lock", kit.p.muted, kit.dp(13));
                    lock.setBounds(0, 0, kit.dp(13), kit.dp(13));
                    when.setCompoundDrawablesRelative(lock, null, null, null);
                    when.setCompoundDrawablePadding(kit.dp(6));
                }
                when.setPadding(0, kit.dp(5), 0, 0);
                words.addView(when);
            }
            if (mine && !item.tags.isEmpty() && (view.tag == null || view.tag.isEmpty())) {
                TextView tags = Kit.clamp(kit.text(String.join(", ", item.tags), 13, 500, kit.p.accent), 1);
                Glyph mark = new Glyph("folder", kit.p.accent, kit.dp(14));
                mark.setBounds(0, 0, kit.dp(14), kit.dp(14));
                tags.setCompoundDrawablesRelative(mark, null, null, null);
                tags.setCompoundDrawablePadding(kit.dp(6));
                tags.setPadding(0, kit.dp(6), 0, 0);
                words.addView(tags);
            }
            if (mine && !item.note.isEmpty()) {
                TextView remark = Kit.clamp(kit.text(item.note, 14, 400, kit.p.ink), 3);
                remark.setBackground(kit.shape(on ? kit.p.paper : kit.p.cream, 3));
                remark.setPadding(kit.dp(10), kit.dp(8), kit.dp(10), kit.dp(8));
                LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-1, -2);
                at.topMargin = kit.dp(8);
                words.addView(remark, at);
            }
            line.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
            if (!src.isEmpty()) {
                View cover = reader.cards.picture(src, "", 3, kit.dp(70));
                cover.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(kit.dp(70), kit.dp(70));
                at.setMarginStart(kit.dp(12));
                line.addView(cover, at);
            }
            if (mine && !selecting) line.addView(kit.icon("dots", "Options for " + headline(item), kit.p.muted, () -> menu(item, view, redraw)), kit.dp(48), kit.dp(48));
            line.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            kit.tap(line, () -> {
                if (!view.selecting || unproven()) { visit(item, view.tag); return; }
                if (!view.picked.remove(item.link)) view.picked.add(item.link);
                redraw.run();
            });
            line.setOnLongClickListener(v -> {
                if (Panel.left(v) || view.selecting || unproven()) return false;
                Motion.commit(v);
                view.selecting = true;
                view.picked.add(item.link);
                redraw.run();
                return true;
            });
            line.setSelected(on);
            return line;
        }
    }

    private static String headline(Library.Item item) { return item.text.split("\\n", 2)[0].trim(); }

    private static String ago(long time) {
        long now = System.currentTimeMillis();
        if (android.text.format.DateUtils.isToday(time)) return "Saved today";
        return "Saved " + (now - time < 6 * 86_400_000L
            ? android.text.format.DateUtils.getRelativeTimeSpanString(time, now, android.text.format.DateUtils.DAY_IN_MILLIS).toString().toLowerCase(Locale.getDefault())
            : day(time));
    }

    private static String day(long time) { return java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(new Date(time)); }

    private void visit(Library.Item item, String from) {
        // Without an account Substack can't answer for this post, so what is on the phone opens instead.
        if (unproven()) {
            if (shelf.copies.has(item.link)) {
                Panel.closeAll();
                app.readKept(android.net.Uri.parse(item.link).getPath());
            } else copy(item, false);
            return;
        }
        app.savedVisit = new MainActivity.SavedVisit(shelf.owner, android.net.Uri.parse(item.link).getPath(), from, false);
        Panel.closeAll();
        app.link(item.link);
    }

    void reopen(String tag) {
        home();
        if (!unproven()) list(tag);
    }

    // One saved post

    private void menu(Library.Item item, Filter view, Runnable redraw) {
        Kit kit = kit();
        Panel.Builder menu = sheet("Saved post")
            .item("folder", "Change categories", null, kit.count(item.tags.size()), false, () -> choose(Set.of(item.link), false))
            .item("edit", item.note.isEmpty() ? "Add a note" : "Edit note", () -> note(item, null))
            .item("open", "Open the post", () -> visit(item, view.tag))
            .item("text", "Read the saved copy", () -> copy(item, false))
            .item("link", "Copy link", () -> { reader.menus.copy(item.link, "Link copied"); })
            .item("share", "Share", () -> reader.shareUrl(item.link))
            .item("check", "Select more", () -> {
                view.selecting = true;
                view.picked.add(item.link);
                redraw.run();
            });
        Shelf.Name now = shelf.newer(item);
        if (now != null) menu.item("refresh", "Use the title Substack shows now", now.title() + (now.pub().isEmpty() ? "" : " · " + now.pub()), null, false, () -> shelf.rename(item, now));
        if (view.tag != null && !view.tag.isEmpty()) {
            String tag = view.tag;
            menu.item("minus", "Take out of " + tag, () -> {
                if (!shelf.writable()) return;
                item.tags.remove(tag);
                shelf.changed();
                shelf.tell("Taken out of " + tag + ". Still in saved.", "Undo", () -> {
                    if (shelf.writable() && book().colors.containsKey(tag)) { item.tags.add(tag); shelf.changed(); }
                });
            });
        }
        sheet(menu.item("trash", "Remove from saved", null, null, true, () -> remove(item)));
    }

    /** The words kept with a save, for when the page itself is gone. */
    void copy(Library.Item item, boolean gone) {
        open("Saved copy", page -> {
            Kit kit = kit();
            boolean closed = unproven();
            String by = !closed ? item.author : shelf.open(item) ? item.pub : "";
            fill(page.top, kit.header("Saved copy", () -> page.panel.cancel(),
                gone || closed ? null : kit.icon("open", "Open the post", kit.p.ink, () -> visit(item, null))));
            LinearLayout box = kit.column();
            box.addView(kit.banner("info", closed ? "Its saved text shows once Substack confirms your account." : gone ? "The original is gone from substack.com. This is the text you saved." : "This is the text saved on your phone. The post on Substack may be longer or have changed.", null, null));
            TextView title = kit.text(label(item), 24, 700, kit.p.heading);
            LinearLayout words = kit.column(), head = kit.row();
            words.addView(title);
            JSONObject look = closed ? new JSONObject() : shelf.look(item);
            String about = Cards.join(by, published(item) == 0 || closed ? "" : day(published(item)), look.optString("length"));
            if (!about.isEmpty()) {
                TextView who = kit.note(about);
                who.setPadding(0, kit.dp(6), 0, 0);
                words.addView(who);
            }
            head.setPadding(kit.dp(16), kit.dp(20), kit.dp(16), kit.dp(10));
            head.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
            if (!look.optString("src").isEmpty()) {
                View cover = reader.cards.picture(look.optString("src"), "", 3, kit.dp(84));
                cover.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(kit.dp(84), kit.dp(84));
                at.setMarginStart(kit.dp(12));
                head.addView(cover, at);
            }
            box.addView(head);
            if (!closed && !item.note.isEmpty()) {
                TextView remark = kit.text(item.note, 15, 400, kit.p.ink);
                remark.setContentDescription("Your note: " + item.note);
                remark.setBackground(kit.shape(kit.p.cream, 3));
                remark.setPadding(kit.dp(12), kit.dp(10), kit.dp(12), kit.dp(10));
                LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-1, -2);
                at.setMargins(kit.dp(16), 0, kit.dp(16), kit.dp(10));
                box.addView(remark, at);
            }
            String[] rest = item.text.split("\\n", 2);
            TextView text = kit.text(rest.length > 1 && !closed ? rest[1].trim() : "", 17, 400, kit.p.ink);
            text.setLineSpacing(0, 1.4f);
            text.setTextIsSelectable(true);
            text.setPadding(kit.dp(16), kit.dp(6), kit.dp(16), kit.dp(gone ? 20 : 40));
            box.addView(text);
            if (gone && !closed) for (View choice : new View[]{kit.button("Keep the copy", Kit.Look.OUTLINED, page.panel::cancel),
                    kit.button("Remove", Kit.Look.DANGER, () -> remove(item, page.panel::cancel))}) {
                LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-1, -2);
                at.setMargins(kit.dp(16), 0, kit.dp(16), kit.dp(10));
                box.addView(choice, at);
            }
            swap(page, box);
        }, null);
    }

    private void remove(Library.Item item) { remove(item, () -> { }); }

    /** The one way to take a single post out of Saved. A note or a category is the person's own work, so that is asked first. */
    void remove(Library.Item item, Runnable first) {
        if (!shelf.writable()) return;
        int tags = item.tags.size();
        if (tags == 0 && item.note.isEmpty()) { first.run(); shelf.remove(Set.of(item.link)); return; }
        String where = tags == 0 ? "" : tags == 1 ? "in 1 category" : "in " + tags + " categories";
        String words = item.note.isEmpty() ? "It's " + where + ". It leaves " + (tags == 1 ? "it" : "all of them") + " too."
            : where.isEmpty() ? "It has a note. The note goes too." : "It's " + where + " and has a note. Both go too.";
        sheet(reader.readerDialog().setTitle("Remove from saved?").setMessage(words).danger()
            .setNegativeButton("Keep", null).setPositiveButton("Remove", (d, i) -> { first.run(); shelf.remove(Set.of(item.link)); }));
    }

    private void removeMany(Set<String> links, Runnable then) {
        if (!shelf.writable()) return;
        sheet(reader.readerDialog().setTitle("Remove " + posts(links.size()) + "?")
            .setMessage("They leave your saved list and every category. Notes go too.").danger()
            .setNegativeButton("Keep", null).setPositiveButton("Remove", (d, i) -> { then.run(); shelf.remove(links); }));
    }

    private void share(Set<String> links) {
        if (!links.isEmpty()) app.startActivity(android.content.Intent.createChooser(new android.content.Intent(android.content.Intent.ACTION_SEND)
            .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, String.join("\n", links)), null));
    }

    private void note(Library.Item item, Runnable then) {
        if (!shelf.writable()) return;
        Kit kit = kit();
        LinearLayout box = kit.column();
        box.setPadding(kit.dp(16), 0, kit.dp(16), 0);
        EditText field = kit.box(reader.field("What do you want to remember?", 1000));
        field.setText(item.note);
        field.setSelection(field.length());
        field.setMinLines(4);
        field.setMaxLines(9);
        field.setGravity(Gravity.TOP);
        LinearLayout below = kit.row();
        below.setPadding(0, 0, 0, kit.dp(6));
        below.addView(kit.note("Only you can see this"), new LinearLayout.LayoutParams(0, -2, 1));
        TextView count = kit.mono(field.length() + "/1,000", kit.p.muted);
        below.addView(count);
        box.addView(below);
        box.addView(field);
        Runnable save = () -> {
            if (!shelf.writable() || !shelf.has(item.link)) return;
            item.note = field.getText().toString().trim();
            shelf.changed();
            if (then != null) then.run();
        };
        Panel.Builder spec = sheet("Note").setView(box).setPositiveButton(item.note.isEmpty() ? "Save note" : "Save", (d, i) -> save.run());
        if (!item.note.isEmpty()) spec.setNeutralButton("Delete note", (d, i) -> {
            if (!shelf.writable()) return;
            String old = item.note;
            item.note = "";
            shelf.changed();
            shelf.tell("Note deleted", "Undo", () -> { if (shelf.writable() && shelf.has(item.link)) { item.note = old; shelf.changed(); } });
            if (then != null) then.run();
        });
        sheet(spec);
        changed(field, words -> count.setText(words.length() + "/1,000"));
        focus(field);
    }

    private void focus(EditText field) {
        Keys.open(field, Motion.SHEET);
    }

    static void changed(EditText field, Consumer<String> action) {
        field.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(Editable s) { action.accept(s.toString()); }
        });
    }

    // Choosing categories

    /** Categories, the ones used last first. */
    private List<String> latest() {
        Map<String, Long> used = new HashMap<>();
        for (Library.Item item : book().items.values()) for (String tag : item.tags) used.merge(tag, item.saved, Math::max);
        List<String> tags = new ArrayList<>(book().categories);
        tags.sort(Comparator.comparingLong((String tag) -> used.getOrDefault(tag, 0L)).reversed());
        return tags;
    }

    /** Ticks for one post or many. A dash marks a category that only some of them are in. */
    void choose(Set<String> links, boolean fresh) {
        if (unproven()) { reader.notice("Sign in or reconnect first. What is saved here can't be changed yet."); return; }
        if (links.isEmpty() || !shelf.writable()) return;
        Kit kit = kit();
        boolean one = links.size() == 1;
        Set<String> on = new LinkedHashSet<>(), before = new HashSet<>(), some = new HashSet<>();
        for (String tag : book().categories) {
            int count = 0;
            for (String link : links) if (book().items.get(link).tags.contains(tag)) count++;
            if (count == links.size()) { on.add(tag); before.add(tag); }
            else if (count > 0) some.add(tag);
        }
        Set<String> partly = new HashSet<>(some);
        LinearLayout box = kit.column();
        EditText find = kit.box(reader.field("Find or make a category", 40));
        find.setSingleLine();
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-1, -2);
        at.setMargins(kit.dp(16), 0, kit.dp(16), kit.dp(8));
        box.addView(find, at);
        LinearLayout list = kit.column();
        box.addView(kit.scroll(list), new LinearLayout.LayoutParams(-1, -2, 1));
        List<String> order = latest();
        Panel[] panel = new Panel[1];
        Runnable[] draw = new Runnable[1];
        draw[0] = () -> {
            list.removeAllViews();
            for (String tag : book().categories) if (!order.contains(tag)) order.add(0, tag);
            String words = find.getText().toString().trim();
            boolean exact = false;
            for (String tag : order) {
                if (tag.equalsIgnoreCase(words)) exact = true;
                if (!tag.toLowerCase(Locale.ROOT).contains(words.toLowerCase(Locale.ROOT))) continue;
                View end = kit.mark(on.contains(tag), true);
                if (some.contains(tag)) {
                    FrameLayout part = new FrameLayout(app);
                    part.addView(end, new FrameLayout.LayoutParams(kit.dp(21), kit.dp(21)));
                    part.addView(kit.glyph("minus", kit.p.accent, 13), new FrameLayout.LayoutParams(kit.dp(13), kit.dp(13), Gravity.CENTER));
                    end = part;
                }
                int here = 0;
                for (String link : links) if (book().items.get(link).tags.contains(tag)) here++;
                LinearLayout line = kit.line(folder(tag, 36), tag, some.contains(tag) ? here + " of " + links.size() + " already here" : inside(tag) + " saved", end, kit.p.ink, () -> {
                    some.remove(tag);
                    if (!on.remove(tag)) on.add(tag);
                    draw[0].run();
                });
                line.setPadding(kit.dp(16), kit.dp(8), kit.dp(16), kit.dp(8));
                line.setSelected(on.contains(tag));
                list.addView(line);
            }
            if (!words.isEmpty() && !exact) list.addView(kit.line("plus", "Make “" + words + "”", null, null, () -> {
                if (!book().category(null, words, book().categories.size() % Shelf.TINTS.length)) { reader.notice("There is room for " + Library.CATEGORIES + " categories."); return; }
                on.add(words);
                find.setText("");
                shelf.changed();
                draw[0].run();
            }));
            else if (words.isEmpty()) {
                list.addView(kit.line("plus", "New category", null, null, () -> edit(null, name -> { on.add(name); draw[0].run(); })));
                if (one) {
                    Library.Item item = book().items.get(links.iterator().next());
                    list.addView(kit.line("edit", item.note.isEmpty() ? "Add a note" : "Edit note", item.note.isEmpty() ? null : item.note, item.note.isEmpty() ? kit.note("Optional") : kit.chevron(), () -> note(item, draw[0])));
                    if (!fresh) list.addView(kit.line(kit.glyph("trash", kit.p.red, 21), "Remove from saved", null, null, kit.p.red, () -> { panel[0].dismiss(); remove(item); }));
                }
            }
            if (panel[0] != null) panel[0].getButton(Panel.POSITIVE).setText(!fresh ? "Done" : on.isEmpty() ? "Save without a category"
                : "Save to " + (on.size() == 1 ? on.iterator().next() : on.size() + " categories"));
        };
        draw[0].run();
        TextView foot = kit.note("Saved on this phone, in the Substack applet's own library.");
        foot.setPadding(kit.dp(16), kit.dp(10), kit.dp(16), 0);
        if (fresh) box.addView(foot);
        panel[0] = sheet(sheet(fresh ? "Save to categories" : one ? "Categories" : "Add " + links.size() + " to").setView(box).setPositiveButton("Done", (d, i) -> {
            if (!shelf.writable()) return;
            for (String link : links) {
                Library.Item item = book().items.get(link);
                if (item == null) continue;
                for (String tag : book().categories) {
                    if (some.contains(tag)) continue;
                    if (on.contains(tag)) item.tags.add(tag);
                    else if (before.contains(tag) || partly.contains(tag)) item.tags.remove(tag);
                }
            }
            shelf.changed();
            if (fresh) shelf.tell(on.isEmpty() ? "Saved" : "Saved to " + String.join(" and ", on), "Change", () -> { if (shelf.writable() && links.stream().allMatch(shelf::has)) choose(links, true); });
            else if (!one) shelf.tell(on.isEmpty() ? "Categories changed" : "Added to " + String.join(" and ", on), null, null);
        }));
        draw[0].run();
        changed(find, words -> draw[0].run());
    }

    /** Makes or changes a category. */
    private void edit(String old, Consumer<String> then) {
        if (!shelf.writable()) return;
        Kit kit = kit();
        LinearLayout box = kit.column();
        box.setPadding(kit.dp(16), 0, kit.dp(16), 0);
        box.addView(label("Name"));
        EditText name = kit.box(reader.field("For example, Weekend reading", 40));
        name.setSingleLine();
        if (old != null) { name.setText(old); name.setSelection(name.length()); }
        box.addView(name);
        TextView wrong = kit.text("", 13, 500, kit.p.red);
        wrong.setPadding(0, kit.dp(6), 0, 0);
        wrong.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        wrong.setVisibility(View.GONE);
        box.addView(wrong);
        box.addView(label("Colour"));
        LinearLayout colors = kit.column();
        int across = Shelf.TINTS.length;
        int[] color = {old == null ? book().categories.size() % Shelf.TINTS.length : book().colors.get(old)};
        Runnable[] paint = new Runnable[1];
        paint[0] = () -> {
            colors.removeAllViews();
            LinearLayout line = null;
            for (int i = 0; i < Shelf.TINTS.length; i++) {
                int index = i;
                boolean on = color[0] == i;
                if (i % across == 0) {
                    line = kit.row();
                    if (i > 0) line.setPadding(0, kit.dp(8), 0, 0);
                    colors.addView(line, -1, -2);
                }
                FrameLayout square = new FrameLayout(app);
                android.graphics.drawable.GradientDrawable frame = kit.outline(kit.p.paper, kit.p.edge, 3);
                if (on) frame.setStroke(kit.dp(2), kit.p.ink);
                android.graphics.drawable.LayerDrawable fill = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{frame, kit.shape(Shelf.TINTS[i], 2)});
                int inset = kit.dp(6);
                fill.setLayerInset(1, inset, inset, inset, inset);
                square.setBackground(fill);
                if (on) square.addView(kit.glyph("check", i == 2 || i == 5 ? 0xff2a1406 : 0xffffffff, 20), new FrameLayout.LayoutParams(kit.dp(20), kit.dp(20), Gravity.CENTER));
                square.setContentDescription(Library.COLORS[i]);
                square.setSelected(on);
                Kit.role(square, android.widget.RadioButton.class);
                kit.tap(square, () -> { color[0] = index; paint[0].run(); });
                LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(0, kit.dp(48), 1);
                at.setMarginEnd((i + 1) % across == 0 ? 0 : kit.dp(8));
                line.addView(square, at);
            }
        };
        paint[0].run();
        box.addView(colors);
        Panel panel = sheet(sheet(old == null ? "New category" : "Edit category").setView(kit.scroll(box)).setPositiveButton(old == null ? "Make category" : "Save", null));
        TextView save = panel.getButton(Panel.POSITIVE);
        Consumer<String> check = words -> {
            String taken = null;
            for (String tag : book().categories) if (!tag.equals(old) && tag.equalsIgnoreCase(words.trim())) taken = tag;
            wrong.setText(taken == null ? "" : "You already have “" + taken + "”. Pick another name.");
            wrong.setVisibility(taken == null ? View.GONE : View.VISIBLE);
            Kit.enable(save, taken == null && !words.isBlank());
        };
        check.accept(name.getText().toString());
        changed(name, check);
        save.setOnClickListener(v -> {
            if (Panel.left(v)) return;
            String value = name.getText().toString().trim();
            if (!shelf.writable()) return;
            if (!book().category(old, value, color[0])) { reader.notice("There is room for " + Library.CATEGORIES + " categories."); return; }
            panel.dismiss();
            for (Filter list : lists) if (old != null && old.equals(list.tag)) list.tag = value;
            shelf.changed();
            if (then != null) then.accept(value);
        });
        if (old == null) focus(name);
    }

    private TextView label(String words) {
        TextView label = kit().text(words, 13, 700, kit().p.soft);
        label.setPadding(0, kit().dp(12), 0, kit().dp(8));
        return label;
    }

    private void category(String tag) {
        Panel.Builder menu = sheet(tag).item("edit", "Rename", () -> edit(tag, null)).item("smile", "Change colour", () -> edit(tag, null));
        if (book().categories.size() > 1) menu.item("sort", "Reorder categories", this::reorder);
        if (inside(tag) > 0 && book().categories.size() > 1) menu.item("folder", "Move everything to another category", () -> move(tag));
        sheet(menu.item("upload", "Save a copy as a file", this::export)
            .item("trash", "Delete category", null, null, true, () -> delete(tag)));
    }

    private void delete(String tag) {
        if (!shelf.writable()) return;
        int count = inside(tag);
        sheet(reader.readerDialog().setTitle("Delete “" + tag + "”?").setMessage(count == 0 ? "Nothing is in it."
            : count == 1 ? "The post stays in your saved list." : "The " + posts(count) + " stay in your saved list.").danger()
            .setNegativeButton("Cancel", null).setPositiveButton("Delete", (d, i) -> { if (shelf.writable()) shelf.deleteCategory(tag); }));
    }

    private void move(String from) {
        if (!shelf.writable()) return;
        List<String> others = new ArrayList<>(book().categories);
        others.remove(from);
        String[] to = {others.get(0)};
        LinearLayout box = kit().column();
        Panel[] panel = new Panel[1];
        Runnable[] draw = new Runnable[1];
        draw[0] = () -> {
            box.removeAllViews();
            for (String tag : others) {
                View line = kit().line(folder(tag, 36), tag, inside(tag) + " saved", kit().mark(tag.equals(to[0]), false), kit().p.ink, () -> { to[0] = tag; draw[0].run(); });
                Kit.role(line, android.widget.RadioButton.class);
                line.setSelected(tag.equals(to[0]));
                box.addView(line);
            }
            if (panel[0] != null) panel[0].getButton(Panel.POSITIVE).setText("Move " + posts(inside(from)) + " to " + to[0]);
        };
        draw[0].run();
        panel[0] = sheet(sheet("Move all to").setView(kit().scroll(box)).setPositiveButton("Move " + posts(inside(from)) + " to " + to[0], (d, i) -> moveAll(from, to[0])));
    }

    private void moveAll(String from, String to) {
        if (!shelf.writable() || !book().colors.containsKey(from) || !book().colors.containsKey(to)) return;
        Set<Library.Item> moved = new LinkedHashSet<>(), added = new HashSet<>();
        for (Library.Item item : book().items.values()) if (item.tags.remove(from)) { moved.add(item); if (item.tags.add(to)) added.add(item); }
        shelf.changed();
        shelf.tell("Moved " + posts(moved.size()) + " to " + to, "Undo", () -> {
            if (!shelf.writable() || !book().colors.containsKey(from)) return;
            for (Library.Item item : moved) if (shelf.has(item.link)) { item.tags.add(from); if (added.contains(item)) item.tags.remove(to); }
            shelf.changed();
        });
    }

    private void reorder() {
        if (!shelf.writable()) return;
        open("Reorder categories", page -> {
            Kit kit = kit();
            fill(page.top, kit.header("Reorder categories", () -> page.panel.cancel(), kit.button("Done", null, Kit.Look.FILLED, true, () -> page.panel.dismiss())));
            List<View> lines = new ArrayList<>();
            for (String tag : book().categories) lines.add(kit.line(folder(tag, 36), tag, posts(inside(tag)),
                kit.icon("trash", "Delete " + tag, kit.p.red, () -> delete(tag)), kit.p.ink, null));
            Order order = new Order(kit, lines, new ArrayList<>(book().categories), (from, to) -> {
                if (!shelf.writable()) return;
                book().categories.add(to, book().categories.remove(from));
                shelf.changed();
            });
            page.body.removeAllViews();
            page.body.addView(order, -1, -1);
        }, null);
    }

    // Search

    private void find(String where) { find(where, ""); }

    void find(String where, String start) {
        Kit kit = kit();
        String[] in = {where};
        EditText field = reader.field(unproven() ? "Search public titles" : "Search text, people and notes", 160);
        field.setSingleLine();
        field.setText(start);
        field.setSelection(field.length());
        field.setPadding(0, kit.dp(10), 0, kit.dp(10));
        LinearLayout bar = kit.row();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(kit.dp(5), kit.dp(6), kit.dp(16), kit.dp(6));
        Page[] me = new Page[1];
        bar.addView(kit.icon("left", "Back", kit.p.ink, () -> me[0].panel.cancel()));
        LinearLayout frame = kit.row();
        frame.setGravity(Gravity.CENTER_VERTICAL);
        frame.setPadding(kit.dp(12), 0, kit.dp(12), 0);
        frame.setBackground(kit.outline(kit.p.card, kit.p.accent, 3));
        frame.addView(kit.glyph("search", kit.p.muted, 18));
        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(0, -2, 1);
        wide.setMarginStart(kit.dp(10));
        frame.addView(field, wide);
        bar.addView(frame, new LinearLayout.LayoutParams(0, -2, 1));
        Filter view = new Filter();
        List<Library.Item> found = new ArrayList<>();
        Rows rows = new Rows(found, view);
        me[0] = open("Search saved posts", page -> {
            if (page.top.getChildCount() == 0) fill(page.top, bar);
            String words = field.getText().toString().trim();
            LinearLayout box = kit.column();
            page.body.removeAllViews();
            List<View> chips = new ArrayList<>();
            boolean mine = !unproven();
            if (!mine) in[0] = null;
            if (mine) chips.add(kit.chip("Everywhere", in[0] == null, false, () -> { in[0] = null; page.draw.run(); }));
            if (mine) for (String tag : book().categories) chips.add(kit.chip(tag, tag.equals(in[0]), false, () -> { in[0] = tag; page.draw.run(); }));
            if (words.isEmpty()) {
                if (mine && recent.hasTerms()) {
                    LinearLayout head = kit.row();
                    head.setGravity(Gravity.CENTER_VERTICAL);
                    head.addView(kit.eyebrow("Recent"), new LinearLayout.LayoutParams(0, -2, 1));
                    head.addView(kit.button("Clear", null, Kit.Look.PLAIN, true, () -> { recent.clear(); page.draw.run(); }));
                    box.addView(head);
                    for (String term : recent.terms()) box.addView(kit.line("clock", term, null, null, () -> { field.setText(term); field.setSelection(term.length()); }));
                }
                if (mine) box.addView(kit.eyebrow("Look in"));
                if (mine) box.addView(kit.chips(chips.toArray(new View[0])));
                page.body.addView(kit.scroll(box), -1, -1);
                return;
            }
            if (mine) box.addView(kit.chips(chips.toArray(new View[0])));
            found.clear();
            for (Library.Item item : book().items.values()) if ((in[0] == null || item.tags.contains(in[0])) && (mine ? item.matches(words) : finds(item, words))) found.add(item);
            found.sort(Comparator.comparingLong((Library.Item item) -> item.saved).reversed());
            rows.redraw = page.draw;
            if (found.isEmpty()) {
                box.addView(kit.empty(false, "Nothing found", "Nothing in " + (in[0] == null ? "saved" : in[0]) + " mentions “" + words + "”.",
                    in[0] == null ? null : kit.button("Search everywhere", Kit.Look.FILLED, () -> { in[0] = null; page.draw.run(); }),
                    kit.button("Search substack.com", Kit.Look.OUTLINED, () -> { Panel.closeAll(); app.navigate("/search/" + android.net.Uri.encode(words)); })));
                page.body.addView(kit.scroll(box), -1, -1);
                return;
            }
            TextView count = kit.eyebrow(found.size() + " found");
            count.setPadding(kit.dp(16), kit.dp(8), kit.dp(16), kit.dp(4));
            box.addView(count);
            ListView list = new ListView(app);
            list.setDivider(null);
            list.setAdapter(rows);
            list.setOnTouchListener((v, event) -> { if (event.getActionMasked() == android.view.MotionEvent.ACTION_DOWN && !unproven()) recent.record(words); return false; });
            box.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
            page.body.addView(box, -1, -1);
        }, page -> {
            if (!view.selecting) return false;
            view.selecting = false;
            view.picked.clear();
            page.draw.run();
            return true;
        });
        changed(field, words -> me[0].draw.run());
        field.setImeOptions(field.getImeOptions() | android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        field.setOnEditorActionListener((v, id, event) -> {
            if (Panel.left(field)) return true;
            if (!unproven() && !field.getText().toString().isBlank()) recent.record(field.getText().toString().trim());
            Keys.close(field);
            return true;
        });
        focus(field);
    }

    // Settings, files and Substack's own list

    void settings() {
        if (unproven()) return;
        open("Saved settings", page -> {
            Kit kit = kit();
            fill(page.top, kit.header("Saved settings", () -> page.panel.cancel()));
            LinearLayout box = kit.column();
            box.addView(kit.eyebrow("When you save"));
            box.addView(kit.toggle(null, "Ask for a category every time", "Otherwise Save is one tap", shelf.asks(), shelf::writable, shelf::asks));
            box.addView(kit.line((String) null, "Usual category", null, kit.count(name(book().defaultTag)), () -> {
                if (!shelf.writable()) return;
                List<String> tags = new ArrayList<>(List.of("No category"));
                tags.addAll(book().categories);
                sheet(sheet("Usual category").options(tags.toArray(new String[0]), Math.max(0, tags.indexOf(book().defaultTag)), (d, i) -> {
                    book().defaultTag = i == 0 ? "" : tags.get(i);
                    shelf.changed();
                }));
            }));
            box.addView(kit.eyebrow("Your library"));
            box.addView(kit.line("download", "Saved on Substack", "Bring over what you saved on the site", kit.chevron(), this::bring));
            box.addView(kit.line("upload", "Save a copy as a file", null, kit.chevron(), this::export));
            box.addView(kit.line("open", "Bring in a file", "A full backup made by this applet", kit.chevron(), () -> { if (shelf.writable()) app.pickLibrary(shelf.owner, "restore", false); }));
            TextView used = kit.mono("", kit.p.muted);
            app.space(space -> used.setText(space == null ? "" : android.text.format.Formatter.formatShortFileSize(app, space.saved())));
            box.addView(kit.line("data", "Space used", posts(book().items.size()) + " of " + Library.LIMIT, used, () -> reader.you.storage()));
            box.addView(kit.eyebrow("Delete"));
            LinearLayout wipe = kit.line(kit.glyph("trash", kit.p.red, 21), "Delete everything saved", null, null, kit.p.red, this::wipe);
            Kit.enable(wipe, !book().items.isEmpty() || !book().categories.isEmpty());
            box.addView(wipe);
            LinearLayout leftovers = kit.column();
            box.addView(leftovers);
            // A post that couldn't be read may own some of these files.
            if (shelf.missing() == null) shelf.unlisted((copies, recordings) -> {
                if (!page.panel.isShowing()) return;
                if (copies == null || recordings == null) {
                    leftovers.addView(kit.banner("warn", "This phone couldn't list the offline files, so leftover ones can't be shown.", null, null));
                    return;
                }
                int posts = copies.posts(), sounds = recordings.size();
                if (posts + sounds == 0) return;
                List<String> what = new ArrayList<>();
                if (posts > 0) what.add(posts == 1 ? "1 offline copy" : posts + " offline copies");
                if (sounds > 0) what.add(sounds == 1 ? "1 recording" : sounds + " recordings");
                leftovers.addView(kit.line(kit.glyph("trash", kit.p.red, 21), "Delete leftover files", String.join(" and ", what) + " that none of your lists hold", null, kit.p.red,
                    () -> sheet(reader.readerDialog().setTitle("Delete leftover files?").setMessage(String.join(" and ", what)
                        + " on this phone are left over from posts and downloads that are gone or never finished. Saving a post again brings its copy back. Deleting can't be undone.").danger()
                        .setNegativeButton("Keep them", null).setPositiveButton("Delete", (d, i) -> shelf.dropUnlisted(copies, recordings)))));
            });
            TextView foot = kit.note("Saved on this phone, in the Substack applet's own library. Uninstalling the applet deletes it, so save a copy first.");
            foot.setPadding(kit.dp(16), kit.dp(16), kit.dp(16), kit.dp(40));
            box.addView(foot);
            swap(page, box);
        }, null);
    }

    private void wipe() {
        if (!shelf.writable()) return;
        int tags = book().categories.size();
        sheet(reader.readerDialog().setTitle("Delete everything saved?").setMessage(posts(book().items.size()) + ", " + (tags == 1 ? "1 category" : tags + " categories")
            + " and all notes go from this phone. This can't be undone.").danger()
            .setNegativeButton("Cancel", null).setPositiveButton("Delete all", (d, i) -> { if (shelf.writable()) shelf.clear(); }));
    }

    private void export() {
        if (unproven()) return;
        Kit kit = kit();
        String[][] kinds = {{"html", "Web page", "Readable in any browser"}, {"csv", "Spreadsheet (CSV)", "One row for each post"}, {"backup", "Full backup", "Can be brought back into this applet"}};
        int[] kind = {0};
        boolean[] notes = {true};
        LinearLayout box = kit.column();
        Runnable[] draw = new Runnable[1];
        draw[0] = () -> {
            box.removeAllViews();
            for (int i = 0; i < kinds.length; i++) {
                int index = i;
                box.addView(kit.choice(kinds[i][1], kinds[i][2], kind[0] == i, false, () -> { kind[0] = index; draw[0].run(); }));
            }
            box.addView(kit.choice("Include notes", "Anyone with the file can read them", notes[0], true, () -> { notes[0] = !notes[0]; draw[0].run(); }));
        };
        draw[0].run();
        sheet(sheet("Save a copy as a file").setView(kit.scroll(box)).setPositiveButton("Choose where to save", (d, i) -> app.pickLibrary(shelf.owner, kinds[kind[0]][0], notes[0])));
    }

    void restore(Library backup) {
        restore(backup, book().fit(backup));
    }

    private void restore(Library backup, Library.Fit fit) {
        StringBuilder words = new StringBuilder(fit.whole() ? "They join what is already here. Posts you have keep their categories and notes."
            : "Not all of this backup fits.");
        if (fit.known() > 0) words.append("\n\n").append(posts(fit.known())).append(fit.known() == 1 ? " is" : " are").append(" already here.");
        if (fit.posts() > 0) words.append("\n\n").append(posts(fit.posts())).append(" won't fit. Saved holds ").append(Library.LIMIT).append('.');
        if (fit.categories() > 0) words.append("\n\n").append(fit.categories() == 1 ? "1 category" : fit.categories() + " categories")
            .append(" won't fit. This phone holds ").append(Library.CATEGORIES).append(". ")
            .append(fit.unfiled() == 0 ? "No new post is in " + (fit.categories() == 1 ? "it." : "them.")
                : posts(fit.unfiled()) + (fit.unfiled() == 1 ? " comes" : " come") + " in without a category that is in the backup.");
        boolean nothing = fit.added() == 0 && fit.posts() > 0;
        sheet(reader.readerDialog().setTitle(nothing ? "Saved is full" : "Bring in " + posts(fit.whole() ? backup.items.size() : fit.added()) + "?")
            .setMessage(words.toString())
            .setNegativeButton(nothing ? "Close" : "Cancel", null).setPositiveButton(nothing ? null : fit.whole() ? "Bring in" : "Bring in what fits", (d, i) -> {
                if (!shelf.writable()) return;
                // The list may have changed while the question was open. A different answer is asked again.
                Library.Fit now = book().fit(backup);
                if (!now.equals(fit)) { restore(backup, now); return; }
                int count = book().merge(backup);
                shelf.changed();
                shelf.tell("Added " + count + "." + (fit.known() == 0 ? "" : " " + fit.known() + (fit.known() == 1 ? " was" : " were") + " already here.")
                    + (fit.posts() == 0 ? "" : " " + fit.posts() + " didn't fit."), null, null);
            }));
    }

    private Page copying;

    /** Where posts saved on the site go, and how the copy is getting on. */
    private void bring() {
        if (shelf.copying) { copying(); return; }
        if (!shelf.writable()) return;
        String[] name = {"From substack.com"};
        boolean[] fresh = {false};
        copying = open("Saved on Substack", page -> {
            Kit kit = kit();
            fill(page.top, kit.header("Saved on Substack", () -> page.panel.cancel()));
            LinearLayout box = kit.column();
            ending(page);
            if (shelf.copying) { box.addView(progress(kit)); swap(page, box); return; }
            TextView words = kit.body("Copies the text of posts and notes you saved on substack.com to this phone. The list on the site stays as it is.");
            words.setPadding(kit.dp(16), kit.dp(16), kit.dp(16), 0);
            box.addView(words);
            box.addView(kit.eyebrow("Put them in"));
            box.addView(kit.choice("No category", null, !fresh[0] && book().importTag.isEmpty(), false, () -> { fresh[0] = false; book().importTag = ""; page.draw.run(); }));
            for (String tag : book().categories) box.addView(kit.choice(tag, null, !fresh[0] && tag.equals(book().importTag), false, () -> { fresh[0] = false; book().importTag = tag; page.draw.run(); }));
            if (!book().categories.contains(name[0])) box.addView(kit.choice("A new category", "Named “" + name[0] + "”", fresh[0], false, () -> { fresh[0] = true; page.draw.run(); }));
            box.addView(kit.eyebrow("And after that"));
            box.addView(kit.toggle(null, "Check for new ones when the applet opens", "Asks before it adds anything", book().checkAtLaunch, on -> { book().checkAtLaunch = on; shelf.changed(); }));
            TextView start = kit.button("Start", Kit.Look.FILLED, () -> {
                if (!shelf.writable()) return;
                if (fresh[0] && book().category(null, name[0], 5)) book().importTag = name[0];
                shelf.changed();
                app.requestSaves(shelf.owner);
                reader.notice("Reading your saved list on Substack");
            });
            LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-1, -2);
            at.setMargins(kit.dp(16), kit.dp(20), kit.dp(16), kit.dp(12));
            box.addView(start, at);
            TextView foot = kit.note("This reads the part of the list Substack has loaded. Open more of it and start again to add the rest. Posts you already have are skipped.");
            foot.setPadding(kit.dp(16), 0, kit.dp(16), kit.dp(40));
            box.addView(foot);
            swap(page, box);
        }, null);
    }

    void copying() {
        if (copying != null && copying.panel.isShowing()) { copying.draw.run(); return; }
        bringRunning();
    }

    private void bringRunning() {
        copying = open("Saved on Substack", page -> {
            Kit kit = kit();
            fill(page.top, kit.header("Saved on Substack", () -> page.panel.cancel()));
            if (!shelf.copying) { page.panel.dismiss(); return; }
            LinearLayout box = kit.column();
            ending(page);
            box.addView(progress(kit));
            swap(page, box);
        }, null);
    }

    private View progress(Kit kit) {
        LinearLayout box = kit.column();
        box.setPadding(kit.dp(16), kit.dp(28), kit.dp(16), kit.dp(28));
        box.addView(kit.text(shelf.batch.processed + " so far", 22, 700, kit.p.heading));
        android.widget.ProgressBar line = new android.widget.ProgressBar(app, null, android.R.attr.progressBarStyleHorizontal);
        line.setIndeterminate(true);
        line.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(kit.p.accent));
        box.addView(line, -1, kit.dp(24));
        TextView words = kit.note("You can leave this screen. It carries on while the applet is open and skips what you already have.");
        words.setPadding(0, kit.dp(8), 0, 0);
        box.addView(words);
        return box;
    }

    /** Stop stays at the bottom for as long as the copying goes on, and keeps its place while the count is drawn again. */
    private void ending(Page page) {
        if (shelf.copying == page.foot.getChildCount() > 0) return;
        page.foot.removeAllViews();
        page.foot.setBackgroundColor(shelf.copying ? kit().p.card : 0);
        if (!shelf.copying) return;
        FrameLayout.LayoutParams at = new FrameLayout.LayoutParams(-1, -2);
        at.setMargins(kit().dp(16), kit().dp(8), kit().dp(16), kit().dp(8));
        page.foot.addView(kit().button("Stop", Kit.Look.OUTLINED, shelf::stopCopy), at);
    }

    // Up next

    /** What is playing now, with its own pause button and menu. It follows the player for as long as it is on screen. */
    private final class Now extends LinearLayout {
        private final Page page;
        private final Player player = app.playback.player;
        /** The episode this was drawn for. The same player can go on to the next one at any moment. */
        private final String episode = Shelf.link(player.story());
        private final String name = player.headline(), from = player.about().optString("pub");
        private final TextView detail = kit().note("");
        private final android.widget.ProgressBar line = new android.widget.ProgressBar(app, null, android.R.attr.progressBarStyleHorizontal);
        private final android.widget.ImageButton toggle = app.playback.toggles(kit().icon("pause", "Pause", kit().p.accent, () -> { }), () -> !paused(), () -> { });
        private final View dots;
        private final Runnable follow = this::draw;

        Now(Page page) {
            super(app);
            this.page = page;
            setOrientation(VERTICAL);
            Kit kit = kit();
            JSONObject row = player.about();
            String cover = row.optString("cover", row.optString("src"));
            View art = cover.isEmpty() ? null : reader.cards.picture(cover, "", 3, kit.dp(56));
            if (art != null) art.setLayoutParams(new LayoutParams(kit.dp(56), kit.dp(56)));
            LinearLayout keys = kit.row();
            keys.addView(toggle);
            keys.addView(dots = kit.icon("dots", "Options for " + name, kit.p.muted, () -> { if (current()) player.options(); }));
            LinearLayout whole = kit.offer(art, name, null, keys, () -> { Panel.closeAll(); if (app.playback.player != null && app.playback.player.compact) app.playback.player.expand(); });
            whole.setPadding(kit.dp(16), kit.dp(12), kit.dp(4), kit.dp(12));
            LinearLayout words = (LinearLayout) whole.getChildAt(art == null ? 0 : 1);
            detail.setPadding(0, kit.dp(3), 0, 0);
            words.addView(detail, 1);
            line.setProgressTintList(android.content.res.ColorStateList.valueOf(kit.p.accent));
            line.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(kit.p.edge));
            line.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LayoutParams at = new LayoutParams(-1, kit.dp(3));
            at.topMargin = kit.dp(8);
            if (kit.large()) at.setMarginEnd(kit.dp(12));
            words.addView(line, 2, at);
            addView(kit.eyebrow("Now playing"));
            addView(whole);
            draw();
        }

        private boolean paused() { return player.state().optBoolean("paused", true); }
        private boolean current() { return app.playback.player == player && episode.equals(Shelf.link(player.story())); }
        private boolean over() { return !current() || !name.equals(player.headline()); }

        @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); app.playback.watch(follow, true); draw(); }
        @Override protected void onDetachedFromWindow() { app.playback.watch(follow, false); super.onDetachedFromWindow(); }

        private void draw() {
            // Another episode, or none, changes the whole page. A press that is still going on ends first.
            if (over()) {
                Kit.enable(toggle, false);
                Kit.enable(dots, false);
                postDelayed(() -> { if (isAttachedToWindow() && over() && page.panel.isShowing()) page.draw.run(); }, 250);
                return;
            }
            Kit.enable(dots, true);
            JSONObject state = player.state();
            int whole = state.optInt("duration"), left = whole - state.optInt("elapsed");
            String words = Cards.join(from, left > 0 ? Cards.minutes((left + 59) / 60) + " left" : "");
            if (!words.contentEquals(detail.getText())) detail.setText(words);
            detail.setVisibility(words.isEmpty() ? GONE : VISIBLE);
            player.face(toggle, paused(), kit().p.accent, 24);
            Kit.enable(toggle, !state.optString("key").isEmpty());
            line.setVisibility(whole > 0 ? VISIBLE : GONE);
            line.setMax(whole);
            line.setProgress(state.optInt("elapsed"));
        }
    }

    void queue() {
        open("Up next", page -> {
            Kit kit = kit();
            boolean closed = unproven();
            View clear = closed || book().queue.isEmpty() ? null : kit.button("Clear", null, Kit.Look.PLAIN, true, () -> {
                if (!shelf.writable()) return;
                List<String> old = new ArrayList<>(book().queue);
                book().queue.clear();
                shelf.changed();
                shelf.tell("Up next is empty", "Undo", () -> { if (shelf.writable()) { book().queue.addAll(0, old); shelf.changed(); } });
            });
            fill(page.top, kit.header("Up next", () -> page.panel.cancel(), clear));
            page.body.removeAllViews();
            View playing = app.playback.player == null ? null : new Now(page);
            if (closed) {
                if (playing != null) page.body.addView(playing);
                page.body.addView(kit.scroll(kit.empty(false, "Not shown yet", "Up next shows once Substack confirms your account.")), -1, -1);
                return;
            }
            if (book().queue.isEmpty()) {
                if (playing != null) page.body.addView(playing);
                page.body.addView(kit.scroll(kit.empty(false, "Nothing up next", "Add an episode from its menu. They play in the order you choose.",
                    kit.button("Find an episode", Kit.Look.FILLED, () -> { Panel.closeAll(); app.navigate("/podcasts"); }))), -1, -1);
                return;
            }
            LinearLayout box = kit.column();
            if (playing != null) box.addView(playing);
            else {
                TextView all = kit.button("Play all", "play", Kit.Look.FILLED, false, () -> { Panel.closeAll(); app.playback.playAll(List.of()); });
                LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-1, -2);
                at.setMargins(kit.dp(16), kit.dp(14), kit.dp(16), kit.dp(4));
                box.addView(all, at);
            }
            box.addView(kit.eyebrow("Next"));
            List<View> lines = new ArrayList<>();
            List<String> names = new ArrayList<>();
            var find = shelf.episodes();
            for (String link : book().queue) {
                String name = book().titles.getOrDefault(link, "");
                if (name.isBlank()) name = "Episode";
                names.add(name);
                JSONObject known = find.apply(link);
                String cover = known == null ? "" : known.optString("cover", known.optString("src"));
                String from = known == null ? "" : known.optString("pub");
                if (known != null && known.optInt("seconds") > 0) from += (from.isEmpty() ? "" : " · ") + Cards.minutes((known.optInt("seconds") + 59) / 60);
                View art = cover.isEmpty() ? null : reader.cards.picture(cover, "", 3, kit.dp(48));
                if (art != null) art.setLayoutParams(new LinearLayout.LayoutParams(kit.dp(48), kit.dp(48)));
                lines.add(kit.line(art, name, from.isEmpty() ? null : from, kit.icon("x", "Remove " + name, kit.p.muted, () -> {
                    if (!shelf.writable()) return;
                    int spot = book().queue.indexOf(link);
                    if (spot < 0) return;
                    book().queue.remove(spot);
                    shelf.changed();
                    shelf.tell("Removed from Up next", "Undo", () -> { if (shelf.writable() && !book().queue.contains(link)) { book().queue.add(Math.min(spot, book().queue.size()), link); shelf.changed(); } });
                }), kit.p.ink, () -> { Panel.closeAll(); app.link(link); }));
            }
            box.addView(new Order(kit, lines, names, (from, to) -> {
                if (!shelf.writable()) { page.draw.run(); return; }
                book().queue.add(to, book().queue.remove(from));
                shelf.changed();
            }), new LinearLayout.LayoutParams(-1, 0, 1));
            page.body.addView(box, -1, -1);
        }, null);
    }
}
