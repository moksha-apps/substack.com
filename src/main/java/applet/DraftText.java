package applet;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Local plain text stays portable when copied to the website editor. */
final class DraftText {
    private static final Pattern TOKEN = Pattern.compile("\\S+",Pattern.UNICODE_CHARACTER_CLASS);

    static String count(String value) {
        Matcher matcher = TOKEN.matcher(value);
        int words = 0;
        while (matcher.find()) words++;
        return words + (words == 1 ? " word" : " words") + " · " + ((words + 199) / 200) + " min read";
    }

    static String format(String selected, int option) {
        return switch (option) {
            case 0 -> "## " + selected;
            case 1 -> "• " + selected.replace("\n","\n• ");
            case 2 -> "> " + selected.replace("\n","\n> ");
            case 3 -> "```\n" + selected + "\n```";
            case 4 -> "**" + selected + "**";
            case 5 -> "[" + selected + "](https://)";
            default -> throw new IllegalArgumentException();
        };
    }
}
