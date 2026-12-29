package applet;

import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** One verified reader's bounded text library. Never stores player URLs or site credentials. */
final class Library {
    static final int LIMIT = 500, CATEGORIES = 48;
    static final String[] COLORS = {"Wine", "Ember", "Gold", "Plum", "Slate", "Sand"};
    static final class Item {
        final String link, author, text;
        final long saved;
        String note = "";
        /** The title and publication Substack shows to everyone. Empty when nothing said so, and never taken from the text. */
        String title = "", pub = "";
        /** How the post looked when it was saved, on its way to the store for that. It is no part of the list. */
        String look = "";
        final Set<String> tags = new LinkedHashSet<>();

        Item(String link, String author, String text, long saved) {
            this.link = link;
            this.author = author;
            this.text = text;
            this.saved = saved;
        }

        boolean matches(String term) {
            String query = term.toLowerCase(Locale.ROOT);
            return text.toLowerCase(Locale.ROOT).contains(query) || author.toLowerCase(Locale.ROOT).contains(query)
                || note.toLowerCase(Locale.ROOT).contains(query);
        }
    }

    private static final int PUBLIC = 1;
    final Map<String, Item> items = new LinkedHashMap<>();
    final List<String> categories = new ArrayList<>();
    final Map<String, Integer> colors = new HashMap<>();
    final Map<String,String> titles = new HashMap<>();
    final List<String> queue = new ArrayList<>();
    boolean prompt = true, checkAtLaunch;
    String defaultTag = "", importTag = "";

    static boolean allowed(String value) {
        if (value.length() > 2048) return false;
        try {
            URI url = URI.create(value);
            if (!"https".equals(url.getScheme()) || url.getHost() == null || url.getRawUserInfo() != null ||
                    url.getPort() != -1 || url.getRawQuery() != null || url.getRawFragment() != null) return false;
            String path = url.getRawPath();
            if ("substack.com".equals(url.getRawAuthority())) return path.matches(
                "/(?:(?:home|inbox)/post/(?:p-)?[0-9]+|(?:@[\\w.-]+|profile/[0-9]+-[\\w-]+)/note/c-[0-9]+)");
            return path.matches("/p/[a-zA-Z0-9_.-]+") && !path.endsWith("/..") && !path.endsWith("/.");
        } catch (IllegalArgumentException malformed) { return false; }
    }

    boolean save(Item item, String tag) {
        if (items.containsKey(item.link) || items.size() >= LIMIT || !allowed(item.link) ||
                item.text.isBlank() || item.text.length() > 4000 || item.author.length() > 200 || item.saved < 0) return false;
        if (colors.containsKey(tag)) item.tags.add(tag);
        items.put(item.link, item);
        return true;
    }

    /** One bounded pass over the loaded page. A new pass after Stop skips saved links. */
    final class Import {
        private static final int BATCH = 8;
        private final List<Item> rows;
        private final String category = importTag;
        int processed, added, duplicates, full, skipped;

        Import(List<Item> rows) { this.rows = rows; }

        boolean advance() {
            int end = Math.min(processed + BATCH, rows.size());
            while (processed < end) {
                Item item = rows.get(processed++);
                if (items.containsKey(item.link)) duplicates++;
                else if (items.size() >= LIMIT) full++;
                else if (save(item, category)) added++;
                else skipped++;
            }
            return processed < rows.size();
        }

        String summary() {
            return processed + " of " + rows.size() + " · " + added + " new · " + duplicates + " duplicates"
                + (skipped == 0 ? "" : " · " + skipped + " unavailable")
                + (full == 0 ? "" : " · " + full + " skipped because the library is full");
        }
    }

    boolean category(String old, String name, int color) {
        name = name.trim();
        if (name.isBlank() || name.length() > 40 || color < 0 || color >= COLORS.length) return false;
        for (String known : categories) if (!known.equals(old) && known.equalsIgnoreCase(name)) return false;
        if (old == null) {
            if (categories.size() >= CATEGORIES) return false;
            categories.add(name);
        } else {
            if (!colors.containsKey(old)) return false;
            categories.set(categories.indexOf(old), name);
            replace(old, name);
        }
        colors.put(name, color);
        return true;
    }

    void deleteCategory(String old) {
        if (categories.remove(old)) replace(old, "");
    }

    private void replace(String old, String name) {
        colors.remove(old);
        for (Item item : items.values()) if (item.tags.remove(old) && !name.isEmpty()) item.tags.add(name);
        if (old.equals(defaultTag)) defaultTag = name;
        if (old.equals(importTag)) importTag = name;
    }

    /** What bringing in a backup would do. Nothing is written while asking. */
    record Fit(int known, int added, int posts, int categories, int unfiled) {
        boolean whole() { return posts == 0 && categories == 0; }
    }

