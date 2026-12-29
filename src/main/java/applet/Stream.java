package applet;

import android.media.MediaDataSource;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import javax.net.ssl.HttpsURLConnection;

/**
 * One recording as it comes from Substack. The phone's player reads it only through here, so what it plays is the very
 * recording whose post, name, kind and size were looked at. It is one recording from beginning to end. A new
 * connection only goes on when the server names the very same version, at the same address and with the same size.
 * Where the server names no version there is one connection for the whole play, and the end of that is the end.
 */
final class Stream extends MediaDataSource {
    /** What went wrong, in words for the person. Trying again at once wouldn't help. */
    static final class Refused extends IOException {
        Refused(String words) { super(words); }
    }

    /** The player went to another part while this one waited for its turn. Nothing was asked and nothing is wrong. */
    private static final class Moved extends IOException { }

    private static final int PART = 128 * 1024, AHEAD = 16, KEPT = 24, TRIES = 3;

    /** The recording this is, as Substack names it. */
    final String sound;
    /** The post it belongs to. The address it comes from has to name both. */
    private final String post;
    private final TreeMap<Integer, byte[]> parts = new TreeMap<>();
    private long size = -1;
    /** What the server calls these exact bytes, or null when it gives no name that can be relied on. */
    private String version;
    /** A connection that sends the recording. The place says where its next byte belongs. */
    private static final class Line {
        final HttpsURLConnection connection;
        InputStream in;
        long place, used;
        Line(HttpsURLConnection connection) { this.connection = connection; }
    }

    /**
     * The one that is read from, and the one that was read from before. The phone's player looks at the end of a recording
     * before it plays from the start, so the first one waits meanwhile and nothing has to be asked for again.
     */
    private Line line, aside;
    /** The one that is being opened, whichever of the two requests it is for. */
    private HttpsURLConnection opening;
    private long wanted;
    /** How often a connection was opened for each part, and when it last asked for something, in milliseconds. */
    private final Map<Integer, long[]> asked = new HashMap<>();
    /** Three connections of two requests each may follow one another. From then on each one waits. */
    private static final int FEW = 3, MOST = 10, PAUSE = 10_000, IDLE = 30_000;
    private boolean closed, cut;
    private IOException trouble;

    /** Opens the recording and looks at it. Nothing plays yet. This waits for the network. */
    Stream(String post, String sound) throws IOException {
        this.sound = sound;
        this.post = post;
        try { follow(0); }
        catch (IOException | RuntimeException failure) { hang(); throw failure; }
        Thread filler = new Thread(this::fill, "episode-stream");
        filler.setDaemon(true);
        filler.start();
    }

    /**
     * Substack's own address for the recording has to lead to the one place where it is kept, and only then is that asked.
     * The way there is open for a day, so each new connection asks for it again and nothing remembers it.
     */
    private void follow(long from) throws IOException {
        long[] last = turn((int) (from / PART));
        setAside();
        last[0]++;
        HttpsURLConnection first = ask(Access.source(sound), from, last);
        int code = first.getResponseCode();
        String next = first.getHeaderField("Location");
        shut();
        if (code < 300 || code > 308) throw new Refused("Substack didn't send this recording (" + code + ").");
        next = Access.leads(code, next, post, sound, System.currentTimeMillis());
        if (next.isEmpty()) throw new Refused(Access.ELSEWHERE);
        HttpsURLConnection answer = ask(next, from, last);
        code = answer.getResponseCode();
        if (code == 412) throw new Refused(CHANGED);
        if (code != 200 && code != 206) throw new Refused("Substack didn't send this recording (" + code + ").");
        take(answer, code, from);
    }

    /**
     * Every single request goes through here. A recording that was closed asks for nothing more, whatever step it was at.
     */
    private HttpsURLConnection ask(String address, long from, long[] last) throws IOException {
        HttpsURLConnection next = (HttpsURLConnection) new URL(address).openConnection();
        next.setInstanceFollowRedirects(false);
        next.setUseCaches(false);
        next.setConnectTimeout(8000);
        next.setReadTimeout(10000);
        next.setRequestProperty("Accept-Encoding", "identity");
        next.setRequestProperty("Range", "bytes=" + from + "-");
        if (version != null) next.setRequestProperty("If-Range", version);
        synchronized (this) {
            if (closed) throw new IOException("closed");
            last[1] = now();
            opening = next;
        }
        next.connect();
        open();
        next.getResponseCode();
        open();
        return next;
    }

