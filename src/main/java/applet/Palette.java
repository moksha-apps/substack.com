package applet;

import android.graphics.Color;

/** Every color a screen may use. The Classic themes fill the same roles with system tones. */
final class Palette {
    static final String[] THEMES = {"Moksha theme", "Classic Light", "Classic Dark"};

    final int theme;
    final boolean warm, dark;
    final int paper, card, cream, fog, ink, heading, soft, muted, line, edge, accent, pressed, onAccent, red, peach;
    /** The night surface carries players, photos and messages in every theme. */
    final int night = 0xff231a1d, onNight = 0xfffbf7ef, nightMuted = 0xffb9a9a4;

    Palette(String name) {
        theme = switch (name) {
            case "Dark", "Classic Dark" -> 2;
            case "Light", "Classic Light" -> 1;
            default -> 0;
        };
        warm = theme == 0;
        dark = theme == 2;
        paper = dark ? 0xff121212 : Color.WHITE;
        card = dark ? 0xff202124 : warm ? 0xfffbf7ef : 0xfff5f5f5;
        cream = dark ? 0xff292a2d : warm ? 0xfff7f1e6 : 0xffeceff1;
        fog = dark ? 0xff3c4043 : warm ? 0xffe9e1d1 : 0xffdadce0;
        ink = dark ? 0xfff5f5f5 : warm ? 0xff1e1419 : 0xff191c1b;
        heading = dark ? 0xfff5f5f5 : warm ? 0xff22100c : 0xff191c1b;
        soft = dark ? 0xffe0e2e0 : warm ? 0xff3b2f35 : 0xff2f3331;
        muted = dark ? 0xffc4c7c5 : warm ? 0xff65585e : 0xff454746;
        line = dark ? 0x29ffffff : warm ? 0x1f3c1828 : 0x1f191c1b;
        edge = dark ? 0x4dffffff : warm ? 0x3d3c1828 : 0x3d191c1b;
        accent = dark ? 0xffa8c7fa : warm ? 0xff5e1a14 : 0xff174ea6;
        pressed = dark ? 0xff8ab4f8 : warm ? 0xff4a140f : 0xff123c80;
        onAccent = dark ? 0xff10233f : warm ? 0xfffbf7ef : Color.WHITE;
        red = dark ? 0xfff2b8b5 : 0xffa0322f;
        peach = 0xffecc6a0;
    }

    static int fade(int color, float alpha) {
        return Color.argb(Math.round(Color.alpha(color) * alpha), Color.red(color), Color.green(color), Color.blue(color));
    }
}
