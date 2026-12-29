package applet;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * What a note should have besides its words: a picture, a poll, a time and who can reply. It is kept with the note
 * on this phone. Substack does each of these in its own editor.
 */
record NotePlan(String photo, String about, List<String> choices, int days, String time, String who) {
    static final NotePlan NONE = new NotePlan("", "", List.of(), 1, "", "");
    static final int MOST = 5;

    static NotePlan read(String text) {
        if (text.isEmpty()) return NONE;
        try {
            JSONObject from = new JSONObject(text);
            List<String> choices = new ArrayList<>();
            JSONArray listed = from.optJSONArray("choices");
            for (int i = 0; listed != null && i < Math.min(MOST, listed.length()); i++) choices.add(listed.optString(i));
            String photo = from.optString("photo"), time = from.optString("time");
            if (!photo.matches("[0-9a-f]{8}")) photo = "";
            if (moment(time) == null) time = "";
            return new NotePlan(photo, from.optString("about"), choices, from.optInt("days", 1), time, from.optString("who"));
        } catch (JSONException broken) { return NONE; }
    }

    /** Empty when there is nothing to keep. */
    String write() {
        if (equals(NONE)) return "";
        try {
            return new JSONObject().put("photo", photo).put("about", about).put("choices", new JSONArray(choices))
                .put("days", days).put("time", time).put("who", who).toString();
        } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
    }

    static LocalDateTime moment(String time) {
        try { return LocalDateTime.parse(time); }
        catch (java.time.format.DateTimeParseException none) { return null; }
    }

    /** The choices with words in them. */
    List<String> answers() {
        List<String> found = new ArrayList<>();
        for (String choice : choices) if (!choice.isBlank()) found.add(choice.strip());
        return found;
    }

    /** A time or an audience alone makes no note. */
    boolean bare() { return photo.isEmpty() && answers().isEmpty(); }

    /** Whether Substack has anything to do besides taking the words. */
    boolean more() { return !bare() || !time.isEmpty() || !who.isEmpty(); }

    /** Stands in for the first words in a list. */
    String title() { return !photo.isEmpty() ? "A photo" : "A poll: " + String.join(", ", answers()); }

    String search() { return about + "\n" + String.join("\n", choices); }

    static String runs(int days) { return days == 1 ? "1 day" : days + " days"; }
}
