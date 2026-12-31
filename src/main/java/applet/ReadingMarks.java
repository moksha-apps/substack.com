package applet;

import java.util.Collection;
import java.util.LinkedHashSet;

/** Personal view of loaded items, independent of Substack's read receipts. */
final class ReadingMarks {
    private static final int MAX = 1000;
    private final LinkedHashSet<String> entries = new LinkedHashSet<>();

    ReadingMarks(String serialized) {
        for (String link : serialized.split("\n")) {
            if (Library.allowed(link)) remember(link);
        }
    }

    /**
     * Whether this is all a list of marks. A value of another type, or one with a line nobody here wrote, is damaged.
     * It may be read, but a write would replace it with only the lines that could be read.
     */
    static boolean whole(Object stored) {
        if (stored == null || stored.equals("")) return true;
        if (!(stored instanceof String lines)) return false;
        for (String link : lines.split("\n", -1)) if (!Library.allowed(link)) return false;
        return true;
    }

    boolean contains(String link) { return entries.contains(link); }

    void change(Collection<String> links, boolean mark) {
        for (String link : links) {
            if (!mark) entries.remove(link);
            else if (Library.allowed(link)) remember(link);
        }
    }

    private void remember(String link) {
        entries.remove(link);
        entries.add(link);
        if (entries.size() > MAX) entries.remove(entries.iterator().next());
    }

    String snapshot() { return String.join("\n",entries); }
}
