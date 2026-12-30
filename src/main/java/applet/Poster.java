package applet;

import android.graphics.Bitmap;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONObject;

/** A page that makes a picture of someone's words. Only the picture that is finished and in view can leave it. */
final class Poster {
    private static final int CREAM = 0, WINE = 1, NIGHT = 2, PLAIN = 3, PHOTO = 4;
    private static final QuoteImage.Look[] LOOKS = {
        new QuoteImage.Look(0xfff7f1e6, 0xff1e1419, 0xff5e1a14, 1), new QuoteImage.Look(0xff5e1a14, 0xfffbf7ef, 0xffecc6a0, 1),
        new QuoteImage.Look(0xff231a1d, 0xfffbf7ef, 0xffecc6a0, 1), new QuoteImage.Look(0xffffffff, 0xff1e1419, 0xff65585e, 1),
        new QuoteImage.Look(0xff231a1d, 0xfffbf7ef, 0xffecc6a0, 1)};
    private static final String[] NAMES = {"Cream", "Wine", "Night", "Plain", "Picture"}, SHAPES = {"Square", "Tall", "Wide"};
    private static final float[] RATIOS = {1, 1.5f, .5625f};

    private final Reader reader;
    private final MainActivity app;
    private final Kit kit;
    private final String words, source, picture;
    /** Who wrote a note. Their face joins when it is here. */
    private QuoteImage.Who who;
    private final int[] backs;
    private int back, shape;
    /** The picture that may leave: the one in view, once it is what was chosen. */
    private Bitmap made;
    /** The pictures that are saved or on their way, by how they look. Each is saved once. */
    private final java.util.Set<String> sent = new java.util.HashSet<>();
    private Bitmap photo;
    /** Whether the photo was chosen and isn't here yet, and whether it is being fetched. */
    private boolean waits, fetching;
    private int latest;
    private final ImageView preview;
    private final TextView small;
    private final LinearLayout choices;
    private TextView share, save;
    private Panel panel;

    /** A quote starts on wine and may stand on its post's own picture. A note starts on cream. */
    static void quote(Reader reader, String words, String source, String picture) {
        make(reader, "Quote as image", words, source, null, "", picture, picture.isEmpty() ? new int[]{WINE, CREAM, NIGHT} : new int[]{WINE, CREAM, NIGHT, PHOTO});
    }

    static void note(Reader reader, JSONObject row) {
        String picture = row.optString("src");
        make(reader, "Save as image", row.optString("text"), "", new QuoteImage.Who(row.optString("author"), row.optString("handle"), null),
            row.optString("avatar"), picture, picture.isEmpty() ? new int[]{CREAM, WINE, NIGHT, PLAIN} : new int[]{CREAM, WINE, NIGHT, PLAIN, PHOTO});
    }

    /** Someone's card: their own words about themselves, or only their address. */
    static void person(Reader reader, String name, String handle, String face, String bio) {
        String address = "substack.com/@" + handle;
        make(reader, "Save as a card", bio.isBlank() ? address : bio, bio.isBlank() ? "" : address, new QuoteImage.Who(name, handle, null),
            face, "", new int[]{CREAM, WINE, NIGHT, PLAIN});
    }

    private static void make(Reader reader, String title, String words, String source, QuoteImage.Who who, String face, String picture, int[] backs) {
        if (words.isBlank()) reader.notice("There are no words here to make a picture of");
        else if (words.length() > 1200) reader.notice("Pictures hold up to 1,200 characters. Select a shorter part.");
        else new Poster(reader, title, words, source, who, face, picture, backs);
    }

    private Poster(Reader reader, String title, String words, String source, QuoteImage.Who who, String face, String picture, int[] backs) {
        this.reader = reader;
        this.words = words;
        this.source = source;
        this.who = who;
        this.picture = picture;
        this.backs = backs;
        app = reader.app;
        kit = reader.kit;
        back = backs[0];
        // It takes the chosen shape at once, so nothing below it moves when the picture is ready.
        preview = new ImageView(app) {
            @Override protected void onMeasure(int width, int height) {
                int wide = Math.min(MeasureSpec.getSize(width), kit.dp(480));
                setMeasuredDimension(wide, Math.round(wide * RATIOS[shape]));
            }
        };
        preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        preview.setContentDescription("Picture of the words");
        preview.setBackground(kit.shape(kit.p.fog, 3));
        preview.setForeground(kit.outline(0, kit.p.line, 3));
        preview.setClipToOutline(true);
        LinearLayout body = kit.column();
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.gravity = Gravity.CENTER_HORIZONTAL;
        size.setMargins(kit.dp(18), kit.dp(22), kit.dp(18), kit.dp(18));
        body.addView(preview, size);
        small = kit.note("");
        small.setVisibility(View.GONE);
        small.setPadding(kit.dp(16), 0, kit.dp(16), kit.dp(12));
        small.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        choices = kit.column();
        body.addView(small);
        // A quote has its choices right below the picture, a note at the bottom of the page.
        View whole;
        if (who == null) {
            body.addView(choices);
            whole = kit.scroll(body);
        } else {
            LinearLayout page = kit.column();
            page.addView(kit.scroll(body), new LinearLayout.LayoutParams(-1, 0, 1));
            choices.setPadding(0, kit.dp(6), 0, kit.dp(6));
            page.addView(choices);
            whole = page;
        }
        panel = reader.readerDialog().kind(Panel.Kind.PAGE).setTitle(title).header(kit.closable(title, () -> panel.cancel()))
            .setView(whole).footer(foot()).create();
        reader.contents = panel;
        panel.show();
        draw();
        if (!face.isEmpty()) reader.artwork.load(face, 240, image -> {
            if (image == null || !panel.isShowing()) return;
            this.who = new QuoteImage.Who(who.name(), who.handle(), image);
            draw();
        });
    }

