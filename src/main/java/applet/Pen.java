package applet;

import android.view.View;

/**
 * Lets one text field take words and keys. A keyboard runs on its own and can hand over a word or its Search key a
 * moment late, when the panel is closing or the account behind it can't be proved any more. By then the pen is down,
 * the words that were taken before are written, and nothing after them counts.
 */
final class Pen {
    private final Reader reader;
    private final long proof;
    private boolean down;

    Pen(Reader reader) {
        this.reader = reader;
        proof = reader.proofs();
    }

    void drop() { down = true; }

    /** Whether new words still count. */
    boolean writes() { return !down && proof == reader.proofs(); }

    /** Whether the field's own key still counts: it is there, and nothing lies in front of it. */
    boolean acts(View field) { return writes() && !Panel.left(field) && Panel.front(field); }
}
