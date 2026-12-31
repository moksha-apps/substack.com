package applet;

import java.util.Locale;

enum ReaderSetting {
    READING("Reading & appearance", "text size font spacing theme classic light dark keep screen awake sleep hide counts likes"),
    ALERTS("Phone alerts", "android push notifications"),
    STORAGE("Temporary images", "free up space clear cache storage pictures artwork memory"),
    BROWSER("Moksha Settings", "browser webview geckoview debugging diagnostics"),
    ABOUT("About this app", "version terms compatibility site check"),
    SITE("Settings on Substack", "profile account security privacy email subscriptions content interests cookies devices notifications quiet hours muted blocked");

    final String title;
    private final String terms;

    ReaderSetting(String title, String keywords) {
        this.title = title;
        terms = title.toLowerCase(Locale.ROOT) + " " + keywords;
    }

    String terms() { return terms; }

    boolean matches(String query) {
        for (String word : query.trim().toLowerCase(Locale.ROOT).split("\\s+")) {
            if (!terms.contains(word)) return false;
        }
        return true;
    }
}
