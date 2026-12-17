# Krypton

A terminal for Android 7.0+ (minSdk 24) that runs Linux distros without root. It also has a file
manager and a code editor. Written in Java with no third-party libraries.

Package: `com.justinelouise.krypton` · Version: 26.D.16 · Developer: JustineLouise

## Features

**Terminal**
- Real pseudo-terminal, so `nano`, `vim`, `less` and `htop` work.
- Several sessions, each on its own machine: the Android shell, Alpine, Debian, Ubuntu (24.04, 22.04),
  Kali NetHunter (Nano, Minimal, Full), Arch Linux ARM, openSUSE Leap, or a custom rootfs from an
  `https://` `.tar.gz` or `.tar.xz` link. Hold a session in the menu to restart or kill it.
- The prompt names the machine: `krypton@ubuntu24`, `krypton@arch`, `krypton@nethunter-nano`,
  `krypton@android`.
- Copy and paste: hold on the screen to select the word under the finger, drag to extend (hold the top
  or bottom edge to scroll), then tap **Copy**. **Paste** sends the clipboard to the shell, **All**
  selects the whole scrollback.
- Pinch to zoom, and a shortcut key row (ESC, CTRL, TAB, arrows, HOME, END, PGUP, PGDN and symbols).
- Startup dashboard with device, CPU, GPU, memory, storage, network and battery.

**Dock**
The small bar above the shortcut keys switches between the four tabs. The dot under an icon marks
the tab you are on.

**File Manager**
- Locations: Krypton, Internal Storage, Emulated (`/storage/emulated`) and Device Root (`/`).
  Any folder below them can be opened.
