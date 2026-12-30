package applet;

import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import java.util.List;
import org.json.JSONObject;

/**
 * Controls for the one player on the open page. Open, it sits under Substack's own player, which needs the
 * first tap. Compact, the page is covered and a small bar stays above the tabs; tapping it opens the full player.
 */
final class Player extends LinearLayout {
    static final String[] SPEEDS = {"0.8", "1", "1.2", "1.5", "2"};
    private static final int[] MINUTES = {0, 15, 30, 60};

    private final Reader reader;
    private final MainActivity app;
    private final Kit kit;
    private final Palette p;
    private JSONObject story;
    private final boolean local;
    /** The episode whose preparing was said aloud. */
    private String announced = "";
    private Panel full;
    private Controls strip, page;
    private TextView label, detail;
    private ImageButton toggle, rewind, end;
    private TextView cancel;
    private android.widget.ProgressBar line;
    private JSONObject state = new JSONObject();
    private TextView title, source, show;
    private FrameLayout art;
    private Words transcript;
    /** The words of the episode that plays, read once its full player is open. Null until they arrive. */
    private java.util.List<Episode.Line> spoken;
    private String spokenOf = "", captioned = "";
    boolean compact, changingSize, settled;

    /** The bar for a page's own player, or for a downloaded episode when there is no page behind it. */
    Player(Reader reader, JSONObject local) {
        super(reader.app);
        this.reader = reader;
        app = reader.app;
        kit = reader.kit;
        p = kit.p;
        story = local == null ? reader.original() : local;
        this.local = local != null;
        setOrientation(VERTICAL);
        setBackgroundColor(p.night);
        strip = new Controls(false);
        addView(strip, -1, -2);
        ViewCompat.setOnApplyWindowInsetsListener(this, (v, insets) -> {
            if (compact) return insets; // The reader already pads for system bars.
            var edges = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(edges.left, 0, edges.right, edges.bottom);
            return insets;
        });
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        ViewCompat.requestApplyInsets(this);
    }

    void refreshMetrics() { ViewCompat.requestApplyInsets(this); }

    /** What may show about the episode. The phone's own player can outlast the proof of an account. */
    JSONObject about() {
        if (!local || reader.named(story)) return story;
        try { return new JSONObject().put("headline", app.shelf != null && app.shelf.downloads.has(story) ? "Downloaded episode" : "Episode"); }
        catch (org.json.JSONException impossible) { throw new AssertionError(impossible); }
    }

    String headline() {
        JSONObject story = about();
        String title = story.optString("headline");
        if (title.isEmpty()) title = reader.headline();
        return title.isEmpty() ? story.optString("text", "Now playing") : title;
    }

    /** Moves between the strip under Substack's player and the small bar. The caller has moved the page. */
    void resize(boolean collapse) {
        compact = collapse;
        removeAllViews();
        strip = null;
        label = detail = null;
        toggle = rewind = end = null;
        cancel = null;
        line = null;
        if (compact) {
            setPadding(0, 0, 0, 0);
            small();
            reader.screen.addView(this, reader.screen.indexOfChild(reader.dock), new LayoutParams(-1, -2));
            Motion.fadeIn(this);
        } else {
            if (full != null) full.dismiss();
            strip = new Controls(false);
            addView(strip, -1, -2);
        }
        update(state);
    }

