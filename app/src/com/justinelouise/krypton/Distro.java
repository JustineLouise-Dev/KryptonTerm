package com.justinelouise.krypton;

import android.content.Context;
import android.os.Environment;
import android.system.ErrnoException;
import android.system.Os;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Map;

/** A minimal Linux rootfs in the app's private storage, entered with proot (no root needed). */
final class Distro {

    interface Progress {
        void log(String text);
    }

    private static final String ALPINE =
            "https://dl-cdn.alpinelinux.org/alpine/v3.25/releases/aarch64/alpine-minirootfs-3.25.0-aarch64.tar.gz";
    private static final String UBUNTU = "https://cdimage.ubuntu.com/ubuntu-base/releases/";
    private static final String KALI = "https://kali.download/nethunter-images/current/rootfs/kali-nethunter-rootfs-";

    private static final Distro[] BUILTIN = {
        new Distro("alpine", "alpine", "Alpine 3.25", "~4 MB, apk", ALPINE, ALPINE + ".sha256"),
        new Distro("debian", "debian13", "Debian 13 slim", "~30 MB, apt",
                "https://github.com/debuerreotype/docker-debian-artifacts/raw/dist-arm64v8/trixie/slim/oci/blobs/rootfs.tar.gz",
                null),   // no checksum file published next to it: HTTPS only
        new Distro("ubuntu", "ubuntu24", "Ubuntu 24.04", "~29 MB, apt",
                UBUNTU + "24.04/release/ubuntu-base-24.04.5-base-arm64.tar.gz", UBUNTU + "24.04/release/SHA256SUMS"),
        new Distro("ubuntu22", "ubuntu22", "Ubuntu 22.04", "~26 MB, apt",
                UBUNTU + "22.04/release/ubuntu-base-22.04.5-base-arm64.tar.gz", UBUNTU + "22.04/release/SHA256SUMS"),
        new Distro("nethunter-nano", "nethunter-nano", "Kali NetHunter Nano", "Kali base, apt",
                KALI + "nano-arm64.tar.xz", null).nested("kali-arm64"),
        new Distro("nethunter-minimal", "nethunter-minimal", "Kali NetHunter Minimal", "Kali with common tools, apt",
                KALI + "minimal-arm64.tar.xz", null).nested("kali-arm64"),
        new Distro("nethunter-full", "nethunter-full", "Kali NetHunter Full", "Kali with the full tool set, large, apt",
                KALI + "full-arm64.tar.xz", null).nested("kali-arm64"),
        new Distro("arch", "arch", "Arch Linux ARM", "pacman, plain HTTP",
                "http://os.archlinuxarm.org/os/ArchLinuxARM-aarch64-latest.tar.gz", null),
        new Distro("opensuse", "opensuse15", "openSUSE Leap 15.6", "zypper",
                "https://download.opensuse.org/ports/aarch64/distribution/leap/15.6/appliances/opensuse-leap-dnf-image.aarch64-lxc-dnf.tar.xz",
                null),
    };

    static java.util.List<Distro> all(Context c) {
        java.util.List<Distro> list = new java.util.ArrayList<Distro>(java.util.Arrays.asList(BUILTIN));
        for (Map.Entry<String, ?> e : prefs(c).getAll().entrySet()) {
            String[] v = String.valueOf(e.getValue()).split("\t");
            if (v.length == 2) list.add(new Distro(e.getKey(), hostOf(v[0]), v[0], "Custom", v[1], null));
        }
        return list;
    }

