package com.justinelouise.krypton;

import android.content.Context;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A plain code editor: line numbers, syntax colours, save, and pinch to zoom. */
final class CodeEditor {
    private static final int TEXT = 0xFFF2EFFA, DIM = 0xFF8A82A3, ACCENT = 0xFFB38CFF,
            COMMENT = 0xFF6E6788, STRING = 0xFF5CE0A0, NUMBER = 0xFFF5D76E, KEYWORD = 0xFFD58BFF;
    private static final int MAX_BYTES = 1 << 20, HIGHLIGHT_CHARS = 300000;
    private static final float MIN_SIZE = 8, MAX_SIZE = 28;

    private static final Pattern TOKENS = Pattern.compile(
            "(/\\*[\\s\\S]*?\\*/|//[^\\n]*|(?<!\\S)#[^\\n]*)"
            + "|(\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])*')"
            + "|\\b(0x[0-9a-fA-F]+|\\d+(?:\\.\\d+)?)\\b"
            + "|\\b(if|else|elif|fi|then|for|while|do|done|case|esac|switch|break|continue|return|function|def|class|"
            + "import|from|as|package|public|private|protected|static|final|void|int|long|float|double|char|boolean|"
            + "bool|string|let|const|var|fn|pub|use|mod|struct|enum|impl|trait|match|in|is|not|and|or|null|nil|none|"
            + "true|false|True|False|None|self|this|new|try|catch|except|finally|throw|throws|raise|with|yield|"
            + "async|await|export|local|extends|implements|interface)\\b");

    private final MainActivity a;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private static final List<String> PRETTIER = Arrays.asList("js", "jsx", "mjs", "cjs", "ts", "tsx", "json",
            "css", "scss", "less", "html", "vue", "md", "yml", "yaml", "graphql");

    private final TextView name, where, save, format, empty, gutter;
    private final EditText edit;
    private final ZoomFrame body;
    private File file;
    private boolean dirty, loading;
    private int lines;
    private float size;

    private final Runnable highlight = new Runnable() {
        @Override public void run() { colour(); }
    };

    CodeEditor(MainActivity activity, FrameLayout host) {
        a = activity;
        size = a.getSharedPreferences("ui", 0).getFloat("ed_size", 13);

        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);