    private void small() {
        line = new android.widget.ProgressBar(app, null, android.R.attr.progressBarStyleHorizontal);
        line.setMax(1000);
        line.setProgressTintList(ColorStateList.valueOf(p.peach));
        line.setProgressBackgroundTintList(ColorStateList.valueOf(Palette.fade(p.onNight, .18f)));
        line.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(line, -1, kit.dp(2));
        LinearLayout bar = kit.row();
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(kit.dp(12), kit.dp(7), kit.dp(4), kit.dp(7));
        JSONObject story = about();
        String cover = story.optString("cover", story.optString("src"));
        if (!cover.isEmpty()) {
            View art = reader.cards.picture(cover, "", 3, kit.dp(42));
            bar.addView(art, kit.dp(42), kit.dp(42));
        }
        LinearLayout words = kit.column();
        words.setPadding(kit.dp(11), 0, kit.dp(6), 0);
        label = Kit.clamp(kit.text(headline(), 14, 700, p.onNight), 1);
        detail = Kit.clamp(kit.text("", 12.5f, 400, p.nightMuted), 2);
        words.addView(label);
        words.addView(detail);
        kit.tap(words, this::expand);
        words.setContentDescription("Open player, " + headline());
        Kit.role(words, android.widget.Button.class);
        bar.addView(words, new LayoutParams(0, -2, 1));
        rewind = kit.icon("back15", "Back 15 seconds", p.onNight, () -> app.playback.mediaCommand("rewind"));
        bar.addView(rewind);
        toggle = toggles(kit.icon("pause", "Pause", p.onNight, () -> { }));
        bar.addView(toggle);
        end = Grasp.silences(kit.icon("x", "Stop playing", p.nightMuted, app.playback::quit));
        bar.addView(end);
        cancel = cancel(kit, app.playback::quit);
        cancel.setVisibility(GONE);
        bar.addView(cancel);
        addView(bar, -1, -2);
    }

    static TextView cancel(Kit kit, Runnable stop) {
        TextView view = kit.button("Cancel", null, Kit.Look.PLAIN, true, stop);
        view.setTextColor(kit.p.onNight);
        return Grasp.silences(view);
    }

    /** A free episode can have a transcript. Others only have what the page's player shows. */
    private boolean readable() { return !Downloads.id(story).isEmpty() && !story.optString("sound").isEmpty(); }

    /** The line that is spoken now. */
    private String caption(JSONObject next) {
        String episode = Downloads.id(story);
        if (!reader.captions() || next.optBoolean("veiled") || next.optString("key").isEmpty()) return "";
        if (!episode.equals(spokenOf)) {
            spokenOf = episode;
            spoken = null;
            Episode.find(episode, found -> {
                if (episode.equals(spokenOf) && showing() && !found.words().isEmpty()) Wire.words(found.words(), read -> { if (episode.equals(spokenOf)) spoken = read; });
            });
        }
        if (spoken == null || spoken.isEmpty() || next.optBoolean("loading")) return "";
        Episode.Line line = spoken.get(Words.at(spoken, next.optInt("elapsed")));
        return line.from() <= next.optInt("elapsed") + .5 ? line.words() : "";
    }

    private ImageButton toggles(ImageButton button) { return app.playback.toggles(button, () -> !state.optBoolean("paused", true), () -> { }); }

    /** The full player, over the covered page. */
    void expand() {
        if (full != null && full.isShowing()) return;
        LinearLayout box = kit.column();
        box.setBackgroundColor(p.night);
        box.setPadding(kit.dp(24), 0, kit.dp(24), kit.dp(20));
        LinearLayout head = kit.row();
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(kit.dp(8), kit.dp(6), kit.dp(8), kit.dp(6));
        // An episode that still gets ready doesn't go on doing that behind a closed player.
        head.addView(kit.icon("cd", "Minimize player", p.onNight, () -> { if (!app.playback.giveUp() || showing()) full.dismiss(); }));
        show = Kit.clamp(kit.text("", 14, 500, p.onNight), 1);
        show.setGravity(Gravity.CENTER);
        head.addView(show, new LayoutParams(0, -2, 1));
        head.addView(kit.icon("dots", "More for this episode", p.onNight, this::options));
        art = new FrameLayout(app);
        box.addView(art, new LayoutParams(-1, 0, 1));
        title = Kit.clamp(kit.text("", 21, 700, p.onNight), 3);
        title.setPadding(0, kit.dp(14), 0, 0);
        box.addView(title);
        source = Kit.clamp(kit.text("", 14, 400, p.nightMuted), 1);
        source.setPadding(0, kit.dp(3), 0, kit.dp(10));
        box.addView(source);
        face();
        page = new Controls(true);
        box.addView(page, -1, -2);
        full = reader.readerDialog().kind(Panel.Kind.PAGE).paper(p.night).header(head).setView(box).setBack(app.playback::giveUp).create();
        full.setOnDismissListener(() -> { page = null; art = null; });
        full.show();
        update(state);
    }

