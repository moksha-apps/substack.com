package applet;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;

/** Standalone test renderer for public welcome artwork. No activity, browser or stored account. */
public final class WelcomePreview {
    private WelcomePreview() {}

    public static Bitmap render(Context context, int width, int height) {
        if (Looper.myLooper() != Looper.getMainLooper()) throw new IllegalStateException("Run on the UI thread");
        WelcomeView welcome = new WelcomeView(context, true, 0xffffffff, 0xfffbf7ef, 0xff22100c, 0xff65585e,
            0xff5e1a14, () -> {}, () -> {});
        welcome.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        welcome.layout(0,0,width,height);
        Bitmap image = Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
        welcome.draw(new Canvas(image));
        return image;
    }
}
