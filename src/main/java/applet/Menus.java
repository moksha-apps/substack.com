package applet;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Bitmap;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Collections;
import java.util.Set;
import org.json.JSONObject;

/** Every sheet of choices that opens from a row, a page or a tab. */
final class Menus {
    private static final String[] WIDTHS = {"Narrow", "Normal", "Wide"};
    private final Reader reader;
    private final MainActivity app;

    Menus(Reader reader, MainActivity app) {
        this.reader = reader;
        this.app = app;
    }

    private Panel.Builder sheet(String title) { return reader.readerDialog().kind(Panel.Kind.SHEET).setTitle(title); }

    private void show(Panel.Builder sheet) { reader.contents = sheet.show(); }

    void copy(String words, String said) {
        app.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Substack", words));
        if (said != null) reader.notice(said);
    }

    // Opening sections

    /** Chat and Activity can mark things as read, so they ask once for each account. */
    void openSection(String route) {
        if (!MainActivity.sensitive(route)) { app.navigate(route); return; }
        String owner = app.owner();
        if (owner == null) { reader.notice(app.later(route) ? "Checking your account first" : "Still checking your account"); return; }
        if (reader.prefs.getBoolean("opens-" + owner + route, false)) app.openConfirmed(route); else askSection(route);
    }

    void askSection(String route) {
        String owner = app.owner(), original = reader.destination, key = "opens-" + owner + route;
        if (owner == null) return;
        show(reader.readerDialog().setTitle(route.equals("/chat") ? "Open Chat?" : "Open Activity?")
            .setMessage("Substack marks things as read when this page loads. You won't be asked again.")
            .setNegativeButton("Cancel", null).setPositiveButton("Open", (d, i) -> {
                if (!original.equals(reader.destination) || !owner.equals(app.owner())) return;
                reader.prefs.edit().putBoolean(key, true).apply();
                app.openConfirmed(route);
            }));
    }

    void readLink(String route) {
        String original = reader.destination;
        if (reader.page == null) return;
        show(reader.readerDialog().setTitle("Open this link on Substack?")
            .setMessage("Substack may mark items as read when this page loads.")
            .setNegativeButton("Cancel", null).setPositiveButton("Open", (d, i) -> {
                if (reader.page != null && original.equals(reader.destination)) app.site(route);
            }));
    }

    // Rows

    void row(JSONObject row) {
        if (row.optString("kind").equals("note") || row.optString("kind").equals("reply")) note(row); else post(row);
    }

    private void original(JSONObject row) {
        String link = Shelf.link(row);
        if (link.startsWith("https://substack.com/")) app.site(row.optString("target")); else app.outside(link);
    }

    private void save(JSONObject row) { if (!app.heldBack() && app.shelf != null) app.shelf.save(Shelf.item(row), true); }

    private void saveLines(Panel.Builder sheet, JSONObject row, String link) {
        if (app.shelf == null || !app.shelf.mine() || !Library.allowed(link)) return;
        boolean kept = app.shelf.has(link);
        sheet.item("bookmark", kept ? "Saved. Change category" : "Save", () -> save(row));
    }

    private Publication place(JSONObject row, String fallback) {
        Publication pub = Publication.from(row.optString("home", row.optString("source")));
        return pub == null ? Publication.from(row.optString(fallback)) : pub;
    }

