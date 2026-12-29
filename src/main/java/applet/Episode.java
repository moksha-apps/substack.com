package applet;

import android.util.JsonReader;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONException;
import org.json.JSONObject;

/** What Substack tells everyone about one episode: its recording, its chapters and its words. */
final class Episode {
    private static final Pattern CHAPTER = Pattern.compile("\\(?((?:\\d{1,2}:)?\\d{1,2}:\\d{2})\\)?\\s*(?:[-–—:|]\\s*)?(\\S.{0,200})");
    private static final Pattern SOUND = Pattern.compile("https://api\\.substack\\.com/api/v1/audio/upload/([0-9a-f-]{36})/src");

    record Chapter(int at, String clock, String name) { }
    record Line(double from, String words) { }

    /**
     * A row ready to play, or none when the recording is not open to everyone, and then why not. Reached is false when
     * nothing answered.
     */
    record Found(JSONObject row, String words, boolean reached, String why) {
        static Found none(boolean reached, String why) { return new Found(null, "", reached, why); }
    }

    private Episode() { }

    static void find(String id, Consumer<Found> done) {
        Wire.read("https://substack.com/api/v1/posts/by-id/" + id, reply -> done.accept(found(id, reply)));
    }

    private static Found found(String id, Wire.Reply reply) {
        JSONObject post = reply.data() == null ? null : reply.data().optJSONObject("post"), pub = reply.data() == null ? null : reply.data().optJSONObject("publication");
        if (post == null) return Found.none(reply.gone(), "Substack no longer lists this episode.");
        // Names and recordings are only taken from the episode that was asked for.
        if (!id.equals(String.valueOf(post.opt("id"))) || !"podcast".equals(post.optString("type")))
            return Found.none(true, "Substack doesn't list this post as a podcast episode.");
        if (!Access.everyone(post, pub)) return Found.none(true, "Substack didn't say that everyone may hear this episode.");
        String sound = sound(post);
        if (sound.isEmpty()) return Found.none(true, "Substack gave no recording for this episode.");
        String cover = Place.text(post, "podcast_episode_image_url"), words = "";
        if (cover.isEmpty()) cover = Place.text(post, "cover_image");
        for (JSONObject from : new JSONObject[]{post.optJSONObject("podcastUpload"), inner(post.optJSONObject("videoUpload"), "extractedAudio")}) {
            JSONObject text = inner(from, "transcription");
            if (words.isEmpty() && text != null && "transcribed".equals(text.optString("status"))) words = Place.text(text, "cdn_url");
        }
        try {
            JSONObject row = new JSONObject().put("kind", "episode").put("target", "/home/post/p-" + id).put(Access.MARK, true)
                .put("headline", Place.text(post, "title")).put("text", Place.text(post, "title")).put("sound", sound)
                .put("seconds", (int) post.optDouble("podcast_duration", 0)).put("pub", Place.text(pub, "name"))
                .put("cover", cover.isEmpty() ? "" : Place.picture(cover, 640));
            try { row.put("stamp", java.time.Instant.parse(Place.text(post, "post_date")).toEpochMilli()); }
            catch (java.time.DateTimeException undated) { /* The date is left out. */ }
            return new Found(row, words, true, "");
        } catch (JSONException impossible) { throw new AssertionError(impossible); }
    }

    /** The recording's own id. The address can take another form, so the id that stands beside it counts too. */
    private static String sound(JSONObject post) {
        Matcher address = SOUND.matcher(Place.text(post, "podcast_url"));
        String id = address.matches() ? address.group(1) : Place.text(post, "podcast_upload_id");
        return id.matches("[0-9a-f-]{36}") ? id : "";
    }

    private static JSONObject inner(JSONObject from, String name) { return from == null ? null : from.optJSONObject(name); }

    /** Chapters when every line of a paragraph starts with a time, otherwise nothing. */
    static List<Chapter> chapters(String paragraph) {
        List<Chapter> found = new ArrayList<>();
        for (String line : paragraph.strip().split("\\s*\\n\\s*")) {
            Matcher chapter = CHAPTER.matcher(line.strip());
            if (!chapter.matches()) return List.of();
            int at = 0;
            for (String part : chapter.group(1).split(":")) at = at * 60 + Integer.parseInt(part);
            found.add(new Chapter(at, chapter.group(1), chapter.group(2)));
        }
        return found;
    }

    /** Joins the short pieces of a transcript into sentences someone can follow. */
    static List<Line> transcript(JsonReader in) throws java.io.IOException {
        List<Line> lines = new ArrayList<>();
        StringBuilder words = new StringBuilder();
        double from = 0;
        String speaker = null;
        in.beginArray();
        while (in.hasNext()) {
            double start = 0;
            String text = "", voice = "";
            in.beginObject();
            while (in.hasNext()) {
                String name = in.nextName();
                if (in.peek() == android.util.JsonToken.NULL) in.skipValue();
                else switch (name) {
                    case "start" -> start = in.nextDouble();
                    case "text" -> text = in.nextString().strip();
                    case "speaker" -> voice = in.nextString();
                    default -> in.skipValue();
                }
            }
            in.endObject();
            if (text.isEmpty() || lines.size() >= 20_000) continue;
            boolean full = words.length() > 220 || words.length() > 0 && ".?!".indexOf(words.charAt(words.length() - 1)) >= 0;
            if (words.length() > 0 && (full || !voice.equals(speaker))) {
                lines.add(new Line(from, words.toString()));
                words.setLength(0);
            }
            if (words.length() == 0) from = start;
            else words.append(' ');
            words.append(text);
            speaker = voice;
        }
        if (words.length() > 0) lines.add(new Line(from, words.toString()));
        return lines;
    }
}
