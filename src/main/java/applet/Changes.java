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
 * Likes, restacks and follows sent through Substack's own buttons.
 *
 * <p>The new state shows at once and is kept only when Substack answers. One change runs at a time.
 * Its key is written to disk first, so a change cut off by a restart is looked up and never sent twice.
 */
final class Changes {
    enum Kind {
        LIKE("like", "unlike", "liked", "likes"),
        RESTACK("restack", "unrestack", "restacked", "restacks"),
        FOLLOW("follow", "unfollow", "follows", "followers");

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

    interface Listener {
        void moved(Kind kind, String key);
        void refused(Kind kind, String key, boolean unsure);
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

    Changes(Context context, String owner, Session session, Executor main, Executor worker, BooleanSupplier live, Listener listener) {
        this.session = session;
        this.main = main;
        this.worker = worker;
        this.live = live;
        this.listener = listener;
        store = context.getSharedPreferences("changes-" + owner, Context.MODE_PRIVATE);
        if (store.contains("pending")) recover();
    }

    /** What to draw: a change still being sent or just confirmed, else what the page says. */
    boolean on(Kind kind, String key, boolean page) {
        Boolean value = shown.get(kind + key);
        return value == null ? page : value;
    }

    int count(Kind kind, String key, int count, boolean page) {
        return Math.max(0, count + (on(kind, key, page) ? 1 : 0) - (page ? 1 : 0));
    }

    boolean sending(Kind kind, String key) { return (kind + key).equals(sending); }

    /** The page has caught up, so its own value can be drawn again. */
    void seen(Kind kind, String key, boolean page) {
        if (!sending(kind, key) && Boolean.valueOf(page).equals(shown.get(kind + key))) shown.remove(kind + key);
    }

    /** False when another change is still waiting for Substack. The last argument runs once Substack has answered yes. */
    boolean set(Kind kind, String key, boolean on, Runnable confirmed) {
        if (sending != null || store.contains("pending") || !live.getAsBoolean()) return false;
        Boolean before = shown.get(kind + key);
        sending = kind + key;
        shown.put(sending, on);
        listener.moved(kind, key);
        String target = (on ? kind.on : kind.off) + ":" + key;
        session.actionRevision("main", "act", target).whenCompleteAsync((revision, failure) -> {
            if (!live.getAsBoolean()) return;
            if (failure != null) { undo(kind, key, before, false); return; }
            String id = UUID.randomUUID().toString(), attempt = UUID.randomUUID().toString();
            write(String.join(",", target, id, attempt, revision), false).whenCompleteAsync((saved, error) -> {
                if (!live.getAsBoolean()) return;
                if (error != null || !saved) { undo(kind, key, before, false); return; }
                Submission action = new Submission("main", "act", target, id, attempt, revision);
                session.perform(action, "{}", TEXT).getOutcome().whenCompleteAsync((receipt, problem) -> {
                    if (!live.getAsBoolean()) return;
                    String status = problem != null || receipt == null ? "dispatched" : receipt.getStatus();
                    if ("confirmed".equals(status)) {
                        sending = null;
                        listener.moved(kind, key);
                        finish(action);
                        if (confirmed != null) confirmed.run();
                    } else if ("dispatched".equals(status)) undo(kind, key, before, true);
                    else {
                        undo(kind, key, before, false);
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
        String[] part = store.getString("pending", "").split(",", -1);
        if (part.length != 4) { store.edit().clear().apply(); return; }
        Submission action = new Submission("main", "act", part[0], part[1], part[2], part[3]);
        if (store.getBoolean("reviewed", false)) { finish(action); return; }
        session.lookup(action).whenCompleteAsync((receipt, error) -> {
            if (!live.getAsBoolean() || error != null) return;
            if (receipt.isEmpty()) store.edit().clear().apply();
            else if (!"dispatched".equals(receipt.get().getStatus())) finish(action);
        }, main);
    }

    boolean unsettled() { return sending == null && store.contains("pending"); }

    /** The person has looked at the page, so an unanswered change no longer blocks the next one. */
    void looked() {
        String[] part = store.getString("pending", "").split(",", -1);
        if (sending == null && part.length == 4) finish(new Submission("main", "act", part[0], part[1], part[2], part[3]));
    }

    private void undo(Kind kind, String key, Boolean before, boolean unsure) {
        sending = null;
        if (before == null) shown.remove(kind + key); else shown.put(kind + key, before);
        listener.moved(kind, key);
        listener.refused(kind, key, unsure);
    }

    private void finish(Submission action) {
        write(null, true).whenCompleteAsync((saved, failure) -> {
            if (!live.getAsBoolean() || failure != null || !saved) return;
            session.markReviewed(action).whenCompleteAsync((receipt, error) -> {
                if (error == null && live.getAsBoolean()) store.edit().clear().apply();
            }, main);
        }, main);
    }

    private CompletableFuture<Boolean> write(String pending, boolean reviewed) {
        return CompletableFuture.supplyAsync(() -> {
            SharedPreferences.Editor edit = store.edit().putBoolean("reviewed", reviewed);
            if (pending != null) edit.putString("pending", pending);
            return edit.commit();
        }, worker);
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
