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

**Claude Code with no laptop, and the internet optional.**

This is the real Claude Code CLI, installed on your Android phone and running there. It isn't a
remote control for a session on another computer, or a chat app that calls the API. It's
Anthropic's own, unmodified program in a small Linux system on the phone, with its own screen,
tools, slash commands, login and updates, as on a laptop. Sign in with `/login` and use the Claude
plan you already pay for: no API key, no per-token billing.

So a seat on a plane, a gate, a train or a hotel room is enough to fix a bug, write a script, sort
out files, or build an app. With no signal at all, the experimental
[Offline Model](#offline-model-experimental) add-on keeps Claude Code going on the phone's own
built-in model, on phones that have one: a smaller helper, not Claude.

> Independent: not affiliated with or endorsed by Anthropic. Sideload only. arm64-v8a, Android 11+.
> This is the Android guide. The iOS version, slower and build-it-yourself, is in [`../ios`](../ios).

<br>

## In short

- **A real install.** On first run, with your OK, the app downloads Claude Code from npm, checks it
  against the hash npm publishes, and lets Claude Code's own `claude install` set it up. After that
  it runs `claude update` once a day.
- **Your own Claude plan.** Sign in with Claude Code's own `/login`, in the phone's browser, with a
  Pro, Max, Ultra, Team or Enterprise plan, and use its included usage, within its limits. A Claude
  Console account, an API key or a cloud provider works too, set up as on any computer.
- **Light and simple.** A ~6 MB APK: a terminal, a small Alpine Linux, and at its core about 2,700
  lines of Kotlin in eight files. No accounts, analytics or servers of its own. The add-ons (Phone Use, App
  Development, Offline Model) stay off, and out of the way, until you turn them on.
- **Made for a phone.** Pinch to resize the text, a row of the keys phones lack, voice typing,
  autocorrect, and a notification when Claude needs you.
- **Built on Cinder.** [Cinder](https://huggingface.co/SmallAICreator/cinder) by SmallAICreator is
  the project that worked out how to run Claude Code on Alpine Linux on a phone: a proot + Alpine
  sandbox, the musl binary, the targetSdk 28 trick, the nested-proot fake root for `apk`, and a full
  native chat UI on top. All of that groundwork is Cinder's. This fork keeps its sandbox and its
  history (upstream is the first 24 commits), and shows Claude Code's own terminal UI in place of
  the chat UI. It installs as `app.cinderlite`, so it can sit alongside the original.

Cinder Lite is by Matt Hahnfeld: https://github.com/hahnfeld/cinder-lite

<br>

## Installing

1. On the phone, download the APK from [Releases](https://github.com/hahnfeld/cinder-lite/releases).
2. Open it. Android asks you to allow installs from your browser or files app; allow it, then
   install.

It isn't on Google Play: it targets an older Android API on purpose
([why](#2-targetsdk--28-deliberately)), and Play doesn't accept that. Two Android policies can
affect sideloading it:

- **Developer verification.** Since September 2026 (Brazil, Indonesia, Singapore, Thailand;
  globally from 2027), certified devices only install apps from developers registered with Google,
  sideloaded ones included. An unverified app needs an "advanced" install flow with a waiting
  period.
- **Advanced Protection mode**, if you've turned it on, blocks installing apps from outside an app
  store.

<br>

## First run

Do this on Wi-Fi, before you travel: Claude Code is a ~240 MB download, and you'll want to be
signed in before the signal goes.

Allow storage access, and notifications if you want Claude's alerts. Setup is a checklist:

1. **Unpack Alpine Linux.**
2. **Get Claude Code.** It says that Claude Code is Anthropic's software, not part of Cinder Lite,
   links Anthropic's terms, and waits for you to tap **Download** (~240 MB from npm).
3. **Install the base tools**: bash, git, Python, Node.js and friends.

If it's interrupted or fails, it picks up at the first unticked row. Claude Code then starts: type
`/login` and finish signing in in the phone's browser.

Every screen like this (setup, an add-on turned on or off) is one of these checklists, and so is a
start that fails: **Start Claude** crossed out, with **Retry**, and **Clean reinstall** at the foot.
Clean reinstall is the same list with **Clear the old setup** as its first row.

If you'll want the [Offline Model](#offline-model-experimental) on the road, turn it on now too: it
needs a model on the phone, and that can be a download of a few GB.

**Storage:** the APK is ~6 MB, but after first-run setup the sandbox takes about 500 MB (Claude Code
is ~240 MB, plus the rootfs and base tools). App Development adds about 700 MB (its tools, and a
copy of the device's own libraries).

<br>

## Using it

### Two terminals

The app has two: **Claude**, which runs Claude Code, and **Shell**, a bash in the same sandbox.
Switch between them from the ⋮ menu. Both keep running and keep their scrollback.

Everything inside Claude (the model picker, permission prompts, `/resume`, slash commands) is Claude
Code's own, as on a laptop.

### Touch and keys

- **Pinch** to make the text bigger or smaller.
- **Tap** to bring up the keyboard. Where the program on screen takes mouse clicks, a tap also
  clicks there.
- **Swipe** to scroll.
- **Long-press** to select text, then copy or paste.
- **The keys row** has what phone keyboards lack: esc, tab, ⇧tab (Claude Code's permission-mode
  switch), ctrl (applies to the next key you type), the four arrows, a microphone key for voice
  typing through the phone's own speech recognizer, and ⋮ for the menu.
- **Autocorrect** for Claude's prompt (⋮ → Settings → Autocorrect, on by default). A terminal takes
  keys raw, so the keyboard can't correct them. Instead Cinder Lite asks Android's spell checker
  (the keyboard's own, on the phone) about each word as you finish it, and fixes clear typos, the
  way Gboard does. Backspace right after a fix undoes it. Only plain words are touched, never
  commands, paths or code, and never in the shell. Gboard's top strip and number row can be hidden
  in Gboard's own settings (Preferences → Suggestion strip, and Number row for passwords: the
  terminal counts as one).

A bundled symbol font (a 70 KB subset of Noto Sans Symbols 2) covers characters the system fonts
lack, such as Claude Code's ⏵⏵ mode marker.

### Phone files and links

- **Phone files.** Grant storage access once and the phone's shared storage is `/sdcard` inside the
  sandbox. Ask Claude to save things to `/sdcard/Download`.
- **Links and files out.** `/login` opens the phone's default browser through an `xdg-open` shim
  limited to https links. `xdg-open <file>` hands a file from the sandbox or `/sdcard` to the app
  you pick (browsers for web pages), read-only; never hidden files (logins, keys) or APKs.

### In the background

- **It keeps running.** A foreground service and wake lock hold the process, since the CLI is a
  child of it. Stop it from the notification or ⋮ → Quit.
- **Notifications from Claude.** While the app isn't on screen, Claude Code's alerts when it needs
  you (permission requests, questions), and "finished" for turns of a minute or more, become phone
  notifications. They come through hooks passed with `--settings` (`cinder-settings.json`, which
  hands each event to the app through `cinder-notify`); your own Claude settings are untouched. On
  Android 13+, Android asks whether to allow notifications the first time Cinder Lite starts.

### The ⋮ menu

- **Shell** or **Claude**: switch to the other terminal.
- **Restart** the one you're looking at.
- **Recent sessions**: pick a past conversation back up in the Claude tab. One from the phone's
  model carries the Offline Model's glyph.
- **Settings**.
- **Quit**: ends both terminals and closes the app.

While setup's checklist is showing, the menu has only Quit and Clean reinstall.

### Settings

A list like Android's own, each main row with a line glyph. Back goes back a screen.

- **Autocorrect**, on or off.
- **Add-ons**: each add-on's switch. One with options (Offline Model) opens a screen of them.
- **Clean reinstall**: starts the sandbox over but keeps your login and your files in `/workspace`,
  after you confirm. Add-ons whose downloads it deletes come back off. It installs the latest
  Claude Code from scratch.
- **The app's version**, which opens **Credits**: Cinder, whose work this app is built on (with a
  link to it), Claude Code, the open-source parts and their licenses, and all the notices in full.

### Installing packages

Nothing runs as device root, yet packages install as usual:

| Need | Command |
|---|---|
| Alpine packages | `apk add <pkg>` (stable); `apk add <pkg>@edge` / `<pkg>@testing` for rolling ones |
| Node modules | `npm install -g <pkg>` |
| Python modules | `pip install <pkg>` |
| Android build and APK decompile tools | the App Development add-on ([below](#app-development)) |

First run preinstalls bash, coreutils, git, ripgrep, curl, Python, Node.js, npm, ssh, make, jq and a
few more. proot's `-0` is userspace fake root: no Magisk, no unlocked bootloader, no kernel
involvement.

### Trust model

Claude Code and anything it runs can read and write everything under `/sdcard` once storage access
is granted, and can reach the network. That's the point, but use Claude Code's own permission
prompts accordingly. With Phone Use on, it also has adb-shell power
([see below](#be-deliberate-about-turning-it-on)).

<br>

## Add-ons

The base app runs Claude Code and nothing else. Three add-ons do more, each off until you turn it
on in ⋮ → **Settings** → **Add-ons**:

| Add-on | What Claude can do with it | What turning it on downloads |
|---|---|---|
| [Phone Use](#phone-use) | run `adb shell` commands through Shizuku, and use apps on a separate phone screen | nothing |
| [App Development](#app-development) | build Android apps, ready to install, and take APKs apart | ~450 MB of tools, plus a ~260 MB copy of the device's libraries |
| [Offline Model](#offline-model-experimental) (experimental) | nothing new: it stands in for Claude when there's no network | nothing into the sandbox; AICore fetches its own model (a few GB) if it hasn't |

An add-on that's off isn't there for Claude: its commands aren't in the sandbox, Claude's brief
doesn't mention it (only that it exists and where to turn it on), and its parts of the app are
switched off in Android too, so, for example, Phone Use's accessibility service doesn't show in
Android's Settings.

**Turning one on** shows its checklist, under a drawing of what it connects: one short row for each
thing Cinder Lite installs and each thing only you can grant, ticked as it's done.

- Only the current row has a line of text and a button (Open Settings, Allow…). Advice for when
  it's stuck appears only once it has failed, or after you tapped its button and it still isn't
  done.
- The list checks again when you come back to the app. **Details** under it has the raw log.
- Every row is checked against what's really on the phone. A list that was interrupted or failed
  (✗, with **Retry**) picks up at its first unticked row, and turning an add-on back on just ticks
  what's already there.
- The add-on's switch in ⋮ → Settings is on once its list is done. Until then its row says
  **Finish setup**, and tapping it brings the list back.
- **Done** asks whether to restart Claude, which learns of add-ons when it starts.

**Turning one off** also asks whether to restart Claude, and whether to delete the add-on's
downloads too. If you say yes, **Turning off …** shows that as one row, ticked when it's done.
⋮ → Settings → Clean reinstall deletes every add-on's downloads and turns them all off, for a clean
start.

### Phone Use

Claude can use apps on the phone for you, on a separate screen in a small floating window, and run
`adb shell` commands, all through Shizuku. Nothing to download: its helpers run on the base Python.
Its checklist (⋮ → Settings → Phone Use) takes you through installing and starting Shizuku,
Shizuku's permission and the phone screen's accessibility service. Turning it off ends both: the
sandbox loses adb-shell power and the service leaves Android's Settings.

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

1. In Cinder Lite: ⋮ → **Settings** → **Phone Use**. Its checklist:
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

Turn it off when you don't need it: ⋮ → **Settings** → **Phone Use** again. Code in the sandbox runs
as the app itself, so it could turn that switch back on; revoking Cinder Lite in the Shizuku app is the off
switch nothing inside can undo.

### App Development

Claude can build Android apps on the phone, ready to install, and take existing APKs apart. Turning
it on (⋮ → **Settings** → **App Development**, then **Download**) installs it in three rows of its
checklist (the phone's libraries, the build tools, apktool and jadx): about 450 MB of tools plus a
~260 MB copy of the device's own libraries, so allow a few minutes on Wi-Fi.

- **The build pipeline** (`android-sdk-install`): Alpine's OpenJDK 17 (`javac`, `keytool`),
  Termux's aarch64 `aapt2`, the `d8` and `apksigner` jars, and Google's `android.jar`, for
  `javac` → `d8` → `aapt2` → `apksigner`. Google's own SDK build-tools and NDK are x86-64 binaries and
  can't run on an ARM phone, and neither can Gradle-based Android builds (the Android Gradle Plugin
  fetches x86-64 tools).
- **Termux's Android binaries** (`termux-install <pkg>`, cross-compilers included). They need the
  device's bionic libraries, which only the app can read, so turning App Development on copies them
  into the sandbox; `android-bootstrap` then points each binary at them.
- **APK tools** (`apk-tools-install`): apktool (with `baksmali` and `smali` shims) and jadx, on
  Alpine's JDK.

To install an APK it built, Claude uses `rish` if Phone Use is on (`pm install`, the APK piped in
on stdin), and otherwise copies it to Downloads for you to open. If a piece goes missing later, its
installer puts it back when run. Turning the add-on off removes the commands from Claude's sight;
you can keep the downloads, or delete them.

### Offline Model (experimental)

Keeps Claude Code working in airplane mode, on the phone's own model. Android's AICore runs Gemini
Nano on the phone's AI chip; while this add-on is on, Cinder Lite serves it to Claude Code in place
of Anthropic's API. Claude Code itself is the same unmodified binary, pointed at the phone with
`ANTHROPIC_BASE_URL`, its own setting for gateways. Your Claude login isn't used or changed.

It is not Claude. It's a much smaller helper, good for small, plain tasks, and it only answers while
Cinder Lite is on screen. Android only.

> **Status: early.** Tested on one phone, a Pixel 10 Pro on Android 17, in November 2026. Its
> stable model (Gemini Nano 4 Full, `nano-v4-full`, 32,768 tokens) passed every line of
> `offline check` there, in the R8-shrunk release build: tool calls there and back, a conversation
> over the limit refused and not cut down, a compaction in 13 to 19 seconds, Claude Code compacting
> by itself and carrying on, thinking at `/effort` high, and pictures. Other phones, and other
> models, are untried: `offline check` says how yours does.

**What it needs.** A phone with AICore (Pixel 9 and later, and some others) and a locked bootloader,
and a model on it with room for Claude Code: 8,000 tokens of context at the least. The test phone's
stable model has 32,768, and needs nothing more. Google documents the stable models of other phones
as taking under 4,000, which is too little; there it needs the **AICore Developer Preview** models
(Settings → System → Developer options → AICore Settings → Enable AICore Developer Preview, then
download one in the AICore app). `offline status` lists each model with its limit.

**Turning it on.** ⋮ → **Settings** → **Offline Model**. Its checklist finds a model through AICore,
and is ticked once one with room for Claude Code is ready; if the phone's is too small it says so,
and what to do. Usually one is on the phone already. A model AICore lists as "not downloaded" has to
be asked for once, even one the phone has: the add-on asks by itself, and if that turns out to be a
real download (a few GB) it leaves it for you to start, with ⋮ → Settings → Offline Model → **Get … (not
downloaded)** or `offline download full`. How a download is going shows under the terminal.

**Using it.** While the add-on is on, the Claude tab looks each time Claude starts: if the phone has no
working internet connection, it starts on the phone's model and says so. With a connection it starts
as usual, on your Claude account. ⋮ → **Settings** → **Offline Model** opens the one choice:

| ⋮ → Settings → Offline Model | The Claude tab runs on the phone's model |
|---|---|
| When offline (the default) | when Claude starts without a working connection |
| Always | every time, connection or not (the way to try it, or to use it without a Claude account) |

A session keeps the side it started on. If the connection goes or comes back while Claude is
running, ⋮ → Restart Claude looks again. The two sides keep separate conversations: one begun on the
phone's model is picked back up from ⋮ → Recent sessions (it carries the add-on's glyph) while the
add-on is on, not by Claude.

What's different in a session on the phone's model:

- **Six tools** (Bash, Read, Edit, Write, Glob, Grep), no MCP servers, plain permission prompts.
- **Its own settings and history** (`/root/.claude-offline`). Your first-run answers and trusted
  folders are copied in once; your Claude permissions, CLAUDE.md and hooks aren't used, and other add-ons'
  own commands (Phone Use, App Development) aren't known to it.
- **`/model`** lists the phone's models that are ready, and a pick is kept for the next start.
- **`/effort`** is whether the model thinks first: high and above, it does, and it starts at high.
  `/effort medium` is quicker: no thinking, a few seconds less a step.
- **Compaction** happens much sooner (the context is small), takes some 15 seconds, and is shown as
  usual: *Compacting conversation…*
- **Offline, a command that needs the internet isn't run** (`curl`, `apk add`, `pip install`…): the
  model is told why, and should tell you what it wanted.
- **Pictures** are passed to the model; documents (PDFs) aren't.
- **A line under the terminal says what the model is doing** once a request has taken a couple of
  seconds: reading so many tokens, writing, waiting its turn behind another request, or held back
  by Android's quota. Claude Code's own spinner looks the same for all of them.
- **The screen stays on** while the model is working on a request, since AICore stops it the moment
  the app leaves the screen. If you do leave, a notification says the work is paused until you're back.

#### Commands and settings

In the Shell tab:

```sh
claude-offline                 # Claude Code on the phone's model
claude-offline fast-preview    # …or another of AICore's models, by its name in offline status
claude-offline --continue      # …or the last conversation it had
offline status                 # the models AICore has, which are ready, and what the bridge last did
offline download full          # has AICore fetch one it lists as "not downloaded"
offline set                    # the settings, and what each is now
offline set model fast-preview # the model Claude starts on, until /model picks another
offline check                  # proves the whole add-on on this phone, pass or fail (several minutes)
offline check fast-preview     # …on another model
offline check quick            # …without Claude Code: a minute or two
offline test                   # measures every ready model: speed, and how long a prompt it takes
```

| `offline set` | Values (the first is the default) | What it does |
|---|---|---|
| `model` | `auto`, or a model's name | The model Claude starts on. Whichever was chosen last wins, here or in `/model`. `auto`: Google's default if it has room, else the ready model with the most context |
| `limit` | `auto`, or tokens (8000 or more) | The context to work within, if AICore's own figure is wrong |
| `tools` | `auto`, `native`, `text` | For testing: tools as AICore's function calling, or written into the prompt |
| `caching` | `auto`, `off` | For testing: whether AICore keeps its reading of the instructions and tools between requests |
| `temperature` | `auto`, or 0 to 1 | For testing: the model's own, or a number. Leave it: 0 did no better here, and 0.2 worse |
| `images` | `auto`, `off` | For testing: whether pictures are given to the model |

`offline set KEY default` puts one back. `offline check` and `offline test` save their reports to
`/sdcard/Download/` (`cinder-offline-check.txt`, `cinder-offline-test.txt`). `claude-offline` exits
with status 78 when it couldn't start (no bridge, no model ready), which the Claude tab takes as
"leave the reason on screen, and try again on Enter".

#### Models

None of the models is named in Cinder Lite's code. AICore's API has no list of them: an app asks for
a size and a release stage, and is told whether that one is there. But the sizes and stages are
constants in Google's library, so the add-on reads them out of it (today full and fast, stable and
preview), asks AICore about every pairing, and builds the rest from the answers:

| On a Pixel 10 Pro | `claude-offline …` | Claude Code calls it |
|---|---|---|
| Gemini Nano 4 Full, `nano-v4-full` (stable) | `full` | `nano-full-stable` |
| Gemini Nano 4 Full [Preview], `nano-v4-full` (preview) | `full-preview` | `nano-full-preview` |
| Gemini Nano 4 Fast [Preview], `nano-v4-fast` (preview) | `fast-preview` | `nano-fast-preview` |

`offline status` lists what AICore offers this app on this phone: each model's own name, context
limit and features. `/model` inside Claude Code lists the ones that are ready, described the same
way (up to four: Claude Code has that many entries to give them).

AICore makes a model ready for an app only when the app asks, which is why one the AICore app shows
as installed can read "not downloaded" here. The add-on asks when it starts, and lets go if AICore
answers with more than 32 MB to fetch. `offline status` notes what AICore said there was to fetch,
and whether the phone was online. Tried on the Pixel 10 Pro with an app AICore had never seen, in
airplane mode: the stable full model went from "not downloaded" to ready with nothing to fetch, a
few seconds after the asking. The preview full model, which that phone no longer had, was 3.0 GB.

#### Limits

- **Only while Cinder Lite is on screen.** AICore refuses apps in the background, a foreground
  service included. The screen is kept on while the model works; if you switch away, the request
  waits for you to come back (up to 25 minutes), and an answer that was being written is cut off
  (send "continue").
- **Every turn rereads the conversation.** AICore keeps its reading of the instructions and tools
  where the model can, and nothing of the conversation itself, so the wait before the first word
  grows with the conversation. On the Pixel 10 Pro's stable full model: under a second for a short
  exchange, about 4 s at 11,000 tokens, about 8 s at 17,000, where Claude Code compacts. The preview
  models read about half as fast (full / fast: 7 s / 3 s at 7,600 tokens, 16 s / 7 s at 15,000,
  47 s / 21 s at 31,000).
- **It isn't Claude.** These are small models (Gemma 4's E2B and E4B sizes): fine for small, plain
  tasks, lost on long ones. Exact figures don't come through a compaction reliably: asked to read six
  long files and add up a number from each, put five ways, it got the total right once or twice in
  five. It sometimes stops without a word (the bridge asks once more), and can go round in circles
  on a command that keeps failing: Esc stops it. (A command refused for want of a connection is
  stopped for you at the third try.)
- **AICore's quotas.** AICore limits how much each app may ask. Over the limit it says it's busy,
  and the bridge asks again after 2 seconds, then 4, 6, 8 and 10, before telling you to wait a
  minute: a request that took seconds longer and nothing else to show for it, so `offline status`
  and `offline check` count the times. For testing, the AICore app's Settings has *Bypass quota
  limits* (it applies to every app, so turn it off afterwards).
- **One request at a time.** AICore runs one, so Claude Code's own background requests (a title for
  the conversation, say) wait their turn, or yours waits for theirs.

#### What it adds to the app

Part of this add-on is in the APK whether it's on or not: Google's ML Kit Prompt API is the only way
an app reaches AICore, and it's a library, not a download.

- **Size.** About 1.3 MB of the release APK's 6 MB.
- **License.** ML Kit and the Play services libraries it brings are Google's, under the
  [ML Kit Terms of Service](https://developers.google.com/ml-kit/terms) and the Android SDK License,
  not open source; see the notices in the APK.
- **Google's own reporting, turned off.** ML Kit reports its use to Google (through Google's
  `datatransport` library) and has no setting to stop it. The library sends with the uploaders an
  app's manifest lists, of which ML Kit brings one; Cinder Lite's manifest takes that list out, so
  each report is dropped as it's made: nothing is stored, nothing is sent, and the uploader's code
  is never loaded. `offline status` says if that ever stops being so, and `offline check` fails if
  a library update brings an uploader back. ML Kit still starts a little of itself with the app (a
  provider that only sets it up). What AICore records is a different matter: it's part of Android,
  and nothing of Cinder Lite's.

#### Checking it on your phone

`offline check` proves the add-on on the phone it's run on, with the phone's model and the real
Claude Code, a line of ok or FAIL for each thing, and PASSED or FAILED at the end:

- **A** the bridge and the model: a streamed reply, a tool call there and back, and that ML Kit has
  nothing to report to Google with;
- **B** nothing dropped without a word: a whole conversation reaches the model, one too long is
  refused in so many words, and a long tool result is cut with a note and no turn goes with it;
- **C** compaction: one short summary in the form Claude Code takes, and how many seconds;
- **D** Claude Code itself through `claude-offline`: its settings, the offline guard (its whole
  table of commands), a command run, and reading six files until it compacts by itself and carries on;
- **E** `/effort`: that high has the model think first, and what that costs;
- **F** the prefix cache: what AICore keeping its reading of the instructions and tools saves;
- **G** pictures: that an image reaches the model as one.

`offline test` finds out what the models on this phone really take, since Google's documentation and
the phones differ: each model's reported limit and features, how long it takes over prompts from
2,000 to 128,000 tokens and where it stops reading them, and whether a tool call makes the round
trip, both as AICore's own function calling and written as text.

`offline status` shows what the model was given. Of the last request, and of the last one that had
anything cut: the tokens sent out of how many came, the tool results cut short, and the wait for the
first word. While a request is being answered it says what the model is doing and for how long, and
how many are waiting behind it.

#### How it works

```
sandbox   claude-offline       sets ANTHROPIC_BASE_URL and a token, then runs claude
            │                  (run by the Claude tab itself when Claude can't work)
            │  Anthropic's Messages API, over HTTP on 127.0.0.1
            ▼
app       Bridge               checks the token; hangs up when Claude Code does
            │
          Nano                 one request at a time; fits it to the model; waits for the screen
            │  ML Kit's Prompt API (binder)
            ▼
AICore    Gemini Nano          on the phone's AI chip; text back as it's written
```

- **The bridge** (`Bridge.kt`) listens on a loopback port. Claude Code only speaks HTTP, so unlike
  `rish` this can't be a Unix socket in private storage, and other apps can reach a loopback port. So
  every request has to carry a token made fresh each time the bridge starts, which is in a file only
  Cinder Lite's own uid can read; nothing past a request's headers is read before the token is seen.
- **Making it fit** (`Wire.kt`). `claude-offline` starts Claude Code with six tools, and the bridge
  cuts each one's description to its opening lines and its arguments to the ones a phone has a use
  for: Claude Code's Grep takes fifteen, and its Bash can run in the background or outside the
  sandbox, all of it description the model would read on every turn. The instructions and the six
  tools come to some 1,500 tokens (the tools 1,239 of them, as the model counts), and a first short
  exchange to about 1,650.
- **What the model is told.** Not the Claude tab's brief, which is written for Claude with a network
  to install from, and not Claude Code's own system prompt either: that's some 7,000 characters
  written for Claude, which a small model read on every turn and had to weigh against the little
  that matters to it. `claude-offline` gives it a short one of its own in its place
  (`offline-brief.md`), in the form Google asks for with this model: sections headed `##`, under 150
  words. What it is, where it works and what's installed; to act through tools, one a turn, and go on
  to the next while work remains; to answer in plain text and never through a command; and one line
  on the network, which the app writes into every request by whether the phone has a connection
  then. Nor is it told to sign its commits "Co-Authored-By: Claude Code", as Claude Code tells a
  model at the top of every conversation: it isn't. And of Claude Code's note on where it's running,
  the bridge leaves out the advice on downloaded archives and `curl` form values, written for Claude.
- **A full context is compacted, where you can see it.** Claude Code is told the model's context
  (never less than 32,000 tokens: told of a smaller one it compacts after every turn, and the bridge
  refuses what doesn't fit anyway), so it compacts the conversation into a summary before it
  outgrows the model, at about 17,000 tokens on a 32,768-token model. Its own way of doing that is
  1,700 tokens of instructions for a long two-part write-up, asked for twice if the first isn't in
  the form it wants: minutes for this model, in which it seemed to have hung. The bridge knows that
  request and makes it a short one: a few lines asking for 300 words under four headings, no tools
  offered, the answer put in the form Claude Code takes. After compacting, Claude Code puts back the
  files that were last read, whole: up to five, which is little of Claude's context and most of this
  model's. Here they get an eighth of the model's context between them, each cut to its start and
  end with a note.
- **Nothing is dropped without a word.** A long tool result (a file read, a build's output) may be
  cut to its start and end, with a note in it saying how much went, so the model knows to read the
  rest in parts. Turns never are: a request that still doesn't fit is refused, and Claude Code says
  *Context limit reached · /compact or /clear to continue*. The one exception is the summary itself,
  which has to be written from as much of the conversation as the model can read, and says how many
  turns it couldn't.
- **Claude Code's notes go first.** Its own notes (where it's running, and the files it re-attaches
  after a compaction) are put ahead of what a turn says, where Claude Code sends them after it:
  otherwise the result of the call the model just made is followed by tens of thousands of
  characters of files it read before, and what it reads last isn't what it's to act on.
- **`/effort` is whether the model thinks first.** For Claude it's how hard to think; AICore's models
  have thinking on or off and nothing between. So of Claude Code's five levels, high and above turn it
  on, and its thoughts are passed to Claude Code, which shows them as it shows Claude's, folded away
  (before the answer: AICore can hand over the start of the answer ahead of the end of the thinking).
  Thinking is written at the model's writing speed, so it costs seconds a step.
- **What a session's requests share is read once.** Where the model has AICore's prefix cache (the
  stable one, on a Pixel 10 Pro), AICore is asked to keep its reading of the instructions and tools:
  there, 1.6 s to the first word down to 0.3 s for a 5,000-token prefix. Not with thinking on (so not
  at `/effort` high, where a session starts: `/effort medium` gets it back), or with a picture in the
  request, which the cache doesn't do. The model is also loaded as Claude Code starts
  up, so the first request doesn't wait for it.
- **Tools** reach the model as AICore's function calling where the model has it, and otherwise are
  described in the prompt, with the model's `<tool_call>` blocks read back out of its reply. Either
  way the model's own call markup is taken out of what it writes, and read as a call when AICore
  didn't hand one over.
- **Pictures** go to the model as pictures: one attached to a message, or one the Read tool gives
  back for an image file, the latest ten of a conversation (AICore's limit for a request).
- **Offline, a command that needs the internet isn't run.** A hook of the session's
  (`offline-guard`, before each Bash command) asks the app whether the phone has a connection, and
  without one refuses what can only mean the internet (`curl` or `wget` of something that isn't
  this phone, `apk add`, `pip install`, `npm install`, `git clone` of a URL, a `git pull` or `push`)
  before it runs, with the reason, leaving the model to tell you what it wanted. A command aimed at
  the phone itself is let through, and so is anything it doesn't know. The same command refused
  three times running ends the turn and tells you, since the model has been seen to try one dozens
  of times. With a connection the hook does nothing, and Claude Code asks you about the command as
  it would any other.
- **A reply of nothing is asked for again**, once, with a line telling the model what happened.
- **A request can always be given up on.** When Claude Code hangs up (Esc, or it has quit) the
  bridge sees the connection close and stops the model, whether the request was waiting its turn,
  being read or being answered. And the model is run where it can be walked away from: if AICore
  gives no sign of life for ten minutes before its first word, or three minutes between words, the
  request ends with an error and the next one gets its turn.

#### What was tried

Kept here because each of these looks like an improvement and wasn't, or looks arbitrary and isn't.
All on the Pixel 10 Pro's stable full model, November 2026, most with `tools/cinder-lab.py` (below);
a conversation put the same way gets the same answer nearly every time, so each count is of
different wordings, not repeats.

- **The summary's wording.** Its last heading asks for each step still to do, "ending with giving
  the user their answer if they haven't had it". Asked only what remained, the model would write
  "the task is complete" of one whose every step was done and whose answer had never been given.
  Tasks across a compaction: 3 of 6 before, 6 of 6 after.
- **The network line.** Written once, when a session started, it left a session begun offline
  saying it had no connection after the phone was back online. Written into every request it still
  wasn't enough once the conversation had the model saying so: a request for a web page was tried
  again 0 times of 4. With "The phone has an internet connection now." after the user's next
  message as well: 3 of 4.
- **Naming `curl`.** Asked about a web page as a question, the model said it had no way to browse
  the internet: 4 of 8 requests went to the network. With `curl` named among what's installed and a
  line saying what it's for when online: 8 of 8.
- **The instructions.** The present ones (after a review by Gemini of ours) against a longer set:
  15 of 16 tasks against 7 of 8, in fewer turns.
- **A line after every tool result** ("carry on: answer the user, or call the tool you need next"),
  to head off replies of nothing: worse. The model answered after the first of six files.
- **Temperature.** Google's advice for choosing tools on the phone is 0 to 0.2. Here 0 did no better
  than the model's own (7 of 8 each), and 0.2 worse.
- **Notes first.** At temperature 0.2, where the six-file task was going wrong: 3 of 3 with Claude
  Code's notes ahead of what a turn says, 1 of 5 with them after.
- **Naming the conversation to AICore** (`sessionId`, which its one line on the matter says is used
  "in caching"): saved nothing.
- **R8.** The shrunk build used to break Google's library, every lookup failing with a
  `NullPointerException`: R8 removed a constructor ML Kit starts itself with, which
  `proguard-rules.pro` now keeps.

`tools/cinder-lab.py` is how a change to what the model is given is tried before it's built into
the app: copied to the phone and run in the Shell (`python3 /sdcard/Download/cinder-lab.py`), it
starts Claude Code as `claude-offline` does but through a small proxy of its own, which changes
each request the way a variant says and passes it to the bridge. Each variant does the same tasks
with the app as installed, and the report says which did better. Nothing on the phone changes.

<br>

## Under the hood

Cinder Lite is a **front-end**. It does not contain, copy or reimplement Claude Code. The `claude`
binary is Anthropic's, published on the public npm registry, and **the app downloads it at runtime
from npm**, only after you agree: it first says that Claude Code is distributed separately under
Anthropic's own license, and waits for a tap. The download is what would install on a laptop. The
app checks it against the sha512 npm publishes, and lets Claude Code's own `claude install` set it
up. From then on Cinder Lite runs `claude update` once a day, in the background. You sign in with
**your own** Anthropic account through the CLI's own login. Cinder Lite provides a Linux
environment for the binary to run in, and a terminal to show it.

| Layer | What it is |
|---|---|
| UI | Termux `terminal-view` showing the `claude` TUI, plus a row of keys phones lack (esc, tab, ⇧tab, ctrl, arrows), a voice-typing key and a ⋮ menu |
| Sandbox | proot + an Alpine Linux 3.24 (musl, aarch64) rootfs, in app-private storage; phone storage at `/sdcard` |
| Engine | Anthropic's `claude` binary, the latest release: **downloaded at runtime and verified, never bundled**; updated daily |
| Auth | The CLI's own `/login`. Its browser hand-off goes through an `xdg-open` shim that opens the phone's browser |

**Claude Code's settings.** Its telemetry, error reports and own update check are off
(`DISABLE_TELEMETRY`, `DISABLE_ERROR_REPORTING`, `DISABLE_AUTOUPDATER`); the daily `claude update`
stands in for the last.

<br>

## What changed from Cinder

Cinder drove `claude --print` over stream-json and re-rendered the conversation in Jetpack Compose.
Cinder Lite shows **Claude Code's own terminal UI in a real terminal emulator** (Termux's) instead,
so everything the TUI already does comes from Claude Code itself.

|  | Cinder | Cinder Lite |
|---|---|---|
| UI | Native Compose chat transcript, tool cards, diffs, markdown/LaTeX | Claude Code's own TUI in Termux's terminal view |
| Talks to Claude via | `claude --print` + stream-json | An interactive PTY session |
| Model, permissions, history | App's own pickers and session store | Claude Code's `/model`, `/permissions`, `/resume` |
| Shell | One-shot commands on Android's host shell | A real bash in the sandbox, kept alongside Claude |
| Phone files | Upload/export buttons | Shared storage mounted at `/sdcard` |
| Claude Code install | Latest from npm, unverified | Latest from npm, sha512-verified, then Claude Code's native install, updated daily |
| Code | ~6,500 lines of Kotlin + JNI PTY library | ~2,700 lines in 8 Kotlin files, plus ~1,700 for two optional add-ons (Phone Use, App Development) and ~2,800 for the experimental Offline Model, each in its own package |
| Release APK | ~33 MB (debug) | ~6 MB, signed, R8-shrunk |

**Removed:** the stream-json bridge and transcript UI, markdown/LaTeX rendering, model/effort/
permission pickers, the session-history drawer, the custom JNI PTY library, the in-app `notify`,
`preview` and `install-apk` bridges, file upload/export, in-app dictation, the diagnostics screen and
the 32-bit proot loader.

**Added or changed** (the first five are described under [Using it](#using-it)):
- Two terminals, Claude and a shell, switched from the ⋮ menu without losing either.
- An extra-keys row for what phone keyboards lack, with voice typing through the phone's own speech
  recognizer.
- Autocorrect for Claude's prompt, through Android's spell checker.
- An `xdg-open` shim: `/login` opens the phone's browser, and files open in the app you pick.
- A bundled symbol font for characters the system fonts lack.
- First-run setup that can't run twice at once, resumes after interruption, shows download and
  install progress, and preinstalls bash, git, ripgrep, Python, Node.js and common tools.
- Sandbox helper scripts live as real files in `assets/helpers/` instead of Kotlin strings.
- `apk` reports real failures (exit codes) and streams its output; edge/testing repos are opt-in.
- Optional add-ons, off until you turn them on (⋮ → Settings → Add-ons): Phone Use, App Development and
  Offline Model. App Development is Android build tools without Gradle or duplicate JDKs: `javac` →
  `d8` → `aapt2` → `apksigner`, verified by building and installing an APK on a phone.
- Device fixes: a kernel panic on Android 15 from the staged linker's path length, the Android
  linker's config warning, 16 KB page-size support (`libtermux.so` built from source).
- Updated toolchain and runtime: AGP 9.4, Gradle 9.8, Kotlin 2.4, compileSdk 37 (Android 17),
  proot 5.1.107.96, talloc 2.5.0, Alpine 3.24.2. Third-party licences ship in the APK.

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

**Tests.** `./gradlew :app:testDebugUnitTest` runs the unit tests, which are the Offline Model's:
what the bridge makes of a request and of the model's answer (`WireTest`), the bridge itself over a
real connection with a scripted engine in the model's place (`BridgeTest`), and the offline guard
against its table of commands (`GuardTest`; `sh tools/guard-test.sh` runs the same table alone). The
model can't be tested off a phone: `offline check`, in the Shell tab, is the test of that.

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

**Adding a module.** Add-ons are called modules in the code. A module is a package under
`app/src/main/java/app/cinder/module/` and a folder under `app/src/main/assets/modules/<id>/`: `bin/`
(helpers, on PATH while it's on), `libexec/` (other files for the sandbox) and `brief.md` (what
Claude is told about it). Its Kotlin object implements `Module` (`module/Module.kt`), overriding what it needs: an install for the first time
it's turned on, prelude lines, request files, activity hooks. List it in `Modules.all`.
Manifest components only it uses get `android:enabled="false"` and go in its `components`. The base
(`MainActivity`, `SessionService`, `Sandbox`) only ever reaches a module through `Modules`. The iOS
app's `CinderModule` has the same shape.

**Claude Code updates.** Nothing to do in the app: Claude Code lives in its standard native install
in the sandbox's home (`/root/.local/bin/claude`). Its own update check slowed every start, so it's
off, and the app runs `claude update` once a day instead, as a sandbox process of its own a minute
after Claude starts. `claude update` in the shell checks right away; ⋮ → Settings → Clean reinstall
installs the latest release from scratch.

**Installing on Android 16–17.** Android 17 still installs apps targeting API 24+, so targetSdk 28 is
fine, and the app has been tested on Android 17 (API 37). Two platform policies affect sideloading it,
not the code (see also [Installing](#installing)):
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
Prompt API and the Play services libraries it brings, for the Offline Model add-on, under the ML Kit
Terms of Service and the Android SDK License. Exact versions, a
per-package license list, links to corresponding source and the full license texts are in
[`app/src/main/assets/licenses/`](app/src/main/assets/licenses/THIRD-PARTY-NOTICES.md), which ships
inside the APK.

**Claude Code itself is not included.** It is Anthropic's software under its own terms
(https://code.claude.com/docs/en/legal-and-compliance) and is downloaded at runtime by the user, from
Anthropic's own npm package. Claude and Claude Code are trademarks of Anthropic PBC. This is an
independent project, not affiliated with or endorsed by Anthropic.
