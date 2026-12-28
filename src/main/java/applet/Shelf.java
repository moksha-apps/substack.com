package applet;

import android.app.AlertDialog;
import android.graphics.Typeface;
import android.net.Uri;
import android.util.AtomicFile;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.function.*;
import org.json.JSONArray;
import org.json.JSONObject;

/** The session owns this panel. Invalidation closes every private window and cancels pending UI work. */
final class Shelf {
    private final MainActivity app;
    private final Reader reader;
    private final String owner;
    private final Executor worker;
    private final AtomicFile file;
    private Library book;
    private AlertDialog dialog;
    private final Set<String> selected = new LinkedHashSet<>();
    private boolean closed, selecting, oldest;
    private String filter, query = "";
    private int offset;
    private int write;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());

    Shelf(MainActivity app, Reader reader, String owner, Executor worker) {
        this.app = app;
        this.reader = reader;
        this.owner = owner;
        this.worker = worker;
        file = new AtomicFile(new File(app.getNoBackupFilesDir(), "shelf-" + owner));
        worker.execute(() -> {
            try {
                Library loaded;
                try (var in = file.openRead()) { loaded = Library.read(in, true); }
                catch (FileNotFoundException missing) {
                    if (file.getBaseFile().exists()) throw missing;
                    loaded = new Library();
                }
                Library result = loaded;
                handler.post(() -> {
                    if (closed) return;
                    book = result;
                    app.libraryReady(this, owner, result.checkAtLaunch);
                });
            } catch (IOException | SecurityException invalid) {
                handler.post(() -> toast("Couldn’t read this phone library. The file was left intact."));
            }
        });
    }

    private boolean copying;

    void close() {
        if (copying && !closed) persist();
        closed = true;
        handler.removeCallbacksAndMessages(null);
        dismiss();
        book = null;
    }

    private void dismiss() {
        if (dialog != null) dialog.dismiss();
        dialog = null;
    }

    private void toast(String message) {
        if (!closed) Toast.makeText(app, message, Toast.LENGTH_SHORT).show();
    }

    boolean loaded() { return book != null; }

    private boolean ready() {
        if (!closed && book == null) toast("Library unavailable. Try again shortly.");
        return !closed && book != null;
    }

    private void persist() {
        int ticket = ++write;
        Library snapshot = book.snapshot();
        worker.execute(() -> {
            FileOutputStream out = null;
            try {
                out = file.startWrite();
                BufferedOutputStream buffer = new BufferedOutputStream(out);
                snapshot.write(buffer, true, true);
                file.finishWrite(out);
            } catch (IOException failure) {
                if (out != null) file.failWrite(out);
                handler.post(() -> {
                    if (!closed && ticket == write) toast("Couldn’t save library changes. Check available space.");
                });
            }
        });
    }

    private void show(AlertDialog.Builder builder) {
        if (closed) return;
        dismiss();
        dialog = builder.show();
    }

    private void menu(String title, String[] labels, IntConsumer action) {
        show(reader.readerDialog().setTitle(title).setItems(labels, (d, i) -> {
            if (ready()) action.accept(i);
        }).setNegativeButton("Back", (d, i) -> browse()));
    }

    static String link(JSONObject row) {
        String link = row.optString("target");
        return link.startsWith("/") ? "https://substack.com" + link : link;
    }

    static Library.Item item(JSONObject row) {
        String link = link(row);
        String text = row.optString("text");
        return new Library.Item(link, row.optString("author"), text.substring(0, Math.min(4000,text.length())),
            System.currentTimeMillis());
    }

    void save(Library.Item item, boolean choose) {
        if (!ready()) return;
        Library.Item existing = book.items.get(item.link);
        if (existing != null) { detail(existing); return; }
        if (!book.save(item, book.defaultTag)) { toast("Couldn’t save. Check the link or the 500 item limit."); return; }
        persist();
        if (choose) { assign(Collections.singleton(item.link)); return; }
        reader.notice("Saved on this phone", book.prompt ? "Categories" : "Undo", () -> {
            if (!ready() || book.items.get(item.link) != item) return;
            if (book.prompt) assign(Collections.singleton(item.link));
            else { book.items.remove(item.link); persist(); }
        });
    }

    void enqueue(JSONObject row) {
        if (!ready()) return;
        Library.Item episode = item(row);
        if (book.queue.contains(episode.link)) { queue(); return; }
        if (book.queue.size() >= Library.LIMIT || !Library.allowed(episode.link)) {
            toast("Couldn’t add to the queue");
            return;
        }
        book.queue.add(episode.link);
        book.titles.put(episode.link,episode.text.split("\\n",2)[0]);
        persist();
        reader.notice("Added to queue", "View",this::queue);
    }

    void queue() {
        if (!ready()) return;
        if (book.queue.isEmpty()) { toast("Queue empty. Add episodes from Podcasts or Listen."); return; }
        String[] labels = new String[book.queue.size()];
        for (int i=0; i<labels.length; i++) {
            String link = book.queue.get(i);
            labels[i] = (i+1) + " · " + book.titles.getOrDefault(link, "Episode " + link.substring(link.lastIndexOf('/')+1));
        }
        show(reader.readerDialog().setTitle("Episode queue").setItems(labels,(d,i) -> {
            if (!ready()) return;
            String link = book.queue.get(i);
            show(reader.readerDialog().setTitle(labels[i]).setItems(new String[]{"Open episode","Move earlier","Move later","Remove from queue"},(choice,n) -> {
                if (!ready()) return;
                if (n == 0) { app.link(link); return; }
                if (n == 3) { book.queue.remove(i); book.titles.remove(link); }
                else {
                    int to = i + (n == 1 ? -1 : 1);
                    if (to >= 0 && to < book.queue.size()) Collections.swap(book.queue,i,to);
                }
                persist();
                queue();
            }).setNegativeButton("Back",(choice,n) -> queue()));
        }).setNeutralButton("Play all",(d,i) -> {
            if (ready()) reader.playAll(new ArrayList<>(book.queue));
        }).setNegativeButton("Close",null));
    }

    void browse() {
        if (!ready()) return;
        selected.clear();
        selecting = false;
        LinearLayout body = reader.column();
        body.setBackgroundColor(reader.paper);
        LinearLayout top = reader.bar();
        EditText search = ArticleDraft.draftField(app,"Search text, writers and notes",160);
        search.setTextColor(reader.ink);
        search.setHintTextColor(reader.muted);
        search.setSingleLine();
        search.setText(query);
        search.setSelection(query.length());
        body.addView(search,-1,-2);
        body.addView(top);
        ListView list = new ListView(app);
        body.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        Button action = reader.button("Select", () -> {});
        top.addView(action, new LinearLayout.LayoutParams(0,-2,1));
        top.addView(reader.button("Filter", this::filters));
        top.addView(reader.button("Options", this::options));
        ArrayList<Library.Item> found = new ArrayList<>();
        BaseAdapter rows = new BaseAdapter() {
            public int getCount() { return found.size(); }
            public Library.Item getItem(int i) { return found.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int index, View recycled, ViewGroup parent) {
                Library.Item item = found.get(index);
                LinearLayout box = recycled instanceof LinearLayout layout ? layout : reader.column();
                box.removeAllViews();
                int pad = reader.dp(16);
                box.setPadding(pad,pad,pad,pad);
                String author = item.author.isEmpty() ? "Saved" : item.author;
                String when = java.text.DateFormat.getDateInstance().format(new Date(item.saved));
                String mark = selecting ? selected.contains(item.link) ? "☑  " : "☐  " : "";
                box.addView(reader.text(mark + author + " · " + when,13,reader.muted, Typeface.DEFAULT));
                TextView text = reader.text(item.text,17,reader.ink,Typeface.DEFAULT_BOLD);
                text.setMaxLines(4);
                box.addView(text);
                if (!item.note.isEmpty()) {
                    TextView note = reader.text(item.note,15,reader.muted,Typeface.DEFAULT);
                    note.setMaxLines(2);
                    box.addView(note);
                }
                if (!item.tags.isEmpty()) box.addView(reader.text(String.join(" · ",item.tags),13,reader.accent,Typeface.DEFAULT));
                return box;
            }
        };
        list.setAdapter(rows);
        TextView empty = reader.text("",16,reader.muted,Typeface.DEFAULT);
        empty.setPadding(32,32,32,32);
        body.addView(empty);
        list.setEmptyView(empty);
        Runnable refresh = () -> {
            if (!ready()) return;
            query = search.getText().toString();
            found.clear();
            for (Library.Item item : book.items.values()) {
                if (filter != null && !(filter.isEmpty() ? item.tags.isEmpty() : item.tags.contains(filter))) continue;
                if (item.matches(query)) found.add(item);
            }
            found.sort(Comparator.comparingLong(x -> x.saved));
            if (!oldest) Collections.reverse(found);
            empty.setText(book.items.isEmpty() ? "Save a post or Note to keep its text here." : "No matching saves");
            action.setText(selecting ? selected.isEmpty() ? "Cancel" : "Edit " + selected.size() : "Select");
            rows.notifyDataSetChanged();
        };
        action.setOnClickListener(v -> {
            if (selected.isEmpty()) { selecting = !selecting; refresh.run(); return; }
            Set<String> keys = new LinkedHashSet<>(selected);
            menu("Edit " + keys.size() + " saves", new String[]{"Add or remove categories","Remove from phone"}, i -> {
                if (i == 0) assign(keys); else remove(keys);
            });
        });
        list.setOnItemClickListener((parent,v,i,id) -> {
            Library.Item item = found.get(i);
            if (selecting) {
                if (!selected.add(item.link)) selected.remove(item.link);
                refresh.run();
            } else {
                offset = list.getFirstVisiblePosition();
                detail(item);
            }
        });
        search.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s,int i,int n,int c) {}
            public void onTextChanged(CharSequence s,int i,int n,int c) {}
            public void afterTextChanged(android.text.Editable s) { refresh.run(); }
        });
        refresh.run();
        show(reader.readerDialog().setTitle(filter == null ? "Saved on this phone" : filter.isEmpty() ? "Uncategorized" : filter)
            .setView(body).setNegativeButton("Close",null).setOnCancelListener(d -> { if (selecting) browse(); }));
        dialog.getWindow().setLayout(-1, app.getResources().getDisplayMetrics().heightPixels * 4 / 5);
        list.setSelection(Math.min(offset, Math.max(0,found.size() - 1)));
    }

    private void filters() {
        ArrayList<String> labels = new ArrayList<>(Arrays.asList("All saves", "Uncategorized"));
        labels.addAll(book.categories);
        menu("Category", labels.toArray(new String[0]), i -> {
            filter = i == 0 ? null : i == 1 ? "" : labels.get(i);
            offset = 0;
            browse();
        });
    }

    private void detail(Library.Item item) {
        String info = item.author + "\n" + item.text + "\n\n" + String.join(" · ",item.tags) + "\n" + item.note;
        show(reader.readerDialog().setTitle("Saved on this phone").setMessage(info)
            .setPositiveButton("Original", (d, i) -> { if (ready()) app.link(item.link); })
            .setNegativeButton("Back", (d,i) -> browse())
            .setNeutralButton("Edit", (d,i) -> menu("This save", new String[]{"Private note","Categories","Remove from phone"}, which -> {
                if (which == 0) note(item);
                if (which == 1) assign(Collections.singleton(item.link));
                if (which == 2) remove(Collections.singleton(item.link));
            })));
    }

    private void note(Library.Item item) {
        EditText input = ArticleDraft.draftField(app,"Private note",1000);
        input.setText(item.note);
        show(reader.readerDialog().setTitle("Private note · 1,000 characters").setView(input)
            .setNegativeButton("Cancel",(d,i) -> detail(item))
            .setPositiveButton("Save",(d,i) -> {
                if (!ready()) return;
                item.note = input.getText().toString();
                persist();
                detail(item);
            }));
    }

    private void remove(Set<String> keys) {
        show(reader.readerDialog().setTitle("Remove " + keys.size() + " saves?")
            .setMessage("This removes their local text, notes and category memberships. Website saves stay unchanged.")
            .setNegativeButton("Cancel",(d,i) -> browse())
            .setPositiveButton("Remove",(d,i) -> {
                if (!ready()) return;
                List<Library.Item> removed = new ArrayList<>();
                for (String key : keys) removed.add(book.items.remove(key));
                persist();
                dismiss();
                reader.notice("Removed from phone","Undo",() -> {
                    if (!ready()) return;
                    for (Library.Item item : removed) {
                        item.tags.retainAll(book.categories);
                        book.save(item,"");
                    }
                    persist();
                    browse();
                });
            }));
    }

    private void assign(Set<String> keys) {
        String[] tags = book.categories.toArray(new String[0]);
        boolean[] checked = new boolean[tags.length];
        for (int i=0;i<tags.length;i++) {
            String tag = tags[i];
            checked[i] = keys.stream().allMatch(k -> book.items.get(k).tags.contains(tag));
        }
        Set<String> changed = new HashSet<>();
        show(reader.readerDialog().setTitle("Categories · checked for all")
            .setMultiChoiceItems(tags, checked, (d,i,on) -> changed.add(tags[i]))
            .setPositiveButton("Apply",(d,i) -> {
                if (!ready()) return;
                for (String key : keys) {
                    var item = book.items.get(key);
                    for (int n=0;n<tags.length;n++) if (changed.contains(tags[n])) {
                        if (checked[n]) item.tags.add(tags[n]); else item.tags.remove(tags[n]);
                    }
                }
                persist();
                browse();
            }).setNeutralButton("New category",(d,i) -> edit(null, () -> assign(keys)))
            .setNegativeButton("Cancel",(d,i) -> browse()));
    }

    private void edit(String old, Runnable back) {
        LinearLayout body = reader.column();
        EditText name = ArticleDraft.draftField(app,"Category name",40);
        name.setSingleLine();
        name.setText(old);
        body.addView(name);
        RadioGroup colors = new RadioGroup(app);
        int[] palette = {0xff83211c,0xffb87311,0xff768121,0xff117c72,0xff2463ac,0xff70438b};
        for (int i=0;i<Library.COLORS.length;i++) {
            RadioButton color = new RadioButton(app);
            color.setId(View.generateViewId());
            color.setText(Library.COLORS[i]);
            color.setButtonTintList(android.content.res.ColorStateList.valueOf(palette[i]));
            colors.addView(color);
        }
        colors.check(colors.getChildAt(old == null ? 0 : book.colors.get(old)).getId());
        body.addView(colors);
        ScrollView scroll = new ScrollView(app);
        scroll.addView(body);
        show(reader.readerDialog().setTitle(old == null ? "New category" : "Edit category").setView(scroll)
            .setPositiveButton("Save",null).setNegativeButton("Cancel",(d,i) -> back.run()));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String value = name.getText().toString().trim();
            if (!book.category(old,value,colors.indexOfChild(colors.findViewById(colors.getCheckedRadioButtonId())))) {
                name.setError("Choose a unique name. Up to 48 categories.");
                return;
            }
            if (old != null && old.equals(filter)) filter = value;
            persist();
            back.run();
        });
    }

    private void manage() {
        ArrayList<String> labels = new ArrayList<>();
        labels.add("New category");
        for (String tag : book.categories) labels.add(tag + " · " + Library.COLORS[book.colors.get(tag)]);
        menu("Categories", labels.toArray(new String[0]), index -> {
            if (index == 0) { edit(null,this::manage); return; }
            String tag = book.categories.get(index-1);
            menu(tag,new String[]{"Rename or recolor","Move up","Move down","Delete category"}, action -> {
                if (action == 0) { edit(tag,this::manage); return; }
                if (action == 3) {
                    show(reader.readerDialog().setTitle("Delete " + tag + "?")
                        .setMessage("The saved items and their private notes stay on this phone.")
                        .setPositiveButton("Delete",(d,i) -> {
                            if (!ready()) return;
                            book.deleteCategory(tag);
                            if (tag.equals(filter)) filter = null;
                            persist();
                            manage();
                        }).setNegativeButton("Cancel",(d,i) -> manage()));
                    return;
                }
                int to = index-1 + (action == 1 ? -1 : 1);
                if (to >= 0 && to < book.categories.size()) Collections.swap(book.categories,index-1,to);
                persist();
                manage();
            });
        });
    }

    private void options() {
        String[] labels = { oldest ? "Newest first" : "Oldest first", "Manage categories", "Default category",
            book.prompt ? "Turn off category prompts" : "Show category prompts", "Copy website saves", "Export a copy",
            "Restore a backup", "Clear phone library"};
        menu("Phone library", labels, i -> {
            switch (i) {
                case 0 -> { oldest = !oldest; browse(); }
                case 1 -> manage();
                case 2 -> chooseCategory(false);
                case 3 -> { book.prompt = !book.prompt; persist(); browse(); }
                case 4 -> chooseCategory(true);
                case 5 -> export();
                case 6 -> app.pickLibrary(owner, "restore", false);
                case 7 -> show(reader.readerDialog().setTitle("Clear this phone library?")
                    .setMessage("Permanently erase " + book.items.size() + " saved texts, private notes and all categories for this account. Uninstalling also removes local drafts. Website saves and exported files stay unchanged.")
                    .setNegativeButton("Cancel",(d,n) -> browse()).setPositiveButton("Erase library",(d,n) -> {
                        if (!ready()) return;
                        book.items.clear();
                        book.categories.clear();
                        book.colors.clear();
                        book.checkAtLaunch = false;
                        book.importTag = book.defaultTag = "";
                        filter = null;
                        persist();
                        browse();
                    }));
            }
        });
    }

    private void chooseCategory(boolean importing) {
        List<String> labels = new ArrayList<>();
        labels.add("Uncategorized");
        labels.addAll(book.categories);
        menu(importing ? "Copy into" : "Default category",labels.toArray(new String[0]), i -> {
            String tag = i == 0 ? "" : labels.get(i);
            if (importing) {
                book.importTag = tag;
                show(reader.readerDialog().setTitle("Copy website saves")
                    .setMessage("Copy the visible text of loaded items. Stop at any time and resume by copying again. Existing links are skipped.")
                    .setPositiveButton("Copy now",(d,n) -> {
                        if (ready()) { persist(); app.requestSaves(owner); }
                    }).setNeutralButton(book.checkAtLaunch ? "Disable launch check" : "Check at launch",(d,n) -> {
                        if (!ready()) return;
                        book.checkAtLaunch = !book.checkAtLaunch;
                        persist();
                        browse();
                    }).setNegativeButton("Cancel",null));
            } else { book.defaultTag = tag; persist(); browse(); }
        });
    }

    void copy(JSONArray rows) {
        if (!ready() || copying) return;
        ArrayList<Library.Item> items = new ArrayList<>();
        for (int i=0;i<rows.length();i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row != null) items.add(item(row));
        }
        if (items.isEmpty()) { toast("No loaded saves to copy."); return; }
        Library.Import batch = book.new Import(items);
        show(reader.readerDialog().setTitle("Copy website saves").setMessage("Preparing…")
            .setNegativeButton("Stop",null));
        copying = true;
        AlertDialog progress = dialog;
        Button button = progress.getButton(AlertDialog.BUTTON_NEGATIVE);
        Runnable task = new Runnable() {
            public void run() {
                if (!ready() || !progress.isShowing()) return;
                boolean more = batch.advance();
                progress.setMessage(batch.summary());
                if (more) {
                    // Give input a turn before copying the next group.
                    button.postOnAnimation(this);
                } else {
                    if (batch.added > 0) persist();
                    button.setText("Done");
                }
            }
        };
        progress.setOnDismissListener(d -> {
            button.removeCallbacks(task);
            copying = false;
            if (ready() && batch.processed < items.size() && batch.added > 0) persist();
        });
        button.postOnAnimation(task);
    }

    private void export() {
        menu("Export",new String[]{"Readable web page","CSV table","Restorable backup"}, i -> {
            String type = new String[]{"html","csv","backup"}[i];
            show(reader.readerDialog().setTitle("Include private notes?")
                .setMessage("Other apps and people with access to the destination can read this copy.")
                .setPositiveButton("Include notes",(d,n) -> app.pickLibrary(owner,type,true))
                .setNeutralButton("Omit notes",(d,n) -> app.pickLibrary(owner,type,false))
                .setNegativeButton("Cancel",null));
        });
    }

    void transfer(Uri uri, String type, boolean notes, android.graphics.Bitmap image, String article) {
        if (!ready() || !"content".equals(uri.getScheme())) return;
        Library data = type.equals("txt") || type.equals("png") || type.equals("restore") ? null : book.snapshot();
        worker.execute(() -> {
            try {
                if (type.equals("restore")) {
                    try (InputStream in = app.getContentResolver().openInputStream(uri)) {
                        if (in == null) throw new IOException();
                        Library backup = Library.read(in,false);
                        handler.post(() -> {
                            if (!ready()) return;
                            show(reader.readerDialog().setTitle("Restore " + backup.items.size() + " saves?")
                                .setMessage("Merge into this account. Keep existing links and private notes.")
                                .setPositiveButton("Merge",(d,i) -> {
                                    if (!ready()) return;
                                    int count = book.merge(backup);
                                    persist();
                                    toast(count + " restored · " + (backup.items.size()-count) + " skipped");
                                    browse();
                                }).setNegativeButton("Cancel",null));
                        });
                    }
                } else {
                    try (OutputStream out = app.getContentResolver().openOutputStream(uri,"wt")) {
                        if (out == null) throw new IOException();
                        if (type.equals("txt")) {
                            if (article == null || article.isBlank()) throw new IOException();
                            out.write(article.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        } else if (type.equals("png")) {
                            if (image == null || !image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out)) throw new IOException();
                        } else if (type.equals("backup")) data.write(out,notes,false);
                        else data.export(out,notes,type.equals("csv"));
                    }
                    handler.post(() -> toast("Copy exported"));
                }
            } catch (IOException | RuntimeException failure) {
                handler.post(() -> toast("Couldn’t use this file. Check the file and try again."));
            }
        });
    }
}
