package applet;

import java.util.List;

public final class ReadingMarksTest {
    public static void main(String[] args) {
        if (!ReadingMarksTest.class.desiredAssertionStatus()) throw new AssertionError("Enable assertions");
        String a = "https://substack.com/home/post/p-100";
        String b = "https://substack.com/@sample/note/c-200";
        String other = "https://substack.com/chat/12345";
        ReadingMarks original = new ReadingMarks("");
        original.change(List.of(a, b, a, other),true);
        assert original.contains(a) && original.contains(b) && !original.contains(other);
        String undo = original.snapshot();
        original.change(List.of(a),false);
        assert !original.contains(a) && original.contains(b);
        ReadingMarks restored = new ReadingMarks(undo);
        assert restored.contains(a) && restored.contains(b);
        for (int i=0;i<1001;i++) restored.change(List.of("https://substack.com/inbox/post/"+i),true);
        assert !restored.contains(a);
        assert restored.snapshot().split("\n").length == 1000;
        assert !new ReadingMarks("").contains(a);
        System.out.println("Reading marks passed");
    }
}
