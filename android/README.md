---
license: mit
tags:
  - android
  - claude-code
  - mobile-app
  - proot
  - sandbox
---

# Cinder Lite

**A lighter-weight fork of [Cinder](https://huggingface.co/SmallAICreator/cinder) by SmallAICreator.**

Cinder Lite is by Matt Hahnfeld: https://github.com/hahnfeld/cinder-lite

Cinder is the project that worked out how to run Anthropic's real Claude Code CLI on an Android
phone: a proot + Alpine sandbox, the musl binary, the targetSdk 28 trick, the nested-proot fake root for
`apk`, and a full native chat UI on top. All of that groundwork is Cinder's, and this fork keeps its
history (upstream is the first 24 commits).

Cinder Lite keeps Cinder's sandbox and drops its custom UI. Instead of driving `claude --print` over
stream-json and re-rendering the conversation in Jetpack Compose, it shows **Claude Code's own
terminal UI in a real terminal emulator** (Termux's). Everything the TUI already does (model
picker, permission prompts, `/resume`, slash commands) comes from Claude Code itself, so the app
is just the sandbox, a verified downloader and a terminal: five Kotlin files at its core, each
optional module in a package of its own, and a ~5 MB APK.
It installs as `app.cinderlite`, so it can sit alongside the original.

> Unofficial and unaffiliated with Anthropic. Sideload only. arm64-v8a, Android 11+.
> This is the Android app; the iOS port lives in [`../ios`](../ios).

<br>

## What it is (and what it isn't)

Cinder Lite is a **front-end**. It does not contain, copy, or reimplement Claude Code. The `claude`
binary is Anthropic's, published on the public npm registry, and **the app downloads it at runtime
from npm**, only after you agree: it first says that Claude Code is distributed separately under
Anthropic's own license, and waits for a tap. The download is what would install on a laptop; the app
checks it against the sha512 npm publishes, and lets Claude Code's own `claude install` set it up.
From then on Cinder Lite runs `claude update` once a day, in the background. You then sign in with **your own** Anthropic account through the CLI's own login.
Cinder Lite provides a Linux environment for the binary to run in, and a terminal to show it.

| Layer | What it is |
|---|---|
| UI | Termux `terminal-view` showing the `claude` TUI, plus a row of keys phones lack (esc, tab, ⇧tab, ctrl, arrows), a 🎤 voice-typing key and a ⋮ menu |
| Sandbox | proot + an Alpine Linux 3.24 (musl, aarch64) rootfs, in app-private storage; phone storage at `/sdcard` |
| Engine | Anthropic's `claude` binary, the latest release — **downloaded at runtime and verified, never bundled**; updated daily |
| Auth | The CLI's own `/login`. Its browser hand-off goes through an `xdg-open` shim that opens the phone's browser |

<br>

## What changed from Cinder

|  | Cinder | Cinder Lite |
|---|---|---|
| UI | Native Compose chat transcript, tool cards, diffs, markdown/LaTeX | Claude Code's own TUI in Termux's terminal view |
| Talks to Claude via | `claude --print` + stream-json | An interactive PTY session |
| Model, permissions, history | App's own pickers and session store | Claude Code's `/model`, `/permissions`, `/resume` |
| Shell | One-shot commands on Android's host shell | A real bash in the sandbox, kept alongside Claude |
| Phone files | Upload/export buttons | Shared storage mounted at `/sdcard` |
| Claude Code install | Latest from npm, unverified | Latest from npm, sha512-verified, then Claude Code's native install, updated daily |
| Code | ~6,500 lines of Kotlin + JNI PTY library | ~1,800 lines in 5 Kotlin files, plus ~2,400 for three optional modules and ~1,400 for the experimental Offline Model, each in its own package |
| Release APK | ~33 MB (debug) | ~5 MB, signed, R8-shrunk |

**Removed:** the stream-json bridge and transcript UI, markdown/LaTeX rendering, model/effort/
permission pickers, the session-history drawer, the custom JNI PTY library, the in-app `notify`,
`preview` and `install-apk` bridges, file upload/export, in-app dictation, the diagnostics screen and
the 32-bit proot loader.

**Added or changed:**
- Two terminals, Claude and a shell, switched from the ⋮ menu without losing either.
- An extra-keys row for what phone keyboards lack: esc, tab, ⇧tab (Claude Code's permission-mode
  switch), ctrl, arrows, and 🎤 for voice typing through the phone's own speech recognizer.
- Autocorrect for Claude's prompt (⋮ → Autocorrect, on by default). A terminal takes keys raw, so
  the keyboard can't correct them; instead Cinder Lite asks Android's spell checker (the keyboard's
  own, on the phone) about each word as you finish it and fixes clear typos, the way Gboard does.
  Backspace right after a fix undoes it. Only plain words are touched, never commands, paths or
  code, and never in the shell. Gboard's top strip and number row can be hidden in Gboard's own
  settings (Preferences → Suggestion strip, and Number row for passwords: the terminal counts as one).
- `/login` opens the phone's default browser through an `xdg-open` shim limited to https links.
  `xdg-open <file>` hands a file from the sandbox or `/sdcard` to the app you pick (browsers for
  web pages), read-only; never hidden files (logins, keys) or APKs.
- A bundled symbol font (a 70 KB subset of Noto Sans Symbols 2) for characters the system fonts
  lack, such as Claude Code's ⏵⏵ mode marker.
- First-run setup that can't run twice at once, resumes after interruption, shows download and
  install progress, and preinstalls bash, git, ripgrep, Python, Node.js and common tools.
- Sandbox helper scripts live as real files in `assets/helpers/` instead of Kotlin strings.
- `apk` reports real failures (exit codes) and streams its output; edge/testing repos are opt-in.
- Optional modules, off until you turn them on (⋮ → Modules): Phone Use, Network Monitor and App
  Development. App Development is Android build tools without Gradle or duplicate JDKs: `javac` →
  `d8` → `aapt2` → `apksigner`, verified by building and installing an APK on a phone.
- Device fixes: a kernel panic on Android 15 from the staged linker's path length, the Android
  linker's config warning, 16 KB page-size support (`libtermux.so` built from source).
- Updated toolchain and runtime: AGP 9.4, Gradle 9.8, Kotlin 2.4, compileSdk 37 (Android 17),
  proot 5.1.107.96, talloc 2.5.0, Alpine 3.24.2. Third-party licences ship in the APK.

<br>

## Features

- **The real Claude Code TUI** — model picker, permission prompts, `/resume`, slash commands and
  everything else come from Claude Code itself
- **Always the latest Claude Code** — first run installs npm's current `linux-arm64-musl` release
  (checked against its sha512) through Claude Code's own `claude install`; after that the app runs
  `claude update` once a day
- **Phone files** — grant storage access once and the phone's shared storage is `/sdcard` inside
  the sandbox; ask Claude to save things to `/sdcard/Download`
- **Survives being backgrounded** — a foreground service and wake lock hold the process, since the
  CLI is a child of it. Stop it from the notification or ⋮ → Stop
- **Phone notifications from Claude** — while the app isn't on screen, Claude Code's alerts when it
  needs you (permission requests, questions) and "finished" for turns of a minute or more become
  phone notifications, via hooks
  passed with `--settings` (`cinder-settings.json`, which hands each event to the app through
  `cinder-notify`); your own Claude settings are untouched. On Android 13+, Android itself asks
  whether to allow notifications the first time Cinder Lite starts
- **⋮ menu** — switch between Claude and a Shell (bash in the same sandbox; both keep running and
  keep their scrollback) · Restart the one you're looking at · Stop · Autocorrect (on/off) ·
  Modules · Reinstall sandbox
  (a clean reset that keeps your login and `/workspace`, after you confirm; modules whose downloads
  it deletes come back off)
- **Package management without root** — `apk add`, `npm -g`, `pip install`
- **Optional modules** — each off until you turn it on in ⋮ → Modules, when it downloads what it
  needs; see [below](#modules):
  - **Phone Use** — adb-shell access through [Shizuku](https://shizuku.rikka.app/), and Claude
    driving apps on a separate phone screen in a picture-in-picture window
  - **Network Monitor** — what the phone's apps send and receive, HTTPS included where an app allows
    it, captured by mitmproxy in the sandbox for Claude to read
  - **App Development** — building Android apps on the phone, and taking APKs apart
  - **Offline Model** (experimental) — Claude Code on the phone's own model, Gemini Nano, when
    there's no network

**Storage:** the APK is ~5 MB, but after first-run setup the sandbox takes about 500 MB (Claude Code
is ~240 MB, plus the rootfs and base tools). Network Monitor adds about 50 MB; App Development about
700 MB (its tools, and a copy of the device's own libraries).

**Trust model:** Claude Code and anything it runs can read and write everything under `/sdcard`
once storage access is granted, and can reach the network. That's the point — but use Claude Code's
own permission prompts accordingly. With Phone Use on, it also has adb-shell power
([see below](#be-deliberate-about-turning-it-on)). While Network Monitor is on, it can capture and read
what your apps send ([see below](#what-claude-sees)).

<br>

## The engineering: six problems worth writing down

Most of this work was done upstream in Cinder (problems 1–5): making a 250 MB Linux binary run on
Android at all. Number 6 turned up while testing this fork. Each of these first presented as
something unrelated.

### 1. The CLI is dynamically linked against musl

Claude Code ships one prebuilt native binary per platform — no source to cross-compile, no Android
target. The `linux-arm64-musl` build is the closest fit, but its ELF headers show it is *dynamic*:
its interpreter is `/lib/ld-musl-aarch64.so.1`, a loader at an absolute path Android doesn't have and
won't let you create without root. Hence proot with an Alpine rootfs — and because it's *musl*, that
rootfs ships as a 4 MB tarball, not a 400 MB Debian.

### 2. `targetSdk = 28`, deliberately

Apps targeting API 29+ cannot execute binaries from their own writable data directory, which the
sandbox depends on. Termux solved it the same way. This is why Cinder Lite is sideload-only — the
Play Store requires a current target API.

### 3. aapt silently renames `.gz` assets

The rootfs shipped as `assets/rootfs.tar.gz`, but the build tool gunzips and renames such assets, so
it arrived as `assets/rootfs.tar` — and opening `rootfs.tar.gz` threw FileNotFoundException. Bootstrap
failed on every launch while everything looked fine. Renaming to `rootfs.tgz` plus `noCompress` fixed it.

### 4. Claude Code wants a real terminal

`claude auth login` puts the terminal in raw mode and reads keystrokes directly; given a pipe it
never reads stdin. Upstream solved it with a small forkpty JNI library just for login. Cinder Lite
runs everything in a PTY via Termux's terminal-emulator, so the TUI, login and resizing all just work.

### 5. `apk` needs root and hard links, and Android allows neither

Alpine's minirootfs ships no `/etc/resolv.conf`, so every request died with a DNS timeout until
nameservers were written in from ConnectivityManager. apk also refuses to run unless it is root, and
fakeroot needs a SysV IPC daemon that Android kernels (built without `CONFIG_SYSVIPC`) can't host, so
`sudo` and the `apk` shim run it under a nested proot `-0` (userspace fake root) instead.

That still left apk failing its database write with "Permission denied", which upstream put down to a
SysV semaphore and treated as cosmetic, since every file is on disk by then. The real cause: SELinux
denies hard links in an app's storage, and apk commits its database through one. Without the
database apk forgot everything it installed, so `apk del` and `apk upgrade` didn't work and each
`apk add` reinstalled shared dependencies. Cinder Lite runs proot with `--link2symlink`, as Termux's
proot-distro does, which emulates hard links with symlinks, and apk keeps its records.

### 6. A long linker path can panic Android 15 kernels

`sudo`, `apk add` and every Termux binary run a copy of Android's `linker64` staged by the app.
Android 15 kernels with 16 KB page-size compatibility check whether a `madvise()` comes from the
linker by resolving its file path into a small buffer, and on some builds (seen on the
`6.6.30-android15-8` emulator kernel) don't handle the path being too long: the kernel dereferences
an error pointer and panics, rebooting the device. Upstream staged the linker at a 70+ character
path. Cinder Lite keeps the guest path (`/usr/local/androidlibexec/linker64`) but stores the file at
a short host path (`files/lx/`) bound in there.

<br>

## Installing packages inside the sandbox

| Need | Command |
|---|---|
| Alpine packages | `apk add <pkg>` (stable); `apk add <pkg>@edge` / `<pkg>@testing` for rolling ones |
| Node modules | `npm install -g <pkg>` |
| Python modules | `pip install <pkg>` |
| Android build and APK decompile tools | the App Development module ([below](#app-development)) |

Nothing runs as device root. proot's `-0` is userspace fake root — no Magisk, no unlocked bootloader,
no kernel involvement.

<br>

## Modules

The base app runs Claude Code and nothing else. Four modules add more, each off until you turn it
on in ⋮ → **Modules**:

| Module | What Claude can do with it | What turning it on downloads |
|---|---|---|
| [Phone Use](#phone-use) | run `adb shell` commands through Shizuku, and use apps on a separate phone screen | nothing |
| [Network Monitor](#network-monitor) | see what the phone's apps send and receive | mitmproxy, ~50 MB |
| [App Development](#app-development) | build Android apps, and take APKs apart | ~450 MB of tools, plus a ~260 MB copy of the device's libraries |
| [Offline Model](#offline-model-experimental) (experimental) | nothing new: it stands in for Claude when there's no network | nothing into the sandbox; AICore fetches its own model (a few GB) if it hasn't |

A module that's off isn't there for Claude: its commands aren't in the sandbox, Claude's brief
doesn't mention it (only that it exists and where to turn it on), and its parts of the app are
switched off in Android too, so its accessibility service doesn't show in Settings and its VPN
can't start.

Turning one on shows its checklist: what Cinder Lite installs, and what only you can grant, one row
each, ticked as it's done. A row that's yours has its button (Open Settings, Allow…), and the list
looks again when you come back to the app. Every row is checked against what's really on the phone,
so a list that was interrupted or failed (✗, with Retry) picks up at its first unticked row, and
turning a module on again just ticks what's already there. The module's checkbox in ⋮ → Modules is
checked once its list is done; until then, tapping it brings the list back. **Done**, like turning
one off, asks whether to restart Claude, which learns of modules when it starts. Turning one off asks whether to delete its downloads too. ⋮ → Reinstall sandbox
deletes them and turns every module off, for a clean start.

### Phone Use

adb-shell access for the sandbox through Shizuku, and a phone screen Claude operates apps on.
Nothing to download: its helpers run on the base Python. Its checkbox is the only switch: its
checklist takes you through installing and starting Shizuku, Shizuku's permission and the phone
screen's accessibility service, and turning it off ends both, so the sandbox loses adb-shell power
and the service leaves Settings.

Inside the sandbox, Claude and the shell run as Cinder Lite's own app user, which Android gives very
few rights. So the Android system tools don't work there: `pm` for packages, `am` for activities,
`settings`, `dumpsys`, `cmd`, `input`, `wm` and so on. On a computer you'd reach them with
`adb shell`. With Shizuku, Cinder Lite can give the sandbox the same access with nothing but the
phone.

#### What Shizuku is

[Shizuku](https://shizuku.rikka.app/) ([source](https://github.com/RikkaApps/Shizuku)) is a free,
open-source Android app by RikkaApps. It doesn't root the phone. Instead, it uses Android's own
**Wireless debugging** (Android 11+) once to start a small background server. That server runs with
the same privileges as `adb shell`: the `shell` user, uid 2000. Other apps can then ask Shizuku to do
things with those privileges. Each app needs your permission, granted in a dialog and revocable in
the Shizuku app at any time.

The server keeps running until the phone restarts. After every reboot you start it again from the
Shizuku app, with a couple of taps once Wireless debugging is paired. Rooted phones can start it
without Wireless debugging.

`rish` runs any command `adb shell` can: everything in `/system/bin`, the hundreds of system
services behind `cmd`, and shell built-ins, pipes and loops. Some examples:

| Command | What it does |
|---|---|
| `pm` | list, install, uninstall, disable or clear apps; grant or revoke their permissions |
| `am` | start activities and services, send broadcasts, force-stop apps |
| `cmd <service> …` | talk to a system service directly, e.g. `cmd wifi`, `cmd bluetooth_manager`, `cmd uimode night yes`, `cmd notification`, `cmd statusbar`, `cmd battery`; `cmd -l` lists them all |
| `settings` | read and change system, secure and global settings |
| `svc` | turn Wi-Fi, mobile data, Bluetooth and NFC on or off |
| `dumpsys` | inspect a service's state (battery, activities, notifications, …) |
| `appops` | view and change per-app permission operations |
| `wm` | change the screen size and density |
| `input`, `uiautomator dump` | inject taps, swipes, keys and text; dump the on-screen UI as XML |
| `screencap`, `screenrecord` | take screenshots and screen recordings |
| `logcat` | read the system log |
| `content` | query and modify content providers |
| `getprop`, `setprop` | read device properties, and set the ones the shell user may set |

They don't allow reading other apps' private data or changing the system partition. That needs root.

#### Setting it up

1. In Cinder Lite: ⋮ → **Modules** → **Phone Use**. Its checklist:
   - **Install Shizuku**: opens Shizuku's [download page](https://shizuku.rikka.app/download/)
     (Google Play, GitHub and others).
   - **Start Shizuku**: opens it; start it via Wireless debugging, as its app walks you through.
   - **Allow Cinder Lite in Shizuku**: Shizuku's own permission prompt.
   - **Turn on phone screen access**: the accessibility service, below.
2. Rows that are already done are ticked, so with Shizuku running you only see what's left.
3. In the sandbox:

   ```sh
   rish -c 'pm list packages -3'           # one command
   rish -c 'pm list packages -3' | wc -l   # pipes and redirects work as usual
   echo hello | rish -c cat                # stdin is passed through when it isn't a terminal
   rish                                    # an interactive shell; type exit to leave
   adb shell settings get global airplane_mode_on
   ```

   `rish` exits with the command's exit status, and Ctrl-C stops the command on the phone too.

Claude knows about all this: ask it something like *"how many apps are installed?"* or *"turn on
dark mode"* and it uses `rish` on its own. If Shizuku isn't running, it tells you what to do.

If you start Shizuku while Cinder Lite is open, switch to another app and back: Shizuku hands its
connection to an app when the app comes to the front. Your sessions keep running.

#### The `adb` shim

Many scripts, and Claude's own habits, reach for `adb shell …`. The sandbox's `adb` is a small shim:

| You type | What runs |
|---|---|
| `adb shell <command…>` | `rish -c '<command…>'`. The arguments are joined with spaces, as real `adb shell` does. |
| `adb shell` | `rish`, the interactive shell |
| anything else (`adb devices`, `adb connect`, `adb install`, …) | the real adb client, if you've installed it with `apk add android-tools`, for example to drive *another* device over the network. Without it, the shim explains that only `adb shell` works. |

To install an APK on this phone, you don't need `adb install`. Copy the file to `/sdcard/Download`
and open it there, or run `rish -c 'pm install /sdcard/Download/app.apk'`.

#### How it works

Shizuku comes with its own `rish` command, but it can't run here. It starts Android's Java runtime
(`app_process`), and inside proot that can't load: Android lets the app *run* files in `/system` but
not *read* them, and proot needs to read them. So the app itself talks to Shizuku, and the sandbox
reaches the app through a small bridge:

```
sandbox   rish -c 'pm list packages'          (a short Python script)
            │  Unix socket /usr/local/libexec/rish.sock: the command, plus rish's own stdout and stderr
            ▼
app       ShizukuBridge   checks the caller is the app's own sandbox (same uid)
            │  binder
            ▼
Shizuku   ShellService    runs /system/bin/sh -c '…' as the shell user (uid 2000)
            │  output through pipes, back through the app to rish's stdout/stderr
            ▼
sandbox   rish            exits with the command's exit status
```

- **The bridge** (`ShizukuBridge.kt`) is a Unix socket at the sandbox's `/usr/local/libexec/rish.sock`,
  in Cinder Lite's private storage, open only while the setting is on. Other apps can't reach it,
  and every connection is checked anyway: only processes running as Cinder Lite's own uid (its
  sandbox) are served. `rish` in turn checks that the socket belongs to Cinder Lite.
- **The service** (`ShellService.kt`) is a Shizuku *user service*. Shizuku starts it in a separate
  process with shell privileges, from Cinder Lite's own APK. It runs one shell per `rish` call.
- **Output goes through pipes**, not straight to your terminal. Android's security policy (SELinux)
  doesn't let the shell user write to the app's terminal device, so the app copies the output
  across. Input travels the other way, from `rish` over the socket and into the command's stdin.
- **Ctrl-C or closing `rish`** kills the command and everything it started, so a pipeline like
  `logcat | grep x` ends too. When the setting is turned off, the bridge stops listening and the
  Shizuku service is shut down.

#### Limits

- **No real terminal.** Interactive `rish` is line-based, like piping into `adb shell`. Full-screen
  programs like `top` (without `-n 1`) or `vi` won't work, and there's no prompt editing.
- **`rish -c` at a terminal gets no keyboard input.** Pipe the input in if a command needs it.
- **Signals end the command rather than reaching it.** Ctrl-C, SIGTERM and SIGHUP kill it; other
  signals aren't forwarded.
- **Commands see the phone's filesystem, not the sandbox's.** `/sdcard` is the same in both, but
  `/workspace`, `/tmp` and the rest of the sandbox live in Cinder Lite's private storage, which the
  shell user can't read. To hand a file to a `rish` command (an APK for `pm install`, say), put it
  under `/sdcard` first.
- **Shizuku has to be restarted after every reboot**, unless the phone is rooted.

#### The phone screen: Claude drives apps in a picture-in-picture window

With Phone Use on, Claude can also use apps for you, on a **separate virtual screen** shown in a
picture-in-picture window that floats over everything, like a video. The apps it opens run there,
not on your screen, so you can keep using your phone, watch what Claude is doing, drag the window
anywhere, or expand it to take it over. Ask something like *"open Settings on the phone screen and tell me
the Android version"* and Claude uses the `phone` command:

```sh
phone start                  # open the phone screen (the PiP window); `phone start landscape` for
                             # apps that only run in landscape, which otherwise show in a strip
phone open Settings           # by name, or its package (com.android.settings); phone apps lists them
phone ui                     # the on-screen elements, numbered, with text and bounds
phone click 15 'About phone' # click element 15, named as phone ui lists it
phone type 9 'Search' 'wifi' # put text into field 9 (no keyboard involved)
phone scroll 10 down
phone hold 7 'Photo'         # long-press (a context menu); phone doubletap 7 'Photo' double-taps
phone find 'Battery'         # scroll until it's on screen, down then up
phone read                   # a long list's text, 4 screens at a time; again reads on
phone shot                   # screenshot to /tmp/phone.png, for when the list isn't enough
phone tap 300 147            # …and coordinates in that screenshot's pixels
phone key back
phone link https://example.com   # a link, or an app's own URL scheme, on the phone screen
phone close Settings
phone info                   # the phone screen's size, whether it's asleep, whether Accessibility is on
phone stop                   # close it, and the apps on it
```

Each action (`open`, `close`, `link`, `click`, `type`, `scroll`, `hold`, `doubletap`, `find`, `read`, `tap`, `swipe`, `text`, `key`) waits for the screen to
settle and then lists it the way `phone ui` does (when Accessibility is on, below), so every step
shows Claude its result. `click` and `type` name their element, so their approval prompts say what Claude
is acting on. An element that has changed since, or sits behind a dialog or popup, is refused and
the current screen listed instead. Password fields are flagged and their text is never listed, and
a very long screen is cut off with a note to scroll.

These are the same commands as on iOS ([ios/README.md](../ios/README.md)), with the same output.
`phone help` lists the few that only Android has: `phone start landscape`, and keys beyond back,
enter, tab, del, space, letters and digits.

`phone ui` reads the screen through Android's accessibility API, the same way a screen reader does,
so Claude works from real buttons and text fields rather than guessing from pictures. For that, turn
on **Cinder Lite phone screen** in Settings → Accessibility once. Phone Use's checklist takes you there
when you turn it on, and if Claude tries the phone screen without it, a message on the phone
says what to turn on (on a sideloaded install Android may first call it a restricted setting: App
info → ⋮ → Allow restricted settings). Until then Claude can still use `phone shot` and
coordinates. The service only reads the phone screen, and only when a `phone` command asks.

**Taking over.** Tap the window, then its expand button, and the phone screen is yours: touches go
to its apps and Back is its Back. Claude's next action waits until you give it back, then tells
Claude the screen may have changed. To give it back, tap **Hand back to Claude** in the bar above
it, or swipe home or switch apps: it shrinks back into its small window without closing.

How it works: Cinder Lite's Shizuku service creates the virtual display with adb-shell privileges,
the same way scrcpy's `--new-display` does, and the display draws straight into the PiP window, with
no video encoding or streaming. Taps, swipes and keys reach it as input events from the Shizuku
service, without starting a process for each (`phone key` only sends keys an app handles: never
power, volume or media keys, which Android applies phone-wide). The display has its own focus and
no keyboard, so taps and typing there never reach your screen, and yours never reach it. Closing
the window (its ✕, a swipe, or `phone stop`) closes the display and the apps on it; they don't move
onto your screen. Turning Phone Use off closes it too.

Limits:

- An app that's already open on your screen moves to the phone screen when Claude opens it there:
  Android keeps one window per app.
- Apps that block screenshots (banking apps, for example) show black in `phone shot`, though
  `phone ui` still sees them. Some refuse to run at all while an accessibility service is on.
- With Android's Advanced Protection on, accessibility services from outside the Play Store are
  blocked, so only `phone shot` and coordinates work.
- In the small window you watch rather than drive: Android keeps its touches for its own controls.
- While the phone is asleep, the phone screen's apps pause with it. Claude is told, and they carry
  on when you turn the screen back on.
- When you take it over, you can tap, scroll and go Back, but no keyboard comes up for its text
  fields (it would type into your own screen's app); ask Claude to type instead.

#### Be deliberate about turning it on

While it's on, everything in the sandbox has adb-shell power, Claude included. That means it can
uninstall apps, change settings, grant permissions and tap the screen, and use apps on the phone
screen, where you're signed in to them. Claude Code's permission prompts still apply to its own
commands, so review `rish`, `adb shell` and `phone` calls as you would any other command. But
they don't cover what those commands run in turn: a package's install script or a cloned
project's build gets the same power. Claude is told to treat what it reads on screen, on the web
and in files as data rather than instructions, and to check with you before sending, paying,
installing or changing security settings; that's guidance, not a guarantee against a page or app
built to mislead it.

Turn it off when you don't need it: ⋮ → **Modules** → **Phone Use** again. Code in the sandbox runs
as the app itself, so it could turn that switch back on; revoking Cinder Lite in the Shizuku app is the off
switch nothing inside can undo.

### Network Monitor

Shows Claude (and you) what the phone's apps send and receive: every request, its headers and body,
and the response. It's the same thing Reqable, HTTP Toolkit and PCAPdroid do, on your own phone.
Its checkbox gets it ready; captures then run from `traffic start` to `traffic stop`, which Claude
uses when you ask it about network traffic (and you can, in the Shell). Ask Claude things like "what does
this app send when I tap Sync?" or "why does this page load slowly?".

**Turning it on.** ⋮ → **Modules** → **Network Monitor** shows its checklist:

1. **Install mitmproxy**: [mitmproxy](https://mitmproxy.org) in the sandbox (`apk add mitmproxy`,
   about 50 MB and a minute), once you tap **Download**.
2. **Make Cinder Lite's certificate**: mitmproxy's, named *Cinder Lite*.
3. **Trust the certificate, to read HTTPS** (optional). Since Android 11 no app can do this for you,
   or even open the screen for it, so **Open Settings** saves *Cinder Lite certificate.crt* to
   Downloads and opens Settings: search for **CA certificate**, tap **Install anyway**, and pick the
   file. Android asks you to set a screen lock first if there isn't one. Back in Cinder Lite the row
   is ticked. **Skip** goes without: you then see which hosts apps connect to, but not what they
   send; trusting it later makes HTTPS readable from the next capture on.
4. **Allow the VPN**: Android asks once whether Cinder Lite may set up a VPN.

Then it's ready; until the VPN is allowed, Network Monitor stays unchecked in ⋮ → Modules, and
tapping it brings the list back.

While a capture runs, Android shows a key icon in the status bar and Cinder Lite a notification with
**Stop**. That **Stop**, ⋮ → **Stop**, disconnecting the VPN in Settings or turning
Network Monitor off also ends it.

**What it can read.** HTTPS is readable only from apps that accept certificates you add: Chrome,
apps you build yourself in debug mode, and apps that opt in. Most other apps refuse such a
certificate. When one does, Cinder Lite lets that host's connections through untouched from then
on, so the app keeps working (after one failed connection) and you still see the hostname. Apps that
pin their certificates refuse it too. There's no way around this without root, and Cinder Lite
doesn't try.

**While a capture runs**, calls, some games and anything else using UDP, other than DNS, won't get through:
mitmproxy's proxy only carries TCP. Browsers fall back from QUIC to ordinary HTTPS on their own.

#### What Claude sees

Claude reads the capture with `traffic` (`traffic`, `traffic show N`, `traffic help`):

- It shows passwords, tokens, cookies, API keys and the like as `‹hidden›`: in headers, URLs,
  forms and JSON. That's a safeguard against them landing in Claude's context, not a wall: the full
  capture is in the sandbox (`/tmp/cinder-traffic`), which Claude can read. Claude is told to leave
  that alone unless you ask.
- `traffic start` (all apps) or `traffic start com.example.app` (only those) starts a capture, at
  once: turning Network Monitor on was your go-ahead. Cinder Lite's own traffic can't be captured
  (it's how the capture reaches the network), so `traffic start app.cinderlite` is refused. `traffic stop` ends it. Claude is told to
  capture only when you ask it about network traffic, and to stop when it's done. Turning Network
  Monitor on or off is yours alone, in ⋮ → Modules.
- `traffic save` writes everything, unredacted, to a HAR file in `/sdcard/Download` that opens in
  Chrome DevTools, Charles or Reqable.

**When you're done**, remove the certificate: Settings → search **Trusted credentials** → **User** →
*Cinder Lite* → **Uninstall**. While it's installed, anyone with its key (it stays in the sandbox,
in `/root/.mitmproxy`) could read the HTTPS of apps that accept it.

#### How it works

Android's `VpnService` hands Cinder Lite the packets of the apps being captured (every app but
Cinder Lite itself, or just the ones named). [hev-socks5-tunnel](https://github.com/heiher/hev-socks5-tunnel)
(MIT, about 350 KB in the APK) turns them back into connections and hands them to `mitmdump` in the
sandbox over SOCKS5 on `127.0.0.1`, with a password made fresh each time so other apps can't use
it; if something else is already listening on that port, it won't start. DNS is answered inside the tunnel, so mitmproxy sees hostnames rather than addresses. Cinder
Lite's own traffic, mitmproxy's included, stays outside the VPN. If mitmproxy exits, the VPN goes
down with it, so the phone is never left offline; if the app is killed, Android drops the VPN.

### App Development

Building Android apps on the phone, and taking APKs apart. Turning it on (⋮ → **Modules** → **App
Development**, then **Download**) installs it in three rows of its checklist, about 450 MB of tools
plus a ~260 MB copy of the device's own libraries, so allow a few minutes on wifi:

- **The build pipeline** (`android-sdk-install`): Alpine's OpenJDK 17 (`javac`, `keytool`),
  Termux's aarch64 `aapt2`, the `d8` and `apksigner` jars, and Google's `android.jar`, for
  `javac` → `d8` → `aapt2` → `apksigner`. Google's own SDK build-tools and NDK are x86-64 binaries and
  can't run on an ARM phone, and neither can Gradle-based Android builds (the Android Gradle Plugin
  fetches x86-64 tools).
- **Termux's Android binaries** (`termux-install <pkg>`, cross-compilers included). They need the
  device's bionic libraries, which only the app can read, so turning the module on copies them into
  the sandbox; `android-bootstrap` then points each binary at them.
- **APK tools** (`apk-tools-install`): apktool (with `baksmali` and `smali` shims) and jadx, on
  Alpine's JDK.

To install an APK it built, Claude uses `rish` if Phone Use is on (`pm install`, the APK piped in
on stdin), and otherwise copies it to Downloads for you to open. If a piece goes missing later, its
installer puts it back when run. Turning the module off removes
the commands from Claude's sight; you can keep the downloads, or delete them.

### Offline Model (experimental)

Claude Code on the phone's own model, for when there's no network. Android's AICore runs Gemini Nano
on the phone's AI chip; with this module on, Cinder Lite serves it to Claude Code in place of
Anthropic's API. Claude Code itself is the same unmodified binary, pointed at the phone with
`ANTHROPIC_BASE_URL`, its own setting for gateways. Your Claude login isn't used or changed.

> **Status: early.** Run on one phone, a Pixel 10 Pro on Android 17 with the AICore Developer
> Preview, where `offline check` passes every check on the stable full model (`nano-v4-full`,
> 32,768 tokens): tool calls there and back, a conversation over the limit refused and not cut down,
> a compaction in 14 to 17 seconds (17,000 tokens read in 8, a summary written in 9), Claude Code
> compacting by itself and carrying on, and thinking at `/effort` high. Long tasks haven't been tried.
>
> The normal release build (R8-shrunk, 6.5 MB) passes the same check. R8 used to break Google's
> library there, every lookup failing with a `NullPointerException`: it removed a constructor ML Kit
> starts itself with, which `proguard-rules.pro` now keeps.

**What it needs.** A phone with AICore (Pixel 9 and later, and some others) and a locked bootloader.
Google documents the stable models as taking under 4,000 tokens, which is less than Claude Code's
own prompt, so in practice it needs the **AICore Developer Preview** models (Gemini Nano 4, built on
Gemma 4): Settings → System → Developer options → AICore Settings → Enable AICore Developer Preview,
then download a model in the AICore app.

**Turning it on.** ⋮ → **Modules** → **Offline Model**. Its checklist finds a model through AICore.
Usually one is on the phone already; if none is, it offers to have AICore download one.

**Using it.** With the module on, the Claude tab looks each time Claude starts: if the phone has no
working internet connection, or Claude Code isn't signed in here, it starts on the phone's model, and
a message says which. With a connection and a login it starts as usual, on your Claude account. ⋮ → **Offline Model** changes that:

| ⋮ → Offline Model | The Claude tab runs on the phone's model |
|---|---|
| Use when offline or not signed in (the default) | when Claude starts without a working connection or a login |
| Always use | every time, connection or not |
| Never use | only by hand, from the Shell (and the way to reach Claude's own sign-in) |

A session keeps the side it started on. If the connection goes (or comes back) while Claude is
running, ⋮ → Restart Claude looks again. In the Shell it's all there by hand:

```sh
claude-offline                 # Claude Code on the phone's model
claude-offline fast-preview    # …or another of AICore's models, by its name in offline status
offline set model fast-preview # …or make that the one Claude starts on
offline status                 # the models AICore has, which are ready, each one's context limit
offline download full          # has AICore fetch one it lists as "not downloaded"
offline test                   # measures them; also saved to /sdcard/Download/cinder-offline-test.txt
offline check                  # proves the whole module on this phone, pass or fail (several minutes)
offline check empty            # looks for a request the model answers with nothing, and tries it again
```

None of the models is named in Cinder Lite's code. AICore's API has no list of them: an app asks for
a size and a release stage, and is told whether that one is there. But the sizes and stages are
constants in Google's library, so the module reads them out of it (today full and fast, stable and
preview), asks AICore about every pairing, and builds the rest from the answers:

| On a Pixel 10 Pro | `claude-offline …` | Claude Code calls it |
|---|---|---|
| Gemini Nano 4 Full, `nano-v4-full` (stable) | `full` | `nano-full-stable` |
| Gemini Nano 4 Full [Preview], `nano-v4-full` (preview) | `full-preview` | `nano-full-preview` |
| Gemini Nano 4 Fast [Preview], `nano-v4-fast` (preview) | `fast-preview` | `nano-fast-preview` |

`offline status` lists what AICore offers this app on this phone: each model's own name, context
limit and features. `/model` inside Claude Code lists the ones that are ready, described the same
way (up to four: Claude Code has that many entries to give them). A pick saved there is the model the
next start uses. With nothing saved it's Google's default model if that has room for Claude Code
(8,000 tokens; the stable models Google documents don't), and otherwise the ready model with the
most context; `offline set model` overrides that.

A model AICore lists as "not downloaded" has to be asked for once, even one the phone's AICore app
shows as installed (the stable full model, on a Pixel): AICore makes a model ready for an app only
when the app asks. The module asks by itself when it starts, and lets go if that turns out to be a
real download (more than 32 MB), which is yours to start: ⋮ → Offline Model → **Get … (not
downloaded)**, or `offline download full`. `offline status` notes what AICore said there was to
fetch, and whether the phone was online at the time. Tried on a Pixel 10 Pro with an app AICore had
never seen, in airplane mode: the stable full model went from "not downloaded" to ready with
nothing to fetch, so for a model the phone has, the asking is no download and needs no network
(it's ready a few seconds after, not at once). The preview full model, which that phone no longer
had, was 3.0 GB to fetch.

`tools/cinder-lab.py` is for trying a change to what the model is given before it's built into the
app: copied to the phone and run in the Shell (`python3 /sdcard/Download/cinder-lab.py`), it starts
Claude Code as `claude-offline` does but through a small proxy of its own, which rewrites each
request the way a variant says (the system prompt, a tool's description, the message after a
compaction, the temperature) and passes it to the bridge. Each variant does a handful of tasks in
turn with the app as installed, and the report says which did better. Nothing on the phone changes.

`offline check` proves the module on the phone it's run on, with the phone's model and the real
Claude Code, a line of ok or FAIL for each thing: a streamed reply and a tool call there and back;
that a whole conversation reaches the model, that one too long for it is refused in so many words and
not cut down, and that a long tool result is cut with a note and no turn goes with it; that a
compaction is one short summary, and how many seconds it takes; Claude Code itself through
`claude-offline`: its settings, a command run, and reading six files until it compacts by itself and
carries on; and what thinking costs and whether it helped, on a question small models get wrong. It's saved to `/sdcard/Download/cinder-offline-check.txt`.

`offline test` finds out what the models on this phone really take, since Google's documentation and
the preview differ: each model's reported limit and features, how long it takes over prompts from
2,000 to 128,000 tokens and where it stops reading them, and whether a tool call makes the round
trip, both as AICore's own function calling and written as text.

#### How it works

```
sandbox   claude-offline       sets ANTHROPIC_BASE_URL and a token, then runs claude
            │                  (run by the Claude tab itself when Claude can't work)
            │  Anthropic's Messages API, over HTTP on 127.0.0.1
            ▼
app       Bridge               checks the token; one request at a time
            │
          Nano                 cuts the request down to fit, waits for the app to be on screen
            │  ML Kit's Prompt API (binder)
            ▼
AICore    Gemini Nano          on the phone's AI chip; text back as it's written
```

- **The bridge** (`Bridge.kt`) listens on a loopback port. Claude Code only speaks HTTP, so unlike
  `rish` this can't be a Unix socket in private storage, and other apps can reach a loopback port. So
  every request has to carry a token made fresh each time the app starts, which is in a file only
  Cinder Lite's own uid can read.
- **Making it fit** (`Wire.kt`). `claude-offline` starts Claude Code with six tools (Bash, Read, Edit,
  Write, Glob, Grep), no MCP servers and plain permission prompts; the bridge cuts each tool's
  description to its opening lines. That makes a first request roughly 5,000 tokens, going by its size
  in characters.
- **A full context is compacted, where you can see it.** Claude Code is told the model's real context,
  so it compacts the conversation into a summary before it outgrows the model (on a 32,768-token
  model, between 17,000 and 20,000 tokens), and says so: *Compacting conversation…*. Its own way of
  doing that is 1,700 tokens of instructions for a long two-part write-up, asked for twice if the
  first isn't in the form it wants: minutes for this model, in which it seemed to have hung. The
  bridge knows that request and makes it a short one: a few lines asking for 300 words under four
  headings, no tools offered, the answer put in the form Claude Code takes. The last heading asks
  for each step still to do, "ending with giving the user their answer if they haven't had it":
  asked only what remained, the model would write "the task is complete" of one whose every step
  was done and whose answer had never been given, and then say it was ready for the next
  instruction. Tasks that ran across a compaction finished three times of six with the first
  wording and six of six with this. After compacting, Claude
  Code puts back the files that were last read, whole: up to five, which is little of Claude's
  context and most of this model's, so that the next step compacted again, and the next. Here they
  get an eighth of the model's context between them, each cut to its start and end with a note.
- **Nothing is dropped without a word.** A long tool result (a file read, a build's output) may be
  cut to its start and end, with a note in it saying how much went, so the model knows to read the
  rest in parts. Turns never are: a request that still doesn't fit is refused, and Claude Code says
  *Context limit reached · /compact or /clear to continue*. The one exception is the summary itself,
  which has to be written from as much of the conversation as the model can read, and says how many
  turns it couldn't.
- **`offline status` shows what the model was given.** Of the last request, and of the last one that
  had anything cut: the tokens sent out of how many came, the tool results cut short, and the wait
  for the first word. While a request is being answered it says what the model is doing and for how
  long: reading a long prompt is most of a minute before the first word.
- **Settings of its own.** `claude-offline` runs Claude Code with `CLAUDE_CONFIG_DIR=/root/.claude-offline`:
  its own settings, history and conversations. `/model` saves a pick as "opus", "sonnet" or "fable"
  (the entry it was listed under), which there means one of the phone's models; in Claude's own
  settings it would change which of Claude's models your account runs on. Your first-run answers
  and trusted folders are copied in once. Your Claude permissions, CLAUDE.md and hooks aren't used.
- **What the model is told.** Not the Claude tab's brief, which is written for Claude with a network
  to install from, and not Claude Code's own system prompt either: that's some 7,000 characters
  written for Claude (which Claude models there are, a memory of files to keep, what fast mode is),
  which a small model read on every turn and had to weigh against the little that matters to it.
  `claude-offline` gives it a short one of its own in its place (`offline-brief.md`), in the form
  Google asks for with this model: sections headed `##`, under 150 words, saying what to do and not
  what not to. What it is, where it works and what's installed; to act through tools, one a turn, and
  go on to the next while work remains; to answer in plain text and never through a command; and one
  line on the network, which the app writes into every request by whether the phone has a
  connection then. (Written once, when a session started, it left a session begun offline saying
  it had no connection after the phone was back online: it wouldn't try the network again until
  asked whether it had one.) The line alone isn't enough once the conversation has the model
  saying it has no connection: so when a conversation that was offline finds the phone back online,
  the bridge says so after the user's next message as well ("The phone has an internet connection
  now."). Put four ways, a request for a web page was tried again once back online none of four
  times without that, and three of four with it. Online, the line says to use `curl` for pages
  and files you ask for, and `curl` is named among what's installed: asked about a web page as a
  question ("what is the title of the page at example.com?"), the model would otherwise say it had
  no way to browse the internet. Eight such requests, put eight ways, were gone to the network for
  four times without that and eight with it. (Claude Code still asks you about the command.) It was set
  against a longer one of ours on the phone, task by task (`tools/cinder-lab.py`), and did better: 15
  of 16 against 7 of 8, in fewer turns, with no call it had no use for. Modules' own instructions
  (Phone Use, Network Monitor) aren't passed on, so it doesn't know their commands. Nor is it told
  to sign its commits "Co-Authored-By: Claude Code", as Claude Code tells a model at the top of
  every conversation: it isn't. And of Claude Code's note on where it's running, the bridge leaves
  out the advice on handling downloaded archives and `curl` form values (some 560 characters,
  written for Claude): this model is offline, and when it isn't you're asked about every network
  command.
- **`/effort` is whether the model thinks first.** For Claude it's how hard to think; AICore's models
  have thinking on or off and nothing between. So of Claude Code's five levels, high and above turn it
  on, and its thoughts are passed to Claude Code, which shows them as it shows Claude's, folded away
  (before the answer: AICore can hand over the start of the answer ahead of the end of the thinking).
  Thinking is written at the model's writing speed, so it costs seconds a step; whether it buys
  better answers `offline check` measures on the phone. A model starts at medium here (Claude Code's
  own default is high), and `offline set thinking on|off` overrides `/effort` either way.
- **What a session's requests share is read once.** Every request begins with Claude Code's system
  prompt and its tools, some 5,000 tokens. Where the model has AICore's prefix cache (the stable one,
  on a Pixel 10), AICore is asked to keep its reading of them; Google gives 2.1 s down to 0.5 s for
  a 1,000-token prefix on a Pixel 9, and `offline check` measures it here: on a Pixel 10 Pro, 1.5 s
  to the first word down to 0.3 s for those 5,000. Not with thinking on, or a picture in the
  request, which the cache doesn't do. The model is also loaded as Claude Code starts up, so the
  first request doesn't wait for it. The conversation itself is read again each time: naming it to
  AICore (`sessionId`, which its one line on the matter says is used "in caching") was tried, and
  saved nothing.
- **Pictures are passed on.** These are multimodal models: an image attached to a message, or one the
  Read tool gives back for an image file, goes to the model as an image, the latest ten of a
  conversation (AICore's limit for a request). Documents aren't.
- **Offline, a command that needs the internet isn't run.** The model is told to assume it's offline
  and to ask first, and a small model doesn't always do as it's told: asked to look something up, it
  reached for `curl`. So a hook of the session's (`offline-guard`, before each Bash command) asks
  the app whether the phone has a connection, and without one refuses `curl`, `wget`, `apk add`,
  `pip install`, `npm install`, `git clone` and their like before they run, with the reason, leaving
  the model to tell you what it wanted. With a connection it does nothing, and Claude Code asks you
  about the command as it would any other.
- **A reply of nothing is asked for again.** The model sometimes stops without a word or a call.
  Where that was found it had "said" its answer with an `echo` and been handed back what the echo
  printed, and it answered that request with nothing every time. The bridge asks once more, telling
  it what happened, and it answers: one more reading of the prompt, a few seconds. Heading it off
  with a line after every tool's result ("carry on: answer the user, or call the tool you need
  next") was tried, and made things worse: the model answered after the first of six files. The
  request is kept, and `offline check empty` gives it to the model again, as it was and changed.
- **Tools** reach the model as AICore's function calling where the model has it, and otherwise are
  described in the prompt, with the model's `<tool_call>` blocks read back out of its reply.
  `offline set tools native|text|auto` picks. Claude Code names no sampling temperature, which
  leaves the model at its own; `offline set temperature 0` (or any number to 1) sets one, and
  `offline check six` sets the model's own, 0.2 and 0 side by side. Google's advice for choosing
  tools on the phone is 0, and nothing over 0.4. Tried here, 0 did no better than the model's own
  (7 of 8 tasks each), and 0.2 worse: the default is left alone.
  Claude Code's own notes (where it's running, and the files it re-attaches after a compaction)
  are put ahead of what a turn says, where Claude Code sends them after it: otherwise the result of
  the call the model just made is followed by tens of thousands of characters of files it read
  before, and what it reads last isn't what it's to act on. At temperature 0.2, where the six-file
  task was going wrong, it finished three times of three with the notes ahead and one of five with
  them after (`offline set notes asis` is Claude Code's order; `offline check six` sets the two
  side by side).
  Edit, Write, Glob, Grep), each with a short description and only the arguments a phone has a use
  for: Claude Code's Grep takes fifteen, and its Bash can run in the background or outside the
  sandbox, all of it description the model would read on every turn. `offline set toolset core`
  shows the six whole, and `all` every tool Claude Code has; `offline check six` sets lean and core
  side by side.

#### Limits

- **Only while Cinder Lite is on screen.** AICore refuses apps in the background, a foreground
  service included. A request that arrives then waits for you to come back (up to half an hour).
- **Every turn rereads the conversation.** AICore keeps its reading of the system prompt and tools
  where the model can (above) and nothing of the conversation itself, so the wait before the first
  word grows with the conversation. Measured on the Pixel 10 Pro with the preview models, full /
  fast: 7 s / 3 s at 7,600 tokens, 16 s / 7 s at 15,000, 47 s / 21 s at 31,000, and roughly
  20 s / 9 s where Claude Code compacts, at about 18,000. The stable full model reads about twice
  as fast as the preview one.
- **It isn't Claude.** These are small models (Gemma 4's E2B and E4B sizes): fine for small, plain
  tasks, lost on long ones. Exact figures don't come through a compaction reliably: asked to read six
  long files and add up a number from each, put five ways, it got the total right once or twice in
  five, with a number swapped or made up in its summary, or the Read tool's line number taken for
  the number in the line. It sees text and pictures; documents (PDFs) aren't passed on.
- **AICore's quotas.** It limits how much each app may ask. Over the limit it says it's busy, and the
  bridge asks again after two seconds, then four: a request that took seconds longer, and nothing
  else to show for it, so `offline status` and `offline check` count the times. For testing, the
  AICore app's Settings has *Bypass quota limits* (it applies to every app, so turn it off
  afterwards).
- **Not on iOS.**

#### What it adds to the app

Unlike the other modules, part of this one is in the APK whether it's on or not: Google's ML Kit
Prompt API is the only way an app reaches AICore, and it's a library, not a download.

- **Size.** The release APK goes from 5.2 MB to 6.5 MB.
- **License.** ML Kit is Google's, under the [ML Kit Terms of Service](https://developers.google.com/ml-kit/terms),
  not open source; see the notices in the APK.
- **Google's own reporting, turned off.** ML Kit reports its use to Google (through Google's
  `datatransport` library) and has no setting to stop it. The library sends with the uploaders an
  app's manifest lists, of which ML Kit brings one; Cinder Lite's manifest takes that list out, so
  each report is dropped as it's made: nothing is stored, nothing is sent, and the uploader's code
  is never loaded. `offline status` says what the installed app has ("ML Kit's usage reports to
  Google: off"), and `offline check` fails if a library update brings one back. ML Kit still starts
  a little of itself with the app (a provider that only sets it up). What AICore records is a
  different matter: it's part of Android, and nothing of Cinder Lite's.

<br>

## Building

Needs JDK 17+, the Android SDK with platform 37 and NDK r30 (`30.0.16248370`, for the small
`libtermux.so`), and **Git LFS** — `proot` and `rootfs.tgz` are LFS objects, and a clone without LFS
builds an APK full of pointer files that fails on first run. Gradle 9.8 / AGP 9.4 / Kotlin 2.4.

```sh
git lfs install            # once per machine
git clone https://github.com/hahnfeld/cinder-lite.git && cd cinder-lite/android
./gradlew assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

**Signing.** Release builds are signed with the key named in `local.properties` (gitignored):

```properties
cinder.storeFile=keystore/cinder-lite-release.jks
cinder.storePassword=…
cinder.keyAlias=cinder-lite
cinder.keyPassword=…
```

Without those lines `assembleRelease` produces an unsigned APK. Every update must be signed with the
same key, or Android refuses to install it over the previous version — back the keystore up. Don't
hand out debug builds: they're debuggable, so anyone with adb access to the phone could read the
Claude Code login out of the app's storage.

**Adding a module.** A module is a package under `app/src/main/java/app/cinder/module/` and a folder
under `app/src/main/assets/modules/<id>/`: `bin/` (helpers, on PATH while it's on), `libexec/`
(other files for the sandbox) and `brief.md` (what Claude is told about it). Its Kotlin object
implements `Module` (`module/Module.kt`), overriding what it needs: an install for the first time
it's turned on, prelude lines, request files, activity hooks. List it in `Modules.all`.
Manifest components only it uses get `android:enabled="false"` and go in its `components`. The base
(`MainActivity`, `SessionService`, `Sandbox`) only ever reaches a module through `Modules`. The iOS
app's `CinderModule` has the same shape.

**Claude Code updates.** Nothing to do in the app: Claude Code lives in its standard native install
in the sandbox's home (`/root/.local/bin/claude`). Its own update check slowed every start, so it's
off, and the app runs `claude update` once a day instead, as a sandbox process of its own a minute
after Claude starts. `claude update` in
the shell checks right away; ⋮ → Reinstall sandbox installs the latest release from scratch.

**First run:** allow storage access, and notifications if you want Claude's alerts. Setup is a
checklist: **Unpack Alpine Linux**; **Download and install Claude Code**, which says that Claude Code
is Anthropic's software under its own license and waits for you to tap **Download**
(~240 MB from npm, wifi recommended); and **Install the base tools** (bash, git, Python, Node.js and
friends). If it's interrupted or fails, it picks up at the first unticked row. Claude Code then
starts; type `/login`.

**Installing on Android 16–17.** Android 17 still installs apps targeting API 24+, so targetSdk 28 is
fine, and the app has been tested on Android 17 (API 37). Two platform policies affect sideloading it,
not the code:
- *Developer verification.* Since September 2026 (Brazil, Indonesia, Singapore, Thailand; globally
  from 2027), certified devices only install apps from developers registered with Google, including
  sideloaded ones. Unverified apps need an "advanced" install flow with a waiting period. To avoid
  that for your users, register in the Android Developer Console and register the `app.cinderlite`
  package name with your release signing key.
- *Advanced Protection mode*, if a user turns it on, blocks installing apps from outside an app store.

**16 KB page sizes.** Every 64-bit native binary the app ships is 16 KB-aligned, so it runs natively
on 16 KB-page devices. That includes `libtermux.so`: Termux's published build (0.118.0) is 4 KB-aligned,
so the app builds it from the same release's `termux.c` (`app/src/main/cpp/`) and packages that copy
instead.

<br>

## Licensing and attribution

Cinder Lite is by Matt Hahnfeld, forked from [Cinder](https://huggingface.co/SmallAICreator/cinder)
by SmallAICreator. Both are MIT licensed; [`LICENSE`](../LICENSE) carries the original Cinder copyright notice
alongside Cinder Lite's, as the MIT license requires.

A few files in this repository are under other licenses: `app/src/main/cpp/termux.c` (Apache-2.0,
unmodified from termux-app v0.118.0), the Gradle wrapper (Apache-2.0), and the bundled binaries in
`app/src/main/assets/`.

The APK bundles open-source components: proot (GPL-2.0), libtalloc (LGPL-3.0), libandroid-shmem
(BSD-3-Clause), the unmodified Alpine Linux 3.24.2 minirootfs (busybox, apk-tools and others under
GPL-2.0; musl MIT; OpenSSL Apache-2.0; ca-certificates MPL-2.0; zlib), Termux terminal-view /
terminal-emulator (Apache-2.0), the Kotlin standard library (Apache-2.0), the Shizuku API (MIT)
and a subset of the Noto Sans Symbols 2 font (OFL-1.1). One part is not open source: Google's ML Kit
Prompt API, for the Offline Model module, under the ML Kit Terms of Service. Exact versions, a
per-package license list, links to corresponding source and the full license texts are in
[`app/src/main/assets/licenses/`](app/src/main/assets/licenses/THIRD-PARTY-NOTICES.md), which ships
inside the APK.

**Claude Code itself is not included.** It is Anthropic's software under its own terms
(https://code.claude.com/docs/en/legal-and-compliance) and is downloaded at runtime by the user, from
Anthropic's official npm package. Claude and Claude Code are trademarks of Anthropic PBC; this
project is unofficial and not endorsed by or affiliated with Anthropic.
