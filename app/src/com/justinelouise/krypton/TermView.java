package com.justinelouise.krypton;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.*;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.LinearLayout;
import android.widget.OverScroller;
import android.widget.PopupWindow;
import android.widget.TextView;

/** Draws a Term; handles pinch-to-zoom, scrolling, keyboard input, and selecting text to copy or paste. */
final class TermView extends View {
    interface Host {
        void type(String s);
        void key(int code, KeyEvent e);
        void resized(int rows, int cols);
    }

    final Term term;
    private final Host host;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final OverScroller fling;
    private final GestureDetector gestures;
    private final ScaleGestureDetector pinch;
    private float size, cw, lh, drag;
    private int back;               // lines scrolled up into history

    // Hide IP: text marked Term.HIDE is replaced by drifting soft blobs. The real glyphs are never drawn.
    private static final int[] GLOW = {0xFFB38CFF, 0xFF5FE3F2, 0xFFD58BFF};
    private final RadialGradient[] blobs = new RadialGradient[GLOW.length];
    private boolean hideIp;
    private long hideSince;

    // Selection, as line * 4096 + column over history then screen. -1 = nothing selected.
    private long selLo = -1, selHi = -1, anchorLo, anchorHi;
    private boolean selecting, anchorWord;
    private float lastX, lastY;
    private int edge;               // +1 / -1 while the finger holds the top / bottom edge, to scroll
    private PopupWindow menu;
    private boolean handleDrag;     // a selection handle is being dragged
    private float grabX, grabY;     // from the finger to the cell that the handle moves
    private final Runnable autoScroll = new Runnable() {
        @Override public void run() {
            if (!selecting || edge == 0) return;
            scrollBy(edge);
            dragTo(lastX, lastY);
            postDelayed(this, 50);
        }
    };

