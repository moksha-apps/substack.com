package applet;

import android.os.SystemClock;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Tells how the applet reads each part of the site. A check opens the parts one after another behind this page, and
 * then the page that was open before. Chat is only read when the person opens it, because that can mark messages as read.
 */
final class SiteCheck {
    static final String WRITING = "Writing";
    private static final String[] PARTS = {"Home", "Inbox", "Podcasts"}, ROUTES = {"/", "/inbox", "/inbox/podcasts"};
    private static final long PATIENCE = 20000;
    private final Reader reader;
    private final MainActivity app;
    private final Kit kit;
    private final LinearLayout rows;
    private Panel page;
    private TextView again, said;
    /** The page to go back to while a check runs, or null. */
    private String origin;
    private int at;
    private long deadline;
    private boolean asked;

    SiteCheck(Reader reader, MainActivity app) {
        this.reader = reader;
        this.app = app;
        kit = reader.kit;
        rows = kit.column();
    }

    void open() {
        LinearLayout box = kit.column();
        box.addView(rows);
        LinearLayout foot = kit.column();
        foot.setPadding(kit.dp(16), kit.dp(18), kit.dp(16), kit.dp(16));
        again = kit.button("Check again", "refresh", Kit.Look.OUTLINED, false, this::start);
        foot.addView(again);
        said = kit.note("");
        said.setPadding(0, kit.dp(12), 0, 0);
        said.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        foot.addView(said);
        box.addView(foot);
        // The reader closes its own page when it loads another one. This one has to stay while it does that.
        page = reader.readerDialog().kind(Panel.Kind.PAGE).header(kit.header("Site check", () -> page.dismiss()))
            .setView(kit.scroll(box)).setOnDismissListener(this::stop).create();
        draw();
        page.show();
    }

    private void draw() {
        rows.removeAllViews();
        for (int i = 0; i < PARTS.length; i++) row(PARTS[i], ROUTES[i], origin != null && at == i, "Not checked yet");
        row("Chat", "/chat", false, "Checked when you open it, because that can mark messages as read");
        row(WRITING, null, origin != null && at == 0, "Not checked yet");
        Kit.enable(again, origin == null);
    }

    private void row(String part, String route, boolean now, String none) {
        String state = reader.health.get(part);
        boolean works = "Working".equals(state) && !now;
        rows.addView(kit.line((String) null, part, now ? "Checking…" : state == null ? none : state,
            works ? kit.glyph("check", kit.p.accent, 20) : route == null ? null : kit.chevron(),
            route == null ? null : () -> { Panel.closeAll(); reader.openSection(route); }));
    }

    private void start() {
        if (origin != null) return;
        if (app.offline()) { said.setText("You’re offline. Reconnect and check again."); return; }
        if (app.owner() == null) { said.setText("Substack hasn't confirmed your account yet. Try again in a moment."); return; }
        // Opening Chat or Activity again would need its own yes.
        origin = MainActivity.sensitive(app.path) ? "/" : app.path;
        reader.contents = null; // The pages under this one stay too.
        said.setText("Opening each part…");
        at = -1;
        next();
    }

    private void next() {
        if (++at == ROUTES.length) {
            stop();
            draw();
            said.setText("Checked");
            return;
        }
        reader.health.remove(PARTS[at]);
        if (at == 0) reader.health.remove(WRITING);
        asked = false;
        deadline = SystemClock.elapsedRealtime() + PATIENCE;
        app.peek(ROUTES[at]);
        draw();
        watch();
    }

    private void watch() {
        int step = at;
        rows.postDelayed(() -> {
            if (origin == null || step != at || !page.isShowing()) return;
            if (!ROUTES[at].equals(app.path)) { // Something else opened a page, and that one stays.
                origin = null;
                draw();
                said.setText("The check stopped because another page opened");
                return;
            }
            String state = reader.health.get(PARTS[at]);
            if (state != null) {
                if (at == 0 && "Working".equals(state)) writing(step); else next();
                return;
            }
            long now = SystemClock.elapsedRealtime();
            if (now > deadline && !asked) {
                asked = true;
                deadline = now + 9000;
                app.checkSite(words -> { if (step == at && origin != null && reader.health.get(PARTS[step]) == null) reader.health.put(PARTS[step], words); });
            } else if (now > deadline) reader.health.put(PARTS[at], "Substack didn't answer");
            watch();
        }, 400);
    }

    /** Looks for the control that starts a note, without using it. */
    private void writing(int step) {
        app.canWrite(found -> {
            if (step != at || origin == null || !page.isShowing()) return;
            reader.health.put(WRITING, found ? "Working" : "Substack changed how a note is started. Notes still open on its page.");
            next();
        });
    }

    /** Ends a check, wherever it is, and brings back the page from before. */
    private void stop() {
        String back = origin, here = at >= 0 && at < ROUTES.length ? ROUTES[at] : ROUTES[ROUTES.length - 1];
        origin = null;
        if (back == null) return;
        // This also ends with the account, and then whatever closes it decides what opens.
        long ticket = app.generation;
        app.getWindow().getDecorView().post(() -> { if (app.generation == ticket && here.equals(app.path)) app.peek(back); });
    }
}
