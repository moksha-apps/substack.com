package applet;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Run with java -ea after compiling with Library.java. */
public class LibraryTest {
    private static Library.Item item(int id) {
        return new Library.Item("https://substack.com/home/post/p-" + id, "=synthetic",
            "<script>test</script> “Text”,\n第二段", 1234567890L);
    }

    private static byte[] encode(Library book, boolean notes, boolean local) throws IOException {
        var bytes = new ByteArrayOutputStream();
        book.write(bytes, notes, local);
        return bytes.toByteArray();
    }

    public static void main(String[] args) throws IOException {
        if (!LibraryTest.class.desiredAssertionStatus()) throw new AssertionError("Enable assertions");
        Library book = new Library();
        assert book.category(null, "Stories", 0);
        assert !book.category(null, "   sTORIES ", 3);
        assert !book.category(null,"Bad color",6);
        assert book.category(null,"Travel",5);
        assert book.save(item(1),"Stories");
        assert !book.save(item(1),"Travel");
        Library.Item first = book.items.get(item(1).link);
        first.tags.add("Travel");
        first.note = "Private note";
        assert first.matches("pRIVATE");
        assert first.matches("第二段");
        assert book.category("Stories", "Fiction", 1);
        assert first.tags.contains("Fiction") && !first.tags.contains("Stories");
        book.deleteCategory("Travel");
        assert first.tags.size() == 1 && book.items.size() == 1;
        book.defaultTag = "Fiction";
        book.checkAtLaunch = true;
        book.queue.add(first.link);
        book.titles.put(first.link,"Synthetic episode");
        Library copy = book.snapshot();
        copy.items.get(first.link).note = "New text";
        assert first.note.equals("Private note");
        byte[] local = encode(book,true,true);
        Library reopened = Library.read(new ByteArrayInputStream(local), true);
        assert reopened.items.get(first.link).note.equals(first.note);
        assert reopened.checkAtLaunch && reopened.defaultTag.equals("Fiction");
        assert reopened.queue.equals(book.queue);
        assert reopened.titles.equals(book.titles);
        byte[] backup = encode(book,false,false);
        Library restored = Library.read(new ByteArrayInputStream(backup),false);
        assert restored.items.get(first.link).note.isEmpty();
        assert !restored.checkAtLaunch && restored.queue.isEmpty();
        assert restored.save(item(2),"Fiction");
        assert book.merge(restored) == 1;
        assert book.merge(restored) == 0;
        assert book.items.get(first.link).note.equals("Private note");
        assert !Library.allowed("https://substack.com/chat/123");
        assert !Library.allowed("https://substack.com/home/post/p-7?secret=123");
        assert !Library.allowed("https://reader@example.org/p/post");
        assert !Library.allowed("javascript:alert()");
        assert Library.allowed("https://example.org/p/a-post");
        for (int length : new int[]{0,5,backup.length-1,backup.length+1}) {
            try {
                Library.read(new ByteArrayInputStream(Arrays.copyOf(backup,length)),false);
                throw new AssertionError("Invalid backup accepted");
            } catch (IOException expected) { }
        }
        for (boolean csv : new boolean[]{true,false}) {
            var stream = new ByteArrayOutputStream();
            book.export(stream,false,csv);
            String text = stream.toString(StandardCharsets.UTF_8);
            assert !text.contains("Private note");
            assert csv ? text.contains("\"'=synthetic\"") : text.contains("&lt;script&gt;") && !text.contains("<script>");
        }
        var loaded = new java.util.ArrayList<Library.Item>();
        for (int i=1; i<=24; i++) loaded.add(item(i));
        loaded.add(item(2));
        loaded.add(new Library.Item("https://substack.com/chat/123", "", "Unavailable", 1));
        Library collection = new Library();
        assert collection.category(null, "Weekend", 1);
        collection.importTag = "Weekend";
        Library.Import partial = collection.new Import(loaded);
        assert partial.advance();
        assert partial.added > 0 && partial.added < 24;
        assert collection.items.get(item(1).link).tags.contains("Weekend");
        collection.items.get(item(1).link).note = "Keep this";
        Library resumed = Library.read(new ByteArrayInputStream(encode(collection,true,true)),true);
        Library.Import rest = resumed.new Import(loaded);
        while (rest.advance()) {}
        assert rest.added == 24 - partial.added && rest.duplicates == partial.added + 1;
        assert rest.skipped == 1 && rest.full == 0 && rest.processed == loaded.size();
        assert resumed.items.get(item(1).link).note.equals("Keep this");
        assert resumed.items.get(item(24).link).tags.contains("Weekend");
        assert !rest.advance() && rest.processed == loaded.size();
        for (int id = 3; id <= Library.LIMIT; id++) assert book.save(item(id),"");
        assert !book.save(item(9999),"");
        Library.Import overflow = book.new Import(Arrays.asList(item(1), item(9999)));
        assert !overflow.advance() && overflow.full == 1 && overflow.duplicates == 1 && overflow.added == 0;
        assert overflow.summary().contains("library is full");
        System.out.println("Library checks passed");
    }
}