    boolean showing() { return full != null && full.isShowing(); }
    /** The full player is on top of everything, with its own Stop. */
    boolean inFront() { return showing() && Panel.front(full.view()); }

    /** The words on the full player for the episode that is playing. */
    private void face() {
        JSONObject story = about();
        String cover = story.optString("cover", story.optString("src")), from = story.optString("pub", story.optString("author"));
        int side = Math.min(getResources().getDisplayMetrics().widthPixels - kit.dp(72), getResources().getDisplayMetrics().heightPixels * 2 / 5);
        art.removeAllViews();
        if (!cover.isEmpty()) art.addView(reader.cards.picture(cover, "", 3, side), new FrameLayout.LayoutParams(side, side, Gravity.CENTER));
        title.setText(headline());
        String when = story.optLong("stamp") > 0 ? Story.date(story.optLong("stamp")) : story.optString("when");
        source.setText(from + (from.isEmpty() || when.isEmpty() ? "" : " · ") + when);
    }

    /** Another episode took over. The bar and the open page stay where they are. */
    void follow(JSONObject next) {
        story = next;
        state = new JSONObject();
        removeAllViews();
        small();
        if (transcript != null) transcript.close();
        if (showing()) {
            face();
            Motion.fadeIn(art);
            Motion.fadeIn(title);
        }
    }

    void close() {
        if (transcript != null) transcript.close();
        if (full != null) full.dismiss();
    }

    Reader reader() { return reader; }
    JSONObject story() { return story; }
    JSONObject state() { return state; }

    void update(JSONObject next) {
        state = next;
        boolean paused = next.optBoolean("paused", true), bound = !next.optString("key").isEmpty();
        if (strip != null) strip.update(next);
        if (page != null) {
            page.update(next);
            show.setText(next.optBoolean("preparing") ? "Preparing…" : next.optBoolean("loading") ? "Loading…" : about().optString("pub", about().optString("author")));
        }
        if (transcript != null) transcript.update(next);
        if (toggle == null) return;
        int elapsed = next.optInt("elapsed"), length = next.optInt("duration");
        boolean veiled = next.optBoolean("veiled");
        line.setProgress(!veiled && length > 0 ? (int) (1000L * elapsed / length) : 0);
        String why = next.optString("why");
        String at = !why.isEmpty() ? why : next.optBoolean("failed") ? "Didn't load" : next.optBoolean("preparing") ? "Preparing…" : next.optBoolean("loading") ? "Loading…" : veiled ? paused ? "Paused" : "Playing" : paused ? "Paused at " + EpisodeProgress.stamp(elapsed)
            : length > elapsed ? Cards.minutes((length - elapsed + 59) / 60) + " left" : EpisodeProgress.stamp(elapsed);
        // Said once for each episode. The place and the rest change too often for that.
        boolean news = next.optBoolean("preparing") && !announced.equals(Downloads.id(story));
        if (news) announced = Downloads.id(story);
        else if (!next.optBoolean("preparing")) announced = "";
        detail.setAccessibilityLiveRegion(next.optBoolean("preparing") ? ACCESSIBILITY_LIVE_REGION_POLITE : ACCESSIBILITY_LIVE_REGION_NONE);
        if (news || !at.contentEquals(detail.getText())) detail.setText(at);
        face(toggle, paused, p.onNight, 21);
        Kit.enable(toggle, bound);
        boolean preparing = next.optBoolean("preparing");
        cancel.setVisibility(preparing ? VISIBLE : GONE);
        for (View key : new View[]{rewind, toggle, end}) key.setVisibility(preparing ? GONE : VISIBLE);
    }

    /** The menu of the episode that plays, also while another post is open. */
    void options() { if (!local && Shelf.link(story).equals(reader.currentLink())) reader.storyMenu(); else reader.rowMenu(story); }

    void face(ImageButton button, boolean paused, int color, int size) {
        String name = paused ? "play" : "pause";
        if (name.equals(button.getTag())) return;
        button.setTag(name);
        button.setImageDrawable(new Glyph(name, color, kit.dp(size)));
        button.setContentDescription(paused ? "Play" : "Pause");
    }

