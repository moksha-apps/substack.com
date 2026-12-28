package applet;

import java.util.ArrayDeque;

// Activity memory only. Clear these terms with the rest of the owner's view state.
final class RecentSearches {
    private final ArrayDeque<String> terms = new ArrayDeque<>();

    void record(String term) {
        terms.remove(term);
        terms.addFirst(term);
        if (terms.size() > 8) terms.removeLast();
    }

    Iterable<String> terms() { return terms; }
    boolean hasTerms() { return !terms.isEmpty(); }
    void clear() { terms.clear(); }
    void remove(String term) { terms.remove(term); }
}
