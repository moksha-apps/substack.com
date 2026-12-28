package applet;

import android.content.Context;
import android.graphics.Typeface;
import androidx.core.content.res.ResourcesCompat;
import applet.android.R;

/**
 * The applet's bundled display and mono faces. Zen Maru Gothic carries every
 * heading, body and control; IBM Plex Mono carries small labels, code and times.
 * Each face loads once and is cached. If a resource ever fails to decode the
 * matching system face stands in, so text still renders rather than disappearing.
 * Only the Moksha theme uses these; the Classic themes keep the system faces.
 */
final class Fonts {
    private Fonts() {}

    private static Typeface regular, medium, bold, mono;

    /** Zen Maru Gothic at weight 400, 500 or 700. Any other weight maps to 400. */
    static Typeface display(Context context, int weight) {
        return switch (weight) {
            case 500 -> medium != null ? medium
                : (medium = load(context, R.font.zen_maru_medium, Typeface.DEFAULT_BOLD));
            case 700 -> bold != null ? bold
                : (bold = load(context, R.font.zen_maru_bold, Typeface.DEFAULT_BOLD));
            default -> regular != null ? regular
                : (regular = load(context, R.font.zen_maru_regular, Typeface.DEFAULT));
        };
    }

    /** IBM Plex Mono, regular weight. */
    static Typeface mono(Context context) {
        return mono != null ? mono : (mono = load(context, R.font.ibm_plex_mono, Typeface.MONOSPACE));
    }

    private static Typeface load(Context context, int id, Typeface fallback) {
        try {
            Typeface face = ResourcesCompat.getFont(context.getApplicationContext(), id);
            return face != null ? face : fallback;
        } catch (RuntimeException unavailable) {
            return fallback;
        }
    }
}
