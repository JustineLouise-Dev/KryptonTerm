package com.justinelouise.krypton;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.*;
import java.util.WeakHashMap;

/**
 * The accent colour. The UI is authored in violet; other themes rotate the violet hues and leave
 * white glass, reds, greens and terminal colours alone.
 */
final class Theme {
    static final int BASE = 260;
    static int hue = BASE;
    private static final WeakHashMap<TextView, int[]> texts = new WeakHashMap<TextView, int[]>();  // {authored, applied}

    private static boolean violet(int color) {
        float[] h = new float[3];
        Color.colorToHSV(color, h);
        return h[0] >= 230 && h[0] <= 290 && h[1] >= 0.25f;
    }

    /** A violet colour in the current theme; any other colour unchanged. */
    static int c(int color) {
        if (hue == BASE || !violet(color)) return color;
        float[] h = new float[3];
        Color.colorToHSV(color, h);
        h[0] = (h[0] + hue - BASE + 360) % 360;
        return Color.HSVToColor(Color.alpha(color), h);
    }

    /** Hue rotation around the grey axis, for drawables whose colours cannot be set one by one. */
    private static ColorFilter filter() {
        if (hue == BASE) return null;
        double r = Math.toRadians(hue - BASE);
        float cos = (float) Math.cos(r), k = (1 - cos) / 3, s = (float) (Math.sin(r) * Math.sqrt(1 / 3.0));
        float x = cos + k, y = k - s, z = k + s;
        return new ColorMatrixColorFilter(new float[] {x, y, z, 0, 0, z, x, y, 0, 0, y, z, x, 0, 0, 0, 0, 0, 1, 0});
    }

    /** Recolours a view tree. Safe to call again and again. */
    static void apply(View v) {
        if (v instanceof Wallpaper) return;
        Drawable bg = v.getBackground();
        if (bg != null && !danger(bg)) bg.mutate().setColorFilter(filter());
        if (v instanceof Switch) {
            Switch s = (Switch) v;
            int[][] states = {{android.R.attr.state_checked}, {}};
            int on = c(0xFF8B5CF6);
            s.setThumbTintList(new ColorStateList(states, new int[] {on, 0xFFECECEC}));
            s.setTrackTintList(new ColorStateList(states, new int[] {on, 0xFFFFFFFF}));
        } else if (v instanceof TextView) {
            TextView t = (TextView) v;
            int now = t.getCurrentTextColor();
            int[] seen = texts.get(t);
            if (seen == null || seen[1] != now) seen = new int[] {now, now};
            int want = c(seen[0]);
            if (want != now) t.setTextColor(want);
            seen[1] = want;
            texts.put(t, seen);
        } else if (v instanceof SeekBar && "accent".equals(v.getTag())) {
            ((SeekBar) v).getProgressDrawable().setColorFilter(filter());
        } else if (v instanceof ImageView) {
            ImageView i = (ImageView) v;
            ColorStateList tint = i.getImageTintList();
            if (i.getId() == R.id.navHandle) {
                i.setImageTintList(ColorStateList.valueOf(c(0xFFB38CFF)));
            } else if (tint != null && tint.isStateful()) {   // dock icons
                i.setImageTintList(new ColorStateList(new int[][] {{android.R.attr.state_selected}, {}},
                        new int[] {c(0xFFB38CFF), 0xFF8A82A3}));
            }
        }
        if (v instanceof ViewGroup && !(v instanceof WebView)) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) apply(g.getChildAt(i));
        }
    }

    /** Red buttons keep their colour. */
    private static boolean danger(Drawable d) {
        if (!(d instanceof GradientDrawable)) return false;
        int[] colors = ((GradientDrawable) d).getColors();
        return colors != null && colors[0] == 0xFFFF6B81;
    }
}