    TermView(Context c, Term t, Host h) {
        super(c);
        term = t;
        host = h;
        setFocusable(true);
        setFocusableInTouchMode(true);
        fling = new OverScroller(c);
        size = c.getSharedPreferences("ui", 0).getFloat("size", 13);
        pinch = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                size = Math.max(7, Math.min(30, size * d.getScaleFactor()));
                getContext().getSharedPreferences("ui", 0).edit().putFloat("size", size).apply();
                measureCells();
                return true;
            }
        });
        gestures = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) {
                fling.forceFinished(true);
                return true;
            }
            @Override public boolean onSingleTapUp(MotionEvent e) {
                if (selLo >= 0 || menu != null) clearSelection();
                else showKeyboard();
                return true;
            }
            @Override public void onLongPress(MotionEvent e) {
                if (!pinch.isInProgress()) startSelection(e.getX(), e.getY());
            }
            @Override public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                if (pinch.isInProgress()) return true;
                drag -= dy;
                int lines = (int) (drag / lh);
                drag -= lines * lh;
                scrollBy(lines);
                return true;
            }
            @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                fling.fling(0, (int) (back * lh), 0, (int) vy, 0, 0, 0, (int) (term.history.size() * lh));
                invalidate();
                return true;
            }
        });
        for (int i = 0; i < GLOW.length; i++) {
            blobs[i] = new RadialGradient(0, 0, 1, GLOW[i] & 0xFFFFFF | 0xB0000000, GLOW[i] & 0xFFFFFF,
                    Shader.TileMode.CLAMP);
        }
        measureCells();
    }

    void hideIp(boolean on) {
        hideIp = on;
        hideSince = android.os.SystemClock.uptimeMillis();
        invalidate();
    }

    private void scrollBy(int lines) {
        if (term.alt) {             // full-screen programs have no history: send arrow keys
            for (int i = 0; i < Math.abs(lines); i++) host.type(lines > 0 ? "\u001bOA" : "\u001bOB");
            return;
        }
        back = Math.max(0, Math.min(term.history.size(), back + lines));
        invalidate();
    }

    @Override public void computeScroll() {
        if (fling.computeScrollOffset()) {
            back = Math.min(term.history.size(), (int) (fling.getCurrY() / lh));
            postInvalidateOnAnimation();
        }
    }

    void toEnd() {
        fling.forceFinished(true);
        back = 0;
        invalidate();
    }

    private void measureCells() {
        paint.setTextSize(size * getResources().getDisplayMetrics().scaledDensity);
        paint.setTypeface(Typeface.MONOSPACE);
        cw = paint.measureText("M");
        lh = paint.getFontSpacing();
        int w = getWidth() > 0 ? getWidth() : getResources().getDisplayMetrics().widthPixels;
        int h = getHeight() > 0 ? getHeight() : getResources().getDisplayMetrics().heightPixels * 2 / 3;
        int rows = Math.max(4, (int) (h / lh)), cols = Math.max(10, (int) ((w - 2 * pad()) / cw));
        if (rows != term.rows || cols != term.cols) {
            term.resize(rows, cols);
            back = 0;
            host.resized(rows, cols);
        }
        invalidate();
    }

    private float pad() {
        return 8 * getResources().getDisplayMetrics().density;
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        measureCells();
    }

    @Override protected void onDraw(Canvas canvas) {
        back = Math.min(back, term.history.size());
        float base = -paint.ascent();
        char[] buf = new char[2];
        long now = android.os.SystemClock.uptimeMillis();
        boolean blink = now / 530 % 2 == 0, animating = false;
        float fade = hideIp ? Math.min(1f, (now - hideSince) / 350f) : 0;
        for (int y = 0; y < term.rows; y++) {
            int i = term.history.size() - back + y;
            Term.Line l = i < term.history.size() ? term.history.get(i) : term.screen.get(i - term.history.size());
            for (int x = 0; x < Math.min(term.cols, l.ch.length); x++) {
                boolean cursor = back == 0 && term.cursorOn && y == term.cy && x == term.cx;
                int at = l.at[x], fg = l.fg[x] == 0 ? 0xFFF2EFFA : l.fg[x], bg = l.bg[x];
                if ((at & Term.INVERSE) != 0) {
                    int t = fg;
                    fg = bg == 0 ? 0xFF0B0814 : bg;
                    bg = t;
                }
                float px = pad() + x * cw, py = y * lh;
                if (bg != 0) {
                    paint.setColor(bg);
                    canvas.drawRect(px, py, px + cw + 1, py + lh, paint);
                }
                if (selLo >= 0) {
                    long k = i * 4096L + x;
                    if (k >= selLo && k <= selHi) {
                        paint.setColor(Theme.c(0x66B38CFF));
                        canvas.drawRect(px, py, px + cw + 1, py + lh, paint);
                    }
                }
                if (cursor && blink) {
                    paint.setColor(Theme.c(0xCCB38CFF));
                    canvas.drawRoundRect(new RectF(px, py + 2, px + cw, py + lh - 2), 5, 5, paint);
                    fg = 0xFF0B0814;
                }
                if (l.ch[x] <= 32) continue;
                if (hideIp && (at & Term.HIDE) != 0) {
                    veil(canvas, x, px, py, fade, now / 1000f);
                    animating = true;
                    if (fade >= 1) continue;
                    fg = (int) ((1 - fade) * 255) << 24 | (fg & 0xFFFFFF);   // the text fades out as the blur fades in
                }
                paint.setColor(fg);
                if (line(canvas, l.ch[x], px, py)) continue;
                paint.setFakeBoldText((at & Term.BOLD) != 0);
                paint.setTextSkewX((at & Term.ITALIC) != 0 ? -0.25f : 0);
                paint.setUnderlineText((at & Term.UNDER) != 0);
                canvas.drawText(buf, 0, Character.toChars(l.ch[x], buf, 0), px, py + base, paint);
            }
        }
        if (selLo >= 0) {
            handle(canvas, selLo, false);
            handle(canvas, selHi, true);
        }
        if (animating) postInvalidateOnAnimation();
        else postInvalidateDelayed(530);
    }

    /** Where a handle hangs: below the left edge of the first cell, or the right edge of the last one. */
    private float[] handleAt(long cell, boolean end) {
        float d = getResources().getDisplayMetrics().density;
        int row = (int) (cell / 4096) - (term.history.size() - back);
        float x = pad() + (cell % 4096 + (end ? 1 : 0)) * cw;
        return new float[] {Math.max(9 * d, Math.min(getWidth() - 9 * d, x)), (row + 1) * lh + 9 * d};
    }

    private void handle(Canvas c, long cell, boolean end) {
        float[] p = handleAt(cell, end);
        float r = 9 * getResources().getDisplayMetrics().density;
        if (p[1] < 0 || p[1] - 2 * r > getHeight()) return;
        float y = Math.min(p[1], getHeight() - r);   // stays reachable on the last row
        paint.setColor(Theme.c(0xFFB38CFF));
        c.drawCircle(p[0], y, r, paint);
        c.drawRect(p[0] - (end ? r : 0), y - r, p[0] + (end ? 0 : r), y, paint);
    }

    /** A touch on a handle starts moving that end of the selection; the other end stays. */
    private boolean grabHandle(float x, float y) {
        if (selLo < 0) return false;
        float reach = 24 * getResources().getDisplayMetrics().density, best = reach * reach;
        long moved = -1, fixed = -1;
        for (int i = 0; i < 2; i++) {
            long cell = i == 0 ? selHi : selLo;
            float[] p = handleAt(cell, i == 0);
            float dx = x - p[0], dy = y - Math.min(p[1], getHeight() - reach * 0.4f);
            if (dx * dx + dy * dy < best) {
                best = dx * dx + dy * dy;
                moved = cell;
                fixed = i == 0 ? selLo : selHi;
            }
        }
        if (moved < 0) return false;
        int row = (int) (moved / 4096) - (term.history.size() - back);
        grabX = pad() + (moved % 4096 + 0.5f) * cw - x;
        grabY = (row + 0.5f) * lh - y;
        anchorLo = anchorHi = fixed;
        anchorWord = false;
        handleDrag = selecting = true;
        lastX = x + grabX;
        lastY = y + grabY;
        hideMenu();
        return true;
    }

    /** One hidden cell: a faint frosted tile with two soft blobs drifting across it. */
    private void veil(Canvas c, int x, float px, float py, float fade, float t) {
        paint.setColor(0xFFFFFFFF);
        paint.setAlpha((int) (0x26 * fade));
        c.drawRect(px, py + 2, px + cw + 1, py + lh - 2, paint);
        paint.setAlpha((int) (255 * fade));
        for (int j = 0; j < 2; j++) {
            float a = t * (1.6f + j * 0.7f) + x * 0.8f + j * 2.1f;
            float cx = px + cw / 2 + (float) Math.sin(a) * cw * 0.5f;
            float cy = py + lh / 2 + (float) Math.cos(a * 0.8f) * lh * 0.15f;
            float r = lh * (0.55f + 0.12f * (float) Math.sin(a * 1.5f));
            c.save();
            c.translate(cx, cy);
            c.scale(r, r);
            paint.setShader(blobs[(x + j) % blobs.length]);
            c.drawCircle(0, 0, 1, paint);
            c.restore();
        }
        paint.setShader(null);
    }

    private static final String LINES = "─━│├┤┬┴┼┌┐└┘╭╮╰╯";
    private static final int[] ARMS = {3, 3, 12, 14, 13, 11, 7, 15, 10, 9, 6, 5, 10, 9, 6, 5};   // 1=L 2=R 4=U 8=D

    /** Draws box characters as strokes so that they join without gaps in any font. */
    private boolean line(Canvas c, int ch, float x, float y) {
        int i = LINES.indexOf(ch);
        if (i < 0) return false;
        int arms = ARMS[i];
        float mx = x + cw / 2, my = y + lh / 2;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1.5f, lh * (ch == '━' ? 0.22f : 0.07f)));
        float ex = (arms & 1) != 0 ? x : x + cw, ey = (arms & 4) != 0 ? y : y + lh;
        if (arms == 10 || arms == 9 || arms == 6 || arms == 5) {   // corner: rounded
            Path p = new Path();
            p.moveTo(ex, my);
            p.quadTo(mx, my, mx, ey);
            c.drawPath(p, paint);
        } else {
            if ((arms & 1) != 0) c.drawLine(x, my, mx, my, paint);
            if ((arms & 2) != 0) c.drawLine(mx, my, x + cw, my, paint);
            if ((arms & 4) != 0) c.drawLine(mx, y, mx, my, paint);
            if ((arms & 8) != 0) c.drawLine(mx, my, mx, y + lh, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        return true;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (selecting) {                    // after a long press the finger drags the selection
            if (action == MotionEvent.ACTION_MOVE) {
                lastX = e.getX() + (handleDrag ? grabX : 0);
                lastY = e.getY() + (handleDrag ? grabY : 0);
                edge = term.alt ? 0 : lastY < lh ? 1 : lastY > getHeight() - lh ? -1 : 0;
                dragTo(lastX, lastY);
                removeCallbacks(autoScroll);
                if (edge != 0) postDelayed(autoScroll, 50);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                selecting = handleDrag = false;
                edge = 0;
                removeCallbacks(autoScroll);
                MotionEvent c = MotionEvent.obtain(e);
                c.setAction(MotionEvent.ACTION_CANCEL);
                gestures.onTouchEvent(c);   // it never saw the end of this touch
                c.recycle();
                showMenu();
            }
            return true;
        }
        if (action == MotionEvent.ACTION_DOWN) {
            if (grabHandle(e.getX(), e.getY())) return true;
            hideMenu();             // the selection stays while scrolling; a tap removes it
        }
        pinch.onTouchEvent(e);
        gestures.onTouchEvent(e);
        if (action == MotionEvent.ACTION_UP && selLo >= 0 && !selecting) showMenu();
        return true;
    }

    // ---- copy and paste ----

    private Term.Line lineAt(int i) {
        int h = term.history.size();
        return i < h ? term.history.get(i) : term.screen.get(i - h);
    }

    private long cellAt(float x, float y) {
        int row = Math.max(0, Math.min(term.rows - 1, (int) (y / lh)));
        int col = Math.max(0, Math.min(term.cols - 1, (int) ((x - pad()) / cw)));
        return (term.history.size() - back + row) * 4096L + col;
    }

    private boolean inWord(Term.Line l, int x) {
        return x < Math.min(term.cols, l.ch.length) && l.ch[x] > 32;
    }

    /** Long press: select the word under the finger (or just mark the spot), then drag to extend. */
    private void startSelection(float x, float y) {
        clearSelection();
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        selecting = true;
        lastX = x;
        lastY = y;
        long cell = cellAt(x, y);
        int line = (int) (cell / 4096), col = (int) (cell % 4096);
        Term.Line l = lineAt(line);
        anchorWord = inWord(l, col);
        int from = col, to = col;
        if (anchorWord) {
            while (from > 0 && inWord(l, from - 1)) from--;
            while (to + 1 < term.cols && inWord(l, to + 1)) to++;
        }
        anchorLo = line * 4096L + from;
        anchorHi = line * 4096L + to;
        if (anchorWord) {
            selLo = anchorLo;
            selHi = anchorHi;
        }
        invalidate();
    }

    private void dragTo(float x, float y) {
        long cell = cellAt(x, y);
        long lo = Math.min(cell, anchorLo), hi = Math.max(cell, anchorHi);
        if (!anchorWord && !handleDrag && lo == hi) {
            selLo = selHi = -1;
        } else {
            selLo = lo;
            selHi = hi;
        }
        invalidate();
    }

    private void hideMenu() {
        if (menu != null) {
            menu.dismiss();
            menu = null;
        }
    }

    void clearSelection() {
        selecting = handleDrag = false;
        selLo = selHi = -1;
        edge = 0;
        removeCallbacks(autoScroll);
        hideMenu();
        invalidate();
    }

    private String selectedText() {
        StringBuilder out = new StringBuilder();
        int lines = term.history.size() + term.screen.size();   // the screen may have changed since
        int first = Math.min(lines - 1, (int) (selLo / 4096)), last = Math.min(lines - 1, (int) (selHi / 4096));
        for (int i = first; i <= last; i++) {
            Term.Line l = lineAt(i);
            int end = Math.min(term.cols, l.ch.length) - 1;
            int from = i == first ? (int) (selLo % 4096) : 0;
            int to = i == last ? Math.min(end, (int) (selHi % 4096)) : end;
            StringBuilder row = new StringBuilder();
            for (int x = from; x <= to; x++) {
                boolean secret = hideIp && (l.at[x] & Term.HIDE) != 0;
                row.appendCodePoint(secret ? '•' : l.ch[x] <= 0 ? ' ' : l.ch[x]);
            }
            int n = row.length();
            while (!l.wrapped && n > 0 && row.charAt(n - 1) == ' ') n--;
            out.append(row, 0, n);
            if (i < last && !l.wrapped) out.append('\n');
        }
        return out.toString();
    }

    private void selectAll() {
        selLo = term.alt ? term.history.size() * 4096L : 0;
        selHi = (term.history.size() + term.screen.size() - 1) * 4096L + term.cols - 1;
        invalidate();
        showMenu();
    }

    private void paste() {
        ClipData clip = ((ClipboardManager) getContext().getSystemService(Context.CLIPBOARD_SERVICE)).getPrimaryClip();
        if (clip != null && clip.getItemCount() > 0) {
            CharSequence text = clip.getItemAt(0).coerceToText(getContext());
            paste(text.toString());
        }
    }

    private void paste(String text) {
        if (!term.bracketed && !term.alt && text.trim().indexOf('\n') >= 0) {
            android.widget.Toast.makeText(getContext(), "Lines joined: press Enter to run",
                    android.widget.Toast.LENGTH_SHORT).show();
        }
        String data = term.pasted(text);
        if (!data.isEmpty()) host.type(data);
    }

    private TextView action(String label, final Runnable run) {
        TextView t = new TextView(getContext());
        t.setText(label);
        t.setTextSize(15);
        t.setTextColor(0xFFF2EFFA);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        int h = Math.round(16 * getResources().getDisplayMetrics().density), v = h * 2 / 3;
        t.setPadding(h, v, h, v);
        t.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View x) { run.run(); }
        });
        return t;
    }

    /** The small bar above the finger: Copy (when something is selected), Paste, All. */
    private void showMenu() {
        if (menu != null) menu.dismiss();
        float d = getResources().getDisplayMetrics().density;
        LinearLayout row = new LinearLayout(getContext());
        row.setBackground(Glass.sheet(22 * d));
        if (selLo >= 0) {
            row.addView(action("Copy", new Runnable() {
                @Override public void run() {
                    Glass.copy(getContext(), selectedText());
                    clearSelection();
                }
            }));
        }
        row.addView(action("Paste", new Runnable() {
            @Override public void run() {
                clearSelection();
                paste();
            }
        }));
        row.addView(action("All", new Runnable() {
            @Override public void run() { selectAll(); }
        }));
        Theme.apply(row);
        row.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED);
        int w = row.getMeasuredWidth(), h = row.getMeasuredHeight();
        int[] at = new int[2];
        getLocationOnScreen(at);
        int x = Math.max(at[0], Math.min(at[0] + getWidth() - w, Math.round(at[0] + lastX - w / 2f)));
        int y = Math.max(at[1], Math.round(at[1] + lastY - h - 48 * d));
        menu = new PopupWindow(row, -2, -2);
        menu.showAtLocation(this, Gravity.NO_GRAVITY, x, y);
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        clearSelection();
    }

    void showKeyboard() {
        requestFocus();
        ((InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE)).showSoftInput(this, 0);
    }

    @Override public boolean onCheckIsTextEditor() {
        return true;
    }

    @Override public InputConnection onCreateInputConnection(EditorInfo info) {
        info.inputType = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        info.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN;
        return new BaseInputConnection(this, true) {
            private void flush() {
                if (getEditable().length() == 0) return;
                String s = getEditable().toString();
                getEditable().clear();
                // Several characters with a newline come from the keyboard's clipboard: that is a paste.
                if (s.length() > 1 && s.indexOf('\n') >= 0) paste(s);
                else host.type(s.replace('\n', '\r'));
            }
            @Override public boolean commitText(CharSequence s, int pos) {
                super.commitText(s, pos);
                flush();
                return true;
            }
            @Override public boolean finishComposingText() {
                super.finishComposingText();
                flush();
                return true;
            }
            @Override public boolean deleteSurroundingText(int before, int after) {
                for (int i = 0; i < before; i++) host.type("\u007f");
                return true;
            }
        };
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_BACK || KeyEvent.isModifierKey(code)) return super.onKeyDown(code, e);
        host.key(code, e);
        return true;
    }
}
