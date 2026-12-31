package applet;

import java.util.Locale;

public final class ReaderSettingTest {
    public static void main(String[] args) {
        if (!ReaderSettingTest.class.desiredAssertionStatus()) throw new AssertionError("Enable assertions");
        Locale.setDefault(Locale.forLanguageTag("tr-TR"));
        for (ReaderSetting option : ReaderSetting.values()) {
            assert option.matches("  ");
            assert option.matches(option.title);
            assert !option.matches("unknown option");
        }
        assert ReaderSetting.READING.matches("  LIGHT   theme ");
        assert ReaderSetting.READING.matches("hide counts");
        assert ReaderSetting.ALERTS.matches("android push");
        assert ReaderSetting.SITE.matches("privacy");
        assert !ReaderSetting.ALERTS.matches("email notifications");
        assert ReaderSetting.SITE.matches("notifications email");
        assert ReaderSetting.STORAGE.matches("cache clear");
        assert ReaderSetting.BROWSER.matches("gecko");
        System.out.println("Reader settings checks passed");
    }
}
