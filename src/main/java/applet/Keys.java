package applet;

import android.view.View;
import android.view.ViewTreeObserver;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;

/**
 * The keyboard. It opens once for a field the person asked for, when that field really holds the focus of what is in
 * front. After that it belongs to the person: whoever closes it keeps it closed until they tap a field.
 */
final class Keys {
    private Keys() {}

    /** The last request. A later one, a panel above or the field going away ends it. */
    private static Object latest;

    static void open(EditText field) { open(field, 120); }

    /** Waits this long for a panel to arrive, so the keyboard doesn't move it on its way. */
    static void open(EditText field, long wait) {
        Object request = latest = new Object();
        field.requestFocus();
        field.postDelayed(() -> show(field, request), wait);
    }

    /** Nothing that was asked for earlier may open the keyboard now. */
    static void close(View anywhere) {
        latest = null;
        InputMethodManager keys = anywhere.getContext().getSystemService(InputMethodManager.class);
        if (keys != null) keys.hideSoftInputFromWindow(anywhere.getWindowToken(), 0);
    }

    private static void show(EditText field, Object request) {
        if (latest != request) return;
        if (!Panel.front(field) || !field.isShown()) { latest = null; return; }
        View holder = field.getRootView().findFocus();
        // The person may have gone on to another field meanwhile.
        if (holder instanceof EditText && holder != field) { latest = null; return; }
        if (!field.isFocused() && !field.requestFocus()) { latest = null; return; }
        if (!field.hasWindowFocus()) { later(field, request); return; }
        latest = null;
        InputMethodManager keys = field.getContext().getSystemService(InputMethodManager.class);
        if (keys != null) keys.showSoftInput(field, 0);
    }

    /** Android ignores the request while its own window is still coming to the front, so it waits for that once. */
    private static void later(EditText field, Object request) {
        ViewTreeObserver.OnWindowFocusChangeListener[] self = {null};
        View root = field.getRootView();
        self[0] = focused -> {
            if (!focused && latest == request) return;
            root.getViewTreeObserver().removeOnWindowFocusChangeListener(self[0]);
            if (latest == request) field.post(() -> show(field, request));
        };
        root.getViewTreeObserver().addOnWindowFocusChangeListener(self[0]);
    }
}
