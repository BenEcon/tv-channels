package app.publictv.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

final class TvUi {
    static final int BACKGROUND = 0xFF0B1422, PANEL = 0xFF142338, TEXT = 0xFFF2F5F9,
            MUTED = 0xFFABBCD0, ACCENT = 0xFF8FE3CF, INK = 0xFF102537;
    static int dp(Context c, int n) { return (int) (n * c.getResources().getDisplayMetrics().density + .5f); }
    static GradientDrawable shape(int color, int stroke) {
        GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(10);
        if (stroke != 0) d.setStroke(3, stroke);
        return d;
    }
    static StateListDrawable focus() {
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[]{android.R.attr.state_focused}, shape(ACCENT, 0));
        d.addState(new int[]{android.R.attr.state_pressed}, shape(ACCENT, 0));
        d.addState(new int[]{android.R.attr.state_selected}, shape(ACCENT, 0));
        d.addState(new int[]{android.R.attr.state_activated}, shape(0xFF233D4B, 0));
        d.addState(new int[]{}, shape(PANEL, 0));
        return d;
    }
    static ColorStateList ink(int normal) {
        return new ColorStateList(new int[][] {
                {android.R.attr.state_focused}, {android.R.attr.state_pressed},
                {android.R.attr.state_selected}, {}},
                new int[]{INK, INK, INK, normal});
    }
    static TextView tileText(Context c, int size, int color) {
        TextView t=text(c,"",size,color); t.setDuplicateParentStateEnabled(true);
        t.setTextColor(ink(color)); return t;
    }
    static TextView text(Context c, String value, int size, int color) {
        TextView t = new TextView(c); t.setText(value); t.setTextSize(size); t.setTextColor(color);
        t.setGravity(Gravity.CENTER_VERTICAL); return t;
    }
    static Button button(Context c, String label) {
        Button b = new Button(c); b.setText(label); b.setTextSize(16); b.setTextColor(TEXT);
        b.setTextColor(ink(TEXT)); b.setAllCaps(false); b.setBackground(focus()); b.setMinHeight(dp(c, 44));
        b.setPadding(dp(c, 12), dp(c, 6), dp(c, 12), dp(c, 6)); return b;
    }
    static LinearLayout vertical(Context c) {
        LinearLayout l = new LinearLayout(c); l.setOrientation(LinearLayout.VERTICAL); return l;
    }
    static LinearLayout row(Context c, String title, String description, String value, Runnable action) {
        LinearLayout row = new LinearLayout(c); row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(c,18),dp(c,12),dp(c,18),dp(c,12));
        row.setBackground(focus()); row.setFocusable(true); row.setClickable(true);
        row.setMinimumHeight(dp(c,76));
        LinearLayout labels=vertical(c); labels.setDuplicateParentStateEnabled(true);
        TextView heading=tileText(c,19,TEXT); heading.setText(title); heading.setTypeface(null,1);
        labels.addView(heading);
        if (description!=null && !description.isEmpty()) {
            TextView detail=tileText(c,13,MUTED); detail.setText(description);
            detail.setPadding(0,dp(c,4),0,0); labels.addView(detail);
        }
        row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
        TextView state=tileText(c,15,ACCENT); state.setText(value);
        state.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        state.setPadding(dp(c,16),0,0,0); row.addView(state,new LinearLayout.LayoutParams(-2,-2));
        row.setOnClickListener(v -> action.run());
        row.setContentDescription(title+"，"+description+"，"+value);
        return row;
    }
    static void edit(EditText input) {
        Context c=input.getContext(); input.setTextColor(TEXT); input.setHintTextColor(MUTED);
        input.setTextSize(18); input.setPadding(dp(c,16),dp(c,12),dp(c,16),dp(c,12));
        StateListDrawable background=new StateListDrawable();
        background.addState(new int[]{android.R.attr.state_focused},shape(PANEL,ACCENT));
        background.addState(new int[]{},shape(PANEL,0)); input.setBackground(background);
    }
    static AlertDialog show(Activity a, AlertDialog.Builder builder) { return show(a,builder.create()); }
    static AlertDialog show(Activity a, AlertDialog dialog) {
        dialog.show();
        dialog.getWindow().setBackgroundDrawable(shape(BACKGROUND,0));
        int width=a.getResources().getDisplayMetrics().widthPixels;
        dialog.getWindow().setLayout(Math.min(dp(a,720),width-dp(a,48)),-2);
        for (int which : new int[]{-1,-2,-3}) {
            Button b=dialog.getButton(which);
            if (b!=null) {
                b.setAllCaps(false); b.setTextSize(16); b.setTextColor(ink(TEXT));
                b.setBackground(focus()); b.setMinHeight(dp(a,48));
            }
        }
        if (dialog.getListView()!=null) {
            dialog.getListView().setSelector(shape(0xFF294653,ACCENT));
            dialog.getListView().setDividerHeight(dp(a,6));
            dialog.getListView().setPadding(dp(a,12),dp(a,8),dp(a,12),dp(a,8));
        }
        return dialog;
    }
}
