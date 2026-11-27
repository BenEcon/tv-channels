package app.publictv.tv;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.view.Gravity;
import android.widget.*;

final class TvUi {
    static final int BACKGROUND = 0xFF0B1422, PANEL = 0xFF142338, TEXT = 0xFFF2F5F9,
            MUTED = 0xFF99ADC5, ACCENT = 0xFF8FE3CF;
    static int dp(Context c, int n) { return (int) (n * c.getResources().getDisplayMetrics().density + .5f); }
    static GradientDrawable shape(int color, int stroke) {
        GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(10);
        if (stroke != 0) d.setStroke(3, stroke);
        return d;
    }
    static StateListDrawable focus() {
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[]{android.R.attr.state_focused}, shape(0xFF29465B, ACCENT));
        d.addState(new int[]{android.R.attr.state_pressed}, shape(0xFF29465B, ACCENT));
        d.addState(new int[]{android.R.attr.state_selected}, shape(0xFF233D4B, ACCENT));
        d.addState(new int[]{}, shape(PANEL, 0));
        return d;
    }
    static TextView text(Context c, String value, int size, int color) {
        TextView t = new TextView(c); t.setText(value); t.setTextSize(size); t.setTextColor(color);
        t.setGravity(Gravity.CENTER_VERTICAL); return t;
    }
    static Button button(Context c, String label) {
        Button b = new Button(c); b.setText(label); b.setTextSize(16); b.setTextColor(TEXT);
        b.setAllCaps(false); b.setBackground(focus()); b.setMinHeight(dp(c, 44));
        b.setPadding(dp(c, 12), dp(c, 6), dp(c, 12), dp(c, 6)); return b;
    }
    static LinearLayout vertical(Context c) {
        LinearLayout l = new LinearLayout(c); l.setOrientation(LinearLayout.VERTICAL); return l;
    }
}
