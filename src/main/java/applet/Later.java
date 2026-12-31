package applet;

import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.time.format.TextStyle;
import java.time.temporal.WeekFields;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Picks a day and a time to write beside a draft. Substack is the one that posts, so nothing here is scheduled. */
final class Later {
    private static final Pattern CLOCK = Pattern.compile("(\\d{1,2})(?:[:.h](\\d{2}))?\\s*([ap])?\\.?m?\\.?", Pattern.CASE_INSENSITIVE);
    private final Kit kit;
    private final LinearLayout calendar;
    private final LocalDate today = LocalDate.now();
    private LocalDate day;
    private YearMonth month;

    private Later(Kit kit, LocalDate start) {
        this.kit = kit;
        calendar = kit.column();
        day = start;
        month = YearMonth.from(start);
    }

    /** Hands over a local date and time in the form {@link NotePlan#moment} reads. */
    static void pick(Reader reader, String before, Consumer<String> chosen) {
        Kit kit = reader.kit;
        LocalDateTime then = NotePlan.moment(before);
        if (then == null || !then.isAfter(LocalDateTime.now())) then = LocalDate.now().plusDays(1).atTime(9, 0);
        Later later = new Later(kit, then.toLocalDate());
        LinearLayout page = kit.column();
        page.setPadding(kit.dp(12), 0, kit.dp(12), kit.dp(8));
        later.draw();
        page.addView(later.calendar);
        EditText time = kit.box(reader.field("09:00", 12));
        time.setSingleLine(true);
        time.setText(clock(reader, then.toLocalTime()));
        time.setContentDescription("Time");
        LinearLayout row = kit.row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(kit.dp(4), kit.dp(10), kit.dp(4), kit.dp(4));
        row.addView(kit.text("Time", 15, 700, kit.p.ink));
        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(0, -2, 1);
        wide.setMarginStart(kit.dp(14));
        row.addView(time, wide);
        page.addView(row);
        TextView who = kit.note("Substack posts it, not this phone. You set the same time there.");
        who.setPadding(kit.dp(4), kit.dp(6), kit.dp(4), 0);
        page.addView(who);
        Panel sheet = reader.readerDialog().kind(Panel.Kind.SHEET).setTitle("Post later").setView(kit.scroll(page))
            .setPositiveButton("Set time", null).setNegativeButton("Cancel", null).show();
        sheet.getButton(Panel.POSITIVE).setOnClickListener(v -> {
            if (Panel.left(v)) return;
            LocalTime at = read(time.getText().toString());
            if (at == null) { time.setError("Write a time like " + clock(reader, LocalTime.of(18, 30))); return; }
            LocalDateTime when = later.day.atTime(at);
            if (!when.isAfter(LocalDateTime.now())) { time.setError("That time has passed"); return; }
            sheet.dismiss();
            chosen.accept(when.toString());
        });
    }

    private void draw() {
        calendar.removeAllViews();
        Locale locale = Locale.getDefault();
        LinearLayout head = kit.row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = kit.text(month.format(DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, "LLLLy"), locale)), 16, 700, kit.p.ink);
        name.setPadding(kit.dp(4), 0, 0, 0);
        name.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        head.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        View back = kit.icon("cl", "Earlier month", kit.p.ink, () -> { month = month.minusMonths(1); draw(); });
        Kit.enable(back, month.isAfter(YearMonth.from(today)));
        head.addView(back);
        head.addView(kit.icon("cr", "Later month", kit.p.ink, () -> { month = month.plusMonths(1); draw(); }));
        calendar.addView(head);
        DayOfWeek first = WeekFields.of(locale).getFirstDayOfWeek();
        LinearLayout names = kit.row();
        for (int i = 0; i < 7; i++) {
            TextView label = kit.capped(kit.text(first.plus(i).getDisplayName(TextStyle.NARROW_STANDALONE, locale), 12, 700, kit.p.muted), 12, 1.3f);
            label.setGravity(Gravity.CENTER);
            label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            names.addView(label, new LinearLayout.LayoutParams(0, kit.dp(26), 1));
        }
        calendar.addView(names);
        int before = (month.atDay(1).getDayOfWeek().getValue() - first.getValue() + 7) % 7;
        // Six rows always, so the sheet keeps its height from month to month.
        for (int week = 0; week < 6; week++) {
            LinearLayout row = kit.row();
            for (int i = 0; i < 7; i++) {
                int number = week * 7 + i - before + 1;
                row.addView(number < 1 || number > month.lengthOfMonth() ? new View(kit.context) : key(month.atDay(number)),
                    new LinearLayout.LayoutParams(0, kit.dp(44), 1));
            }
            calendar.addView(row);
        }
    }

    private View key(LocalDate date) {
        boolean on = date.equals(day), past = date.isBefore(today);
        TextView key = kit.capped(kit.text(String.format(Locale.getDefault(), "%d", date.getDayOfMonth()), 15, on || date.equals(today) ? 700 : 400,
            on ? kit.p.onAccent : past ? kit.p.muted : date.equals(today) ? kit.p.accent : kit.p.ink), 15, 1.4f);
        key.setGravity(Gravity.CENTER);
        if (on) key.setBackground(kit.shape(kit.p.accent, 3));
        key.setContentDescription(date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)));
        Kit.role(key, android.widget.Button.class);
        if (past) { key.setAlpha(.45f); key.setEnabled(false); return key; }
        kit.tap(key, () -> { day = date; draw(); });
        key.setSelected(on);
        return key;
    }

    /** "18:30", "6.30 pm" or "6 pm". Null when it is no time of day. */
    static LocalTime read(String words) {
        Matcher parts = CLOCK.matcher(words.strip());
        if (!parts.matches()) return null;
        int hour = Integer.parseInt(parts.group(1)), minute = parts.group(2) == null ? 0 : Integer.parseInt(parts.group(2));
        String half = parts.group(3);
        if (half == null && parts.group(2) == null) return null;
        if (half != null) {
            if (hour < 1 || hour > 12) return null;
            hour = hour % 12 + (half.equalsIgnoreCase("p") ? 12 : 0);
        }
        return hour > 23 || minute > 59 ? null : LocalTime.of(hour, minute);
    }

    private static String clock(Reader reader, LocalTime time) {
        return time.format(DateTimeFormatter.ofPattern(android.text.format.DateFormat.is24HourFormat(reader.kit.context) ? "HH:mm" : "h:mm a", Locale.ENGLISH));
    }

    /** "Tue 5 Jan, 09:00" in the phone's own order. */
    static String say(Kit kit, String time) {
        LocalDateTime at = NotePlan.moment(time);
        if (at == null) return "";
        Locale locale = Locale.getDefault();
        boolean year = at.getYear() != LocalDate.now().getYear();
        String clock = android.text.format.DateFormat.is24HourFormat(kit.context) ? "Hm" : "hma";
        return at.format(DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, year ? "EEEdMMMy" + clock : "EEEdMMM" + clock), locale));
    }

    static boolean passed(String time) {
        LocalDateTime at = NotePlan.moment(time);
        return at != null && !at.isAfter(LocalDateTime.now());
    }
}
