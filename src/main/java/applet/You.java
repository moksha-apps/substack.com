package applet;

import android.content.Intent;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import computer.nirvana.moksha.runtime.MokshaSettings;
import org.json.JSONObject;

/** The You page, settings, and the top of a profile. */
final class You {
    private final Reader reader;
    private final MainActivity app;

    You(Reader reader, MainActivity app) {
        this.reader = reader;
        this.app = app;
    }

    private void signOut() {
        boolean[] erase = {false};
        reader.readerDialog().kind(Panel.Kind.SHEET).setTitle("Sign out of Substack?")
            .setMessage("Drafts on this phone and your saved posts can stay for next time. Substack's page opens to finish.")
            .line(reader.kit.toggle(null, "Also remove saved posts, drafts and downloads", null, false, on -> erase[0] = on))
            .setPositiveButton("Sign out", (d, i) -> leave(() -> app.signOut(erase[0])))
            .setNegativeButton("Stay", null).show();
    }

    private Panel page(String title, boolean fades, View content, View... actions) {
        Panel[] shown = new Panel[1];
        Kit kit = reader.kit;
        shown[0] = reader.readerDialog().kind(Panel.Kind.PAGE).header(kit.header(title, () -> shown[0].dismiss(), actions))
            .setView(kit.scroll(content)).fades(fades).create();
        reader.contents = shown[0];
        shown[0].show();
        return shown[0];
    }

    private View heading(String words) {
        Kit kit = reader.kit;
        TextView label = kit.eyebrow(words);
        label.setPadding(kit.dp(16), kit.dp(20), kit.dp(16), kit.dp(8));
        return label;
    }

    private void leave(Runnable next) { Panel.closeAll(); next.run(); }

    /** Opens a list of this account. While a page below is still loading, nobody is proved and the list has to wait. */
    private Runnable proved(java.util.function.Consumer<Shelf> then) {
        return () -> {
            if (app.shelf == null) reader.notice("Checking your account. Try again in a moment.");
            else then.accept(app.shelf);
        };
    }

    void open() { build(false).run(); }

    /** Draws You now, so Back can show it over a page that has yet to load. */
    Runnable again(boolean settings) {
        Runnable you = build(true);
        return () -> { you.run(); if (settings) new Settings(reader, app).again(); };
    }

    private Runnable build(boolean fades) {
        Kit kit = reader.kit;
        LinearLayout box = kit.column();
        boolean known = !reader.myPath().isEmpty() && app.owner() != null, checking = app.owner() == null && app.expected();
        LinearLayout me = kit.row();
        me.setGravity(Gravity.CENTER_VERTICAL);
        me.setPadding(kit.dp(16), kit.dp(16), kit.dp(16), kit.dp(16));
        me.addView(reader.cards.face(reader.myFace(), reader.myName(), 52, true));
        LinearLayout words = kit.column();
        words.setPadding(kit.dp(14), 0, 0, 0);
        words.addView(kit.roomy(kit.text(!reader.myName().equals("You") ? reader.myName() : known ? reader.myPath().substring(2)
            : "Account " + app.slot, 18, 700, kit.p.heading), 2));
        words.addView(kit.text(known ? "See your profile" : checking ? "Checking your account" : app.owner() == null ? "Not signed in" : "Signed in", 14, 500, kit.p.accent));
        me.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        me.addView(kit.chevron());
        kit.tap(me, () -> leave(() -> { if (known) app.visit(reader.myPath(), false); else if (checking && app.owner() == null) reader.notice(Shelf.UNCONFIRMED); else if (app.owner() == null) app.site("/sign-in"); else app.site(null); }));
        Kit.role(me, android.widget.Button.class);
        box.addView(me);
        box.addView(kit.hairline());
        int publications = reader.places.count();
        View subscriptions = kit.line("news", "Subscriptions", null, publications < 0 ? kit.chevron() : kit.count(publications),
            () -> leave(() -> { if (known) app.visit(reader.myPath() + "/reads", false); else app.manageSubscriptions(); }));
        if (app.shelf == null) box.addView(subscriptions);
        else {
            box.addView(kit.line("bookmark", app.owner() == null ? "Saved" : "Saved and categories", null, reader.proven() ? kit.count(app.shelf.size()) : kit.chevron(), proved(Shelf::browse)));
            if (app.owner() != null) box.addView(kit.line("draft", "Drafts", "Notes, articles and replies on this phone", kit.count(Drafts.count(app, app.owner())), proved(shelf -> app.showDrafts(0))));
            box.addView(subscriptions);
            box.addView(kit.line("download", "Downloads", "Episodes that play without a connection", kit.count(app.shelf.downloads.list().size()), proved(shelf -> reader.downloads())));
            if (reader.proven()) box.addView(kit.line("queue", "Up next", "Episodes in your order", kit.chevron(), proved(Shelf::queue)));
        }
        box.addView(kit.line("gear", "Settings", null, kit.chevron(), this::settings));
        box.addView(kit.line("help", "Help from Substack", null, kit.chevron(), () -> leave(() -> app.link("https://support.substack.com/"))));
        int other = app.slot == 1 ? 2 : 1;
        box.addView(kit.line("swap", "Switch to account " + other, "Each account has its own sign-in", kit.chevron(), () -> leave(() -> app.switchAccount(other))));
        if (app.owner() != null) box.addView(kit.line(kit.glyph("logout", kit.p.red, 21), "Sign out",
            null, null, kit.p.red, proved(shelf -> signOut())));
        TextView gear = MokshaSettings.gear(app);
        gear.setTextColor(kit.p.ink);
        return () -> page("You", fades, box, gear);
    }

