package com.justinelouise.krypton;

import java.util.*;

/** A small xterm emulator: enough for shells, nano, vim, less and htop. Pure Java. */
final class Term {
    static final int BOLD = 1, ITALIC = 2, UNDER = 4, INVERSE = 8, HIDE = 16, DEF = 0;

    static final class Line {
        int[] ch = new int[0], fg = ch, bg = ch, at = ch;
        boolean wrapped;            // the text continues on the next line
        void fit(int n) {
            if (ch.length >= n) return;
            ch = Arrays.copyOf(ch, n);
            fg = Arrays.copyOf(fg, n);
            bg = Arrays.copyOf(bg, n);
            at = Arrays.copyOf(at, n);
        }
    }

    private static final int[] PALETTE = {
        0xFF5C5575, 0xFFFF6B81, 0xFF5CE0A0, 0xFFF5D76E, 0xFF7AA2FF, 0xFFD58BFF, 0xFF5FE3F2, 0xFFE8E3F5,
        0xFF8A82A3, 0xFFFF8FA0, 0xFF86F0B8, 0xFFFFE58F, 0xFF9DBBFF, 0xFFE7B0FF, 0xFF8AF0FA, 0xFFFFFFFF};

    int rows, cols, cx, cy;
    boolean cursorOn = true, appCursor, alt, bracketed;
    final ArrayList<Line> history = new ArrayList<Line>();
    ArrayList<Line> screen = new ArrayList<Line>();
    private ArrayList<Line> main;
    private int top, bottom, fg, bg, attr, sx, sy, state, high;
    private boolean wrap, graphics;
    private final StringBuilder seq = new StringBuilder();
    String reply = "";             // answers to terminal queries, to be sent to the process

    Term(int rows, int cols) {
        this.rows = rows;
        this.cols = cols;
        bottom = rows - 1;
        for (int i = 0; i < rows; i++) screen.add(line());
    }

    private Line line() {
        Line l = new Line();
        l.fit(cols);
        return l;
    }

    void resize(int r, int c) {
        cols = c;
        for (Line l : screen) l.fit(c);
        while (screen.size() > r) {
            if (cy < screen.size() - 1) screen.remove(screen.size() - 1);
            else {
                Line l = screen.remove(0);
                if (!alt) history.add(l);
                cy--;
            }
        }
        while (screen.size() < r) {
            if (!alt && !history.isEmpty()) {
                screen.add(0, history.remove(history.size() - 1));
                screen.get(0).fit(c);
                cy++;
            } else screen.add(line());
        }
        rows = r;
        top = 0;
        bottom = r - 1;
        cx = Math.min(cx, c - 1);
        cy = Math.max(0, Math.min(cy, r - 1));
    }

    /** Local (not from the process) coloured text, such as the dashboard. */
    void text(String s, int color, boolean bold) {
        fg = color;
        attr = bold ? BOLD : 0;
        feed(s.replace("\n", "\r\n"));
        fg = DEF;
        attr = 0;
    }

    /** Local text marked private: TermView can blur it instead of drawing it. */
    void secret(String s, int color) {
        fg = color;
        attr = HIDE;
        feed(s);
        fg = DEF;
        attr = 0;
    }

    void clear() {
        history.clear();
        feed("\u001b[H\u001b[2J");
    }