    private static long now() { return System.nanoTime() / 1_000_000; }

    /**
     * Waits until another connection may be opened for this part. Nothing should need the same one often, so after a few
     * each further one waits, and in the end the recording stops. That keeps any mistake here from flooding the site. When
     * the player moves on meanwhile, that place is asked for instead. What is open stays open, as the player may come back.
     */
    private synchronized long[] turn(int number) throws IOException {
        long[] last = asked.computeIfAbsent(number, one -> new long[2]);
        if (last[0] >= MOST) throw new Refused(OFTEN);
        while (!closed && last[0] >= FEW) {
            long left = last[1] + PAUSE - now();
            if (left <= 0) break;
            try { wait(left); } catch (InterruptedException stopped) { closed = true; }
            if (!closed && size >= 0 && missing() != number) throw new Moved();
        }
        return last;
    }

    private synchronized void open() throws IOException {
        if (closed) throw new IOException("closed");
    }

    private static final String OFTEN = "This part of the recording was asked for too often. Play starts it again.";
    private static final String CHANGED = "Substack changed this recording while it played.";

    /** The name of these exact bytes. One that starts with W/ only means that they are much alike. */
    private static String strong(String tag) { return tag != null && tag.matches("\"[^\"]+\"") ? tag : null; }

    /** Takes the answer if it is a recording, and the same one as before. */
    private void take(HttpsURLConnection answer, int code, long from) throws IOException {
        String kind = String.valueOf(answer.getContentType()).toLowerCase(Locale.ROOT);
        if (kind.startsWith("text/") || kind.contains("html") || kind.contains("json") || kind.contains("xml"))
            throw new Refused("Substack sent something that isn't a recording.");
        String packed = answer.getHeaderField("Content-Encoding");
        if (packed != null && !packed.equalsIgnoreCase("identity")) throw new Refused("Substack sent this recording in a form that can't be checked.");
        long all, sent = answer.getContentLengthLong();
        if (code == 206) {
            String range = String.valueOf(answer.getHeaderField("Content-Range"));
            if (!range.matches("bytes " + from + "-[0-9]{1,15}/[0-9]{1,15}")) throw new Refused("Substack sent another part of the recording.");
            all = Long.parseLong(range.substring(range.indexOf('/') + 1));
            // Everything up to the end was asked for, so anything less is another answer.
            long last = Long.parseLong(range.substring(range.indexOf('-') + 1, range.indexOf('/')));
            if (last != all - 1 || sent >= 0 && sent != all - from) throw new Refused("Substack sent only a part of the recording.");
        } else all = sent;
        if (all <= 0) throw new Refused("Substack didn't say how long this recording is, so it can't be checked.");
        String tag = strong(answer.getHeaderField("ETag"));
        if (size < 0) { size = all; version = tag; }
        else if (version == null || !version.equals(tag) || size != all) throw new Refused(CHANGED);
        Line next = new Line(answer);
        next.in = answer.getInputStream();
        next.place = code == 206 ? from : 0;
        next.used = now();
        synchronized (this) { line = next; opening = null; }
        open();
        skip(from);
    }

    private void skip(long from) throws IOException {
        byte[] skipped = new byte[16384];
        while (line.place < from) {
            int n = line.in.read(skipped, 0, (int) Math.min(skipped.length, from - line.place));
            if (n < 0) throw new IOException("short");
            line.place += n;
        }
    }

    /** Goes on from another place in the same recording, or from the same one after a break. */
    private void open(long from) throws IOException {
        if (version == null) {
            if (line == null) throw new Refused("The connection broke. Substack doesn't say which version this recording is, so Play starts it again.");
            if (from < line.place) throw new Refused("Substack doesn't say which version this recording is, so it can't go back this far. Play starts it again.");
            skip(from);
            return;
        }
        if (aside != null && aside.place == from) {
            synchronized (this) {
                Line back = aside;
                aside = line;
                line = back;
            }
            return;
        }
        follow(from);
    }

