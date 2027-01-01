package applet;

import android.content.Intent;
import android.text.format.Formatter;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import computer.nirvana.moksha.runtime.MokshaSettings;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONObject;

/** Every setting on one page. What Substack keeps opens there; what this phone keeps changes here. */
final class Settings {
    private static final String[] SPEEDS = {"0.8", "1", "1.2", "1.5", "2"};

    /** One line of the settings, with the page it is on and other words people look for. */
    private record Entry(String page, String icon, String title, String detail, String terms, Runnable open) {
        boolean matches(String words) {
            String all = (title + " " + page + " " + terms).toLowerCase(Locale.ROOT);
            for (String word : words.trim().toLowerCase(Locale.ROOT).split("\\s+")) if (!all.contains(word)) return false;
            return true;
        }
    }

    private final Reader reader;
    private final MainActivity app;
    private final Kit kit;

    Settings(Reader reader, MainActivity app) {
        this.reader = reader;
        this.app = app;
        kit = reader.kit;
    }

    private Panel page(String title, View content) { return page(title, false, content); }

    private Panel page(String title, boolean fades, View content) {
        Panel[] shown = new Panel[1];
        shown[0] = reader.readerDialog().kind(Panel.Kind.PAGE).header(kit.header(title, () -> shown[0].dismiss()))
            .setView(kit.scroll(content)).fades(fades).create();
        reader.contents = shown[0];
        shown[0].show();
        return shown[0];
    }

    private View heading(String words) {
        TextView label = kit.eyebrow(words);
        label.setPadding(kit.dp(16), kit.dp(20), kit.dp(16), kit.dp(8));
        return label;
    }

    private View words(String words) {
        TextView text = kit.note(words);
        text.setPadding(kit.dp(16), kit.dp(14), kit.dp(16), kit.dp(14));
        return text;
    }

    private void leave(Runnable next) { Panel.closeAll(); next.run(); }

    /** Opens Substack's own settings with a hint about what to choose there. */
    private Runnable there(String hint) {
        return () -> {
            if (app.owner() == null) reader.notice("Sign in first. Substack keeps this setting.");
            else leave(() -> app.verifiedVisit("/settings", hint));
        };
    }

    // The whole list

    private List<Entry> entries() {
        List<Entry> all = new ArrayList<>();
        all.add(new Entry("Account", "user", "Profile", "Photo, name, handle and bio", "edit picture link", () -> {
            if (reader.myPath().isEmpty()) there("Choose Edit profile").run();
            else leave(() -> app.visit(reader.myPath(), true));
        }));
        all.add(new Entry("Account", "at", "Email, phone, password", null, "sign in security devices delete account notes two-factor", this::access));
        all.add(new Entry("Account", "news", "Subscriptions", "The publications you read, paid and free", "plans payments card cancel unsubscribe email", () -> {
            if (reader.myPath().isEmpty()) there("Choose Subscriptions").run();
            else leave(() -> app.visit(reader.myPath() + "/reads", true));
        }));
        all.add(new Entry("Account", "edit", "Your publication", null, "posts drafts subscribers money design stats", this::publication));
        all.add(new Entry("What you see", "bell", "Alerts", null, "notifications push email quiet hours digest", this::alerts));
        all.add(new Entry("What you see", "spark", "Interests", "Shapes For you, here and on the web", "topics subjects", there("Choose Interests in your content preferences")));
        all.add(new Entry("What you see", "eye", "Content", "Explicit posts and playing video", "adult nsfw autoplay home", there("Choose Content to change what is shown")));
        all.add(new Entry("What you see", "belloff", "Muted and blocked", null, "unmute unblock people", there("Choose Privacy, then Muted or Blocked")));
        all.add(new Entry("Privacy", "lock", "Privacy", "Your reads, likes, messages and AI training", "cookies who can message", there("Choose Privacy")));
        all.add(new Entry("Privacy", "link", "Connected apps", null, "podcast feed rss accounts", this::apps));
        all.add(new Entry("This applet", "text", "Reading and playback", null, terms(ReaderSetting.READING) + " speed download automatic wi-fi unmetered listening links outside reader view", this::reading));
        all.add(new Entry("This applet", "data", "Storage", null, terms(ReaderSetting.STORAGE) + " downloads", this::storage));
        all.add(new Entry("This applet", "bookmark", "Saved and categories", null, "library backup import export file", () -> {
            if (app.shelf != null) app.shelf.settings(); else reader.notice("Sign in first to open your saved posts");
        }));
        all.add(new Entry("This applet", "shield", "Moksha Settings", "Browser and diagnostics", terms(ReaderSetting.BROWSER), () -> MokshaSettings.show(app)));
        all.add(new Entry("This applet", "info", "About", null, terms(ReaderSetting.ABOUT) + " licences how works", this::about));
        return all;
    }

