package com.justinelouise.krypton;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.text.TextUtils;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.Locale;

/** Browses the Krypton folder, internal storage, /storage/emulated and the file system root. */
final class FileManager {
    private static final int TEXT = 0xFFF2EFFA, DIM = 0xFF8A82A3, ACCENT = 0xFFB38CFF, LINE = 0x26FFFFFF;
    private static final float MIN_SCALE = 0.7f, MAX_SCALE = 1.8f;

    private static final class Place {
        final File dir;
        final String name;

        Place(File dir, String name) {
            this.dir = dir;
            this.name = name;
        }
    }

    private static final class Entry {
        String name, sub, trailing = "";
        File file;
        boolean dir;
        int icon, group;
        Drawable badge;
        Runnable action;
    }

    private static final class Holder {
        View spacer, line;
        LinearLayout card, content;
        ImageView icon;
        TextView name, sub, trailing;
    }

    private final MainActivity a;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayList<Place> stack = new ArrayList<Place>();   // empty = the Locations page
    private ArrayList<Entry> entries = new ArrayList<Entry>();
    private final ZoomList list;
    private final TextView back, add, title, path, empty;
    private final BaseAdapter adapter;
    private final SimpleDateFormat date = new SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault());
    private float scale;
    private int token;

    FileManager(MainActivity activity, FrameLayout host) {
        a = activity;
        scale = a.getSharedPreferences("ui", 0).getFloat("fm_scale", 1f);

        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);

        back = label(15, ACCENT);
        back.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        back.setGravity(Gravity.CENTER);
        back.setIncludeFontPadding(false);
        back.setPadding(dp(14), 0, dp(14), 0);
        back.setBackground(Glass.fill(dp(17)));
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { back(); }
        });
        LinearLayout bar = new LinearLayout(a);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), 0, dp(16), 0);
        bar.setClipChildren(false);
        bar.addView(back, new LinearLayout.LayoutParams(-2, dp(34)));
        bar.addView(new View(a), new LinearLayout.LayoutParams(0, 0, 1));
        add = label(20, ACCENT);
        add.setText("+");
        add.setGravity(Gravity.CENTER);
        add.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        add.setIncludeFontPadding(false);
        add.setBackground(Glass.fill(dp(17)));
        add.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { create(); }
        });
        bar.addView(add, new LinearLayout.LayoutParams(dp(46), dp(34)));
        root.addView(bar, new LinearLayout.LayoutParams(-1, dp(46)));

        title = label(32, TEXT);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        title.setSingleLine();
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(dp(20), dp(8), dp(20), 0);
        root.addView(title);

        path = label(11, DIM);
        path.setTypeface(Typeface.MONOSPACE);
        path.setSingleLine();
        path.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        path.setPadding(dp(20), 0, dp(20), dp(4));
        path.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { Glass.copy(a, path.getText().toString()); }
        });
        root.addView(path);

        adapter = new BaseAdapter() {
            @Override public int getCount() { return entries.size(); }
            @Override public Object getItem(int i) { return entries.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View v, ViewGroup parent) {
                if (v == null) v = newRow();
                bind(v, i);
                return v;
            }
        };
        list = new ZoomList(a);
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setSelector(new ColorDrawable(0));
        list.setClipToPadding(false);
        list.setPadding(dp(16), 0, dp(16), dp(12));
        list.setOverScrollMode(View.OVER_SCROLL_NEVER);
        list.setAdapter(adapter);

        empty = label(15, DIM);
        empty.setGravity(Gravity.CENTER);
        empty.setVisibility(View.GONE);

        FrameLayout body = new FrameLayout(a);
        body.addView(list, new FrameLayout.LayoutParams(-1, -1));
        body.addView(empty, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        host.addView(root, new FrameLayout.LayoutParams(-1, -1));
        show(0);
    }

    /** Goes up one level; false when already on the Locations page. */
    boolean back() {
        if (stack.isEmpty()) return false;
        stack.remove(stack.size() - 1);
        show(-1);
        return true;
    }

    /** Reloads what is on screen, keeping the scroll position. */
    void refresh() {
        show(0);
    }

    private void open(File dir, String name) {
        stack.add(new Place(dir, name));
        show(1);
    }

    /** Loads the current place; direction 1 pushes, -1 pops, 0 reloads in place. */
    private void show(final int direction) {
        final int mine = ++token;
        final int keep = direction == 0 ? list.getFirstVisiblePosition() : 0;
        if (stack.isEmpty()) {
            title.setText("Locations");
            path.setVisibility(View.GONE);
            back.setVisibility(View.INVISIBLE);
            add.setVisibility(View.GONE);
            apply(locations(), false, direction, keep);
            return;
        }
        final Place p = stack.get(stack.size() - 1);
        title.setText(p.name);
        path.setText(p.dir.getPath());
        path.setVisibility(View.VISIBLE);
        back.setText("‹ " + (stack.size() > 1 ? stack.get(stack.size() - 2).name : "Locations"));
        back.setVisibility(View.VISIBLE);
        add.setVisibility(View.VISIBLE);
        new Thread(new Runnable() {
            @Override public void run() {
                final File[] kids = p.dir.listFiles();
                final ArrayList<Entry> found = new ArrayList<Entry>();
                if (kids != null) {
                    for (File f : kids) found.add(entry(f));
                    Collections.sort(found, new Comparator<Entry>() {
                        @Override public int compare(Entry x, Entry y) {
                            if (x.dir != y.dir) return x.dir ? -1 : 1;
                            return x.name.compareToIgnoreCase(y.name);
                        }
                    });
                }
                if ((kids == null || kids.length == 0) && !a.storageGranted() && p.dir.getPath().startsWith("/storage")) {
                    found.add(0, allow());
                }
                handler.post(new Runnable() {
                    @Override public void run() {
                        if (mine == token) apply(found, kids == null, direction, keep);
                    }
                });
            }
        }, "krypton-files").start();
    }

    private void apply(ArrayList<Entry> found, boolean unreadable, int direction, int keep) {
        entries = found;
        adapter.notifyDataSetChanged();
        list.setSelection(keep < found.size() ? keep : 0);
        empty.setText(unreadable ? "Can't open this folder" : "Empty folder");
        empty.setVisibility(found.isEmpty() ? View.VISIBLE : View.GONE);
        if (direction != 0) {
            list.setAlpha(0);
            list.setTranslationX(dp(28) * direction);
            list.animate().alpha(1).translationX(0).setDuration(240)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(2)).start();
        }
    }

    private ArrayList<Entry> locations() {
        ArrayList<Entry> l = new ArrayList<Entry>();
        if (!a.storageGranted()) l.add(allow());
        Entry krypton = place("Krypton", a.getFilesDir(), "Home folder of the current session", 1);
        krypton.action = new Runnable() {
            @Override public void run() { openKrypton(); }
        };
        l.add(krypton);
        File internal = Environment.getExternalStorageDirectory();
        l.add(place("Internal Storage", internal, space(internal), 2));
        File emulated = new File("/storage/emulated");
        l.add(place("Emulated", emulated, emulated.getPath(), 2));
        File root = new File("/");
        l.add(place("Device Root", root, root.getPath(), 3));
        return l;
    }

    /** Opens the current session's home (the distro's /root), with the folders above it to go back to. */
    private void openKrypton() {
        File base = a.getFilesDir();
        Distro d = a.tab == null ? null : a.tab.distro;
        stack.add(new Place(base, "Krypton"));
        if (d == null) {
            stack.add(new Place(new File(base, "home"), "home"));
        } else if (d.installed(a)) {
            stack.add(new Place(new File(base, "distros"), "distros"));
            stack.add(new Place(d.root(a), d.id));
            stack.add(new Place(new File(d.root(a), "root"), "root"));
        }
        show(1);
    }

    private Entry place(final String name, final File dir, String sub, int group) {
        Entry e = new Entry();
        e.name = name;
        e.sub = sub;
        e.file = dir;
        e.dir = true;
        e.icon = R.drawable.ic_folder;
        e.group = group;
        e.trailing = "›";
        e.action = new Runnable() {
            @Override public void run() { open(dir, name); }
        };
        return e;
    }

    private Entry allow() {
        Entry e = new Entry();
        e.name = "Allow access to all files";
        e.sub = "Needed for Internal Storage and cd /sdcard";
        e.icon = R.drawable.ic_folder;
        e.trailing = "Allow";
        e.action = new Runnable() {
            @Override public void run() { a.requestStorage(); }
        };
        return e;
    }

    private Entry entry(final File f) {
        final Entry e = new Entry();
        e.file = f;
        e.name = f.getName();
        e.dir = f.isDirectory();
        e.group = 1;
        String when = date.format(new Date(f.lastModified()));
        if (e.dir) {
            e.icon = R.drawable.ic_folder;
            e.sub = when;
            e.trailing = "›";
            e.action = new Runnable() {
                @Override public void run() { open(f, f.getName()); }
            };
        } else {
            e.icon = R.drawable.ic_file;
            e.badge = badge(e.name);
            e.sub = Formatter.formatShortFileSize(a, f.length()) + " · " + when;
            e.action = new Runnable() {
                @Override public void run() {
                    if (CodeEditor.isText(f)) a.edit(f);
                    else info(e);
                }
            };
        }
        return e;
    }

    private String space(File f) {
        try {
            StatFs fs = new StatFs(f.getPath());
            return Formatter.formatShortFileSize(a, fs.getAvailableBytes()) + " free of "
                    + Formatter.formatShortFileSize(a, fs.getTotalBytes());
        } catch (IllegalArgumentException e) {
            return f.getPath();
        }
    }

    private void info(Entry e) {
        final String where = e.file.getPath();
        new Glass.Sheet(a, e.dir ? R.drawable.ic_folder : R.drawable.ic_file, e.name).message(e.sub + "\n" + where)
                .button("Copy path", Glass.NORMAL, new Runnable() {
                    @Override public void run() { Glass.copy(a, where); }
                })
                .button("Done", Glass.PRIMARY, null).show();
    }

    // Rows are inset-grouped cards: the first and last row of a group get rounded corners.
    private View newRow() {
        Holder h = new Holder();
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        h.spacer = new View(a);
        root.addView(h.spacer, new LinearLayout.LayoutParams(-1, 0));
        h.card = new LinearLayout(a);
        h.card.setOrientation(LinearLayout.VERTICAL);
        root.addView(h.card, new LinearLayout.LayoutParams(-1, -2));
        h.content = new LinearLayout(a);
        h.content.setGravity(Gravity.CENTER_VERTICAL);
        h.card.addView(h.content, new LinearLayout.LayoutParams(-1, -2));
        h.icon = new ImageView(a);
        h.content.addView(h.icon);
        LinearLayout text = new LinearLayout(a);
        text.setOrientation(LinearLayout.VERTICAL);
        h.name = label(17, TEXT);
        h.name.setSingleLine();
        h.name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        h.sub = label(12, DIM);
        h.sub.setSingleLine();
        h.sub.setEllipsize(TextUtils.TruncateAt.END);
        text.addView(h.name);
        text.addView(h.sub);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1);
        tp.setMarginStart(dp(12));
        h.content.addView(text, tp);
        h.trailing = label(16, ACCENT);
        h.content.addView(h.trailing);
        h.line = new View(a);
        h.line.setBackgroundColor(LINE);
        h.card.addView(h.line);
        root.setTag(h);
        return root;
    }

    private void bind(View v, int i) {
        final Entry e = entries.get(i);
        Holder h = (Holder) v.getTag();
        boolean top = i == 0 || entries.get(i - 1).group != e.group;
        boolean bottom = i == entries.size() - 1 || entries.get(i + 1).group != e.group;
        h.spacer.getLayoutParams().height = i == 0 ? dp(4) : top ? dp(18) : 0;
        h.card.setBackground(rounded(top, bottom));
        h.card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View x) { if (e.action != null) e.action.run(); }
        });
        if (e.file == null) {
            h.card.setOnLongClickListener(null);
            h.card.setLongClickable(false);
        } else {
            h.card.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View x) {
                    info(e);
                    return true;
                }
            });
        }
        h.content.setMinimumHeight(dp(Math.round(52 * scale)));
        h.content.setPadding(dp(16), dp(Math.round(8 * scale)), dp(16), dp(Math.round(8 * scale)));
        int icon = dp(Math.round(26 * scale));
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(icon, icon);
        h.icon.setLayoutParams(ip);
        if (e.badge != null) {
            h.icon.clearColorFilter();
            h.icon.setImageDrawable(e.badge);
        } else {
            h.icon.setImageResource(e.icon);
            h.icon.setColorFilter(e.dir || e.file == null ? Theme.c(ACCENT) : DIM);
        }
        h.name.setText(e.name);
        h.name.setTextSize(17 * scale);
        h.sub.setText(e.sub);
        h.sub.setTextSize(12 * scale);
        h.trailing.setText(e.trailing);
        h.trailing.setTextSize(16 * scale);
        h.trailing.setTextColor(e.trailing.equals("›") ? DIM : Theme.c(ACCENT));
        h.trailing.setPadding(dp(8), 0, 0, 0);
        h.line.setVisibility(bottom ? View.GONE : View.VISIBLE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 1);
        lp.setMarginStart(dp(Math.round(54 * scale)));
        h.line.setLayoutParams(lp);
    }

    /** Asks for a name and creates a file or a folder in the folder on screen. */
    private void create() {
        final File dir = stack.get(stack.size() - 1).dir;
        final EditText name = Glass.input(a, "name.txt");
        new Glass.Sheet(a, R.drawable.ic_file, "New in " + dir.getName()).view(name)
                .button("Folder", Glass.NORMAL, new Runnable() {
                    @Override public void run() { make(dir, name.getText().toString(), true); }
                })
                .button("Cancel", Glass.NORMAL, null)
                .button("File", Glass.PRIMARY, new Runnable() {
                    @Override public void run() { make(dir, name.getText().toString(), false); }
                }).show();
    }

    private void make(File dir, String text, boolean folder) {
        String n = text.trim();
        if (n.isEmpty() || n.equals(".") || n.equals("..") || n.indexOf('/') >= 0) {
            Toast.makeText(a, "Enter a name without /", Toast.LENGTH_SHORT).show();
            return;
        }
        File f = new File(dir, n);
        if (f.exists()) {
            Toast.makeText(a, n + " already exists", Toast.LENGTH_SHORT).show();
            return;
        }
        boolean made;
        try {
            made = folder ? f.mkdir() : f.createNewFile();
        } catch (IOException e) {
            made = false;
        }
        if (made) refresh();
        else Toast.makeText(a, "Cannot create " + n, Toast.LENGTH_LONG).show();
    }

    /** The icon for a known file type, or null for the plain file icon. */
    private static Drawable badge(String name) {
        int dot = name.lastIndexOf('.');
        if (dot < 0) return null;
        switch (name.substring(dot + 1).toLowerCase(Locale.ROOT)) {
            case "py": case "pyw": return new Badge("PY", 0xFF3776AB, 0xFFFFFFFF);
            case "js": case "mjs": case "cjs": return new Badge("JS", 0xFFF7DF1E, 0xFF000000);
            case "ts": return new Badge("TS", 0xFF3178C6, 0xFFFFFFFF);
            case "jsx": return new Badge("JSX", 0xFF61DAFB, 0xFF20232A);
            case "tsx": return new Badge("TSX", 0xFF61DAFB, 0xFF20232A);
            case "html": case "htm": return new Badge("HTML", 0xFFE34F26, 0xFFFFFFFF);
            case "css": return new Badge("CSS", 0xFF1572B6, 0xFFFFFFFF);
            case "json": return new Badge("{}", 0xFF6B7A90, 0xFFFFFFFF);
            case "md": return new Badge("MD", 0xFF519ABA, 0xFFFFFFFF);
            case "sh": case "bash": case "zsh": return new Badge("SH", 0xFF4EAA25, 0xFFFFFFFF);
            case "java": return new Badge("JAVA", 0xFFE76F00, 0xFFFFFFFF);
            case "kt": return new Badge("KT", 0xFF7F52FF, 0xFFFFFFFF);
            case "c": case "h": return new Badge("C", 0xFF00599C, 0xFFFFFFFF);
            case "cpp": case "cc": case "hpp": return new Badge("C++", 0xFF00599C, 0xFFFFFFFF);
            case "go": return new Badge("GO", 0xFF00ADD8, 0xFFFFFFFF);
            case "rs": return new Badge("RS", 0xFFCE422B, 0xFFFFFFFF);
            case "php": return new Badge("PHP", 0xFF777BB4, 0xFFFFFFFF);
            case "rb": return new Badge("RB", 0xFFCC342D, 0xFFFFFFFF);
            case "xml": return new Badge("XML", 0xFFF26522, 0xFFFFFFFF);
            case "yml": case "yaml": return new Badge("YML", 0xFFCB171E, 0xFFFFFFFF);
            case "sql": return new Badge("SQL", 0xFF336791, 0xFFFFFFFF);
            case "lua": return new Badge("LUA", 0xFF000080, 0xFFFFFFFF);
            case "txt": return new Badge("TXT", 0xFF6E6788, 0xFFFFFFFF);
            case "log": return new Badge("LOG", 0xFF6E6788, 0xFFFFFFFF);
            default: return null;
        }
    }

    /** A rounded square in a language's colour with its short name. Drawn here, so there are no logo files. */
    private static final class Badge extends Drawable {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        private final String label;

        Badge(String label, int color, int text) {
            this.label = label;
            fill.setColor(color);
            ink.setColor(text);
            ink.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
            ink.setTextAlign(Paint.Align.CENTER);
        }

        @Override public void draw(Canvas c) {
            Rect b = getBounds();
            box.set(b);
            c.drawRoundRect(box, b.width() * 0.2f, b.width() * 0.2f, fill);
            ink.setTextSize(b.width() * (label.length() <= 2 ? 0.46f : label.length() == 3 ? 0.36f : 0.28f));
            c.drawText(label, b.exactCenterX(), b.exactCenterY() - (ink.ascent() + ink.descent()) / 2, ink);
        }

        @Override public void setAlpha(int alpha) { fill.setAlpha(alpha); ink.setAlpha(alpha); }

        @Override public void setColorFilter(ColorFilter filter) { fill.setColorFilter(filter); ink.setColorFilter(filter); }

        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private Drawable rounded(boolean top, boolean bottom) {
        float r = dp(20), t = top ? r : 0, b = bottom ? r : 0;
        float[] radii = {t, t, t, t, b, b, b, b};
        GradientDrawable fill = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {0x33FFFFFF, 0x1AFFFFFF});
        fill.setCornerRadii(radii);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(0xFFFFFFFF);
        mask.setCornerRadii(radii);
        return new RippleDrawable(ColorStateList.valueOf(0x33C4A1FF), fill, mask);
    }

    private TextView label(int sp, int color) {
        TextView t = new TextView(a);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    private int dp(int v) {
        return Math.round(v * a.getResources().getDisplayMetrics().density);
    }

    private void zoom(float factor) {
        scale = Math.max(MIN_SCALE, Math.min(MAX_SCALE, scale * factor));
        a.getSharedPreferences("ui", 0).edit().putFloat("fm_scale", scale).apply();
        adapter.notifyDataSetChanged();
    }

    /** A list where two fingers zoom the rows, as they do in the terminal. */
    private final class ZoomList extends ListView {
        private final ScaleGestureDetector pinch;

        ZoomList(Context c) {
            super(c);
            pinch = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector d) {
                    zoom(d.getScaleFactor());
                    return true;
                }
            });
            pinch.setQuickScaleEnabled(false);
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            pinch.onTouchEvent(e);
            return pinch.isInProgress() || super.onInterceptTouchEvent(e);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            pinch.onTouchEvent(e);
            return pinch.isInProgress() || super.onTouchEvent(e);
        }
    }
}
