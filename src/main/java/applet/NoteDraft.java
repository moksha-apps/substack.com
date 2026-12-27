package applet;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.Toast;
import computer.nirvana.moksha.client.Codec;
import computer.nirvana.moksha.javasdk.Session;
import computer.nirvana.moksha.runtime.Submission;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/** One private working copy per account. A handoff never presses Post. */
final class NoteDraft {
    private final MainActivity app;
    private final Session session;
    private final SharedPreferences prefs;
    private final Executor main, worker;
    private final BooleanSupplier live;
    private final String scope;
    private AlertDialog dialog;
    private boolean closed, busy;

    NoteDraft(MainActivity app, Session session, String scope, Executor main, Executor worker, BooleanSupplier live) {
        this.app = app;
        this.session = session;
        this.scope = scope;
        this.main = main;
        this.worker = worker;
        this.live = live;
        this.prefs = app.getSharedPreferences("note-" + scope, MainActivity.MODE_PRIVATE);
    }

    void close() {
        closed = true;
        if (dialog != null) dialog.dismiss();
        dialog = null;
    }

    private boolean active() { return !closed && live.getAsBoolean(); }

    private void notice(String message) {
        if (active()) Toast.makeText(app, message, Toast.LENGTH_LONG).show();
    }

    void recover() {
        String key = prefs.getString("pending", "");
        if (key.isEmpty() || !active() || busy) return;
        String[] parts = key.split(",", -1);
        if (parts.length != 3) return;
        Submission action = new Submission("main", "prepareNote", "note-editor", parts[0], parts[1], parts[2]);
        if (prefs.getBoolean("reviewed", false)) {
            review(action, false);
            return;
        }
        busy = true;
        session.lookup(action).whenCompleteAsync((receipt, error) -> {
            if (!active()) return;
            busy = false;
            if (error != null) { notice("Couldn’t check the previous draft transfer."); return; }
            if (receipt.isEmpty()) { clearKey(); return; }
            String status = receipt.get().getStatus();
            if (status.equals("dispatched")) { notice("Checking the previous transfer. Try again later."); return; }
            acknowledge(action, status);
        }, main);
    }

    private void clearKey() {
        prefs.edit().remove("pending").remove("reviewed").apply();
    }

    private void acknowledge(Submission action, String status) {
        if (!active()) return;
        String detail = switch (status) {
            case "confirmed" -> "The text reached the website editor.";
            case "cancelled" -> "The transfer was cancelled. Your local copy is still here.";
            default -> "Check Substack Drafts before transferring again. Your local copy is still here.";
        };
        if (status.equals("confirmed")) prefs.edit().putBoolean("transferred", true).apply();
        dialog = new AlertDialog.Builder(app).setTitle("Previous Note transfer")
            .setMessage(detail + " The applet did not press Post.")
            .setPositiveButton("Acknowledge", (d, which) -> review(action, false))
            .setNegativeButton("Open Substack", (d, which) -> app.site(null)).show();
    }

    private void review(Submission action, boolean showEditor) {
        busy = true;
        CompletableFuture.supplyAsync(() -> prefs.edit().putBoolean("reviewed", true).commit(), worker)
            .whenCompleteAsync((ok, failure) -> {
                if (!active()) return;
                if (failure != null || !ok) { busy = false; notice("Couldn’t save review."); return; }
                session.markReviewed(action).whenCompleteAsync((receipt, error) -> {
                    if (!active()) return;
                    busy = false;
                    if (error == null) clearKey();
                    else notice("Couldn’t finish checking the transfer.");
                    if (showEditor) app.site(null);
                    else if (error == null) app.reload();
                }, main);
            }, main);
    }

    private AlertDialog editor;
    boolean editing() { return editor != null && editor.isShowing(); }

