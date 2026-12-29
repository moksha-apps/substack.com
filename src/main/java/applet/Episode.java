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

    record Chapter(int at, String clock, String name) { }
    record Line(double from, String words) { }

    /** How the question ended. Only closed and gone are Substack's clear no. */
    enum End { OPEN, CLOSED, GONE, CONFLICT, UNKNOWN, UNREACHED }

    /** A row ready to play, or none, and then why not in words. */
    record Found(JSONObject row, String words, End end, String why) {
        static Found none(End end, String why) { return new Found(null, "", end, why); }

        /** Whether Substack answered about the episode at all. */
        boolean reached() { return end != End.UNREACHED; }

        /** Whether this answer clearly takes a recording away: it is closed, gone, or another one now. */
        boolean ends(String sound) { return end == End.CLOSED || end == End.GONE || row != null && !row.optString("sound").equals(sound); }
    }

    private Episode() { }

    static void find(String id, Consumer<Found> done) { find(id, new Call(), done); }

    /** The same for a press that can end before Substack was asked. It answers either way. */
    static void find(String id, Call call, Consumer<Found> done) {
        Wire.evidence("https://substack.com/api/v1/posts/by-id/" + id, call, reply -> found(id, reply), done);
    }

    private static Found found(String id, Wire.Reply reply) {
        JSONObject post = reply.data() == null ? null : reply.data().optJSONObject("post"), pub = reply.data() == null ? null : reply.data().optJSONObject("publication");
        if (reply.gone()) return Found.none(End.GONE, "Substack no longer lists this episode.");
        if (reply.code() == 0) return Found.none(End.UNREACHED, "Substack didn't answer. Check the connection.");
        if (reply.code() == 429) return Found.none(End.UNREACHED, "Substack asked for a pause. Try again in a few minutes.");
        if (reply.data() == null) return Found.none(End.UNREACHED, "Substack couldn't answer about this episode (" + reply.code() + ").");
        if (post == null) return Found.none(End.UNKNOWN, "Substack's answer said nothing about this episode.");
        // Names and recordings are only taken from the episode that was asked for.
        if (!id.equals(String.valueOf(Access.id(post, "id")))) return Found.none(End.CONFLICT, "Substack answered about another episode.");
        if (!"podcast".equals(post.opt("type"))) return Found.none(End.UNKNOWN, "Substack doesn't list this post as a podcast episode.");
        if (pub != null && Access.id(pub, "id") != Access.id(post, "publication_id"))
            return Found.none(End.CONFLICT, "Substack's answer contradicts itself about this episode.");
        Access.Proof proof = Access.prove(post, pub);
        switch (proof.word()) {
            case CLOSED -> { return Found.none(End.CLOSED, "Substack says this episode isn't open to everyone."); }
            case CONFLICT -> { return Found.none(End.CONFLICT, "Substack's answer contradicts itself about this episode."); }
            case UNKNOWN -> { return Found.none(End.UNKNOWN, "Substack didn't say whether everyone may hear this episode."); }
            default -> { }
        }
        Access.Sound sound = Access.sound(post);
        if (sound.id().isEmpty()) return Found.none(End.CONFLICT, sound.why());
        String cover = Place.text(post, "podcast_episode_image_url"), words = "";
        if (cover.isEmpty()) cover = Place.text(post, "cover_image");
        for (JSONObject from : new JSONObject[]{post.optJSONObject("podcastUpload"), inner(post.optJSONObject("videoUpload"), "extractedAudio")}) {
            JSONObject text = inner(from, "transcription");
            if (words.isEmpty() && text != null && "transcribed".equals(text.optString("status"))) words = Place.text(text, "cdn_url");
        }
        try {
            JSONObject row = new JSONObject().put("kind", "episode").put("target", "/home/post/p-" + id).put(Access.MARK, true)
                .put("headline", Place.text(post, "title")).put("text", Place.text(post, "title")).put("sound", sound.id())
                .put("seconds", (int) post.optDouble("podcast_duration", 0)).put("pub", Place.text(proof.place(), "name"))
                .put("cover", cover.isEmpty() ? "" : Place.picture(cover, 640));
            try { row.put("stamp", java.time.Instant.parse(Place.text(post, "post_date")).toEpochMilli()); }
            catch (java.time.DateTimeException undated) { /* The date is left out. */ }
            return new Found(row, words, End.OPEN, "");
        } catch (JSONException impossible) { throw new AssertionError(impossible); }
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
