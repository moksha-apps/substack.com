package applet;

import java.util.ArrayDeque;
import java.util.LinkedHashSet;
import java.util.List;

/** A single foreground request. Never stores an audio URL or resumes after restart. */
final class EpisodeRun {
    private final String owner;
    private final ArrayDeque<String> remaining;
    private String route, key = "";
    private boolean started;
    long pauseAt;
    /** The Play this belongs to, and where its first episode goes on when that is not negative. */
    int wish, from = -1;

    EpisodeRun(String owner, List<String> links) {
        this.owner = owner;
        LinkedHashSet<String> posts = new LinkedHashSet<>();
        for (String link : links) {
            if (!link.matches("https://substack\\.com/(home|inbox)/post/(p-)?[0-9]{1,24}")) continue;
            String id = link.substring(link.lastIndexOf('/') + 1).replaceFirst("^p-","");
            posts.add("/home/post/p-" + id);
            if (posts.size() == Library.LIMIT) break;
        }
        remaining = new ArrayDeque<>(posts);
        advance();
    }

    private void advance() {
        route = remaining.pollFirst();
        key = "";
        started = false;
    }

    String route() { return route; }

    /** What is left to play, starting with the current episode. */
    List<String> links() {
        List<String> links = new java.util.ArrayList<>();
        if (route != null) links.add("https://substack.com" + route);
        for (String next : remaining) links.add("https://substack.com" + next);
        return links;
    }

    int count() { return route == null ? 0 : remaining.size() + 1; }

    boolean start(String verified, String path, long now) {
        if (started || !matches(verified,path,now)) return false;
        started = true;
        return true;
    }

    private boolean matches(String verified, String path, long now) {
        return owner.equals(verified) && route != null && route.equals(path) && (pauseAt == 0 || now < pauseAt);
    }

    enum Status { WAIT, NEXT, STOP }

    Status observe(String verified, String path, String active, String ended, long now) {
        if (!started || !matches(verified,path,now)) return Status.STOP;
        if (!ended.isEmpty()) {
            if (!key.equals(ended) || !active.isEmpty()) return Status.STOP;
            advance();
            return route == null ? Status.STOP : Status.NEXT;
        }
        if (!key.isEmpty() && !key.equals(active)) return Status.STOP;
        key = active;
        return Status.WAIT;
    }
}
