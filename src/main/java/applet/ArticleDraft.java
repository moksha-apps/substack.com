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

/** Five independent local articles per verified owner. Never reads or replaces a website draft. */
final class ArticleDraft {
    static final int COUNT = 5;
    final int index;
    private final String prefix;
    // Keep the original keys for the first article. No data migration or copying.
    private static String prefix(int index) { return index == 0 ? "" : "draft-" + index + "-"; }

    static String[] labels(SharedPreferences storage) {
        String[] labels = new String[COUNT];
        for (int index = 0; index < COUNT; index++) {
            String key = prefix(index);
            String name = storage.getString(key + "title", "").trim();
            if (name.isEmpty()) {
                boolean used = !storage.getString(key + "body", "").isEmpty()
                    || !storage.getString(key + "subtitle", "").isEmpty()
                    || !storage.getString(key + "title", "").isEmpty();
                name = used ? "Untitled" : "Empty";
            }
            labels[index] = (index + 1) + " · " + name;
        }
        return labels;
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final SharedPreferences storage;
    private final AlertDialog dialog;
    private final EditText title, subtitle, body;
    private AlertDialog preview, tools;
    private final TextView count;
    private final Runnable recount = () -> updateCount();

    private void updateCount() {
        count.setText(DraftText.count(body.getText().toString()));
    }
    private final TextView status;
    private final BooleanSupplier live;
    private final Runnable saveFailed;
    private final Runnable save = this::saveChanges;
    private boolean dirty;
    private int revision;
    private final java.util.concurrent.Executor worker;

    ArticleDraft(MainActivity app, Reader reader, int index, SharedPreferences storage, java.util.concurrent.Executor worker, Runnable saveFailed, BooleanSupplier live) {
        this.live = live;
        this.worker = worker;
        this.saveFailed = saveFailed;
        this.index = index;
        this.storage = storage;
        prefix = prefix(index);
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
        count = new TextView(app);
        page.addView(count);
        page.addView(status);
        android.widget.HorizontalScrollView toolsScroll = new android.widget.HorizontalScrollView(app);
        LinearLayout actions = new LinearLayout(app);
        actions.setBackgroundColor(reader.paper);
        toolsScroll.addView(actions);
        page.addView(toolsScroll);
        android.widget.Button review = new android.widget.Button(app);
        review.setText("Preview");
        review.setTextColor(reader.accent);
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
        actions.addView(review);
        actions.addView(reader.button("Format", () -> {
            if (!live.getAsBoolean()) return;
            tools = reader.readerDialog().setTitle("Plain text formatting").setItems(
                new String[]{"Heading","Bullets","Quote","Code","Bold","Link"}, (d,option) -> {
                    if (!live.getAsBoolean()) return;
                    int start = Math.max(0, Math.min(body.getSelectionStart(),body.getSelectionEnd()));
                    int end = Math.max(start, Math.max(body.getSelectionStart(),body.getSelectionEnd()));
                    String styled = DraftText.format(body.getText().subSequence(start,end).toString(),option);
                    if (body.length() + styled.length() - (end - start) > 60000) {
                        body.setError("Too long to format");
                        return;
                    }
                    body.getText().replace(start,end,styled);
                    body.requestFocus();
                    body.setSelection(start + styled.length());
                }).show();
        }));
        actions.addView(reader.button("Keep version",() -> {
            if (!live.getAsBoolean()) return;
            if (title.getText().toString().trim().isEmpty() && body.getText().toString().trim().isEmpty()) {
                body.setError("Add text before saving a version");
                return;
            }
            keepVersion();
        }));
        actions.addView(reader.button("Versions",() -> versions(reader)));
        actions.addView(reader.button("Before publishing",() -> {
            tools = reader.readerDialog().setTitle("Review on Substack")
                .setMessage("Copy your draft into the correct publication. Check formatting, coauthors, access, delivery and time zone. Send a test and verify the recipient count before emailing. Keep this copy until the published link works.")
                .setPositiveButton("Back to draft",null).show();
        }));
        title.setText(storage.getString(prefix + "title", ""));
        subtitle.setText(storage.getString(prefix + "subtitle", ""));
        body.setText(storage.getString(prefix + "body", ""));
        int cursor = Math.min(body.length(), Math.max(0, storage.getInt(prefix + "cursor", 0)));
        body.setSelection(cursor);
        updateCount();
        TextWatcher changes = new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable value) {
                if (!live.getAsBoolean()) return;
                revision++;
                main.removeCallbacks(recount);
                main.postDelayed(recount,250);
                dirty = true;
                status.setText("Editing local copy · " + body.length() + " / 60000");
                main.removeCallbacks(save);
                main.postDelayed(save, 500);
            }
        };
        title.addTextChangedListener(changes);
        subtitle.addTextChangedListener(changes);
        body.addTextChangedListener(changes);
        dialog = new AlertDialog.Builder(app).setTitle("Article draft " + (index + 1)).setView(page)
            .setPositiveButton("Close", null)
            .setNeutralButton("Select text", null)
            .setNegativeButton("Open Substack", (d, which) -> {
                saveChanges();
                if (live.getAsBoolean()) app.createOnSite();
            }).create();
        dialog.setOnDismissListener(d -> {
            main.removeCallbacks(recount);
            if (tools != null) tools.dismiss();
            main.removeCallbacks(save);
            saveChanges();
        });
    }

    private void keepVersion() {
        String heading = title.getText().toString(), deck = subtitle.getText().toString(), copy = body.getText().toString();
        String base = prefix + "version-";
        worker.execute(() -> {
            int next = (storage.getInt(base+"current",-1)+1)%5;
            String key = base + next + "-";
            boolean saved = storage.edit().putInt(base+"current",next).putString(key+"title",heading)
                .putString(key+"subtitle",deck).putString(key+"body",copy)
                .putLong(key+"time",System.currentTimeMillis()).commit();
            main.post(() -> {
                if (live.getAsBoolean() && editing())
                    status.setText(saved ? "Version kept · Last five on this phone" : "Couldn’t keep version");
            });
        });
    }

    private void versions(Reader reader) {
        String base = prefix + "version-";
        worker.execute(() -> main.post(() -> {
            if (!live.getAsBoolean() || !editing()) return;
            int current = storage.getInt(base+"current",-1);
            if (current < 0) { status.setText("Use Keep version to save a checkpoint."); return; }
            java.util.List<String> keys = new java.util.ArrayList<>();
            java.util.List<String> labels = new java.util.ArrayList<>();
            for (int i=0;i<5;i++) {
                String key = base + ((current+5-i)%5) + "-";
                if (!storage.contains(key+"time")) continue;
                keys.add(key);
                String stamp = java.text.DateFormat.getDateTimeInstance().format(new java.util.Date(storage.getLong(key+"time",0)));
                labels.add(stamp + " · " + storage.getString(key+"title",""));
            }
            tools = reader.readerDialog().setTitle("Local versions").setItems(labels.toArray(new String[0]),(d,i) -> {
                if (!live.getAsBoolean()) return;
                String key = keys.get(i);
                String heading = storage.getString(key+"title",""), deck = storage.getString(key+"subtitle","");
                String copy = storage.getString(key+"body","");
                tools = reader.readerDialog().setTitle("Replace the current draft?")
                    .setView(reader.localPreview(heading,deck,copy)).setNegativeButton("Cancel",null)
                    .setPositiveButton("Restore",(dialog,which) -> {
                        if (!live.getAsBoolean() || !editing()) return;
                        title.setText(heading);
                        subtitle.setText(deck);
                        body.setText(copy);
                        body.setSelection(body.length());
                        saveChanges();
                    }).show();
            }).setNegativeButton("Back",null).show();
        }));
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
        SharedPreferences.Editor snapshot = storage.edit().putString(prefix + "title", title.getText().toString())
            .putString(prefix + "subtitle", subtitle.getText().toString())
            .putString(prefix + "body", body.getText().toString()).putInt(prefix + "cursor", body.getSelectionStart());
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

    boolean needsRecovery() { return dirty; }

    boolean editing() { return dialog.isShowing(); }

    void close() {
        if (tools != null) tools.dismiss();
        main.removeCallbacks(recount);
        if (preview != null) preview.dismiss();
        main.removeCallbacks(save);
        saveChanges();
        dialog.dismiss();
    }
}