        LinearLayout bar = new LinearLayout(a);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(20), dp(6), dp(16), dp(6));
        LinearLayout titles = new LinearLayout(a);
        titles.setOrientation(LinearLayout.VERTICAL);
        name = label(20, TEXT);
        name.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        name.setSingleLine();
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        where = label(11, DIM);
        where.setTypeface(Typeface.MONOSPACE);
        where.setSingleLine();
        where.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        titles.addView(name);
        titles.addView(where);
        bar.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        format = label(15, ACCENT);
        format.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        format.setText("Format");
        format.setPadding(dp(12), dp(8), dp(12), dp(8));
        format.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { format(); }
        });
        bar.addView(format);
        save = label(15, ACCENT);
        save.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        save.setText("Save");
        save.setPadding(dp(16), dp(8), dp(16), dp(8));
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { save(); }
        });
        bar.addView(save);
        root.addView(bar);

        gutter = label(13, DIM);
        gutter.setTypeface(Typeface.MONOSPACE);
        gutter.setGravity(Gravity.END);
        gutter.setPadding(dp(10), dp(8), dp(8), dp(8));

        edit = new EditText(a);
        edit.setTypeface(Typeface.MONOSPACE);
        edit.setTextColor(TEXT);
        edit.setBackground(null);
        edit.setGravity(Gravity.TOP | Gravity.START);
        edit.setHorizontallyScrolling(true);
        edit.setPadding(dp(8), dp(8), dp(24), dp(8));
        edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        edit.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int i, int c, int n) { }
            @Override public void onTextChanged(CharSequence s, int i, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                if (loading) return;
                setDirty(true);
                numbers(s);
                handler.removeCallbacks(highlight);
                handler.postDelayed(highlight, 250);
            }
        });

        HorizontalScrollView across = new HorizontalScrollView(a);
        across.setHorizontalScrollBarEnabled(false);
        across.setFillViewport(true);
        across.addView(edit, new FrameLayout.LayoutParams(-2, -1));
        LinearLayout row = new LinearLayout(a);
        row.addView(gutter, new LinearLayout.LayoutParams(-2, -1));
        row.addView(across, new LinearLayout.LayoutParams(0, -1, 1));
        ScrollView down = new ScrollView(a);
        down.setFillViewport(true);
        down.addView(row, new FrameLayout.LayoutParams(-1, -1));
        body = new ZoomFrame(a);
        body.addView(down, new FrameLayout.LayoutParams(-1, -1));
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));

        empty = label(15, DIM);
        empty.setGravity(Gravity.CENTER);
        empty.setText("No file open\nChoose a file in File Manager");
        host.addView(root, new FrameLayout.LayoutParams(-1, -1));
        host.addView(empty, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        applySize();
        showFile();
    }

    /** True for a file small enough, and without binary bytes, to edit as text. */
    static boolean isText(File f) {
        if (!f.isFile() || f.length() > MAX_BYTES) return false;
        try (InputStream in = new FileInputStream(f)) {
            byte[] b = new byte[4096];
            int n = in.read(b);
            for (int i = 0; i < n; i++) if (b[i] == 0) return false;
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** Opens a file, asking first when the current one has unsaved changes. */
    void open(final File f) {
        if (!dirty || f.equals(file)) {
            load(f);
            return;
        }
        new Glass.Sheet(a, R.drawable.ic_file, "Save " + file.getName() + "?")
                .message("It has changes that are not saved.")
                .button("Discard", Glass.DANGER, new Runnable() {
                    @Override public void run() { load(f); }
                })
                .button("Cancel", Glass.NORMAL, null)
                .button("Save", Glass.PRIMARY, new Runnable() {
                    @Override public void run() { if (save()) load(f); }
                }).show();
    }

    private void load(File f) {
        String text;
        try (InputStream in = new FileInputStream(f)) {
            text = readAll(in);
        } catch (IOException e) {
            Toast.makeText(a, "Cannot open: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }
        file = f;
        loading = true;
        edit.setText(text);
        loading = false;
        edit.setSelection(0);
        setDirty(false);
        numbers(edit.getText());
        colour();
        showFile();
        a.showTab(MainActivity.EDITOR);
    }

    private static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) != -1) out.write(b, 0, n);
        return out.toString("UTF-8");
    }

    /** Formats the text with Prettier, run inside the distro of the session on screen. */
    private void format() {
        final Distro d = a.tab == null ? null : a.tab.distro;
        if (d == null || !d.installed(a)) {
            Toast.makeText(a, "Prettier runs inside a distro. Open a distro session first.", Toast.LENGTH_LONG).show();
            return;
        }
        final File f = file;
        final String text = edit.getText().toString();
        new Thread(new Runnable() {
            @Override public void run() {
                String result = null, error = null;
                File err = new File(a.getCacheDir(), "prettier.err");
                try {
                    ProcessBuilder pb = d.command(a, "/root", "/bin/sh", "-c", "prettier --stdin-filepath \"$1\"",
                            "sh", d.guestPath(a, f));
                    pb.redirectError(err);
                    Process p = pb.start();
                    try (OutputStream o = p.getOutputStream()) {
                        o.write(text.getBytes("UTF-8"));
                    } catch (IOException ignored) {   // prettier exited early: the exit code says why
                    }
                    String out = readAll(p.getInputStream());
                    int code = p.waitFor();
                    if (code == 0) result = out;
                    else if (code == 127) error = "Prettier is not installed in " + d.name + ". Run: npm i -g prettier";
                    else error = firstError(err);
                } catch (Exception e) {
                    error = String.valueOf(e.getMessage());
                }
                final String formatted = result, failed = error;
                handler.post(new Runnable() {
                    @Override public void run() {
                        if (f != file || !text.equals(edit.getText().toString())) return;   // edited meanwhile
                        if (failed != null) {
                            Toast.makeText(a, failed, Toast.LENGTH_LONG).show();
                        } else if (formatted.equals(text)) {
                            Toast.makeText(a, "Already formatted", Toast.LENGTH_SHORT).show();
                        } else {
                            int at = edit.getSelectionStart();
                            edit.setText(formatted);
                            edit.setSelection(Math.max(0, Math.min(at, formatted.length())));
                        }
                    }
                });
            }
        }, "krypton-format").start();
    }

    /** The first "[error]" line Prettier wrote, else the last line of anything it wrote. */
    private static String firstError(File err) {
        String last = "Prettier failed";
        try (InputStream in = new FileInputStream(err)) {
            for (String line : readAll(in).split("\n")) {
                if (line.trim().isEmpty()) continue;
                if (line.startsWith("[error]")) return line;
                last = line;
            }
        } catch (IOException ignored) {
        }
        return last;
    }

    private boolean save() {
        if (file == null) return false;
        try (OutputStream o = new FileOutputStream(file)) {
            o.write(edit.getText().toString().getBytes("UTF-8"));
        } catch (IOException e) {
            Toast.makeText(a, "Save failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return false;
        }
        setDirty(false);
        Toast.makeText(a, "Saved", Toast.LENGTH_SHORT).show();
        return true;
    }

    private void setDirty(boolean on) {
        dirty = on;
        save.setAlpha(on ? 1f : 0.4f);
        save.setEnabled(on);
        save.setBackground(on ? Glass.fill(dp(20)) : null);
        name.setText(file == null ? "" : (on ? "● " : "") + file.getName());
    }

    private void showFile() {
        boolean has = file != null;
        empty.setVisibility(has ? View.GONE : View.VISIBLE);
        body.setVisibility(has ? View.VISIBLE : View.INVISIBLE);
        save.setVisibility(has ? View.VISIBLE : View.INVISIBLE);
        format.setVisibility(has && PRETTIER.contains(extension(file)) ? View.VISIBLE : View.GONE);
        if (has) {
            name.setText((dirty ? "● " : "") + file.getName());
            where.setText(file.getPath());
        } else {
            name.setText("");
            where.setText("");
        }
    }

    private static String extension(File f) {
        String n = f.getName();
        int dot = n.lastIndexOf('.');
        return dot < 0 ? "" : n.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private void numbers(Editable s) {
        int n = 1;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == '\n') n++;
        if (n == lines) return;
        lines = n;
        StringBuilder b = new StringBuilder();
        for (int i = 1; i <= n; i++) b.append(i).append(i < n ? "\n" : "");
        gutter.setText(b);
    }

    private void colour() {
        Editable s = edit.getText();
        for (ForegroundColorSpan old : s.getSpans(0, s.length(), ForegroundColorSpan.class)) s.removeSpan(old);
        if (s.length() > HIGHLIGHT_CHARS) return;
        Matcher m = TOKENS.matcher(s);
        while (m.find()) {
            int color = m.group(1) != null ? COMMENT : m.group(2) != null ? STRING : m.group(3) != null ? NUMBER : KEYWORD;
            s.setSpan(new ForegroundColorSpan(color), m.start(), m.end(), Editable.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
    }

    private void applySize() {
        edit.setTextSize(size);
        gutter.setTextSize(size);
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

    /** Sees every touch before the editor does, so two fingers zoom whatever is under them. */
    private final class ZoomFrame extends FrameLayout {
        private final ScaleGestureDetector pinch;
        private boolean cancelled;

        ZoomFrame(Context c) {
            super(c);
            pinch = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector d) {
                    size = Math.max(MIN_SIZE, Math.min(MAX_SIZE, size * d.getScaleFactor()));
                    a.getSharedPreferences("ui", 0).edit().putFloat("ed_size", size).apply();
                    applySize();
                    return true;
                }
            });
            pinch.setQuickScaleEnabled(false);
        }

        @Override public boolean dispatchTouchEvent(MotionEvent e) {
            pinch.onTouchEvent(e);
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) cancelled = false;
            if (pinch.isInProgress()) {
                if (!cancelled) {   // the editor already saw the first finger: let it go
                    cancelled = true;
                    MotionEvent c = MotionEvent.obtain(e);
                    c.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(c);
                    c.recycle();
                }
                return true;
            }
            if (cancelled && e.getActionMasked() != MotionEvent.ACTION_DOWN) return true;   // fingers left over from a pinch
            return super.dispatchTouchEvent(e);
        }
    }
}