    private void post(JSONObject row) {
        String link = Shelf.link(row);
        Set<String> one = Collections.singleton(link);
        boolean named = reader.named(row), mine = reader.proven();
        String title = named ? row.optString("headline", row.optString("articleTitle", "Post")) : "Downloaded episode";
        Panel.Builder sheet = sheet(title.isEmpty() ? "Post" : title);
        boolean own = Library.allowed(link), episode = row.optString("kind").equals("episode");
        Publication pub = named ? place(row, "article") : null;
        if (!episode) saveLines(sheet, row, link);
        if (reader.inbox() && own && mine) {
            boolean read = reader.isRead(row);
            sheet.item(read ? "mail" : "check", read ? "Mark as unread" : "Mark as read",
                () -> reader.updateMarks(reader.readHere, reader.links(row), !read, read ? "Marked as unread" : "Marked as read"));
        }
        if (episode) {
            if (app.shelf != null && mine) sheet.item("up", "Play next", () -> app.shelf.enqueue(row, true));
            download(sheet, row);
            saveLines(sheet, row, link);
            boolean played = reader.played(row);
            if (mine) sheet.item("check", played ? "Mark as not played" : "Mark as played", () -> reader.markPlayed(row, !played));
        } else if (row.optBoolean("aloud")) sheet.item("play", "Listen", () -> reader.openAloud(row.optString("target")));
        if (named) sheet.item("share", "Share", () -> share(row));
        if (episode && pub != null) sheet.item("podcast", "Go to show", () -> publication(pub, row));
        if (reader.inbox() && own && mine) {
            boolean away = reader.archived.contains(link);
            sheet.item("archive", away ? "Move back to the inbox" : "Archive", away ? null : "On this phone",
                null, false, () -> reader.updateMarks(reader.archived, one, !away, away ? "Back in the inbox" : "Archived"));
        }
        if (pub != null) sheet.item("gear", row.optString("pub", pub.host) + " settings",
            () -> reader.places.options(pub, row.optString("pub"), row.optString("logo")));
        sheet.line(reader.kit.eyebrow("More"));
        if (episode) {
            sheet.item("play", "Play", () -> reader.play(row));
            if (app.shelf != null && mine) sheet.item("queue", "Add to Up next", () -> app.shelf.enqueue(row));
        }
        hide(sheet, link, "Hide this post");
        if (pub != null && !episode) sheet.item("news", row.optString("pub", pub.host), "Publication", kitChevron(), false, () -> publication(pub, row));
        sheet.item("globe", "Open original page", () -> original(row));
        show(sheet);
    }

    /** Offered only for recordings that Substack gives to everyone. */
    private void download(Panel.Builder sheet, JSONObject row) {
        if (app.shelf == null) return;
        Downloads store = app.shelf.downloads;
        if (store.has(row)) {
            // The record on the phone changes only for this one, and only now.
            if (app.shelf.mine() && store.nameless(Downloads.id(row)))
                sheet.item("check", "Keep this name", "So it also shows without a connection", null, false, () -> store.keepName(Downloads.id(row)));
            if (app.shelf.mine()) sheet.item("trash", "Remove download", () -> { if (app.shelf != null) app.shelf.drop(java.util.List.of(row)); });
        }
        else if (store.busy(row)) sheet.item("download", "Downloading", "See how far it is", null, false, reader::downloads);
        else if (store.offered(row)) sheet.item("download", "Download", () -> store.start(row, false));
    }

    private View kitChevron() { return reader.kit.chevron(); }

    private void hide(Panel.Builder sheet, String link, String label) {
        if (!reader.proven() || !Topics.feed(reader.destination) || !Library.allowed(link)) return;
        boolean gone = reader.hidden.contains(link);
        sheet.item(gone ? "eye" : "eyeoff", gone ? "Show again" : label,
            () -> { if (gone) reader.updateMarks(reader.hidden, Collections.singleton(link), false, "Back in your feed"); else reader.hide(link, true); });
    }

    private boolean mine(JSONObject row) {
        return !reader.myPath().isEmpty() && ("/@" + row.optString("handle")).equalsIgnoreCase(reader.myPath());
    }

    private void note(JSONObject row) {
        String link = Shelf.link(row), author = row.optString("author", "this person"), target = row.optString("target");
        boolean mine = mine(row);
        Panel.Builder sheet = sheet(mine ? "Your note" : "Note from " + author);
        if (mine) sheet.item("edit", "Edit", () -> app.verifiedVisit(target, "Open the note's menu and choose Edit"));
        sheet.item("copy", "Copy link", () -> copy(link, "Link copied"));
        if (!mine && !row.optString("handle").isEmpty())
            sheet.item("useradd", "See " + author, "Follow from their page", null, false, () -> reader.cards.openPerson(row, null));
        saveLines(sheet, row, link);
        if (mine) {
            sheet.item("pin", "Pin to your profile", () -> app.verifiedVisit(target, "Open the note's menu and choose Pin"));
            sheet.item("heart", "See reactions", () -> new Crowd(reader).open(row, false));
        }
        sheet.item("image", "Save as image", () -> quoteLook(row.optString("text"), author + " · Substack", row.optString("src")));
        if (mine) sheet.item("trash", "Delete", null, null, true, () -> app.verifiedVisit(target, "Open the note's menu and choose Delete"));
        else {
            sheet.item("spark", "Scan for AI text", () -> app.verifiedVisit(target, "Open the note's menu and choose Scan for AI"));
            hide(sheet, link, "Hide this note");
            sheet.item("belloff", "Mute " + author, () -> app.verifiedVisit(target, "Open the note's menu and choose Mute"));
            sheet.item("block", "Block " + author, null, null, true, () -> app.verifiedVisit(target, "Open the note's menu and choose Block"));
            sheet.item("warn", "Report note", null, null, true, () -> app.verifiedVisit(target, "Open the note's menu and choose Report"));
        }
        show(sheet);
    }