    void feed(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (state == 3) {                       // OSC: skip up to BEL or ESC \
                if (c == 7) state = 0;
                else if (c == 27) state = 1;
            } else if (c == 27) {
                state = 1;
            } else if (c < 32) {
                control(c);
            } else if (state == 1) {
                escape(c);
            } else if (state == 4) {                // charset selection
                graphics = c == '0';
                state = 0;
            } else if (state == 2) {
                if (c >= 0x40) {
                    state = 0;
                    csi(c);
                } else if (seq.length() < 64) seq.append(c);
            } else if (Character.isHighSurrogate(c)) {
                high = c;
            } else {
                print(Character.isLowSurrogate(c) ? Character.toCodePoint((char) high, c) : c);
            }
        }
    }

    /**
     * What to send for pasted text, so that nothing runs before the user presses Enter. A shell that asked for
     * bracketed paste gets the text as is; other shells run every newline, so there the lines are joined.
     */
    String pasted(String s) {
        s = s.replace("\r\n", "\n").replace('\r', '\n')
                .replaceAll("[\\x00-\\x08\\x0B-\\x1F\\x7F-\\x9F]", "")   // no escapes: they could end the bracket
                .replaceAll("\n+$", "");
        if (s.isEmpty()) return s;
        if (bracketed) return "\u001b[200~" + s.replace('\n', '\r') + "\u001b[201~";
        if (alt) return s.replace('\n', '\r');
        return s.replace("\\\n", "")
                .replaceAll("(&&|\\||;|\\bdo|\\bthen|\\belse)[ \t]*\n\\s*", "$1 ")
                .replaceAll("\\s*\n\\s*", "; ");
    }

    private void control(char c) {
        if (c == '\r') cx = 0;
        else if (c == '\n' || c == 11 || c == 12) down();
        else if (c == '\b') cx = Math.max(0, cx - 1);
        else if (c == '\t') cx = Math.min(cols - 1, (cx / 8 + 1) * 8);
        else return;
        wrap = false;
    }

    private void escape(char c) {
        state = 0;
        if (c == '[') {
            state = 2;
            seq.setLength(0);
        } else if (c == ']') state = 3;
        else if (c == '(') state = 4;
        else if (c == ')') state = 5;
        else if (c == '7') { sx = cx; sy = cy; }
        else if (c == '8') move(sy, sx);
        else if (c == 'D') down();
        else if (c == 'E') { cx = 0; down(); }
        else if (c == 'M') {
            if (cy == top) scroll(top, -1);
            else cy = Math.max(0, cy - 1);
        }
    }

    private void print(int c) {
        if (state == 5) { state = 0; return; }
        if (graphics && c >= 'j' && c <= 'x') c = "┘┐┌└┼⎺⎻─⎼⎽├┤┴┬│".charAt(c - 'j');
        if (wrap) {
            screen.get(cy).wrapped = true;
            cx = 0;
            down();
            wrap = false;
        }
        Line l = screen.get(cy);
        l.ch[cx] = c;
        l.fg[cx] = fg;
        l.bg[cx] = bg;
        l.at[cx] = attr;
        if (cx == cols - 1) wrap = true;
        else cx++;
    }

    private void down() {
        if (cy == bottom) scroll(top, 1);
        else if (cy < rows - 1) cy++;
    }

    /** Scrolls [from, bottom] by n lines; positive moves text up. */
    private void scroll(int from, int n) {
        for (int i = 0; i < Math.min(Math.abs(n), rows); i++) {
            if (n > 0) {
                Line l = screen.remove(from);
                if (from == 0 && !alt) {
                    history.add(l);
                    if (history.size() > 2000) history.remove(0);
                }
                screen.add(bottom, line());
            } else {
                screen.remove(bottom);
                screen.add(from, line());
            }
        }
    }

    private void move(int r, int c) {
        cy = Math.max(0, Math.min(rows - 1, r));
        cx = Math.max(0, Math.min(cols - 1, c));
        wrap = false;
    }

    private void erase(int row, int a, int b) {
        Line l = screen.get(row);
        if (b >= cols) l.wrapped = false;
        for (int i = a; i < Math.min(b, cols); i++) {
            l.ch[i] = 0;
            l.fg[i] = 0;
            l.at[i] = 0;
            l.bg[i] = bg;
        }
    }

    private void csi(char f) {
        boolean priv = seq.length() > 0 && seq.charAt(0) == '?';
        if (seq.length() > 0 && (seq.charAt(0) == '>' || seq.charAt(0) == '=')) return;
        String[] parts = seq.substring(priv ? 1 : 0).split(";", -1);
        int[] v = new int[parts.length];
        for (int i = 0; i < v.length; i++) {
            try {
                v[i] = Integer.parseInt(parts[i]);
            } catch (NumberFormatException ignored) {
            }
        }
        int p = v[0], n = Math.max(1, p), q = v.length > 1 ? v[1] : 0;
        if (f == 'm') sgr(v);
        else if (f == 'H' || f == 'f') move(n - 1, q - 1);
        else if (f == 'A') move(cy - n, cx);
        else if (f == 'B') move(cy + n, cx);
        else if (f == 'C') move(cy, cx + n);
        else if (f == 'D') move(cy, cx - n);
        else if (f == 'E') move(cy + n, 0);
        else if (f == 'F') move(cy - n, 0);
        else if (f == 'G' || f == '`') move(cy, n - 1);
        else if (f == 'd') move(n - 1, cx);
        else if (f == 'J') {
            if (p == 0) erase(cy, cx, cols);
            if (p == 1) erase(cy, 0, cx + 1);
            for (int r = 0; r < rows; r++)
                if (p >= 2 || (p == 0 && r > cy) || (p == 1 && r < cy)) erase(r, 0, cols);
            if (p == 3) history.clear();
        } else if (f == 'K') erase(cy, p == 0 ? cx : 0, p == 1 ? cx + 1 : cols);
        else if (f == 'X') erase(cy, cx, cx + n);
        else if (f == '@' || f == 'P') shift(Math.min(n, cols - cx), f == '@');
        else if ((f == 'L' || f == 'M') && cy >= top && cy <= bottom) scroll(cy, f == 'L' ? -n : n);
        else if (f == 'S') scroll(top, n);
        else if (f == 'T') scroll(top, -n);
        else if (f == 'r') {
            top = Math.max(0, n - 1);
            bottom = q == 0 ? rows - 1 : Math.min(rows, q) - 1;
            if (top >= bottom) { top = 0; bottom = rows - 1; }
            move(0, 0);
        } else if (f == 's') { sx = cx; sy = cy; }
        else if (f == 'u') move(sy, sx);
        else if (f == 'n' && p == 6) reply += "\u001b[" + (cy + 1) + ";" + (cx + 1) + "R";
        else if (f == 'c') reply += "\u001b[?1;2c";
        else if ((f == 'h' || f == 'l') && priv) {
            for (int m : v) mode(m, f == 'h');
        }
    }

    private void shift(int n, boolean insert) {
        Line l = screen.get(cy);
        int from = insert ? cx : cx + n, to = insert ? cx + n : cx, len = cols - cx - n;
        System.arraycopy(l.ch, from, l.ch, to, len);
        System.arraycopy(l.fg, from, l.fg, to, len);
        System.arraycopy(l.bg, from, l.bg, to, len);
        System.arraycopy(l.at, from, l.at, to, len);
        erase(cy, insert ? cx : cols - n, insert ? cx + n : cols);
    }

    private void mode(int m, boolean on) {
        if (m == 1) appCursor = on;
        else if (m == 25) cursorOn = on;
        else if (m == 2004) bracketed = on;
        else if ((m == 1049 || m == 1047 || m == 47) && on != alt) {
            alt = on;
            if (on) {
                sx = cx;
                sy = cy;
                main = screen;
                screen = new ArrayList<Line>();
                for (int i = 0; i < rows; i++) screen.add(line());
            } else {
                screen = main;
                int r = rows, c = cols;
                rows = screen.size();
                cy = 0;
                alt = false;
                resize(r, c);
                move(sy, sx);
            }
            top = 0;
            bottom = rows - 1;
        }
    }

    private void sgr(int[] v) {
        for (int i = 0; i < v.length; i++) {
            int n = v[i];
            if (n == 0) fg = bg = attr = 0;
            else if (n == 1) attr |= BOLD;
            else if (n == 3) attr |= ITALIC;
            else if (n == 4) attr |= UNDER;
            else if (n == 7) attr |= INVERSE;
            else if (n == 22) attr &= ~BOLD;
            else if (n == 23) attr &= ~ITALIC;
            else if (n == 24) attr &= ~UNDER;
            else if (n == 27) attr &= ~INVERSE;
            else if (n >= 30 && n <= 37) fg = PALETTE[n - 30];
            else if (n >= 40 && n <= 47) bg = PALETTE[n - 40];
            else if (n >= 90 && n <= 97) fg = PALETTE[n - 82];
            else if (n >= 100 && n <= 107) bg = PALETTE[n - 92];
            else if (n == 39) fg = 0;
            else if (n == 49) bg = 0;
            else if (n == 38 || n == 48) {
                int c = 0;
                if (i + 2 < v.length && v[i + 1] == 5) c = xterm(v[i += 2] & 255);
                else if (i + 4 < v.length && v[i + 1] == 2) {
                    c = 0xFF000000 | (v[i + 2] & 255) << 16 | (v[i + 3] & 255) << 8 | (v[i + 4] & 255);
                    i += 4;
                }
                if (n == 38) fg = c;
                else bg = c;
            }
        }
    }

    private static int xterm(int n) {
        if (n < 16) return PALETTE[n];
        if (n >= 232) return 0xFF000000 | (8 + 10 * (n - 232)) * 0x010101;
        n -= 16;
        int r = n / 36, g = n / 6 % 6, b = n % 6;
        return 0xFF000000 | (r == 0 ? 0 : 55 + r * 40) << 16 | (g == 0 ? 0 : 55 + g * 40) << 8 | (b == 0 ? 0 : 55 + b * 40);
    }
}
