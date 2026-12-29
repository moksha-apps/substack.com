package applet;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Positions reported by a played source. One instance per verified owner's reading marks. */
final class EpisodeProgress {
    private static final int LIMIT = 100;
    private static final Pattern POST = Pattern.compile("/(?:inbox|home)/post/(?:p-)?([0-9]{1,24})");
    private final LinkedHashMap<String, Position> positions = new LinkedHashMap<>();

    /** Lines that don't read as a position, as they were stored. */
    private final StringBuilder rest = new StringBuilder();

    record Position(int elapsed, int duration, boolean ended) {
        String label() {
            return ended ? "Finished on this phone" : "On this phone · " + stamp(elapsed) + " / " + stamp(duration);
        }
    }

    static String stamp(int seconds) {
        return seconds < 3600 ? String.format(Locale.ROOT,"%d:%02d", seconds / 60, seconds % 60)
            : String.format(Locale.ROOT,"%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60);
    }

    EpisodeProgress(String saved) {
        for (String line : saved.split("\n")) {
            String[] fields = line.split(" ", -1);
            if (fields.length != 4 || !fields[0].matches("[0-9]{1,24}") ||
                !fields[3].equals("0") && !fields[3].equals("1")) { rest(line); continue; }
            try {
                int elapsed = Integer.parseInt(fields[1]), duration = Integer.parseInt(fields[2]);
                if (real(elapsed, duration, fields[3].equals("1"))) remember(fields[0], elapsed, duration, fields[3].equals("1"));
                else rest(line);
            } catch (NumberFormatException unread) { rest(line); }
        }
    }

    private void rest(String line) { if (!line.isEmpty()) rest.append(line).append('\n'); }

    /** What this copy couldn't read. It goes back into storage beside the positions. */
    String rest() { return rest.toString(); }

    private static boolean real(int elapsed, int duration, boolean ended) {
        return elapsed >= 0 && duration > 0 && elapsed <= duration && (ended || elapsed > 0);
    }

    private boolean remember(String id, int elapsed, int duration, boolean ended) {
        if (!real(elapsed, duration, ended)) return false;
        Position mark = new Position(elapsed, duration, ended);
        if (mark.equals(positions.get(id))) return false;
        positions.remove(id);
        positions.put(id, mark);
        if (positions.size() > LIMIT) positions.remove(positions.keySet().iterator().next());
        return true;
    }

    boolean observe(String route, String previous, String active, String ended, int elapsed, int duration) {
        var post = POST.matcher(route);
        if (!post.matches()) return false;
        if (!ended.isEmpty()) {
            if (!active.isEmpty() || !ended.equals(previous)) return false;
        } else if (active.isEmpty() || !previous.isEmpty() && !previous.equals(active)) return false;
        return remember(post.group(1), elapsed, duration, !ended.isEmpty());
    }

    Position get(String route, int expectedSeconds) {
        var post = POST.matcher(route);
        if (!post.matches()) return null;
        Position mark = positions.get(post.group(1));
        if (mark == null || !(mark.ended() && mark.duration() == 1) && expectedSeconds > 0 && Math.abs(expectedSeconds - mark.duration()) > 2) return null;
        return mark;
    }

    /** Sets or clears "played" by hand. An unknown length is kept as one second. */
    boolean mark(String route, int seconds, boolean played) {
        var post = POST.matcher(route);
        if (!post.matches()) return false;
        int length = Math.max(1, seconds);
        return played ? remember(post.group(1), length, length, true) : positions.remove(post.group(1)) != null;
    }

    int size() { return positions.size(); }

    /** The places as they are now. What is played later doesn't change this copy. */
    Map<String, Position> held() { return new LinkedHashMap<>(positions); }

    /** Those of the given places that are still exactly the same here. */
    Map<String, Position> same(Map<String, Position> asked) {
        Map<String, Position> same = new LinkedHashMap<>(asked);
        same.entrySet().removeIf(one -> !one.getValue().equals(positions.get(one.getKey())));
        return same;
    }

    void drop(Map<String, Position> places) { positions.keySet().removeAll(places.keySet()); }

    /** Takes over the given places. */
    boolean join(Map<String, Position> places) {
        boolean changed = false;
        for (var one : places.entrySet())
            changed |= remember(one.getKey(), one.getValue().elapsed(), one.getValue().duration(), one.getValue().ended());
        return changed;
    }

    String snapshot() {
        StringBuilder saved = new StringBuilder();
        positions.forEach((id,mark) -> saved.append(id).append(' ').append(mark.elapsed()).append(' ')
            .append(mark.duration()).append(mark.ended() ? " 1\n" : " 0\n"));
        return saved.toString();
    }
}
