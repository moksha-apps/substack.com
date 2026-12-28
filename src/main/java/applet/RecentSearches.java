package applet;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

// Activity memory only. Clear these terms with the rest of the owner's view state.
final class RecentSearches {
    private final ArrayDeque<String> terms = new ArrayDeque<>();

    void record(String term) {
        terms.remove(term);
        terms.addFirst(term);
        if (terms.size() > 8) terms.removeLast();
    }

    // The card renders the first line as its headline. Never suggest a Note body or the deck.
    static String cardTitle(String kind, String text) {
        if (!kind.equals("post") && !kind.equals("episode")) return "";
        int end = text.indexOf('\n');
        return (end < 0 ? text : text.substring(0,end)).trim();
    }

    // Suggestions fill the field. They never add history or send a query.
    List<String> suggestions(String input, List<String> loaded) {
        String query = input.trim().toLowerCase(Locale.ROOT);
        if (query.isEmpty() || query.length() > 180) return java.util.Collections.emptyList();
        LinkedHashMap<String, String> candidates = new LinkedHashMap<>();
        for (String value : terms) candidates.putIfAbsent(value.toLowerCase(Locale.ROOT), value);
        for (String value : loaded) {
            String label = value.trim();
            if (!label.isEmpty() && label.length() <= 180 && !label.equals(".") && !label.equals("..")
                    && !label.contains("\n") && !label.contains("\r") && !label.contains("://"))
                candidates.putIfAbsent(label.toLowerCase(Locale.ROOT), label);
        }
        List<String> matches = new ArrayList<>();
        for (boolean prefix : new boolean[]{true, false}) {
            for (var entry : candidates.entrySet()) {
                String key = entry.getKey();
                if (!key.equals(query) && key.contains(query) && key.startsWith(query) == prefix)
                    matches.add(entry.getValue());
                if (matches.size() == 5) return matches;
            }
        }
        return matches;
    }

    Iterable<String> terms() { return terms; }
    boolean hasTerms() { return !terms.isEmpty(); }
    void clear() { terms.clear(); }
    void remove(String term) { terms.remove(term); }
}
