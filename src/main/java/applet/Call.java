package applet;

import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import javax.net.ssl.HttpsURLConnection;

/**
 * Everything one press asks of the network, from the press until it is over. A connection is noted here before it starts,
 * so ending the press also ends what is only being opened, and nothing further is asked for.
 */
final class Call {
    private final Set<HttpsURLConnection> open = new HashSet<>();
    private boolean over;

    /** Comes before every request. */
    synchronized void begin(HttpsURLConnection connection) throws IOException {
        check();
        open.add(connection);
    }

    synchronized boolean over() { return over; }

    synchronized void check() throws IOException { if (over) throw new IOException("over"); }

    /** Lets go of one connection. */
    void shut(HttpsURLConnection connection) {
        synchronized (this) { open.remove(connection); }
        // One that is in a bad state is as good as closed, and its words can have the address in them.
        try { connection.disconnect(); } catch (RuntimeException already) { /* Nothing is left to close. */ }
    }

    /** The press is over. Closing can wait for the network, so it has a thread of its own. */
    void end() {
        Set<HttpsURLConnection> last;
        synchronized (this) {
            over = true;
            if (open.isEmpty()) return;
            last = new HashSet<>(open);
        }
        new Thread(() -> last.forEach(this::shut), "call-end").start();
    }
}
