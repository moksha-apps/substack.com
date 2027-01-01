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
import computer.nirvana.moksha.javasdk.LatestRead;
import computer.nirvana.moksha.javasdk.Rows;
import computer.nirvana.moksha.javasdk.Session;
import computer.nirvana.moksha.javasdk.Subscription;
import computer.nirvana.moksha.runtime.DebugControls;
import computer.nirvana.moksha.runtime.DesktopPage;
import computer.nirvana.moksha.runtime.SiteOptions;
import computer.nirvana.moksha.runtime.WebsiteSheet;
import java.io.Closeable;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

public final class MainActivity extends ComponentActivity {
    final Handler handler = new Handler(Looper.getMainLooper());
    final Executor main = handler::post;
    /** One line for every window, so a write or a removal of a closed one ends before the next begins. */
    private static final ExecutorService worker = Executors.newSingleThreadExecutor();
    final Likes likes = new Likes(this, worker);
    FrameLayout root;
    Reader reader;
    Shelf shelf;
    private String copyOwner, checkedAtLaunch;
    private String pickerOwner, pickerType;
    private boolean includeNotes;
    private android.graphics.Bitmap pickedImage;
    /** Who waits to hear whether the picture was written. */
    private java.util.function.Consumer<Boolean> pickedAnswer;
    private String pickedArticle;

    void exportArticle(String text) {
        if (observedScope == null || !current(generation) || text.isBlank()) return;
        pickedArticle = text;
        pickLibrary(observedScope,"txt",false);
    }

