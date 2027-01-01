package applet;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/** Keep the original words at their old key. The optional address lets Drafts return to the conversation. */
record ReplyDraft(String key, String text, String attempt, String info, Address address, long edited) {
    private static final Pattern KEY = Pattern.compile("(?:(?:c-)?[0-9]{1,24}-(?:original|comment-[0-9]{1,24})|/chat/(?:thread/)?[0-9]{1,24})");
    private static String header(String key) { return "thread-" + key; }

    record Address(String route, String id, String author) {
        boolean chat() { return MainActivity.chatThread(id); }

        boolean identifies(String key) {
            boolean valid = chat() ? "/chat".equals(route) : MainActivity.isDetail(route) &&
                (id.matches("original|comment-[0-9]{1,24}") || MainActivity.noteTarget(route) && MainActivity.noteTarget(id));
            return valid && key.equals(MainActivity.replyKey(route, id));
        }
    }

    /** Called by the editor's single writer. Text and address must reach disk together. */
    static boolean store(SharedPreferences prefs, String key, Address address, String text) {
        if (!address.identifies(key)) return Prefs.settle(prefs, key, text, false);
        SharedPreferences.Editor next = Prefs.spare(prefs, prefs.edit(), key, header(key));
        if (text.isEmpty()) next.remove(key); else next.putString(key, text);
        if (text.isEmpty() && !prefs.contains(ReplyReview.marker(key))) next.remove(header(key));
        else next.putString(header(key), address.route() + "\n" + address.id() + "\n" + System.currentTimeMillis() + "\n" + address.author());
        return Prefs.settle(prefs, key, text, next.commit() && text.equals(prefs.getString(key, "")));
    }

    private static String words(Map<String, ?> all, String name) {
        return all.get(name) instanceof String text ? text : "";
    }

    /** Older drafts have text alone. Never infer a missing Note author or route from its words. */
    static List<ReplyDraft> list(SharedPreferences prefs) {
        Map<String, ?> all = prefs.getAll();
        List<ReplyDraft> result = new ArrayList<>();
        for (String field : all.keySet()) {
            String key = field.startsWith("review-") ? field.substring(7) : field;
            if (!KEY.matcher(key).matches() || !field.equals(key) && all.containsKey(key)) continue;
            String text = words(all, key), attempt = words(all, ReplyReview.marker(key)), info = words(all, header(key));
            if (text.isBlank() && previous(attempt).isBlank()) continue;
            Address address = null;
            long edited = 0;
            String[] parts = info.split("\n", 4);
            if (parts.length == 4 && parts[2].matches("[0-9]{1,16}")) {
                Address found = new Address(parts[0], parts[1], parts[3]);
                if (found.identifies(key)) { address = found; edited = Long.parseLong(parts[2]); }
            } else if (info.isEmpty() && MainActivity.chatThread(key)) {
                address = new Address("/chat", key, "");
            } else if (info.isEmpty() && Character.isDigit(key.charAt(0))) {
                int dash = key.indexOf('-');
                address = new Address("/home/post/p-" + key.substring(0, dash), key.substring(dash + 1), "");
            }
            result.add(new ReplyDraft(key, text, attempt, info, address, edited));
        }
        return result;
    }

    static String previous(String attempt) {
        return attempt.length() >= 37 && attempt.charAt(36) == '\n' ? attempt.substring(37) : "";
    }

    boolean current(SharedPreferences prefs) {
        return Prefs.held(prefs, key) == null && Objects.equals(text, prefs.getString(key, "")) &&
            attempt.equals(prefs.getString(ReplyReview.marker(key), "")) && info.equals(prefs.getString(header(key), ""));
    }

    /** Remove the displayed text only. An empty warning still blocks recopying an unconfirmed reply. */
    boolean delete(SharedPreferences prefs) {
        if (!current(prefs)) return false;
        String mark = ReplyReview.marker(key);
        SharedPreferences.Editor edit = Prefs.spare(prefs, prefs.edit(), key, header(key)).remove(key).remove(header(key));
        if (!previous(attempt).isEmpty()) edit.putString(mark, attempt.substring(0, 37));
        return edit.commit() && !prefs.contains(key);
    }
}
