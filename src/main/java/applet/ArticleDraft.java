package applet;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.*;
import java.util.function.BooleanSupplier;
import static applet.DraftText.Article;
import static applet.DraftText.Style;

/** Five independent local articles per verified owner. Never reads or replaces a website draft. */
final class ArticleDraft {
    static final int COUNT = 5;
    final int index;
    private final String prefix;
    // Keep the original keys for the first article. No data migration or copying.
    static String prefix(int index) { return index == 0 ? "" : "draft-" + index + "-"; }

    static Article read(SharedPreferences storage, String key) {
        return Article.read(key, name -> storage.getString(name, ""));
    }

    private Article snapshot() {
        return new Article(title.getText().toString(), subtitle.getText().toString(), body.getText().toString(),
            header.getText().toString(), footer.getText().toString());
    }

    private void load(Article article) {
        title.setText(article.title());
        subtitle.setText(article.subtitle());
        body.setText(article.body());
        header.setText(article.header());
        footer.setText(article.footer());
    }

    private SharedPreferences.Editor write(String key, Article article) {
        SharedPreferences.Editor editor = storage.edit();
        article.write(key, editor::putString);
        return editor;
    }

    private final MainActivity app;
    private final Reader reader;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SharedPreferences storage;
    private final AlertDialog dialog;
    private final EditText title, subtitle, body, header, footer;
    private AlertDialog preview, tools;
    private final TextView count, status;
    private final Runnable recount = this::updateCount;
    private final BooleanSupplier live;
    private final Runnable saveFailed;
    private final Runnable save = this::saveChanges;
    private boolean dirty;
    private int revision, lifetime;
    private final java.util.concurrent.Executor worker;

    private void updateCount() {
        if (!active()) return;
        String source = body.getText().toString();
        int edit = revision, session = lifetime;
        worker.execute(() -> {
            String label = DraftText.count(source);
            main.post(() -> {
                if (active() && edit == revision && session == lifetime) count.setText(label);
            });
        });
    }

    static EditText field(MainActivity app, Reader reader, String hint, int max, int size, boolean bold) {
        EditText input = draftField(app, hint, max);
        input.setTextColor(reader.ink);
        input.setHintTextColor(reader.muted);
        input.setTextSize(size);
        input.setTypeface(reader.draftFace(bold));
        input.setBackgroundTintList(android.content.res.ColorStateList.valueOf(reader.muted));
        return input;
    }