    Fit fit(Library incoming) {
        int room = LIMIT - items.size(), places = CATEGORIES - categories.size(), known = 0, added = 0, posts = 0, unfiled = 0;
        Set<String> lost = new HashSet<>();
        for (String name : incoming.categories)
            if (categories.stream().noneMatch(name::equalsIgnoreCase) && places-- <= 0) lost.add(name);
        for (Item item : incoming.items.values()) {
            if (items.containsKey(item.link)) known++;
            else if (room-- <= 0) posts++;
            else {
                added++;
                if (!Collections.disjoint(item.tags, lost)) unfiled++;
            }
        }
        return new Fit(known, added, posts, lost.size(), unfiled);
    }

    int merge(Library incoming) {
        Map<String, String> names = new HashMap<>();
        for (String name : incoming.categories) {
            String local = categories.stream().filter(name::equalsIgnoreCase).findFirst().orElse(name);
            if (!colors.containsKey(local) && !category(null, name, incoming.colors.get(name))) continue;
            names.put(name, local);
        }
        int added = 0;
        for (Item item : incoming.items.values()) {
            Item copy = new Item(item.link, item.author, item.text, item.saved);
            if (!save(copy, "")) continue;
            copy.note = item.note;
            for (String tag : item.tags) if (names.containsKey(tag)) copy.tags.add(names.get(tag));
            added++;
        }
        return added;
    }

    Library snapshot() {
        Library copy = new Library();
        copy.categories.addAll(categories);
        copy.colors.putAll(colors);
        for (Item item : items.values()) {
            Item cloned = new Item(item.link,item.author,item.text,item.saved);
            cloned.tags.addAll(item.tags);
            cloned.note = item.note;
            cloned.title = item.title;
            cloned.pub = item.pub;
            copy.items.put(item.link,cloned);
        }
        copy.queue.addAll(queue);
        copy.titles.putAll(titles);
        copy.prompt = prompt;
        copy.checkAtLaunch = checkAtLaunch;
        copy.defaultTag = defaultTag;
        copy.importTag = importTag;
        return copy;
    }

    void write(OutputStream stream, boolean notes, boolean local) throws IOException {
        DataOutputStream out = new DataOutputStream(stream);
        out.writeUTF("Substack phone library");
        out.writeInt(categories.size());
        for (String tag : categories) {
            out.writeUTF(tag);
            out.writeInt(colors.get(tag));
        }
        out.writeInt(items.size());
        for (Item item : items.values()) {
            out.writeUTF(item.link);
            out.writeUTF(item.text);
            out.writeUTF(item.author);
            out.writeLong(item.saved);
            out.writeUTF(notes ? item.note : "");
            out.writeInt(item.tags.size());
            for (String tag : item.tags) out.writeUTF(tag);
        }
        if (local) {
            out.writeBoolean(prompt);
            out.writeBoolean(checkAtLaunch);
            out.writeUTF(defaultTag);
            out.writeUTF(importTag);
            out.writeInt(queue.size());
            for (String url : queue) {
                out.writeUTF(url);
                out.writeUTF(titles.getOrDefault(url,""));
            }
            // Public titles come last, so a list from before they were kept still opens. It has none.
            List<Item> open = new ArrayList<>();
            for (Item item : items.values()) if (!item.title.isEmpty()) open.add(item);
            if (!open.isEmpty()) {
                out.writeByte(PUBLIC);
                out.writeInt(open.size());
                for (Item item : open) {
                    out.writeUTF(item.link);
                    out.writeUTF(item.title);
                    out.writeUTF(item.pub);
                }
            }
        }
        out.flush();
    }

    /** Entries of this phone's own list that couldn't be read, or only in part. */
    int skipped;
    /** Whether the file ended early or stopped making sense, so nobody can tell how much more it held. */
    boolean cut;
    /** A backup is taken whole or not at all. */
    private boolean strict;
    /** What the section being read still has to give. It is lost if the file ends there. */
    private int expected;

    /** The file no longer says where the next entry begins. */
    private static final class Lost extends IOException {}

    private static int count(DataInputStream in, int max) throws IOException {
        int value = in.readInt();
        if (value < 0 || value > max) throw new Lost();
        return value;
    }

    /** One text, or null if its letters are damaged. Its length is known, so the next one can still be found. */
    private String words(DataInputStream in) throws IOException {
        try { return in.readUTF(); }
        catch (UTFDataFormatException damaged) {
            if (strict) throw damaged;
            return null;
        }
    }

    private void skip() throws IOException {
        if (strict) throw new IOException();
        skipped++;
    }

    /**
     * Reads a list. A backup has to be right to its last byte. This phone's own list gives every entry that can be
     * read and counts the others, and is refused only when nothing in it can be.
     */
    static Library read(InputStream stream, boolean local) throws IOException {
        DataInputStream in = new DataInputStream(new BufferedInputStream(stream));
        if (!in.readUTF().equals("Substack phone library")) throw new IOException();
        Library result = new Library();
        result.strict = !local;
        try { result.fill(in, local); }
        catch (EOFException | Lost end) {
            if (!local) throw end;
            result.skipped += result.expected;
            result.cut = true;
        }
        if ((result.skipped > 0 || result.cut) && result.items.isEmpty() && result.categories.isEmpty() && result.queue.isEmpty()) throw new IOException();
        return result;
    }