    /** Reads ahead of the player, and keeps a little of what is behind it. */
    private void fill() {
        int tried = 0;
        while (true) {
            int next;
            synchronized (this) {
                while (!closed && missing() < 0) {
                    try { wait(); } catch (InterruptedException stopped) { closed = true; }
                }
                if (closed) break;
                next = missing();
            }
            try {
                byte[] got = part(next);
                tried = 0;
                synchronized (this) {
                    parts.put(next, got);
                    long here = wanted / PART;
                    // The parts from the player's place up to the read-ahead limit are still needed, so only others go.
                    while (parts.size() > KEPT) {
                        boolean behind = parts.firstKey() < here, beyond = parts.lastKey() >= here + AHEAD;
                        parts.remove(beyond && (!behind || parts.lastKey() - here > here - parts.firstKey()) ? parts.lastKey() : parts.firstKey());
                    }
                    notifyAll();
                }
            } catch (Moved on) {
                // What is open can still be the right place.
            } catch (IOException | RuntimeException failure) {
                hang();
                synchronized (this) {
                    if (closed) break;
                    if (failure instanceof Refused || ++tried > TRIES) {
                        // Any other failure can have the address in its words.
                        trouble = failure instanceof Refused one ? one : new IOException("cut");
                        notifyAll();
                        break;
                    }
                    try { wait(400L * tried); } catch (InterruptedException stopped) { closed = true; }
                }
            }
        }
        hang();
        setAside(); // That lets go of the one that waited.
    }

    /** The first part from the player's place on that isn't here yet, or -1. */
    private int missing() {
        for (int one = (int) (wanted / PART), last = one + AHEAD; one < last && (long) one * PART < size; one++)
            if (!parts.containsKey(one)) return one;
        return -1;
    }

    private byte[] part(int number) throws IOException {
        long from = (long) number * PART;
        if (line == null || line.place != from) open(from);
        byte[] bytes = new byte[(int) Math.min(PART, size - from)];
        for (int n = 0; n < bytes.length;) {
            int got = line.in.read(bytes, n, bytes.length - n);
            if (got < 0) throw new IOException("short");
            n += got;
            line.place += got;
        }
        line.used = now();
        // One that was left for long, or has nothing more to send, isn't kept open.
        if (aside != null && (aside.place >= size || line.used - aside.used > IDLE)) {
            HttpsURLConnection old = aside.connection;
            synchronized (this) { aside = null; }
            old.disconnect();
        }
        return bytes;
    }

    /** Leaves the connection that is read from open for a while, and lets go of the one that waited before it. */
    private void setAside() {
        Line old;
        synchronized (this) {
            old = aside;
            aside = line;
            line = null;
        }
        if (old != null) old.connection.disconnect();
    }

    /** Lets go of what is only being opened. */
    private void shut() {
        HttpsURLConnection last;
        synchronized (this) { last = opening; opening = null; }
        if (last != null) last.disconnect();
    }

    /** Lets go of what is being opened or read from. The one that waits is still good. */
    private void hang() {
        shut();
        Line last;
        synchronized (this) { last = line; line = null; }
        if (last != null) last.connection.disconnect();
    }

    @Override public synchronized int readAt(long position, byte[] buffer, int offset, int length) throws IOException {
        if (position >= size) return -1;
        if (length == 0) return 0;
        wanted = position;
        notifyAll();
        int number = (int) (position / PART);
        byte[] part;
        while ((part = parts.get(number)) == null) {
            if (closed || trouble != null) { cut = !closed; throw new IOException("cut"); }
            try { wait(); } catch (InterruptedException stopped) { throw new IOException(stopped); }
        }
        int from = (int) (position - (long) number * PART), n = Math.min(length, part.length - from);
        System.arraycopy(part, from, buffer, offset, n);
        return n;
    }

    @Override public long getSize() { return size; }

    /** Whether the player wanted a part that never came. It may call that the end of the recording. */
    synchronized boolean cut() { return cut; }

    /** What to say about it, or nothing. */
    synchronized String why() { return trouble instanceof Refused ? trouble.getMessage() : ""; }

    /** Wakes everything that waits here, so it comes before the player is taken down. */
    @Override public void close() {
        HttpsURLConnection[] last;
        synchronized (this) {
            if (closed) return;
            closed = true;
            last = new HttpsURLConnection[]{opening, line == null ? null : line.connection, aside == null ? null : aside.connection};
            notifyAll();
        }
        new Thread(() -> { for (HttpsURLConnection one : last) if (one != null) one.disconnect(); }, "episode-stream-end").start();
    }
}
