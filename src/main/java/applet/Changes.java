package applet;

import android.content.Context;
import android.content.SharedPreferences;
import computer.nirvana.moksha.client.Codec;
import computer.nirvana.moksha.javasdk.Session;
import computer.nirvana.moksha.runtime.Submission;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;

/**
 * Likes and restacks sent through Substack's own buttons.
 *
 * <p>The new state shows at once and is kept only when Substack answers. One change runs at a time.
 * Its key is written to disk first, so a change cut off by a restart is looked up and never sent twice.
 */
final class Changes {
    enum Kind {
        LIKE("like", "unlike", "liked", "likes"),
        RESTACK("restack", "unrestack", "restacked", "restacks");

        final String on, off, field, count;

        Kind(String on, String off, String field, String count) {
            this.on = on;
            this.off = off;
            this.field = field;
            this.count = count;
        }

        static Kind of(String op) {
            for (Kind kind : values()) if (kind.on.equals(op) || kind.off.equals(op)) return kind;
            return LIKE;
        }
    }

    /** Whether the page can prove that its button belongs to this item. */
    static boolean offered(Kind kind, org.json.JSONObject row) { return java.util.Arrays.asList(row.optString("acts").split(",")).contains(kind.on); }

    interface Listener {
        void moved(Kind kind, String key);
        void refused(Kind kind, String key, String where, boolean unsure);
    }

    private static final Codec<String> TEXT = new Codec<>() {
        @Override public String encode(String value) { return value; }
        @Override public String decode(String value) { return value; }
    };

    private final Session session;
    private final SharedPreferences store;
    private final Executor main, worker;
    private final BooleanSupplier live;
    private final Listener listener;
    private final Map<String, Boolean> shown = new HashMap<>();
    private String sending;
    private boolean settling;

    Changes(Context context, String owner, Session session, Executor main, Executor worker, BooleanSupplier live, Listener listener) {
        this.session = session;
        this.main = main;
        this.worker = worker;
        this.live = live;
        this.listener = listener;
        store = context.getSharedPreferences("changes-" + owner, Context.MODE_PRIVATE);
        if (store.contains("pending")) recover();
    }

    /** What to draw: a change still being sent or just confirmed, else what the page says. Null when nobody knows. */
    Boolean on(Kind kind, String key, Boolean page) {
        Boolean value = shown.get(kind + key);
        return value == null ? page : value;
    }

    int count(Kind kind, String key, int count, Boolean page) {
        return page == null ? count : Math.max(0, count + (on(kind, key, page) ? 1 : 0) - (page ? 1 : 0));
    }

    boolean sending(Kind kind, String key) { return (kind + key).equals(sending); }

    /** The page has caught up, so its own value can be drawn again. Asked is when the page requested that value. */
    void seen(Kind kind, String key, Boolean page, long asked) {
        if (page == null || sending(kind, key)) return;
        if (page.equals(shown.get(kind + key))) shown.remove(kind + key);
        // Only what Substack was asked after the change went unanswered can settle it. A row drawn again can't.
        long since = store.getLong("unanswered", Long.MAX_VALUE);
        Submission waiting = settling || sending != null || asked <= since ? null : pending();
        if (waiting != null && waiting.getTarget().equals((page ? kind.on : kind.off) + ":" + key)) {
            settling = true;
            finish(waiting);
        }
    }

    /** False when another change is still waiting for Substack. The last argument runs once Substack has answered yes. */
    boolean set(Kind kind, String key, String where, boolean on, Runnable confirmed) {
        if (sending != null || store.contains("pending") || !live.getAsBoolean()) return false;
        Boolean before = shown.get(kind + key);
        sending = kind + key;
        shown.put(sending, on);
        settling = false;
        listener.moved(kind, key);
        String target = (on ? kind.on : kind.off) + ":" + key;
        session.actionRevision("main", "act", target).whenCompleteAsync((revision, failure) -> {
            if (!live.getAsBoolean()) return;
            if (failure != null) { undo(kind, key, where, before, false); return; }
            String id = UUID.randomUUID().toString(), attempt = UUID.randomUUID().toString();
            write(String.join(",", target, id, attempt, revision), where).whenCompleteAsync((saved, error) -> {
                if (!live.getAsBoolean()) return;
                if (error != null || !saved) { undo(kind, key, where, before, false); return; }
                Submission action = new Submission("main", "act", target, id, attempt, revision);
                session.perform(action, "{}", TEXT).getOutcome().whenCompleteAsync((receipt, problem) -> {
                    if (!live.getAsBoolean()) return;
                    String status = problem != null || receipt == null ? "dispatched" : receipt.getStatus();
                    if ("confirmed".equals(status)) {
                        sending = null;
                        listener.moved(kind, key);
                        finish(action);
                        if (confirmed != null) confirmed.run();
                    } else if ("dispatched".equals(status)) undo(kind, key, where, before, true);
                    else {
                        undo(kind, key, where, before, false);
                        if ("cancelled".equals(status)) recover();
                        else finish(action);
                    }
                }, main);
            }, main);
        }, main);
        return true;
    }