    private static android.content.SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("custom_distros", Context.MODE_PRIVATE);
    }

    /** Returns an error message, or null when the distro was added. */
    static String addCustom(Context c, String name, String url) {
        name = name.trim();
        url = url.trim();
        if (name.isEmpty() || name.indexOf('\t') >= 0) return "Enter a name";
        if (!url.startsWith("https://") || !(url.endsWith(".tar.gz") || url.endsWith(".tar.xz"))) {
            return "Use an https:// link to a .tar.gz or .tar.xz";
        }
        prefs(c).edit().putString("custom-" + System.currentTimeMillis(), name + "\t" + url).apply();
        return null;
    }

    static void removeCustom(Context c, Distro d) {
        prefs(c).edit().remove(d.id).apply();
    }

    boolean custom() {
        return id.startsWith("custom-");
    }

    /** The logo of a machine; null = the Android shell. */
    static int icon(Distro d) {
        if (d == null) return R.drawable.ic_distro_android;
        if (d.id.startsWith("ubuntu")) return R.drawable.ic_distro_ubuntu;
        if (d.id.startsWith("nethunter")) return R.drawable.ic_distro_kali;
        if (d.id.equals("debian")) return R.drawable.ic_distro_debian;
        if (d.id.equals("alpine")) return R.drawable.ic_distro_alpine;
        if (d.id.equals("arch")) return R.drawable.ic_distro_arch;
        if (d.id.equals("opensuse")) return R.drawable.ic_distro_opensuse;
        return R.drawable.ic_distro_linux;
    }

    /** The name shown in the prompt: krypton@host. */
    private static String hostOf(String name) {
        String h = name.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        return h.isEmpty() ? "custom" : h;
    }

    void delete(Context c) throws Exception {
        doneFlag(c).delete();
        exec(new ProcessBuilder("/system/bin/rm", "-rf", base(c).getPath()), new Progress() {
            @Override public void log(String text) { }
        });
    }

    final String id, host, name, info;
    private final String url, sumUrl;
    private String top;   // folder inside the archive that holds the rootfs, if it is not at the top

    private Distro(String id, String host, String name, String info, String url, String sumUrl) {
        this.id = id;
        this.host = host;
        this.name = name;
        this.info = info;
        this.url = url;
        this.sumUrl = sumUrl;
    }

    private Distro nested(String folder) {
        top = folder;
        return this;
    }

    private File base(Context c) {
        return new File(c.getFilesDir(), "distros/" + id);
    }

    File root(Context c) {
        return top == null ? base(c) : new File(base(c), top);
    }

    private File doneFlag(Context c) {
        return new File(c.getFilesDir(), "distros/" + id + ".ok");
    }

    boolean installed(Context c) {
        return doneFlag(c).exists();
    }

    /** Blocking; call off the UI thread. */
    void install(Context c, Progress p) throws Exception {
        File base = base(c);
        boolean xz = url.endsWith(".xz");
        File archive = new File(c.getCacheDir(), id + (xz ? ".tar.xz" : ".tar.gz"));
        // rm, not a Java delete: it never follows the symlinks inside a rootfs.
        exec(new ProcessBuilder("/system/bin/rm", "-rf", base.getPath()), p);
        if (!base.mkdirs()) throw new IOException("cannot create " + base);
        try {
            download(archive, p);
            p.log("Extracting...\n");
            // Extracted in place: proot's hard-link emulation stores absolute paths.
            java.util.List<String> args = new java.util.ArrayList<String>(java.util.Arrays.asList(
                    "--link2symlink", "/system/bin/tar", xz ? "-xof" : "-xzof", xz ? "-" : archive.getPath(),
                    "-C", base.getPath(), "--exclude=dev/*", "--exclude=./dev/*"));
            if (top != null) args.add("--exclude=" + top + "/dev/*");
            InputStream feed = xz ? new Xz(new BufferedInputStream(new FileInputStream(archive), 65536)) : null;
            int code;
            try {
                code = run(proot(c, args.toArray(new String[0])), feed, p);
            } finally {
                if (feed != null) feed.close();
            }
            File root = root(c);
            if (!new File(root, "etc").isDirectory()) throw new IOException("unexpected layout in the archive");
            // The Kali archives hold device nodes and links that tar cannot create here; the installers ignore them.
            if (code != 0 && top == null) throw new IOException("command failed, exit " + code);
            configure(root);
            if (!doneFlag(c).createNewFile()) throw new IOException("cannot mark as installed");
        } finally {
            archive.delete();
        }
    }

    /** The interactive shell inside the rootfs, starting in guest directory cwd. */
    ProcessBuilder shell(Context c, String cwd) throws IOException {
        if (hasBash(c)) return enter(c, cwd, "ENV=/root/.kryptonrc", "SHELL=/bin/bash",
                "/bin/bash", "--rcfile", "/root/.kryptonrc", "-i");
        return enter(c, cwd, "ENV=/root/.kryptonrc", "/bin/sh", "-i");
    }

    /** bash has line editing and history (arrow keys); dash, the sh of Debian and Ubuntu, has neither. */
    boolean hasBash(Context c) {
        return new File(root(c), "usr/bin/bash").exists() || new File(root(c), "bin/bash").exists();
    }

    /** Runs argv inside the rootfs. Unlike shell(), stderr is not merged into stdout. */
    ProcessBuilder command(Context c, String cwd, String... argv) throws IOException {
        return enter(c, cwd, argv).redirectErrorStream(false);
    }

    /** Where a file is seen from inside the rootfs: its own path, /sdcard/..., or else /root/name. */
    String guestPath(Context c, File f) {
        String root = root(c).getPath(), sd = Environment.getExternalStorageDirectory().getPath(), p = f.getPath();
        if (p.startsWith(root + "/")) return p.substring(root.length());
        if (p.startsWith(sd + "/")) return "/sdcard" + p.substring(sd.length());
        return "/root/" + f.getName();
    }

    private ProcessBuilder enter(Context c, String cwd, String... tail) throws IOException {
        java.util.List<String> args = new java.util.ArrayList<String>(java.util.Arrays.asList(
                "--kill-on-exit", "--link2symlink", "-L", "-0",
                "-r", root(c).getPath(), "-b", "/dev", "-b", "/proc", "-b", "/sys",
                "-b", "/dev/urandom:/dev/random", "-w", cwd));
        File sdcard = Environment.getExternalStorageDirectory();
        if (sdcard.exists()) {   // so that cd /sdcard works inside the distro too
            args.add("-b");
            args.add(sdcard.getPath() + ":/sdcard");
        }
        args.addAll(java.util.Arrays.asList(
                "/usr/bin/env", "-i", "HOME=/root", "TMPDIR=/tmp", "TERM=xterm-256color",
                "LANG=C.UTF-8", "DEBIAN_FRONTEND=noninteractive",
                "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"));
        args.addAll(java.util.Arrays.asList(tail));
        return proot(c, args.toArray(new String[0]));
    }

    /** proot and its libraries ship in the APK as lib*.so so Android unpacks them as executables. */
    private static ProcessBuilder proot(Context c, String... args) throws IOException {
        String bin = c.getApplicationInfo().nativeLibraryDir;
        File libs = new File(c.getFilesDir(), "lib");
        File tmp = new File(c.getFilesDir(), "tmp");
        libs.mkdirs();
        tmp.mkdirs();
        if (!new File(bin, "libproot.so").exists()) throw new IOException("proot missing from this APK");
        File talloc = new File(libs, "libtalloc.so.2");   // Android only unpacks names ending in .so
        talloc.delete();
        try {
            Os.symlink(bin + "/libtalloc.so", talloc.getPath());
        } catch (ErrnoException e) {
            throw new IOException("cannot link libtalloc: " + e.getMessage());
        }
        String[] cmd = new String[args.length + 1];
        cmd[0] = bin + "/libproot.so";
        System.arraycopy(args, 0, cmd, 1, args.length);
        ProcessBuilder pb = new ProcessBuilder(cmd);
        Map<String, String> env = pb.environment();
        env.remove("LD_PRELOAD");
        env.put("LD_LIBRARY_PATH", libs.getPath() + ":" + bin);
        env.put("PROOT_LOADER", bin + "/libproot-loader.so");
        env.put("PROOT_TMP_DIR", tmp.getPath());
        pb.redirectErrorStream(true);
        return pb;
    }

    private static void exec(ProcessBuilder pb, Progress p) throws Exception {
        int code = run(pb, null, p);
        if (code != 0) throw new IOException("command failed, exit " + code);
    }

    /** Runs pb, logging its first lines, with feed (if any) piped into its input. Returns the exit code. */
    private static int run(ProcessBuilder pb, final InputStream feed, Progress p) throws Exception {
        final Process proc = pb.redirectErrorStream(true).start();
        final IOException[] bad = new IOException[1];
        Thread pump = null;
        if (feed != null) {
            pump = new Thread(new Runnable() {
                @Override public void run() {
                    byte[] buf = new byte[65536];
                    try (OutputStream o = proc.getOutputStream()) {
                        while (true) {
                            int n;
                            try {
                                n = feed.read(buf);
                            } catch (IOException e) {   // the archive itself is damaged
                                bad[0] = e;
                                proc.destroy();
                                return;
                            }
                            if (n < 0) return;
                            o.write(buf, 0, n);
                        }
                    } catch (IOException ignored) {     // tar stopped reading: its exit code tells why
                    }
                }
            }, "krypton-feed");
            pump.start();
        }
        BufferedReader r = new BufferedReader(new InputStreamReader(proc.getInputStream(), "UTF-8"));
        String line;
        int shown = 0;
        while ((line = r.readLine()) != null) {
            if (shown++ < 20) p.log(line + "\n");
        }
        int code = proc.waitFor();
        if (pump != null) pump.join();
        if (bad[0] != null) throw bad[0];
        return code;
    }

    private static InputStream open(String url) throws IOException {
        boolean plain = url.startsWith("http://");   // only a link that was plain http to begin with may stay plain
        for (int hops = 0; hops < 5; hops++) {
            HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
            h.setInstanceFollowRedirects(false);
            h.setConnectTimeout(20000);
            h.setReadTimeout(30000);
            int code = h.getResponseCode();
            if (code == 200) return h.getInputStream();
            String to = h.getHeaderField("Location");
            if (code / 100 != 3 || to == null) throw new IOException("HTTP " + code + " " + url);
            url = new URL(new URL(url), to).toString();
            if (!plain && !url.startsWith("https://")) throw new IOException("redirect to plain http: " + url);
        }
        throw new IOException("too many redirects: " + url);
    }

    private void download(File out, Progress p) throws IOException, GeneralSecurityException {
        p.log("Downloading " + name + " (" + info + ")\n");
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        byte[] buf = new byte[65536];
        long total = 0, next = 0;
        try (InputStream in = open(url); OutputStream os = new FileOutputStream(out)) {
            int n;
            while ((n = in.read(buf)) != -1) {
                os.write(buf, 0, n);
                sha.update(buf, 0, n);
                total += n;
                if (total >= next) {
                    p.log("  " + (total >> 20) + " MB\n");
                    next += 4 << 20;
                }
            }
        }
        if (sumUrl == null) return;
        StringBuilder hex = new StringBuilder();
        for (byte b : sha.digest()) hex.append(String.format("%02x", b & 0xff));
        String file = url.substring(url.lastIndexOf('/') + 1);
        try (BufferedReader r = new BufferedReader(new InputStreamReader(open(sumUrl), "UTF-8"))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (line.endsWith(file) && line.startsWith(hex.toString())) return;
            }
        }
        throw new IOException("checksum mismatch");
    }

    /** DNS, and apt settings for a terminal without stdin that should stay small. */
    private static void configure(File root) throws IOException {
        new File(root, "root").mkdirs();
        new File(root, "tmp").mkdirs();
        write(new File(root, "etc/resolv.conf"), "nameserver 1.1.1.1\nnameserver 8.8.8.8\n");
        write(new File(root, "etc/hosts"), "127.0.0.1 localhost\n::1 localhost\n");
        File apt = new File(root, "etc/apt/apt.conf.d");
        if (apt.isDirectory()) {
            write(new File(apt, "99krypton"), "APT::Sandbox::User \"root\";\n"
                    + "APT::Get::Assume-Yes \"true\";\nAPT::Install-Recommends \"false\";\n");
        }
    }

    private static void write(File f, String text) throws IOException {
        f.delete();   // may be a symlink pointing outside the rootfs
        try (OutputStream os = new FileOutputStream(f)) {
            os.write(text.getBytes("UTF-8"));
        }
    }
}
