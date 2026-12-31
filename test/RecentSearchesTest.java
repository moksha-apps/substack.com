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
        List<String> loaded = List.of("A field guide", "Field notes", "FIELD NOTES", "Fields",
            "https://example.org/field", "Field\nbody", "Field" + "x".repeat(181));
        recent.record("Field trips");
        recent.record("FIELD notes");
        assert recent.suggestions(" FiELD ", loaded).equals(
            List.of("FIELD notes", "Field trips", "Fields", "A field guide"));
        assert recent.suggestions("", loaded).isEmpty();
        assert recent.suggestions("field notes", loaded).isEmpty();
        assert recent.suggestions("unseen", loaded).isEmpty();
        assert recent.suggestions("i", List.of("i1","i2","i3","i4","i5","i6")).size() == 5;
        recent.remove("FIELD notes");
        assert recent.suggestions("field", loaded).get(0).equals("Field trips");
        recent.clear();
        assert recent.suggestions("field", List.of()).isEmpty();
        List<String> cards = List.of(RecentSearches.cardTitle("episode", "Field recordings\n42:35"),
            RecentSearches.cardTitle("post", "Fieldwork\nA long excerpt"),
            RecentSearches.cardTitle("note", "Field trip"), RecentSearches.cardTitle("episode", "Fireside"));
        assert recent.suggestions("fi", cards).equals(List.of("Field recordings", "Fieldwork", "Fireside"));
        assert recent.suggestions("excerpt", cards).isEmpty();
        assert recent.suggestions("42", cards).isEmpty();
        System.out.println("Recent search checks passed");
    }
}
