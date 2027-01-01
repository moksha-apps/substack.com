package applet;

import android.content.SharedPreferences;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import org.json.JSONObject;

/** A manual paste can outlive this editor. Require a review before copying the same reply again. */
final class ReplyReview {
    private final MainActivity app;
    private final Reader reader;
    private final SharedPreferences drafts;
    private final Executor worker;
    private final String owner, route, id, key, marker, original, author, excerpt;
    private final long ticket, proof;
    private final EditText input;
    private final TextView status;
    private final boolean chat;
    final TextView button;
    private int revision;
    private boolean busy;

    static String marker(String key) { return "review-" + key; }

    ReplyReview(Reader reader, String id, JSONObject row, SharedPreferences drafts, String key, Executor worker,
                EditText input, TextView status, Consumer<Runnable> keep) {
        this.reader = reader;
        this.id = id;
        this.drafts = drafts;
        this.key = key;
        this.worker = worker;
        this.input = input;
        this.status = status;
        app = reader.app;
        ticket = app.generation;
        proof = reader.proofs();
        owner = app.owner();
        route = reader.destination;
        marker = marker(key);
        original = drafts.getString(marker, "");
        author = row.optString("author", "Comment");
        excerpt = row.optString("text");
        chat = MainActivity.chatThread(id);
        button = reader.kit.button("Review", null, Kit.Look.FILLED, true, () -> keep.accept(this::show));
        refresh();
    }

    void changed() { revision++; refresh(); }

    private void refresh() {
        boolean pending = drafts.contains(marker);
        button.setText(pending ? "Check" : "Review");
        Kit.enable(button, !busy && (pending || !input.getText().toString().isBlank()));
        if (!busy && pending) status.setText("Delivery not confirmed. Check the conversation before copying again.");
    }

    private boolean live() {
        if (owner == null || !owner.equals(app.owner()) || proof != reader.proofs() || !app.current(ticket) ||
            !app.inFront() || !Panel.front(input) || app.shut(owner) || !reader.proven() || reader.previewing() ||
            !route.equals(app.path) || !route.equals(reader.destination) || reader.opensCopy()) return false;
        JSONObject row = reader.talk.selected(id);
        return row != null && author.equals(row.optString("author", "Comment")) && excerpt.equals(row.optString("text"));
    }

    private void show() {
        if (busy) return;
        if (!live()) { status.setText("The conversation changed. Open it again to review your draft."); return; }
        String attempt = drafts.getString(marker, "");
        boolean pending = drafts.contains(marker);
        if (pending && (attempt.length() < 37 || attempt.charAt(36) != '\n')) {
            status.setText("The earlier copy could not be read. Check the original conversation on Substack.");
            return;
        }
        String text = pending ? ReplyDraft.previous(attempt) : input.getText().toString();
        if (text.isBlank() && !pending) return;
        int rev = revision;
        Kit kit = reader.kit;
        LinearLayout body = kit.column();
        body.setPadding(kit.dp(18), kit.dp(4), kit.dp(18), kit.dp(12));
        body.addView(kit.text((chat ? "To " : "Reply to ") + author, 16, 700, kit.p.ink));
        if (!chat) body.addView(Kit.clamp(kit.note(excerpt), 3));
        body.addView(kit.line("draft", pending ? "Previously prepared" : "Your draft", null, null, null));
        body.addView(kit.text(text.isEmpty() ? "Earlier text deleted" : text, 16, 400, kit.p.ink));
        String detail = pending ? "Check the conversation for a duplicate. Reviewing keeps your draft and confirms no delivery."
            : "This copies your text to the clipboard. Check the " + (chat ? "chat" : "parent and audience") +
                " on Substack, then paste and send there yourself.";
        TextView hint = kit.note(detail);
        hint.setPadding(0, kit.dp(14), 0, 0);
        body.addView(hint);
        Panel.Builder ask = reader.readerDialog().kind(Panel.Kind.SHEET)
            .setTitle(pending ? "Delivery not confirmed" : chat ? "Review message" : "Review reply")
            .setView(kit.scroll(body)).setNegativeButton("Keep writing", null);
        if (!pending) ask.setPositiveButton(chat ? "Copy and open chat" : "Copy and open Substack",
            (d, which) -> verify(rev, () -> remember(rev, text)));
        else {
            ask.setPositiveButton("Check on Substack", (d, which) -> verify(rev, () -> {
                if (attempt.equals(drafts.getString(marker, ""))) visit(false);
            }));
            // A new editor must show the original recipient under fresh proof before review can release this copy.
            if (attempt.equals(original)) ask.setNeutralButton("I checked the conversation",
                (d, which) -> verify(rev, () -> acknowledge(attempt)));
        }
        ask.show();
    }

    private void verify(int rev, Runnable then) {
        if (busy || !live() || revision != rev) return;
        busy = true;
        refresh();
        status.setText("Checking your account and conversation…");
        app.session.accountScope("main").whenCompleteAsync((scope, error) -> {
            busy = false;
            refresh();
            if (!app.current(ticket) || !owner.equals(app.owner())) return;
            if (error != null || scope.filter(owner::equals).isEmpty()) { app.fail(ticket); return; }
            if (live() && revision == rev) then.run();
            else status.setText("The draft or conversation changed. Review it again.");
        }, app.main);
    }

    private void remember(int rev, String text) {
        String attempt = UUID.randomUUID() + "\n" + text;
        busy = true;
        refresh();
        status.setText("Keeping your draft…");
        worker.execute(() -> {
            boolean kept = !app.shut(owner) && !drafts.contains(marker) && text.equals(drafts.getString(key, "")) &&
                drafts.edit().putString(marker, attempt).commit() && attempt.equals(drafts.getString(marker, ""));
            app.main.execute(() -> {
                busy = false;
                refresh();
                if (!kept) { status.setText("Couldn’t keep this copy. Nothing went to the clipboard."); return; }
                verify(rev, () -> {
                    if (!attempt.equals(drafts.getString(marker, "")) || !text.equals(input.getText().toString())) return;
                    try { reader.menus.copyPrivate(text); }
                    catch (RuntimeException unavailable) { status.setText("The clipboard didn’t open. Your draft is here."); return; }
                    visit(true);
                });
            });
        });
    }

    private void visit(boolean copied) {
        boolean nested = MainActivity.noteTarget(id);
        String hint = !copied ? "Check whether your words already appear here. Nothing was copied."
            : chat ? "Verify the chat before pasting. Nothing was sent."
            : id.startsWith("comment-") ? "Find the original comment before pasting. Nothing was sent."
            : "Verify the parent and audience before pasting. Nothing was sent.";
        app.site(chat || nested ? id : route, hint);
    }

    private void acknowledge(String attempt) {
        busy = true;
        refresh();
        worker.execute(() -> {
            boolean changed = !app.shut(owner) && attempt.equals(drafts.getString(marker, "")) &&
                drafts.edit().remove(marker).commit() && !drafts.contains(marker);
            app.main.execute(() -> {
                busy = false;
                refresh();
                if (live()) status.setText(changed ? "Review complete. No message was sent by the applet."
                    : "Couldn’t save the review. Check the conversation before trying again.");
            });
        });
    }
}
