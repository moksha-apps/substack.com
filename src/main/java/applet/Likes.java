package applet;

import android.content.SharedPreferences;
import android.os.SystemClock;
import computer.nirvana.moksha.javasdk.ActionHandle;
import computer.nirvana.moksha.runtime.Submission;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import org.json.JSONObject;

/** One durable decision per item. Recovery only reads a receipt or reviews an earlier decision. */
final class Likes {
    private final MainActivity app;
    private final Executor worker;
    private final Map<String, Attempt> waiting = new HashMap<>();
    private final Set<String> unreadable = new HashSet<>();
    private final Map<String, Change> confirmed = new HashMap<>();
    private final ArrayDeque<Attempt> recover = new ArrayDeque<>();
    private String owner, preparing;
    private long generation, epoch;
    private SharedPreferences store;
    private boolean ready, damaged;
    private ActionHandle handle;

    Likes(MainActivity app, Executor worker) {
        this.app = app;
        this.worker = worker;
    }

    private record Change(String control, boolean on, long before) {}

    private static final class Attempt {
        final Submission action;
        final String key, item;
        final boolean on;
        boolean checked, busy, canReview;

        Attempt(Submission action, String item, boolean on) {
            this.action = action;
            this.key = action.getTarget();
            this.item = item;
            this.on = on;
        }

        String encoded(boolean review) {
            return String.join("|", action.getContext(), action.getCommand(), key, action.getSubmissionId(),
                action.getAttemptId(), action.getBeforeRevision(), item, on ? "1" : "0", review ? "1" : "0");
        }

        static Attempt read(String key, String[] parts) {
            if (parts.length != 9 || !parts[7].matches("[01]") || !parts[8].matches("[01]"))
                throw new IllegalArgumentException();
            Attempt found = new Attempt(new Submission(parts[0], parts[1], key, parts[3], parts[4], parts[5]),
                parts[6], parts[7].equals("1"));
            found.checked = parts[8].equals("1");
            return found;
        }
    }

    /** Keep malformed entries intact. Restrict the block to one item only if all three identifiers agree. */
    private record Recovery(List<Attempt> attempts, Set<String> unreadable, boolean damaged) {}

    private Recovery load(SharedPreferences disk, String file) {
        if (Prefs.unreadable(app, file)) return null;
        List<Attempt> attempts = new ArrayList<>();
        Set<String> unreadable = new HashSet<>();
        boolean damaged = false;
        for (var entry : disk.getAll().entrySet()) {
            String key = entry.getKey();
            String[] parts = entry.getValue() instanceof String value ? value.split("\\|", 10) : new String[0];
            if (parts.length < 7 || key == null || !parts[0].equals("main") || !parts[1].equals("setLiked") ||
                !key.equals(parts[2]) || !MainActivity.isDetail(parts[6]) || !key.equals(Reaction.key(parts[6]))) {
                damaged = true;
                continue;
            }
            try { attempts.add(Attempt.read(key, parts)); }
            catch (IllegalArgumentException bad) { unreadable.add(key); }
        }
        return new Recovery(attempts, unreadable, damaged);
    }

    void release() {
        epoch++;
        if (handle != null) handle.cancel();
        owner = preparing = null;
        store = null;
        handle = null;
        ready = damaged = false;
        waiting.clear();
        unreadable.clear();
        recover.clear();
        confirmed.clear();
    }

    void open(String scope, long ticket) {
        release();
        long pass = epoch;
        owner = scope;
        generation = ticket;
        String file = "likes-" + scope;
        SharedPreferences disk = store = Prefs.of(app, file);
        CompletableFuture.supplyAsync(() -> load(disk, file), worker).whenCompleteAsync((values, failure) -> {
            if (!current(pass)) return;
            damaged = failure != null || values == null || values.damaged();
            if (values != null) {
                unreadable.addAll(values.unreadable());
                for (Attempt found : values.attempts()) {
                    waiting.put(found.key, found);
                    recover.add(found);
                }
            }
            ready = true;
            if (damaged || !unreadable.isEmpty() || !waiting.isEmpty()) app.reader.cards.likesChanged();
            next();
        }, app.main);
    }