    void edit() {
        if (!active() || busy || (dialog != null && dialog.isShowing())) return;
        if (prefs.contains("pending")) { recover(); return; }
        boolean transferred = prefs.getBoolean("transferred", false);
        EditText input = new EditText(app);
        input.setSaveEnabled(false);
        input.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        input.setHint("What’s on your mind?");
        input.setGravity(Gravity.TOP | Gravity.START);
        input.setMinLines(5);
        input.setMaxLines(12);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(3000)});
        input.setText(prefs.getString("body", ""));
        input.setSelection(input.length());
        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) { }
            public void afterTextChanged(Editable value) {
                if (!active()) return;
                prefs.edit().putString("body", value.toString()).remove("transferred").apply();
                if (dialog != null && dialog.isShowing()) {
                    dialog.setMessage("Local draft. Review copies the text to Substack.");
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                }
            }
        });
        dialog = new AlertDialog.Builder(app).setTitle("Note")
            .setMessage(transferred ? "Already copied to Substack. Check your profile and Drafts before posting again. Edit to transfer a new version."
                : "Saved on this device. Review copies the text to Substack. Only Post publishes it.")
            .setNeutralButton(transferred ? "Start new Note" : null, null)
            .setView(input).setNegativeButton("Close", null)
            .setPositiveButton("Review on Substack", null).create();
        editor = dialog;
        dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        if (transferred) {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                if (!active()) return;
                new AlertDialog.Builder(app).setMessage("Replace the local copy with a blank Note? Substack drafts stay unchanged.")
                    .setNegativeButton("Keep editing", null)
                    .setPositiveButton("Start new Note", (d, which) -> { if (active()) input.setText(""); }).show();
            });
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String body = input.getText().toString();
            if (body.trim().isEmpty()) { input.setError("Enter a Note first"); return; }
            if (!active() || busy) return;
            dialog.dismiss();
            notice("Opening the Substack editor…");
            prepare(body);
        });
    }

    private void prepare(String body) {
        busy = true;
        session.actionRevision("main", "prepareNote", "note-editor").whenCompleteAsync((revision, failure) -> {
            if (!active()) return;
            if (failure != null) { busy = false; notice("Couldn’t open the editor. Local draft retained."); return; }
            String id = UUID.randomUUID().toString(), attempt = UUID.randomUUID().toString();
            Submission action = new Submission("main", "prepareNote", "note-editor", id, attempt, revision);
            CompletableFuture.supplyAsync(() -> prefs.edit().putString("pending", id + "," + attempt + "," + revision)
                .putBoolean("reviewed", false).putString("body", body).commit(), worker)
                .whenCompleteAsync((ok, error) -> {
                    if (!active()) return;
                    if (error != null || !ok) { busy = false; notice("Couldn’t save the draft. Nothing transferred."); return; }
                    session.accountScope("main").whenCompleteAsync((owner, missing) -> {
                        if (!active()) return;
                        if (missing != null || !owner.filter(scope::equals).isPresent()) {
                            busy = false;
                            clearKey();
                            close();
                            app.reload();
                            return;
                        }
                        dispatch(body, action);
                    }, main);
                }, main);
        }, main);
    }

    private void dispatch(String body, Submission action) {
        String payload = "{\"text\":" + JSONObject.quote(body) + "}";
        session.perform(action, payload, new Codec<String>() {
            public String encode(String value) { return value; }
            public String decode(String value) { return value; }
        }).getOutcome().whenCompleteAsync((receipt, error) -> {
            if (!active()) return;
            busy = false;
            if (error != null || receipt == null) { notice("Transfer not confirmed. Check Substack Drafts."); recover(); }
            else if ("confirmed".equals(receipt.getStatus())) {
                prefs.edit().putBoolean("transferred", true).apply();
                review(action, true);
            }
            else if ("cancelled".equals(receipt.getStatus())) {
                notice("Transfer cancelled. Your local copy is still here.");
                recover();
            }
            else if (!"dispatched".equals(receipt.getStatus())) acknowledge(action, receipt.getStatus());
            else notice("Transfer pending. Check Substack Drafts.");
        }, main);
    }
}