- Krypton opens straight in the home of the session on screen: the distro's `/root`, or `home` for
  the Android shell. The folders above it (`distros`, the app's `files`) are one tap back.
- Tap a folder to open it, tap a text file to edit it, hold a file or folder for its details and
  **Copy path**. Tapping the path under the title copies it too.
- **+** creates a file or a folder in the open folder. Type the full name, such as `notes.txt` or `app.py`.
- Files have an icon by type (`.py`, `.js`, `.ts`, `.html`, `.css`, `.json`, `.md`, `.sh` and more).
- Pinch to zoom the list, the same way as in the terminal.

**Web Preview**
- Looks for a web server on the phone (a distro shares the phone's network, so a server started in
  the terminal is on `127.0.0.1`). It checks the common ports (3000, 5000, 5173, 8000, 8080 ...) and
  every port something is listening on, and counts a port as a website only if it answers with HTTP.
  Hold the address to copy the page link.
- A website is shown in the page. If there is none, the page says so, and it checks again every few
  seconds while open. **↻** reloads and rescans. With several servers, tap the address to switch.
- Plain HTTP is allowed (`usesCleartextTraffic`), because local servers have no HTTPS.

**Code Editor**
- Line numbers, colours for comments, strings, numbers and common keywords, and a Save button.
- Opens text files up to 1 MB. Binary files show their details instead.
- Select, copy and paste with the Android text menu (hold on the text).
- Pinch to zoom the text.
- **Format** runs Prettier on the text (JS, TS, JSX, TSX, JSON, CSS, SCSS, HTML, Vue, Markdown, YAML,
  GraphQL). Prettier is not built in: it runs inside the distro of the session on screen, so that distro
  needs `nodejs`, `npm` and `npm i -g prettier`.
- Colours are applied up to 300,000 characters; larger files open without them.

## Storage access

`cd /sdcard` works in the Android shell and inside every distro (the device storage is mounted at
`/sdcard` in the distro).

Krypton asks for access on first launch:
- Android 11 and newer: the "All files access" screen in Settings.
- Android 10 and older: the usual storage permission dialog.

If you decline, open File Manager and tap **Allow access to all files**. Without it, Internal
Storage and `/sdcard` cannot be read.

## Build (Termux, arm64)

    pkg install aapt apksigner d8 openjdk-17 clang proot   # once, if not already present
    ./build.sh          # -> krypton.apk

proot (GPL-2.0) and libtalloc are copied from your Termux into the APK; keep their licences in
mind if you distribute it. Distros live in the app's private storage.

Keep `krypton.keystore`: APKs signed with another key cannot update an installed Krypton.

Source rules:
- No lambdas or method references (dx cannot desugar them below API 26).
- `targetSdk` stays 28: from 29 Android forbids running downloaded binaries.

## Tests (host)

    javac -d test/out app/src/com/justinelouise/krypton/{Term,Pty,Xz}.java test/Tests.java
    gcc app/jni/pty.c -o test/out/pty -lutil
    java -cp test/out com.justinelouise.krypton.Tests test/out/pty

The tests cover the terminal emulator, the pty helper and the `.xz` reader (needs `xz` on the host).
The interface has no automated tests.

## Source layout

| File | Role |
| --- | --- |
| `MainActivity.java` | Sessions, shortcut keys, dock, storage permission |
| `TermView.java`, `Term.java`, `Pty.java`, `jni/pty.c` | Terminal view, emulator and pty helper |
| `Distro.java`, `Xz.java` | Downloading, installing and entering distros with proot; reading `.tar.xz` images |
| `Dashboard.java` | Startup system monitor |
| `Pages.java` | Menu, distro manager, changelog, about |
| `FileManager.java` | File manager tab |
| `CodeEditor.java` | Code editor tab |
| `WebPreview.java` | Web preview tab |
| `Glass.java` | Glass look and the shared dialog |

## Regenerate icons

    python3 make_icons.py logo-source.png

## Changelog

**26.D.16** (first release)

**Terminal**
- Real pseudo-terminal, so nano, vim, less and htop work; full-screen programs scroll with a swipe.
- 16, 256 and true colors, bold, italic, underline; box lines are drawn as strokes so tables and prompts join without gaps.
- 2000 lines of scrollback with flick scrolling; typing jumps back to the bottom.
- Pinch to zoom the text; the size is remembered.
- Prompt names the machine: krypton@ubuntu24, krypton@arch, krypton@nethunter-nano, krypton@android.
- Startup screen: Krypton logo, then device, Android version, kernel, uptime, CPU, GPU, shell, package count, RAM, swap and storage bars, network, battery, date.
- Hide IP blurs the network address with soft moving blobs, for screen recording; the real text is never drawn.
- bash in distros that have it, so arrow keys, history and Tab work as in Termux.

**Copy and paste**
- Hold to select a word, drag to extend; hold the top or bottom edge to scroll while selecting.
- Drag handles at both ends of the selection; scroll with the selection kept, tap to clear it.
- Copy, Paste and All (whole scrollback) in a bar above the finger.
- Commands that wrapped onto several lines copy as one line.
- Paste waits for Enter instead of running line by line; in shells without bracketed paste the lines are joined with ;.
- Text pasted from the keyboard clipboard is handled the same way.

**Shortcut keys**
- ESC, CTRL, ALT, TAB, arrows, HOME, END, PGUP, PGDN and / - | ~.
- CTRL and ALT stay armed for one key; with arrows they send word-jump keys like CTRL+left.
- Hold an arrow to repeat it.
- Hardware keyboards work: Ctrl combinations, arrows, Tab, Esc, Enter.

**Sessions**
- Several sessions, each on its own machine; the session name is shown under the app title.
- A new session takes the lowest free number.
- Hold a session in the menu to Restart it, Change Distro or Kill it.
- Menu also has Restart Session and Clear Terminal.
- Typing exit closes that session; closing the last one closes the app.
- A shell that dies before any input keeps its screen so the error can be read, then waits for Enter.
- Sessions keep running when the app is closed: a notification shows how many are running and has an Exit button.

**Distros**
- Android Shell is built in and needs no download.
- Alpine 3.25, Debian 13 slim, Ubuntu 24.04, Ubuntu 22.04, Kali NetHunter (Nano, Minimal, Full), Arch Linux ARM, openSUSE Leap 15.6.
- Add your own .tar.gz or .tar.xz rootfs from an https link; remove it from the list later.
- No root needed (proot); arm64 devices only.
- Download progress is shown in the session; the SHA-256 is checked where the distro publishes one.
- Choose the default machine for new sessions.
- Factory reset erases a distro and installs a fresh copy; Delete removes it.
- DNS and apt are set up so installs work without prompts.
- cd /sdcard works in the Android shell and in every distro.

**Dock**
- Bar above the shortcut keys: one icon per session with its distro logo, then File Manager, Code Editor and Web Preview.
- Tabs slide sideways; icons grow under the finger; swipe down to hide the dock and swipe up on the handle to bring it back.

**File Manager**
- Locations: Krypton, Internal Storage (free space shown), Emulated and Device Root.
- Krypton opens in the home of the session on screen: the distro's /root, or home for the Android shell.
- Tap a folder to open it, tap a text file to edit it, hold either for details and Copy path; tap the path under the title to copy it.
- + creates a file or a folder.
- Icons by file type: py, js, ts, jsx, tsx, html, css, json, md, sh, java, kt, c, c++, go, rs, php, rb, xml, yml, sql, lua, txt, log.
- Pinch to zoom the list.
- Asks for all-files access when needed and offers it again from the Locations page.

**Code Editor**
- Line numbers, colors for comments, strings, numbers and common keywords of many languages.
- Save button; asks Save, Discard or Cancel before opening another file with unsaved changes.
- Opens text files up to 1 MB; binary files show their details instead; colors up to 300,000 characters.
- Format runs Prettier from the distro of the session on screen (JS, TS, JSX, TSX, JSON, CSS, SCSS, LESS, HTML, Vue, Markdown, YAML, GraphQL) and says when it is missing or the text is already formatted.
- Pinch to zoom; select, copy and paste with the Android text menu.

**Web Preview**
- Finds a web server running on the phone, such as one started in the terminal, and shows it.
- Checks the common ports (3000, 3001, 4000, 4200, 5000, 5173, 8000, 8080, 8081, 8888, 9000, 80) and every port something is listening on; a port counts only if it answers with HTTP.
- Looks again every few seconds while no server is found; reload and rescan with the reload button.
- With several servers, tap the address to switch; hold it to copy the link; back goes back inside the page.
- Plain HTTP is allowed for local servers.

**Theme and look**
- Theme color from six swatches or a hue slider, applied to every screen.
- Wallpaper from a photo (kept upright, copied into the app) or a looping video with optional sound.
- Blur slider for the wallpaper (video blur needs Android 12 or newer); Remove Wallpaper and Reset Theme.
- Glass look on the header, menu, dock, keys, file manager, editor and dialogs, with slide and press animations.

**App**
- Android 7.0 or newer; Menu has Changelog and About.
- Asks for all-files access on first launch so /sdcard works.
- No third-party libraries.
