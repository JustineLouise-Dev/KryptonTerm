package com.justinelouise.krypton;

import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.*;

/** Full-screen menu pages drawn over the terminal, in an iOS grouped-list style. */
final class Pages {
    private static final int TEXT = 0xFFF2EFFA, DIM = 0xFF8A82A3, ACCENT = 0xFFB38CFF, RED = 0xFFFF6B81;
    private static final int NONE = 0, MENU = 1, DISTROS = 2, ADD = 3, CHANGELOG = 4, ABOUT = 5, THEME = 6;

    private final MainActivity a;
    private final FrameLayout host;
    private int current = NONE;
    private LinearLayout body;

    Pages(MainActivity a, FrameLayout host) {
        this.a = a;
        this.host = host;
    }

    boolean visible() { return current != NONE; }

    void menu() { show(MENU, true); }

    void distros() { show(DISTROS, true); }

    void back() {
        if (current == MENU) close();
        else show(current == ADD ? DISTROS : MENU, false);
    }

    void close() {
        current = NONE;
        behind(1);
        final View v = host.getChildAt(host.getChildCount() - 1);
        if (v == null) return;
        v.animate().translationY(host.getHeight()).alpha(a.wallpaper.active() ? 0 : 1).setDuration(280).withEndAction(new Runnable() {
            @Override public void run() {
                if (current == NONE) {
                    host.removeAllViews();
                    host.setVisibility(View.GONE);
                }
            }
        }).start();
    }

    private void show(final int page, boolean forward) {
        boolean opening = current == NONE;
        current = page;
        final View view = build(page);
        host.animate().cancel();
        host.setVisibility(View.VISIBLE);
        if (a.wallpaper.active()) {   // pages are see-through: fade out what is underneath
            behind(0);
            for (int i = 0; i < host.getChildCount(); i++) host.getChildAt(i).animate().alpha(0).setDuration(120).start();
        }
        host.addView(view);
        for (int i = 0; i < body.getChildCount(); i++) {   // cards rise in one after another
            View c = body.getChildAt(i);
            c.setAlpha(0);
            c.setTranslationY(dp(24));
            c.animate().alpha(1).translationY(0).setStartDelay(60 + i * 45).setDuration(300).start();
        }
        int w = a.getResources().getDisplayMetrics().widthPixels;
        if (opening) view.setTranslationY(a.getResources().getDisplayMetrics().heightPixels);
        else view.setTranslationX(forward ? w : -w / 3f);
        view.animate().translationX(0).translationY(0).setDuration(320)
                .setInterpolator(new DecelerateInterpolator(2f)).withEndAction(new Runnable() {
            @Override public void run() {
                while (host.getChildCount() > 1) host.removeViewAt(0);
            }
        }).start();
    }

