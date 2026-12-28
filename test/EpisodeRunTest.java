package applet;

import java.util.List;
import static applet.EpisodeRun.Status.*;

public class EpisodeRunTest {
    static EpisodeRun make() {
        return new EpisodeRun("a",List.of("https://substack.com/inbox/post/1","https://substack.com/home/post/p-1",
            "https://substack.com/chat/2","https://example.org/p/other","https://substack.com/home/post/p-2"));
    }

    public static void main(String[] args) {
        if (!EpisodeRunTest.class.desiredAssertionStatus()) throw new AssertionError("Enable assertions");
        EpisodeRun run = make();
        String first = "/home/post/p-1", second = "/home/post/p-2";
        assert run.count() == 2 && run.route().equals(first);
        assert !run.start("b",first,1) && !run.start("a",second,1);
        assert run.start("a",first,1) && !run.start("a",first,2);
        assert run.observe("a",first,"","",2) == WAIT;
        assert run.observe("a",first,"key","",3) == WAIT;
        assert run.observe("a",first,"","key",4) == NEXT;
        assert run.route().equals(second) && run.count() == 1;
        assert run.start("a",second,5);
        assert run.observe("a",second,"last","",6) == WAIT;
        assert run.observe("a",second,"","last",7) == STOP;
        assert run.count() == 0;
        for (String reason : List.of("owner","route","replacement","ended","expired")) {
            run = make();
            assert run.start("a",first,1);
            assert run.observe("a",first,"key","",2) == WAIT;
            if (reason.equals("expired")) run.pauseAt = 3;
            assert run.observe(reason.equals("owner") ? "b":"a", reason.equals("route") ? second:first,
                reason.equals("replacement") ? "new":"", reason.equals("ended") ? "wrong":"key",3) == STOP;
            assert run.route().equals(first);
        }
        System.out.println("Episode continuity passed");
    }
}