    void place(JSONObject row) {
        String target = row.optString("target"), name = row.optString("title", row.optString("author", "Publication"));
        Panel.Builder sheet = sheet(name);
        Publication pub = place(row, "target");
        if (MainActivity.isProfile(target)) {
            sheet.item("user", "Open profile", () -> app.navigate(target));
            sheet.item("copy", "Copy link", () -> copy("https://substack.com" + target, "Link copied"));
        }
        if (pub != null) {
            sheet.item("news", "Open publication", () -> reader.places.open(pub, name, row));
            sheet.item("mail", "Subscribe", () -> app.outside(pub.home + "subscribe"));
            sheet.item("copy", "Copy link", () -> copy(pub.home, "Link copied"));
        }
        sheet.item("mail", "Email, plan and unsubscribe", "Opens Substack's settings", null, false, app::manageSubscriptions);
        show(sheet);
    }

    void chat(JSONObject row) {
        String title = row.optString("title"), target = row.optString("target");
        // Two chats can share a name, so the visit opens this one. Without its address the person has to find it.
        boolean exact = MainActivity.chatThread(target);
        String find = exact ? "Open this chat’s menu and choose " : "Find " + title + ", open its menu and choose ";
        String visit = exact ? target : "/chat";
        show(sheet(title)
            .item("chat", "Open", () -> reader.openAccountRow(row))
            .item("edit", reader.talk.hasDraft(target) ? "Continue your message" : "Write a message", () -> app.writeReply(target))
            .item("belloff", "Mute", () -> app.verifiedVisit(visit, find + "Mute"))
            .item("logout", "Leave", null, null, true, () -> app.verifiedVisit(visit, find + "Leave")));
    }

    void newMessage() { app.verifiedVisit(null, "Choose New message, then the person to write to"); }

    // Sharing

    void share(JSONObject row) {
        String link = Shelf.link(row), target = row.optString("target");
        boolean note = row.optString("kind").equals("note") || row.optString("kind").equals("reply");
        Panel.Builder sheet = sheet(note ? "Share note" : "Share post")
            .item("copy", "Copy link", () -> copy(link, "Link copied"))
            .item("edit", "Quote in a note", "Kept as a draft on this phone", null, false, () -> app.writeNote(link))
            .item("send", "Send as message", "On Substack", null, false,
                () -> app.verifiedVisit(target, "Choose Share, then Send as message"));
        if (note) sheet.item("code", "Copy embed code", "On Substack", null, false,
                () -> app.verifiedVisit(target, "Choose Share, then Embed"))
            .item("image", "Save as image", () -> quoteLook(row.optString("text"), row.optString("author") + " · Substack", row.optString("src")));
        else sheet.item("mail", "Email it", () -> email(row.optString("headline", row.optString("text").split("\n", 2)[0]), link));
        show(sheet.item("share", "Another app", () -> shareUrl(link)));
    }

    private void email(String subject, String link) {
        Intent mail = new Intent(Intent.ACTION_SENDTO, android.net.Uri.parse("mailto:"))
            .putExtra(Intent.EXTRA_SUBJECT, subject).putExtra(Intent.EXTRA_TEXT, link);
        try { app.startActivity(mail); }
        catch (android.content.ActivityNotFoundException none) { reader.notice("This phone has no mail app"); }
    }