    private boolean current(long pass) {
        return epoch == pass && owner != null && owner.equals(app.owner()) && app.current(generation) &&
            !app.shut(owner) && app.reader.proven();
    }

    static boolean available(JSONObject row) {
        return !row.optString("likeControl").isEmpty() && row.has("liked") && MainActivity.isDetail(row.optString("target"));
    }

    Boolean state(String key, JSONObject row) {
        Change change = confirmed.get(key);
        if (change != null && change.control.equals(row.optString("likeControl")) && row.optLong("likedAt") <= change.before)
            return change.on;
        return Reaction.LIKE.on(row);
    }

    boolean websiteOnly(String key) { return damaged || unreadable.contains(key); }

    String status(String key) {
        if (key == null) return "";
        if (key.equals(preparing)) return "Checking";
        if (unreadable.contains(key)) return "Not confirmed";
        Attempt existing = waiting.get(key);
        return existing == null ? "" : existing.busy ? "Checking" : "Not confirmed";
    }

    private boolean currentPage(long pass) {
        return current(pass) && app.inFront() && !app.reader.previewing() && !app.reader.opensCopy() &&
            app.path.equals(app.reader.destination);
    }

    /** Retained lists can still draw during a refresh. Their controls cannot authorize a write. */
    private boolean live(long pass, String item, String control) {
        if (!currentPage(pass)) return false;
        if (item.equals(app.path) && app.reader.article && app.reader.page != null &&
                item.equals(app.reader.page.optString("path"))) {
            JSONObject about = app.reader.page.optJSONObject("about");
            return about != null && about.has("liked") && !control.isEmpty() && control.equals(about.optString("likeControl"));
        }
        var rows = app.reader.rows();
        for (int i = 0; rows != null && i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row != null && item.equals(row.optString("target")) && available(row) &&
                    control.equals(row.optString("likeControl"))) return true;
        }
        return false;
    }

    private boolean onScreen(long pass, String item) {
        if (!currentPage(pass) || !MainActivity.isDetail(item)) return false;
        if (item.equals(app.path) && app.reader.article && app.reader.page != null &&
            item.equals(app.reader.page.optString("path"))) return true;
        var rows = app.reader.rows();
        for (int i = 0; rows != null && i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row != null && item.equals(row.optString("target"))) return true;
        }
        return false;
    }

    /** This visit cannot send input or retire a damaged receipt. */
    private void inspect(long pass, String item, JSONObject row) {
        if (!onScreen(pass, item)) { moved(); return; }
        app.reader.readerDialog().setTitle("Check your like on Substack")
            .setMessage(excerpt(row) + "\n\nThis phone can’t read an earlier Like record. " +
                "Check the original before making any change. Opening it won’t send a like.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Check on Substack", (panel, which) -> {
                if (!current(pass)) return;
                if (onScreen(pass, item)) app.verifiedVisit(item, "Check whether you already liked this item.");
                else moved();
            }).show();
    }

    boolean choose(JSONObject row) {
        String item = row.optString("target"), key = Reaction.key(item);
        if (key == null) return false;
        if (!ready) {
            app.reader.notice("Still checking your account.");
            return true;
        }
        if (key.equals(preparing) || app.heldBack()) return true;
        Attempt pending = waiting.get(key);
        if (pending != null) {
            if (pending.busy) app.reader.notice("Still checking this like.");
            else review(pending, row);
            return true;
        }
        long pass = epoch;
        if (websiteOnly(key)) { inspect(pass, item, row); return true; }
        if (!available(row)) return false;
        String control = row.optString("likeControl");
        if (!live(pass, item, control)) { moved(); return true; }
        boolean on = !Boolean.TRUE.equals(state(key, row));
        String noun = key.startsWith("c-") ? "note" : "post";
        app.reader.readerDialog().setTitle(on ? "Like this " + noun + "?" : "Remove your like?")
            .setMessage(excerpt(row) + (on ? "\n\nOther people can see your like on Substack." : ""))
            .setNegativeButton("Cancel", null)
            .setPositiveButton(on ? "Like" : "Remove like", (panel, which) -> {
                if (!current(pass)) return;
                if (!live(pass, item, control)) { moved(); return; }
                if (!websiteOnly(key) && !waiting.containsKey(key) && !key.equals(preparing))
                    begin(pass, item, key, control, on, row.optLong("likedAt"));
            }).show();
        return true;
    }

    private static String excerpt(JSONObject row) {
        String text = row.optString("headline", row.optString("text")).strip();
        if (text.length() > 180) text = text.substring(0, 179).stripTrailing() + "…";
        String author = row.optString("author", row.optString("by"));
        return author.isEmpty() ? text : author + "\n" + text;
    }

    private void moved() {
        app.reader.notice("The item changed. Check it before trying again.", "Refresh", app::reload);
    }

    private void begin(long pass, String item, String key, String control, boolean on, long before) {
        if (preparing != null || handle != null) { app.reader.notice("Let the previous like finish first."); return; }
        preparing = key;
        app.reader.cards.likesChanged();
        long deadline = SystemClock.elapsedRealtime() + 7000;
        String scope = owner, source = app.path;
        SharedPreferences disk = store;
        app.session.actionRevision("main", "setLiked", key).whenCompleteAsync((revision, error) -> {
            if (!current(pass)) return;
            if (error != null || revision == null || !live(pass, item, control) || !source.equals(app.path)) {
                stopped(); return;
            }
            Submission action = new Submission("main", "setLiked", key, UUID.randomUUID().toString(),
                UUID.randomUUID().toString(), revision);
            Attempt attempt = new Attempt(action, item, on);
            String initial = attempt.encoded(false);
            CompletableFuture.supplyAsync(() -> {
                if (Erasure.closed(scope) || disk.contains(key)) return false;
                if (OldChange.blocksLike(app, scope, key)) return null;
                return disk.edit().putString(key, initial).commit();
            }, worker).whenCompleteAsync((saved, failure) -> {
                if (failure != null || !Boolean.TRUE.equals(saved)) {
                    if (current(pass)) {
                        preparing = null;
                        app.reader.cards.likesChanged();
                        if (failure == null && saved == null) app.reviewOldLike();
                        else app.reader.notice("Couldn't record this like on the phone. Nothing was sent.");
                    }
                    return;
                }
                if (!current(pass)) { discard(disk, key, initial); return; }
                app.session.accountScope("main").whenCompleteAsync((proof, trouble) -> {
                    if (!live(pass, item, control) || trouble != null || proof.filter(scope::equals).isEmpty() ||
                            SystemClock.elapsedRealtime() > deadline || !source.equals(app.path) || Panel.up()) {
                        discard(disk, key, initial);
                        if (current(pass)) {
                            stopped();
                            if (trouble != null || proof.filter(scope::equals).isEmpty()) app.fail(generation);
                        }
                        return;
                    }
                    submitting(attempt, pass, source, control, before);
                }, app.main);
            }, app.main);
        }, app.main);
    }

    private void stopped() {
        preparing = null;
        app.reader.cards.likesChanged();
        moved();
    }

    /** Only a known pre-dispatch refusal can remove a key without review. */
    private void discard(SharedPreferences disk, String key, String expected) {
        worker.execute(() -> {
            if (expected.equals(disk.getString(key, ""))) disk.edit().remove(key).commit();
        });
    }

    private void submitting(Attempt attempt, long pass, String source, String control, long before) {
        String args = new JSONObject(Map.of("item", attempt.item, "on", attempt.on, "source", source, "control", control)).toString();
        preparing = null;
        attempt.busy = true;
        waiting.put(attempt.key, attempt);
        try { handle = app.send(attempt.action, args); }
        catch (IllegalStateException unavailable) { uncertain(attempt, false); return; }
        handle.getOutcome().whenCompleteAsync((receipt, problem) -> {
            if (!current(pass)) return;
            handle = null;
            if (problem != null || receipt == null) { uncertain(attempt, false); return; }
            if ("confirmed".equals(receipt.getStatus())) {
                confirmed.put(attempt.key, new Change(control, attempt.on, before));
                app.reader.notice(attempt.on ? "Liked" : "Like removed");
            } else if ("rejected".equals(receipt.getStatus())) app.reader.notice("Substack declined this change.");
            else if ("cancelled".equals(receipt.getStatus())) moved();
            settle(attempt, receipt.getStatus());
        }, app.main);
    }

    private void next() {
        while (!recover.isEmpty()) {
            Attempt attempt = recover.removeFirst();
            if (waiting.get(attempt.key) == attempt && !attempt.busy) { check(attempt); return; }
        }
    }

    private void check(Attempt attempt) {
        long pass = epoch;
        attempt.busy = true;
        attempt.canReview = false;
        app.reader.cards.likesChanged();
        if (attempt.checked) { reviewReceipt(attempt); return; }
        app.session.lookup(attempt.action).whenCompleteAsync((receipt, failure) -> {
            if (!current(pass)) return;
            if (failure != null) { uncertain(attempt, false); return; }
            if (receipt.isEmpty()) { uncertain(attempt, true); return; }
            settle(attempt, receipt.get().getStatus());
        }, app.main);
    }

    private void settle(Attempt attempt, String status) {
        switch (status) {
            case "confirmed", "rejected", "cancelled" -> reviewReceipt(attempt);
            default -> uncertain(attempt, "uncertain".equals(status));
        }
    }

    private void uncertain(Attempt attempt, boolean reviewable) {
        attempt.busy = false;
        attempt.canReview = reviewable;
        app.reader.cards.likesChanged();
        app.reader.notice("Like not confirmed. Tap the heart to review it.");
        next();
    }

    private void review(Attempt attempt, JSONObject row) {
        long pass = epoch;
        // Inbox and Home can show one post under different routes. Only review accepts an
        // alternate route. Dispatch and the stored receipt keep the address of the original tap.
        String control = row.optString("likeControl"), item = row.optString("target");
        boolean exact = MainActivity.isDetail(item) && attempt.key.equals(Reaction.key(item)) && live(pass, item, control);
        var dialog = app.reader.readerDialog().setTitle("Like not confirmed")
            .setMessage((attempt.on ? "Your like may have gone through." : "Your like may have been removed.") +
                (exact ? "\n\n" + excerpt(row) + (row.optBoolean("liked") ? "\nLast seen as liked." : "\nLast seen without your like.") +
                    (attempt.canReview ? "\n\nReviewing this clears the warning. It won't change the like." : "") :
                    "\n\nCheck the original item before changing it again."))
            .setNegativeButton("Close", null)
            .setPositiveButton("Check again", (panel, which) -> {
                if (current(pass) && waiting.get(attempt.key) == attempt && !attempt.busy) check(attempt);
            });
        if (exact && attempt.canReview) dialog.setNeutralButton("I've reviewed it", (panel, which) -> {
            if (!current(pass) || waiting.get(attempt.key) != attempt || attempt.busy || !attempt.canReview) return;
            if (live(pass, item, control)) reviewReceipt(attempt);
            else moved();
        });
        dialog.show();
    }

    private void reviewReceipt(Attempt attempt) {
        long pass = epoch;
        SharedPreferences disk = store;
        String scope = owner;
        attempt.busy = true;
        CompletableFuture.supplyAsync(() -> !Erasure.closed(scope) &&
            disk.edit().putString(attempt.key, attempt.encoded(true)).commit(), worker).whenCompleteAsync((saved, failure) -> {
                if (!current(pass)) return;
                if (failure != null || !Boolean.TRUE.equals(saved)) { uncertain(attempt, false); return; }
                attempt.checked = true;
                app.session.markReviewed(attempt.action).whenCompleteAsync((result, error) -> {
                    if (!current(pass)) return;
                    if (error != null) { uncertain(attempt, false); return; }
                    discard(disk, attempt.key, attempt.encoded(true));
                    waiting.remove(attempt.key);
                    app.reader.cards.likesChanged();
                    next();
                }, app.main);
            }, app.main);
    }
}
