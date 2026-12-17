package com.justinelouise.krypton;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.opengl.*;
import android.os.*;
import android.provider.Settings;
import java.io.*;
import java.net.*;
import java.text.SimpleDateFormat;
import java.util.*;

/** The startup banner and system monitor printed at the top of each session. */
final class Dashboard {
    private static final int CYAN = 0xFF33E6F0, YELLOW = 0xFFFFFF66, PINK = 0xFFFF7EDB, GREY = 0xFFC0C0C0;
    private static final String[] LOGO = {
        "    __ __                      __",
        "   / //_/________  ______  / /_____  ____",
        "  / ,<  / ___/ / / / __ \\/ __/ __ \\/ __ \\",
        " / /| |/ /  / /_/ / /_/ / /_/ /_/ / / / /",
        "/_/ |_/_/   \\__, / .___/\\__/\\____/_/ /_/",
        "           /____/_/",
    };
    private static final int[] GRADIENT = {0xFF33FFF0, 0xFF29E0FF, 0xFF22B8FF, 0xFF5A9CFF, 0xFF9A80FF, 0xFFD966FF};
    private static final int[] DOTS = {0xFFFF3030, 0xFF50FA7B, 0xFFFFEE00, 0xFF1E90FF, 0xFFBD93F9, 0xFF00E5E5};
    private static String gpu;

