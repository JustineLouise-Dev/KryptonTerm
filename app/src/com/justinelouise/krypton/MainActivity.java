package com.justinelouise.krypton;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import java.io.*;
import java.util.*;

public class MainActivity extends Activity {

    private static final int RED = 0xFFFF6B81, DIM = 0xFF8A82A3;
    private static final String[] KEYS = {"ESC", "CTRL", "ALT", "TAB", "↑", "↓", "←", "→", "HOME", "END", "PGUP", "PGDN", "/", "-", "|", "~"};

    /** One terminal session: its own screen and process. */
    static final class Tab {
        int id;
        TermView view;                 // rebuilt for each activity
        final Term term = new Term(24, 80);
        boolean typed;                 // the user has sent input to this shell
        Pty pty;
        Distro distro;                 // null = the plain Android shell
        boolean ready, installing;

        String title() {
            return "Session " + id + " · " + (distro == null ? "Android shell" : distro.name);
        }
    }

    // Static: sessions outlive the activity, and the Keep service keeps the process alive.
    static final List<Tab> tabs = new ArrayList<Tab>();
    private static MainActivity current;
    static Tab tab;                           // the session on screen
    private final Handler handler = new Handler(Looper.getMainLooper());
    private FrameLayout termHost;
    private Pages pages;
    Wallpaper wallpaper;
    static final int PICK_PHOTO = 10, PICK_VIDEO = 11;
    static final int TERMINAL = 0, FILES = 1, EDITOR = 2, WEB = 3;
    private FileManager files;
    private CodeEditor editor;
    private WebPreview web;
    private FrameLayout filesHost, editorHost, webHost;
    private View nav, navHandle, navFiles, navEdit, navWeb, keysBar;
    private int shown = TERMINAL, previous = TERMINAL;
    private TextView ctrlKey, altKey;
    private File home, tmp;
    private static boolean installing;
    private boolean ctrlArmed, altArmed, dockHidden;
    private float swipeY;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_main);
        Theme.hue = getSharedPreferences("ui", 0).getInt("theme_hue", Theme.BASE);
        wallpaper = new Wallpaper(this);
        ((ViewGroup) findViewById(R.id.content).getParent()).addView(wallpaper, 0, new FrameLayout.LayoutParams(-1, -1));
        final View decor = getWindow().getDecorView();   // new views get the theme as they are laid out
        decor.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override public void onGlobalLayout() { Theme.apply(decor); }
        });
        home = new File(getFilesDir(), "home");
        tmp = new File(getFilesDir(), "tmp");
        home.mkdirs();
        tmp.mkdirs();
        termHost = (FrameLayout) findViewById(R.id.term);
        pages = new Pages(this, (FrameLayout) findViewById(R.id.pages));
        findViewById(R.id.btnMenu).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                        .hideSoftInputFromWindow(v.getWindowToken(), 0);
                if (tab != null) tab.view.clearSelection();
                pages.menu();
            }
        });
        filesHost = (FrameLayout) findViewById(R.id.files);
        keysBar = findViewById(R.id.keysBar);
        nav = findViewById(R.id.nav);
        navHandle = findViewById(R.id.navHandle);
        navFiles = findViewById(R.id.navFiles);
        navEdit = findViewById(R.id.navEdit);
        navWeb = findViewById(R.id.navWeb);
        editorHost = (FrameLayout) findViewById(R.id.editor);
        webHost = (FrameLayout) findViewById(R.id.web);
        dock(navFiles, FILES);
        dock(navEdit, EDITOR);
        dock(navWeb, WEB);
        nav.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) { return swipe(v, e); }
        });
        navHandle.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showDock(); }
        });
        navHandle.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                int action = e.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) swipeY = e.getRawY();
                else if (action == MotionEvent.ACTION_MOVE && swipeY - e.getRawY() > Glass.dp(MainActivity.this, 24)) {
                    v.setPressed(false);
                    showDock();
                    return true;
                }
                return false;
            }
        });
        files = new FileManager(this, filesHost);
        editor = new CodeEditor(this, editorHost);
        web = new WebPreview(this, webHost);
        web.backdrop(wallpaper.active());
        setupKeys();
        current = this;
        if (tabs.isEmpty()) {
            choose(defaultDistro());
        } else {                       // back to the sessions that kept running
            for (Tab t : tabs) t.view = newView(t);
            keep();
            switchTo(tab);
        }
        SharedPreferences ui = getSharedPreferences("ui", 0);
        if (!storageGranted() && !ui.getBoolean("askedStorage", false)) {
            ui.edit().putBoolean("askedStorage", true).apply();
            handler.post(new Runnable() {
                @Override public void run() { requestStorage(); }
            });
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (shown == FILES) files.refresh();   // the permission screen may have just closed
        web.shown(shown == WEB);
        wallpaper.resume();
    }

    @Override
    protected void onPause() {
        super.onPause();
        web.shown(false);
        wallpaper.pause();
    }

    void setThemeHue(int hue) {
        Theme.hue = hue;
        getSharedPreferences("ui", 0).edit().putInt("theme_hue", hue).apply();
        Theme.apply(getWindow().getDecorView());
    }

    void pickWallpaper(int request) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(request == PICK_VIDEO ? "video/*" : "image/*");
        try {
            startActivityForResult(i, request);
        } catch (Exception e) {
            Toast.makeText(this, "No file picker on this device", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        if (request != PICK_PHOTO && request != PICK_VIDEO) return;
        wallpaper.set(data.getData(), request == PICK_VIDEO ? "video" : "image", new Runnable() {
            @Override public void run() { wallpaperChanged(); }
        });
    }

    void resetTheme() {
        setThemeHue(Theme.BASE);
        wallpaper.setBlur(0);
        wallpaper.setSound(false);
        wallpaper.remove();
        wallpaperChanged();
    }

    void wallpaperChanged() {
        web.backdrop(wallpaper.active());
        pages.wallpaperChanged();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        if (shown == FILES) files.refresh();
    }

    /** True when /sdcard can be read: all-files access on Android 11+, or the storage permission. */
    boolean storageGranted() {
        if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) return true;
        if (Build.VERSION.SDK_INT < 30) return false;
        try {   // by reflection so that an older android.jar still compiles
            return (Boolean) Environment.class.getMethod("isExternalStorageManager").invoke(null);
        } catch (Exception e) {
            return false;
        }
    }

    void requestStorage() {
        if (Build.VERSION.SDK_INT < 30) {
            requestPermissions(new String[] {Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE}, 1);
            return;
        }
        try {
            startActivity(new Intent("android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION",
                    Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            try {
                startActivity(new Intent("android.settings.MANAGE_ALL_FILES_ACCESS_PERMISSION"));
            } catch (Exception ignored) {
                Toast.makeText(this, "Open Settings > Apps > Krypton and allow all files access", Toast.LENGTH_LONG).show();
            }
        }
    }

    /** A dock icon: tap to switch tab. */
    private void dock(final View item, final int target) {
        item.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showTab(target); }
        });
        press(item);
    }

    /** Dock icons grow a little under the finger, and a swipe down on them hides the dock. */
    private void press(View item) {
        item.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                int action = e.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    v.animate().scaleX(1.15f).scaleY(1.15f).setDuration(120).start();
                } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    v.animate().scaleX(1).scaleY(1).setDuration(200)
                            .setInterpolator(new android.view.animation.OvershootInterpolator(2)).start();
                }
                return swipe(v, e);
            }
        });
    }

    private boolean swipe(View v, MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            swipeY = e.getRawY();
            return v == nav;
        }
        if (action == MotionEvent.ACTION_MOVE && !dockHidden && e.getRawY() - swipeY > Glass.dp(this, 24)) {
            v.setPressed(false);
            hideDock();
            return true;
        }
        return false;
    }

    private void hideDock() {
        dockHidden = true;
        nav.animate().setStartDelay(0).translationY(nav.getHeight()).alpha(0).setDuration(220).withEndAction(new Runnable() {
            @Override public void run() {
                if (dockHidden) nav.setVisibility(View.GONE);
            }
        }).start();
        navHandle.setAlpha(0);
        navHandle.setVisibility(View.VISIBLE);
        navHandle.animate().setStartDelay(120).alpha(1).setDuration(200).start();
    }

    private void showDock() {
        dockHidden = false;
        nav.setVisibility(View.VISIBLE);
        nav.animate().setStartDelay(0).translationY(0).alpha(1).setDuration(260)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(2)).start();
        navHandle.animate().setStartDelay(0).alpha(0).setDuration(120).withEndAction(new Runnable() {
            @Override public void run() {
                if (!dockHidden) navHandle.setVisibility(View.GONE);
            }
        }).start();
    }

    /** One dock icon per session, with the logo of its distro. */
    private void refreshDock() {
        LinearLayout box = (LinearLayout) findViewById(R.id.navSessions);
        box.removeAllViews();
        for (final Tab t : tabs) {
            View v = getLayoutInflater().inflate(R.layout.item_nav, box, false);
            ((ImageView) v.findViewById(R.id.navIcon)).setImageResource(Distro.icon(t.distro));
            v.setContentDescription(t.title());
            v.setSelected(t == tab && shown == TERMINAL);
            v.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View x) {
                    if (t == tab) showTab(TERMINAL);
                    else switchTo(t);
                }
            });
            press(v);
            box.addView(v);
        }
        View scroll = findViewById(R.id.navScroll);   // leave room for the three fixed icons
        scroll.getLayoutParams().width = Math.min(tabs.size() * Glass.dp(this, 46),
                getResources().getDisplayMetrics().widthPixels - Glass.dp(this, 190));
        scroll.requestLayout();
    }

    private View host(int t) {
        return t == TERMINAL ? termHost : t == FILES ? filesHost : t == EDITOR ? editorHost : webHost;
    }

    /** Switches between the terminal, the file manager, the code editor and the web preview, sliding sideways. */
    void showTab(int t) {
        if (t == shown) return;
        final View out = host(shown), in = host(t);
        float shift = Glass.dp(this, 28) * (t > shown ? 1 : -1);
        if (out == termHost && tab != null) tab.view.clearSelection();
        previous = shown;
        shown = t;
        refreshDock();
        navFiles.setSelected(t == FILES);
        navEdit.setSelected(t == EDITOR);
        navWeb.setSelected(t == WEB);
        for (View h : new View[] {termHost, filesHost, editorHost, webHost}) {   // settle anything still moving
            h.animate().cancel();
            h.setAlpha(1);
            h.setTranslationX(0);
            if (h != in && h != out) h.setVisibility(View.GONE);
        }
        // The key row goes away after the terminal has slid out, so the terminal is not resized mid-slide.
        if (t == TERMINAL) keysBar.setVisibility(View.VISIBLE);
        else if (out != termHost) keysBar.setVisibility(View.GONE);
        out.animate().alpha(0).translationX(-shift).setDuration(160).withEndAction(new Runnable() {
            @Override public void run() {
                if (host(shown) == out) return;
                out.setVisibility(View.GONE);
                out.setAlpha(1);
                out.setTranslationX(0);
                if (out == termHost) keysBar.setVisibility(View.GONE);
            }
        }).start();
        in.setVisibility(View.VISIBLE);
        in.setAlpha(0);
        in.setTranslationX(shift);
        in.animate().alpha(1).translationX(0).setDuration(240)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(2)).start();
        web.shown(t == WEB);
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE))
                .hideSoftInputFromWindow(navFiles.getWindowToken(), 0);
        if (t == FILES) files.refresh();
        else if (t == TERMINAL && tab != null) tab.view.requestFocus();
    }

    void edit(java.io.File f) {
        editor.open(f);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (current == this) current = null;
    }

    @Override
    public void onBackPressed() {
        if (pages.visible()) pages.back();
        else if (shown == FILES) {
            if (!files.back()) showTab(TERMINAL);
        } else if (shown == WEB) {
            if (!web.back()) showTab(previous);
        } else if (shown == EDITOR) showTab(previous);
        else moveTaskToBack(true);
    }

    private void setupKeys() {
        LinearLayout keys = (LinearLayout) findViewById(R.id.keys);
        for (final String k : KEYS) {
            final TextView t = (TextView) getLayoutInflater().inflate(R.layout.item_key, keys, false);
            t.setText(k);
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    v.setScaleX(0.85f);
                    v.setScaleY(0.85f);
                    v.animate().scaleX(1).scaleY(1).setDuration(220)
                            .setInterpolator(new android.view.animation.OvershootInterpolator(3)).start();
                    onKey(k);
                }
            });
            if ("↑↓←→".contains(k)) repeatOnHold(t, k);
            keys.addView(t);
            if (k.equals("CTRL")) ctrlKey = t;
            if (k.equals("ALT")) altKey = t;
        }
    }

    /** As in Termux, a held arrow keeps moving. */
    private void repeatOnHold(final View key, final String k) {
        key.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                handler.post(new Runnable() {
                    @Override public void run() {
                        if (!key.isPressed()) return;
                        onKey(k);
                        handler.postDelayed(this, 60);
                    }
                });
                return true;
            }
        });
    }

    private void onKey(String k) {
        String arrow = tab.view.term.appCursor ? "\u001bO" : "\u001b[";
        // CTRL / ALT with a cursor key, as xterm sends it: CTRL+← jumps a word.
        int mod = 1 + (altArmed ? 2 : 0) + (ctrlArmed ? 4 : 0);
        int cursor = "↑↓→←".indexOf(k);
        String end = cursor >= 0 && k.length() == 1 ? "ABCD".substring(cursor, cursor + 1)
                : k.equals("HOME") ? "H" : k.equals("END") ? "F" : null;
        if (mod > 1 && end != null) {
            setCtrl(false);
            setAlt(false);
            type("\u001b[1;" + mod + end);
            return;
        }
        switch (k) {
            case "CTRL": setCtrl(!ctrlArmed); break;
            case "ALT": setAlt(!altArmed); break;
            case "ESC": type("\u001b"); break;
            case "TAB": type("\t"); break;
            case "↑": type(arrow + "A"); break;
            case "↓": type(arrow + "B"); break;
            case "→": type(arrow + "C"); break;
            case "←": type(arrow + "D"); break;
            case "HOME": type(arrow + "H"); break;
            case "END": type(arrow + "F"); break;
            case "PGUP": type("\u001b[5~"); break;
            case "PGDN": type("\u001b[6~"); break;
            default: type(k);
        }
    }

    private void setCtrl(boolean on) {
        ctrlArmed = on;
        ctrlKey.setSelected(on);
    }

    private void setAlt(boolean on) {
        altArmed = on;
        altKey.setSelected(on);
    }

    /** Sends keyboard input to the session on screen, applying a pending CTRL. */
    private void type(String s) {
        if (ctrlArmed && s.length() == 1) {
            s = String.valueOf((char) (s.charAt(0) & 0x1F));
            setCtrl(false);
        }
        if (altArmed && s.length() == 1) {
            s = "\u001b" + s;
            setAlt(false);
        }
        tab.view.toEnd();
        tab.typed = true;
        if (tab.pty != null) tab.pty.write(s);
        else if (tab.ready && s.equals("\r")) startSession(tab);
    }

    private void hardwareKey(int code, KeyEvent e) {
        switch (code) {
            case KeyEvent.KEYCODE_ENTER: type("\r"); break;
            case KeyEvent.KEYCODE_DEL: type("\u007f"); break;
            case KeyEvent.KEYCODE_TAB: type("\t"); break;
            case KeyEvent.KEYCODE_ESCAPE: type("\u001b"); break;
            case KeyEvent.KEYCODE_DPAD_UP: onKey("↑"); break;
            case KeyEvent.KEYCODE_DPAD_DOWN: onKey("↓"); break;
            case KeyEvent.KEYCODE_DPAD_LEFT: onKey("←"); break;
            case KeyEvent.KEYCODE_DPAD_RIGHT: onKey("→"); break;
            default:
                int c = e.getUnicodeChar(e.getMetaState() & ~KeyEvent.META_CTRL_MASK);
                if (c == 0) return;
                if (e.isCtrlPressed()) setCtrl(true);
                type(new String(Character.toChars(c)));
        }
    }

    void clearScreen() {
        tab.view.term.clear();
        if (tab.pty != null) tab.pty.write("\f");   // the shell redraws its prompt
        tab.view.toEnd();
    }

    /** The distro new sessions use; null = Android shell. Before any choice: the first installed one. */
    Distro defaultDistro() {
        String id = getSharedPreferences("ui", 0).getString("distro", null);
        if ("".equals(id)) return null;
        for (Distro d : Distro.all(this)) {
            if (d.installed(this) && (id == null || d.id.equals(id))) return d;
        }
        return null;
    }

    void setDefault(Distro d) {
        getSharedPreferences("ui", 0).edit().putString("distro", d == null ? "" : d.id).apply();
    }

    boolean hideIp() {
        return getSharedPreferences("ui", 0).getBoolean("hide_ip", false);
    }

    void setHideIp(boolean on) {
        getSharedPreferences("ui", 0).edit().putBoolean("hide_ip", on).apply();
        for (Tab t : tabs) t.view.hideIp(on);
    }

    private Tab newTab(Distro d) {
        final Tab t = new Tab();
        int id = 1;                    // the lowest number not in use, so a closed session's number comes back
        for (boolean used = true; used; id++) {
            used = false;
            for (Tab o : tabs) if (o.id == id) used = true;
        }
        t.id = id - 1;
        t.distro = d;
        t.view = newView(t);
        tabs.add(t);
        keep();
        return t;
    }

    private TermView newView(final Tab t) {
        TermView v = new TermView(this, t.term, new TermView.Host() {
            @Override public void type(String s) { MainActivity.this.type(s); }
            @Override public void key(int code, KeyEvent e) { hardwareKey(code, e); }
            @Override public void resized(int rows, int cols) { if (t.pty != null) t.pty.resize(rows, cols); }
        });
        v.hideIp(hideIp());
        return v;
    }

    /** Starts the service, or updates its session count. */
    private void keep() {
        startService(new Intent(this, Keep.class));
    }

    /** Ends every session and leaves the app. */
    static void exitAll(Context c) {
        for (Tab t : tabs) if (t.pty != null) t.pty.close();
        tabs.clear();
        tab = null;
        c.stopService(new Intent(c, Keep.class));
        if (current != null) current.finishAndRemoveTask();
    }

    /** The shell has exited, as after typing exit: its session goes, and the last one takes the app with it. */
    private void ended(Tab t) {
        if (tabs.size() == 1) {
            exitAll(getApplicationContext());
        } else if (current != null) {
            current.kill(t);
            current.pages.sessionsChanged();
        } else {
            tabs.remove(t);
            if (tab == t) tab = tabs.get(0);
            keep();
        }
    }

    void switchTo(Tab t) {
        showTab(TERMINAL);
        tab = t;
        setCtrl(false);
        setAlt(false);
        ((TextView) findViewById(R.id.sub)).setText("● " + t.title());
        termHost.removeAllViews();
        termHost.addView(t.view);
        t.view.requestFocus();
        t.view.setAlpha(0);
        t.view.setTranslationY(36);
        t.view.animate().alpha(1).translationY(0).setDuration(300)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(2)).start();
        refreshDock();
    }

    void deleteDistro(final Distro d) {
        Distro def = defaultDistro();
        if (def != null && def.id.equals(d.id)) setDefault(null);
        for (Tab t : new ArrayList<Tab>(tabs)) {
            if (t.distro != null && t.distro.id.equals(d.id)) kill(t);
        }
        new Thread(new Runnable() {
            @Override public void run() {
                String error = null;
                try {
                    d.delete(getApplicationContext());
                } catch (Exception e) {
                    error = e.getMessage();
                }
                final String failed = error;
                handler.post(new Runnable() {
                    @Override public void run() {
                        if (failed != null) tab.view.term.text("Delete failed: " + failed + "\n", RED, false);
                        pages.refresh();
                    }
                });
            }
        }, "krypton-delete").start();
    }

    /** Erases a distro and installs it again, as new; a session on it opens when the download is done. */
    void resetDistro(final Distro d) {
        if (installing) {
            Toast.makeText(this, "Another install is running", Toast.LENGTH_SHORT).show();
            return;
        }
        setDefault(null);              // so that closing its last session does not reopen it
        for (Tab t : new ArrayList<Tab>(tabs)) {
            if (t.distro != null && t.distro.id.equals(d.id)) kill(t);
        }
        installing = true;             // nothing else installs while the old copy is being removed
        Toast.makeText(this, "Resetting " + d.name + "…", Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override public void run() {
                String error = null;
                try {
                    d.delete(getApplicationContext());
                } catch (Exception e) {
                    error = e.getMessage();
                }
                final String failed = error;
                handler.post(new Runnable() {
                    @Override public void run() {
                        installing = false;
                        if (failed != null) {
                            Toast.makeText(MainActivity.this, "Reset failed: " + failed, Toast.LENGTH_LONG).show();
                            pages.refresh();
                        } else choose(d);
                    }
                });
            }
        }, "krypton-reset").start();
    }

    /** Opens a new session on the chosen machine, downloading it first if needed. */
    void choose(final Distro d) {
        boolean installed = d == null || d.installed(this);
        if (!installed && installing) {
            android.widget.Toast.makeText(this, "Another install is running", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        pages.close();
        final Tab t = newTab(d);
        switchTo(t);
        if (installed) {
            enter(t);
            return;
        }
        install(t, d);
    }

    private void install(final Tab t, final Distro d) {
        if (!Build.SUPPORTED_ABIS[0].equals("arm64-v8a")) {
            t.view.term.text("Distros need an arm64 device.\n", RED, false);
            return;
        }
        installing = t.installing = true;
        new Thread(new Runnable() {
            @Override public void run() {
                String error = null;
                try {
                    d.install(getApplicationContext(), new Distro.Progress() {
                        @Override public void log(final String text) {
                            handler.post(new Runnable() {
                                @Override public void run() { t.view.term.text(text, DIM, false); t.view.invalidate(); }
                            });
                        }
                    });
                } catch (Exception e) {
                    error = e.getMessage();
                }
                final String failed = error;
                handler.post(new Runnable() {
                    @Override public void run() {
                        installing = t.installing = false;
                        if (!tabs.contains(t) || t.distro != d) return;      // killed while installing
                        if (failed == null) {
                            setDefault(d);
                            enter(t);
                        } else {
                            t.view.term.text("Install failed: " + failed + "\n", RED, false);
                        }
                    }
                });
            }
        }, "krypton-install").start();
    }

    private void enter(Tab t) {
        t.ready = true;
        Dashboard.print(this, t.view.term, t.distro);
        startSession(t);
    }

    private void startSession(final Tab t) {
        final Pty[] mine = new Pty[1];     // lets late output from a replaced process be ignored
        try {
            ProcessBuilder pb;
            if (t.distro == null) {
                File rc = new File(home, ".kryptonrc");
                writeRc(rc, true, false, "android");
                pb = new ProcessBuilder("/system/bin/sh", "-i");
                pb.environment().put("HOME", home.getPath());
                pb.environment().put("TMPDIR", tmp.getPath());
                pb.environment().put("TERM", "xterm-256color");
                pb.environment().put("LANG", "en_US.UTF-8");
                pb.environment().put("ENV", rc.getPath());
                pb.directory(home);
            } else {
                File dir = new File(t.distro.root(this), "root");
                dir.mkdirs();
                writeRc(new File(dir, ".kryptonrc"), false, t.distro.hasBash(this), t.distro.host);
                pb = t.distro.shell(this, "/root");
            }
            t.typed = false;
            t.view.term.bracketed = false;   // left on by a shell that was killed
            mine[0] = t.pty = new Pty(getApplicationInfo().nativeLibraryDir + "/libpty.so", pb, new Pty.Listener() {
                @Override public void onOutput(final String s) {
                    handler.post(new Runnable() {
                        @Override public void run() {
                            if (t.pty != mine[0]) return;
                            Term term = t.view.term;
                            term.feed(s);
                            if (term.reply.length() > 0) {
                                t.pty.write(term.reply);
                                term.reply = "";
                            }
                            t.view.invalidate();
                        }
                    });
                }
                @Override public void onExit() {
                    handler.post(new Runnable() {
                        @Override public void run() {
                            if (t.pty != mine[0]) return;
                            t.pty.close();
                            t.pty = null;
                            if (t.typed) {
                                ended(t);
                                return;
                            }
                            // It died before any input: keep the screen so the error can be read.
                            t.view.term.text("\n[session ended - press Enter]\n", DIM, false);
                            t.view.invalidate();
                        }
                    });
                }
            });
            t.pty.resize(t.view.term.rows, t.view.term.cols);
        } catch (IOException e) {
            t.view.term.text("Could not start shell: " + e.getMessage() + "\n", RED, false);
        }
    }

    /** The prompt: krypton@machine. Colour codes are marked as zero width: mksh wants \\001 before and after, bash \\001 and \\002. */
    private static void writeRc(File f, boolean mksh, boolean bash, String host) throws IOException {
        String m = bash ? "\\[" : "\u0001", e = bash ? "\\]" : mksh ? m : "\u0002";
        String c = m + "\u001b[36m" + e, g = m + "\u001b[1;32m" + e,
                y = m + "\u001b[0;33m" + e, n = m + "\u001b[0m" + e;
        // --rcfile replaces the usual startup files, so bash loads them here; its prompt is set afterwards.
        String rc = (bash ? "groups() { id -Gn 2>/dev/null; }   # Android's group ids are not in the distro's /etc/group\n"
                + "[ -f /etc/bash.bashrc ] && . /etc/bash.bashrc\n[ -f ~/.bashrc ] && . ~/.bashrc\nunset -f groups\n"
                + "bind 'set enable-bracketed-paste on' 2>/dev/null\n" : "")
                + "_p() { case \"$PWD\" in \"$HOME\"*) echo \"~${PWD#$HOME}\";; *) echo \"$PWD\";; esac; }\n"
                + "PS1='" + (mksh ? m + "\r" : "") + c + "╭─[" + g + "krypton@" + host + c + "]─[" + y
                + "$(_p)" + c + "]\n╰─➤ " + n + "'\n";
        f.delete();   // inside a rootfs this may be a symlink
        try (OutputStream o = new FileOutputStream(f)) {
            o.write(rc.getBytes("UTF-8"));
        }
    }

    void restartSession(Tab t) {
        if (t.installing) return;
        if (!t.ready) {
            pages.distros();
            return;
        }
        if (t.pty != null) t.pty.close();
        t.pty = null;
        t.view.term.text("\u001b[?1049l\n[session restarted]\n", DIM, false);
        startSession(t);
    }

    /** Closes a session. There is always at least one left. */
    void kill(Tab t) {
        if (t.pty != null) t.pty.close();
        t.pty = null;
        int i = tabs.indexOf(t);
        tabs.remove(t);
        if (tabs.isEmpty()) {
            Tab fresh = newTab(defaultDistro());
            switchTo(fresh);
            enter(fresh);
        } else if (t == tab) {
            switchTo(tabs.get(Math.max(0, i - 1)));
        }
        refreshDock();
        keep();
    }

    /** Moves a session to another machine: its shell is replaced and the dashboard is printed again. */
    void changeDistro(Tab t, Distro d) {
        if (t.installing || !t.ready) return;
        boolean installed = d == null || d.installed(this);
        if (!installed && installing) {
            Toast.makeText(this, "Another install is running", Toast.LENGTH_SHORT).show();
            return;
        }
        if (t.pty != null) t.pty.close();
        t.pty = null;
        t.distro = d;
        t.view.term.text("\u001b[?1049l", DIM, false);
        t.view.term.clear();
        if (installed) {
            enter(t);
        } else {
            t.ready = false;
            install(t, d);
        }
    }
}
