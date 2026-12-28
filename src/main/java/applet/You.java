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
    private TextView follow;
    private String followKey = "";

    You(Reader reader, MainActivity app) {
        this.reader = reader;
        this.app = app;
    }

    private Panel page(String title, View content, View... actions) {
        Panel[] shown = new Panel[1];
        Kit kit = reader.kit;
        shown[0] = reader.readerDialog().kind(Panel.Kind.PAGE).header(kit.header(title, () -> shown[0].dismiss(), actions))
            .setView(kit.scroll(content)).create();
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

    void open() {
        Kit kit = reader.kit;
        LinearLayout box = kit.column();
        boolean known = !reader.myPath().isEmpty();
        LinearLayout me = kit.row();
        me.setGravity(Gravity.CENTER_VERTICAL);
        me.setPadding(kit.dp(16), kit.dp(16), kit.dp(16), kit.dp(16));
        me.addView(reader.cards.face(reader.myFace(), reader.myName(), 52, true));
        LinearLayout words = kit.column();
        words.setPadding(kit.dp(14), 0, 0, 0);
        words.addView(Kit.clamp(kit.text(!reader.myName().equals("You") ? reader.myName() : known ? reader.myPath().substring(2)
            : "Account " + reader.slot, 18, 700, kit.p.heading), 1));
        words.addView(kit.text(known ? "See your profile" : app.owner() == null ? "Not signed in" : "Signed in", 14, 500, kit.p.accent));
        me.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        me.addView(kit.chevron());
        kit.tap(me, () -> leave(() -> { if (known) app.navigate(reader.myPath()); else if (app.owner() == null) app.site("/sign-in"); else app.site(null); }));
        Kit.role(me, android.widget.Button.class);
        box.addView(me);
        box.addView(kit.hairline());
        if (app.shelf != null) {
            box.addView(kit.line("bookmark", "Saved and categories", null, kit.count(app.shelf.size()), app.shelf::browse));
            box.addView(kit.line("draft", "Drafts", "Notes and articles on this phone", kit.chevron(), () -> leave(() -> app.showDrafts(0))));
            box.addView(kit.line("download", "Downloads", "Episodes that play without a connection", kit.count(app.shelf.downloads.list().size()), reader::downloads));
            box.addView(kit.line("queue", "Up next", "Episodes in your order", kit.chevron(), app.shelf::queue));
        }
        box.addView(kit.line("news", "Subscriptions", null, kit.chevron(),
            () -> leave(() -> { if (known) app.navigate(reader.myPath() + "/reads"); else app.manageSubscriptions(); })));
        box.addView(kit.line("gear", "Settings", null, kit.chevron(), this::settings));
        int other = reader.slot == 1 ? 2 : 1;
        box.addView(kit.line("swap", "Switch to account " + other, "Each account has its own sign-in", kit.chevron(), () -> leave(() -> app.switchAccount(other))));
        box.addView(kit.line("help", "Help from Substack", null, kit.chevron(), () -> leave(() -> app.link("https://support.substack.com/"))));
        if (app.owner() != null) box.addView(kit.line(kit.glyph("logout", kit.p.red, 21), "Sign out",
            "Saved posts and drafts stay on this phone", null, kit.p.red,
            () -> leave(() -> app.site("/", "Open your profile menu and choose Sign out"))));
        TextView gear = MokshaSettings.gear(app);
        gear.setTextColor(kit.p.ink);
        page("You", box, gear);
    }

    // Settings

    void settings() {
        Kit kit = reader.kit;
        LinearLayout box = kit.column();
        EditText find = reader.field("Find a setting", 80);
        find.setSingleLine();
        kit.box(find);
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-1, -2);
        at.setMargins(kit.dp(16), kit.dp(12), kit.dp(16), kit.dp(4));
        box.addView(find, at);
        LinearLayout results = kit.column();
        box.addView(results);
        Runnable fill = () -> {
            results.removeAllViews();
            String words = find.getText().toString();
            for (ReaderSetting option : ReaderSetting.values()) {
                if (!option.matches(words)) continue;
                if (option == ReaderSetting.SITE && words.isBlank()) { site(results); continue; }
                if (option == ReaderSetting.READING && words.isBlank()) results.addView(heading("On this phone"));
                results.addView(line(option));
            }
            if (results.getChildCount() == 0) results.addView(kit.empty(false, "No setting like that", "Try another word."));
        };
        fill.run();
        find.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(android.text.Editable s) { fill.run(); }
        });
        page("Settings", box);
    }

    private View line(ReaderSetting option) {
        Kit kit = reader.kit;
        return switch (option) {
            case READING -> kit.line("text", "Reading", "Text, spacing, width and theme", kit.chevron(), reader.menus::text);
            case ALERTS -> kit.line("bell", "Alerts on this phone", "Android's settings for this applet", kit.chevron(), this::alerts);
            case STORAGE -> kit.line("data", "Storage", Formatter.formatFileSize(app, reader.artwork.cachedBytes()) + " of pictures in memory", kit.chevron(), this::storage);
            case BROWSER -> kit.line("shield", "Moksha Settings", "Browser and diagnostics", kit.chevron(), () -> MokshaSettings.show(app));
            case ABOUT -> kit.line("info", "About", null, kit.chevron(), this::about);
            case SITE -> kit.line("globe", "All settings on Substack", null, kit.chevron(), () -> leave(() -> app.navigate("/settings")));
        };
    }

    /** Settings that Substack keeps. Each opens its page at the right place. */
    private void site(LinearLayout box) {
        box.addView(heading("Kept by Substack"));
        String[][] pages = {
            {"mail", "Email and quiet hours", "Choose Notifications"}, {"spark", "Interests", "Choose Interests in your content preferences"},
            {"eye", "Content", "Choose Content to change what is shown"}, {"belloff", "Muted and blocked", "Choose Privacy, then Muted or Blocked"},
            {"lock", "Privacy", "Choose Privacy"}, {"card", "Subscriptions and payments", "Choose Subscriptions"},
            {"at", "Email address and handle", "Choose Account"}, {"link", "Connected apps", "Choose Connected apps. Private podcast links work like a password."}};
        for (String[] item : pages) box.addView(reader.kit.line(item[0], item[1], null, reader.kit.chevron(),
            () -> leave(() -> app.verifiedVisit("/settings", item[2]))));
        box.addView(line(ReaderSetting.SITE));
    }

    void alerts() {
        Intent intent = new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, app.getPackageName());
        try { app.startActivity(intent); }
        catch (android.content.ActivityNotFoundException missing) { reader.notice("Open Android's notification settings for Substack"); }
    }

    private void storage() {
        String size = Formatter.formatFileSize(app, reader.artwork.cachedBytes());
        Panel.Builder ask = reader.readerDialog();
        if (reader.artwork.cachedBytes() == 0) ask.setTitle("Nothing to clear")
            .setMessage("Pictures are kept in memory only while you read.").setNegativeButton("Close", null);
        else ask.setTitle("Clear " + size + "?").setMessage("Saved posts, drafts and files you kept stay. Pictures load again as you read.")
            .setNegativeButton("Cancel", null).setPositiveButton("Clear", (d, i) -> { reader.artwork.trimCache(); reader.notice("Cleared " + size); });
        ask.show();
    }

    private void about() {
        String version = "";
        try { version = app.getPackageManager().getPackageInfo(app.getPackageName(), 0).versionName; }
        catch (android.content.pm.PackageManager.NameNotFoundException ignored) { }
        Kit kit = reader.kit;
        LinearLayout box = kit.column();
        TextView words = kit.body("Read and draft on this phone. Substack handles your account, payments and publishing. Uninstalling removes saved posts and drafts.");
        words.setPadding(kit.dp(16), kit.dp(16), kit.dp(16), kit.dp(16));
        box.addView(words);
        box.addView(kit.line("info", "Version", version == null || version.isBlank() ? "Development build" : version, null, null));
        box.addView(kit.line("refresh", "Check this page", "See whether the reader still understands it", kit.chevron(), this::check));
        box.addView(kit.line("text", "Terms", null, kit.chevron(), () -> leave(() -> app.site("/tos"))));
        page("About", box);
    }

    private void check() {
        Panel check = reader.readerDialog().setTitle("Check this page").setMessage("Checking…")
            .setNegativeButton("Done", null).setPositiveButton("Open Substack", (d, i) -> leave(() -> app.site(null))).show();
        app.checkSite(message -> { if (check.isShowing()) check.setMessage(message); });
    }

    void firstUse(String owner) {
        String key = "welcome-" + owner;
        if (reader.prefs.getBoolean(key, false) || reader.contents != null && reader.contents.isShowing()) return;
        reader.prefs.edit().putBoolean(key, true).apply();
        reader.contents = reader.readerDialog().kind(Panel.Kind.SHEET).setTitle("Make Substack yours")
            .item("spark", "Choose interests", "On Substack", null, false, () -> app.site("/settings", "Choose Interests in your content preferences"))
            .item("search", "Find publications", () -> app.navigate("/explore"))
            .item("bell", "Alerts on this phone", this::alerts)
            .setNegativeButton("Not now", null).show();
    }

    // Profiles

    /** The top of a profile page, above its rows. */
    View profile(JSONObject page) {
        Kit kit = reader.kit;
        LinearLayout box = kit.column();
        follow = null;
        JSONObject about = page.optJSONObject("about");
        if (about != null && !about.optString("name").isEmpty()) box.addView(card(about));
        box.addView(reader.bars.shelves(reader.destination));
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
        if (about.optInt("subscribers") > 0) counts += (counts.isEmpty() ? "" : "   ") + Cards.amount(about.optInt("subscribers")) + " subscribers";
        if (!counts.isEmpty()) {
            TextView line = kit.text(counts, 14, 500, kit.p.soft);
            line.setPadding(0, kit.dp(10), 0, 0);
            box.addView(line);
        }
        LinearLayout actions = kit.row();
        actions.setPadding(0, kit.dp(14), 0, 0);
        if (reader.own()) {
            actions.addView(kit.button("Edit profile", null, Kit.Look.OUTLINED, true,
                () -> app.verifiedVisit(null, "Choose Edit profile")), wide(0));
            actions.addView(kit.button("Write", "edit", Kit.Look.FILLED, true, () -> app.writeNote()), wide(10));
        } else {
            followKey = handle.substring(1).toLowerCase(java.util.Locale.ROOT);
            if (about.has("follows")) {
                if (app.changes != null) app.changes.seen(Changes.Kind.FOLLOW, followKey, about.optBoolean("follows"));
                follow = kit.button("", null, Kit.Look.FILLED, true, this::tapFollow);
                paint();
                actions.addView(follow, wide(0));
            }
            String home = about.optString("home");
            if (!home.isEmpty()) actions.addView(kit.button(about.optBoolean("subscribed") ? "Subscribed" : "Subscribe", null,
                Kit.Look.OUTLINED, true, () -> { if (about.optBoolean("subscribed")) app.manageSubscriptions(); else app.link(home + "/subscribe"); }), wide(actions.getChildCount() == 0 ? 0 : 10));
            else if (about.optBoolean("messages")) actions.addView(kit.button("Message", null, Kit.Look.OUTLINED, true,
                () -> app.verifiedVisit(null, "Choose Message on this profile")), wide(actions.getChildCount() == 0 ? 0 : 10));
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

    private void tapFollow() {
        boolean on = !following();
        if (!on) {
            reader.readerDialog().setTitle("Unfollow?").setMessage("Their notes leave your feed.")
                .setNegativeButton("Cancel", null).setPositiveButton("Unfollow", (d, i) -> reader.change(Changes.Kind.FOLLOW, followKey, false)).show();
        } else if (reader.change(Changes.Kind.FOLLOW, followKey, true)) {
            Motion.commit(follow);
            Motion.pop(follow);
            String key = followKey;
            reader.notice("Following", "Undo", () -> reader.change(Changes.Kind.FOLLOW, key, false));
        }
    }

    private boolean following() {
        JSONObject about = reader.page == null ? null : reader.page.optJSONObject("about");
        boolean site = about != null && about.optBoolean("follows");
        return app.changes == null ? site : app.changes.on(Changes.Kind.FOLLOW, followKey, site);
    }

    void moved(String key) { if (follow != null && key.equals(followKey)) paint(); }

    private void paint() {
        Kit kit = reader.kit;
        boolean on = following();
        follow.setText(on ? "Following" : "Follow");
        follow.setTextColor(on ? kit.p.ink : kit.p.onAccent);
        follow.setBackground(kit.touch(on ? kit.outline(kit.p.paper, kit.p.edge, 3) : kit.shape(kit.p.accent, 3), 3));
    }
}