    static void print(Context c, Term s, Distro d) {
        for (int i = 0; i < LOGO.length; i++) s.text(LOGO[i] + "\n", GRADIENT[i], true);
        s.text("\u001b[3mCreated by JustineLouise\u001b[23m\n\n", GREY, false);

        s.text("╭─[ ", CYAN, false);
        s.text("SYSTEM MONITOR", YELLOW, true);
        s.text(" ]\n│\n", CYAN, false);
        row(s, "DEVICE", device(c));
        row(s, "ANDROID", android());
        row(s, "KERNEL", "Linux " + String.valueOf(System.getProperty("os.version")).split("-")[0]);
        long min = SystemClock.elapsedRealtime() / 60000;
        row(s, "UPTIME", min / 1440 + "d " + min / 60 % 24 + "h " + min % 60 + "m");
        s.text("│\n", CYAN, false);
        row(s, "CPU", cpu());
        row(s, "GPU", gpu());
        row(s, "SHELL", d == null ? "Android sh" : d.name + (d.hasBash(c) ? " bash" : " sh"));
        row(s, d == null ? "APPS" : "PACKAGES", packages(c, d));
        s.text("│\n├─ ", CYAN, false);
        s.text("MEMORY\n", YELLOW, true);

        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        ((ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(m);
        bar(s, "│  ├─ ", "RAM", m.totalMem - m.availMem, m.totalMem);
        long total = meminfo("SwapTotal:");
        bar(s, "│  ╰─ ", "SWAP", total - meminfo("SwapFree:"), total);
        s.text("│\n", CYAN, false);
        StatFs fs = new StatFs(c.getFilesDir().getPath());
        bar(s, "├─ ", "STORAGE", fs.getTotalBytes() - fs.getAvailableBytes(), fs.getTotalBytes());
        s.text("├─ ", CYAN, false);
        field(s, "NETWORK", ip(), true);
        s.text("│\n╰─ ", CYAN, false);
        field(s, "BATTERY", battery(c));

        s.text("\n   ", CYAN, false);
        for (int color : DOTS) s.text("●● ", color, false);
        s.text("\n   " + new SimpleDateFormat("dd-MM-yyyy  HH:mm", Locale.US).format(new Date()) + "\n\n", GREY, false);
    }

    private static void row(Term s, String name, String value) {
        s.text("├─ ", CYAN, false);
        field(s, name, value);
    }

    private static void field(Term s, String name, String value) {
        field(s, name, value, false);
    }

    private static void field(Term s, String name, String value, boolean secret) {
        s.text(String.format("%-9s", name), PINK, true);
        s.text(": ", CYAN, false);
        if (secret) s.secret(value, GREY);
        else s.text(value, GREY, false);
        s.text("\n", GREY, false);
    }

    private static void bar(Term s, String tree, String name, long used, long total) {
        int pct = total > 0 ? (int) (used * 100 / total) : 0;
        int full = (pct + 5) / 10;
        s.text(tree, CYAN, false);
        // Nested entries are indented by 3, so their label is 3 narrower to keep colons aligned.
        s.text(String.format(tree.length() > 3 ? "%-6s" : "%-9s", name), PINK, true);
        s.text(": ", CYAN, false);
        s.text(String.format("%-5s", pct + "%"), GREY, false);
        for (int i = 0; i < 12; i++) {
            boolean on = i < (full * 12 + 5) / 10;
            s.text("━", !on ? 0xFF3A3152 : pct < 60 ? 0xFF5CE0A0 : pct < 85 ? 0xFFF5D76E : 0xFFFF6B81, false);
        }
        s.text("\n", GREY, false);
    }

    private static String device(Context c) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(   // e.g. "POCO F6" on Xiaomi
                Runtime.getRuntime().exec(new String[] {"getprop", "ro.product.marketname"}).getInputStream()))) {
            String market = r.readLine();
            if (market != null && !market.isEmpty()) return market;
        } catch (IOException ignored) {
        }
        String name = Settings.Global.getString(c.getContentResolver(), "device_name");
        return name != null ? name : Build.MANUFACTURER + " " + Build.MODEL;
    }

    private static String android() {
        int v = Build.VERSION.SDK_INT;
        String code = v == 34 ? " Upside Down Cake" : v == 35 ? " Vanilla Ice Cream" : v == 36 ? " Baklava" : "";
        String arch = Build.SUPPORTED_ABIS[0].equals("arm64-v8a") ? "ARM64" : Build.SUPPORTED_ABIS[0];
        return Build.VERSION.RELEASE + code + " (" + arch + ")";
    }

    private static String cpu() {
        try {   // SOC_MODEL exists from API 31; reflection keeps older android.jar builds working
            String soc = (String) Build.class.getField("SOC_MODEL").get(null);
            if (soc.equals("SM8635")) return "Snapdragon 8s Gen 3";
            if (soc.equals("SM8650")) return "Snapdragon 8 Gen 3";
            return soc;
        } catch (Exception e) {
            return Build.HARDWARE;
        }
    }

    /** The GPU name is only available from a GL context, so make a 1x1 off-screen one. */
    private static String gpu() {
        if (gpu != null) return gpu;
        EGLDisplay dp = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] v = new int[2], n = new int[1];
        EGL14.eglInitialize(dp, v, 0, v, 1);
        EGLConfig[] cfg = new EGLConfig[1];
        EGL14.eglChooseConfig(dp, new int[] {EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE}, 0, cfg, 0, 1, n, 0);
        if (n[0] == 0) return "unknown";
        EGLContext ctx = EGL14.eglCreateContext(dp, cfg[0], EGL14.EGL_NO_CONTEXT,
                new int[] {EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
        EGLSurface sf = EGL14.eglCreatePbufferSurface(dp, cfg[0],
                new int[] {EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE}, 0);
        EGL14.eglMakeCurrent(dp, sf, sf, ctx);
        String r = GLES20.glGetString(GLES20.GL_RENDERER);
        EGL14.eglMakeCurrent(dp, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
        EGL14.eglDestroySurface(dp, sf);
        EGL14.eglDestroyContext(dp, ctx);
        gpu = r == null ? "unknown" : r.replace("(TM) ", "");
        return gpu;
    }

    private static String packages(Context c, Distro d) {
        if (d == null) return String.valueOf(c.getPackageManager().getInstalledPackages(0).size());
        File pacman = new File(d.root(c), "var/lib/pacman/local");
        if (pacman.isDirectory()) return String.valueOf(Math.max(0, pacman.list().length - 1));   // minus ALPM_DB_VERSION
        File db = new File(d.root(c), "lib/apk/db/installed");
        String prefix = "P:";
        if (!db.exists()) {
            db = new File(d.root(c), "var/lib/dpkg/status");
            prefix = "Package: ";
        }
        int n = 0;
        try (BufferedReader r = new BufferedReader(new FileReader(db))) {
            String line;
            while ((line = r.readLine()) != null) if (line.startsWith(prefix)) n++;
        } catch (IOException e) {
            return "unknown";
        }
        return String.valueOf(n);
    }

    private static long meminfo(String key) {
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/meminfo"))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.startsWith(key)) return Long.parseLong(line.replaceAll("\\D", ""));
            }
        } catch (IOException ignored) {
        }
        return 0;
    }

    private static String ip() {
        try {
            for (NetworkInterface i : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!i.isUp() || i.isLoopback()) continue;
                for (InetAddress a : Collections.list(i.getInetAddresses())) {
                    if (a instanceof Inet4Address) return a.getHostAddress();
                }
            }
        } catch (SocketException ignored) {
        }
        return "offline";
    }

    private static String battery(Context c) {
        Intent i = c.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (i == null) return "unknown";
        int pct = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        boolean charging = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        return pct + "%   [" + (charging ? "CHARGING" : "DISCHARGING") + "]";
    }
}