    void shareUrl(String link) {
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link);
        app.startActivity(Intent.createChooser(send, "Share"));
    }

    void restack(JSONObject row) {
        String link = Shelf.link(row);
        boolean on = Boolean.TRUE.equals(Reaction.RESTACK.on(row));
        Panel.Builder sheet = sheet(on ? "You restacked this" : "Restack")
            .item("repeat", on ? "Remove restack" : "Restack", "On Substack", null, false, () -> reader.there(Reaction.RESTACK, row));
        sheet.item("edit", "Restack with a note", "Kept as a draft on this phone", null, false, () -> app.writeNote(link));
        sheet.item("user", "See who restacked", () -> new Crowd(reader).open(row, true));
        show(sheet);
    }

    /** The place of the background that is the post's own picture. */
    private static final int PICTURE = 4;

    /** Words as a picture: pick the background and shape, then save. */
    void quoteLook(String words, String source, String picture) {
        if (words.length() > 1200 || words.isBlank()) { reader.notice("Pictures hold up to 1,200 characters. Select a shorter part."); return; }
        Kit kit = reader.kit;
        QuoteImage.Look[] looks = {
            new QuoteImage.Look(0xfff7f1e6, 0xff1e1419, 0xff5e1a14, 1), new QuoteImage.Look(0xff5e1a14, 0xfffbf7ef, 0xffecc6a0, 1),
            new QuoteImage.Look(0xff231a1d, 0xfffbf7ef, 0xffecc6a0, 1), new QuoteImage.Look(0xffffffff, 0xff1e1419, 0xff65585e, 1),
            new QuoteImage.Look(0xff231a1d, 0xfffbf7ef, 0xffecc6a0, 1)};
        String[] names = {"Cream", "Wine", "Night", "Plain", "Picture"}, shapes = {"Square", "Tall", "Wide"};
        float[] ratios = {1, 1.5f, .5625f};
        int[] pick = {0, 0};
        int backs = picture.isEmpty() ? PICTURE : names.length;
        Bitmap[] made = new Bitmap[1], photo = new Bitmap[1];
        boolean[] waits = new boolean[2];
        int[] latest = {0};
        LinearLayout box = kit.column();
        ImageView preview = new ImageView(app);
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        preview.setContentDescription("Picture of the quote");
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, kit.dp(290));
        size.setMargins(kit.dp(20), kit.dp(6), kit.dp(20), kit.dp(10));
        box.addView(preview, size);
        TextView small = kit.note("That's too long for this shape. Try Tall.");
        small.setPadding(kit.dp(20), 0, kit.dp(20), kit.dp(6));
        small.setVisibility(View.GONE);
        LinearLayout choices = kit.column();
        box.addView(small);
        box.addView(choices);
        Runnable[] draw = new Runnable[1];
        Panel sheet = reader.readerDialog().kind(Panel.Kind.SHEET).setTitle("Save as image").setView(box)
            .setNegativeButton("Share", (d, i) -> { if (made[0] != null) app.shareImage(made[0]); })
            .setPositiveButton("Save picture", (d, i) -> { if (made[0] != null) app.exportImage(made[0]); }).create();
        Runnable ready = () -> {
            for (int side : new int[]{Panel.POSITIVE, Panel.NEGATIVE})
                if (sheet.getButton(side) != null) Kit.enable(sheet.getButton(side), made[0] != null);
        };
        draw[0] = () -> {
            choices.removeAllViews();
            View[] colors = new View[backs], forms = new View[shapes.length];
            for (int i = 0; i < backs; i++) {
                // It stands second, so that it is in view with large text too.
                int n = backs < names.length || i == 0 ? i : i == 1 ? PICTURE : i - 1;
                colors[i] = kit.chip(n == PICTURE && waits[0] ? "Loading…" : names[n], pick[0] == n, false, () -> {
                    // The picture is fetched once, when it is first asked for. The background changes when it is here.
                    waits[0] = n == PICTURE && photo[0] == null;
                    if (!waits[0]) pick[0] = n;
                    else if (!waits[1]) {
                        waits[1] = true;
                        reader.artwork.load(picture, 1600, image -> {
                            waits[1] = false;
                            photo[0] = image;
                            if (!sheet.isShowing() || !waits[0]) return;
                            waits[0] = false;
                            if (image == null) reader.notice("The picture couldn't be loaded"); else pick[0] = PICTURE;
                            draw[0].run();
                        });
                    }
                    draw[0].run();
                });
            }
            for (int i = 0; i < shapes.length; i++) { int n = i; forms[i] = kit.chip(shapes[i], pick[1] == i, false, () -> { pick[1] = n; draw[0].run(); }); }
            choices.addView(kit.chips(colors));
            choices.addView(kit.chips(forms));
            // Until the chosen picture is drawn nothing can leave, or the one before it would be sent.
            int turn = ++latest[0];
            made[0] = null;
            ready.run();
            QuoteImage.Look base = looks[pick[0]];
            app.prepareQuote(words, source, new QuoteImage.Look(base.fill(), base.ink(), base.accent(), ratios[pick[1]]), pick[0] == PICTURE ? photo[0] : null, image -> {
                if (!sheet.isShowing() || turn != latest[0]) return;
                // While the background still loads, the earlier one is only shown.
                made[0] = waits[0] ? null : image;
                preview.setImageBitmap(image);
                small.setVisibility(image == null ? View.VISIBLE : View.GONE);
                ready.run();
            });
        };
        reader.contents = sheet;
        sheet.show();
        draw[0].run();
    }

    /** Asks for an address and hands it back once it is one. */
    void askLink(java.util.function.Consumer<String> done) {
        Kit kit = reader.kit;
        android.widget.EditText address = kit.box(reader.field("https://", 2048));
        address.setSingleLine(true);
        address.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        android.widget.LinearLayout box = kit.column();
        box.setPadding(kit.dp(16), kit.dp(4), kit.dp(16), kit.dp(8));
        box.addView(address);
        Panel sheet = reader.readerDialog().kind(Panel.Kind.SHEET).setTitle("Add a link").setView(box)
            .setPositiveButton("Add link", null).setNegativeButton("Cancel", null).show();
        sheet.getButton(Panel.POSITIVE).setOnClickListener(v -> {
            if (Panel.left(v)) return;
            String url = DraftText.address(address.getText().toString());
            if (url == null) { address.setError("Check the address. It starts with https://"); return; }
            sheet.dismiss();
            done.accept(url);
        });
        Keys.open(address, Motion.SHEET);
    }

    // Publications

    void publication(Publication pub, JSONObject about) {
        reader.places.open(pub, about == null ? "" : about.optString("pub"), about == null ? "" : about.optString("logo"));
    }

    // Tabs

    void create(View from) {
        show(sheet("Create").plain().from(from)
            .proved(app, "edit", "Note", "Short, shows in Home", () -> app.writeNote())
            .proved(app, "draft", "Article", "Goes out from your publication", app::writeArticle)
            .proved(app, "video", "Video", null, () -> studio("Video"))
            .proved(app, "podcast", "Podcast episode", null, () -> studio("Podcast episode"))
            .proved(app, "radio", "Go live", null, () -> studio("Go live"))
            .proved(app, "mic", "Recording studio", null, () -> studio("Recording studio")));
    }

    private void studio(String choice) {
        app.verifiedVisit("/", "Substack’s own page. Choose Create, then " + choice + ". It may ask for the camera and microphone. Nothing records until you press record.");
    }

    void feed() {
        String[] names = {"Everything", "Notes only", "Posts only", "Hidden here"}, keys = {"All", "Notes", "Posts", "Hidden here"};
        Panel.Builder sheet = sheet("Show").plain()
            .line(reader.kit.choice("For you", "Picked by Substack", reader.destination.equals("/"), false, () -> home("/")))
            .line(reader.kit.choice("Following", "People and publications you follow", !reader.destination.equals("/"), false, () -> home(Topics.FOLLOWING)))
            .line(reader.kit.eyebrow("From what is loaded"));
        for (int i = 0; i < names.length; i++) {
            int at = i;
            sheet.line(reader.kit.choice(names[i], null, reader.category.equals(keys[i]), false, () -> { Panel.closeAll(); reader.pick(keys[at]); }));
        }
        show(sheet.line(reader.kit.toggle("sort", "Newest first", "Among what is loaded", reader.newest, reader::order)));
    }

    private void home(String route) {
        Panel.closeAll();
        if (!route.equals(reader.destination)) app.navigate(route);
    }

    void inbox() {
        Kit kit = reader.kit;
        boolean unread = reader.category.equals("Unread here"), first = reader.prefs.getBoolean("unreadFirst", false);
        show(sheet("Inbox").plain()
            .line(kit.eyebrow("Show"))
            .line(kit.choice("All posts", null, !unread, false, () -> { Panel.closeAll(); reader.pick("All"); }))
            .line(kit.choice("Unread only", null, unread, false, () -> { Panel.closeAll(); reader.pick("Unread here"); }))
            .line(kit.eyebrow("Order"))
            .line(kit.choice("Newest first", null, !first, false, () -> order(false)))
            .line(kit.choice("Unread first", null, first, false, () -> order(true)))
            .proved(app, "news", "Manage subscriptions", null, () -> {
                if (reader.myPath().isEmpty()) app.manageSubscriptions(); else app.navigate(reader.myPath() + "/reads");
            })
            .proved(app, "check", "Mark all as read", null, reader::markLoadedRead)
            .line(kit.eyebrow("More"))
            .item("archive", "Archived on this phone", () -> reader.pick("Archived here"))
            .proved(app, "queue", "Up next", null, () -> { if (app.shelf != null) app.shelf.queue(); }));
    }

    /** The publications in the loaded part of the inbox. */
    void publications(Runnable changed) {
        java.util.TreeSet<String> names = new java.util.TreeSet<>(java.text.Collator.getInstance());
        for (int i = 0; reader.rows() != null && i < reader.rows().length(); i++) names.add(Reader.source(reader.rows().optJSONObject(i)));
        names.remove("");
        Panel.Builder sheet = sheet("Publication");
        sheet.line(from("Any publication", "", changed));
        for (String name : names) sheet.line(from(name, name, changed));
        show(sheet);
    }

    private View from(String label, String name, Runnable changed) {
        return reader.kit.choice(label, null, reader.onlyFrom.equals(name), false, () -> {
            Panel.closeAll();
            reader.onlyFrom = name;
            changed.run();
        });
    }

    void subscriptions() {
        boolean named = reader.prefs.getBoolean("subscriptionsByName", false);
        show(sheet("Sort by")
            .line(reader.kit.choice("Substack's order", null, !named, false, () -> sort(false)))
            .line(reader.kit.choice("A to Z", null, named, false, () -> sort(true))));
    }

    private void sort(boolean named) {
        Panel.closeAll();
        reader.prefs.edit().putBoolean("subscriptionsByName", named).apply();
        reader.refreshFilter();
    }

    private void order(boolean unreadFirst) {
        Panel.closeAll();
        reader.prefs.edit().putBoolean("unreadFirst", unreadFirst).apply();
        reader.settleRead();
        reader.refreshFilter();
    }

    void story() {
        if (reader.page == null) return;
        JSONObject row = reader.original();
        if (reader.note) { note(row); return; }
        String link = reader.currentLink();
        Publication pub = Publication.from(reader.page.optString("source"));
        Panel.Builder sheet = sheet("This post");
        if (app.shelf != null && app.shelf.mine()) {
            boolean saved = app.shelf.has(link);
            sheet.item("bookmark", saved ? "Remove from saved" : "Save", () -> { if (saved && app.shelf != null) app.shelf.offerRemoval(link); else reader.saveStory(false); })
                .item("folder", saved ? "Change categories" : "Save to a category", () -> reader.saveStory(true));
        }
        sheet.item("link", "Copy link", () -> copy(link, "Link copied"))
            .item("search", "Find in post", reader.story::find)
            .item("list", "Contents", reader.story::contents);
        boolean mine = app.shelf != null && app.shelf.mine(), copied = mine && app.shelf.has(link) && app.shelf.copies.has(link);
        boolean fresh = copied && Copies.allowed(reader.page) && !app.shelf.copies.busy(link), old = copied && app.shelf.copies.unmarked(link);
        if (copied) {
            sheet.item("check", "Kept on this phone", old && !fresh ? "Opens only after Substack confirms your account. Tap to remove the offline copy" : "Tap to remove the offline copy", null, false, () -> {
                if (app.shelf == null || !app.shelf.mine()) return;
                app.shelf.copies.remove(link, gone -> {
                    if (!app.isDestroyed()) reader.notice(gone ? "Offline copy removed" : "The offline copy couldn't be removed. Try again.");
                });
            });
        } else if (mine && Copies.allowed(reader.page) && !app.shelf.copies.busy(link)) sheet.item("download", "Keep offline", reader::keepOffline);
        sheet.item("globe", "Open original page", () -> app.site(null))
            .item("flag", "Report", "On Substack", null, true, () -> app.verifiedVisit(null, "Open the post's menu and choose Report"));
        boolean file = Copies.allowed(reader.page);
        if (fresh || file || pub != null || row.optString("kind").equals("episode")) sheet.line(reader.kit.eyebrow("More"));
        if (fresh) sheet.item("download", "Keep a fresh copy", old
                ? "Your copy is from before the applet noted that a post is open to everyone, so it can't open offline yet. A fresh one can."
                : "Replaces the copy on this phone once the new one is complete", null, false, reader::keepOffline);
        download(sheet, row);
        if (file)
            sheet.item("download", "Save as a file", "A text file you choose where to put", null, false, this::offlineFile);
        if (pub != null) sheet.item("news", row.optString("pub", pub.host), "Publication", kitChevron(), false, () -> publication(pub, row));
        show(sheet);
    }

    private void offlineFile() {
        JSONObject selected = reader.page;
        if (selected == null || reader.note || !reader.article || !Copies.allowed(selected)) return;
        String source = selected.optString("source"), text = selected.optString("offlineText");
        if (!Library.allowed(source) || text.isBlank()) return;
        show(reader.readerDialog().setTitle("Keep a text copy?")
            .setMessage("The file holds the article's visible words and its link. Pictures, sound and comments stay on Substack. The file stays where you put it, even after you sign out or uninstall.")
            .setNegativeButton("Cancel", null).setPositiveButton("Choose folder", (d, i) -> {
                if (reader.page == selected) app.exportArticle(text + "\n\n" + source + "\n");
                else reader.notice("The post changed. Open the menu again.");
            }));
    }

    void noRecording() {
        show(reader.readerDialog().setTitle("No recording for this one")
            .setMessage("Substack has no read-aloud here. Your phone can read it instead.")
            .setNegativeButton("Close", null).setPositiveButton("Read with phone voice", (d, i) -> reader.startVoice()));
    }

    // Profiles

    void profile() {
        String target = "/" + reader.destination.split("/")[1], link = "https://substack.com" + target;
        JSONObject about = reader.page == null ? null : reader.page.optJSONObject("about");
        String name = about == null || about.optString("name").isEmpty() ? target.substring(2) : about.optString("name");
        if (reader.own()) {
            show(sheet("Your profile").item("copy", "Copy link", () -> copy(link, "Link copied"))
                .item("share", "Share", this::shareProfile)
                .item("eye", "See it as others do", () -> app.site(null))
                .item("gear", "Settings", reader.you::settings));
            return;
        }
        Panel.Builder sheet = sheet(name).item("copy", "Copy link", () -> copy(link, "Link copied"))
            .item("share", "Share", this::shareProfile)
            .item("send", "Message", "On Substack", null, false, () -> app.verifiedVisit(null, "Choose Message on this profile"));
        boolean blocked = about != null && about.optBoolean("blocked");
        show(sheet.item("belloff", "Mute " + name, () -> app.verifiedVisit(null, "Open the profile menu and choose Mute"))
            .item("block", (blocked ? "Unblock " : "Block ") + name, null, null, !blocked,
                () -> app.verifiedVisit(null, "Open the profile menu and choose " + (blocked ? "Unblock" : "Block")))
            .item("warn", "Report", null, null, true, () -> app.verifiedVisit(null, "Open the profile menu and choose Report")));
    }

    void shareProfile() {
        String target = "/" + reader.destination.split("/")[1], link = "https://substack.com" + target;
        JSONObject about = reader.page == null ? null : reader.page.optJSONObject("about");
        String name = about == null ? target.substring(2) : about.optString("name", target.substring(2));
        String bio = about == null ? "" : about.optString("bio");
        show(sheet("Share profile").item("copy", "Copy link", () -> copy(link, "Link copied"))
            .item("image", "Save as a card", () -> quoteLook(bio.isBlank() ? name : name + "\n\n" + bio, "substack.com" + target, ""))
            .item("share", "Another app", () -> shareUrl(link)));
    }

    // Text

    void text() {
        Kit kit = reader.kit;
        LinearLayout box = kit.column();
        box.setPadding(kit.dp(20), 0, kit.dp(20), kit.dp(8));
        box.addView(slider("Size", 8, (reader.size - 15) / 2, at -> String.valueOf(15 + at * 2), at -> {
            reader.size = 15 + at * 2;
            reader.prefs.edit().putInt("size", reader.size).apply();
        }));
        box.addView(slider("Line spacing", 2, reader.spacing, at -> String.valueOf(Story.LEADING[at]), at -> {
            reader.spacing = at;
            reader.prefs.edit().putInt("spacing", at).apply();
        }));
        LinearLayout sheet = kit.column();
        sheet.addView(box);
        LinearLayout more = kit.column();
        Runnable[] draw = new Runnable[1];
        draw[0] = () -> {
            more.removeAllViews();
            TextView width = kit.eyebrow("Width");
            width.setPadding(kit.dp(20), kit.dp(10), kit.dp(20), kit.dp(4));
            more.addView(width);
            more.addView(chips(WIDTHS, reader.prefs.getInt("width", 1), at -> {
                reader.prefs.edit().putInt("width", at).apply();
                reader.redraw();
                draw[0].run();
            }));
        };
        draw[0].run();
        sheet.addView(more);
        sheet.addView(kit.toggle("eyeoff", "Hide like and restack counts", "Only in this applet", reader.hideCounts(), on -> {
            reader.prefs.edit().putBoolean("hideCounts", on).apply();
            reader.redraw();
        }));
        sheet.addView(kit.toggle("eye", "Keep the screen on", null, reader.screen.getKeepScreenOn(), on -> {
            reader.screen.setKeepScreenOn(on);
            reader.prefs.edit().putBoolean("keepAwake", on).apply();
        }));
        sheet.addView(kit.line("moon", "Theme", Reader.THEMES[reader.theme], kit.chevron(), this::theme));
        show(sheet("Text").setView(kit.scroll(sheet)));
    }

    LinearLayout slider(String name, int most, int now, java.util.function.IntFunction<String> says, java.util.function.IntConsumer changed) {
        Kit kit = reader.kit;
        LinearLayout box = kit.column(), top = kit.row();
        top.addView(kit.text(name, 15, 500, kit.p.ink), new LinearLayout.LayoutParams(0, -2, 1));
        TextView value = kit.text(says.apply(now), 13, 400, kit.p.muted);
        // The slider reads the value out itself.
        value.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        top.addView(value);
        box.addView(top);
        android.widget.SeekBar bar = new android.widget.SeekBar(app);
        bar.setMax(most);
        bar.setProgress(now);
        bar.setMinimumHeight(kit.dp(48));
        bar.setContentDescription(name);
        if (android.os.Build.VERSION.SDK_INT >= 30) bar.setStateDescription(says.apply(now));
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(kit.p.accent));
        bar.setThumbTintList(android.content.res.ColorStateList.valueOf(kit.p.accent));
        bar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            public void onStartTrackingTouch(android.widget.SeekBar of) { }
            public void onStopTrackingTouch(android.widget.SeekBar of) { }
            public void onProgressChanged(android.widget.SeekBar of, int at, boolean user) {
                value.setText(says.apply(at));
                if (android.os.Build.VERSION.SDK_INT >= 30) bar.setStateDescription(says.apply(at));
                if (!user) return;
                changed.accept(at);
                reader.redraw();
            }
        });
        box.addView(bar, -1, -2);
        return box;
    }

    private View chips(String[] names, int on, java.util.function.IntConsumer pick) {
        View[] chips = new View[names.length];
        for (int i = 0; i < names.length; i++) { int at = i; chips[i] = reader.kit.chip(names[i], on == i, false, () -> pick.accept(at)); }
        return reader.kit.chips(chips);
    }

    /** The filters Substack offers on found posts. The address carries them, so Back returns to the earlier results. */
    private static final String[] TIMES = {"Any time", "Past day", "Past week", "Past month", "Past year"}, CODES = {"", "day", "week", "month", "year"};

    /** What a search for posts is narrowed to: when, and from whom. */
    static String[] narrowed(String route) {
        String time = TIMES[0];
        for (int i = 1; i < CODES.length; i++) if (route.endsWith("&dateRange=" + CODES[i])) time = TIMES[i];
        return new String[]{time, route.contains("&filter=subscribed") ? "Only my subscriptions" : "All publications"};
    }

    void searchFilter() {
        String route = reader.destination, base = route.split("&", 2)[0];
        String[] times = TIMES, codes = CODES;
        int[] at = {0, route.contains("&filter=subscribed") ? 1 : 0};
        for (int i = 1; i < codes.length; i++) if (route.endsWith("&dateRange=" + codes[i])) at[0] = i;
        LinearLayout box = reader.kit.column();
        Runnable[] draw = new Runnable[1];
        draw[0] = () -> {
            box.removeAllViews();
            for (int group = 0; group < 2; group++) {
                int of = group;
                TextView name = reader.kit.eyebrow(group == 0 ? "When" : "From");
                name.setPadding(reader.dp(20), reader.dp(10), reader.dp(20), reader.dp(4));
                box.addView(name);
                java.util.function.IntConsumer pick = i -> { at[of] = i; draw[0].run(); };
                if (group == 0) { box.addView(chips(times, at[0], pick)); continue; }
                String[] from = {"All publications", "Only my subscriptions"};
                for (int i = 0; i < 2; i++) { int one = i; box.addView(reader.kit.choice(from[i], null, at[1] == i, false, () -> pick.accept(one))); }
            }
        };
        draw[0].run();
        show(sheet("Filter posts").setView(box).setPositiveButton("Show posts", (d, i) -> {
            String next = base + (at[1] == 1 ? "&filter=subscribed" : "") + (at[0] > 0 ? "&dateRange=" + codes[at[0]] : "");
            if (!next.equals(route)) app.navigate(next);
        }));
    }

    void theme() {
        show(sheet("Theme").options(Reader.THEMES, reader.theme, (d, i) -> {
            Panel.closeAll();
            reader.prefs.edit().putString("theme", Reader.THEMES[i]).apply();
            reader.palette(Reader.THEMES[i]);
            reader.redraw();
        }));
    }
}
