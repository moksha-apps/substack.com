package applet;

import android.media.MediaDataSource;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Locale;
import java.util.TreeMap;
import java.util.function.Function;
import javax.net.ssl.HttpsURLConnection;

/**
 * One recording as it comes from Substack. The phone's player reads it only through here, so what it plays is the very
 * recording whose address, host, kind and size were looked at. It is one recording from beginning to end: when a
 * connection is made again, another size or another version ends it.
 */
final class Stream extends MediaDataSource {
    /** What went wrong, in words for the person. Trying again at once wouldn't help. */
    static final class Refused extends IOException {
        Refused(String words) { super(words); }
    }

    private static final int PART = 128 * 1024, AHEAD = 16, KEPT = 24, TRIES = 3;

    /** The recording this is, as Substack names it. */
    final String sound;
    private final Function<URL, Boolean> trusted;
    private final TreeMap<Integer, byte[]> parts = new TreeMap<>();
    private URL at;
    private long size = -1;
    private String version;
    private volatile HttpsURLConnection line;
    private InputStream in;
    /** Where the next byte of the open connection belongs. */
    private long place;
    private long wanted;
    private boolean closed, cut;
    private IOException trouble;

    /** Opens the recording and looks at it. Nothing plays yet. This waits for the network. */
    Stream(String sound, Function<URL, Boolean> trusted) throws IOException {
        this.sound = sound;
        this.trusted = trusted;
        try { follow(0); }
        catch (IOException | RuntimeException failure) { hang(); throw failure; }
        Thread filler = new Thread(this::fill, "episode-stream");
        filler.setDaemon(true);
        filler.start();
    }

    /** From the address that names the recording to the place where it is kept, on Substack's own hosts only. */
    private void follow(long from) throws IOException {
        URL url = new URL(Access.source(sound));
        for (int hop = 0; ; hop++) {
            int code = ask(url, from);
            if (code == 200 || code == 206) { take(url, code, from); return; }
            String next = line.getHeaderField("Location");
            hang();
            if (code < 301 || code > 308 || next == null || hop >= 3) throw new Refused("Substack didn't send this recording (" + code + ").");
            url = new URL(url, next);
            if (!trusted.apply(url)) throw new Refused("This recording is kept somewhere the applet doesn't play from.");
        }
    }

    private int ask(URL url, long from) throws IOException {
        hang();
        HttpsURLConnection next = (HttpsURLConnection) url.openConnection();
        line = next;
        next.setInstanceFollowRedirects(false);
        next.setUseCaches(false);
        next.setConnectTimeout(8000);
        next.setReadTimeout(10000);
        next.setRequestProperty("Accept-Encoding", "identity");
        next.setRequestProperty("Range", "bytes=" + from + "-");
        return next.getResponseCode();
    }

    /** Takes the answer if it is a recording, and the same one as before. */
    private void take(URL url, int code, long from) throws IOException {
        String kind = String.valueOf(line.getContentType()).toLowerCase(Locale.ROOT);
        if (kind.startsWith("text/") || kind.contains("html") || kind.contains("json") || kind.contains("xml"))
            throw new Refused("Substack sent something that isn't a recording.");
        long all = -1;
        if (code == 206) {
            String range = String.valueOf(line.getHeaderField("Content-Range"));
            if (!range.matches("bytes " + from + "-[0-9]{1,15}/[0-9]{1,15}")) throw new Refused("Substack sent another part of the recording.");
            all = Long.parseLong(range.substring(range.indexOf('/') + 1));
        } else all = line.getContentLengthLong();
        if (all <= 0) throw new Refused("Substack didn't say how long this recording is, so it can't be checked.");
        String tag = line.getHeaderField("ETag");
        if (size < 0) { size = all; version = tag; }
        else if (size != all || version != null && tag != null && !version.equals(tag)) throw new Refused("Substack changed this recording while it played.");
        at = url;
        in = line.getInputStream();
        place = code == 206 ? from : 0;
        byte[] skipped = new byte[16384];
        while (place < from) {
            int n = in.read(skipped, 0, (int) Math.min(skipped.length, from - place));
            if (n < 0) throw new IOException("short");
            place += n;
        }
    }

    /** Goes on from another place. An address that ran out is asked for again from the start of the trail. */
    private void open(long from) throws IOException {
        int code = ask(at, from);
        if (code == 200 || code == 206) take(at, code, from); else follow(from);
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
                    while (parts.size() > KEPT) parts.remove(here - parts.firstKey() > parts.lastKey() - here ? parts.firstKey() : parts.lastKey());
                    notifyAll();
                }
            } catch (IOException | RuntimeException failure) {
                hang();
                synchronized (this) {
                    if (closed) break;
                    if (failure instanceof Refused || ++tried > TRIES) {
                        trouble = failure instanceof IOException one ? one : new IOException(failure);
                        notifyAll();
                        break;
                    }
                    try { wait(400L * tried); } catch (InterruptedException stopped) { closed = true; }
                }
            }
        }
        hang();
    }

    /** The first part from the player's place on that isn't here yet, or -1. */
    private int missing() {
        for (int one = (int) (wanted / PART), last = one + AHEAD; one < last && (long) one * PART < size; one++)
            if (!parts.containsKey(one)) return one;
        return -1;
    }

    private byte[] part(int number) throws IOException {
        long from = (long) number * PART;
        if (in == null || place != from) open(from);
        byte[] bytes = new byte[(int) Math.min(PART, size - from)];
        for (int n = 0; n < bytes.length;) {
            int got = in.read(bytes, n, bytes.length - n);
            if (got < 0) throw new IOException("short");
            n += got;
            place += got;
        }
        return bytes;
    }

    private void hang() {
        HttpsURLConnection last = line;
        line = null;
        in = null;
        if (last != null) last.disconnect();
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
        synchronized (this) {
            if (closed) return;
            closed = true;
            notifyAll();
        }
        HttpsURLConnection last = line;
        if (last != null) new Thread(last::disconnect, "episode-stream-end").start();
    }
}