    void settings() { new Settings(reader, app).open(); }

    void alerts() { new Settings(reader, app).alerts(); }

    void storage() { new Settings(reader, app).storage(); }

    /** New posts and replies can only be announced by Substack. The applet itself sends nothing. */
    void told() {
        reader.contents = reader.readerDialog().kind(Panel.Kind.SHEET).setTitle("Get told when it matters?")
            .setMessage("New posts from publications you pick, and replies to you. The applet can't send alerts to this phone. Substack can write to you by email instead.")
            .setPositiveButton("Choose email alerts", (d, i) -> alerts())
            .setNegativeButton("Not now", (d, i) -> { reader.prefs.edit().putBoolean("toldAlerts", true).apply(); reader.refreshFilter(); }).show();
    }

    void firstUse(String owner) {
        String key = "welcome-" + owner;
        // It never covers a sheet the person opened while the account was checked. It comes at the next start instead.
        if (reader.prefs.getBoolean(key, false) || Panel.any() || reader.contents != null && reader.contents.isShowing()) return;
        // It counts as seen once the person answers it. When it closes by itself, it comes again.
        Runnable seen = () -> reader.prefs.edit().putBoolean(key, true).apply();
        reader.contents = reader.readerDialog().kind(Panel.Kind.SHEET).setTitle("Make Substack yours")
            .item("spark", "Choose interests", "On Substack", null, false, () -> { seen.run(); reader.topics.interests(); })
            .item("search", "Find publications", () -> { seen.run(); app.navigate("/explore"); })
            .item("user", "People to follow", () -> { seen.run(); app.navigate(Topics.PEOPLE); })
            .item("bell", "Alerts", "By email, from Substack", null, false, () -> { seen.run(); alerts(); })
            .setNegativeButton("Not now", (d, i) -> seen.run()).show();
        Panel shown = reader.contents;
        // Closed before anyone could see it, it comes again too.
        shown.setOnCancelListener(() -> { if (shown.wasSeen()) seen.run(); });
    }

    // Profiles

    /** The person's own profile as it was when they went to change it on Substack. It lasts for that one visit. */
    private static final class Editing {
        final String owner, path;
        final JSONObject before;
        boolean opened, back;
        Editing(String owner, String path, JSONObject before) { this.owner = owner; this.path = path; this.before = before; }
    }
    private Editing editing;

    private void edit(JSONObject about) {
        Editing now = editing = new Editing(app.owner(), reader.destination, about);
        app.verifiedVisit(null, "Choose Edit profile", () -> now.opened = true);
    }

    /** Substack came on the screen or left it. Only the visit that Edit profile opened says anything about the profile. */
    void website(boolean visible) {
        if (editing == null) return;
        if (!visible && editing.opened && !editing.back) editing.back = true;
        else if (!visible || editing.back) editing = null;
    }

    /** The person went to another page, so what they see there no longer answers that visit. */
    void moved(String path) { if (editing != null && editing.back && !editing.path.equals(path)) editing = null; }

    /** Says that something changed once Substack shows it. An empty part counts when Substack said that it is empty. */
    void compare(String path, JSONObject about) {
        if (editing == null || !editing.back || about == null || !editing.path.equals(path) || !editing.owner.equals(app.owner())) return;
        boolean changed = false;
        for (String part : new String[]{"name", "bio", "face"})
            changed |= editing.before.has(part) && about.has(part) && !editing.before.optString(part).equals(about.optString(part));
        // The first whole answer after that visit decides, whichever way it goes.
        if (!changed) {
            boolean whole = true;
            for (String part : new String[]{"name", "bio", "face"}) whole &= !editing.before.has(part) || about.has(part);
            if (whole) editing = null;
            return;
        }
        editing = null;
        app.main.execute(() -> { if (reader.page != null && reader.own()) reader.notice("Profile changed"); });
    }

