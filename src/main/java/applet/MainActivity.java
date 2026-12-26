package applet;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.FrameLayout;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import computer.nirvana.moksha.client.SessionSignal;
import computer.nirvana.moksha.javasdk.Feed;
import computer.nirvana.moksha.javasdk.Session;
import computer.nirvana.moksha.javasdk.Subscription;
import computer.nirvana.moksha.runtime.DebugControls;
import computer.nirvana.moksha.runtime.DesktopPage;
import computer.nirvana.moksha.runtime.SiteOptions;
import computer.nirvana.moksha.runtime.WebsiteSheet;
import java.io.Closeable;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

public final class MainActivity extends ComponentActivity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Executor main = handler::post;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private FrameLayout root;
    private Reader reader;
    private Session session;
    private Closeable signals;
    private Subscription subscription;
    private CompletableFuture<Boolean> visit;
    private boolean started, website, disconnected;
    private long generation, delivery;
    private String path = "/", previous = "/", epoch;
    private final OnBackPressedCallback back = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() {
            navigate(path.startsWith("/home/post/") ? previous : "/");
        }
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        DebugControls.install(this);
        SharedPreferences prefs = getSharedPreferences("reader", MODE_PRIVATE);
        int slot = prefs.getInt("slot", 1);
        String key = "profile-" + slot;
        String profile = prefs.getString(key, null);
        if (profile == null) {
            byte[] bytes = new byte[16];
            new SecureRandom().nextBytes(bytes);
            StringBuilder id = new StringBuilder();
            for (byte b : bytes) id.append(String.format("%02x", b & 255));
            profile = id.toString();
            prefs.edit().putString(key, profile).apply();
        }
        getOnBackPressedDispatcher().addCallback(this, back);
        root = new FrameLayout(this);
        reader = new Reader(this, prefs);
        root.addView(reader.screen);
        setContentView(root);
        new Session.Builder(Bindings.CONFIG, Bindings.MODULE).profile(profile)
            .open(this, worker, fault -> main.execute(this::disconnect))
            .whenCompleteAsync((client, error) -> {
                if (isDestroyed() || disconnected) {
                    if (client != null) client.close();
                } else if (error != null) disconnect();
                else {
                    session = client;
                    root.removeAllViews();
                    signals = client.onSignal(this::signal);
                    client.mount("main", root, reader.screen, reader.paper,
                        new SiteOptions(false, new DesktopPage()), fault -> fail(generation));
                    read(false);
                }
            }, main);
    }

    private void signal(SessionSignal signal) {
        if (session == null) return;
        if (signal instanceof SessionSignal.Website site) {
            website = site.getVisible();
            visit = null;
            invalidate();
            if (!website) read(true);
        } else if (signal instanceof SessionSignal.Account account) {
            if (epoch != null && (!account.getVerified() || !epoch.equals(account.getEpoch()))) {
                invalidate();
                reader.message("Check your sign-in", true);
            }
            epoch = account.getVerified() ? account.getEpoch() : null;
        }
    }

    private void invalidate() {
        generation++;
        epoch = null;
        if (subscription != null) subscription.close();
        subscription = null;
        if (visit != null) visit.cancel(false);
        visit = null;
        reader.clear();
    }

    private boolean current(long ticket) {
        return ticket == generation && started && !website && session != null && !isDestroyed();
    }

    void navigate(String target) {
        if (target.startsWith("/home/post/")) previous = path;
        path = target;
        back.setEnabled(!path.equals("/"));
        read(true);
    }

    void back() { back.handleOnBackPressed(); }
    void reload() { read(true); }

    private void read(boolean load) {
        if (!started || website || session == null) return;
        invalidate();
        long ticket = generation;
        reader.message("Opening Substack…", false);
        CompletableFuture<Boolean> ready = load ? session.loadPath("main", path) : CompletableFuture.completedFuture(true);
        ready.whenCompleteAsync((ok, error) -> {
            if (!current(ticket)) return;
            if (error != null || !ok) fail(ticket);
            else prove(ticket, SystemClock.elapsedRealtime() + 14000);
        }, main);
    }

    private void prove(long ticket, long deadline) {
        if (!current(ticket)) return;
        session.accountScope("main").whenCompleteAsync((scope, error) -> {
            if (!current(ticket)) return;
            if (error != null || scope.isEmpty()) {
                if (SystemClock.elapsedRealtime() < deadline) handler.postDelayed(() -> prove(ticket, deadline), 600);
                else reader.message("Sign in to read your feed", true);
                return;
            }
            session.flushProfile();
            observe(ticket, scope.get());
        }, main);
    }

    private void observe(long ticket, String owner) {
        Feed<String> source = new Feed<String>("main", "reading", json ->
            new Bindings.Row_reading(json).field_value).field("value").privateCache();
        session.observe(source, 0, 1, main, rows -> {
            if (!current(ticket) || rows.getItems().isEmpty()) return;
            long sequence = ++delivery;
            String raw = rows.getItems().get(0).getValue();
            if (raw.isEmpty()) { reader.message("Waiting for Substack…", true); return; }
            CompletableFuture.supplyAsync(() -> {
                try { return new JSONObject(raw); }
                catch (Exception invalid) { return null; }
            }, worker).whenCompleteAsync((page, failure) -> {
                if (!current(ticket) || sequence != delivery) return;
                if (page == null || !path.equals(page.optString("path"))) { fail(ticket); return; }
                session.accountScope("main").whenCompleteAsync((scope, error) -> {
                    if (!current(ticket) || sequence != delivery) return;
                    if (error != null || !scope.filter(owner::equals).isPresent()) fail(ticket);
                    else reader.show(page);
                }, main);
            }, main);
        }, fault -> fail(ticket)).whenCompleteAsync((sub, error) -> {
            if (!current(ticket)) { if (sub != null) sub.close(); }
            else if (error != null) fail(ticket);
            else subscription = sub;
        }, main);
        handler.postDelayed(() -> {
            if (current(ticket) && !reader.hasRows()) reader.message("No readable items yet", true);
        }, 8000);
    }

    void site(String target) {
        if (session == null || website) return;
        invalidate();
        long ticket = generation;
        reader.message("Opening Substack…", false);
        CompletableFuture<Boolean> ready = target == null ? CompletableFuture.completedFuture(true)
            : session.loadPath("main", target);
        ready.whenCompleteAsync((ok, failure) -> {
            if (!current(ticket)) return;
            if (failure != null || !ok) { fail(ticket); return; }
            visit = session.showWebsite("main", new WebsiteSheet("Substack", "Close to return to your reader"));
            visit.whenCompleteAsync((opened, error) -> {
                if (current(ticket) && (error != null || !opened)) fail(ticket);
            }, main);
        }, main);
    }

    void switchAccount(int slot) {
        invalidate();
        getSharedPreferences("reader", MODE_PRIVATE).edit().putInt("slot", slot).apply();
        recreate();
    }

    private void fail(long ticket) {
        if (!current(ticket)) return;
        invalidate();
        reader.message("Could not read this page", true);
    }

    private void disconnect() {
        if (isDestroyed() || disconnected) return;
        disconnected = true;
        close();
        root.removeAllViews();
        root.addView(reader.screen);
        reader.reconnect();
    }

    private void close() {
        invalidate();
        try { if (signals != null) signals.close(); } catch (IOException ignored) { }
        signals = null;
        if (session != null) session.close();
        session = null;
    }

    @Override protected void onStart() { super.onStart(); started = true; read(false); }
    @Override protected void onStop() { started = false; invalidate(); super.onStop(); }
    @Override protected void onDestroy() {
        close();
        handler.removeCallbacksAndMessages(null);
        worker.shutdownNow();
        super.onDestroy();
    }
}
