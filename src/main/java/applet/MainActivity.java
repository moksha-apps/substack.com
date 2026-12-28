package applet;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.FrameLayout;
import android.view.Gravity;
import computer.nirvana.moksha.client.Codec;
import computer.nirvana.moksha.runtime.PagePlace;
import computer.nirvana.moksha.runtime.Submission;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import computer.nirvana.moksha.client.SessionSignal;
import computer.nirvana.moksha.javasdk.Feed;
import computer.nirvana.moksha.javasdk.Item;
import computer.nirvana.moksha.javasdk.Rows;
import computer.nirvana.moksha.javasdk.Session;
import computer.nirvana.moksha.javasdk.Subscription;
import computer.nirvana.moksha.runtime.DebugControls;
import computer.nirvana.moksha.runtime.DesktopPage;
import computer.nirvana.moksha.runtime.SiteOptions;
import computer.nirvana.moksha.runtime.WebsiteSheet;
import java.io.Closeable;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

public final class MainActivity extends ComponentActivity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    final Executor main = handler::post;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private FrameLayout root;
    Reader reader;
    Shelf shelf;
    private String copyOwner, checkedAtLaunch;
    private String pickerOwner, pickerType;
    private boolean includeNotes;
    private android.graphics.Bitmap pickedImage;
    private String pickedArticle;

    void exportArticle(String text) {
        if (observedScope == null || !current(generation) || text.isBlank()) return;
        pickedArticle = text;
        pickLibrary(observedScope,"txt",false);
    }

    void prepareQuote(String value, String source, QuoteImage.Look look, java.util.function.Consumer<android.graphics.Bitmap> result) {
        long ticket = generation;
        if (!current(ticket) || observedScope == null) return;
        CompletableFuture.supplyAsync(() -> QuoteImage.render(this,value,source,look),worker)
            .whenCompleteAsync((image,error) -> {
                if (current(ticket) && observedScope != null) result.accept(error == null ? image : null);
            }, main);
    }

    /** Lends one private copy to the app the person picks. Nothing goes to the gallery. */
    void shareImage(android.graphics.Bitmap image) {
        String owner = observedScope;
        if (owner == null || !current(generation)) return;
        // Each picture gets a file of its own, so an app that opens an earlier one late never finds this one in its place.
        java.io.File folder = shared(), file = new java.io.File(folder, java.util.UUID.randomUUID() + ".png");
        CompletableFuture.supplyAsync(() -> {
            if (!folder.isDirectory() && !folder.mkdirs()) return false;
            dropShares(folder, 86_400_000L);
            boolean whole = false;
            try (var out = new java.io.FileOutputStream(file)) { whole = image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out); }
            catch (java.io.IOException unwritten) { whole = false; }
            if (!whole) file.delete();
            return whole;
        }, worker).whenCompleteAsync((saved, error) -> {
            if (!started || !owner.equals(observedScope)) return;
            if (error != null || !saved) { reader.notice("The picture couldn't be made. Free some space and try again."); return; }
            android.net.Uri uri = androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".shared", file);
            var send = new android.content.Intent(android.content.Intent.ACTION_SEND).setType("image/png")
                .putExtra(android.content.Intent.EXTRA_STREAM, uri).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
            send.setClipData(android.content.ClipData.newRawUri("Quote", uri));
            try { startActivity(android.content.Intent.createChooser(send, "Share picture")); }
            catch (android.content.ActivityNotFoundException none) { reader.notice("No app here can take a picture"); }
        }, main);
    }

    private java.io.File shared() { return new java.io.File(getCacheDir(), "shared"); }

    /** Takes back shared pictures older than this, and the permission to read them. */
    private void dropShares(java.io.File folder, long age) {
        java.io.File[] files = folder.listFiles();
        if (files == null) return;
        long before = System.currentTimeMillis() - age;
        for (java.io.File file : files) {
            if (file.lastModified() > before) continue;
            try { revokeUriPermission(androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".shared", file), android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION); }
            catch (IllegalArgumentException | SecurityException ungranted) { /* Deleting it is enough. */ }
            file.delete();
        }
    }

    void exportImage(android.graphics.Bitmap image) {
        if (observedScope == null || !current(generation)) {
            reader.notice("Files need your account. Sign in or reconnect first.");
            return;
        }
        pickedImage = image;
        pickLibrary(observedScope,"png",false);
    }
    private android.net.Uri pickedFile;
    private final androidx.activity.result.ActivityResultLauncher<android.content.Intent> picker =
        registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(), result -> {
            if (pickerOwner == null) return;
            pickedFile = result.getResultCode() == RESULT_OK && result.getData() != null ? result.getData().getData() : null;
            if (pickedFile == null) { pickerOwner = null; pickedImage = null; pickedArticle = null; }
            else if (shelf != null && this.observedScope != null) finishPicker(shelf,this.observedScope);
        });

    void pickLibrary(String owner, String type, boolean notes) {
        if (!current(generation) || !owner.equals(observedScope)) {
            reader.notice("Files need your account. Sign in or reconnect first.");
            return;
        }
        pickerOwner = owner;
        pickerType = type;
        includeNotes = notes;
        boolean restore = type.equals("restore");
        var intent = new android.content.Intent(restore ? android.content.Intent.ACTION_OPEN_DOCUMENT
            : android.content.Intent.ACTION_CREATE_DOCUMENT).addCategory(android.content.Intent.CATEGORY_OPENABLE)
            .setType(restore ? "*/*" : type.equals("txt") ? "text/plain" : type.equals("png") ? "image/png" : type.equals("csv") ? "text/csv" : type.equals("html") ? "text/html" : "application/octet-stream");
        if (!restore) intent.putExtra(android.content.Intent.EXTRA_TITLE,"Substack." + type);
        try { picker.launch(intent); }
        catch (android.content.ActivityNotFoundException unavailable) {
            pickerOwner = null;
            pickedImage = null;
            pickedArticle = null;
            reader.notice("No file picker available");
        }
    }

    private void finishPicker(Shelf target, String owner) {
        if (pickedFile == null || !target.loaded() || !current(generation)) return;
        long ticket = generation;
        android.net.Uri file = pickedFile;
        String type = pickerType, article = pickedArticle, expected = pickerOwner;
        android.graphics.Bitmap image = pickedImage;
        boolean notes = includeNotes;
        pickedImage = null;
        pickedArticle = null;
        pickedFile = null;
        pickerOwner = null;
        if (!owner.equals(expected)) return;
        session.accountScope("main").whenCompleteAsync((proof, error) -> {
            if (!current(ticket) || shelf != target || !owner.equals(observedScope)) return;
            if (error != null || proof.filter(owner::equals).isEmpty()) { fail(ticket); return; }
            target.transfer(file,type,notes,image,article);
        },main);
    }

    void requestSaves(String owner) {
        if (!owner.equals(observedScope)) return;
        copyOwner = owner;
        if (!path.equals("/inbox/saved")) navigate("/inbox/saved");
        else copySaves();
    }

    private void copySaves() {
        if (copyOwner == null || !copyOwner.equals(observedScope) || !path.equals("/inbox/saved")
                || shelf == null || !shelf.loaded() || reader.rows() == null) return;
        copyOwner = null;
        shelf.copy(reader.rows());
    }

    void libraryReady(Shelf target, String owner, boolean check) {
        if (target != shelf || !owner.equals(observedScope)) return;
        if (savedVisit != null && savedVisit.left()) {
            SavedVisit from = savedVisit;
            savedVisit = null;
            if (from.owner().equals(owner)) target.reopen(from.tag());
        }
        if (pickedFile != null) { finishPicker(target,owner); return; }
        if (!owner.equals(checkedAtLaunch)) {
            if (path.equals("/") && draft != null && !draft.editing() && !commentsBusy && articleDraft == null)
                reader.you.firstUse(owner);
            checkedAtLaunch = owner;
            if (check && path.equals("/")) {
                reader.notice("Check website saves?", "Check", () -> requestSaves(owner));
            }
        }
        copySaves();
    }
    private NoteDraft draft;
    private ArticleDraft articleDraft;
    private Panel articlePicker;
    private String failedDraft;
    private boolean commentsBusy, waitingForComments;
    Player player;
    private String observedScope;
    private boolean ownProfile;
    private String composeOnHome;
    private boolean controlling;
    private final java.util.ArrayDeque<String> queuedControls = new java.util.ArrayDeque<>();
    private int statusFailures;
    private final Runnable refreshPlayer = () -> mediaCommand("status");
    private static final Codec<String> JSON = new Codec<>() {
        public String encode(String value) { return value; }
        public String decode(String value) { return value; }
    };
    private Session session;
    private Closeable signals;
    private Subscription subscription;
    private CompletableFuture<Boolean> visit;
    /** The sign-in page was opened and no account has been proved since. */
    private boolean signing;
    private boolean started, website, disconnected;
    private long generation, delivery;
    private boolean dirty, switching;
    private int recoveryAttempts, proofAttempts;
    private long stableTicket = -1;
    private int slot;
    private String path = "/", epoch, lastOwner;
    private final java.util.LinkedHashMap<String, Integer> limits = new java.util.LinkedHashMap<>();

    private long feedRevision;
    private boolean expanding, retryExpansion;

    void restoreExpansion() {
        if (expanding || retryExpansion) reader.expansion(expanding);
    }

    void showMore() {
        if (expanding || !current(generation) || observedScope == null || isDetail(path)) return;
        int count = limits.getOrDefault(path, 24);
        if (count >= 120 && !retryExpansion) return;
        expanding = true;
        reader.expansion(true);
        if (limits.size() >= 24 && !limits.containsKey(path)) limits.remove(limits.keySet().iterator().next());
        if (!retryExpansion) limits.put(path, count + 24);
        // Keep this proven page and its anchor until the expanded feed arrives.
        // Account invalidation still retires every revision immediately.
        observe(generation, observedScope);
        long request = feedRevision;
        handler.postDelayed(() -> {
            if (expanding && request == feedRevision) {
                expanding = false;
                retryExpansion = true;
                reader.expansion(false);
            }
        }, 8000);
    }
    /** A saved post that was opened from the saved list, so Back can return to that list. */
    record SavedVisit(String owner, String path, String tag, boolean left) {
        SavedVisit leaving() { return new SavedVisit(owner, path, tag, true); }
    }
    SavedVisit savedVisit;

    Changes changes;
    private final java.util.ArrayDeque<String> history = new java.util.ArrayDeque<>();
    private final OnBackPressedCallback back = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() {
            if (player != null && !player.compact) { stopMedia(); return; }
            if (reader.leaveFind()) return;
            if (!history.isEmpty()) {
                String target = history.removeLast(), left = path;
                if (savedVisit != null) savedVisit = savedVisit.path().equals(path) ? savedVisit.leaving() : null;
                reader.arrive(Stage.Move.POP, target, path);
                display(target);
                reader.places.comeBack(left);
            }
            else if (path.startsWith("/inbox/podcasts/")) navigate("/inbox/podcasts");
            else navigate(path.startsWith("/inbox/") ? "/inbox" : "/");
        }
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        DebugControls.install(this);
        var noisy = new android.content.IntentFilter(android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(unplugged, noisy, RECEIVER_NOT_EXPORTED);
        else registerReceiver(unplugged, noisy);
        SharedPreferences prefs = getSharedPreferences("reader", MODE_PRIVATE);
        slot = prefs.getInt("slot", 1);
        String key = "profile-" + slot;
        String profile = prefs.getString(key, null);
        if (profile == null) {
            byte[] bytes = new byte[16];
            new SecureRandom().nextBytes(bytes);
            StringBuilder id = new StringBuilder();
            for (byte b : bytes) id.append(String.format(java.util.Locale.ROOT,"%02x", b & 255));
            profile = id.toString();
        }
        getOnBackPressedDispatcher().addCallback(this, back);
        root = new FrameLayout(this);
        reader = new Reader(this, prefs);
        if (saved != null && saved.getInt("slot") == slot) {
            path = saved.getString("route", "/");
            var routes = saved.getStringArrayList("history");
            if (sensitive(path)) path = "/";
            if (routes != null) for (String route : routes) if (!sensitive(route)) history.addLast(route);
            back.setEnabled(!path.equals("/"));
            reader.destination(path);
            reader.restorePosition(saved, isDetail(path) && !history.isEmpty() ? history.peekLast() : path);
            dirty = true;
        }
        root.addView(reader.screen);
        setContentView(root);
        for (int i = 1; i <= 9; i++) if (prefs.contains("leaving-" + i)) prefs.edit().remove("leaving-" + i).apply();
        worker.execute(() -> dropShares(shared(), 86_400_000L));
        // A removal that was confirmed but not finished goes on before anyone's files are opened.
        for (String owner : Erasure.pending(prefs)) erase(owner, false);
        String handle = profile;
        CompletableFuture.supplyAsync(() -> {
            if (prefs.contains(key)) return true;
            if (prefs.edit().putString(key, handle).commit()) return true;
            prefs.edit().remove(key).commit();
            return false;
        }, worker)
            .whenCompleteAsync((stored, error) -> {
                if (isDestroyed() || switching) return;
                if (error != null || !stored) disconnect();
                else connect(handle);
            }, main);
    }

    private String startupVisit;

    void startVisit(String route) {
        if (!started || disconnected || switching || website) return;
        if (session != null) site(route);
        else {
            startupVisit = route;
            reader.message("Opening Substack…",false);
        }
    }

    private void connect(String profile) {
        new Session.Builder(Bindings.CONFIG, Bindings.MODULE).profile(profile)
            .open(this, worker, fault -> main.execute(this::disconnect))
            .whenCompleteAsync((client, error) -> {
                if (isDestroyed() || disconnected || switching) {
                    if (client != null) client.close();
                } else if (error != null) disconnect();
                else {
                    session = client;
                    root.removeAllViews();
                    signals = client.onSignal(this::signal);
                    client.mount("main", root, reader.screen, reader.paper,
                        new SiteOptions(false, new DesktopPage()), fault -> fail(generation));
                    if (getSharedPreferences("sound", MODE_PRIVATE).getBoolean("quiet-" + slot, false))
                        setQuiet(true);
                    String visit = startupVisit;
                    startupVisit = null;
                    if (visit != null && started) site(visit);
                    else if (started && reader.showingWelcome() && !dirty && path.equals("/"))
                        prove(generation,SystemClock.elapsedRealtime() + 14000);
                    else read(false);
                }
            }, main);
    }

    private void signal(SessionSignal signal) {
        if (session == null) return;
        if (signal instanceof SessionSignal.Website site) {
            website = site.getVisible();
            if (restorePrompt != null) restorePrompt.dismiss();
            if (website) {
                exposedMedia = true;
                out = false;
                outcome = null;
                // Another account could sign in there, so what this one kept stays closed until Substack answers again.
                prefs().edit().putBoolean("suspended-" + slot, true).apply();
            }
            visit = null;
            invalidate();
            if (!website) reload();
            else if (quiet) soundNotice();
        } else if (signal instanceof SessionSignal.Account account) {
            if (epoch != null && (!account.getVerified() || !epoch.equals(account.getEpoch()))) {
                rememberEditor();
                invalidate();
                // A document transition retires the old proof. Reloading here can
                // repeatedly interrupt the replacement document before it settles.
                long ticket = generation;
                reader.message("Checking your account…", false);
                if (++proofAttempts <= 2) {
                    handler.postDelayed(() -> prove(ticket, SystemClock.elapsedRealtime() + 14000), 800);
                } else reader.message("Check your sign-in", true);
            }
            epoch = account.getVerified() ? account.getEpoch() : null;
        }
    }

    private void invalidate() { invalidate(false); }

    /** Retires every request for this page. The page itself leaves the screen too, unless another one follows it. */
    private void invalidate(boolean keep) {
        if (!keep) Snack.clear(this); // Its words and its Undo belong to the account that was open.
        expanding = retryExpansion = false;
        if (restorePrompt != null && !website) restorePrompt.dismiss();
        if (!track.on() || !keep) stopMedia();
        if (articlePicker != null) articlePicker.dismiss();
        articlePicker = null;
        if (articleDraft != null) articleDraft.close();
        articleDraft = null;
        if (draft != null) draft.close();
        draft = null;
        commentsBusy = waitingForComments = false;
        if (shelf != null) shelf.close();
        shelf = null;
        observedScope = null;
        ownProfile = false;
        composeOnHome = null;
        generation++;
        outSince = 0;
        epoch = null;
        if (subscription != null) subscription.close();
        subscription = null;
        if (visit != null) visit.cancel(false);
        visit = null;
        changes = null;
        if (keep) reader.clear(); else reader.wipe();
    }

    private boolean current(long ticket) {
        return ticket == generation && !switching && started && !website && session != null && !isDestroyed();
    }

    private void recoverRoute(long ticket) {
        if (++recoveryAttempts > 2) return;
        handler.postDelayed(() -> {
            if (current(ticket) && (!reader.hasRows() || reader.preview)) read(true);
        }, 1200);
    }

    void link(String url) {
        android.net.Uri uri = android.net.Uri.parse(url);
        if (session == null || !"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null) return;
        if ("substack.com".equals(uri.getEncodedAuthority())) {
            String route = uri.getEncodedPath();
            if (route == null || route.isEmpty()) route = "/";
            // A body link must not bypass the same mark-read warning as the tab.
            String decoded = uri.getPath();
            if (decoded != null) decoded = decoded.replaceAll("/+", "/").toLowerCase(java.util.Locale.ROOT);
            if (decoded != null && decoded.matches("/(?:chat|activity)(?:/.*)?")) {
                String section = decoded.startsWith("/chat") ? "/chat" : "/activity";
                if (decoded.replaceAll("/+$", "").equals(section)) reader.openSection(section);
                else reader.menus.readLink(route + (uri.getEncodedQuery() == null ? "" : "?" + uri.getEncodedQuery()));
                return;
            }
            if (uri.getFragment() != null && samePage(path, route)) {
                if (!reader.story.jumpTo(uri.getFragment())) site(null);
                return;
            }
            if (uri.getEncodedQuery() == null && (isDetail(route) || isProfile(route) || route.equals(Topics.FOLLOWING) || Topics.branch(route))) navigate(route);
            else site(route + (uri.getEncodedQuery() == null ? "" : "?" + uri.getEncodedQuery()));
        } else if (uri.getHost().endsWith(".substack.com") && !uri.getHost().equals("support.substack.com") && Publication.root(url) != null)
            reader.places.open(Publication.root(url), "", "", null);
        else if (uri.getPath() != null && uri.getPath().matches("/p/[a-zA-Z0-9_.-]+")) post(url, uri);
        else outside(url);
    }

    /** A post's own address does not say which reader page holds it, so the publication is asked. */
    private void post(String url, android.net.Uri uri) {
        long ticket = generation;
        boolean[] settled = {false};
        java.util.function.Consumer<String> open = route -> {
            if (settled[0]) return;
            settled[0] = true;
            if (!current(ticket)) return;
            if (route == null) outside(url); else navigate(route);
        };
        handler.postDelayed(() -> open.accept(null), 2500);
        Wire.read("https://" + uri.getHost() + "/api/v1/posts/" + uri.getLastPathSegment(), reply -> {
            JSONObject post = reply.data();
            open.accept(post == null || post.optLong("id") <= 0 || post.optLong("publication_id") <= 0 ? null : "/home/post/p-" + post.optLong("id"));
        });
    }

    /** Opens a page in a session of its own, over the reader. */
    void outside(String url) {
        if (session == null || !url.startsWith("https://")) return;
        if (player != null) stopMedia();
        outsideMedia = true;
        pendingLinks++;
        session.openLink("main", url, reader.outsideSheet())
            .whenCompleteAsync((shown, error) -> {
                pendingLinks--;
                if (!isDestroyed() && (error != null || !Boolean.TRUE.equals(shown)))
                    reader.notice("This browser can’t open a separate session. Check Moksha Settings.");
            }, main);
    }

    static boolean isDetail(String route) {
        return route.matches("/(?:home|inbox)/post/(?:p-)?[0-9]+") || route.matches("/(?:@[-a-zA-Z0-9_.]+|profile/[0-9]+-[-a-zA-Z0-9_]+)/note/c-[0-9]+");
    }

    private static boolean samePage(String expected, String actual) {
        if (expected.equals(actual)) return true;
        if (!isDetail(expected) || !isDetail(actual)) return false;
        String left = expected.substring(expected.lastIndexOf('/') + 1);
        String right = actual.substring(actual.lastIndexOf('/') + 1);
        return left.replaceFirst("^p-", "").equals(right.replaceFirst("^p-", ""));
    }

    static boolean isPodcastList(String route) {
        return route.matches("/inbox/podcasts/(show|see-all)/[a-zA-Z0-9_-]{1,128}");
    }

    static boolean isProfile(String route) {
        return route.matches("/@[-a-zA-Z0-9_.]+(?:/(?:posts|likes|replies|reads))?");
    }

    static boolean sensitive(String target) {
        return "/chat".equals(target) || "/activity".equals(target);
    }

    void openConfirmed(String target) {
        if (!sensitive(target) || !started || switching || website || session == null) return;
        history.clear();
        reader.arrive(direction(target), target, path);
        path = target;
        back.setEnabled(true);
        proofAttempts = recoveryAttempts = 0;
        read(true, true);
    }

    void navigate(String target) {
        if (sensitive(target)) { reader.openSection(target); return; }
        if (isDetail(target) || isProfile(target) || isPodcastList(target) || Topics.branch(target) ||
                (target.startsWith("/search/") && !path.startsWith("/search/"))) {
            boolean tab = isProfile(target) && isProfile(path) && path.split("/")[1].equals(target.split("/")[1])
                || Topics.beside(path, target);
            if (!tab && !target.equals(path) && !sensitive(path)) {
                if (history.size() == 24) history.removeFirst();
                history.addLast(path);
            }
        } else if (!target.startsWith("/search/")) { history.clear(); reader.places.clear(); }
        reader.places.leave(target);
        reader.arrive(direction(target), target, path);
        display(target);
    }

    /** The signed-in account behind this page. Null until the page proves it. */
    String owner() { return observedScope; }

    /** The direction a page comes from: deeper, a neighbouring tab, or simply another place. */
    private Stage.Move direction(String target) {
        if (Topics.beside(path, target)) return Topics.of(path) != Topics.of(target) ? Stage.Move.FADE
            : Topics.tab(target) > Topics.tab(path) ? Stage.Move.NEXT : Stage.Move.PREVIOUS;
        if (isDetail(target) || isProfile(target) && !isProfile(path) || isPodcastList(target) || Topics.branch(target)) return Stage.Move.PUSH;
        int from = Bars.tab(path), to = Bars.tab(target);
        if (from != to) return from < 0 || to < 0 ? Stage.Move.FADE : to > from ? Stage.Move.NEXT : Stage.Move.PREVIOUS;
        java.util.List<String> tabs = java.util.Arrays.asList(target.startsWith("/inbox/podcasts") ? Bars.PODCASTS : Bars.INBOX);
        int left = tabs.indexOf(path), right = tabs.indexOf(target);
        return left < 0 || right < 0 || left == right ? Stage.Move.FADE : right > left ? Stage.Move.NEXT : Stage.Move.PREVIOUS;
    }

    private void display(String target) {
        proofAttempts = recoveryAttempts = 0;
        path = target;
        back.setEnabled(!path.equals("/"));
        read(true);
    }

    void back() { back.handleOnBackPressed(); }
    void reload() { proofAttempts = recoveryAttempts = 0; read(true); }

    private void read(boolean load) { read(load, false); }

    private void read(boolean load, boolean confirmedVisit) {
        dirty |= load;
        if (!started || website || switching || session == null) return;
        // A new load may mark items read. A previous visit never authorizes recovery or replay.
        if (dirty && sensitive(path) && !confirmedVisit) {
            history.clear();
            path = "/";
            back.setEnabled(false);
        }
        String samePageEpoch = dirty ? null : epoch;
        invalidate(true);
        epoch = samePageEpoch;
        long ticket = generation;
        reader.destination(path);
        // Without a connection nothing else can arrive, so a post kept on this phone opens at once.
        // The same goes for one opened from Saved while nobody is signed in.
        boolean kept = path.equals(keptRoute);
        keptRoute = null;
        if ((offline() || out || kept) && isDetail(path) && openKept() && reader.openCopy()) return;
        if (out && path.equals("/")) drawOut();
        else if (path.equals("/") && lastOwner == null) reader.welcome();
        else {
            reader.message("Opening Substack…", false);
            recall(ticket);
        }
        CompletableFuture<Boolean> ready = dirty ? session.loadPath("main", path) : CompletableFuture.completedFuture(true);
        ready.whenCompleteAsync((ok, error) -> {
            if (!current(ticket)) return;
            if (error != null || !ok) fail(ticket);
            else prove(ticket, SystemClock.elapsedRealtime() + 14000);
        }, main);
    }

    private String keptRoute;

    /** Opens the copy on this phone, whatever the connection is like. */
    void readKept(String route) { keptRoute = route; navigate(route); }

    /** Shows the last copy of a page at once, after the same account answers. The live page then replaces it. */
    private void recall(long ticket) {
        JSONObject copy = lastOwner == null ? null : reader.keptPage(path);
        if (copy == null) return;
        String owner = lastOwner;
        session.accountScope("main").whenCompleteAsync((scope, error) -> {
            if (current(ticket) && error == null && scope.filter(owner::equals).isPresent() && reader.page == null
                    && reader.waitingForFirstPage()) reader.preview(copy);
        }, main);
    }

    private void prove(long ticket, long deadline) {
        if (!current(ticket)) return;
        session.accountScope("main").whenCompleteAsync((scope, error) -> {
            if (!current(ticket)) return;
            if (error != null || scope.isEmpty()) {
                if (error != null || offline()) { outSince = 0; unproved(ticket, deadline); }
                else askSignedOut(ticket, deadline);
                return;
            }
            signing = out = false;
            outSince = 0;
            outcome = null;
            stayed(scope.get());
            if (lastOwner != null && !lastOwner.equals(scope.get())) {
                forgetPicks();
                reader.wipe();
                reader.verifyOwner(scope.get());
                failedDraft = null;
                limits.clear();
                history.clear();
                lastOwner = scope.get();
                display("/");
                return;
            }
            lastOwner = scope.get();
            if (!reader.hasRows() && !reader.waitingForFirstPage()) reader.message("Opening Substack…",false);
            session.flushProfile();
            observe(ticket, scope.get());
        }, main);
    }

    /** When this document first said nobody is signed in, or 0. */
    private long outSince;

    /** No account answered. That alone proves nothing, so the page has to say that nobody is signed in and keep saying it. */
    private void askSignedOut(long ticket, long deadline) {
        session.control("main", "accountState", "{}", JSON, "\"signedOut\""::equals).whenCompleteAsync((gone, failure) -> {
            if (!current(ticket)) return;
            if (failure != null || !Boolean.TRUE.equals(gone)) { outSince = 0; unproved(ticket, deadline); return; }
            long now = SystemClock.elapsedRealtime();
            if (outSince == 0) outSince = now;
            // The site can draw its public page for a moment before it fills in the account.
            if (now - outSince >= 4000) signedOut(); else handler.postDelayed(() -> prove(ticket, deadline), 600);
        }, main);
    }

    private void unproved(long ticket, long deadline) {
        if (SystemClock.elapsedRealtime() < deadline) handler.postDelayed(() -> prove(ticket, deadline), 600);
        else if (leaving != null) reader.unsure(leaving.erase());
        else if (out && path.equals("/")) return;
        else if (!openKept() && path.equals("/") && lastOwner == null && !offline()) {
            if (!reader.showingWelcome()) reader.welcome();
        }
        else reader.message(offline() ? "You’re offline. Reconnect to verify your account."
            : signing ? Reader.UNFINISHED : "Sign in again or check the original page", true);
    }

    // An update can arrive as several patches. Never mix revisions while replacing an article.
    private static String assemble(Rows<String> rows, long ticket) {
        if (!rows.getComplete() || rows.getItems().size() != rows.getTotal()) return null;
        StringBuilder text = new StringBuilder();
        String revision = null;
        int index = 0;
        for (Item<String> item : rows.getItems()) {
            String[] part = item.getValue().split(":", 4);
            if (part.length != 4 || !part[0].startsWith(ticket + "-")
                    || !part[1].equals(Integer.toString(rows.getTotal()))
                    || !part[2].equals(Integer.toString(index++))) return null;
            if (revision != null && !revision.equals(part[0])) return null;
            revision = part[0];
            text.append(part[3]);
        }
        return text.toString();
    }

    private void observe(long ticket, String owner) {
        long revision = ++feedRevision;
        if (subscription != null) subscription.close();
        subscription = null;
        Feed<String> source = new Feed<String>("main", "reading", json ->
            new Bindings.Row_reading(json).field_value).field("value").argument("feedKey", ticket + "-" + limits.getOrDefault(path, 24)).privateCache();
        session.observe(source, 0, 16, main, rows -> {
            if (revision != feedRevision || !current(ticket) || rows.getItems().isEmpty()) return;
            CompletableFuture.supplyAsync(() -> {
                String raw = assemble(rows, ticket);
                if (raw == null) return null;
                if (raw.isEmpty()) return new JSONObject();
                try { return new JSONObject(raw); }
                catch (Exception invalid) { return null; }
            }, worker).whenCompleteAsync((page, failure) -> {
                if (revision != feedRevision || !current(ticket)) return;
                if (failure != null) { fail(ticket); return; }
                if (page == null) return;
                long sequence = ++delivery;
                String actual = page.optString("path");
                if (page.optBoolean("unsupported") || (samePage(path, actual) && page.optBoolean("pendingTab"))) {
                    ownProfile = false;
                    reader.artwork.clear();
                    reader.message(page.optBoolean("unsupported") ? "Open this filter on Substack"
                        : "Waiting for this profile tab…", true, true);
                    // A matching tab can arrive later on this subscription. Do not restart navigation.
                    return;
                }
                if (!samePage(path, actual)) {
                    ownProfile = false;
                    reader.artwork.clear();
                    reader.message("Waiting for this page…", true);
                    recoverRoute(ticket);
                    return;
                }
                session.accountScope("main").whenCompleteAsync((scope, error) -> {
                    if (revision != feedRevision || !current(ticket) || sequence != delivery) return;
                    if (error != null || !scope.filter(owner::equals).isPresent()) fail(ticket);
                    else {
                        if (page.optJSONArray("rows") != null && page.optJSONArray("rows").length() > 0)
                            expanding = retryExpansion = false;
                        boolean firstProof = observedScope == null;
                        observedScope = owner;
                        path = actual;
                        ownProfile = page.optBoolean("ownProfile");
                        // Only a verified replacement retires the previous site's players.
                        // An outside sheet can outlive the main document.
                        if (dirty && player == null) exposedMedia = false;
                        dirty = false;
                        reader.verifyOwner(owner);
                        if (reader.hasRows() && page.optJSONArray("rows") != null &&
                                page.optJSONArray("rows").length() == 0 && page.optString("empty").isEmpty()) {
                            // Ignore a brief empty DOM while this same signed-in route is rendering.
                            handler.postDelayed(() -> {
                                if (revision == feedRevision && current(ticket) && sequence == delivery && owner.equals(observedScope))
                                    reader.show(page);
                            }, 450);
                        } else reader.show(page);
                        if (path.equals("/") && draft == null) {
                            draft = new NoteDraft(this, reader, session, owner, main, worker, () -> failedDraft = owner,
                                () -> current(ticket) && owner.equals(observedScope));
                        }
                        if (firstProof) {
                            if (shelf != null) shelf.close();
                            remember(owner);
                            settle(owner);
                            shelf = new Shelf(this,reader,owner,worker);
                            changes = new Changes(this, owner, session, main, worker,
                                () -> current(ticket) && owner.equals(observedScope), new Changes.Listener() {
                                    public void moved(Changes.Kind kind, String key) { reader.moved(kind, key); }
                                    public void refused(Changes.Kind kind, String key, boolean unsure) { reader.refused(kind, key, unsure); }
                                });
                            if (!path.equals("/inbox/saved") || !owner.equals(copyOwner)) copyOwner = null;
                            if (owner.equals(failedDraft)) {
                                failedDraft = null;
                                reader.notice("Previous draft save failed. Check your local draft.");
                            }
                            if (commentActions(owner).contains("pending")) recoverComments(owner, ticket);
                            else resumeEditor(owner, ticket);
                        }
                        copySaves();
                        openEpisode(page,owner);
                        if (reader.hasRows() && stableTicket != ticket) {
                            stableTicket = ticket;
                            handler.postDelayed(() -> {
                                if (revision == feedRevision && current(ticket) && reader.hasRows() && owner.equals(observedScope))
                                    proofAttempts = recoveryAttempts = 0;
                            }, 4000);
                        }
                    }
                }, main);
            }, main);
        }, fault -> { if (revision == feedRevision) fail(ticket); }).whenCompleteAsync((sub, error) -> {
            if (revision != feedRevision || !current(ticket)) { if (sub != null) sub.close(); }
            else if (error != null) fail(ticket);
            else subscription = sub;
        }, main);
        handler.postDelayed(() -> {
            if (revision == feedRevision && current(ticket) && reader.preview) {
                reader.refreshing(false);
                reader.notice("Substack hasn't answered. This is the last copy.", "Retry", this::reload);
            } else if (revision == feedRevision && current(ticket) && !reader.hasRows() && reader.waitingForFirstPage())
                reader.message(sensitive(path) || path.equals("/settings")
                    ? "Open Substack to review this section" : "Still waiting for this page…", true, observedScope != null);
        }, 8000);
    }

    private EpisodeRun episodes;

    /** Plays a list in order. Free and downloaded episodes need no page. */
    void playAll(java.util.List<String> links) {
        if (observedScope != null) track.begin(links);
    }

    /** Plays from Substack's own player on each episode's page. */
    void playPages(java.util.List<String> links) {
        String owner = observedScope;
        long ticket = generation;
        if (track.on()) stopMedia();
        if (owner == null || !current(ticket) || player != null) return;
        EpisodeRun run = new EpisodeRun(owner,links);
        run.pauseAt = sleepAt;
        if (run.count() == 0 || quiet) {
            reader.notice(quiet ? "Restore browser sound first" : "No playable episode links");
            return;
        }
        session.accountScope("main").whenCompleteAsync((proof,error) -> {
            if (!current(ticket) || !owner.equals(observedScope) || player != null || quiet) return;
            if (error != null || proof.filter(owner::equals).isEmpty()) { fail(ticket); return; }
            navigate(run.route());
            waitForEpisode(run);
        },main);
    }

    private void waitForEpisode(EpisodeRun run) {
        episodes = run;
        long ticket = generation;
        handler.postDelayed(() -> {
            if (current(ticket) && episodes == run && player == null) {
                episodes = null;
                reader.notice("Play all stopped. Check this episode.");
            }
        },15000);
    }

    private void openEpisode(JSONObject page, String owner) {
        if (episodes == null || player != null || page.optString("media").isEmpty()) return;
        if (quiet || !"Audio".equals(page.optString("media")) || !episodes.start(owner,path,SystemClock.elapsedRealtime())) {
            episodes = null;
            reader.notice("Play all stopped","Open player",this::playMedia);
            return;
        }
        if (episodes.pauseAt > 0) handler.postDelayed(sleep,Math.max(0,episodes.pauseAt-SystemClock.elapsedRealtime()));
        playMedia();
    }

    void playMedia() {
        if (track.on()) stopMedia();
        if (player != null && player.compact) { togglePlayer(); return; }
        if (!current(generation) || player != null || observedScope == null || !isDetail(path)) return;
        long ticket = generation;
        if (quiet) {
            if (restorePrompt != null && restorePrompt.isShowing()) return;
            restorePrompt = reader.readerDialog().setTitle("Restore browser sound?")
                .setMessage("Other embedded media may still be playing.")
                .setPositiveButton("Restore and open", (dialog, which) -> {
                    if (current(ticket)) setQuiet(false, confirmed -> { if (current(ticket)) playMedia(); });
                }).setNegativeButton("Cancel", null).show();
            return;
        }
        reader.stopVoice();
        exposedMedia = true;
        pauseTicket++;
        Player strip = new Player(reader, null);
        player = strip;
        session.place("main", PagePlace.TOUCH).whenCompleteAsync((placed, error) -> {
            if (!current(ticket) || player != strip) return;
            if (error != null || !Boolean.TRUE.equals(placed)) {
                stopMedia();
                reader.message("Couldn’t open the player. Reload the article or open the website.", true, true);
                return;
            }
            root.addView(strip, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
            mediaCommand(episodes == null ? "status" : "startEpisode");
        }, main);
    }

    // Only the native controls move. The current media element, playback key,
    // timer and queued commands stay with the same mounted page.
    void togglePlayer() {
        Player strip = player;
        long ticket = generation;
        String owner = observedScope;
        String key = resumeKey;
        if (strip == null || !current(ticket) || owner == null || strip.changingSize || key.isEmpty()) return;
        boolean collapse = !strip.compact;
        strip.changingSize = true;
        session.accountScope("main").whenCompleteAsync((scope, error) -> {
            if (!current(ticket) || player != strip) return;
            if (error != null || scope.filter(owner::equals).isEmpty() || !owner.equals(observedScope)) {
                fail(ticket);
                return;
            }
            if (!key.equals(resumeKey)) { strip.changingSize = false; return; }
            session.place("main", collapse ? PagePlace.COVERED : PagePlace.TOUCH).whenCompleteAsync((placed, failure) -> {
                if (!current(ticket) || player != strip) return;
                strip.changingSize = false;
                if (failure != null || !Boolean.TRUE.equals(placed) || !key.equals(resumeKey)) {
                    stopMedia();
                    reader.notice("Couldn’t switch player views","Open player",this::playMedia);
                    return;
                }
                if (strip.getParent() instanceof android.view.ViewGroup host) host.removeView(strip);
                strip.resize(collapse);
                if (!collapse) root.addView(strip, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
            },main);
        },main);
    }

    final Track track = new Track(this);
    private Downloads episodeFiles;

    /** One set of downloads for each account. A download carries on while the pages behind it change. */
    Downloads downloads(String owner) {
        if (episodeFiles == null || !episodeFiles.owner.equals(owner)) {
            if (episodeFiles != null) episodeFiles.close();
            episodeFiles = new Downloads(reader, owner, worker);
        }
        return episodeFiles;
    }

    double rate = 1;
    private long sleepAt;
    int startAt = -1, sleepPick;
    boolean lastEpisode;
    private final Runnable sleep = () -> {
        episodes = null;
        if (player != null) mediaCommand("pause");
    };

    void sleepTimer(int minutes) {
        handler.removeCallbacks(sleep);
        lastEpisode = minutes < 0;
        sleepAt = minutes > 0 ? SystemClock.elapsedRealtime() + minutes * 60000L : 0;
        if (episodes != null) episodes.pauseAt = sleepAt;
        if (minutes > 0) handler.postDelayed(sleep, minutes * 60000L);
        reader.notice(lastEpisode ? "Stops after this episode" : minutes > 0 ? "Pause in " + minutes + " minutes" : "Timer off");
    }

    void speed(double value) {
        rate = value;
        reader.prefs.edit().putFloat("speed", (float) value).apply();
        queuedControls.remove("speed");
        mediaCommand("speed");
    }

    int seekSeconds = -1;
    private String seekKey = "";

    void seekMedia(String key, int seconds) {
        if (player == null || !track.on() && !current(generation) || key.isEmpty() || !key.equals(resumeKey)) return;
        seekKey = key;
        seekSeconds = seconds;
        queuedControls.remove("seek");
        mediaCommand("seek");
    }

    private CompletableFuture<JSONObject> control(String operation) {
        String args = "{\"route\":" + JSONObject.quote(path) + ",\"operation\":" + JSONObject.quote(operation)
            + ",\"key\":" + JSONObject.quote(resumeKey)
            + (operation.equals("speed") ? ",\"rate\":" + rate : "")
            + (operation.equals("seek") ? ",\"seconds\":" + seekSeconds : "") + "}";
        return session.control("main", "playback", args, JSON, value -> {
            try { return new JSONObject(value); }
            catch (Exception invalid) { throw new IllegalArgumentException(); }
        });
    }

    void mediaCommand(String operation) {
        if (track.on()) { track.command(operation); return; }
        if (player == null || !current(generation)) return;
        if (controlling) {
            if (operation.equals("resume")) {
                if (!resumeKey.isEmpty() && !queuedControls.contains("pause") && !queuedControls.contains("resume"))
                    queuedControls.addLast(operation);
                return;
            }
            if (operation.equals("pause")) {
                queuedControls.remove("resume");
                if (!queuedControls.contains("pause")) queuedControls.addFirst(operation);
            } else if (!operation.equals("status") && queuedControls.size() < 12) {
                queuedControls.addLast(operation);
            }
            return;
        }
        Player strip = player;
        long ticket = generation;
        controlling = true;
        handler.removeCallbacks(refreshPlayer);
        session.accountScope("main").whenCompleteAsync((scope, failure) -> {
            if (!current(ticket) || player != strip) return;
            if (failure != null || scope.isEmpty() || !scope.get().equals(observedScope)) {
                stopMedia();
                fail(ticket);
                return;
            }
            if (operation.equals("startEpisode") && (episodes == null || quiet ||
                    episodes.pauseAt > 0 && SystemClock.elapsedRealtime() >= episodes.pauseAt)) {
                stopMedia();
                return;
            }
            boolean seek = operation.equals("seek");
            if (seek) queuedControls.remove("seek");
            String action = seek && !seekKey.equals(resumeKey) ? "status" : operation;
            control(action).whenCompleteAsync((state, error) -> {
                if (!current(ticket) || player != strip) return;
                controlling = false;
                if (error != null || state == null) {
                    queuedControls.remove("resume");
                    if (operation.equals("startEpisode")) {
                        episodes = null;
                        reader.notice("Play all stopped. Check the website player.");
                    } else if (operation.equals("speed") || operation.equals("captions")) {
                        reader.notice("Control unavailable on this player");
                    } else if (seek || operation.equals("rewind") || operation.equals("forward")) {
                        reader.notice("Seek unconfirmed. Check the player.");
                    } else if (!operation.equals("status") || ++statusFailures >= 3) {
                        stopMedia();
                        reader.notice("Player unavailable. Open the original on Substack.");
                        return;
                    }
                } else {
                    statusFailures = 0;
                    reader.recordProgress(observedScope, path, resumeKey, state);
                    EpisodeRun run = episodes;
                    java.util.List<String> rest = java.util.List.of();
                    if (run != null) {
                        EpisodeRun.Status next = run.observe(observedScope,path,state.optString("key"),
                            state.optString("endedKey"),SystemClock.elapsedRealtime());
                        if (next != EpisodeRun.Status.WAIT) episodes = null;
                        if (next == EpisodeRun.Status.NEXT) rest = run.links();
                    }
                    String finished = state.optString("endedKey");
                    if (!finished.isEmpty() && finished.equals(resumeKey) && (run != null || strip.compact)) {
                        if (lastEpisode) stopMedia();
                        else track.begin(rest);
                        return;
                    }
                    if (!resumeKey.equals(state.optString("key"))) {
                        if (strip.compact) {
                            stopMedia();
                            return;
                        }
                        queuedControls.remove("speed");
                        queuedControls.remove("captions");
                        queuedControls.removeIf(op -> op.equals("forward") || op.equals("rewind") || op.equals("seek"));
                        queuedControls.remove("resume");
                    } else if (!state.optBoolean("paused"))
                        queuedControls.remove("resume");
                    boolean fresh = resumeKey.isEmpty() && !state.optString("key").isEmpty();
                    resumeKey = state.optString("key");
                    strip.update(state);
                    // A new episode takes the speed chosen last time.
                    rate = reader.prefs.getFloat("speed", 1);
                    if (fresh && startAt >= 0) {
                        seekKey = resumeKey;
                        seekSeconds = startAt;
                        startAt = -1;
                        queuedControls.addLast("seek");
                    }
                    if (fresh && Math.abs(rate - state.optDouble("rate", 1)) > .01) queuedControls.addLast("speed");
                    // Once the sound plays, the article comes back above a small player.
                    if (strip.started && !strip.settled && !resumeKey.isEmpty()) {
                        strip.settled = true;
                        if (!strip.compact && reader.hearing()) togglePlayer();
                    }
                }
                if (!queuedControls.isEmpty()) mediaCommand(queuedControls.removeFirst());
                else handler.postDelayed(refreshPlayer, 1200);
            }, main);
        }, main);
    }

    String resumeKey = "";
    private int pauseTicket;
    private boolean pauseUnconfirmed;
    private final android.content.BroadcastReceiver unplugged = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context context, android.content.Intent intent) {
            if (android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) {
                interruptAudio();
            }
        }
    };

    private boolean exposedMedia, outsideMedia, quiet, muteConfirmed;
    private int soundTicket, pendingLinks;

    boolean needsSoundRestore() { return quiet; }

    void restoreSound() {
        if (quiet && started && !switching && pendingLinks == 0)
            setQuiet(false, confirmed -> { if (confirmed && pendingLinks == 0) outsideMedia = false; });
    }

    private Panel restorePrompt;

    private void soundNotice() {
        if (website && started && !switching) {
            if (restorePrompt != null && restorePrompt.isShowing()) return;
            restorePrompt = reader.readerDialog()
                .setMessage("Restore browser sound? Embedded media may still be playing.")
                .setNegativeButton("Keep muted", null)
                .setPositiveButton("Restore sound", (dialog, which) -> {
                    if (website && started && !switching && quiet) setQuiet(false);
                }).show();
            return;
        }
        String message = muteConfirmed ? "Browser muted. Use Menu to restore sound."
            : "Sound state unknown. Check the website player and Menu.";
        reader.notice(message);
    }

    private void setQuiet(boolean muted) { setQuiet(muted, null); }

    private void setQuiet(boolean muted, java.util.function.Consumer<Boolean> restored) {
        Session client = session;
        if (client == null) return;
        int ticket = ++soundTicket;
        boolean wasConfirmed = muteConfirmed;
        muteConfirmed = false;
        if (muted) {
            quiet = true;
            getSharedPreferences("sound", MODE_PRIVATE).edit().putBoolean("quiet-" + slot, true).apply();
        }
        client.setAudioMuted("main", muted).whenCompleteAsync((ok, error) -> {
            if (session != client || soundTicket != ticket || isDestroyed()) return;
            if (error == null && Boolean.TRUE.equals(ok)) {
                quiet = muteConfirmed = muted;
            } else if (!muted && !wasConfirmed) {
                // Unsupported WebViews cannot confirm a mute or its removal.
                quiet = false;
                reader.notice("Check sound in the website player.");
            }
            if (!quiet) getSharedPreferences("sound", MODE_PRIVATE).edit().remove("quiet-" + slot).apply();
            if (started && quiet) soundNotice();
            else if (started && restored != null) restored.accept(error == null && Boolean.TRUE.equals(ok));
        }, main);
    }

    private void interruptAudio() {
        episodes = null;
        if (track.on()) { stopMedia(); return; }
        if (session == null || !(exposedMedia || outsideMedia || website || player != null || visit != null)) return;
        setQuiet(true);
        if (player != null) stopMedia();
        else pauseOutput(false);
    }

    private void pauseOutput(boolean hadPlayer) {
        Session client = session;
        if (client == null) return;
        int ticket = ++pauseTicket;
        handler.postDelayed(() -> {
            if (ticket == pauseTicket && session == client) {
                pauseTicket++;
                pauseUnconfirmed = true;
                if (started) showPauseWarning();
            }
        }, 2000);
        pauseAttempt(client, ticket, 0, hadPlayer);
    }

    private void pauseAttempt(Session client, int ticket, int attempt, boolean hadPlayer) {
        if (session != client || ticket != pauseTicket || isDestroyed()) return;
        control("stopLocal").whenCompleteAsync((state, error) -> {
            if (session != client || ticket != pauseTicket || isDestroyed()) return;
            int observed = error == null && state != null ? state.optInt("observed", -1) : -1;
            // Mute covers outside sheets and embedded players. It cannot confirm a pause.
            if (observed == 0 && !hadPlayer && muteConfirmed) {
                pauseTicket++;
                return;
            }
            if (observed > 0 && state.optBoolean("paused")) {
                pauseTicket++;
                pauseUnconfirmed = false;
                return;
            }
            if (attempt < 2) handler.postDelayed(() -> pauseAttempt(client, ticket, attempt + 1, hadPlayer), 180);
        }, main);
    }

    void stopMedia() {
        lastEpisode = false;
        sleepPick = 0;
        sleepAt = 0;
        handler.removeCallbacks(sleep);
        release();
    }

    /** Takes the player down but leaves the sleep timer running, for when another episode follows. */
    void release() {
        episodes = null;
        boolean phone = track.on();
        track.close();
        if (player == null) return;
        player.close();
        handler.removeCallbacks(refreshPlayer);
        reader.saveProgress();
        if (player.getParent() instanceof android.view.ViewGroup host) host.removeView(player);
        player = null;
        resumeKey = "";
        seekKey = "";
        seekSeconds = -1;
        startAt = -1;
        queuedControls.clear();
        statusFailures = 0;
        controlling = false;
        if (session != null && !phone) {
            pauseOutput(true);
            session.place("main", PagePlace.COVERED);
        }
    }

    private SharedPreferences commentActions(String scope) {
        return getSharedPreferences("comments-" + scope, MODE_PRIVATE);
    }

    private void resumeEditor(String owner, long ticket) {
        if (!current(ticket) || owner == null || !owner.equals(observedScope)) return;
        if (draft != null && owner.equals(composeOnHome)) {
            composeOnHome = null;
            editNote();
            return;
        }
        SharedPreferences state = interruption(owner);
        if (state.getBoolean("reply", false)) {
            state.edit().remove("reply").apply();
            reader.notice("Reopen the conversation to continue your private draft.");
        }
        if (state.getBoolean("article", false)) writeArticle(state.getInt("articleIndex", 0));
        else if (draft != null && state.getBoolean("note", false)) {
            draft.edit(null);
            if (draft.editing()) state.edit().remove("note").apply();
        } else if (draft != null) draft.recover();
    }

    private void commentsSettled(boolean resolved) {
        commentsBusy = false;
        resumeEditor(observedScope, generation);
        if (!waitingForComments) return;
        waitingForComments = false;
        if (reader.talk.awaiting()) {
            if (resolved) openComments();
            else reader.talk.unavailable();
        }
    }

    private void recoverComments(String owner, long ticket) {
        SharedPreferences store = commentActions(owner);
        String[] key = store.getString("pending", "").split(",", -1);
        if (commentsBusy) return;
        if (key.length != 4) { commentsSettled(false); return; }
        Submission action = new Submission("main", "openComments", key[0], key[1], key[2], key[3]);
        commentsBusy = true;
        if (store.getBoolean("reviewed", false)) {
            finishComments(action, owner, ticket);
            return;
        }
        session.lookup(action).whenCompleteAsync((receipt, error) -> {
            if (!current(ticket)) return;
            if (error != null || (receipt.isPresent() && "dispatched".equals(receipt.get().getStatus()))) {
                commentsSettled(false);
            } else if (receipt.isEmpty()) {
                store.edit().remove("pending").apply();
                commentsSettled(true);
            } else finishComments(action, owner, ticket);
        }, main);
    }

    private void finishComments(Submission action, String owner, long ticket) {
        SharedPreferences store = commentActions(owner);
        commentsBusy = true;
        CompletableFuture.supplyAsync(() -> store.edit().putBoolean("reviewed", true).commit(), worker)
            .whenCompleteAsync((saved, failure) -> {
                if (!current(ticket)) return;
                if (failure != null || !saved) { commentsSettled(false); return; }
                session.markReviewed(action).whenCompleteAsync((receipt, error) -> {
                    if (!current(ticket)) return;
                    if (error == null) store.edit().remove("pending").remove("reviewed").apply();
                    commentsSettled(error == null);
                }, main);
            }, main);
    }

    void openComments() {
        if (observedScope == null || !current(generation)) return;
        if (commentsBusy) { waitingForComments = true; return; }
        String owner = observedScope, target = path;
        long ticket = generation;
        SharedPreferences store = commentActions(owner);
        if (store.contains("pending")) {
            waitingForComments = true;
            recoverComments(owner, ticket);
            return;
        }
        commentsBusy = true;
        session.actionRevision("main", "openComments", target).whenCompleteAsync((revision, failure) -> {
            if (!current(ticket)) return;
            if (failure != null) { commentsBusy = false; reader.talk.unavailable(); return; }
            String id = java.util.UUID.randomUUID().toString(), attempt = java.util.UUID.randomUUID().toString();
            Submission action = new Submission("main", "openComments", target, id, attempt, revision);
            String key = String.join(",", target, id, attempt, revision);
            CompletableFuture.supplyAsync(() -> store.edit().putString("pending", key).putBoolean("reviewed", false).commit(), worker)
                .whenCompleteAsync((saved, error) -> {
                    if (!current(ticket)) return;
                    if (error != null || !saved || !target.equals(path) || !owner.equals(observedScope)) {
                        commentsBusy = false;
                        reader.talk.unavailable();
                        return;
                    }
                    session.perform(action, "{}", JSON).getOutcome().whenCompleteAsync((receipt, problem) -> {
                        if (!current(ticket)) return;
                        commentsBusy = false;
                        if (problem != null || receipt == null || "dispatched".equals(receipt.getStatus())) {
                            reader.talk.unavailable();
                            return;
                        }
                        if (!"confirmed".equals(receipt.getStatus())) reader.talk.unavailable();
                        if ("cancelled".equals(receipt.getStatus())) recoverComments(owner, ticket);
                        else finishComments(action, owner, ticket);
                    }, main);
                }, main);
        }, main);
    }

    private boolean sameComment(String id, JSONObject selected) {
        JSONObject live = reader.talk.selected(id);
        if (live != null && selected != null && id.equals(selected.optString("id")) &&
                selected.optString("author").equals(live.optString("author")) &&
                selected.optString("text").equals(live.optString("text"))) return true;
        reader.notice("This conversation changed. Check the original.");
        return false;
    }

    void writeReply(String id) {
        long ticket = generation;
        JSONObject selected = reader.talk.selected(id);
        if (selected == null || !current(ticket)) return;
        worker.execute(() -> main.execute(() -> {
            if (current(ticket) && sameComment(id, selected)) withReply(id, null);
        }));
    }

    void reviewReply(String id, Panel editor) { withReply(id, editor); }

    static boolean chatThread(String id) { return id.matches("/chat/(?:thread/)?[0-9]{1,24}"); }
    /** Where the private draft for one reply is kept. */
    static String replyKey(String route, String id) {
        if (chatThread(id)) return id;
        if (noteTarget(id)) return id.substring(id.lastIndexOf('/') + 1) + "-original";
        return route.substring(route.lastIndexOf('/') + 1).replaceFirst("^p-", "") + "-" + id;
    }

    static boolean noteTarget(String id) { return isDetail(id) && id.contains("/note/"); }

    private void withReply(String id, Panel editor) {
        String owner = observedScope;
        String route = path;
        long ticket = generation;
        JSONObject selected = reader.talk.selected(id);
        boolean chat = route.equals("/chat") && chatThread(id);
        boolean nested = noteTarget(route) && noteTarget(id);
        boolean local = isDetail(route) && id.matches("original|comment-[0-9]{1,24}");
        if (selected == null || !(chat || nested || local) || owner == null || !current(ticket)) return;
        session.accountScope("main").whenCompleteAsync((proof, failure) -> {
            if (!current(ticket) || !route.equals(path) || !owner.equals(observedScope)) return;
            if (failure != null || proof.filter(owner::equals).isEmpty()) { fail(ticket); return; }
            if (!sameComment(id, selected)) return;
            if (editor != null) {
                if (!editor.isShowing()) return;
                site(chat || nested ? id : null, "Check the recipient and paste manually. Nothing has been sent.");
            } else {
                reader.talk.compose(id, getSharedPreferences("replies-" + owner, MODE_PRIVATE), replyKey(route, id), worker, () -> failedDraft = owner);
            }
        }, main);
    }

    boolean canOpenProfileDrafts() {
        return ownProfile && isProfile(path) && observedScope != null && current(generation);
    }

    void writeArticle() { writeArticle(-1); }

    private void writeArticle(int index) {
        String owner = observedScope;
        long ticket = generation;
        if (owner == null || !current(ticket)) return;
        // Wait behind any previous editor save before reading its preferences.
        worker.execute(() -> main.execute(() -> {
            if (current(ticket) && owner.equals(observedScope)) openArticleDraft(owner, ticket, index);
        }));
    }

    private void openArticleDraft(String owner, long ticket, int index) {
        session.accountScope("main").whenCompleteAsync((scope, failure) -> {
            if (!current(ticket) || !owner.equals(observedScope)) return;
            if (failure != null || scope.filter(owner::equals).isEmpty()) { fail(ticket); return; }
            if (articlePicker != null || (articleDraft != null && articleDraft.editing())) return;
            if (articleDraft != null && articleDraft.needsRecovery()) {
                reopenArticle();
                return;
            }
            SharedPreferences storage = getSharedPreferences("article-" + owner, MODE_PRIVATE);
            if (index < 0 || index >= ArticleDraft.COUNT) {
                int free = ArticleDraft.free(storage);
                if (free < 0) {
                    reader.notice("All five article drafts are in use. Delete one to start another.");
                    showDrafts(1);
                } else openArticleDraft(owner, ticket, free);
                return;
            }
            if (articleDraft == null || articleDraft.index != index || articleDraft.finished()) {
                articleDraft = new ArticleDraft(this, reader, index, storage, worker, () -> failedDraft = owner,
                    () -> current(ticket) && owner.equals(observedScope));
            }
            articleDraft.show();
            if (articleDraft.editing()) interruption(owner).edit().remove("article").apply();
        }, main);
    }

    /** A closed editor whose last save failed still holds the words. */
    void reopenArticle() {
        String owner = observedScope;
        long ticket = generation;
        if (articleDraft == null || owner == null || !current(ticket)) return;
        DraftText.Article words = articleDraft.unsaved();
        if (words == null) { writeArticle(articleDraft.index); return; }
        articleDraft = new ArticleDraft(this, reader, articleDraft.index, getSharedPreferences("article-" + owner, MODE_PRIVATE),
            worker, () -> failedDraft = owner, () -> current(ticket) && owner.equals(observedScope));
        articleDraft.show();
        articleDraft.recover(words);
    }

    /** Notes and articles that wait on this phone. */
    void showDrafts(int tab) {
        String owner = observedScope;
        long ticket = generation;
        if (owner == null || !current(ticket) || articlePicker != null) return;
        session.accountScope("main").whenCompleteAsync((scope, failure) -> {
            if (!current(ticket) || !owner.equals(observedScope) || articlePicker != null) return;
            if (failure != null || scope.filter(owner::equals).isEmpty()) { fail(ticket); return; }
            Drafts drafts = new Drafts(this, reader, owner, worker, () -> current(ticket) && owner.equals(observedScope));
            Panel page = drafts.open(tab);
            articlePicker = page;
            page.setOnDismissListener(() -> { if (articlePicker == page) articlePicker = null; });
            page.show();
        }, main);
    }

    void openArticle(int index) { writeArticle(index); }

    /** The words are already the working copy when this runs. */
    void openNote() { writeNote(); }

    private String quoted;

    /** Opens the note draft with a quote or link at its end. */
    void writeNote(String words) {
        quoted = words;
        writeNote();
    }

    private void editNote() {
        String add = quoted;
        quoted = null;
        draft.edit(add);
    }

    void writeNote() {
        if (commentsBusy) {
            reader.notice("Checking the previous discussion. Try again shortly.");
        } else if (draft != null) editNote();
        else if (current(generation) && observedScope != null) {
            // The official composer only accepts transfers from Home. Opening
            // this private editor still requires a fresh proof of the same owner.
            String expected = observedScope;
            navigate("/");
            composeOnHome = expected;
        } else reader.notice("Check your sign-in before writing a Note.");
    }

    void verifiedVisit(String target, String hint) { verifiedVisit(target, hint, null); }

    /** Shows the item an unanswered change was for. Only seeing that page lets the next change go. */
    void check(Changes changes) { verifiedVisit(changes.where(), "See if your change is there, then close", changes.look()); }

    private void verifiedVisit(String target, String hint, Runnable shown) {
        String owner = observedScope;
        long ticket = generation;
        if (owner == null || !current(ticket)) return;
        session.accountScope("main").whenCompleteAsync((scope,error) -> {
            if (!current(ticket) || !owner.equals(observedScope)) return;
            if (error != null || scope.filter(owner::equals).isEmpty()) { fail(ticket); return; }
            site(target, hint, shown);
        },main);
    }

    // Signing out, and what stays readable without an account

    private SharedPreferences prefs() { return getSharedPreferences("reader", MODE_PRIVATE); }

    /** The account last proved in this slot. */
    private void remember(String owner) { prefs().edit().putString("keeper-" + slot, owner).remove("suspended-" + slot).apply(); }

    /** Opens saved posts and downloads of the remembered account when Substack can't answer. */
    private boolean openKept() {
        String owner = prefs().getString("keeper-" + slot, "");
        if (shelf == null && !owner.isEmpty() && observedScope == null && !prefs().getBoolean("suspended-" + slot, false)) {
            reader.verifyOwner(owner);
            shelf = new Shelf(this, reader, owner, worker);
        }
        return shelf != null;
    }

    /** The account that asked to sign out, and if its files should go too. It lasts only as long as this window. */
    private record Leaving(String owner, boolean erase) {}
    private Leaving leaving;
    /** Substack said nobody is signed in, and nothing since could have changed that. */
    private boolean out;
    /** What became of the files that were asked to go, or null when nobody asked. */
    private Reader.Left outcome;
    private String erased;

    void signOut(boolean erase) {
        if (observedScope == null) return;
        leaving = new Leaving(observedScope, erase);
        verifiedVisit("/", "Open your profile menu and choose Sign out");
    }

    /** An account is proved, so the one that asked to leave either stayed or was replaced. */
    private void stayed(String owner) {
        Leaving left = leaving;
        leaving = null;
        if (left == null) return;
        if (left.owner().equals(owner)) reader.notice(left.erase() ? "You're still signed in. Nothing was removed." : "You're still signed in");
        else {
            worker.execute(() -> dropShares(shared(), 0));
            if (left.erase()) erase(left.owner(), true);
        }
    }

    private void forgetPicks() {
        pickerOwner = copyOwner = null;
        pickedImage = null;
        pickedArticle = null;
        pickedFile = null;
    }

    /** Substack itself says that nobody is signed in. */
    private void signedOut() {
        Leaving left = leaving;
        boolean unfinished = signing;
        leaving = null;
        signing = false;
        out = true;
        invalidate();
        history.clear();
        back.setEnabled(false);
        path = "/";
        lastOwner = failedDraft = checkedAtLaunch = null;
        savedVisit = null;
        limits.clear();
        forgetPicks();
        reader.forget();
        worker.execute(() -> dropShares(shared(), 0));
        prefs().edit().remove("suspended-" + slot).apply();
        if (left != null && left.erase()) erase(left.owner(), true);
        else {
            if (left != null) outcome = Reader.Left.KEPT;
            if (unfinished) { openKept(); reader.message(Reader.UNFINISHED, true); } else drawOut();
        }
    }

    private void drawOut() {
        if (outcome == null || outcome == Reader.Left.KEPT) {
            if (openKept() || outcome != null) reader.signedOut(Reader.Left.KEPT, null); else reader.welcome();
        } else {
            String owner = erased;
            reader.signedOut(outcome, () -> erase(owner, true));
        }
    }

    /** Removes everything this account kept on the phone, behind any write that is still waiting, and tells what was checked. */
    private void erase(String owner, boolean tell) {
        SharedPreferences prefs = prefs();
        Erasure.ask(prefs, owner);
        for (var kept : prefs.getAll().entrySet())
            if (kept.getKey().startsWith("keeper-") && owner.equals(kept.getValue())) prefs.edit().remove(kept.getKey()).apply();
        if (shelf != null && shelf.owner.equals(owner)) { shelf.close(); shelf = null; }
        if (episodeFiles != null && episodeFiles.owner.equals(owner)) {
            episodeFiles.close();
            episodeFiles = null;
        }
        if (tell && out) {
            erased = owner;
            outcome = Reader.Left.REMOVING;
            drawOut();
        }
        android.content.Context app = getApplicationContext();
        CompletableFuture.supplyAsync(() -> Erasure.run(app, prefs, owner), worker).whenCompleteAsync((clean, failure) -> {
            if (isDestroyed() || !tell) return;
            boolean gone = failure == null && clean;
            if (out && outcome == Reader.Left.REMOVING && owner.equals(erased)) {
                outcome = gone ? Reader.Left.REMOVED : Reader.Left.PARTLY;
                if (path.equals("/") && !website) drawOut();
            } else reader.notice(gone ? "The other account's saved posts, drafts and downloads were removed"
                : "Some files of the other account couldn't be removed. The applet tries again when it next opens.");
        }, main);
    }

    /** The account is back. What is kept from now on is safe from a removal that never finished. */
    private void settle(String owner) {
        SharedPreferences prefs = prefs();
        if (!Erasure.pending(prefs).contains(owner)) return;
        CompletableFuture.supplyAsync(() -> {
            boolean left = Erasure.pending(prefs).contains(owner) && !Erasure.run(getApplicationContext(), prefs, owner);
            Erasure.drop(prefs, owner);
            return left;
        }, worker).whenCompleteAsync((left, failure) -> {
            if (!isDestroyed() && (failure != null || left)) reader.notice("Some files you asked to remove are still on this phone");
        }, main);
    }

    /** Looks at the files behind the page, and answers only while the same account's files are open. */
    void savedBytes(java.util.function.Consumer<Long> done) {
        Shelf open = shelf;
        if (open == null) { done.accept(0L); return; }
        java.io.File list = new java.io.File(getNoBackupFilesDir(), "shelf-" + open.owner);
        CompletableFuture.supplyAsync(() -> list.length() + open.copies.bytes(), worker)
            .whenCompleteAsync((size, failure) -> { if (shelf == open) done.accept(failure == null ? size : 0L); }, main);
    }

    void manageSubscriptions() {
        verifiedVisit("/settings","Choose Subscriptions, then the publication to review its plan and email settings");
    }

    void openAccountLink(String target, String title) {
        long ticket = generation;
        String owner = observedScope;
        if (owner == null || !current(ticket)) return;
        session.accountScope("main").whenCompleteAsync((scope, error) -> {
            if (!current(ticket) || !owner.equals(observedScope)) return;
            if (error != null || scope.filter(owner::equals).isEmpty()) { fail(ticket); return; }
            if (path.equals("/activity") && (isDetail(target) || isProfile(target))) {
                navigate(target);
                return;
            }
            if (path.equals("/chat") && chatThread(target)) {
                site(target,"Check the conversation before sending. Use its menu for attachments and alerts when available.");
                return;
            }
            if (!path.equals("/settings")) return;
            String args = "{\"title\":" + JSONObject.quote(title) + "}";
            session.control("main", "revealSetting", args, JSON, "true"::equals)
                .whenCompleteAsync((found, failure) -> {
                    if (!current(ticket) || !owner.equals(observedScope)) return;
                    if (failure != null || !Boolean.TRUE.equals(found)) { reload(); return; }
                    site(null);
                }, main);
        }, main);
    }

    void checkSite(java.util.function.Consumer<String> report) {
        long ticket = generation;
        String route = path;
        if (offline()) { report.accept("You’re offline. Reconnect before checking this page."); return; }
        if (!current(ticket)) { report.accept("The browser isn’t ready. Reconnect and try again."); return; }
        String args = "{\"route\":" + JSONObject.quote(route) + "}";
        CompletableFuture<String> result = new CompletableFuture<>();
        Runnable timeout = () -> result.complete("Checking took too long. Try again after the page loads.");
        handler.postDelayed(timeout, 8000);
        session.control("main", "checkSite", args, JSON, raw -> {
            try { return new JSONObject(raw).optString("status"); }
            catch (Exception malformed) { return ""; }
        }).whenCompleteAsync((status, failure) -> {
            handler.removeCallbacks(timeout);
            result.complete(switch (failure != null || status == null ? "" : status) {
                case "readable" -> "The reader recognizes content on this page.";
                case "partial" -> "The reader recognizes this page but can show only part of it.";
                case "empty" -> "The reader recognizes this page. Substack reports an empty list.";
                case "unsupported" -> "The reader doesn’t support this filter. Open it on Substack.";
                case "account" -> "Couldn’t verify your account. Check your sign-in on Substack.";
                case "loading" -> "This page is still loading. Try again when it finishes.";
                case "moved" -> "Substack is showing a different page. Reopen the section and try again.";
                case "unrecognized" -> "The reader couldn’t identify items on this page. The layout may have changed. Check the original on Substack.";
                case "unknown" -> "No readable items yet. This page may be empty or still loading.";
                default -> "Couldn’t check this page. Try again or open it on Substack.";
            });
        }, main);
        result.thenAccept(message -> {
            if (current(ticket) && route.equals(path)) report.accept(message);
        });
    }

    boolean offline() {
        var network = getSystemService(android.net.ConnectivityManager.class);
        return network != null && network.getActiveNetwork() == null;
    }

    void site(String target) {
        site(target, "Close to return to your reader");
    }

    void site(String target, String detail) { site(target, detail, null); }

    private void site(String target, String detail, Runnable shown) {
        if (session == null || website) return;
        signing = "/sign-in".equals(target);
        invalidate();
        long ticket = generation;
        reader.message("Opening Substack…", false);
        dirty = true;
        CompletableFuture<Boolean> ready = target == null ? CompletableFuture.completedFuture(true)
            : session.loadPath("main", target);
        ready.whenCompleteAsync((ok, failure) -> {
            if (!current(ticket)) return;
            if (failure != null || !ok) { fail(ticket); return; }
            visit = session.showWebsite("main", new WebsiteSheet("Substack", detail, reader.paper, reader.accent));
            visit.whenCompleteAsync((opened, error) -> {
                if (error == null && opened && shown != null) shown.run();
                if (current(ticket) && (error != null || !opened)) read(true);
            }, main);
        }, main);
    }

    /** The account the reader came from, or 0 when this one was never switched to. */
    int cameFrom() {
        int from = prefs().getInt("from", 0);
        return from == slot ? 0 : from;
    }

    void switchAccount(int slot) {
        invalidate();
        if (episodeFiles != null) episodeFiles.close();
        switching = true;
        int previous = this.slot;
        CompletableFuture.supplyAsync(() -> {
            SharedPreferences prefs = getSharedPreferences("reader", MODE_PRIVATE);
            if (prefs.edit().putInt("slot", slot).putInt("from", previous).commit()) return true;
            prefs.edit().putInt("slot", previous).commit();
            return false;
        }, worker)
            .whenCompleteAsync((ok, error) -> {
                if (isDestroyed()) return;
                if (error != null || !ok) { switching = false; disconnect(); }
                else recreate();
            }, main);
    }

    private void fail(long ticket) {
        if (!current(ticket)) return;
        rememberEditor();
        invalidate();
        if (leaving != null) { reader.unsure(leaving.erase()); return; }
        if (offline()) openKept();
        reader.message(offline() ? "You’re offline. Check your connection." : "Couldn’t read this page. Check the original on Substack.", true);
    }

    private void disconnect() {
        if (isDestroyed() || disconnected || switching) return;
        rememberEditor();
        disconnected = true;
        close();
        if (reader.screen.getParent() instanceof android.view.ViewGroup parent) parent.removeView(reader.screen);
        root.removeAllViews();
        root.addView(reader.screen);
        reader.reconnect();
    }

    private void close() {
        invalidate();
        if (episodeFiles != null) episodeFiles.close();
        try { if (signals != null) signals.close(); } catch (IOException ignored) { }
        signals = null;
        if (session != null) session.close();
        session = null;
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (switching) return;
        out.putInt("slot", slot);
        if (sensitive(path) || path.startsWith("/search/") || history.stream().anyMatch(route -> route.startsWith("/search/"))) return;
        out.putString("route", path);
        out.putStringArrayList("history", new java.util.ArrayList<>(history));
        reader.savePosition(out);
    }

    private void showPauseWarning() {
        pauseUnconfirmed = false;
        reader.notice("Check playback on Substack. Pause was not confirmed.");
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration config) {
        super.onConfigurationChanged(config);
        if (reader != null && reader.refreshMetrics() && player != null) {
            player.refreshMetrics();
        }
    }

    @Override protected void onStart() {
        super.onStart();
        started = true;
        if (quiet) soundNotice();
        else if (pauseUnconfirmed) showPauseWarning();
        read(false);
    }
    private SharedPreferences interruption(String owner) {
        return getSharedPreferences("editor-interruption-" + owner, MODE_PRIVATE);
    }

    private void rememberEditor() {
        // A stopped window can lose account proof before the activity receives onStop.
        // Store only the editor kind. The draft itself remains in the owner's existing store.
        if (!switching && !website && observedScope != null) {
            boolean article = articleDraft != null && articleDraft.editing();
            boolean note = draft != null && draft.editing();
            boolean reply = reader.talk.editing();
            if (article || note || reply) interruption(observedScope).edit().putBoolean("reply", reply)
                .putBoolean("article", article).putInt("articleIndex", article ? articleDraft.index : 0).putBoolean("note", note).apply();
        }
    }

    @Override protected void onPause() {
        rememberEditor();
        super.onPause();
    }

    @Override protected void onResume() {
        super.onResume();
        // A brief interruption may have left the editor open.
        if (observedScope != null && (reader.talk.editing() || (articleDraft != null && articleDraft.editing()) ||
                (draft != null && draft.editing()))) {
            interruption(observedScope).edit().remove("article").remove("note").remove("reply").apply();
        }
    }

    @Override protected void onStop() {
        started = false;
        startupVisit = null;
        if (restorePrompt != null) restorePrompt.dismiss();
        interruptAudio();
        invalidate();
        super.onStop();
    }
    @Override protected void onDestroy() {
        unregisterReceiver(unplugged);
        close();
        handler.removeCallbacksAndMessages(null);
        reader.artwork.close();
        worker.shutdown(); // Let queued draft writes finish after the activity closes.
        super.onDestroy();
    }
}