    private void fill(DataInputStream in, boolean local) throws IOException {
        // A category that is lost here is counted once, not again with every post that was in it.
        Set<String> lost = new HashSet<>();
        // The same for a post: its public title comes later in the file and says nothing without it.
        int gone = 0;
        int named = count(in, CATEGORIES);
        for (expected = named; expected > 0; expected--) {
            String name = words(in);
            int color = in.readInt();
            if (name != null && name.equals(name.trim()) && category(null, name, color)) continue;
            if (name != null) lost.add(name);
            skip();
        }
        for (expected = count(in, LIMIT); expected > 0; expected--) {
            String url = words(in), text = words(in), author = words(in);
            long saved = in.readLong();
            String note = words(in);
            boolean whole = note != null && note.length() <= 1000;
            Set<String> tags = new LinkedHashSet<>();
            for (int left = count(in, named); left > 0; left--) {
                String name = words(in);
                if (name != null && colors.containsKey(name) && tags.add(name)) continue;
                if (strict || !lost.contains(name)) whole = false;
            }
            Item item = url == null || text == null || author == null ? null : new Item(url, author, text, saved);
            boolean kept = item != null && save(item, "");
            if (!kept || !whole) skip();
            if (!kept) {
                gone++;
                continue;
            }
            if (note != null && note.length() <= 1000) item.note = note;
            item.tags.addAll(tags);
        }
        if (local) {
            prompt = in.readBoolean();
            checkAtLaunch = in.readBoolean();
            defaultTag = setting(words(in), lost);
            importTag = setting(words(in), lost);
            for (expected = count(in, LIMIT); expected > 0; expected--) {
                String link = words(in), title = words(in);
                if (link == null || !allowed(link) || queue.contains(link)) { skip(); continue; }
                if (title == null || title.length() > 500) skip();
                else if (!title.isEmpty()) titles.put(link,title);
                queue.add(link);
            }
        }
        int more = in.read();
        if (local && more == PUBLIC) {
            for (expected = count(in, LIMIT); expected > 0; expected--) {
                String link = words(in), title = words(in), pub = words(in);
                Item item = link == null ? null : items.get(link);
                if (item == null) {
                    // Each post that was lost above may leave one title behind. Any more are damage of their own. The
                    // links can't tell which is which, because the damage may be in the link itself.
                    if (link != null && gone > 0) gone--; else skip();
                    continue;
                }
                if (!item.title.isEmpty() || title == null || pub == null || title.isBlank() || title.length() > 500 || pub.length() > 200) { skip(); continue; }
                item.title = title;
                item.pub = pub;
            }
            more = in.read();
        }
        if (more != -1) throw new Lost();
    }

    /**
     * A setting can only name a category that is there. Letters that can't be read, and a name that no category ever
     * had, are damage and are counted. One that went with its category was counted there.
     */
    private String setting(String tag, Set<String> lost) throws IOException {
        if (tag != null && (tag.isEmpty() || colors.containsKey(tag))) return tag;
        if (tag == null || !lost.contains(tag)) skip();
        return "";
    }

    private static String html(String s) {
        return s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;");
    }

    private static String field(String s) {
        if (s.trim().matches("(?s)^[=+@-].*") || s.startsWith("\t") || s.startsWith("\r")) s = "'" + s;
        return "\"" + s.replace("\"","\"\"") + "\"";
    }

    void export(OutputStream stream, boolean notes, boolean csv) throws IOException {
        Writer out = new BufferedWriter(new OutputStreamWriter(stream, StandardCharsets.UTF_8));
        out.write(csv ? "Saved,Author,Text,Link,Categories" + (notes ? ",Note" : "") + "\r\n"
            : "<!doctype html><meta charset=utf-8><title>Saved on this phone</title><h1>Saved on this phone</h1>");
        for (Item item : items.values()) {
            String when = java.time.Instant.ofEpochMilli(item.saved).toString();
            String tags = String.join(", ", item.tags);
            if (csv) {
                out.write(String.join(",", field(when),field(item.author),field(item.text),field(item.link),field(tags))
                    + (notes ? "," + field(item.note) : "") + "\r\n");
            } else {
                out.write("<article><h2>" + html(item.author) + "</h2><p>" + when + " · " + html(tags)
                    + "</p><p>" + html(item.text).replace("\n","<br>") + "</p>"
                    + (notes ? "<blockquote>" + html(item.note) + "</blockquote>" : "")
                    + "<a rel=\"noreferrer\" href=\"" + html(item.link) + "\">Original</a></article>");
            }
        }
        out.flush();
    }
}
