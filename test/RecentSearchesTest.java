package applet;

import java.util.ArrayList;
import java.util.List;

public final class RecentSearchesTest {
    public static void main(String[] args) {
        if (!RecentSearchesTest.class.desiredAssertionStatus()) throw new AssertionError("Enable assertions");
        RecentSearches recent = new RecentSearches();
        assert !recent.hasTerms();
        recent.record("one");
        recent.record("two");
        recent.record("one");
        recent.remove("two");
        assert recent.hasTerms();
        recent.remove("one");
        assert !recent.hasTerms();
        for (int i = 0; i < 9; i++) recent.record("term " + i);
        recent.record("term 5");
        List<String> terms = new ArrayList<>();
        recent.terms().forEach(terms::add);
        assert terms.equals(List.of("term 5", "term 8", "term 7", "term 6", "term 4", "term 3", "term 2", "term 1"));
        recent.clear();
        assert !recent.hasTerms();
        System.out.println("Recent search checks passed");
    }
}
