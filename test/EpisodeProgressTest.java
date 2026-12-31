package applet;

public final class EpisodeProgressTest {
    public static void main(String[] args) {
        if (!EpisodeProgressTest.class.desiredAssertionStatus()) throw new AssertionError("Enable assertions");
        EpisodeProgress progress = new EpisodeProgress("");
        String post = "/home/post/p-1", other = "/inbox/post/1";
        assert !progress.observe(post, "", "", "", 14, 100);
        assert !progress.observe(post, "first", "new", "", 14, 100);
        assert !progress.observe(post, "first", "", "different", 100, 100);
        assert !progress.observe(post, "", "first", "", 14, 0);
        assert !progress.observe(post, "", "first", "", 101, 100);
        assert !progress.observe("/chat/1", "", "first", "", 14, 100);
        assert progress.get(post, 100) == null;
        assert progress.observe(post, "", "first", "", 14, 100);
        assert !progress.observe(post, "first", "first", "", 14, 100);
        assert progress.get(other, 101).label().equals("On this phone · 0:14 / 1:40");
        assert progress.get(other, 160) == null;
        assert progress.get("/inbox/post/10", 0) == null;
        assert !progress.snapshot().contains("first");
        assert !progress.snapshot().contains(post);
        assert progress.observe(post, "first", "first", "", 100, 100);
        assert !progress.get(other, 0).ended();
        assert progress.observe(post, "first", "", "first", 100, 100);
        EpisodeProgress restored = new EpisodeProgress(progress.snapshot() + "malformed\n1 2 0 1\n");
        assert restored.get(other, 100).ended();
        assert restored.get(other, 100).label().equals("Finished on this phone");
        assert new EpisodeProgress("").get(other, 0) == null;
        assert restored.observe(post, "", "second", "", 1, 100);
        assert !restored.get(other, 0).ended();
        assert EpisodeProgress.stamp(3602).equals("1:00:02");
        for (int i = 2; i <= 101; i++)
            assert restored.observe("/home/post/p-" + i, "", "key", "", 2, 100);
        assert restored.get(post, 0) == null;
        assert restored.snapshot().lines().count() == 100;
        System.out.println("Episode progress checks passed");
    }
}