    private void speeds() {
        double now = state.optDouble("rate", 1);
        LinearLayout box = kit.column();
        box.setPadding(kit.dp(16), 0, kit.dp(16), kit.dp(8));
        TextView value = kit.mono(number(now) + "×", kit.p.heading);
        value.setTextSize(24);
        value.setGravity(Gravity.CENTER);
        box.addView(value, -1, -2);
        // Twentieths between half and three times the normal speed.
        SeekBar bar = new SeekBar(app);
        bar.setMax(50);
        bar.setProgress((int) Math.round(now * 20) - 10);
        bar.setProgressTintList(ColorStateList.valueOf(kit.p.accent));
        bar.setThumbTintList(ColorStateList.valueOf(kit.p.accent));
        bar.setMinimumHeight(kit.dp(48));
        bar.setContentDescription("Speed");
        box.addView(bar, -1, -2);
        // Five speeds side by side at the usual size. At a large one they take two rows with their full text size.
        LinearLayout picks = kit.large() ? kit.column() : kit.row();
        int wide = kit.large() ? 3 : SPEEDS.length;
        LinearLayout line = picks;
        List<TextView> chips = new java.util.ArrayList<>();
        java.util.function.DoubleConsumer mark = speed -> {
            value.setText(number(speed) + "×");
            for (int i = 0; i < chips.size(); i++) {
                boolean on = Double.parseDouble(SPEEDS[i]) == speed;
                TextView chip = chips.get(i);
                chip.setSelected(on);
                chip.setTextColor(on ? kit.p.onAccent : kit.p.accent);
                chip.setBackground(kit.touch(on ? kit.shape(kit.p.accent, 3) : kit.outline(kit.p.card, kit.p.edge, 3), 3));
            }
        };
        for (String speed : SPEEDS) {
            TextView pick = kit.button(speed + "×", null, Kit.Look.OUTLINED, true, () -> {
                bar.setProgress((int) Math.round(Double.parseDouble(speed) * 20) - 10);
                app.playback.speed(Double.parseDouble(speed));
            });
            pick.setPadding(0, 0, 0, 0);
            if (chips.size() % wide == 0 && kit.large()) picks.addView(line = kit.row(), -1, -2);
            boolean first = chips.size() % wide == 0;
            chips.add(pick);
            LayoutParams at = new LayoutParams(0, -2, 1);
            if (!first) at.setMarginStart(kit.dp(6));
            line.addView(pick, at);
        }
        box.addView(picks, -1, -2);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private boolean held;
            public void onProgressChanged(SeekBar of, int step, boolean user) {
                mark.accept((step + 10) / 20d);
                if (user && !held) app.playback.speed((step + 10) / 20d);
            }
            public void onStartTrackingTouch(SeekBar of) { held = true; }
            public void onStopTrackingTouch(SeekBar of) { held = false; app.playback.speed((of.getProgress() + 10) / 20d); }
        });
        mark.accept(now);
        reader.readerDialog().kind(Panel.Kind.SHEET).setTitle("Speed").setView(box).show();
    }

    static String number(double speed) {
        return new java.math.BigDecimal(speed).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private void timers() {
        reader.readerDialog().setTitle("Stop playing").options(
            new String[]{"Off", "In 15 minutes", "In 30 minutes", "In an hour", "At the end of the episode"}, app.playback.tape.sleepPick, (d, i) -> {
                d.dismiss();
                app.playback.sleepTimer(i, i < MINUTES.length ? MINUTES[i] : -1);
                update(state);
            }).show();
    }

    /** Seek bar, transport and options. Large in the full player. */
    private final class Controls extends LinearLayout implements SeekBar.OnSeekBarChangeListener {
        private final boolean large;
        private final Seek seek = new Seek();
        private final TextView from = time(), to = time(), hint, words, rate, timer, captions, quit, sound;
        private final ImageButton back, play, forward;
        private String key = "", dragging;
        /** Ends the episode, while the arrow at the top only makes the player small. */
        private TextView halt;

        Controls(boolean large) {
            super(app);
            this.large = large;
            setOrientation(VERTICAL);
            if (!large) setPadding(kit.dp(14), kit.dp(10), kit.dp(14), kit.dp(8));
            hint = kit.text("Tap Play on Substack's player to start.", 14, 500, p.onNight);
            hint.setPadding(kit.dp(6), 0, kit.dp(6), kit.dp(6));
            words = kit.text("", 16, 500, p.onNight);
            words.setGravity(Gravity.CENTER);
            words.setMaxLines(3);
            words.setPadding(0, 0, 0, kit.dp(8));
            seek.setProgressTintList(ColorStateList.valueOf(p.peach));
            seek.setProgressBackgroundTintList(ColorStateList.valueOf(Palette.fade(p.onNight, .3f)));
            GradientDrawable thumb = new GradientDrawable();
            thumb.setColor(p.peach);
            thumb.setCornerRadius(kit.dp(3));
            thumb.setSize(kit.dp(14), kit.dp(14));
            seek.setThumb(thumb);
            seek.setContentDescription("Position");
            seek.setMinimumHeight(kit.dp(48));
            seek.setOnSeekBarChangeListener(this);
            LinearLayout clock = kit.row();
            clock.addView(from, new LayoutParams(0, -2, 1));
            to.setGravity(Gravity.END);
            clock.addView(to, new LayoutParams(0, -2, 1));
            back = kit.icon("back15", "Back 15 seconds", p.onNight, () -> app.playback.mediaCommand("rewind"));
            play = toggles(kit.icon("play", "Play", p.night, () -> { }));
            play.setBackground(kit.touch(kit.shape(p.peach, 40), 40));
            forward = kit.icon("fwd15", "Forward 15 seconds", p.onNight, () -> app.playback.mediaCommand("forward"));
            LinearLayout transport = kit.row();
            transport.setGravity(Gravity.CENTER);
            int side = kit.dp(large ? 68 : 52);
            transport.addView(back, kit.dp(52), kit.dp(52));
            LayoutParams middle = new LayoutParams(side, side);
            middle.setMargins(kit.dp(24), 0, kit.dp(24), 0);
            transport.addView(play, middle);
            transport.addView(forward, kit.dp(52), kit.dp(52));
            rate = option("1×", Player.this::speeds);
            timer = option("Sleep", Player.this::timers);
            captions = option("Words", () -> { if (readable()) { transcript = new Words(Player.this); transcript.open(); } else app.playback.mediaCommand("captions"); });
            LinearLayout options = kit.row();
            options.setPadding(0, kit.dp(large ? 14 : 4), 0, 0);
            for (TextView option : new TextView[]{rate, timer, captions}) options.addView(option, new LayoutParams(0, -2, 1));
            options.addView(large ? option("Up next", () -> { if (app.shelf != null) app.shelf.queue(); })
                : Grasp.silences(option("Done", app.playback::quit)), new LayoutParams(0, -2, 1));
            addView(hint, -1, -2);
            addView(words, -1, -2);
            addView(seek, -1, -2);
            addView(clock, -1, -2);
            addView(transport, -1, -2);
            quit = Grasp.silences(option("Cancel", app.playback::quit));
            addView(quit, -1, -2);
            sound = option("Restore sound", app.playback::unmute);
            addView(sound, -1, -2);
            addView(options, -1, -2);
            if (large) {
                halt = Grasp.silences(kit.button("Stop", "x", Kit.Look.PLAIN, true, app.playback::quit));
                halt.setTextColor(p.onNight);
                halt.setCompoundDrawables(new Glyph("x", p.onNight, kit.dp(16)), null, null, null);
                addView(halt, -1, -2);
            }
            if (!large) addView(option("Hide the page and keep playing", app.playback::togglePlayer), -1, -2);
            else if (!local) addView(option("Show Substack's player", app.playback::togglePlayer), -1, -2);
        }

        private TextView time() {
            TextView view = kit.mono("", p.nightMuted);
            view.setTextDirection(TEXT_DIRECTION_LTR);
            return view;
        }

        private TextView option(String name, Runnable action) {
            TextView view = kit.button(name, null, Kit.Look.PLAIN, true, action);
            view.setTextColor(p.onNight);
            view.setMinHeight(kit.dp(48));
            view.setPadding(kit.dp(4), 0, kit.dp(4), 0);
            view.setMaxLines(1);
            return kit.capped(view, 14, 1.2f);
        }

        private void clock(int elapsed, int length) {
            from.setText(EpisodeProgress.stamp(elapsed));
            to.setText(length > 0 ? "−" + EpisodeProgress.stamp(Math.max(0, length - elapsed)) : "");
            to.setContentDescription(length > 0 ? EpisodeProgress.stamp(Math.max(0, length - elapsed)) + " left" : "");
        }

        void update(JSONObject next) {
            int length = next.optInt("duration");
            key = next.optString("key");
            boolean bound = !key.isEmpty(), paused = next.optBoolean("paused", true);
            boolean allowed = bound && length > 0 && next.optBoolean("seekable");
            seek.setVisibility(allowed ? VISIBLE : GONE);
            if (dragging != null && !dragging.equals(key)) dragging = "";
            if (next.optBoolean("veiled")) { from.setText(""); to.setText(""); to.setContentDescription(""); }
            else if (dragging == null || !allowed) clock(next.optInt("elapsed"), length);
            if (!allowed && dragging != null) dragging = "";
            if (allowed && dragging == null) {
                seek.setMax(length);
                seek.setProgress(next.optInt("elapsed"));
            }
            boolean preparing = next.optBoolean("preparing"), mute = next.optBoolean("quiet") && !local;
            hint.setText(mute ? "The browser is muted. Restore sound, then tap Play on Substack's player."
                : preparing ? "Preparing…" : "Tap Play on Substack's player to start.");
            hint.setVisibility(!large && (mute || preparing || !bound) ? VISIBLE : GONE);
            sound.setVisibility(mute ? VISIBLE : GONE);
            // Substack's own player starts without its words. They are turned on once; "Hide words" then stays.
            if (!readable() && bound && next.optBoolean("available") && !key.equals(captioned)) {
                captioned = key;
                if (reader.captions() && !next.optBoolean("captions")) app.playback.mediaCommand("captions");
            }
            String line = readable() ? large ? caption(next) : "" : next.optString("caption");
            if (!line.contentEquals(words.getText())) words.setText(line);
            words.setVisibility(words.length() > 0 ? VISIBLE : GONE);
            captions.setVisibility(readable() || next.optBoolean("available") ? VISIBLE : GONE);
            captions.setText(!readable() && next.optBoolean("captions") ? "Hide words" : "Words");
            rate.setText(number(next.optDouble("rate", 1)) + "×");
            int sleep = app.playback.tape.sleepPick;
            timer.setText(sleep == 0 ? "Sleep" : sleep == MINUTES.length ? "Sleep at end" : "Sleep " + MINUTES[sleep] + " min");
            Kit.enable(rate, bound);
            Kit.enable(back, allowed);
            Kit.enable(forward, allowed);
            Kit.enable(play, bound);
            quit.setVisibility(preparing ? VISIBLE : GONE);
            if (halt != null) halt.setVisibility(preparing ? GONE : VISIBLE);
            face(play, paused, p.night, large ? 30 : 24);
        }

        public void onStartTrackingTouch(SeekBar bar) { if (dragging == null) dragging = key; }
        public void onProgressChanged(SeekBar bar, int seconds, boolean user) {
            if (user && bar.getVisibility() == VISIBLE) clock(seconds, seek.getMax());
            if (user && dragging == null) app.playback.seekMedia(key, seconds);
        }
        public void onStopTrackingTouch(SeekBar bar) {
            if (dragging != null && dragging.equals(key)) app.playback.seekMedia(key, seek.getProgress());
            dragging = null;
        }

        // A drag belongs to the episode it started on. It never seeks the next one.
        private final class Seek extends SeekBar {
            Seek() { super(app); }
            @Override public boolean onTouchEvent(MotionEvent event) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) dragging = key;
                if (action == MotionEvent.ACTION_CANCEL) dragging = "";
                boolean handled = super.onTouchEvent(event);
                if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP) dragging = null;
                return handled;
            }
        }
    }
}