    ArticleDraft(MainActivity app, Reader reader, int index, SharedPreferences storage, java.util.concurrent.Executor worker, Runnable saveFailed, BooleanSupplier live) {
        this.app = app;
        this.reader = reader;
        this.live = live;
        this.worker = worker;
        this.saveFailed = saveFailed;
        this.index = index;
        this.storage = storage;
        prefix = prefix(index);
        LinearLayout page = reader.column();
        page.setBackgroundColor(reader.paper);
        int pad = reader.dp(16);
        page.setPadding(pad, reader.dp(8), pad, 0);
        title = field(app, reader, "Title", 240, 25, true);
        title.setSingleLine(true);
        subtitle = field(app, reader, "Subtitle (optional)", 500, 17, false);
        body = field(app, reader, "Write an article", DraftText.LIMIT, 18, false);
        body.setGravity(Gravity.TOP | Gravity.START);
        body.setMinLines(6);
        body.setLineSpacing(0, 1.25f);
        header = field(app, reader, "Email header", 1000, 16, false);
        footer = field(app, reader, "Email footer", 1000, 16, false);
        LinearLayout mail = reader.column();
        mail.addView(reader.text("Email preview only", 14, reader.muted, Typeface.DEFAULT_BOLD));
        mail.addView(header);
        mail.addView(footer);
        mail.setVisibility(View.GONE);
        LinearLayout fields = reader.column();
        fields.addView(title);
        fields.addView(subtitle);
        fields.addView(mail);
        fields.addView(body);
        ScrollView scroll = new ScrollView(app);
        scroll.addView(fields);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));
        count = reader.text("", 14, reader.muted, Typeface.DEFAULT);
        status = reader.text("Private copy on this phone", 14, reader.muted, Typeface.DEFAULT);
        page.addView(count);
        page.addView(status);
        HorizontalScrollView toolsScroll = new HorizontalScrollView(app);
        LinearLayout actions = new LinearLayout(app);
        toolsScroll.addView(actions);
        page.addView(toolsScroll);
        actions.addView(reader.button("Preview", this::preview));
        actions.addView(reader.button("Format", this::format));
        actions.addView(reader.button("Email text", () -> {
            if (!active()) return;
            boolean show = mail.getVisibility() != View.VISIBLE;
            mail.setVisibility(show ? View.VISIBLE : View.GONE);
            (show ? header : body).requestFocus();
        }));
        actions.addView(reader.button("Keep version", () -> {
            if (!active()) return;
            if (title.getText().toString().trim().isEmpty() && body.getText().toString().trim().isEmpty()) {
                body.setError("Add text before saving a version");
                return;
            }
            keepVersion();
        }));
        actions.addView(reader.button("Versions", this::versions));
        load(read(storage, prefix));
        body.setSelection(Math.min(body.length(), Math.max(0, storage.getInt(prefix + "cursor", 0))));
        TextWatcher changes = new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable value) {
                if (!active()) return;
                revision++;
                main.removeCallbacks(recount);
                main.postDelayed(recount, 250);
                dirty = true;
                status.setText("Editing local copy · " + body.length() + " / " + DraftText.LIMIT);
                main.removeCallbacks(save);
                main.postDelayed(save, 500);
            }
        };
        for (EditText field : new EditText[]{title, subtitle, body, header, footer}) field.addTextChangedListener(changes);
        dialog = reader.readerDialog().setTitle("Article draft " + (index + 1)).setView(page)
            .setPositiveButton("Next", null).setNeutralButton("Select text", null).setNegativeButton("Close", null).create();
        dialog.setOnDismissListener(d -> {
            lifetime++;
            main.removeCallbacks(recount);
            if (tools != null) tools.dismiss();
            if (preview != null) preview.dismiss();
            main.removeCallbacks(save);
            saveChanges();
        });
    }

    private boolean active() { return live.getAsBoolean() && editing(); }

    private void preview() {
        if (!active() || preview != null) return;
        saveChanges();
        preview = reader.readerDialog().setTitle("Private preview")
            .setView(reader.localPreview(snapshot())).setPositiveButton("Back to editing", null).create();
        preview.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        preview.setOnDismissListener(d -> preview = null);
        preview.show();
    }

    private void format() {
        if (!active()) return;
        int start = Math.max(0, Math.min(body.getSelectionStart(), body.getSelectionEnd()));
        int end = Math.max(start, Math.max(body.getSelectionStart(), body.getSelectionEnd()));
        int edit = revision;
        Style[] styles = Style.values();
        String[] labels = new String[styles.length];
        for (int i = 0; i < styles.length; i++) labels[i] = styles[i].label;
        tools = reader.readerDialog().setTitle("Format text").setItems(labels, (d, option) -> {
                if (!active() || revision != edit) return;
                Style style = styles[option];
                if (style == Style.LINK) link(start, end, edit);
                else replace(start, end, DraftText.format(body.getText().toString(), start, end, style));
            }).show();
    }

    private void replace(int start, int end, DraftText.Edit edit) {
        if (!edit.fits(body.length(), end - start)) {
            body.setError("Too long to format");
            return;
        }
        body.getText().replace(start, end, edit.replacement());
        body.requestFocus();
        body.setSelection(start + edit.cursor());
    }

    private void link(int start, int end, int edit) {
        if (end - start > 240) { body.setError("Select up to 240 characters for a link"); return; }
        LinearLayout page = reader.column();
        page.setBackgroundColor(reader.paper);
        page.setPadding(reader.dp(16), reader.dp(12), reader.dp(16), reader.dp(12));
        EditText words = field(app, reader, "Link text", 240, 17, false);
        words.setText(body.getText().subSequence(start, end).toString());
        EditText url = field(app, reader, "Website address", 2048, 17, false);
        url.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        page.addView(words);
        page.addView(url);
        ScrollView scroll = new ScrollView(app);
        scroll.addView(page);
        AlertDialog link = reader.readerDialog().setTitle("Link").setView(scroll)
            .setNegativeButton("Cancel", null).setPositiveButton("Add link", null).show();
        tools = link;
        link.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!active() || revision != edit || !link.isShowing()) return;
            String label = words.getText().toString(), address = DraftText.address(url.getText().toString());
            if (!DraftText.validLabel(label)) { words.setError("Enter one line without square brackets"); return; }
            if (address == null) { url.setError("Use a web address without credentials or parentheses"); return; }
            String source = "[" + label + "](" + address + ")";
            link.dismiss();
            replace(start, end, new DraftText.Edit(source, source.length()));
        });
    }

    private void beforePublishing() {
        if (!active()) return;
        tools = reader.readerDialog().setTitle("Finish on Substack")
            .setMessage("This draft stays on your phone. Copy your text manually, then choose Create and the right publication.\n\n"
                + "Review formatting, coauthors, cover, tags, comments and email text. Check the audience, delivery method and time zone. "
                + "Send a test and confirm the recipient count before emailing. Keep your draft until you verify the published link.")
            .setNegativeButton("Back to draft", null).setPositiveButton("Open Substack", (d, which) -> {
                if (!active()) return;
                saveChanges();
                int edit = revision, session = lifetime;
                // The single writer posts the save result before this continuation.
                worker.execute(() -> main.post(() -> {
                    if (!active() || lifetime != session || revision != edit || dirty) return;
                    dialog.dismiss();
                    app.verifiedVisit("/", "Choose Create, then an article. Paste manually and review publishing options.");
                }));
            }).show();
    }

    private void keepVersion() {
        Article copy = snapshot();
        int edit = revision, session = lifetime;
        String base = prefix + "version-";
        worker.execute(() -> {
            int next = (storage.getInt(base+"current",-1)+1)%5;
            String key = base + next + "-";
            boolean saved = write(key, copy).putInt(base+"current",next)
                .putLong(key+"time",System.currentTimeMillis()).commit();
            main.post(() -> {
                if (active() && session == lifetime && edit == revision)
                    status.setText(saved ? "Version kept · Last five on this phone" : "Couldn’t keep version");
            });
        });
    }

    private void versions() {
        if (!active()) return;
        String base = prefix + "version-";
        int session = lifetime;
        worker.execute(() -> main.post(() -> {
            if (!active() || lifetime != session || preview != null || (tools != null && tools.isShowing())) return;
            int current = storage.getInt(base+"current",-1);
            if (current < 0) { status.setText("Use Keep version to save a checkpoint."); return; }
            java.util.List<String> keys = new java.util.ArrayList<>();
            java.util.List<String> labels = new java.util.ArrayList<>();
            for (int i=0;i<5;i++) {
                String key = base + ((current+5-i)%5) + "-";
                if (!storage.contains(key+"time")) continue;
                keys.add(key);
                String stamp = java.text.DateFormat.getDateTimeInstance().format(new java.util.Date(storage.getLong(key+"time",0)));
                labels.add(stamp + " · " + read(storage, key).heading());
            }
            tools = reader.readerDialog().setTitle("Local versions").setItems(labels.toArray(new String[0]),(d,i) -> {
                if (!active() || lifetime != session) return;
                Article copy = read(storage, keys.get(i));
                int edit = revision;
                tools = reader.readerDialog().setTitle("Replace draft and email text?")
                    .setView(reader.localPreview(copy)).setNegativeButton("Cancel",null)
                    .setPositiveButton("Restore",(dialog,which) -> {
                        if (!active() || lifetime != session || edit != revision) return;
                        load(copy);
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
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        dialog.show();
        updateCount();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> beforePublishing());
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            if (!active()) return;
            body.requestFocus();
            body.selectAll();
            status.setText("Copy manually if you want to paste this text into the website editor.");
        });
    }

    private void saveChanges() {
        if (!dirty) return;
        // The preferences instance belongs to the original owner even during proof retirement.
        int edit = revision;
        SharedPreferences.Editor pending = write(prefix, snapshot())
            .putLong(prefix + "modified", System.currentTimeMillis()).putInt(prefix + "cursor", body.getSelectionStart());
        dirty = false;
        if (live.getAsBoolean()) status.setText("Saving on this device…");
        worker.execute(() -> {
            boolean saved = pending.commit();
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