    /** Settles an earlier change that got no answer. It only reads the result. */
    void recover() {
        Submission action = pending();
        if (action == null) { store.edit().clear().apply(); return; }
        // Follows are chosen on Substack's own page now. An old one left here can't be sent again.
        if (store.getBoolean("reviewed", false) || action.getTarget().contains("follow:")) { finish(action); return; }
        session.lookup(action).whenCompleteAsync((receipt, error) -> {
            if (!live.getAsBoolean() || error != null) return;
            if (receipt.isEmpty()) forget(action);
            else if ("dispatched".equals(receipt.get().getStatus())) {
                if (!store.contains("unanswered")) store.edit().putLong("unanswered", System.currentTimeMillis()).apply();
            } else if (!"dispatched".equals(receipt.get().getStatus())) finish(action);
        }, main);
    }

    boolean unsettled() { return sending == null && store.contains("pending"); }

    /** Where the unanswered change can be checked. */
    String where() {
        String[] part = store.getString("pending", "").split("[:,]", 3);
        String key = part.length < 2 ? "" : part[1], kept = store.getString("where", "");
        return !kept.isEmpty() ? kept : place(key);
    }

    private static String place(String key) {
        return key.startsWith("p-") ? "/home/post/" + key : "/note/" + key;
    }

    /** Names the unanswered change, so an answer about it can't settle another one. */
    String unanswered() { return unsettled() && !settling ? store.getString("pending", "") : ""; }

    /** What the unanswered change was, as a word. */
    String word() { return store.getString("pending", "").split(":", 2)[0]; }

    /** The person looked at the item on Substack and says so. That closes this change and no other. */
    void reviewed(String asked) {
        Submission action = pending();
        if (action != null && !settling && asked.equals(unanswered())) { settling = true; finish(action); }
    }

    private Submission pending() {
        String[] part = store.getString("pending", "").split(",", -1);
        return part.length != 4 ? null : new Submission("main", "act", part[0], part[1], part[2], part[3]);
    }

    /** Drops the record of this change only. A newer one stays. */
    private void forget(Submission action) {
        Submission now = pending();
        if (now != null && now.equals(action)) store.edit().clear().apply();
    }

    private void undo(Kind kind, String key, String where, Boolean before, boolean unsure) {
        sending = null;
        if (unsure) store.edit().putLong("unanswered", System.currentTimeMillis()).apply();
        if (before == null) shown.remove(kind + key); else shown.put(kind + key, before);
        listener.moved(kind, key);
        listener.refused(kind, key, where == null ? place(key) : where, unsure);
    }

    private void finish(Submission action) {
        CompletableFuture.supplyAsync(() -> action.equals(pending()) && store.edit().putBoolean("reviewed", true).commit(), worker)
            .whenCompleteAsync((saved, failure) -> {
                if (!live.getAsBoolean() || failure != null || !saved) { settling = false; return; }
                session.markReviewed(action).whenCompleteAsync((receipt, error) -> {
                    if (error == null && live.getAsBoolean()) forget(action); else settling = false;
                }, main);
            }, main);
    }

    private CompletableFuture<Boolean> write(String pending, String where) {
        return CompletableFuture.supplyAsync(() -> store.edit().putBoolean("reviewed", false).remove("unanswered").putString("pending", pending)
            .putString("where", where == null ? "" : where).commit(), worker);
    }

    /** The post or note a row opens, as its change key. Null for anything else. */
    static String key(String target) {
        if (target == null) return null;
        java.util.regex.Matcher note = java.util.regex.Pattern.compile("/note/(c-\\d{1,18})(?:[/?#]|$)").matcher(target);
        if (note.find()) return note.group(1);
        java.util.regex.Matcher post = java.util.regex.Pattern.compile("^/(?:home|inbox)/post/(?:p-)?(\\d{1,18})(?:[/?#]|$)").matcher(target);
        return post.find() ? "p-" + post.group(1) : null;
    }
}