    private View foot() {
        share = kit.button("Share", "share", Kit.Look.OUTLINED, false, () -> { if (made != null && panel.isShowing()) app.shareImage(made); });
        save = kit.button("Save", "download", Kit.Look.FILLED, false, () -> { keep(); });
        LinearLayout keys = kit.row();
        keys.setPadding(kit.dp(16), kit.dp(12), kit.dp(16), kit.dp(12));
        keys.addView(share, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams next = new LinearLayout.LayoutParams(0, -2, 1);
        next.setMarginStart(kit.dp(10));
        keys.addView(save, next);
        LinearLayout foot = kit.column();
        foot.setBackgroundColor(kit.p.card);
        foot.addView(kit.hairline());
        foot.addView(keys);
        return foot;
    }

    /** Saves the picture in view once. Another look can be saved as well. */
    private void keep() {
        Bitmap image = made;
        String chosen = chosen();
        if (image == null || !panel.isShowing() || !sent.add(chosen)) return;
        ready(image);
        app.keepImage(image, kept -> {
            if (kept) return;
            sent.remove(chosen);
            if (panel.isShowing()) ready(made);
        });
    }

    /** Everything that makes two pictures of these words differ. */
    private String chosen() { return back + "/" + shape + "/" + (who != null && who.face() != null); }

    private void choose(int look) {
        // The one that is on already changes nothing. While the photo loads it calls the photo off.
        if (waits ? look == PHOTO : look == back) return;
        // The photo is fetched once, when it is first asked for. The background changes when it is here.
        waits = look == PHOTO && photo == null;
        if (!waits) back = look;
        else if (!fetching) {
            fetching = true;
            reader.artwork.load(picture, 1600, image -> {
                fetching = false;
                photo = image;
                if (!panel.isShowing() || !waits) return;
                waits = false;
                if (image == null) reader.notice("The picture couldn't be loaded"); else back = PHOTO;
                draw();
            });
        }
        draw();
    }

    private void draw() {
        int along = choices.getChildCount() == 0 ? 0 : choices.getChildAt(0).getScrollX();
        choices.removeAllViews();
        View[] colors = new View[backs.length], forms = new View[SHAPES.length];
        for (int i = 0; i < backs.length; i++) {
            int look = backs[i];
            colors[i] = kit.chip(look == PHOTO && waits ? "Loading…" : NAMES[look], back == look, false, () -> choose(look));
        }
        for (int i = 0; i < SHAPES.length; i++) {
            int form = i;
            forms[i] = kit.chip(SHAPES[i], shape == i, false, () -> { if (shape != form) { shape = form; draw(); } });
        }
        View strip = kit.chips(colors);
        Kit.scrolled(strip, along, 0);
        choices.addView(strip);
        choices.addView(kit.chips(forms));
        preview.requestLayout();
        // Until the chosen picture is drawn nothing can leave, or the one before it would be sent.
        int turn = ++latest;
        ready(null);
        QuoteImage.Look look = LOOKS[back];
        app.prepareQuote(words, source, who, new QuoteImage.Look(look.fill(), look.ink(), look.accent(), RATIOS[shape]), back == PHOTO ? photo : null, image -> {
            if (!panel.isShowing() || turn != latest) return;
            preview.setImageBitmap(image);
            small.setText(shape == 1 ? "That's too long for a picture. Try a shorter part." : "That's too long for this shape. Try Tall.");
            small.setVisibility(image == null ? View.VISIBLE : View.GONE);
            // While the photo still loads, the earlier background is only shown.
            ready(waits ? null : image);
        });
    }

    private void ready(Bitmap image) {
        made = image;
        Kit.enable(share, image != null);
        Kit.enable(save, image != null && !sent.contains(chosen()));
    }
}