    /** The top of a profile page, above its rows. */
    View profile(JSONObject page) {
        Kit kit = reader.kit;
        LinearLayout box = kit.column();
        JSONObject about = page.optJSONObject("about");
        if (about != null && !about.optString("name").isEmpty()) {
            box.addView(card(about));
        }
        if (about == null || !about.optBoolean("blocked")) box.addView(reader.bars.shelves(reader.destination));
        return box;
    }

    private View card(JSONObject about) {
        Kit kit = reader.kit;
        String name = about.optString("name"), handle = reader.destination.split("/")[1];
        LinearLayout box = kit.column();
        box.setPadding(kit.dp(16), kit.dp(18), kit.dp(16), kit.dp(16));
        LinearLayout top = kit.row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.FrameLayout face = reader.cards.face(about.optString("face"), name, 66, true);
        if (!about.optString("face").isEmpty() && face.getChildAt(face.getChildCount() - 1) instanceof android.widget.ImageView image) {
            face.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
            image.setContentDescription("Picture of " + name);
            kit.tap(image, () -> reader.photo(image, about.optString("face"), null));
        }
        top.addView(face);
        LinearLayout words = kit.column();
        words.setPadding(kit.dp(14), 0, 0, 0);
        words.addView(kit.text(name, 22, 700, kit.p.heading));
        words.addView(kit.note(handle + (about.optBoolean("followsYou") ? " · Follows you" : "")));
        top.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        box.addView(top);
        if (!about.optString("bio").isBlank()) {
            TextView bio = kit.body(about.optString("bio"));
            bio.setPadding(0, kit.dp(12), 0, 0);
            box.addView(bio);
        }
        String counts = "";
        if (about.optInt("followers") > 0) counts = Cards.amount(about.optInt("followers")) + " followers";
        // Substack gives this number as words, such as "12K+".
        String readers = about.opt("subscribers") instanceof Number number ? Cards.amount(number.intValue())
            : about.optString("subscribers").replaceFirst("(?i)\\s*subscribers?$", "").strip();
        if (!readers.isEmpty() && !readers.equals("0")) counts += (counts.isEmpty() ? "" : "   ") + readers + " subscribers";
        if (!counts.isEmpty()) {
            TextView line = kit.text(counts, 14, 500, kit.p.soft);
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setMinHeight(kit.dp(48));
            line.setContentDescription(counts + ". See who on Substack");
            Kit.role(line, android.widget.Button.class);
            kit.tap(line, () -> app.verifiedVisit(null, "Choose the followers count to see who"));
            box.addView(line);
        }
        if (about.optBoolean("blocked")) {
            box.addView(kit.empty(false, "You blocked " + name, "You can't see each other's notes.",
                kit.button("Unblock", Kit.Look.OUTLINED, () -> app.verifiedVisit(null, "Open the profile menu and choose Unblock"))));
            return box;
        }
        LinearLayout actions = kit.row();
        actions.setPadding(0, kit.dp(14), 0, 0);
        if (reader.own()) {
            actions.addView(kit.button("Edit profile", null, Kit.Look.OUTLINED, true,
                () -> edit(about)), wide(0));
            actions.addView(kit.button("Write", "edit", Kit.Look.FILLED, true, () -> app.writeNote()), wide(10));
        } else {
            actions.addView(reader.cards.followButton("/" + handle, name, about.has("follows") ? (Boolean) about.optBoolean("follows") : null), wide(0));
            String home = about.optString("home");
            if (about.optBoolean("messages")) actions.addView(kit.button("Message", null, Kit.Look.OUTLINED, true,
                () -> app.verifiedVisit(null, "Choose Message on this profile")), wide(actions.getChildCount() == 0 ? 0 : 10));
            else if (!home.isEmpty()) actions.addView(kit.button(about.optBoolean("subscribed") ? "Subscribed" : "Subscribe", null,
                Kit.Look.OUTLINED, true, () -> { if (about.optBoolean("subscribed")) app.manageSubscriptions(); else app.outside(home + "/subscribe"); }), wide(actions.getChildCount() == 0 ? 0 : 10));
        }
        if (actions.getChildCount() > 0) box.addView(actions);
        if (!about.optString("pub").isEmpty() && !about.optString("home").isEmpty()) {
            Publication pub = Publication.from(about.optString("home"));
            if (pub != null) {
                View line = kit.line(reader.cards.face(about.optString("logo"), about.optString("pub"), 40, false),
                    about.optString("pub"), "Publication", kit.chevron(), kit.p.ink, () -> reader.publication(pub));
                line.setPadding(0, kit.dp(10), 0, kit.dp(2));
                line.setBackground(kit.touch(null, 3));
                LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-1, -2);
                at.topMargin = kit.dp(8);
                box.addView(line, at);
            }
        }
        return box;
    }

    private LinearLayout.LayoutParams wide(int start) {
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(0, -2, 1);
        at.setMarginStart(reader.dp(start));
        return at;
    }
}
