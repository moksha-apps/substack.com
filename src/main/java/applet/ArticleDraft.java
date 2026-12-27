package applet;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.BooleanSupplier;

/** One local article per verified owner. Never reads or replaces a website draft. */
final class ArticleDraft {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SharedPreferences storage;
    private final AlertDialog dialog;
    private final EditText title, subtitle, body;
    private AlertDialog preview;
    private final TextView status;
    private final BooleanSupplier live;
    private final Runnable saveFailed;
    private final Runnable save = this::saveChanges;
    private boolean dirty;
    private int revision;
    private final java.util.concurrent.Executor worker;

    ArticleDraft(MainActivity app, Reader reader, String scope, java.util.concurrent.Executor worker, Runnable saveFailed, BooleanSupplier live) {
        this.live = live;
        this.worker = worker;
        this.saveFailed = saveFailed;
        storage = app.getSharedPreferences("article-" + scope, MainActivity.MODE_PRIVATE);
        LinearLayout page = new LinearLayout(app);
        page.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(18 * app.getResources().getDisplayMetrics().density);
        page.setPadding(pad, pad, pad, pad);
        title = draftField(app, "Title", 240);
        title.setSingleLine(true);
        subtitle = draftField(app, "Subtitle (optional)", 500);
        subtitle.setMaxLines(2);
        body = draftField(app, "Write an article", 60000);
        body.setGravity(Gravity.TOP | Gravity.START);
        body.setMinLines(4);
        body.setMaxLines(14);
        status = new TextView(app);
        status.setText("Private copy on this device. Publishing and formatting are on Substack.");
        page.addView(title);
        page.addView(subtitle);
        page.addView(body, new LinearLayout.LayoutParams(-1, -2, 1));
        page.addView(status);
        android.widget.Button review = new android.widget.Button(app);
        review.setText("Preview on device");
        review.setOnClickListener(v -> {
            if (!live.getAsBoolean() || preview != null) return;
            saveChanges();
            preview = new AlertDialog.Builder(app).setTitle("Private preview")
                .setView(reader.localPreview(title.getText().toString(), subtitle.getText().toString(),
                    body.getText().toString()))
                .setPositiveButton("Back to editing", null).create();
            preview.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            preview.setOnDismissListener(d -> preview = null);
            preview.show();
        });
        page.addView(review);
        title.setText(storage.getString("title", ""));
        subtitle.setText(storage.getString("subtitle", ""));
        body.setText(storage.getString("body", ""));
        int cursor = Math.min(body.length(), Math.max(0, storage.getInt("cursor", 0)));
        body.setSelection(cursor);
        TextWatcher changes = new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable value) {
                if (!live.getAsBoolean()) return;
                revision++;
                dirty = true;
                status.setText("Editing local copy · " + body.length() + " / 60000");
                main.removeCallbacks(save);
                main.postDelayed(save, 500);
            }
        };
        title.addTextChangedListener(changes);
        subtitle.addTextChangedListener(changes);
        body.addTextChangedListener(changes);
        dialog = new AlertDialog.Builder(app).setTitle("Article draft").setView(page)
            .setPositiveButton("Close", null)
            .setNeutralButton("Select text", null)
            .setNegativeButton("Open Substack", (d, which) -> {
                saveChanges();
                if (live.getAsBoolean()) app.createOnSite();
            }).create();
        dialog.setOnDismissListener(d -> {
            main.removeCallbacks(save);
            saveChanges();
        });
    }

    static EditText draftField(MainActivity app, String hint, int max) {
        EditText input = new EditText(app);
        input.setHint(hint);
        input.setSaveEnabled(false);
        input.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        InputFilter limit = new InputFilter.LengthFilter(max);
        input.setFilters(new InputFilter[]{(source, start, end, dest, left, right) -> {
            CharSequence allowed = limit.filter(source, start, end, dest, left, right);
            if (allowed != null && allowed.length() < end - start) {
                android.widget.Toast.makeText(app, hint + " has a " + max + " character limit. Some text was omitted.",
                    android.widget.Toast.LENGTH_LONG).show();
            }
            return allowed;
        }});
        return input;
    }

    void show() {
        if (!live.getAsBoolean() || dialog.isShowing()) return;
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            if (!live.getAsBoolean()) return;
            body.requestFocus();
            body.selectAll();
            status.setText("Copy manually if you want to paste this text into the website editor.");
        });
    }

    private void saveChanges() {
        if (!dirty) return;
        // The preferences instance belongs to the original owner even during proof retirement.
        int edit = revision;
        SharedPreferences.Editor snapshot = storage.edit().putString("title", title.getText().toString())
            .putString("subtitle", subtitle.getText().toString())
            .putString("body", body.getText().toString()).putInt("cursor", body.getSelectionStart());
        dirty = false;
        if (live.getAsBoolean()) status.setText("Saving on this device…");
        worker.execute(() -> {
            boolean saved = snapshot.commit();
            main.post(() -> {
                if (revision != edit) return;
                if (!live.getAsBoolean()) {
                    if (!saved) saveFailed.run();
                    return;
                }
                dirty = !saved;
                status.setText(saved ? "Local copy · " + body.length() + " / 60000 · Not sent"
                    : "Could not save. Keep the editor open and copy your text.");
                if (!saved && !dialog.isShowing()) android.widget.Toast.makeText(body.getContext(),
                    "Draft save failed. Reopen the local editor.", android.widget.Toast.LENGTH_LONG).show();
            });
        });
    }

    boolean editing() { return dialog.isShowing(); }

    void close() {
        if (preview != null) preview.dismiss();
        main.removeCallbacks(save);
        saveChanges();
        dialog.dismiss();
    }
}
