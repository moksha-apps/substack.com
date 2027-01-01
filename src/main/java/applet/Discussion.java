package applet;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONObject;

/** Public comments for the source post. A link shown over that post never chooses the destination. */
final class Discussion {
    private Discussion() { }

    /** A null result means the public list could not be confirmed. A valid empty list means no public comments. */
    static void read(String route, Call call, Consumer<String> permissions, Consumer<List<JSONObject>> done) {
        String key = Reaction.key(route);
        if (key == null || !key.startsWith("p-")) { done.accept(null); return; }
        String id = key.substring(2);
        Wire.read("https://substack.com/api/v1/posts/by-id/" + id, call, reply -> {
            JSONObject post = reply.data() == null ? null : reply.data().optJSONObject("post");
            JSONObject pub = reply.data() == null ? null : reply.data().optJSONObject("publication");
            if (post == null || pub == null || !id.equals(post.optString("id"))
                    || post.optLong("publication_id") <= 0 || post.optLong("publication_id") != pub.optLong("id")) {
                done.accept(null);
                return;
            }
            permissions.accept(Place.text(post, "write_comment_permissions"));
            String writer = Place.text(pub, "author_id");
            String own = Place.text(pub, "custom_domain"), sub = Place.text(pub, "subdomain");
            String host = !own.isEmpty() ? own : sub + ".substack.com";
            if (!host.matches("[a-z0-9-]+(?:\\.[a-z0-9-]+)+")) { done.accept(null); return; }
            Wire.read("https://" + host + "/api/v1/post/" + id + "/comments?all_comments=true&sort=best_first", call, comments -> {
                JSONArray found = comments.data() == null ? null : comments.data().optJSONArray("comments");
                if (found == null) return null;
                List<JSONObject> all = new ArrayList<>();
                flatten(found, 0, "", writer, all, call);
                return all;
            }, done);
        });
    }

    private static void flatten(JSONArray found, int depth, String parent, String writer, List<JSONObject> everyone, Call call) {
        if (depth > 48) return;
        for (int i = 0; i < found.length() && everyone.size() < 2000 && !call.over(); i++) {
            JSONObject from = found.optJSONObject(i);
            if (from == null || from.optLong("id") <= 0) continue;
            JSONObject row = Crowd.note(from);
            boolean gone = from.optBoolean("deleted") || Place.text(from, "body").isEmpty();
            if (gone) Place.put(row, "text", "This comment was removed.");
            Place.put(row, "gone", gone);
            Place.put(row, "depth", depth);
            Place.put(row, "parent", parent);
            Place.put(row, "pinned", from.optLong("pinned_by_user_id") > 0);
            Place.put(row, "writer", !writer.isEmpty() && writer.equals(Place.text(from, "user_id")));
            JSONArray children = from.optJSONArray("children");
            if (gone && (children == null || children.length() == 0)) continue;
            everyone.add(row);
            if (children != null) flatten(children, depth + 1, row.optString("author"), writer, everyone, call);
        }
    }
}