    private View build(int page) {
        LinearLayout root = column();
        if (!a.wallpaper.active()) root.setBackgroundResource(R.drawable.bg_app);
        root.setClickable(true);
        ScrollView scroll = new ScrollView(a);
        body = column();
        body.setPadding(dp(16), dp(8), dp(16), dp(16));
        scroll.addView(body);

        TextView back = label(page == MENU ? "‹ Terminal" : page == ADD ? "‹ Distros" : "‹ Menu", 15, ACCENT);
        back.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        back.setPadding(dp(14), dp(7), dp(14), dp(7));
        back.setBackground(Glass.fill(dp(20)));
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { back(); }
        });
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, -2);
        bp.setMargins(dp(16), dp(14), 0, dp(4));
        root.addView(back, bp);
        String[] titles = {"", "Menu", "Distros", "Add Distro", "Changelog", "About", "Theme"};
        TextView title = label(titles[page], 34, TEXT);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        title.setPadding(dp(4), dp(8), 0, dp(4));
        body.addView(title);
        content(page);

        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView footer = label("© 2026 JustineLouise", 12, DIM);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(8), 0, dp(12));
        root.addView(footer);
        return root;
    }

    private void content(int page) {
        if (page == MENU) {
            Distro def = a.defaultDistro();
            row(group(), "+  New Session", def == null ? "Android shell" : def.name, "", ACCENT, new Runnable() {
                @Override public void run() { a.choose(a.defaultDistro()); }
            });
            for (final MainActivity.Tab t : a.tabs) session(t);
            LinearLayout g = group();
            link(g, "Distros", DISTROS);
            link(g, "Theme", THEME);
            link(g, "Changelog", CHANGELOG);
            link(g, "About App", ABOUT);
            hideIpSwitch(group());
            g = group();
            row(g, "Restart Session", null, "", TEXT, new Runnable() {
                @Override public void run() { close(); a.restartSession(a.tab); }
            });
            row(g, "Clear Terminal", null, "", TEXT, new Runnable() {
                @Override public void run() { close(); a.clearScreen(); }
            });
        } else if (page == THEME) {
            theme();
        } else if (page == DISTROS) {
            machines();
        } else if (page == ADD) {
            final EditText name = field("Name", InputType.TYPE_CLASS_TEXT);
            final EditText url = field("https://…/rootfs.tar.gz or .tar.xz (arm64)", InputType.TYPE_TEXT_VARIATION_URI | InputType.TYPE_CLASS_TEXT);
            note("Custom images have no checksum check. Only add sources you trust.");
            row(group(), "Add", null, "", ACCENT, new Runnable() {
                @Override public void run() {
                    String error = Distro.addCustom(a, name.getText().toString(), url.getText().toString());
                    if (error == null) show(DISTROS, false);
                    else Toast.makeText(a, error, Toast.LENGTH_LONG).show();
                }
            });
        } else if (page == CHANGELOG) {
            release("26.D.16", "First release");
            section("Terminal", "• Real pseudo-terminal, so nano, vim, less and htop work; full-screen programs scroll with a swipe\n• 16, 256 and true colors, bold, italic, underline; box lines are drawn as strokes so tables and prompts join without gaps\n• 2000 lines of scrollback with flick scrolling; typing jumps back to the bottom\n• Pinch to zoom the text; the size is remembered\n• Prompt names the machine: krypton@ubuntu24, krypton@arch, krypton@nethunter-nano, krypton@android\n• Startup screen: Krypton logo, then device, Android version, kernel, uptime, CPU, GPU, shell, package count, RAM, swap and storage bars, network, battery, date\n• Hide IP blurs the network address with soft moving blobs, for screen recording; the real text is never drawn\n• bash in distros that have it, so arrow keys, history and Tab work as in Termux");
            section("Copy and paste", "• Hold to select a word, drag to extend; hold the top or bottom edge to scroll while selecting\n• Drag handles at both ends of the selection; scroll with the selection kept, tap to clear it\n• Copy, Paste and All (whole scrollback) in a bar above the finger\n• Commands that wrapped onto several lines copy as one line\n• Paste waits for Enter instead of running line by line; in shells without bracketed paste the lines are joined with ;\n• Text pasted from the keyboard clipboard is handled the same way");
            section("Shortcut keys", "• ESC, CTRL, ALT, TAB, arrows, HOME, END, PGUP, PGDN and / - | ~\n• CTRL and ALT stay armed for one key; with arrows they send word-jump keys like CTRL+left\n• Hold an arrow to repeat it\n• Hardware keyboards work: Ctrl combinations, arrows, Tab, Esc, Enter");
            section("Sessions", "• Several sessions, each on its own machine; the session name is shown under the app title\n• A new session takes the lowest free number\n• Hold a session in the menu to Restart it, Change Distro or Kill it\n• Menu also has Restart Session and Clear Terminal\n• Typing exit closes that session; closing the last one closes the app\n• A shell that dies before any input keeps its screen so the error can be read, then waits for Enter\n• Sessions keep running when the app is closed: a notification shows how many are running and has an Exit button");
            section("Distros", "• Android Shell is built in and needs no download\n• Alpine 3.25, Debian 13 slim, Ubuntu 24.04, Ubuntu 22.04, Kali NetHunter (Nano, Minimal, Full), Arch Linux ARM, openSUSE Leap 15.6\n• Add your own .tar.gz or .tar.xz rootfs from an https link; remove it from the list later\n• No root needed (proot); arm64 devices only\n• Download progress is shown in the session; the SHA-256 is checked where the distro publishes one\n• Choose the default machine for new sessions\n• Factory reset erases a distro and installs a fresh copy; Delete removes it\n• DNS and apt are set up so installs work without prompts\n• cd /sdcard works in the Android shell and in every distro");
            section("Dock", "• Bar above the shortcut keys: one icon per session with its distro logo, then File Manager, Code Editor and Web Preview\n• Tabs slide sideways; icons grow under the finger; swipe down to hide the dock and swipe up on the handle to bring it back");
            section("File Manager", "• Locations: Krypton, Internal Storage (free space shown), Emulated and Device Root\n• Krypton opens in the home of the session on screen: the distro's /root, or home for the Android shell\n• Tap a folder to open it, tap a text file to edit it, hold either for details and Copy path; tap the path under the title to copy it\n• + creates a file or a folder\n• Icons by file type: py, js, ts, jsx, tsx, html, css, json, md, sh, java, kt, c, c++, go, rs, php, rb, xml, yml, sql, lua, txt, log\n• Pinch to zoom the list\n• Asks for all-files access when needed and offers it again from the Locations page");
            section("Code Editor", "• Line numbers, colors for comments, strings, numbers and common keywords of many languages\n• Save button; asks Save, Discard or Cancel before opening another file with unsaved changes\n• Opens text files up to 1 MB; binary files show their details instead; colors up to 300,000 characters\n• Format runs Prettier from the distro of the session on screen (JS, TS, JSX, TSX, JSON, CSS, SCSS, LESS, HTML, Vue, Markdown, YAML, GraphQL) and says when it is missing or the text is already formatted\n• Pinch to zoom; select, copy and paste with the Android text menu");
            section("Web Preview", "• Finds a web server running on the phone, such as one started in the terminal, and shows it\n• Checks the common ports (3000, 3001, 4000, 4200, 5000, 5173, 8000, 8080, 8081, 8888, 9000, 80) and every port something is listening on; a port counts only if it answers with HTTP\n• Looks again every few seconds while no server is found; reload and rescan with the reload button\n• With several servers, tap the address to switch; hold it to copy the link; back goes back inside the page\n• Plain HTTP is allowed for local servers");
            section("Theme and look", "• Theme color from six swatches or a hue slider, applied to every screen\n• Wallpaper from a photo (kept upright, copied into the app) or a looping video with optional sound\n• Blur slider for the wallpaper (video blur needs Android 12 or newer); Remove Wallpaper and Reset Theme\n• Glass look on the header, menu, dock, keys, file manager, editor and dialogs, with slide and press animations");
            section("App", "• Android 7.0 or newer; Menu has Changelog and About\n• Asks for all-files access on first launch so /sdcard works\n• No third-party libraries");
        } else {
            LinearLayout g = group();
            row(g, "Krypton", "Linux terminal for Android, no root needed", "26.D.16", TEXT, null);
            row(g, "Device", "Android " + Build.VERSION.RELEASE + " · " + Build.SUPPORTED_ABIS[0], "", TEXT, null);
            row(g, "Developer", "© 2026 JustineLouise", "", TEXT, null);
            row(g, "Open source", "Uses proot (GPL-2.0) and libtalloc (LGPL)", "", TEXT, null);
        }
    }

    private void theme() {
        row(group(), "Reset Theme", "Default color, no wallpaper", "", RED, new Runnable() {
            @Override public void run() {
                new Glass.Sheet(a, R.drawable.ic_code, "Reset Theme?")
                        .message("The color and wallpaper go back to the default.")
                        .button("Cancel", Glass.NORMAL, null)
                        .button("Reset", Glass.DANGER, new Runnable() {
                            @Override public void run() { a.resetTheme(); }
                        }).show();
            }
        });
        note("Color");
        LinearLayout g = group();
        LinearLayout swatches = new LinearLayout(a);
        swatches.setPadding(dp(10), dp(12), dp(10), dp(4));
        final SeekBar hue = slider(359, Theme.hue, new int[] {0xFFFF0000, 0xFFFFFF00, 0xFF00FF00,
                0xFF00FFFF, 0xFF0000FF, 0xFFFF00FF, 0xFFFF0000});
        for (final int h : new int[] {Theme.BASE, 212, 178, 135, 32, 330}) {
            GradientDrawable dot = new GradientDrawable();
            dot.setShape(GradientDrawable.OVAL);
            dot.setColor(android.graphics.Color.HSVToColor(new float[] {h, 0.55f, 1}));
            dot.setStroke(dp(1), 0x99FFFFFF);
            dot.setSize(dp(34), dp(34));
            ImageView i = new ImageView(a);
            i.setImageDrawable(dot);
            i.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { hue.setProgress(h); }
            });
            swatches.addView(i, new LinearLayout.LayoutParams(0, dp(36), 1));
        }
        g.addView(swatches);
        g.addView(hue);
        hue.setOnSeekBarChangeListener(new Drag() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) { a.setThemeHue(p); }
        });

        note("Wallpaper");
        g = group();
        row(g, "Choose Photo", null, "›", TEXT, new Runnable() {
            @Override public void run() { a.pickWallpaper(MainActivity.PICK_PHOTO); }
        });
        row(g, "Choose Video", "Live wallpaper, loops", "›", TEXT, new Runnable() {
            @Override public void run() { a.pickWallpaper(MainActivity.PICK_VIDEO); }
        });
        if (!a.wallpaper.active()) return;
        boolean video = a.wallpaper.type().equals("video");
        if (video) {
            final Switch sw = new Switch(a);
            sw.setChecked(a.wallpaper.sound());
            sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(CompoundButton b, boolean on) { a.wallpaper.setSound(on); }
            });
            row(g, "Video Sound", null, "", TEXT, new Runnable() {
                @Override public void run() { sw.toggle(); }
            }).addView(sw);
        }
        row(g, "Remove Wallpaper", null, "", RED, new Runnable() {
            @Override public void run() {
                a.wallpaper.remove();
                a.wallpaperChanged();
            }
        });

        if (video && Build.VERSION.SDK_INT < 31) return;   // video blur needs Android 12
        g = group();
        final TextView percent = label(a.wallpaper.blur() + "%", 15, ACCENT);
        row(g, "Blur", null, "", TEXT, null).addView(percent);
        SeekBar blur = slider(100, a.wallpaper.blur(), null);
        g.addView(blur);
        blur.setOnSeekBarChangeListener(new Drag() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                a.wallpaper.setBlur(p);
                percent.setText(p + "%");
            }
        });
    }

    private abstract static class Drag implements SeekBar.OnSeekBarChangeListener {
        @Override public void onStartTrackingTouch(SeekBar s) { }
        @Override public void onStopTrackingTouch(SeekBar s) { }
    }

    /** An iOS style slider: thin rounded track and a white knob. Without colours the track fills with the accent. */
    private SeekBar slider(int max, int value, int[] colors) {
        SeekBar s = new SeekBar(a);
        s.setMax(max);
        GradientDrawable track = colors == null ? new GradientDrawable()
                : new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colors);
        if (colors == null) track.setColor(0x40FFFFFF);
        track.setCornerRadius(dp(3));
        track.setSize(-1, dp(6));
        if (colors == null) {
            GradientDrawable fill = new GradientDrawable();
            fill.setColor(0xFF8B5CF6);
            fill.setCornerRadius(dp(3));
            fill.setSize(-1, dp(6));
            android.graphics.drawable.LayerDrawable layers = new android.graphics.drawable.LayerDrawable(
                    new android.graphics.drawable.Drawable[] {track,
                            new android.graphics.drawable.ClipDrawable(fill, Gravity.LEFT, android.graphics.drawable.ClipDrawable.HORIZONTAL)});
            layers.setId(0, android.R.id.background);
            layers.setId(1, android.R.id.progress);
            s.setProgressDrawable(layers);
            s.setTag("accent");
        } else {
            s.setProgressDrawable(track);
        }
        GradientDrawable knob = new GradientDrawable();
        knob.setShape(GradientDrawable.OVAL);
        knob.setColor(0xFFFFFFFF);
        knob.setSize(dp(26), dp(26));
        s.setThumb(knob);
        s.setSplitTrack(false);
        s.setBackground(null);
        s.setPadding(dp(24), dp(12), dp(24), dp(14));
        s.setProgress(value);
        return s;
    }

    /** The content under the menu pages. Alpha rather than visibility, so the terminal keeps focus. */
    private void behind(float alpha) {
        a.findViewById(R.id.content).animate().alpha(alpha).setDuration(180).start();
    }

    /** Rebuilds the theme page after the wallpaper was picked or removed. */
    void wallpaperChanged() {
        if (current != THEME) return;
        behind(a.wallpaper.active() ? 0 : 1);
        redraw();
    }

    private void hideIpSwitch(LinearLayout g) {
        final Switch sw = new Switch(a);
        sw.setChecked(a.hideIp());
        sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton b, boolean on) { a.setHideIp(on); }
        });
        row(g, "Hide IP", "Blur the IP address, for screen recording", "", TEXT, new Runnable() {
            @Override public void run() { sw.toggle(); }
        }).addView(sw);
    }

    /** A session block: tap to switch, hold for actions. */
    private void session(final MainActivity.Tab t) {
        boolean active = t == a.tab;
        LinearLayout g = group();
        row(g, t.title(), active ? "Active" : "Tap to switch · hold for options", active ? "●" : "›", TEXT, new Runnable() {
            @Override public void run() { a.switchTo(t); close(); }
        });
        if (active) {
            GradientDrawable d = card();
            d.setStroke(dp(2), ACCENT);
            g.setBackground(d);
        }
        g.getChildAt(0).setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) { actions(t); return true; }
        });
    }

    private void actions(final MainActivity.Tab t) {
        new Glass.Sheet(a, R.drawable.ic_terminal, t.title()).stacked()
                .button("Restart Session", Glass.NORMAL, new Runnable() {
                    @Override public void run() { a.restartSession(t); a.switchTo(t); close(); }
                })
                .button("Change Distro", Glass.NORMAL, new Runnable() {
                    @Override public void run() { pick(t); }
                })
                .button("Kill Session", Glass.DANGER, new Runnable() {
                    @Override public void run() {
                        a.kill(t);
                        redraw();
                    }
                })
                .button("Cancel", Glass.NORMAL, null)
                .show();
    }

    /** The distro selector: the Android shell and every installed distro, with the current one marked. */
    private void pick(final MainActivity.Tab t) {
        final Glass.Sheet sheet = new Glass.Sheet(a, Distro.icon(t.distro), "Change Distro").message(t.title());
        LinearLayout list = column();
        list.addView(option(sheet, t, null));
        for (Distro d : Distro.all(a)) {
            list.addView(option(sheet, t, d));
        }
        final int cap = dp(280);
        ScrollView scroll = new ScrollView(a) {
            @Override protected void onMeasure(int w, int h) {
                super.onMeasure(w, MeasureSpec.makeMeasureSpec(Math.min(MeasureSpec.getSize(h), cap), MeasureSpec.AT_MOST));
            }
        };
        scroll.addView(list);
        sheet.view(scroll).button("Cancel", Glass.NORMAL, null).show();
    }

    private View option(final Glass.Sheet sheet, final MainActivity.Tab t, final Distro d) {
        final boolean current = d == null ? t.distro == null : t.distro != null && t.distro.id.equals(d.id);
        LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(52));
        r.setPadding(dp(14), dp(8), dp(14), dp(8));
        GradientDrawable bg = Glass.fill(dp(18));
        if (current) bg.setStroke(dp(2), ACCENT);
        r.setBackground(bg);
        logo(r, Distro.icon(d));
        r.addView(label(d == null ? "Android Shell" : d.name, 16, TEXT), new LinearLayout.LayoutParams(0, -2, 1));
        if (current) r.addView(label("✓", 16, ACCENT));
        else if (d != null && !d.installed(a)) r.addView(label("Download", 13, ACCENT));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.bottomMargin = dp(8);
        r.setLayoutParams(p);
        r.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                sheet.dismiss();
                if (current) return;
                a.changeDistro(t, d);
                a.switchTo(t);
                close();
            }
        });
        return r;
    }

    /** Puts a distro logo at the start of a row. */
    private void logo(LinearLayout row, int icon) {
        ImageView i = new ImageView(a);
        i.setImageResource(icon);
        i.setColorFilter(TEXT);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(28), dp(28));
        p.setMarginEnd(dp(14));
        row.addView(i, 0, p);
    }

    /** Tapping an installed machine makes it the one new sessions use. */
    private void machines() {
        Distro def = a.defaultDistro();
        note("The selected machine is used by every new session.");
        logo(row(group(), "Android Shell", "Built in", def == null ? "✓" : "", TEXT, new Runnable() {
            @Override public void run() { a.setDefault(null); redraw(); }
        }), Distro.icon(null));
        for (final Distro d : Distro.all(a)) {
            final boolean installed = d.installed(a);
            boolean selected = def != null && def.id.equals(d.id);
            LinearLayout g = group();
            logo(row(g, d.name, installed ? "Installed" : d.info, selected ? "✓" : installed ? "" : "Download", TEXT, new Runnable() {
                @Override public void run() {
                    if (installed) {
                        a.setDefault(d);
                        redraw();
                    } else a.choose(d);
                }
            }), Distro.icon(d));
            if (installed) {
                row(g, "Factory reset " + d.name, "Back to a fresh install", "", RED, new Runnable() {
                    @Override public void run() { confirmReset(d); }
                });
                row(g, "Delete " + d.name, null, "", RED, new Runnable() {
                    @Override public void run() { confirmDelete(d); }
                });
            } else if (d.custom()) {
                row(g, "Remove from list", null, "", RED, new Runnable() {
                    @Override public void run() { Distro.removeCustom(a, d); redraw(); }
                });
            }
        }
        link(group(), "Add Distro from URL", ADD);
    }

    /** Rebuilds the current page in place, without a slide. */
    private void redraw() {
        host.removeAllViews();
        host.addView(build(current));
    }

    private void confirmReset(final Distro d) {
        new Glass.Sheet(a, R.drawable.ic_folder, "Factory reset " + d.name + "?")
                .message("Its files, packages and settings are erased and the image is downloaded again. "
                        + "Open sessions on it are closed. Your phone storage (/sdcard) is not touched.")
                .button("Cancel", Glass.NORMAL, null)
                .button("Reset", Glass.DANGER, new Runnable() {
                    @Override public void run() { a.resetDistro(d); }
                }).show();
    }

    private void confirmDelete(final Distro d) {
        new Glass.Sheet(a, R.drawable.ic_folder, "Delete " + d.name + "?")
                .message("All files and packages inside it will be lost.")
                .button("Cancel", Glass.NORMAL, null)
                .button("Delete", Glass.DANGER, new Runnable() {
                    @Override public void run() { a.deleteDistro(d); }
                }).show();
    }

    void sessionsChanged() {
        if (current == MENU) redraw();
    }

    /** Redraws the distro list after a delete has finished. */
    void refresh() {
        if (current == DISTROS) redraw();
    }

    private void link(LinearLayout g, String title, final int page) {
        row(g, title, null, "›", TEXT, new Runnable() {
            @Override public void run() { show(page, true); }
        });
    }

    private void section(String title, String notes) {
        row(group(), title, notes, "", TEXT, null);
    }

    private void release(String version, String notes) {
        row(group(), "Version " + version, notes, "", ACCENT, null);
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private TextView label(String s, int sp, int color) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        return t;
    }

    private GradientDrawable card() {
        return Glass.fill(dp(26));
    }

    private LinearLayout group() {
        LinearLayout g = column();
        g.setBackground(card());
        g.setClipToOutline(true);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(16);
        body.addView(g, p);
        return g;
    }

    private LinearLayout row(LinearLayout g, String title, String sub, String trailing, int color, final Runnable action) {
        if (g.getChildCount() > 0) {
            View line = new View(a);
            line.setBackgroundColor(0x26FFFFFF);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, 1);
            lp.setMarginStart(dp(16));
            g.addView(line, lp);
        }
        LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(52));
        r.setPadding(dp(16), dp(10), dp(16), dp(10));
        LinearLayout text = column();
        text.addView(label(title, 17, color));
        if (sub != null) text.addView(label(sub, 13, DIM));
        r.addView(text, new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(label(trailing, 16, trailing.equals("Delete") ? RED : ACCENT));
        if (action != null) {
            android.util.TypedValue v = new android.util.TypedValue();
            a.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, v, true);
            r.setBackgroundResource(v.resourceId);
            r.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View x) { action.run(); }
            });
        }
        g.addView(r);
        return r;
    }

    private EditText field(String hint, int type) {
        EditText e = new EditText(a);
        e.setHint(hint);
        e.setInputType(type);
        e.setTextColor(TEXT);
        e.setHintTextColor(DIM);
        e.setBackground(card());
        e.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(16);
        body.addView(e, p);
        return e;
    }

    private void note(String s) {
        TextView t = label(s, 13, DIM);
        t.setPadding(dp(16), dp(8), dp(16), 0);
        body.addView(t);
    }

    private int dp(int v) {
        return Math.round(v * a.getResources().getDisplayMetrics().density);
    }
}
