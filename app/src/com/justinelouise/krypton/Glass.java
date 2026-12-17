package com.justinelouise.krypton;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.OvershootInterpolator;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** The liquid glass look: translucent gradient fills with a bright edge, and the dialog all screens share. */
final class Glass {
    static final int NORMAL = 0, PRIMARY = 1, DANGER = 2;
    private static final int TEXT = 0xFFF2EFFA, DIM = 0xFF8A82A3;

    private static GradientDrawable make(float radius, int top, int bottom, int edge) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {top, bottom});
        d.setCornerRadius(radius);
        d.setStroke(1, edge);
        return d;
    }

    /** Light glass for cards and buttons that sit on the app background. */
    static GradientDrawable fill(float radius) {
        return make(radius, 0x3DFFFFFF, 0x14FFFFFF, 0x4DFFFFFF);
    }

    /** Denser glass for dialogs, which sit over a dimmed screen. */
    static GradientDrawable sheet(float radius) {
        return make(radius, 0xD93A3158, 0xD91F1A36, 0x59FFFFFF);
    }

    /** Puts text on the clipboard. */
    static void copy(Context c, String text) {
        ((ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE))
                .setPrimaryClip(ClipData.newPlainText("Krypton", text));
        Toast.makeText(c, "Copied", Toast.LENGTH_SHORT).show();
    }

    static int dp(Activity a, int v) {
        return Math.round(v * a.getResources().getDisplayMetrics().density);
    }

    static EditText input(Activity a, String hint) {
        EditText e = new EditText(a);
        e.setSingleLine();
        e.setHint(hint);
        e.setTextColor(TEXT);
        e.setHintTextColor(DIM);
        e.setBackground(make(dp(a, 24), 0x59000000, 0x33000000, 0x33FFFFFF));
        e.setPadding(dp(a, 18), dp(a, 12), dp(a, 18), dp(a, 12));
        return e;
    }

    /** Blurs what is behind a window, on Android 12 and newer. Older versions keep the dimmed backdrop. */
    static void blur(Window w, int radius) {
        if (Build.VERSION.SDK_INT < 31) return;
        w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
        WindowManager.LayoutParams p = w.getAttributes();
        try {   // by reflection so that an older android.jar still compiles
            p.getClass().getMethod("setBlurBehindRadius", int.class).invoke(p, radius);
            w.setAttributes(p);
        } catch (Exception ignored) {
        }
    }

    /** A glass dialog: icon tile, title, optional text or input, and a row of pill buttons. */
    static final class Sheet {
        private final Activity a;
        private final Dialog dialog;
        private final LinearLayout box, buttons;
        private boolean typing, stacked;

        Sheet(Activity activity, int icon, String title) {
            a = activity;
            dialog = new Dialog(a);
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            box = new LinearLayout(a);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setGravity(Gravity.CENTER_HORIZONTAL);
            box.setPadding(dp(a, 18), dp(a, 20), dp(a, 18), dp(a, 18));
            box.setBackground(sheet(dp(a, 34)));
            ImageView tile = new ImageView(a);
            tile.setImageResource(icon);
            tile.setColorFilter(0xFFE4D6FF);
            tile.setPadding(dp(a, 15), dp(a, 15), dp(a, 15), dp(a, 15));
            tile.setBackground(make(dp(a, 20), 0xFF7452E0, 0xFF3D2A8A, 0x66FFFFFF));
            box.addView(tile, new LinearLayout.LayoutParams(dp(a, 62), dp(a, 62)));
            TextView t = label(title, 22, TEXT);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(a, 12), 0, 0);
            box.addView(t, new LinearLayout.LayoutParams(-1, -2));
            buttons = new LinearLayout(a);
        }

        Sheet message(String text) {
            TextView m = label(text, 15, DIM);
            m.setGravity(Gravity.CENTER);
            m.setPadding(0, dp(a, 8), 0, 0);
            box.addView(m, new LinearLayout.LayoutParams(-1, -2));
            return this;
        }

        Sheet view(View v) {
            if (v instanceof EditText) typing = true;
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
            p.topMargin = dp(a, 16);
            box.addView(v, p);
            return this;
        }

        /** Stacks the buttons one under another. Call before adding buttons. */
        Sheet stacked() {
            stacked = true;
            buttons.setOrientation(LinearLayout.VERTICAL);
            return this;
        }

        /** Every button closes the dialog, then runs its action (which may be null). */
        Sheet button(String text, int kind, final Runnable action) {
            int r = dp(a, 25);
            TextView b = label(text, 17, TEXT);
            b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            b.setGravity(Gravity.CENTER);
            b.setBackground(kind == PRIMARY ? make(r, 0xFF9B6BFF, 0xFF6D3DF5, 0x66FFFFFF)
                    : kind == DANGER ? make(r, 0xFFFF6B81, 0xFFE03A58, 0x66FFFFFF) : fill(r));
            b.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    dialog.dismiss();
                    if (action != null) action.run();
                }
            });
            LinearLayout.LayoutParams p = stacked ? new LinearLayout.LayoutParams(-1, dp(a, 50))
                    : new LinearLayout.LayoutParams(0, dp(a, 50), 1);
            if (stacked) p.topMargin = dp(a, 10);
            else p.setMargins(dp(a, 4), 0, dp(a, 4), 0);
            buttons.addView(b, p);
            return this;
        }

        void dismiss() {
            dialog.dismiss();
        }

        void show() {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
            p.topMargin = dp(a, stacked ? 8 : 18);
            box.addView(buttons, p);
            Theme.apply(box);
            dialog.setContentView(box);
            Window w = dialog.getWindow();
            w.setBackgroundDrawable(new ColorDrawable(0));
            w.setLayout(Math.min(dp(a, 340), a.getResources().getDisplayMetrics().widthPixels - dp(a, 32)), -2);
            w.setDimAmount(0.4f);
            if (typing) w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
            blur(w, dp(a, 20));
            dialog.show();
            box.setScaleX(1.1f);
            box.setScaleY(1.1f);
            box.animate().scaleX(1).scaleY(1).setDuration(250).setInterpolator(new OvershootInterpolator(1.5f)).start();
        }

        private TextView label(String s, int sp, int color) {
            TextView t = new TextView(a);
            t.setText(s);
            t.setTextSize(sp);
            t.setTextColor(color);
            return t;
        }
    }
}
