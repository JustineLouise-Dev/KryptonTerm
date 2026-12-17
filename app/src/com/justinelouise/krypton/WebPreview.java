package com.justinelouise.krypton;

import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.TreeSet;

/**
 * Previews a web server running on this phone. A distro shares the phone's network, so a server started
 * in the terminal is on 127.0.0.1. Ports that answer with HTTP are shown; anything else is not a website.
 */
final class WebPreview {
    private static final int TEXT = 0xFFF2EFFA, DIM = 0xFF8A82A3, ACCENT = 0xFFB38CFF;
    private static final int[] COMMON = {3000, 3001, 4000, 4200, 5000, 5173, 8000, 8080, 8081, 8888, 9000, 80};
    private static final long POLL_MS = 2500;

    private final MainActivity a;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final WebView web;
    private final TextView address;
    private final View idle;
    private ArrayList<Integer> found = new ArrayList<Integer>();
    private int port = -1;      // the server on screen; -1 = none
    private boolean visible, scanning;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!visible) return;
            if (port == -1) scan();
            handler.postDelayed(this, POLL_MS);
        }
    };

    WebPreview(MainActivity activity, FrameLayout host) {
        a = activity;
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);

        LinearLayout bar = new LinearLayout(a);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(6), dp(16), dp(8));
        address = label(14, TEXT);
        address.setTypeface(Typeface.MONOSPACE);
        address.setSingleLine();
        address.setPadding(dp(16), dp(9), dp(16), dp(9));
        address.setBackground(Glass.fill(dp(20)));
        address.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { next(); }
        });
        address.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                String url = web.getUrl();
                if (port != -1 && url != null) Glass.copy(a, url);
                return true;
            }
        });
        bar.addView(address, new LinearLayout.LayoutParams(0, -2, 1));
        TextView reload = label(18, ACCENT);
        reload.setText("↻");
        reload.setGravity(Gravity.CENTER);
        reload.setBackground(Glass.fill(dp(20)));
        reload.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (port != -1) web.reload();
                scan();
            }
        });
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(dp(44), dp(38));
        rp.setMarginStart(dp(8));
        bar.addView(reload, rp);
        root.addView(bar);

        web = new WebView(a);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.setWebViewClient(new WebViewClient());   // links stay inside the preview

        LinearLayout down = new LinearLayout(a);
        down.setOrientation(LinearLayout.VERTICAL);
        down.setGravity(Gravity.CENTER);
        ImageView globe = new ImageView(a);
        globe.setImageResource(R.drawable.ic_globe_off);
        globe.setColorFilter(DIM);
        down.addView(globe, new LinearLayout.LayoutParams(dp(88), dp(88)));
        TextView msg = label(17, DIM);
        msg.setText("webnya gak jalan jir");
        msg.setPadding(0, dp(12), 0, 0);
        down.addView(msg);
        idle = down;

        FrameLayout stage = new FrameLayout(a);
        stage.addView(web, new FrameLayout.LayoutParams(-1, -1));
        stage.addView(idle, new FrameLayout.LayoutParams(-1, -1));
        root.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));
        host.addView(root, new FrameLayout.LayoutParams(-1, -1));
        apply(new ArrayList<Integer>());
    }

    /** With a wallpaper, pages that set no background of their own let it show through. */
    void backdrop(boolean wallpaper) {
        web.setBackgroundColor(wallpaper ? 0 : 0xFFFFFFFF);
    }

    /** Scans while the tab is on screen: every few seconds, until a web server shows up. */
    void shown(boolean on) {
        if (on == visible) return;
        visible = on;
        handler.removeCallbacks(tick);
        if (on) {
            scan();
            handler.postDelayed(tick, POLL_MS);
        }
    }

    /** Goes back inside the page; false when there is nowhere to go back to. */
    boolean back() {
        if (port == -1 || !web.canGoBack()) return false;
        web.goBack();
        return true;
    }

    /** With more than one web server running, tapping the address switches to the next. */
    private void next() {
        if (found.size() < 2) return;
        port = found.get((found.indexOf(port) + 1) % found.size());
        open();
    }

    private void scan() {
        if (scanning) return;
        scanning = true;
        new Thread(new Runnable() {
            @Override public void run() {
                LinkedHashSet<Integer> candidates = new LinkedHashSet<Integer>();
                for (int p : COMMON) candidates.add(p);
                candidates.addAll(listening());
                final ArrayList<Integer> hits = new ArrayList<Integer>();
                for (int p : candidates) if (isWeb(p)) hits.add(p);
                handler.post(new Runnable() {
                    @Override public void run() {
                        scanning = false;
                        apply(hits);
                    }
                });
            }
        }, "krypton-web").start();
    }

    private void apply(ArrayList<Integer> hits) {
        found = hits;
        if (hits.isEmpty()) {
            if (port != -1) web.loadUrl("about:blank");
            port = -1;
            address.setText("localhost");
            idle.setVisibility(View.VISIBLE);
            web.setVisibility(View.INVISIBLE);
            return;
        }
        boolean fresh = !hits.contains(port);
        if (fresh) port = hits.get(0);
        if (fresh) open();
        else address.setText(label());
    }

    private void open() {
        address.setText(label());
        idle.setVisibility(View.GONE);
        web.setVisibility(View.VISIBLE);
        web.loadUrl("http://127.0.0.1:" + port + "/");
    }

    private String label() {
        return "localhost:" + port + (found.size() > 1 ? "  ⇄" : "");
    }

    /** Ports something is listening on, when Android lets us read them. Empty otherwise. */
    private static TreeSet<Integer> listening() {
        TreeSet<Integer> ports = new TreeSet<Integer>();
        for (String f : new String[] {"/proc/net/tcp", "/proc/net/tcp6"}) {
            try (BufferedReader r = new BufferedReader(new FileReader(f))) {
                r.readLine();
                String line;
                while ((line = r.readLine()) != null) {
                    String[] c = line.trim().split("\\s+");
                    if (c.length > 3 && c[3].equals("0A")) {
                        ports.add(Integer.parseInt(c[1].substring(c[1].indexOf(':') + 1), 16));
                    }
                }
            } catch (IOException | NumberFormatException ignored) {
            }
        }
        return ports;
    }

    /** True when the port answers a plain GET with an HTTP response. */
    private static boolean isWeb(int port) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", port), 300);
            s.setSoTimeout(700);
            OutputStream o = s.getOutputStream();
            o.write("GET / HTTP/1.0\r\nHost: localhost\r\n\r\n".getBytes("US-ASCII"));
            o.flush();
            InputStream in = s.getInputStream();
            byte[] b = new byte[5];
            int n = 0, r;
            while (n < 5 && (r = in.read(b, n, 5 - n)) > 0) n += r;
            return n == 5 && new String(b, "US-ASCII").equals("HTTP/");
        } catch (IOException e) {
            return false;
        }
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
}