    /** The number or the size a page is about, when it is known. */
    private View end(Entry entry) {
        if (entry.title().equals("Storage")) return kit.count(used = kit.mono(space, kit.p.muted));
        int publications = entry.title().equals("Subscriptions") ? reader.places.count() : -1;
        return publications < 0 ? kit.chevron() : kit.count(publications);
    }

    /** The size beside Storage. It comes a moment after the page, and it goes into the line that is there. */
    private String space = "";
    private TextView used;

    private void measure() {
        app.space(now -> {
            space = now == null ? "" : size(now.all());
            if (used != null) used.setText(space);
        });
    }

    private static String terms(ReaderSetting setting) { return setting.terms(); }

    void open() { open(false); }

    /** Back from a page that was opened here. */
    void again() { open(true); }

    private void open(boolean fades) {
        LinearLayout box = kit.column();
        EditText find = reader.field("Search settings", 80);
        find.setSingleLine();
        kit.box(find);
        LinearLayout.LayoutParams at = new LinearLayout.LayoutParams(-1, -2);
        at.setMargins(kit.dp(16), kit.dp(12), kit.dp(16), kit.dp(4));
        box.addView(find, at);
        LinearLayout results = kit.column();
        box.addView(results);
        List<Entry> all = entries();
        Runnable fill = () -> {
            results.removeAllViews();
            String words = find.getText().toString();
            String group = "";
            for (Entry entry : all) {
                if (!words.isBlank() && !entry.matches(words)) continue;
                if (words.isBlank() && !entry.page().equals(group)) results.addView(heading(group = entry.page()));
                results.addView(kit.line(entry.icon(), entry.title(), words.isBlank() ? entry.detail() : entry.page(), end(entry), entry.open()));
            }
            if (results.getChildCount() == 0) results.addView(kit.empty(false, "No setting like that", "Try another word."));
        };
        fill.run();
        find.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            public void onTextChanged(CharSequence s, int a, int b, int c) { }
            public void afterTextChanged(android.text.Editable s) { fill.run(); }
        });
        page("Settings", fades, box).whenUncovered(this::measure);
        measure();
    }

    // Kept by Substack

    private View there(String title, String hint) { return kit.line((String) null, title, null, kit.chevron(), there(hint)); }

    private void access() {
        LinearLayout box = kit.column();
        box.addView(there("Email", "Choose Account, then Email"));
        box.addView(there("Phone", "Choose Account, then Phone"));
        box.addView(there("Password", "Choose Account, then Password"));
        box.addView(there("Signed-in devices", "Choose Account, then your devices"));
        box.addView(heading("Leave"));
        box.addView(there("Delete all notes", "Look for Delete all notes at the end of the page"));
        box.addView(there("Delete account", "Look for Delete account at the end of the page"));
        box.addView(words("These changes are made on Substack's own page. This applet never sees your password."));
        page("Email, phone, password", box);
    }

    private void publication() {
        LinearLayout box = kit.column();
        JSONObject mine = reader.myPublication();
        Publication home = mine == null ? null : Publication.from(mine.optString("home"));
        if (home != null) box.addView(kit.line("globe", mine.optString("pub").isEmpty() ? home.host : mine.optString("pub"), subscribers(mine), kit.chevron(),
            () -> { if (reader.myPublication() != null) reader.places.open(home, mine.optString("pub"), mine.optString("logo")); }));
        if (!reader.myPath().isEmpty()) box.addView(kit.line("news", "Posts", null, kit.chevron(), () -> leave(() -> app.visit(reader.myPath() + "/posts", true))));
        if (app.owner() != null) box.addView(kit.line("draft", "Drafts", "On this phone", kit.count(Drafts.count(app, app.owner())), () -> app.showDrafts(1)));
        box.addView(kit.line("gear", "Subscribers, money and design", "On Substack's page", kit.chevron(), there("Choose your publication")));
        page("Your publication", box);
    }

    private static String subscribers(JSONObject mine) {
        String many = mine.optString("subscribers");
        return many.isEmpty() ? null : many.toLowerCase(Locale.ROOT).contains("subscriber") ? many : many + (many.equals("1") ? " subscriber" : " subscribers");
    }

    void alerts() {
        LinearLayout box = kit.column();
        box.addView(heading("On this phone"));
        box.addView(kit.line("bell", "Playback controls", "The only thing the applet shows among your notifications", kit.chevron(), () -> phoneAlerts(reader, app)));
        box.addView(heading("Chosen on Substack"));
        box.addView(there("New posts, replies and likes", "Choose Notifications"));
        box.addView(there("Quiet hours", "Choose Notifications, then the hours to hold them"));
        box.addView(there("Email from Substack", "Choose Notifications, then Email"));
        page("Alerts", box);
    }

    static void phoneAlerts(Reader reader, MainActivity app) {
        Intent intent = new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, app.getPackageName());
        try { app.startActivity(intent); }
        catch (android.content.ActivityNotFoundException missing) { reader.notice("Open Android's notification settings for Substack"); }
    }

    private void apps() {
        LinearLayout box = kit.column();
        box.addView(there("Podcast app feed", "Look for the private podcast feed"));
        box.addView(there("Other accounts", "Look for Connected accounts"));
        box.addView(words("Private podcast links work like a password. The applet never shows them."));
        page("Connected apps", box);
    }

    // Kept by this phone

    private void reading() {
        LinearLayout box = kit.column();
        LinearLayout size = reader.menus.slider("Text size", 8, (reader.size - 15) / 2, at -> String.valueOf(15 + at * 2), at -> {
            reader.size = 15 + at * 2;
            reader.prefs.edit().putInt("size", reader.size).apply();
        });
        size.setPadding(kit.dp(16), kit.dp(14), kit.dp(16), kit.dp(4));
        box.addView(size);
        box.addView(kit.toggle(null, "Keep the screen on while reading", null, reader.screen.getKeepScreenOn(), on -> {
            reader.screen.setKeepScreenOn(on);
            reader.prefs.edit().putBoolean("keepAwake", on).apply();
        }));
        box.addView(kit.toggle(null, "Open outside articles in Reader view", "Use your reading size when the browser can extract the article",
            reader.prefs.getBoolean("outsideReader", false), on -> reader.prefs.edit().putBoolean("outsideReader", on).apply()));
        box.addView(kit.toggle(null, "Hide like and restack counts", null, reader.hideCounts(), on -> {
            reader.prefs.edit().putBoolean("hideCounts", on).apply();
            reader.redraw();
        }));
        box.addView(kit.line((String) null, "Spacing, width and theme", null, kit.chevron(), reader.menus::text));
        box.addView(heading("Listening"));
        LinearLayout speed = kit.column();
        Runnable[] draw = new Runnable[1];
        draw[0] = () -> {
            speed.removeAllViews();
            String now = Float.toString(reader.prefs.getFloat("speed", 1)).replaceFirst("\\.0$", "");
            String[] names = new String[SPEEDS.length];
            int at = -1;
            for (int i = 0; i < SPEEDS.length; i++) {
                names[i] = SPEEDS[i] + "×";
                if (SPEEDS[i].equals(now)) at = i;
            }
            int chosen = at;
            speed.addView(kit.line((String) null, "Speed", null, kit.count(now + "×"), () -> reader.readerDialog().kind(Panel.Kind.SHEET)
                .setTitle("Speed").options(names, chosen, (d, i) -> {
                    app.playback.speed(Double.parseDouble(SPEEDS[i]));
                    draw[0].run();
                }).show()));
        };
        draw[0].run();
        box.addView(speed);
        box.addView(kit.toggle(null, "Download automatically", "Free episodes you add to Up next, on an unmetered connection", reader.prefs.getBoolean("autoDownload", false),
            on -> reader.prefs.edit().putBoolean("autoDownload", on).apply()));
        box.addView(kit.toggle(null, "Show captions", "The words of an episode while it plays, if it has them", reader.captions(),
            on -> reader.prefs.edit().putBoolean("captions", on).apply()));
        page("Reading and playback", box);
    }

    void storage() {
        LinearLayout box = kit.column();
        Runnable[] draw = new Runnable[1];
        Object[] drawn = new Object[1];
        draw[0] = () -> app.space(space -> {
            long pictures = reader.artwork.cachedBytes();
            boolean mine = app.shelf != null;
            // The same sizes leave the lines alone, so a finger that is on one keeps it.
            Object now = java.util.Arrays.asList(space, pictures, mine, app.owner() == null && !app.expected());
            if (now.equals(drawn[0])) return;
            drawn[0] = now;
            box.removeAllViews();
            if (space != null) {
                TextView total = kit.title(size(space.all()));
                total.setPadding(kit.dp(16), kit.dp(20), kit.dp(16), 0);
                box.addView(total);
                TextView under = kit.note("used by saved posts, drafts and downloads on this phone");
                under.setPadding(kit.dp(16), 0, kit.dp(16), kit.dp(16));
                box.addView(under);
                box.addView(kit.line((String) null, "Downloads", null, kit.count(size(space.episodes())), reader::downloads));
                box.addView(kit.line((String) null, "Kept posts", "Copies that open without a connection", kit.count(size(space.posts())), () -> { if (app.shelf != null) app.shelf.kept(); }));
                box.addView(kit.line((String) null, "Saved and categories", null, kit.count(size(space.saved())), () -> { if (app.shelf != null) app.shelf.browse(); }));
                box.addView(kit.line((String) null, "Drafts", "Notes, articles and replies, with their pictures", kit.count(size(space.drafts())), () -> app.showDrafts(0)));
            } else if (!mine && app.owner() == null && !app.expected())
                box.addView(kit.banner("info", "Sign in to see what your saved posts, drafts and downloads take on this phone.", null, null));
            else box.addView(kit.banner(mine ? "warn" : "info", mine ? "This phone couldn't read how much your saved posts, drafts and downloads take."
                    : "Your saved posts, drafts and downloads show here once Substack confirms your account.", "Try again", () -> app.space(found -> {
                        if (found == null) reader.notice(app.shelf == null ? Shelf.UNCONFIRMED : "Still can't be read.");
                        draw[0].run();
                    })));
            View temporary = kit.line((String) null, "Temporary files", "Pictures held while you read. They go when the applet closes.", kit.count(size(pictures)), () -> clear(pictures, draw[0]));
            Kit.enable(temporary, pictures > 0);
            box.addView(temporary);
        });
        draw[0].run();
        page("Storage", box).whenUncovered(draw[0]);
    }

    private String size(long bytes) { return Formatter.formatShortFileSize(app, bytes); }

    private void clear(long bytes, Runnable done) {
        reader.readerDialog().setTitle("Clear " + size(bytes) + "?").setMessage("Saved posts, drafts and downloads stay.")
            .setNegativeButton("Cancel", null).setPositiveButton("Clear", (d, i) -> {
                reader.artwork.trimCache();
                done.run();
                reader.notice("Cleared " + size(bytes));
            }).show();
    }

    private void about() {
        String version = "";
        try { version = app.getPackageManager().getPackageInfo(app.getPackageName(), 0).versionName; }
        catch (android.content.pm.PackageManager.NameNotFoundException ignored) { }
        LinearLayout box = kit.column();
        box.addView(kit.line((String) null, "Version", null, kit.mono(version == null || version.isBlank() ? "Development build" : version, kit.p.muted), null));
        box.addView(kit.line((String) null, "How this applet works", null, kit.chevron(), this::how));
        box.addView(kit.line((String) null, "Check for site changes", null, kit.chevron(), () -> new SiteCheck(reader, app).open()));
        box.addView(kit.line((String) null, "Terms and privacy", "On Substack's page", kit.chevron(), () -> leave(() -> app.site("/tos"))));
        box.addView(kit.line((String) null, "Licences", null, kit.chevron(), this::licences));
        page("About", box);
    }

    private void how() {
        LinearLayout box = kit.column();
        box.setPadding(kit.dp(16), kit.dp(16), kit.dp(16), kit.dp(16));
        for (String words : new String[]{
            "This applet opens substack.com in a hidden tab, signed in as you, and shows it in its own screens.",
            "Saved posts, categories, notes and drafts stay on this phone, in the applet's own library. Uninstalling removes them.",
            "Anything about money, passwords or closing your account opens on Substack's page."}) {
            TextView text = kit.body(words);
            text.setPadding(0, 0, 0, kit.dp(14));
            box.addView(text);
        }
        page("How this works", box);
    }

    private void licences() {
        LinearLayout box = kit.column();
        box.addView(kit.line((String) null, "Zen Maru Gothic", "SIL Open Font License 1.1", kit.chevron(), () -> leave(() -> app.link("https://openfontlicense.org/"))));
        box.addView(kit.line((String) null, "IBM Plex Mono", "SIL Open Font License 1.1", kit.chevron(), () -> leave(() -> app.link("https://openfontlicense.org/"))));
        box.addView(kit.line((String) null, "AndroidX and Kotlin", "Apache License 2.0", kit.chevron(), () -> leave(() -> app.link("https://www.apache.org/licenses/LICENSE-2.0"))));
        page("Licences", box);
    }
}