    void prepareQuote(String value, String source, QuoteImage.Who who, QuoteImage.Look look, android.graphics.Bitmap photo,
            java.util.function.Consumer<android.graphics.Bitmap> result) {
        long ticket = generation;
        if (!current(ticket) || observedScope == null) return;
        CompletableFuture.supplyAsync(() -> QuoteImage.render(this,value,source,who,look,photo),worker)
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

    /**
     * Puts a picture into the phone's Pictures. An app may add its own there without a permission since Android 10.
     * Before that the person picks the place. The answer says whether the picture is there.
     */
    void keepImage(android.graphics.Bitmap image, java.util.function.Consumer<Boolean> done) {
        String owner = observedScope;
        if (android.os.Build.VERSION.SDK_INT < 29 || owner == null || !current(generation)) {
            exportImage(image, done);
            return;
        }
        android.content.ContentResolver files = getContentResolver();
        CompletableFuture.supplyAsync(() -> {
            var about = new android.content.ContentValues();
            about.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, "Substack " + java.time.LocalDateTime.now()
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm.ss", java.util.Locale.ROOT)) + ".png");
            about.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "image/png");
            about.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_PICTURES);
            about.put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1);
            android.net.Uri file = files.insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, about);
            if (file == null) return false;
            boolean there = false;
            try {
                boolean whole;
                try (var out = files.openOutputStream(file)) {
                    whole = out != null && image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out);
                }
                about.clear();
                about.put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0);
                there = whole && files.update(file, about, null, null) == 1;
            } catch (java.io.IOException | RuntimeException unwritten) { /* The answer says so. */ }
            finally {
                // Nobody else sees it until it is whole, so whatever went wrong, half a picture goes again.
                if (!there) try { files.delete(file, null, null); } catch (RuntimeException unreachable) { /* The phone drops it later. */ }
            }
            return there;
        }, worker).whenCompleteAsync((saved, error) -> {
            boolean kept = error == null && saved;
            done.accept(kept);
            if (started && owner.equals(observedScope))
                reader.notice(kept ? "Saved to Pictures" : "The picture couldn't be saved. Free some space and try again.");
        }, main);
    }

    /** The person picks the place. The answer comes when the picture is written or isn't going to be. */
    void exportImage(android.graphics.Bitmap image, java.util.function.Consumer<Boolean> done) {
        if (observedScope == null || !current(generation)) {
            reader.notice("Files need your account. Sign in or reconnect first.");
            done.accept(false);
            return;
        }
        unpicked();
        pickedImage = image;
        pickedAnswer = done;
        pickLibrary(observedScope,"png",false);
    }

    /** No picture is on its way to a file any more, and whoever asked hears it. */
    private void unpicked() {
        var asked = pickedAnswer;
        pickedAnswer = null;
        pickedImage = null;
        if (asked != null) asked.accept(false);
    }

    private android.net.Uri pickedFile;
    private final androidx.activity.result.ActivityResultLauncher<android.content.Intent> picker =
        registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult(), result -> {
            if (pickerOwner == null) return;
            pickedFile = result.getResultCode() == RESULT_OK && result.getData() != null ? result.getData().getData() : null;
            if (pickedFile == null) { pickerOwner = null; pickedArticle = null; unpicked(); }
            else if (shelf != null && this.observedScope != null) finishPicker(shelf,this.observedScope);
        });

    /** The draft that waits for a picture: the article's number or -1 for the note, the draft's and the request's own names, and the owner. */
    private String picking;
    private final androidx.activity.result.ActivityResultLauncher<androidx.activity.result.PickVisualMediaRequest> photos =
        registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia(), this::picked);

    /** The person's own picker shows one picture to the applet. It needs no access to the others. */
    void pickPhoto(int article, String draft) {
        if (observedScope == null || !current(generation)) return;
        picking = article + ":" + draft + ":" + observedScope;
        try {
            photos.launch(new androidx.activity.result.PickVisualMediaRequest.Builder()
                .setMediaType(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE).build());
        } catch (android.content.ActivityNotFoundException unavailable) {
            picking = null;
            reader.notice("This phone has no picture picker.");
        }
    }

    /** The picker covers the applet, so the editor may be closed by now. The picture waits with its draft until it opens again. */
    private void picked(android.net.Uri from) {
        String target = picking;
        picking = null;
        if (from == null || target == null) return;
        String[] parts = target.split(":", 3), asked = parts.length == 3 ? parts[1].split("/", 2) : new String[0];
        if (asked.length != 2) { reader.notice("Choose the picture again in your draft."); return; }
        int article = Integer.parseInt(parts[0]);
        String owner = parts[2], prefix = article < 0 ? "" : ArticleDraft.prefix(article);
        worker.execute(() -> {
            SharedPreferences drafts = article < 0 ? NoteDraft.storage(this, owner) : Prefs.of(this, "article-" + owner);
            boolean there = !Erasure.closed(owner) && Picks.awaits(drafts, prefix, asked[0], asked[1]);
            String id = there ? Pictures.take(getApplicationContext(), owner, from) : null;
            // Another request can come while the picture is copied, so the draft is asked again. Only this thread writes here.
            boolean kept = id != null && Picks.awaits(drafts, prefix, asked[0], asked[1]) && Picks.deliver(drafts, prefix, id);
            main.execute(() -> {
                if (isDestroyed()) return;
                if (!there) { if (owner.equals(observedScope)) reader.notice("That draft was put away or asked for another picture, so this one wasn’t added."); }
                else if (!kept) reader.notice("That picture couldn’t be opened.");
                else if (!owner.equals(observedScope)) return;
                else if (article < 0 && draft != null) draft.picked();
                else if (article >= 0 && articleDraft != null && articleDraft.index == article) articleDraft.picked();
            });
        });
    }

    /** Drops pictures no draft uses any more. After a deletion they go at once. */
    void sweepPictures(boolean deleted) {
        String owner = observedScope;
        if (owner != null) worker.execute(() -> {
            if (!Erasure.closed(owner)) Pictures.sweep(getApplicationContext(), owner, deleted ? 0 : 3_600_000L);
        });
    }

    /** An editor or the list of drafts has closed. Its last save goes first, then they are counted. */
    void draftsClosed() {
        sweepPictures(false);
        worker.execute(() -> main.execute(reader::countDrafts));
    }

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
            pickedArticle = null;
            unpicked();
            reader.notice("No file picker available");
        }
    }

    private void finishPicker(Shelf target, String owner) {
        if (pickedFile == null || !target.loaded() || !current(generation)) return;
        long ticket = generation;
        android.net.Uri file = pickedFile;
        String type = pickerType, article = pickedArticle, expected = pickerOwner;
        android.graphics.Bitmap image = pickedImage;
        java.util.function.Consumer<Boolean> done = pickedAnswer == null ? written -> { } : pickedAnswer;
        boolean notes = includeNotes;
        pickedImage = null;
        pickedAnswer = null;
        pickedArticle = null;
        pickedFile = null;
        pickerOwner = null;
        if (!owner.equals(expected)) { done.accept(false); return; }
        session.accountScope("main").whenCompleteAsync((proof, error) -> {
            if (!current(ticket) || shelf != target || !owner.equals(observedScope)) { done.accept(false); return; }
            if (error != null || proof.filter(owner::equals).isEmpty()) { done.accept(false); fail(ticket); return; }
            target.transfer(file,type,notes,image,article,done);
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
        if (due != null) {
            Away from = due;
            due = null;
            if (from.owner().equals(owner)) reader.you.again(from.settings()).run();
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
    Playback playback;
    private String observedScope;
    /** Counts the first answers that proved the account here. */
    private long proofs;
    private boolean ownProfile;
    private String composeOnHome;
    static final Codec<String> JSON = new Codec<>() {
        public String encode(String value) { return value; }
        public String decode(String value) { return value; }
    };
    Session session;
    private Closeable signals;
    private Subscription subscription;
    CompletableFuture<Boolean> visit;
    /** The sign-in page was opened and no account has been proved since. */
    private boolean signing;
    boolean started, website, switching;
    private boolean disconnected, dirty;
    long generation;
    private long delivery;
    private int recoveryAttempts, proofAttempts;
    /** Which wait for four calm seconds counts, and the list and the proof of the account it is for. */
    private long calm, calmRevision = -1, calmProof;

    /** Four seconds with the right page's rows give the automatic retries back. Further answers don't put that off. */
    private void calmly(long ticket, long revision, String owner) {
        if (calmRevision == revision && calmProof == proofs) return;
        long mine = ++calm;
        calmRevision = revision;
        calmProof = proofs;
        handler.postDelayed(() -> {
            if (mine == calm && revision == feedRevision && current(ticket) && reader.hasRows() && owner.equals(observedScope))
                proofAttempts = recoveryAttempts = 0;
        }, 4000);
    }

    /** The page or its proof is gone, so the four seconds start again with the next rows. */
    private void unsettle() {
        calm++;
        calmRevision = -1;
    }
    int slot;
    String path = "/";
    private String epoch, lastOwner;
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

    /** A profile page that was opened from You or from Settings, and how deep it is. Back from there shows them again. */
    private record Away(String owner, String profile, int depth, boolean settings) { }
    private Away away;

    /** Opens a profile page from You or Settings. */
    void visit(String profile, boolean settings) {
        String owner = observedScope;
        navigate(profile);
        away = owner == null || !isProfile(path) ? null : new Away(owner, path.split("/")[1], history.size(), settings);
    }

    /** What Back shows over the page below, if this page was opened from You. It is drawn while the account is still proved. */
    private Runnable over() {
        if (away == null || !isProfile(path) || history.size() != away.depth || !away.profile.equals(path.split("/")[1])) return null;
        Away from = away;
        away = null;
        if (from.owner.equals(observedScope)) return reader.you.again(from.settings);
        return observedScope == null ? () -> due = from : null;
    }

    /** The same, waiting for an account to be proved. */
    private Away due;

    private final java.util.ArrayDeque<String> history = new java.util.ArrayDeque<>();
    /** Whether a page lies behind this one. */
    private boolean deeper;

    private void way(boolean open) {
        deeper = open;
        way();
    }

    /** Back is also there to end a Play that is still being prepared, on Home too. */
    void way() { back.setEnabled(deeper || postLink != null || playback != null && playback.pending()); }

    /** The page that was open when a swipe for Back began, or -1. */
    private long swiped = -1;

    /** A swipe for Back began on this page, or was given up again. A panel gets the first word on its own. */
    void swiping(boolean on) { swiped = on ? generation : -1; }

    private final OnBackPressedCallback back = new OnBackPressedCallback(false) {
        @Override public void handleOnBackStarted(androidx.activity.BackEventCompat event) { swiping(true); }
        @Override public void handleOnBackCancelled() { swiping(false); }
        @Override public void handleOnBackPressed() {
            boolean stray = swiped >= 0 && (swiped != generation || Panel.up());
            swiped = -1;
            if (stray) return; // It began before the proof ended, or before a panel came in front.
            if (postLink != null) { cancelPostLink(); return; }
            if (!deeper && !playback.pending()) { // Home had only a Play to end, and that is over.
                way();
                getOnBackPressedDispatcher().onBackPressed();
                return;
            }
            if (playback.player != null && !playback.player.compact) { playback.stop(); return; }
            if (playback.giveUp()) return;
            if (reader.leaveFind()) return;
            due = null;
            Runnable over = over();
            if (!history.isEmpty()) {
                String target = history.removeLast(), left = path;
                if (savedVisit != null) savedVisit = savedVisit.path().equals(path) ? savedVisit.leaving() : null;
                reader.arrive(Stage.Move.POP, target, path);
                display(target);
                reader.places.comeBack(left);
                reader.topics.comeBack(left, target);
            }
            else if (path.startsWith("/inbox/podcasts/")) navigate("/inbox/podcasts");
            // Podcasts is a tab of its own, though its address lies below Inbox. Every tab goes back to Home.
            else navigate(path.startsWith("/inbox/") && !path.equals("/inbox/podcasts") ? "/inbox" : "/");
            if (over != null) over.run();
        }
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (saved != null) picking = saved.getString("picking");
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        DebugControls.install(this);
        SharedPreferences prefs = prefs();
        slot = Accounts.selected(this, prefs);
        getOnBackPressedDispatcher().addCallback(this, back);
        root = new Panel.Host(this);
        reader = new Reader(this, prefs);
        playback = new Playback(this, reader);
        if (slot == 0) {
            // No account is open, so nothing below may read, write or connect.
            switching = true;
            setup = Accounts.untouched(this, prefs);
            if (setup) reader.welcome();
            setContentView(root);
            root.addView(setup ? reader.screen : Accounts.chooser(this, reader, prefs));
            Halt.on(this, reader.kit, playback::stops);
            return;
        }
        String profile = prefs.getString("profile-" + slot, "");
        if (saved != null && saved.getInt("slot") == slot) {
            String before = saved.getString("route");
            var routes = saved.getStringArrayList("history");
            // A visit that was cut short can't say who is signed in now, so only Home is safe to ask for.
            if (returnable(before) && !prefs.contains("visiting-" + slot)) {
                path = before;
                if (routes != null) for (String route : routes) if (returnable(route)) history.addLast(route);
                // Opening a post can mark it read, so that waits for the person. The list it came from opens instead.
                if (isDetail(path)) {
                    reopen = path;
                    reopenFor = saved.getString("owner", "");
                    while (isDetail(path)) path = history.isEmpty() ? "/" : history.removeLast();
                }
            }
            way(!path.equals("/") || !history.isEmpty());
            reader.destination(path);
            if (path.equals(before) || !reopen.isEmpty()) reader.restorePosition(saved, path);
            dirty = true;
        }
        // An existing profile may still be signed in. Show no private labels or sign-in prompts during the check.
        reader.message("Opening Substack…", false);
        root.addView(reader.screen);
        setContentView(root);
        Halt.on(this, reader.kit, playback::stops);
        // Read into memory only, so the first page after the proof doesn't wait for the phone's storage.
        String known = keeper();
        if (!known.isEmpty()) worker.execute(() -> {
            for (String name : new String[]{"reading-marks-", "saved-looks-", "downloads-"}) Prefs.of(getApplicationContext(), name + known).getAll();
        });
        main.execute(() -> { if (!isDestroyed() && !switching) connect(profile); });
    }

    /** The first screen is open on a phone where nothing was ever written. The person's own tap makes the first sign-in. */
    private boolean setup;

    private void begin(String route) {
        setup = false;
        reader.message("Opening Substack…", false);
        SharedPreferences prefs = prefs();
        CompletableFuture.supplyAsync(() -> Accounts.choose(getApplicationContext(), prefs, 1), worker).whenCompleteAsync((ok, error) -> {
            if (isDestroyed()) return;
            if (error != null || !ok) {
                setup = true;
                reader.welcome();
                reader.notice("The phone couldn't write that down. Nothing was opened.");
                return;
            }
            slot = 1;
            switching = false;
            if (started) startupVisit = route;
            connect(prefs.getString("profile-1", ""));
        }, main);
    }

    private String startupVisit, handle;

    /**
     * Where the reader was before a visit, and whose page that was. Someone else can sign in during any visit, so
     * the reader comes back at Home and goes on from here only when the same account answers there.
     */
    private record Trip(String owner, String path, java.util.List<String> history, Bundle place) { }
    private Trip trip;

    private Trip leaveFor(boolean signingIn) {
        Trip next = null;
        if (observedScope != null && !signingIn && !sensitive(path)) {
            Bundle place = new Bundle();
            reader.savePosition(place);
            next = new Trip(observedScope, path, new java.util.ArrayList<>(history), place);
        }
        prefs().edit().putBoolean("visiting-" + slot, true).apply();
        history.clear();
        path = "/";
        way(false);
        return next;
    }

    /** The account that left has answered at Home. */
    private boolean resume(String owner) {
        Trip last = trip;
        trip = null;
        if (last == null || !last.owner.equals(owner) || last.path.equals("/") || !path.equals("/")) return false;
        history.addAll(last.history);
        reader.destination(last.path);
        reader.restorePosition(last.place, isDetail(last.path) && !history.isEmpty() ? history.peekLast() : last.path);
        display(last.path);
        return true;
    }

    /** Substack is laid out for a phone, for a visit. Everything the reader reads needs the desktop page. */
    private boolean phone;
    /** The page that follows a visit is the only one that can say what came of it. */
    private boolean returned;
    /** Waits for the page that is being laid out again. */
    private Runnable mounted;
    /** Which browser session counts. One that was closed here on purpose has nothing more to say. */
    private Object link;

    /** The layout belongs to the browser session, so another one needs a new session on the same profile. */
    private void relayout(boolean phone, Runnable then) {
        loseProof();
        disconnectPage();
        playback.pageReplaced();
        this.phone = phone;
        mounted = then;
        reader.message("Opening Substack…", false);
        connect(handle);
    }

    void startVisit(String route) {
        if (setup && started) { begin(route); return; }
        if (!started || disconnected || switching || website) return;
        if (session != null) site(route);
        else {
            startupVisit = route;
            reader.message("Opening Substack…",false);
        }
    }

    private void connect(String profile) {
        handle = profile;
        Object mine = link = new Object();
        new Session.Builder(Bindings.CONFIG, Bindings.MODULE).profile(profile)
            .open(this, worker, fault -> main.execute(() -> { if (link == mine) disconnect(); }))
            .whenCompleteAsync((client, error) -> {
                if (isDestroyed() || disconnected || switching || link != mine) {
                    if (client != null) client.close();
                } else if (error != null) disconnect();
                else {
                    session = client;
                    here = new Site("", true, "/"); // Mounting starts Home, and its document hasn't named itself yet.
                    root.removeAllViews();
                    try {
                        signals = client.onSignal(this::signal);
                        // Mounting starts Home at once. The wish for silence is queued first, so it is the next thing
                        // the main thread does, before any document can begin there. A no closes the session.
                        playback.connected();
                        client.mount("main", root, reader.screen, reader.paper,
                            new SiteOptions(false, phone ? null : new DesktopPage()), fault -> {
                                if (fault.equals("contextReplaced")) playback.lost();
                                fail(generation);
                            });
                    } catch (RuntimeException unavailable) {
                        disconnect();
                        return;
                    }
                    playback.silent(quiet -> { if (quiet && session == client) opened(); });
                }
            }, main);
    }

    /** The page is there and surely silent. */
    private void opened() {
        String visit = startupVisit;
        startupVisit = null;
        Runnable next = mounted;
        mounted = null;
        if (visit != null && started) site(visit);
        else if (next != null) next.run();
        else if (started && !dirty && path.equals("/") && (reader.waitingForFirstPage() || reader.showingWelcome()))
            prove(generation, SystemClock.elapsedRealtime() + 14000);
        else read(false);
    }

    private void signal(SessionSignal signal) {
        if (session == null) return;
        if (signal instanceof SessionSignal.Website site) {
            website = site.getVisible();
            reader.you.website(website);
            playback.prompted();
            if (website) {
                out = chosen = false;
                outcome = null;
                // Another account could sign in there, so what this one kept stays closed until Substack answers again.
                prefs().edit().putBoolean("suspended-" + slot, true).apply();
            }
            visit = null;
            if (website && leaving != null && leaving.ticket >= 0) leaving = null; // Its own visit is over.
            if (website) playback.stop(); // Someone else could sign in there.
            loseProof();
            here = null; // Any page could be there now.
            if (!website) {
                returned = true;
                recoveryAttempts = 0;
                // The page can't be replaced from inside its own signal.
                if (phone) main.execute(this::reload); else reload();
            } else playback.website();
        } else if (signal instanceof SessionSignal.Account account) {
            if (phone) return; // Nothing is read there, so no proof is kept.
            // The browser puts the proof away just before onStop, and by then the lifecycle already says so.
            boolean stopping = !account.getVerified() && started && !onScreen();
            boolean lost = !account.getVerified() && (epoch != null || observedScope != null || reader.previewing());
            if (!account.getVerified()) {
                CompletableFuture<Boolean> load = asked;
                // The load of a page move takes back the proof of the page before it, once and however late that is heard.
                // What sounds has its ten seconds since the move, and the next page answers.
                boolean own = parting && !lost && !stopping && accepted(load);
                if (own) { parting = false; return; }
                epoch = null;
                if (lost || stopping || load == null || load.isDone()) withdrawn(lost, stopping);
                // Our own load puts the proof of the page before it away, and then it is done in the same step. So the
                // next step knows. A proof that went while the load still waits was taken away by something else.
                else handler.postAtFrontOfQueue(() -> {
                    if (load != asked) return;
                    parting = false;
                    if (!accepted(load)) withdrawn(false, false);
                });
                return;
            }
            if (epoch != null && !epoch.equals(account.getEpoch())) askOnceMore(true);
            epoch = account.getEpoch();
            parting = false;
        }
    }

    /** The page before this one was proved when the person left it, and the browser hasn't taken that proof back yet. */
    private boolean parting;

    /** The load that a page move asked for. The browser starts it a moment later. */
    private CompletableFuture<Boolean> asked;
    private final LatestRead<Boolean> pages = new LatestRead<>();
    /** The exact page still in the browser while a tab change is waiting to start. */
    private String pendingFrom;

    /** Cancellation also completes a future. It cannot explain why a verified document went away. */
    private static boolean accepted(CompletableFuture<Boolean> load) {
        return load != null && load.isDone() && !load.isCompletedExceptionally() && Boolean.TRUE.equals(load.getNow(false));
    }

    /** The proof was taken away, and not by the page move itself. What moves is finished and what sounds ends at once. */
    private void withdrawn(boolean lost, boolean stopping) {
        reader.settle();
        playback.lapse();
        arriving = false;
        if (lost) { askOnceMore(!stopping); return; }
        Choice ended = take(); // It counted on the proof that has just gone.
        // Between two pages nobody is proved yet. The load goes on, but nothing of the page before it stays.
        carried = null;
        Snack.clear(this);
        playback.aside();
        if (reader.opensCopy()) return; // A post kept on this phone needs no proof.
        reader.wipe();
        reader.message("Checking your account…", false);
        if (ended != null) ended.over().accept(false);
    }

    /**
     * Nothing proves the account at this moment, so what was private is hidden, and the page is asked again. The bars
     * stay, and the list is still built for when the same account answers. A document that is being replaced retires
     * the proof without anyone signing out. Loading it again here could keep interrupting the one that takes its place.
     */
    private void askOnceMore(boolean now) {
        rememberEditor();
        Choice ended = take();
        loseProof(now);
        long ticket = generation;
        reader.message("Checking your account…", false);
        if (!now) return; // The next start asks again.
        if (ended != null) ended.over().accept(false);
        // Mostly the next document answers at once. One that keeps changing gets more time after each loss.
        if (++proofAttempts <= 4)
            handler.postDelayed(() -> prove(ticket, SystemClock.elapsedRealtime() + 14000), proofAttempts == 1 ? 100 : proofAttempts == 2 ? 400 : 800);
        else {
            Panel.takeAway(false);
            playback.leave();
            reader.unbuild(); // Nobody answered, so no list is kept for them either.
            reader.message(Reader.UNCONFIRMED, true);
        }
    }

    /** The person is in the applet right now, with nothing of the phone's in front of it. */
    boolean inFront() { return getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED); }

    /** The proof is put away just before onStop, and by then the lifecycle already says so. */
    boolean onScreen() { return started && getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED); }

    /**
     * The account whose pages the person moves between. It is set while the next page loads and hasn't proved it yet.
     * Null once the proof is really gone.
     */
    private String carried;

    /** The phone needs the memory more than a covered page does. It is built again when the person comes back to it. */
    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_BACKGROUND && reader != null) reader.unbuild();
    }

    /** Whether the pages here still belong to one account. Nothing has said since that it is gone. */
    private boolean standing() { return observedScope != null || carried != null || shelf != null; }

    /**
     * The person moves to another page of the same account. That is no loss of proof, although the next page has to
     * prove the account again. The old page may finish its way out, with its rows.
     */
    private void leavePage() {
        carried = observedScope != null ? observedScope : carried != null ? carried : shelf == null ? null : shelf.owner;
        playback.pageLeft();
        boolean proved = epoch != null || parting;
        if (epoch != null) asked = null; // Only a load from here on can take this proof back.
        retire();
        parting = proved;
        reader.leave();
    }

    /**
     * Nobody is proved here any more, whether the proof was withdrawn, someone else came or the window was away. Rows,
     * messages and their Undo belong to the account that was open, so they go at once and nothing moves.
     */
    private void loseProof() { loseProof(false); }

    /** When the account is asked for again right away, a menu that shows nothing of it may stay open. */
    private void loseProof(boolean asks) {
        reader.expire(); // First, as closing the editors below makes the keyboard hand over what it has.
        carried = null;
        move = null;
        Snack.clear(this);
        playback.aside();
        retire();
        reader.wipe(asks);
    }

    /**
     * Substack shows another page than the one that was asked for. Nobody is proved here until the right one answers,
     * so what belongs to the account closes and hides, and what still waited to open for it never does. The page stays
     * subscribed. When the right one answers, also by coming back, it counts as a first answer and opens it all again.
     * A note that was asked for stays asked for, and a check of comments that is under way ends by itself.
     */
    private void disown() {
        if (observedScope == null && !reader.hasRows()) return; // Nobody was accepted here yet.
        rememberEditor();
        reader.expire(); // First, as closing the editors below makes the keyboard hand over what it has.
        carried = null;
        release();
        reader.wipe(true);
    }

    /** Ends every request for the page that was open. */
    private void retire() {
        pendingFrom = null;
        pages.withdraw();
        cancelPostLink();
        release();
        commentsBusy = waitingForComments = false;
        composeOnHome = quoted = null;
        generation++;
        outSince = 0;
        epoch = null;
        if (subscription != null) subscription.close();
        subscription = null;
        if (visit != null) visit.cancel(false);
        visit = null;
        parting = false;
    }

    /** Closes what the proved account had open here: its files, its editors and its questions. */
    private void release() {
        pendingMessage = null;
        if (activePicker != null) activePicker.close();
        activePicker = null;
        pendingReply = null;
        likes.release();
        if (linked != null) linked.revoke();
        unsettle();
        reader.screen.letGo();
        expanding = retryExpansion = false;
        if (!website) playback.prompted();
        if (articlePicker != null) articlePicker.dismiss();
        articlePicker = null;
        if (articleDraft != null) articleDraft.close();
        articleDraft = null;
        if (draft != null) draft.close();
        draft = null;
        if (shelf != null) shelf.close();
        shelf = null;
        observedScope = null;
        reader.countDrafts();
        if (episodeFiles != null) episodeFiles.changed(); // An open list of downloads stays, without what needs the proof.
        unask();
        ownProfile = false;
        // A question about one account's files or changes ends with its proof. The next proof asks again.
        if (askingAgain != null) askingAgain.dismiss();
        if (warning != null) warning.dismiss();
        askingAgain = warning = null;
    }

    boolean current(long ticket) {
        return ticket == generation && !switching && started && !website && session != null && !isDestroyed();
    }

    private void recoverRoute(long ticket) {
        if (++recoveryAttempts > 2) return;
        handler.postDelayed(() -> {
            if (!current(ticket) || reader.hasRows() && !reader.preview) return;
            read(true);
        }, 1200);
    }

    void link(String url) {
        cancelPostLink();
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
            if (uri.getFragment() != null && ReaderLink.trackingOnly(uri) && samePage(path, route)
                    && reader.story.jumpTo(uri.getFragment())) return;
            String local = ReaderLink.route(uri);
            if (local != null) follow(local);
            else site(route + (uri.getEncodedQuery() == null ? "" : "?" + uri.getEncodedQuery())
                + (uri.getEncodedFragment() == null ? "" : "#" + uri.getEncodedFragment()));
            return;
        }
        String plain = uri.buildUpon().clearQuery().fragment(null).build().toString();
        if (ReaderLink.trackingOnly(uri)) {
            String known = reader.postPath(plain);
            if (known != null && uri.getFragment() == null) { follow(known); return; }
            if (known != null && samePage(path, known) && reader.story.jumpTo(uri.getFragment())) return;
            if (uri.getFragment() != null) { outside(url); return; }
            Publication pub = Publication.root("https://" + uri.getEncodedAuthority() + "/");
            String route = uri.getEncodedPath();
            if (pub != null && pub.hosted && !pub.host.equals("support.substack.com")) {
                if ("".equals(route) || "/".equals(route)) { reader.places.open(pub, "", ""); return; }
                if ("/archive".equals(route) || "/archive/".equals(route)) { reader.places.archive(pub, "", ""); return; }
            }
            if (route != null && route.startsWith("/p/") && Publication.from(plain) != null) {
                post(url, uri);
                return;
            }
        }
        outside(url);
    }

    /** Unlike selecting a tab, opening a link keeps the page the reader came from. */
    private void follow(String target) {
        if (samePage(path, target)) { reader.notice("You’re on this page"); return; }
        navigate(target, true);
    }

    private Call postLink;

    private void cancelPostLink() {
        if (postLink == null) return;
        postLink.end();
        postLink = null;
        way();
    }

    /** A post's own address does not say which reader page holds it, so the publication is asked. */
    private void post(String url, android.net.Uri uri) {
        long ticket = generation;
        Call call = postLink = new Call();
        way();
        java.util.function.Consumer<String> open = route -> {
            if (postLink != call) return;
            cancelPostLink();
            if (!current(ticket) || !inFront() || Panel.up()) return;
            if (route == null) { outside(url); return; }
            reader.address(route, "https://" + uri.getHost() + uri.getEncodedPath());
            follow(route);
        };
        handler.postDelayed(() -> open.accept(null), 2500);
        Wire.read("https://" + uri.getHost() + "/api/v1/posts/" + uri.getLastPathSegment(), call, reply -> {
            JSONObject post = reply.data();
            open.accept(post == null || post.optLong("id") <= 0 || post.optLong("publication_id") <= 0 ? null : "/home/post/p-" + post.optLong("id"));
        });
    }

    /** Opens a page in a session of its own, over the reader. */
    void outside(String url) {
        cancelPostLink();
        if (session == null || !url.startsWith("https://")) return;
        playback.leaving(); // The page may sound, and it covers the player.
        reader.leaving();
        long ticket = generation;
        playback.silent(quiet -> {
            if (!current(ticket) || !inFront()) return;
            if (quiet) openOutside(url); else playback.unmuted(() -> outside(url));
        });
    }

    LinkedPost linked;

    private void openOutside(String url) {
        playback.outside(1);
        if (linked != null) linked.revoke();
        LinkedPost source = linked = LinkedPost.forArticle(reader);
        int readingSize = reader.prefs.getBoolean("outsideReader", false) ? Math.max(16, Math.min(30, reader.size)) : 0;
        CompletableFuture<Boolean> opened = session.openLink("main", url, reader.outsideSheet(), source, readingSize);
        opened.whenCompleteAsync((shown, error) -> {
            playback.outside(-1);
            if (source != null && (error != null || !Boolean.TRUE.equals(shown) || !source.getView().isAttachedToWindow()))
                source.revoke();
            if (!isDestroyed() && (error != null || !Boolean.TRUE.equals(shown)))
                reader.notice("This browser can’t open a separate session. Check Moksha Settings.");
        }, main);
    }

    static boolean isDetail(String route) {
        return route.matches("/(?:home|inbox)/post/(?:p-)?[0-9]+") || route.matches("/(?:@[-a-zA-Z0-9_.]+|profile/[0-9]+-[-a-zA-Z0-9_]+)/note/c-[0-9]+");
    }

    private static boolean samePage(String expected, String actual) {
        if (Topics.plain(expected).equals(Topics.plain(actual))) return true;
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

    /** The pages a saved state may bring back. Searches, messages, activity and anything unknown start at Home. */
    static boolean returnable(String route) {
        return route != null && (Topics.feed(route) || Topics.branch(route) || isDetail(route) || isProfile(route) || isPodcastList(route)
            || java.util.Arrays.asList(Bars.INBOX).contains(route) || java.util.Arrays.asList(Bars.PODCASTS).contains(route));
    }

    static boolean sensitive(String target) {
        return "/chat".equals(target) || "/activity".equals(target);
    }

    private MessagePicker pendingMessage;
    MessagePicker activePicker;

    /** Only an explicit retry may visit Chat again. Preserve the original share, if any. */
    void retryPicker(String shared) {
        long ticket = generation;
        String owner = observedScope;
        if (owner == null || !"/chat".equals(path) || !current(ticket)) return;
        reader.menus.confirmSection("/chat", () -> {
            if (!current(ticket) || !owner.equals(observedScope)) return;
            openConfirmed("/chat", shared);
            if (shared == null && current(generation) && "/chat".equals(path)) pendingMessage = new MessagePicker(this, owner, null);
        });
    }

    void openConfirmed(String target, String shared) { openConfirmed(target, shared, false); }

    private void openConfirmed(String target, String shared, boolean reply) {
        if (!sensitive(target) || !started || switching || website || session == null) return;
        String sourceOwner = observedScope;
        if (shared == null && !reply) history.clear();
        else {
            if (!target.equals("/chat") || (shared != null && (!isDetail(shared) || shared.length() > 2048)) || sourceOwner == null ||
                    !reader.proven() || !inFront() || !current(generation) || reader.previewing()) {
                reader.notice(Shelf.UNCONFIRMED);
                return;
            }
            if (!sensitive(path)) {
                if (history.size() == 24) history.removeFirst();
                history.addLast(path);
            }
        }
        away = due = null;
        trip = null;
        closeDownloads();
        reader.arrive(direction(target), target, path);
        path = target;
        way(true);
        proofAttempts = recoveryAttempts = 0;
        read(true, true);
        if (shared != null && target.equals(path) && current(generation))
            pendingMessage = new MessagePicker(this, sourceOwner, shared);
    }

    void navigate(String target) { navigate(target, false); }

    private void navigate(String target, boolean linked) {
        reader.hush();
        if (sensitive(target)) { reader.openSection(target); return; }
        reopen = "";
        trip = null;
        due = null;
        if (linked || isDetail(target) || isProfile(target) || isPodcastList(target) || Topics.branch(target) ||
                (target.startsWith("/search/") && !path.startsWith("/search/"))) {
            boolean tab = isProfile(target) && isProfile(path) && path.split("/")[1].equals(target.split("/")[1])
                || Topics.beside(path, target);
            if ((linked || !tab) && !target.equals(path) && !sensitive(path)) {
                if (history.size() == 24) history.removeFirst();
                history.addLast(path);
            }
        } else if (!target.startsWith("/search/")) { history.clear(); away = null; reader.places.close(); }
        reader.places.leave(target);
        reader.topics.leave(path);
        reader.arrive(linked ? Stage.Move.PUSH : direction(target), target, path);
        display(target);
    }

    /** Whether an account was open and nothing has said that it is gone. It may be under a check right now. */
    boolean expected() { return !out && lastOwner != null; }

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
        reader.hush();
        closeDownloads(); // The person goes to another page.
        proofAttempts = recoveryAttempts = 0;
        // A quick tap back can reuse the document only before the first request reaches the browser.
        String from = !dirty && observedScope != null && epoch != null && move == null && !sensitive(path)
            && !reader.previewing() ? path : pendingFrom;
        boolean stayed = target.equals(from) && standing() && move == null && !sensitive(target) && keptRoute == null;
        path = target;
        way(!path.equals("/") || !history.isEmpty());
        if (stayed) dirty = false;
        read(!stayed, false, stayed ? null : from);
    }

    /** Loads a page without leaving the one that is open: Back and the pages behind it stay as they were. */
    void peek(String target) { display(target); }

    /** Whether Home shows the one control that starts a note. Nothing is pressed. */
    void canWrite(java.util.function.Consumer<Boolean> report) {
        long ticket = generation;
        boolean[] answered = {false};
        java.util.function.Consumer<Boolean> once = found -> {
            if (answered[0]) return;
            answered[0] = true;
            report.accept(found);
        };
        handler.postDelayed(() -> once.accept(false), 8000);
        session.control("main", "canWrite", "{}", JSON, "true"::equals)
            .whenCompleteAsync((found, failure) -> once.accept(current(ticket) && failure == null && Boolean.TRUE.equals(found)), main);
    }

    void back() { back.handleOnBackPressed(); }
    /**
     * The person asks for this page again. If Substack kept showing another address until the retries ran out, this is
     * one more load of the page that was asked for, and no further ones follow by themselves.
     */
    void reload() {
        reader.hush();
        reader.topics.renew(path);
        proofAttempts = 0;
        if (recoveryAttempts < 2) recoveryAttempts = 0;
        read(true);
    }

    /** The one choice that waits for the account. Any later press, another page and a lost proof end it. */
    private Choice waiting;

    Choice await(Runnable then, java.util.function.Consumer<Boolean> over) {
        unask();
        Choice next = waiting = new Choice(lastOwner, then, over);
        handler.postDelayed(() -> { if (waiting == next) expire(); }, Choice.LIMIT);
        return next;
    }

    /** Ends the wait without a word to anyone. */
    private Choice take() {
        Choice next = waiting;
        waiting = null;
        return next;
    }

    /** The person did something else. */
    void unask() {
        Choice ended = take();
        if (ended != null) ended.over().accept(true);
    }

    /** It can't happen any more, and the person did nothing about that. */
    private void expire() {
        Choice ended = take();
        if (ended != null) ended.over().accept(false);
    }

    /** Ends one choice and leaves a later one alone. */
    void drop(Choice one) { if (one != null && waiting == one) waiting = null; }

    private void waitFor(String section) {
        await(() -> reader.openSection(section), chosen -> {
            if (!chosen) reader.notice((section.equals("/chat") ? "Chat" : "Activity") + " didn’t open. Press it again.");
        });
    }

    /**
     * Try again, under a page that didn't open. Loading Chat or Activity marks things as read, and nobody is proved
     * under a page that failed. So Home loads first and says who is signed in. One press leads to one try.
     */
    void again() {
        if (!sensitive(path)) { reload(); return; }
        if (observedScope != null) { reader.openSection(path); return; }
        if (offline()) { reader.notice("You're still offline"); return; }
        if (!expected()) { navigate("/"); return; }
        String section = path;
        navigate("/");
        waitFor(section);
        reader.notice("Checking your account first");
    }

    /** Chat or Activity, picked while the page here is still being checked. It opens once the same account has answered. */
    boolean later(String target) {
        if (!expected() || offline()) return false;
        if (!checking()) navigate("/"); // The check here has ended without an answer.
        waitFor(target);
        return true;
    }

    /** Whether the account that was open is being asked for right now. */
    boolean checking() { return expected() && !offline() && !reader.stuck(); }

    /** Whether the account has answered and its files can be reached, or were closed on purpose. */
    boolean settled() { return observedScope != null && (shelf != null || Erasure.closed(observedScope)); }

    /**
     * The page that was asked for has arrived and the account has answered on it. This is the only place where a choice
     * goes on. Whether it was meant for this account, and is still wanted, is asked once more here.
     */
    private void goOn() {
        Choice next = take();
        if (next == null) return;
        if (next.live(observedScope)) next.next().run(); else next.over().accept(false);
    }

    private void read(boolean load) { read(load, false); }

    private void read(boolean load, boolean confirmedVisit) { read(load, confirmedVisit, null); }

    private void read(boolean load, boolean confirmedVisit, String from) {
        dirty |= load;
        if (!started || website || switching || session == null) return;
        // A new load may mark items read. A previous visit never authorizes recovery or replay.
        if (dirty && sensitive(path) && !confirmedVisit) {
            history.clear();
            path = "/";
            way(false);
        }
        if (phone) {
            dirty = true;
            relayout(false, null);
            return;
        }
        String samePageEpoch = dirty ? null : epoch;
        if (standing()) leavePage(); else loseProof();
        epoch = samePageEpoch;
        if (epoch != null) parting = false; // The same document stays, so its proof does too.
        long ticket = generation;
        if (!parting) asked = null;
        arriving = arrived = false;
        if (returned && leaving != null) leaving.ticket = ticket;
        returned = false;
        reader.destination(path);
        // Without a connection nothing else can arrive, so a post kept on this phone opens at once.
        // The same goes for one opened from Saved while nobody is signed in.
        boolean kept = path.equals(keptRoute);
        keptRoute = null;
        if ((offline() || out || kept) && isDetail(path) && openKept() && reader.openCopy()) return;
        if (out && path.equals("/")) drawOut();
        else reader.message("Opening Substack…", false);
        boolean loads = arriving = dirty;
        if (loads) strayed = false;
        String target = path;
        pendingFrom = from;
        // No page of Substack's loads or is read before the browser said that it is silent.
        playback.silent(quiet -> {
            if (!current(ticket)) return;
            if (!quiet) { pendingFrom = null; fail(ticket); return; }
            if (!loads) {
                prove(ticket, SystemClock.elapsedRealtime() + 14000);
                return;
            }
            Move before = move != null ? move : new Move(here);
            if (confirmedVisit) {
                // Visits that can mark messages or alerts read stay outside the replaceable queue.
                startPage(target, before).whenCompleteAsync((ok, error) -> finishPage(ticket, before, ok, error), main);
                return;
            }
            long delay = from != null && !isDetail(target) ? 85 : 0;
            pages.submit(delay, () -> current(ticket) && path.equals(target), () -> startPage(target, before),
                (ok, error) -> finishPage(ticket, before, ok, error));
        });
    }

    /** Only dispatched destinations count when deciding which documents could still be on the way. */
    private CompletableFuture<Boolean> startPage(String target, Move before) {
        pendingFrom = null;
        move = before;
        java.util.Set<String> earlier = java.util.Set.copyOf(before.routes);
        session.control("main", "document", "{}", JSON, Site::of).whenCompleteAsync((site, none) -> {
            if (none == null) left(before, site, earlier);
        }, main);
        before.routes.add(route(target));
        return asked = session.loadPath("main", target);
    }

    private void finishPage(long ticket, Move before, Boolean ok, Throwable error) {
        if (!current(ticket)) return;
        if (error != null || !Boolean.TRUE.equals(ok)) fail(ticket);
        else arrive(ticket, before, SystemClock.elapsedRealtime() + 14000);
    }

    /** One document of the site: a name that no other one has, whether it has finished loading, and its address. */
    private record Site(String id, boolean ready, String route) {
        static Site of(String json) {
            try {
                JSONObject answer = new JSONObject(json);
                String id = answer.getString("id");
                if (id.isEmpty()) throw new IllegalArgumentException("unnamed"); // It could be any document.
                return new Site(id, answer.getBoolean("ready"), answer.getString("route"));
            } catch (org.json.JSONException wrong) { throw new IllegalArgumentException(wrong); }
        }
    }

    /** Whether this is the page that was asked for. A sign-in page or any other one says nothing good about the account. */
    private boolean asked(Site site) {
        return !signs(site.route) && samePage(route(path), site.route);
    }

    private static String route(String target) { return target.replaceFirst("[?#].*$", ""); }

    /** Substack's own page for signing in or for the account, or a page of another site. No page move of the applet ends there. */
    private static boolean signs(String route) { return route.isEmpty() || route.matches("/(?:sign-in|account)(?:/.*)?"); }

    /** This document showed another address than the one asked for, and the right one hasn't answered since. */
    private boolean strayed;

    /**
     * One move, from the page that was left until a page arrives. A quick second press goes on with the same move. The page
     * that was left can still answer from its own address, and so can one that was asked for on the way. Neither is a wrong
     * page. Any other one is, however new or old it is.
     */
    private static final class Move {
        final Site left;
        /** The addresses that were really asked for since. */
        final java.util.Set<String> routes = new java.util.HashSet<>();
        /** The documents that were already there when a later load began, with the address each had. */
        final java.util.Map<String, String> gone = new java.util.HashMap<>();

        /** Another page than the one that was left has been seen. What shows the first address after that is a new page. */
        boolean moved;

        Move(Site left) {
            this.left = left;
            if (left == null || signs(left.route)) return; // Such a page is refused each time, also when it is the one that is left.
            if (!left.id.isEmpty()) gone.put(left.id, left.route);
        }

        /** Whether the page that was left never gave its name, and this one shows its address. It may be that one or a new one. */
        boolean unsure(Site site) { return !moved && left != null && left.id.isEmpty() && !signs(site.route) && samePage(left.route, site.route); }

        boolean knows(Site site) {
            return gone.containsKey(site.id) && samePage(gone.get(site.id), site.route);
        }

        boolean asked(Site site) { return asked(site, routes); }

        static boolean asked(Site site, java.util.Set<String> routes) { return !signs(site.route) && routes.stream().anyMatch(route -> samePage(route, site.route)); }
    }

    /** The move that is under way, or null. It ends when a page arrives, right or wrong, and when the proof is lost. */
    private Move move;

    /** The last document that a page move brought. */
    private Site here;

    /**
     * What was there when a load began. It is the page that was left only if it has that page's name. The address says
     * nothing, because a new document can show the same one. A page that an earlier press asked for is fine too.
     */
    private void left(Move before, Site site, java.util.Set<String> earlier) {
        if (before != move || before.knows(site)) return;
        if (!Move.asked(site, earlier)) { overtaken(before, site); return; }
        before.moved = true;
        before.gone.put(site.id, site.route);
    }

    /** Nobody asked for this page, and another one is already loading. What sounds ends here, and that load goes on. */
    private void overtaken(Move before, Site site) {
        before.gone.put(site.id, site.route);
        before.moved = true;
        boolean loads = arriving, went = strayed;
        wrongPage(site);
        arriving = loads;
        strayed = went; // That was the page before. The one that loads now has shown nothing wrong yet.
    }

    /**
     * Whether the next page is still on its way, so that no account is no answer yet. And whether it has finished
     * loading without naming one. Both belong to one move.
     */
    private boolean arriving, arrived;

    /**
     * The page before this one can still answer for a moment after the load began. If it proved the account, its end
     * would look like a loss. So the account is only asked for once another document is there.
     */
    private void arrive(long ticket, Move before, long deadline) {
        if (!current(ticket)) return;
        long since = SystemClock.elapsedRealtime();
        session.control("main", "document", "{}", JSON, Site::of).whenCompleteAsync((site, failure) -> {
            if (!current(ticket)) {
                // Another press overtook this question. What it saw still counts when nobody asked for it.
                if (failure == null && before == move && !before.knows(site)) {
                    if (before.asked(site)) before.moved = true; else overtaken(before, site);
                }
                return;
            }
            long now = SystemClock.elapsedRealtime();
            // Home that never gave its name can't be told from a new one. What sounds ends, and the load goes on.
            if (failure == null && !before.knows(site) && !before.asked(site) && before.unsure(site)) overtaken(before, site);
            if (failure == null && !before.knows(site) && (asked(site) || !before.asked(site))) {
                if (asked(site)) arrived(site); else wrongPage(site);
            }
            else {
                if (failure == null && !before.knows(site)) before.moved = true; // It was asked for on the way.
                // Between two documents nothing can answer, and that is said at once. A silence is something else.
                boolean between = failure == null || now - since < 4500;
                // While the load is under way, the page before it has another address, and that means nothing. It has to be over by then.
                if (failure == null && now >= deadline && !asked(site)) wrongPage(site);
                else if (!between || offline() || now >= deadline) noAnswer();
                if (!offline() && now < deadline) { handler.postDelayed(() -> arrive(ticket, before, deadline), pace(deadline)); return; }
            }
            prove(ticket, deadline);
        }, main);
    }

    /** Home that came with the browser hasn't given its name yet. */
    private boolean unnamed() { return here != null && here.id.isEmpty() && move == null; }

    /**
     * Home that came with the browser has just proved the account. It gives its name before and after that answer. Only
     * when both are the same was it this document that proved it. Without a name, the next page move ends what sounds.
     */
    private void name(long ticket, CompletableFuture<Site> first) {
        if (first == null || !unnamed()) return;
        Site home = here;
        first.thenCombine(session.control("main", "document", "{}", JSON, Site::of), (before, after) ->
            before.id.equals(after.id) && samePage(before.route, after.route) ? after : null).whenCompleteAsync((site, none) -> {
            if (none == null && site != null && current(ticket) && here == home && move == null && samePage(home.route, site.route)) here = site;
        }, main);
    }

    private void arrived(Site site) {
        here = site;
        move = null;
    }

    /** Nobody was named. If the page hasn't finished loading, it can still do so. Otherwise what sounds ends here. */
    private void unnamed(long ticket, long deadline) {
        long since = SystemClock.elapsedRealtime();
        session.control("main", "document", "{}", JSON, Site::of).whenCompleteAsync((site, failure) -> {
            if (!current(ticket)) return;
            // Another document than the one that arrived, or another address, wasn't asked for.
            if (failure == null && (here == null || !site.id.equals(here.id) || !asked(site))) {
                wrongPage(site);
                askSignedOut(ticket, deadline);
            }
            else if (failure == null ? !site.ready : SystemClock.elapsedRealtime() - since < 4500) { outSince = 0; unproved(ticket, deadline); }
            // It may have finished after the account was asked for, so that is asked for once more.
            else if (failure == null && !arrived) { arrived = true; prove(ticket, deadline); }
            else { noAnswer(); askSignedOut(ticket, deadline); }
        }, main);
    }

    /** Nothing says any more that the account is still there. The sound ends, and only a new press starts it again. */
    private void noAnswer() {
        arriving = false;
        reader.hush();
        reader.settle(); // The page before this one doesn't move on with its rows.
        playback.lapse();
    }

    /** Substack shows another page than the one asked for. Nothing goes on sounding there, with an account or without. */
    private void wrongPage(Site site) {
        arrived(site);
        playback.astray(true);
        noAnswer();
        strayed = true;
        expire(); // The account can still answer here, but a choice may not go on from this page.
    }

    private String keptRoute;

    /** Opens the copy on this phone, whatever the connection is like. */
    void readKept(String route) {
        keptRoute = route;
        chosen = shelf != null;
        navigate(route);
    }

    private void prove(long ticket, long deadline) {
        if (!current(ticket)) return;
        CompletableFuture<Site> first = unnamed() ? session.control("main", "document", "{}", JSON, Site::of) : null;
        session.accountScope("main").whenCompleteAsync((scope, error) -> {
            if (!current(ticket)) return;
            if (error != null || scope.isEmpty()) {
                // An earlier copy is only shown under a proof, so it goes with it.
                if (reader.previewing()) {
                    noAnswer();
                    carried = null;
                    reader.wipe(true);
                    reader.message("Checking your account…", false);
                }
                if (error != null || offline() || !arriving) noAnswer();
                if (error != null || offline()) { outSince = 0; unproved(ticket, deadline); }
                else if (arriving) unnamed(ticket, deadline);
                else askSignedOut(ticket, deadline);
                return;
            }
            boolean persistProfile = signing || out || chosen || !scope.get().equals(lastOwner);
            arriving = false;
            signing = out = chosen = false;
            outSince = 0;
            outcome = null;
            prefs().edit().remove("visiting-" + slot).apply();
            stayed(scope.get());
            if (lastOwner != null && !lastOwner.equals(scope.get()) || carried != null && !carried.equals(scope.get())) {
                carried = null;
                trip = null;
                playback.leave();
                forgetPicks();
                reader.wipe();
                reader.verifyOwner(scope.get());
                failedDraft = null;
                limits.clear();
                history.clear();
                away = due = null;
                lastOwner = scope.get();
                display("/"); // Someone else answered. What the last person chose isn't for them.
                return;
            }
            lastOwner = carried = scope.get();
            name(ticket, first);
            if (resume(lastOwner)) return;
            if (!reader.hasRows() && !reader.waitingForFirstPage()) reader.message("Opening Substack…",false);
            // The last copy of this page shows now that the same account has answered. The live page then replaces it.
            JSONObject copy = trip == null && !reader.hasRows() ? reader.keptPage(path) : null;
            if (copy != null) reader.stage.rest(() -> {
                if (current(ticket) && !strayed && reader.waitingForFirstPage()) reader.preview(copy);
            });
            // The runtime persists the active profile on Stop. A tab switch need not flush it again.
            if (persistProfile) session.flushProfile();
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
            if (now - outSince >= 4000) signedOut(); else handler.postDelayed(() -> prove(ticket, deadline), pace(deadline));
        }, main);
    }

    /** A page that has just arrived names its account within moments, so it is asked often at first and less later. */
    private static long pace(long deadline) { return deadline - SystemClock.elapsedRealtime() > 11000 ? 150 : 600; }

    private void unproved(long ticket, long deadline) {
        if (SystemClock.elapsedRealtime() < deadline) handler.postDelayed(() -> prove(ticket, deadline), pace(deadline));
        else if (leaving != null) unsure();
        else if (out && path.equals("/")) return;
        else {
            // Being offline is no answer. Online, the account didn't prove itself, so what it played and named goes.
            if (!offline() || !openKept()) unprove();
            if (!offline() && !hasKept() && path.equals("/") && lastOwner == null) {
                if (!reader.showingWelcome()) reader.welcome();
            } else reader.message(offline() ? "You’re offline. Reconnect to verify your account."
                : signing ? Reader.UNFINISHED : Reader.UNCONFIRMED, true);
        }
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

    /** Whether an empty answer came because the document shows another address than the one asked for. */
    private static boolean moved(Rows<String> rows) {
        return !rows.getItems().isEmpty() && rows.getItems().get(0).getValue().split(":", 2)[0].endsWith("-moved");
    }

    /** The visits elsewhere that this document names, or nothing. Every answer of it repeats them. */
    private static String strays(Rows<String> rows, long ticket) {
        if (rows.getItems().isEmpty()) return "";
        String revision = rows.getItems().get(0).getValue().split(":", 2)[0];
        int at = revision.indexOf("-left");
        if (at < 0 || !revision.startsWith(ticket + "-")) return "";
        return revision.substring(at).replaceFirst("-moved$", "");
    }

    /** The visits elsewhere that were last dealt with. Each names its document, so one of another document never counts as known. */
    private String knownStrays = "";
    private long noticed;

    /**
     * The document showed another address, perhaps only for a moment. Silence and the end of what waits don't depend on
     * what the page says next, nor on whether this list is still the one that is asked for.
     */
    private void notice(String strays, long ticket) {
        if (strays.isEmpty() || strays.equals(knownStrays)) return;
        knownStrays = strays;
        noticed++;
        delivery++; // What was read before this proves nothing now.
        playback.astray(true);
        reader.leaving();
        strayed = true;
        expire();
        boolean shown = reader.hasRows();
        disown();
        if (!shown) return;
        reader.message("Opening Substack…", false);
        overdue(ticket, feedRevision);
    }

    /** Stands for an answer that says what the last one said. */
    private static final JSONObject SAME = new JSONObject();

    /**
     * Reads the answers of one subscription, away from the main thread. A row that comes again unchanged stays the same
     * object, also from the copy that is on screen, so only what is new gets drawn. When the first answer says exactly
     * what the copy says, the answer is the copy itself.
     */
    private static final class Reading {
        private String last, strays = "";
        private java.util.Map<String, JSONObject> known = new java.util.HashMap<>();
        private org.json.JSONArray copies;
        private JSONObject copy;

        Reading(JSONObject copy) {
            this.copy = copy;
            copies = copy == null ? null : copy.optJSONArray("rows");
        }

        /** Nothing is shown now, so the same page counts as news when it comes back. */
        synchronized JSONObject blank(boolean moved) throws org.json.JSONException {
            last = null;
            return new JSONObject().put("moved", moved);
        }

        /** After a visit elsewhere the same page counts as news too, because it has to prove itself again. */
        synchronized JSONObject read(String raw, String strays) throws org.json.JSONException {
            if (raw.equals(last) && strays.equals(this.strays)) return SAME;
            if (copies != null) for (int i = 0; i < copies.length(); i++) known.putIfAbsent(String.valueOf(copies.opt(i)), copies.optJSONObject(i));
            copies = null;
            JSONObject page = Access.judge(new JSONObject(raw));
            org.json.JSONArray rows = page.optJSONArray("rows");
            java.util.Map<String, JSONObject> now = new java.util.HashMap<>();
            for (int i = 0; rows != null && i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row == null) continue;
                String words = row.toString();
                if (now.containsKey(words)) continue; // Two rows that read alike are still two rows.
                JSONObject before = known.get(words);
                if (before != null) rows.put(i, before);
                now.put(words, before == null ? row : before);
            }
            known = now;
            last = raw;
            this.strays = strays;
            JSONObject earlier = copy;
            copy = null;
            return earlier != null && earlier.toString().equals(page.toString()) ? earlier : page;
        }
    }

    /** The visit whose page was read a second time, because its first answer had no rows. */
    private long readAgain = -1;

    /**
     * A page without rows that doesn't say why, while rows of it are on screen. Substack may still be drawing it, so it
     * gets a moment. The time counts from the first such answer, however many follow and however long each of them is
     * checked. Only a clear answer that belongs to the account ends it. What it says at last shows nothing of any answer.
     */
    private final class Doubt {
        long revision = feedRevision;
        /** Whether the last answer of this account left out which topic it is about. */
        boolean unconfirmed;
        private boolean over;

        void start(long ticket, String owner) {
            boolean once = readAgain != ticket;
            if (once) handler.postDelayed(() -> {
                if (!open(ticket, owner)) return;
                readAgain = ticket;
                observe(ticket, owner);
                revision = feedRevision;
            }, 3000);
            handler.postDelayed(() -> {
                if (!open(ticket, owner)) return;
                over = true;
                say();
            }, once ? 6000 : 3000);
        }

        private boolean open(long ticket, String owner) {
            return doubt == this && revision == feedRevision && current(ticket) && owner.equals(observedScope);
        }

        void say() { if (over) reader.stale(unconfirmed); }
    }

    private void doubt(long ticket, String owner) {
        if (doubt != null && doubt.revision == feedRevision) return;
        doubt = new Doubt();
        doubt.start(ticket, owner);
    }

    private Doubt doubt;
    /** The visit whose page doesn't name the topic or ranking that was asked for. */
    private long unnamed = -1;

    private void observe(long ticket, String owner) {
        Reading reading = new Reading(reader.page != null ? reader.page : reader.keptPage(path));
        long revision = ++feedRevision;
        if (subscription != null) subscription.close();
        subscription = null;
        String ranking = Topics.ranked(path), key = ticket + "-" + limits.getOrDefault(path, 24) + (ranking.isEmpty() ? "" : "-" + ranking);
        Feed<String> source = new Feed<String>("main", "reading", json ->
            new Bindings.Row_reading(json).field_value).field("value").argument("feedKey", key).privateCache();
        session.observe(source, 0, 16, main, rows -> {
            if (!current(ticket) || rows.getItems().isEmpty()) return;
            String strays = strays(rows, ticket);
            notice(strays, ticket);
            if (revision != feedRevision) return;
            long before = noticed;
            CompletableFuture.supplyAsync(() -> {
                String raw = assemble(rows, ticket);
                if (raw == null) return null;
                try { return raw.isEmpty() ? reading.blank(moved(rows)) : reading.read(raw, strays); }
                catch (Exception invalid) { return null; }
            }, worker).whenCompleteAsync((page, failure) -> {
                if (revision != feedRevision || !current(ticket)) return;
                if (failure != null) { fail(ticket); return; }
                if (page == null || page == SAME || before != noticed) return;
                long sequence = ++delivery;
                String actual = page.optString("path");
                reader.topics.complete(path, page, ticket, () -> {
                    if (sequence == delivery && revision == feedRevision && current(ticket)) observe(ticket, owner);
                });
                boolean sure = !samePage(path, actual) || Topics.confirms(path, page);
                if (!sure) try {
                    // Nothing of another list is shown, not even for a moment. The page may still name the right one.
                    page.put("rows", new org.json.JSONArray()).put("empty", "").put("unconfirmed", true).remove("people");
                } catch (org.json.JSONException impossible) { throw new IllegalStateException(impossible); }
                unnamed = sure ? -1 : ticket;
                boolean blank = page.optJSONArray("rows") != null && page.optJSONArray("rows").length() == 0
                    && page.optString("empty").isEmpty() && !page.optBoolean("unclear");
                // Rows on screen were proved before. The time for better ones doesn't wait for this answer's own proof.
                if (blank && reader.hasRows() && !reader.preview && owner.equals(observedScope)) doubt(ticket, owner);
                if (page.optBoolean("unsupported") || (samePage(path, actual) && page.optBoolean("pendingTab"))) {
                    ownProfile = false;
                    doubt = null;
                    unsettle();
                    if (page.optBoolean("unsupported")) expire(); // Nothing goes on from a list that isn't shown.
                    reader.artwork.clear();
                    reader.message(page.optBoolean("unsupported") ? "Open this filter on Substack"
                        : "Waiting for this profile tab…", true, true);
                    // A matching tab can arrive later on this subscription. Do not restart navigation.
                    return;
                }
                if (page.optBoolean("moved") || !samePage(path, actual)) {
                    // Nobody asked for this page. Silence comes before anything else, also when this one was proved before.
                    // An empty answer from the right address only names nobody, which ends no download that needs no account.
                    reader.leaving();
                    playback.astray(observedScope != null || page.optBoolean("moved") || !actual.isEmpty());
                    strayed = true;
                    doubt = null;
                    expire();
                    disown();
                    reader.artwork.clear();
                    reader.message("Waiting for this page…", true);
                    recoverRoute(ticket);
                    return;
                }
                session.accountScope("main").whenCompleteAsync((scope, error) -> {
                    if (revision != feedRevision || !current(ticket) || sequence != delivery) return;
                    // No answer isn't another account. The page may just be between two documents.
                    if (error == null && scope.isEmpty() && !offline() && leaving == null) askOnceMore(true);
                    else if (error != null || !scope.filter(owner::equals).isPresent()) fail(ticket);
                    else {
                        if (page.optJSONArray("rows") != null && page.optJSONArray("rows").length() > 0)
                            expanding = retryExpansion = false;
                        boolean firstProof = observedScope == null;
                        observedScope = owner;
                        if (episodeFiles != null && episodeFiles.page != null && !episodeFiles.owner.equals(owner)) Panel.takeAway(false);
                        path = actual;
                        ownProfile = page.optBoolean("ownProfile");
                        // Only a verified replacement retires the previous site's players.
                        // An outside sheet can outlive the main document.
                        if (dirty) playback.pageReplaced();
                        dirty = false;
                        reader.verifyOwner(owner);
                        boolean shut = Erasure.closed(owner);
                        if (reader.previewing() && page == reader.page) reader.confirm();
                        else if (reader.hasRows() && blank) {
                            // It is read once more before anyone hears of it.
                            doubt(ticket, owner);
                            doubt.unconfirmed = page.optBoolean("unconfirmed");
                            doubt.say();
                        } else {
                            if (!blank) doubt = null;
                            reader.show(page);
                        }
                        if (activePicker != null && path.equals("/chat")) {
                            MessagePicker picker = activePicker;
                            reader.stage.afterLayout(() -> { if (activePicker == picker) picker.refresh(); });
                        }
                        if (path.equals("/") && draft == null && !shut) {
                            draft = new NoteDraft(this, reader, owner, main, worker, () -> failedDraft = owner,
                                () -> current(ticket) && owner.equals(observedScope));
                        }
                        strayed = false;
                        long proof = firstProof ? ++proofs : proofs;
                        if (firstProof) {
                            if (shelf != null) shelf.close();
                            remember(owner);
                            tidy();
                            if (!path.equals("/inbox/saved") || !owner.equals(copyOwner)) copyOwner = null;
                        }
                        if (firstProof) { reader.frame(); reader.countDrafts(); }
                        if (firstProof && shut) { closeDownloads(); heldBack(); }
                        // What opens files and lists waits until the page has arrived. If the page is lost and found
                        // again before that, only what the last answer asked for runs.
                        else if (firstProof) reader.stage.afterLayout(() -> {
                            if (!current(ticket) || proof != proofs || !owner.equals(observedScope)) return;
                            playback.attach(owner);
                            shelf = new Shelf(this,reader,owner,worker);
                            reader.frame(); // The button for the files waited for this.
                            shelf.downloads.changed();
                            reader.downloads(shelf.downloads); // Marks show from here on, also on a page that was there before.
                            boolean unsaved = owner.equals(failedDraft);
                            if (unsaved) {
                                failedDraft = null;
                                reader.notice("Previous draft save failed. Check your local draft.");
                            }
                            likes.open(owner, ticket);
                            if (commentActions(owner).contains("pending")) recoverComments(owner, ticket);
                            else resumeEditor(owner, ticket);
                            if (!unsaved) offerReopen(owner);
                            goOn();
                            askAgain();
                            oldChange();
                            copySaves();
                            if (pendingReply != null) resumeReplyIfReady();
                            if (pendingMessage != null) {
                                MessagePicker picker = pendingMessage;
                                pendingMessage = null;
                                picker.show();
                            }
                        });
                        if (firstProof && shut) { goOn(); askAgain(); }
                        copySaves();
                        playback.openEpisode(page, owner);
                        if (reader.hasRows()) calmly(ticket, revision, owner);
                    }
                }, main);
            }, main);
        }, fault -> { if (revision == feedRevision) fail(ticket); }).whenCompleteAsync((sub, error) -> {
            if (revision != feedRevision || !current(ticket)) { if (sub != null) sub.close(); }
            else if (error != null) fail(ticket);
            else subscription = sub;
        }, main);
        overdue(ticket, revision);
    }

    /** After eight seconds without the page, the person hears that and gets a way on. */
    private void overdue(long ticket, long revision) {
        handler.postDelayed(() -> {
            if (revision == feedRevision && current(ticket) && reader.preview) {
                if (reader.unanswered) return; // That was said already.
                reader.refreshing(false);
                reader.notice("Substack hasn't answered. This is the last copy.", "Retry", this::reload);
            } else if (revision == feedRevision && current(ticket) && !reader.hasRows() && reader.waitingForFirstPage())
                reader.message(sensitive(path) || path.equals("/settings")
                    ? "Open Substack to review this section" : unnamed == ticket ? Reader.UNNAMED : "Still waiting for this page…", true, observedScope != null);
        }, 8000);
    }

    private Downloads episodeFiles;

    /** An open list of downloads measures its lines anew. */
    void remeasure() { if (episodeFiles != null) episodeFiles.changed(); }

    private void closeDownloads() { if (episodeFiles != null) episodeFiles.shut(); }

    /** Whether this episode is known to be on this phone, also while its account is checked again. */
    boolean kept(JSONObject row) { return episodeFiles != null && episodeFiles.has(row); }

    /** One set of downloads for each account. A download carries on while the pages behind it change. */
    Downloads downloads(String owner) {
        if (episodeFiles == null || !episodeFiles.owner.equals(owner)) {
            if (episodeFiles != null) episodeFiles.close();
            episodeFiles = new Downloads(reader, owner, worker);
        }
        return episodeFiles;
    }

    private SharedPreferences commentActions(String scope) {
        return Prefs.of(this, "comments-" + scope);
    }

    /** The post that was open when the system closed the applet, and whose it was. */
    private String reopen = "", reopenFor = "";

    private void offerReopen(String owner) {
        String route = reopen;
        reopen = "";
        if (route.isEmpty() || !owner.equals(reopenFor) || isDetail(path) || articleDraft != null && articleDraft.editing()
            || draft != null && draft.editing()) return;
        reader.notice(route.contains("/note/") ? "You had a note open" : "You had an article open", "Open", () -> {
            if (owner.equals(observedScope) && !heldBack()) navigate(route);
        });
    }

    private void resumeEditor(String owner, long ticket) {
        if (!current(ticket) || owner == null || !owner.equals(observedScope) || Erasure.closed(owner)) return;
        if (draft != null && owner.equals(composeOnHome)) {
            String words = quoted;
            composeOnHome = quoted = null;
            draft.edit(words);
            return;
        }
        SharedPreferences state = interruption(owner);
        if (state.getBoolean("reply", false)) {
            state.edit().remove("reply").apply();
            reader.notice("Reopen the conversation to continue your private draft.");
        }
        if (state.getBoolean("article", false)) writeArticle(state.getInt("articleIndex", 0), false);
        else if (draft != null && state.getBoolean("note", false)) {
            draft.resume();
            if (draft.editing()) state.edit().remove("note").apply();
        }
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

    /**
     * The commands that may reach Substack's page. A command joins once the exact markup it needs has been seen there.
     * Everything else a person can do on Substack opens the site at that item.
     */
    private static final java.util.Set<String> SEEN = java.util.Set.of("openComments", "setLiked");

    /** The only way a command leaves for the page. */
    computer.nirvana.moksha.javasdk.ActionHandle send(Submission action, String args) {
        if (!SEEN.contains(action.getCommand())) throw new IllegalStateException("Not enabled");
        return session.perform(action, args, JSON);
    }

    void openComments() {
        if (observedScope == null || !current(generation)) return;
        if (heldBack()) { reader.talk.unavailable(); return; }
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
                    send(action, "{}").getOutcome().whenCompleteAsync((receipt, problem) -> {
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

    private record ReturnToReply(ReplyDraft.Address address, String owner, long ticket, long until) {}
    private ReturnToReply pendingReply;

    /** Carry the address alone across a native trip. Reload the words only after checking the live conversation. */
    void resumeReply(ReplyDraft.Address address) {
        String owner = observedScope;
        long before = generation;
        if (owner == null || !current(before) || heldBack()) return;
        Runnable open = () -> {
            if (!current(before) || !owner.equals(observedScope) || !reader.proven() || !inFront()) return;
            if (address.chat()) openConfirmed("/chat", null, true);
            else navigate(address.route());
            if (!current(generation) || !address.route().equals(path)) return;
            pendingReply = new ReturnToReply(address, owner, generation, SystemClock.elapsedRealtime() + 12000);
        };
        if (address.chat()) reader.menus.confirmSection("/chat", open);
        else open.run();
    }

    private void resumeReplyIfReady() {
        ReturnToReply waiting = pendingReply;
        pendingReply = null;
        ReplyDraft.Address address = waiting.address();
        if (!current(waiting.ticket()) || !waiting.owner().equals(observedScope) || !reader.proven() ||
            !samePage(address.route(), path) || !path.equals(reader.destination) || !inFront() || Panel.up() ||
            SystemClock.elapsedRealtime() > waiting.until() || heldBack()) return;
        if (address.id().startsWith("comment-") && reader.article && !reader.note) reader.talk.open();
        JSONObject row = reader.talk.selected(address.id());
        if (row == null || !address.author().isBlank() && !address.author().equals(row.optString("author", "Comment"))) {
            reader.notice("The original conversation couldn’t be verified. Your draft is still in Drafts.");
            return;
        }
        writeReply(address.id());
    }

    void writeReply(String id) { writeReply(id, null); }

    void writeReply(String id, MessagePicker.Draft picker) {
        long ticket = generation;
        JSONObject selected = reader.talk.selected(id);
        if (!current(ticket) || (picker == null ? selected == null : !picker.accepts(id, selected))) return;
        worker.execute(() -> main.execute(() -> {
            if (!current(ticket)) return;
            if (picker == null ? sameComment(id, selected) : picker.accepts(id, reader.talk.selected(id)))
                withReply(id, picker);
        }));
    }

    static boolean chatThread(String id) { return id.matches("/chat/(?:thread/)?[0-9]{1,24}"); }
    /** Where the private draft for one reply is kept. */
    static String replyKey(String route, String id) {
        if (chatThread(id)) return id;
        if (noteTarget(id)) return id.substring(id.lastIndexOf('/') + 1) + "-original";
        return route.substring(route.lastIndexOf('/') + 1).replaceFirst("^p-", "") + "-" + id;
    }

    static boolean noteTarget(String id) { return isDetail(id) && id.contains("/note/"); }

    private void withReply(String id, MessagePicker.Draft picker) {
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
            if (picker == null) {
                if (!sameComment(id, selected)) return;
            } else if (!chat || !picker.accepts(id, reader.talk.selected(id))) return;
            if (heldBack()) return;
            String link = picker == null ? "" : picker.finish();
            reader.talk.compose(id, Prefs.of(this, "replies-" + owner), replyKey(route, id), worker,
                () -> failedDraft = owner, link);
        }, main);
    }

    boolean canOpenProfileDrafts() {
        return ownProfile && isProfile(path) && observedScope != null && current(generation);
    }

    void writeArticle() { writeArticle(-1, true); }

    private void writeArticle(int index, boolean asked) {
        String owner = observedScope;
        long ticket = generation;
        if (owner == null || !current(ticket)) return;
        // Wait behind any previous editor save before reading its preferences.
        worker.execute(() -> main.execute(() -> {
            if (current(ticket) && owner.equals(observedScope)) openArticleDraft(owner, ticket, index, asked);
        }));
    }

    private void openArticleDraft(String owner, long ticket, int index, boolean asked) {
        session.accountScope("main").whenCompleteAsync((scope, failure) -> {
            if (!current(ticket) || !owner.equals(observedScope)) return;
            if (failure != null || scope.filter(owner::equals).isEmpty()) { fail(ticket); return; }
            if (heldBack() || articlePicker != null || (articleDraft != null && articleDraft.editing())) return;
            SharedPreferences storage = Prefs.of(this, "article-" + owner);
            if (index < 0 || index >= ArticleDraft.COUNT) {
                int free = ArticleDraft.free(storage);
                if (free < 0) {
                    reader.notice("All five article drafts are in use. Delete one to start another.");
                    showDrafts(1);
                } else openArticleDraft(owner, ticket, free, asked);
                return;
            }
            if (articleDraft == null || articleDraft.index != index || articleDraft.finished()) {
                articleDraft = new ArticleDraft(this, reader, index, storage, worker, () -> failedDraft = owner,
                    () -> current(ticket) && owner.equals(observedScope));
            }
            articleDraft.show(asked);
            if (articleDraft.editing()) interruption(owner).edit().remove("article").apply();
        }, main);
    }

    /** Words whose last save failed wait in memory, and the editor opens with them. */
    void reopenArticle() {
        if (articleDraft != null && !heldBack()) writeArticle(articleDraft.index, true);
    }

    /** The current account's drafts on this phone. */
    void showDrafts(int tab) {
        String owner = observedScope;
        long ticket = generation;
        if (owner == null || !current(ticket) || articlePicker != null || heldBack()) return;
        session.accountScope("main").whenCompleteAsync((scope, failure) -> {
            if (!current(ticket) || !owner.equals(observedScope) || articlePicker != null) return;
            if (failure != null || scope.filter(owner::equals).isEmpty()) { fail(ticket); return; }
            Drafts drafts = new Drafts(this, reader, owner, worker, () -> current(ticket) && owner.equals(observedScope));
            Panel page = drafts.open(tab);
            articlePicker = page;
            page.setOnDismissListener(() -> { if (articlePicker == page) articlePicker = null; draftsClosed(); });
            page.show();
        }, main);
    }

    void openArticle(int index) { writeArticle(index, true); }

    /** The words are already the working copy when this runs. */
    void openNote() { writeNote(); }

    /** What goes at the end of the note that a trip to Home opens. It belongs to that trip, and ends when the trip does. */
    private String quoted;

    /** Opens the note draft with a quote or link at its end. */
    void writeNote(String words) {
        if (heldBack()) return;
        if (commentsBusy) reader.notice("Checking the previous discussion. Try again shortly.");
        else if (draft != null) draft.edit(words);
        else if (current(generation) && observedScope != null) {
            // The official composer only accepts transfers from Home. Opening
            // this private editor still requires a fresh proof of the same owner.
            String expected = observedScope;
            navigate("/");
            composeOnHome = expected;
            quoted = words;
        } else reader.notice("Check your sign-in before writing a Note.");
    }

    void writeNote() { writeNote(null); }

    void verifiedVisit(String target, String hint) { verifiedVisit(target, hint, null, null); }

    /** Tells once Substack is on the screen. A visit that is refused, fails or is given up tells nothing. */
    void verifiedVisit(String target, String hint, Runnable opened) { verifiedVisit(target, hint, null, opened); }

    private void verifiedVisit(String target, String hint, Leaving leave, Runnable shown) {
        String owner = observedScope;
        long ticket = generation;
        if (owner == null || !current(ticket)) return;
        session.accountScope("main").whenCompleteAsync((scope,error) -> {
            if (!current(ticket) || !owner.equals(observedScope)) return;
            if (error != null || scope.filter(owner::equals).isEmpty()) { fail(ticket); return; }
            site(target, hint, leave, shown);
        },main);
    }

    // Signing out, and what stays readable without an account

    private SharedPreferences prefs() { return Prefs.of(this, "reader"); }

    /** Closed until Substack answers. A value that can't be read keeps it closed too. */
    private boolean suspended() {
        Object value = prefs().getAll().get("suspended-" + slot);
        return value != null && !Boolean.FALSE.equals(value);
    }

    /** The account last proved in this slot. */
    private void remember(String owner) {
        if (owner.equals(keeper()) && !prefs().contains("suspended-" + slot)) return;
        SharedPreferences prefs = prefs();
        SharedPreferences.Editor edit = prefs.edit().putString("keeper-" + slot, owner).remove("suspended-" + slot);
        // It named whoever was here before. That name stays readable for a repair.
        Accounts.aside(edit, prefs.getAll(), "keeper-" + slot, String.class);
        edit.apply();
    }

    /** Old marks of this account and old shared pictures go once its owner is proved. Another account's marks stay. */
    private void tidy() {
        if (prefs().contains("leaving-" + slot)) prefs().edit().remove("leaving-" + slot).apply();
        worker.execute(() -> dropShares(shared(), 86_400_000L));
    }

    /** The person opened Saved themselves while no account was proved. A visit to the site or an answer from it ends that. */
    private boolean chosen;

    private String keeper() { return prefs().getString("keeper-" + slot, ""); }

    /** Whether an account that was here before left saved posts that may be opened. */
    boolean hasKept() { return shelf != null || observedScope == null && !keeper().isEmpty() && !Erasure.unresolved(prefs(), keeper()); }

    /** Opens saved posts and downloads of the remembered account when Substack can't answer. */
    private boolean openKept() {
        if (shelf == null && hasKept() && (chosen || !suspended())) {
            String owner = keeper();
            reader.verifyOwner(owner);
            playback.attach(owner);
            shelf = new Shelf(this, reader, owner, worker);
            shelf.downloads.changed();
        }
        return shelf != null;
    }

    /** The person asked for what is kept here. It stays the earlier account's and is never handed to another one. */
    void openSaved() {
        chosen |= shelf == null;
        if (!openKept()) return;
        Shelf open = shelf;
        open.whenOpen(ready -> { if (ready && shelf == open) open.browse(); });
    }

    /** Substack was asked and no account was proved. Its sound, controls and titles go. */
    private void unprove() {
        chosen = false;
        carried = null;
        playback.leave();
        Panel.takeAway(false); // Not every way here empties the page below.
        if (shelf != null) { shelf.close(); shelf = null; }
        if (!reader.showingWelcome()) reader.wipe(); else Snack.clear(this);
        reader.unbuild();
    }

    /**
     * One request to sign out, and if the files should go too. It belongs to the visit it opened and to the page
     * that follows it. Any other visit, a failure, ten minutes or a restart ends it.
     */
    private static final class Leaving {
        final String owner;
        final boolean erase;
        /** The page that came after the visit, or -1 while Substack is still open. */
        long ticket = -1, until;
        boolean opened;
        Leaving(String owner, boolean erase) { this.owner = owner; this.erase = erase; }
        boolean answers(long page) { return opened && ticket == page && SystemClock.elapsedRealtime() < until; }
    }
    private Leaving leaving;
    /** Substack said nobody is signed in, and nothing since could have changed that. */
    private boolean out;
    /** What became of the files that were asked to go, or null when nobody asked. */
    private Reader.Left outcome;
    private String erased;

    void signOut(boolean erase) {
        if (observedScope == null) return;
        verifiedVisit("/", "Open your profile menu and choose Sign out", new Leaving(observedScope, erase), null);
    }

    /** The visit ended without an answer, so everything stays. */
    private void unsure() {
        boolean erase = leaving.erase;
        leaving = null;
        playback.leave();
        reader.unsure(erase);
    }

    /** An account is proved, so the one that asked to leave either stayed or was replaced. */
    private void stayed(String owner) {
        Leaving left = leaving;
        leaving = null;
        if (left == null) return;
        if (left.owner.equals(owner)) reader.notice(left.erase ? "You're still signed in. Nothing was removed." : "You're still signed in");
        else {
            worker.execute(() -> dropShares(shared(), 0));
            remember(owner);
            if (left.erase && left.answers(generation)) erase(left.owner, true);
            else if (left.erase) reader.notice("The other account's saved posts and drafts are still on this phone");
        }
    }

    private void forgetPicks() {
        pickerOwner = copyOwner = null;
        unpicked();
        pickedArticle = null;
        pickedFile = null;
    }

    /** Substack itself says that nobody is signed in. */
    private void signedOut() {
        Leaving left = leaving;
        boolean unfinished = signing, remove = left != null && left.erase && left.answers(generation);
        leaving = null;
        signing = false;
        out = true;
        loseProof();
        playback.leave();
        history.clear();
        way(false);
        path = "/";
        lastOwner = failedDraft = checkedAtLaunch = null;
        savedVisit = null;
        limits.clear();
        trip = null;
        forgetPicks();
        reader.forget();
        worker.execute(() -> dropShares(shared(), 0));
        // While the files are on their way out, nothing may open them again.
        if (!remove) prefs().edit().remove("suspended-" + slot).apply();
        if (remove) erase(left.owner, true);
        else {
            if (left != null) outcome = Reader.Left.KEPT;
            if (unfinished) { openKept(); reader.message(Reader.UNFINISHED, true); } else { drawOut(); }
        }
    }

    /** Accounts that answered or closed the question since this screen was made. */
    private final java.util.Set<String> askedAgain = new java.util.HashSet<>();
    private Panel askingAgain;

    /**
     * An earlier run left a removal unfinished. Only the account it was for is asked, while it is the proved one.
     * Every other account's request waits and is not mentioned.
     */
    private void askAgain() {
        if (askingAgain != null) askingAgain.dismiss();
        askingAgain = null;
        String owner = observedScope;
        if (owner == null || askedAgain.contains(owner) || !Erasure.pending(prefs(), owner)) return;
        long ticket = generation;
        if (!Erasure.former(prefs()).contains(owner)) {
            askingAgain = reader.readerDialog().setTitle("Keep the files of " + owner.substring(1) + "?")
                .setMessage("The applet can't read its notes about earlier removals, so it can't tell if you asked to remove this account's saved posts, drafts and downloads. "
                    + "Nothing is removed by itself.\n\nRemoving takes everything this phone keeps for that account.")
                .setOnCancelListener(() -> askedAgain.add(owner))
                .setNegativeButton("Remove", (d, i) -> confirmRemoval(ticket, owner))
                .setPositiveButton("Keep them", (d, i) -> answer(ticket, owner, false)).show();
            return;
        }
        CompletableFuture.supplyAsync(() -> Erasure.partly(getApplicationContext(), prefs(), owner), worker).whenCompleteAsync((partly, failure) -> {
            if (!current(ticket) || !owner.equals(observedScope) || !Erasure.former(prefs()).contains(owner)) return;
            askingAgain = reader.readerDialog().setTitle("Remove the files of " + owner.substring(1) + "?").danger()
                .setMessage("You asked to remove the saved posts, drafts and downloads of " + owner.substring(1) + " from this phone, and that didn't finish. "
                    + (failure == null && !partly ? "What is still here was kept." : "The removal had already begun, so some may be gone. The rest was kept.")
                    + "\n\nRemoving takes everything this phone keeps for that account now, also what was added since.")
                .setOnCancelListener(() -> askedAgain.add(owner))
                .setNegativeButton("Keep them", (d, i) -> answer(ticket, owner, false))
                .setPositiveButton("Remove", (d, i) -> answer(ticket, owner, true)).show();
        }, main);
    }

    /** This removal was perhaps never asked for, so it takes a second answer. */
    private void confirmRemoval(long ticket, String owner) {
        if (!current(ticket) || !owner.equals(observedScope)) return;
        askingAgain = reader.readerDialog().setTitle("Remove the files of " + owner.substring(1) + "?").danger()
            .setMessage("Saved posts, drafts and downloads of this account go from this phone. This can't be undone.")
            .setOnCancelListener(() -> askedAgain.add(owner))
            .setNegativeButton("Keep them", (d, i) -> answer(ticket, owner, false))
            .setPositiveButton("Remove", (d, i) -> answer(ticket, owner, true)).show();
    }

    /** Accounts that saw the warning since this screen was made. */
    private final java.util.Set<String> warned = new java.util.HashSet<>();
    private Panel warning;

    /** An earlier version sent a change that Substack never answered. Only its own account is told. */
    void reviewOldLike() {
        warned.remove(observedScope);
        oldChange();
    }

    private void oldChange() {
        if (warning != null) warning.dismiss();
        warning = null;
        String owner = observedScope;
        if (owner == null || warned.contains(owner) || Erasure.pending(prefs(), owner)) return;
        long ticket = generation;
        CompletableFuture.supplyAsync(() -> java.util.Optional.ofNullable(OldChange.of(getApplicationContext(), owner)), worker).whenCompleteAsync((found, failure) -> {
            if (failure != null || found.isEmpty() || !current(ticket) || !owner.equals(observedScope) || Erasure.closed(owner)) return;
            OldChange change = found.get();
            Panel.Builder ask = reader.readerDialog().setTitle("Not confirmed by Substack")
                .setMessage("Substack never answered " + change.words + " from " + owner.substring(1) + ". It may or may not have worked, and it won't be sent again."
                    + (change.route == null ? "" : " You can look at the page to see."))
                .setOnCancelListener(() -> warned.add(owner))
                .setNegativeButton("Dismiss", (d, i) -> dismiss(ticket, owner, change));
            if (change.route != null) ask.setPositiveButton("Open the page", (d, i) -> {
                if (!current(ticket) || !owner.equals(observedScope)) return;
                warned.add(owner);
                verifiedVisit(change.route, "See if your change is there, then close");
            });
            warning = ask.show();
        }, main);
    }

    /** Hides one warning for the account that is proved once more. */
    private void dismiss(long ticket, String owner, OldChange change) {
        if (!current(ticket)) return;
        session.accountScope("main").whenCompleteAsync((scope, error) -> {
            if (!current(ticket) || !owner.equals(observedScope) || Erasure.closed(owner)) return;
            if (error != null || scope.filter(owner::equals).isEmpty()) { fail(ticket); return; }
            warned.add(owner);
            CompletableFuture.supplyAsync(() -> !Erasure.closed(owner) && change.hide(getApplicationContext(), owner), worker).whenCompleteAsync((hidden, failure) -> {
                if (current(ticket) && (failure != null || !hidden)) reader.notice("The phone couldn't write that down, so you'll see this again");
            }, main);
        }, main);
    }

    /** The answer counts only for the page, account and request it was asked about, proved once more. */
    private void answer(long ticket, String owner, boolean remove) {
        if (!current(ticket)) return;
        session.accountScope("main").whenCompleteAsync((scope, error) -> {
            if (!current(ticket) || !owner.equals(observedScope) || !Erasure.pending(prefs(), owner)) return;
            if (error != null || scope.filter(owner::equals).isEmpty()) { fail(ticket); return; }
            askedAgain.add(owner);
            if (remove) { erase(owner, true); return; }
            CompletableFuture.supplyAsync(() -> Erasure.keep(prefs(), owner), worker).whenCompleteAsync((kept, failure) -> {
                if (failure == null && kept) askedAgain.remove(owner);
                else if (current(ticket)) reader.notice("The phone couldn't write that down. Nothing was removed, and you'll be asked again.");
            }, main);
        }, main);
    }

    private void drawOut() {
        if (outcome == null || outcome == Reader.Left.KEPT) {
            if (openKept() || outcome != null) reader.signedOut(Reader.Left.KEPT, null); else reader.welcome();
        } else {
            String owner = erased;
            boolean again = outcome == Reader.Left.UNSTARTED;
            reader.signedOut(outcome, () -> erase(owner, again));
        }
    }

    /**
     * Removes everything this account kept on the phone and tells what was checked. A new request is written down
     * first. Only then are the open files closed, and only then does anything go. Without a new request it finishes
     * the one that is written down.
     */
    private void erase(String owner, boolean ask) {
        if (!Erasure.begin(owner)) return;
        SharedPreferences prefs = prefs();
        if (out) {
            erased = owner;
            outcome = Reader.Left.REMOVING;
            drawOut();
        }
        android.content.Context app = getApplicationContext();
        CompletableFuture.supplyAsync(() -> !ask || Erasure.ask(prefs, owner), worker).whenCompleteAsync((written, failure) -> {
            if (failure != null || !written) {
                Erasure.end(owner);
                prefs.edit().remove("suspended-" + slot).apply();
                erased(owner, Reader.Left.UNSTARTED);
                return;
            }
            playback.erase(owner);
            if (shelf != null && shelf.owner.equals(owner)) { shelf.close(); shelf = null; }
            if (episodeFiles != null && episodeFiles.owner.equals(owner)) {
                episodeFiles.close();
                episodeFiles = null;
            }
            CompletableFuture.supplyAsync(() -> Erasure.finish(app, prefs, owner), worker).whenCompleteAsync((clean, fault) -> {
                Erasure.end(owner);
                erased(owner, fault == null && clean ? Reader.Left.REMOVED : Reader.Left.PARTLY);
            }, main);
        }, main);
    }

    private void erased(String owner, Reader.Left left) {
        if (isDestroyed()) return;
        if (left == Reader.Left.REMOVED) reader.forget(owner);
        if (out && owner.equals(erased)) {
            outcome = left;
            if (path.equals("/") && !website) drawOut();
        } else if (owner.equals(observedScope)) {
            if (left == Reader.Left.REMOVED) reload(); else heldBack();
        } else if (left == Reader.Left.REMOVED) reader.notice("The saved posts, drafts and downloads you asked to remove are gone");
        else reader.notice(left == Reader.Left.UNSTARTED ? "The phone couldn't write that down, so nothing was removed"
            : "Some files you asked to remove are still on this phone", "Retry", () -> erase(owner, left == Reader.Left.UNSTARTED));
    }

    /** Whether this account's files stay shut because a removal isn't done. Says so, and offers to go on with it. */
    boolean heldBack() {
        String owner = observedScope;
        if (owner == null || !Erasure.closed(owner)) return false;
        if (Erasure.running(owner)) reader.notice("Still removing the files you asked to remove");
        else reader.notice("Some files you asked to remove are still here. Saved posts and drafts open once they're gone.", "Retry",
            () -> { if (Erasure.closed(owner)) erase(owner, false); else reload(); });
        return true;
    }

    boolean shut(String owner) { return Erasure.closed(owner); }

    /** How much the list of saved posts and the kept posts take. Looks at the files behind the page, and answers only while the same account's files are open. */
    /** What this account's own things take on this phone. */
    record Space(long episodes, long saved, long posts, long drafts) {
        long all() { return episodes + saved + posts + drafts; }
    }

    /** Null when nobody can say: the account isn't confirmed, or the phone couldn't read a size. */
    void space(java.util.function.Consumer<Space> done) {
        Shelf open = shelf;
        if (open == null) { done.accept(null); return; }
        long episodes = open.downloads.bytes();
        CompletableFuture.supplyAsync(() -> {
            try {
                return new Space(episodes, Copies.size(new java.io.File(getNoBackupFilesDir(), "shelf-" + open.owner)),
                    open.copies.bytes(), Drafts.bytes(this, open.owner));
            } catch (java.io.IOException | SecurityException unreadable) { return null; }
        }, worker).whenCompleteAsync((size, failure) -> done.accept(failure == null && shelf == open ? size : null), main);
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
                    site(null, "Choose " + title);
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
        site(target, "/sign-in".equals(target) ? "Home opens after you sign in. If it doesn't, tap the bar at the bottom." : "Tap the bar at the bottom to return");
    }

    void site(String target, String detail) { site(target, detail, null, null); }

    private void site(String target, String detail, Leaving leave, Runnable shown) {
        if (session == null || website) return;
        leaving = leave;
        signing = "/sign-in".equals(target);
        returned = false;
        playback.stop();
        dirty = true;
        reader.places.count(-1);
        String wanted = target == null ? path : target;
        trip = leaveFor(signing);
        relayout(true, () -> visit(wanted, detail, leave, shown));
    }

    /**
     * Substack goes to the first address once someone has signed in. The sheet closes as soon as its last address starts
     * to load, so only the page reader goes there, after the first page has finished and shows a signed-in person.
     */
    private static final String LANDING = "/?from=sign-in", SIGNED_IN = "/?from=signed-in";

    private void visit(String target, String detail, Leaving leave, Runnable shown) {
        boolean entering = "/sign-in".equals(target);
        long ticket = generation;
        playback.silent(quiet -> {
            // Nothing was loaded or shown, so nobody can have signed out there.
            if (!quiet && leave != null && leaving == leave) leaving = null;
            if (!current(ticket)) return;
            if (!quiet) {
                read(true);
                playback.unmuted(leave == null ? () -> site(target, detail, null, shown) : null);
                return;
            }
            session.loadPath("main", entering ? "/sign-in?redirect=" + android.net.Uri.encode(LANDING) : target).whenCompleteAsync((ok, failure) -> {
                if (!current(ticket)) return;
                if (failure != null || !ok) fail(ticket);
                else present(ticket, entering, detail, leave, shown);
            }, main);
        });
    }

    private void present(long ticket, boolean entering, String detail, Leaving leave, Runnable shown) {
        if (leave != null) leave.until = SystemClock.elapsedRealtime() + 600_000;
        visit = session.showWebsite("main", new WebsiteSheet("Substack", detail, reader.paper, reader.accent, entering ? SIGNED_IN : ""));
        visit.whenCompleteAsync((opened, error) -> {
            boolean open = error == null && opened;
            if (open && leave != null) leave.opened = true;
            // The sheet writes this too, but the phone's own buttons can cover that line.
            if (open) android.widget.Toast.makeText(this, detail, android.widget.Toast.LENGTH_LONG).show();
            if (open && shown != null) shown.run();
            if (!open && leave != null && leaving == leave) {
                if (current(ticket)) { loseProof(); unsure(); return; }
                leaving = null;
            }
            if (current(ticket) && (error != null || !opened)) read(true);
        }, main);
    }

    /** The account the reader came from, or 0 when this one was never switched to. */
    int cameFrom() {
        int from = prefs().getInt("from", 0);
        return from == slot || !Accounts.valid(from) ? 0 : from;
    }

    /** The person chose this account on the neutral screen. A choice that can't be written opens nothing. */
    void openAccount(int slot) {
        SharedPreferences prefs = prefs();
        CompletableFuture.supplyAsync(() -> Accounts.choose(getApplicationContext(), prefs, slot), worker).whenCompleteAsync((ok, error) -> {
            if (isDestroyed()) return;
            if (error != null || !ok) reader.notice("The phone couldn't write that down. Nothing was opened.");
            else recreate();
        }, main);
    }

    void switchAccount(int slot) {
        if (!Accounts.valid(slot)) return;
        loseProof();
        playback.leave();
        if (episodeFiles != null) episodeFiles.close();
        switching = true;
        int previous = this.slot;
        CompletableFuture.supplyAsync(() -> Accounts.move(getApplicationContext(), prefs(), slot, previous), worker)
            .whenCompleteAsync((ok, error) -> {
                if (isDestroyed()) return;
                if (error != null || !ok) { switching = false; disconnect(); }
                else recreate();
            }, main);
    }

    void fail(long ticket) {
        if (!current(ticket)) return;
        rememberEditor();
        loseProof(offline() && leaving == null);
        // Without a connection the last account is still the one here. Otherwise nothing proves it any more.
        if (leaving != null) { unsure(); return; }
        if (!offline() || !openKept()) unprove();
        reader.message(offline() ? "You’re offline. Check your connection." : "Couldn’t read this page. Check the original on Substack.", true);
    }

    /** This browser can't mute its pages, and a page behind the reader must never sound. So the page goes. */
    void unsilenced(boolean refused) {
        disconnect();
        if (disconnected && refused) reader.loud();
    }

    private void disconnect() {
        if (isDestroyed() || disconnected || switching) return;
        rememberEditor();
        disconnected = true;
        playback.leave();
        loseProof();
        if (episodeFiles != null) episodeFiles.close();
        disconnectPage();
        reader.reconnect();
    }

    private void close() {
        loseProof();
        if (episodeFiles != null) episodeFiles.close();
        closePage();
    }

    /** Ends the browser session and keeps the reader on the screen. */
    private void disconnectPage() {
        closePage();
        if (reader.screen.getParent() instanceof android.view.ViewGroup parent) parent.removeView(reader.screen);
        root.removeAllViews();
        root.addView(reader.screen);
    }

    private void closePage() {
        link = null;
        try { if (signals != null) signals.close(); } catch (IOException ignored) { }
        signals = null;
        if (session != null) session.close();
        session = null;
        here = null;
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("picking", picking);
        if (switching) return;
        out.putInt("slot", slot);
        if (sensitive(path) || path.startsWith("/search/") || history.stream().anyMatch(route -> route.startsWith("/search/"))) return;
        out.putString("route", reopen.isEmpty() ? path : reopen);
        out.putString("owner", observedScope != null ? observedScope : reopen.isEmpty() ? keeper() : reopenFor);
        java.util.ArrayList<String> behind = new java.util.ArrayList<>(history);
        if (!reopen.isEmpty()) behind.add(path);
        out.putStringArrayList("history", behind);
        reader.savePosition(out);
    }

    @Override public void onConfigurationChanged(android.content.res.Configuration config) {
        super.onConfigurationChanged(config);
        if (reader != null && reader.refreshMetrics()) playback.refreshMetrics();
    }

    @Override protected void onStart() {
        super.onStart();
        started = true;
        playback.shown();
        refill();
        read(false);
    }

    /** Leaving takes everything off the screen, and before there is a browser no answer will bring anything back. */
    private void refill() {
        if (session != null || disconnected || reader.screen.getParent() == null || !reader.bare()) return;
        if (setup) reader.welcome(); else reader.message("Opening Substack…", false);
    }

    private SharedPreferences interruption(String owner) {
        return Prefs.of(this, "editor-interruption-" + owner);
    }

    void rememberEditor() {
        // A stopped window can lose account proof before the activity receives onStop.
        // Store only the editor kind. The draft itself remains in the owner's existing store.
        if (!switching && !website && observedScope != null && !Erasure.closed(observedScope)) {
            boolean article = articleDraft != null && articleDraft.editing();
            boolean note = draft != null && draft.editing();
            boolean reply = reader.talk.editing();
            if (article || note || reply) interruption(observedScope).edit().putBoolean("reply", reply)
                .putBoolean("article", article).putInt("articleIndex", article ? articleDraft.index : 0).putBoolean("note", note).apply();
        }
    }

    @Override protected void onPause() {
        cancelPostLink();
        playback.leaving(); // Whatever is in front now, nothing plays or starts behind it.
        reader.leaving();
        rememberEditor();
        if (draft != null) draft.flush();
        if (articleDraft != null) articleDraft.flush();
        reader.talk.flush();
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

    /** Home and the recent apps come here before the window goes. */
    @Override protected void onUserLeaveHint() {
        playback.leaving();
        reader.leaving();
        super.onUserLeaveHint();
    }

    @Override protected void onStop() {
        started = returned = false;
        swiping(false);
        startupVisit = null;
        if (phone && !website) { // A visit that never came to the screen isn't picked up later.
            mounted = null;
            signing = false;
        }
        playback.hide();
        reader.hush();
        reader.leaving();
        loseProof();
        super.onStop();
    }
    @Override protected void onDestroy() {
        pages.close();
        close();
        playback.close();
        handler.removeCallbacksAndMessages(null);
        reader.artwork.close();
        super.onDestroy();
    }
}
