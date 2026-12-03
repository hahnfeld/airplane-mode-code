# Airplane Mode Code

**Claude Code with no laptop, and the internet optional.**

<img src="../docs/images/claude-code.png" width="360" alt="Screenshot of the app on a phone. Claude Code is cloning a repository to review its code. Under the terminal is a row of keys: esc, tab, ctrl, the arrows and a microphone.">

This app installs the real Claude Code CLI on your Android phone. Claude Code runs on the phone
itself. It is not a remote control for a computer somewhere else. It is not a chat app that sends
messages to an API. It is Anthropic's own Claude Code program, not changed in any way. It runs in a
small Linux system on the phone. You get Claude Code's own screen, tools, commands, sign-in and
updates, the same as on a laptop.

You sign in with `/login` and use the Claude plan you already pay for. You need no API key, and you
pay nothing per token.

The app is for people who travel without a laptop. You can fix a bug, write a script, organise
files or build an app from your phone. With no internet at all, the
[Offline Model](#offline-model) add-on can keep Claude Code working. It uses the
phone's own built-in model. It works on phones that have Google's AICore: Google Pixel 9 and later,
Samsung Galaxy S25 and later, and recent flagship phones from OnePlus, Xiaomi, OPPO, vivo, Honor and
Motorola. That model is a smaller helper, not Claude.

> This is an independent project. It is not affiliated with or endorsed by Anthropic.
> You sideload it: you install it from a file, not from an app store. It needs Android 11 or later
> and an arm64 (arm64-v8a) processor.
> This is the Android guide. The iOS app is slower, and you build it yourself. It is in
> [`../ios`](../ios).

<br>

## In short

- **A real install.** On the first start, the app asks for your permission. Then it downloads
  Claude Code from npm. It checks the download against the hash that npm publishes. Then Claude
  Code's own `claude install` installs it. After that, the app runs `claude update` once a day.
- **Your own Claude plan.** You sign in with Claude Code's own `/login`, in the phone's browser.
  You can use a Pro, Max, Ultra, Team or Enterprise plan. Your use counts against your plan's
  limits. A Claude Console account, an API key or a cloud provider also works, the same as on any
  computer.
- **Small and simple.** The APK (the Android app file) is about 6 MB. It contains a terminal and a
  small Alpine Linux system. The core of the app is about 2,700 lines of Kotlin in eight files.
  There are no accounts, no analytics and no servers of ours.
- **Add-ons stay off until you want them.** An add-on is an optional part of the app. There are
  three: Phone Use, App Development and Offline Model. Each one is off until you turn it on.
- **Made for touch.** Tap options and buttons in Claude Code. Pinch to resize the text. There is a
  row of the keys that phone keyboards lack, voice typing, autocorrect, and a notification when
  Claude needs you.
- **Built on Cinder.** [Cinder](https://huggingface.co/SmallAICreator/cinder) by SmallAICreator
  found out how to run Claude Code on Alpine Linux on a phone. It solved the hard parts: a proot +
  Alpine sandbox, the musl binary, the targetSdk 28 trick, and the nested-proot fake root for `apk`.
  It also had a full chat screen of its own. This app is a fork of Cinder: a project that starts
  from a copy of it. It keeps Cinder's sandbox and history (the first 24 commits are Cinder's). In
  place of Cinder's chat screen, it shows Claude Code's own terminal screen.

A sandbox is a small, separate Linux system inside the app. Claude Code and its tools run there.

Airplane Mode Code is by Matt Hahnfeld: https://github.com/hahnfeld/airplane-mode-code

*The screen pictures in this guide are illustrations, drawn from the app's own layout, text and
icons. They are not photos of a phone.*

<br>

## Installing

1. On the phone, download the APK from [Releases](https://github.com/hahnfeld/airplane-mode-code/releases).
2. Open the file. Android asks you to allow your browser or file app to install apps. Allow it, then
   install.

On the home screen, the app's name is "Air Mode Code", so that it fits. Everywhere else it is
"Airplane Mode Code".

The app is not on Google Play. It targets an older Android version on purpose
([why](#2-targetsdk--28-deliberately)), and Google Play does not accept that. Two Android rules can
affect a sideloaded app:

- **Developer verification.** Since September 2026, certified phones in Brazil, Indonesia, Singapore
  and Thailand install apps only from developers registered with Google. This includes sideloaded
  apps. It applies everywhere from 2027. An app from an unregistered developer needs an "advanced"
  install process, with a waiting period.
- **Advanced Protection mode.** If you turn it on, it blocks apps from outside an app store.

<br>

## First run

Do this on Wi-Fi, before you travel. Claude Code is a download of about 200 MB, and you need to
sign in while you have a connection.

Allow access to your files. Allow notifications too, if you want alerts from Claude. Then setup
runs as a checklist:

1. **Unpack Alpine Linux.**
2. **Get Claude Code.** The app tells you that Claude Code is Anthropic's software, not part of
   Airplane Mode Code. It links to Anthropic's terms. Then it waits for you to tap **Download** (about
   200 MB from npm).
3. **Install the base tools**: bash, git, Python, Node.js and other common tools.

<img src="../docs/images/checklist-first-run.png" width="320" alt="Illustration of the first-run checklist: Unpack Alpine Linux and Get Claude Code are ticked, and Install the base tools is in progress. A drawing of a phone, a terminal, a download and a package lights up from left to right.">

If setup stops or fails, it continues from the first row without a tick. Then Claude Code starts.
Type `/login`, and finish signing in in the phone's browser.

The app uses the same kind of checklist for other jobs: for setup, and for turning an add-on on or
off. It also uses one when Claude cannot start. Then the list shows **Start Claude** with a cross,
a **Retry** button, and **Clean reinstall** at the bottom. Clean reinstall uses the same list as
setup, with **Clear the old setup** as its first row.

Do you want the [Offline Model](#offline-model) while you travel? Then turn it on now
too. It needs a model on the phone, and that can be a download of a few GB.

**Storage.** The APK is about 6 MB. After the first run, the sandbox takes about 650 MB: Claude Code
is about 400 MB once installed, plus the Linux system and the base tools. App Development adds about 700 MB: its
tools, and a copy of the phone's own libraries.

<br>

## Using it

### Two terminals

The app has two terminals. **Claude** runs Claude Code. **Shell** is a bash command line in the same
sandbox. To switch between them, use the ⋮ menu. Both keep running, and both keep their history on
screen.

Everything inside the Claude tab is Claude Code's own, the same as on a laptop. This includes the
model picker, permission prompts, `/resume` and the slash commands.

<img src="../docs/images/text-small.png" width="300" alt="Screenshot of Claude Code in the app with small text."> <img src="../docs/images/text-large.png" width="300" alt="Screenshot of the same screen after a pinch: the text is about twice as large.">

The same screen before and after a pinch.

### Touch and keys

- **Tap in Claude Code.** Claude Code's screen responds to taps. Tap an option, a button or a
  choice to select it.
- **Tap to type.** In both tabs, a tap brings up the keyboard.
- **Pinch** with two fingers to make the text bigger or smaller.
- **Swipe** to scroll.
- **Long-press** to select text. Then copy it, or paste.
- **The keys row** has the keys that phone keyboards lack:
  - esc and tab;
  - ⇧tab, which changes Claude Code's permission mode;
  - ctrl, which applies to the next key you type;
  - the four arrow keys;
  - a microphone key for voice typing, through the phone's own speech recognition;
  - ⋮, the menu.
- **Autocorrect** works on what you type to Claude. It is on by default (⋮ → Settings →
  Autocorrect). A terminal receives each key on its own, so the keyboard cannot correct words.
  So Airplane Mode Code asks Android's spell checker about each word when you finish it. Then it fixes
  clear typing mistakes, as Gboard does. Press backspace right after a fix to undo it. Autocorrect
  changes only plain words. It never changes commands, paths or code, and it never works in the
  Shell tab.
- **Gboard tip.** You can hide Gboard's top strip and number row in Gboard's own settings: go to
  Preferences, then Suggestion strip, and Number row for passwords. Gboard treats the terminal as a
  password field.

The app includes a small symbol font (a 70 KB part of Noto Sans Symbols 2). It shows characters
that the phone's fonts lack, such as Claude Code's ⏵⏵ mode marker.

### Phone files and links

- **Phone files.** Allow file access once. Then the phone's shared storage is at `/sdcard` inside
  the sandbox. Ask Claude to save files to `/sdcard/Download`.
- **Links.** `/login` opens the phone's default browser. It goes through a small `xdg-open` helper
  that opens only https links.
- **Files.** `xdg-open <file>` sends a file from the sandbox or `/sdcard` to an app that you choose.
  Web pages go to a browser. The other app can only read the file. The helper never sends hidden
  files (logins, keys) or APKs.

### In the background

- **It keeps running.** Claude Code is a child process of the app. So the app holds it with a
  foreground service and a wake lock. To stop it, use the notification or ⋮ → Quit.
- **Notifications from Claude.** When the app is not on screen, the phone shows a notification when
  Claude Code needs you (a permission request or a question). It also shows one when a turn of a
  minute or more is finished. These come through Claude Code hooks, passed with `--settings`
  (`app-settings.json`, which sends each event to the app through `app-notify`). Your own
  Claude settings do not change. On Android 13 and later, Android asks if it can show notifications
  the first time Airplane Mode Code starts.

### The ⋮ menu

- **Shell** or **Claude**: switch to the other terminal.
- **Restart Claude** or **Restart Shell**: restart the terminal you are looking at.
- **Recent sessions**: open a past conversation again in the Claude tab. A conversation from the
  phone's own model shows the Offline Model icon.
- **Settings**.
- **Quit**: stop both terminals and close the app.

During setup, the menu has only Quit and Clean reinstall.

### Settings

Settings is a list like Android's own Settings. Each main row has a line icon. Back goes back one
screen.

<img src="../docs/images/settings.png" width="320" alt="Illustration of the Settings screen. General: Autocorrect, on. Add-ons: Phone Use, on; App Development, off; Offline Model, on. Reset: Clean reinstall. Then the app's name and version.">

- **Autocorrect**: on or off.
- **Add-ons**: a switch for each add-on. Offline Model has options, so its row opens a screen of
  its own.
- **Clean reinstall**: builds the sandbox again from the start, after you confirm. It keeps your
  login and your files in `/workspace`. It installs the latest Claude Code. If it deletes an
  add-on's downloads, that add-on is turned off.
- **The app's version**: opens **Credits**. Credits names Cinder, whose work this app is built on,
  with a link to it. It also names Claude Code and the open-source parts with their licenses, and it
  has all the notices in full.

<img src="../docs/images/settings-credits.png" width="320" alt="Illustration of the Credits screen. Built on: Cinder, by SmallAICreator; Claude Code, Anthropic's software, not part of this app. Included: proot, Alpine Linux, Termux terminal view, Noto Sans Symbols 2, Shizuku API, Google ML Kit (not open source), and All notices and licenses.">

### Installing packages

Nothing runs as the phone's root user. Packages still install in the usual way:

| Need | Command |
|---|---|
| Alpine packages | `apk add <pkg>` (stable); `apk add <pkg>@edge` / `<pkg>@testing` for rolling ones |
| Node modules | `npm install -g <pkg>` |
| Python modules | `pip install <pkg>` |
| Android build and APK decompile tools | the App Development add-on ([below](#app-development)) |

The first run installs bash, coreutils, git, ripgrep, curl, Python, Node.js, npm, ssh, make, jq and
a few more. `apk` runs under proot's `-0`, a fake root user. It needs no Magisk, no unlocked
bootloader and no changes to the phone's system.

### Trust model

When you allow file access, Claude Code and everything it runs can read and change all files under
`/sdcard`. They can also use the network. The app needs this to be useful. So read Claude Code's
permission prompts with care. With Phone Use on, Claude Code also has adb-shell power
([see below](#be-deliberate-about-turning-it-on)).

<br>

## Add-ons

The base app runs Claude Code and nothing more. Three add-ons can do more. Each add-on is off until
you turn it on in ⋮ → **Settings** → **Add-ons**.

| Add-on | What Claude can do with it | What turning it on downloads |
|---|---|---|
| [Phone Use](#phone-use) | run `adb shell` commands through Shizuku, and use apps on a separate phone screen | nothing |
| [App Development](#app-development) | build Android apps, ready to install, and take APKs apart | about 450 MB of tools, plus a copy of the phone's libraries (about 260 MB) |
| [Offline Model](#offline-model) | nothing new: it takes Claude's place when there is no network | nothing into the sandbox; AICore downloads its own model (a few GB) if needed |

When an add-on is off, Claude cannot use it. Its commands are not in the sandbox. Claude's
instructions say only that the add-on exists, and where to turn it on. The add-on's parts of the
app are also switched off in Android. For example, Phone Use's accessibility service does not
appear in Android's Settings.

### Turning an add-on on

The app shows the add-on's checklist. At the top, a small drawing shows what the add-on connects.
The drawing lights up as each part is done. Below it, there is one short row for each thing that
Airplane Mode Code installs, and for each thing that only you can allow. Each row gets a tick when it is
done.

<img src="../docs/images/checklist-phone-use.png" width="320" alt="Illustration of the checklist for turning on Phone Use. The drawing shows a terminal, a key and a phone; the terminal and key are lit. Install Shizuku, Start Shizuku and Allow this app in Shizuku are ticked. The current row, Turn on phone screen access, has an Open Settings button. Turn off and Later are at the bottom.">

- Only the current row has a line of text and a button, such as **Open Settings** or **Allow**.
- Help for a stuck row appears only after the row fails. It also appears if you tapped the button
  and the step is still not done.
- When you come back to the app, the list checks each row again. **Details**, under the list, shows
  the full log.
- Each row is checked against what is really on the phone. If the list stopped or failed (✗, with
  **Retry**), it continues from the first row without a tick. If you turn an add-on on again, rows
  that are already done get a tick at once.
- The add-on's switch in Settings turns on when the whole list is done. Until then, its row says
  **Finish setup**. Tap the row to see the list again.
- **Done** asks if it should restart Claude. Claude learns about add-ons when it starts.

### Turning an add-on off

The app asks if it should restart Claude. It also asks if it should delete the add-on's downloads.
If you say yes, a list called **Turning off …** shows this as one row, with a tick when it is done.
⋮ → Settings → Clean reinstall deletes the downloads of every add-on and turns them all off.

### Phone Use

With Phone Use, Claude can use apps on the phone for you. It works on a separate screen, in a small
floating window. Claude can also run `adb shell` commands. Both work through the Shizuku app.
Nothing is downloaded: the helpers run on the Python that the app already has.

The checklist (⋮ → Settings → Phone Use) guides you through four steps: install Shizuku, start it,
give Airplane Mode Code permission in Shizuku, and turn on the phone screen's accessibility service. When
you turn Phone Use off, the sandbox loses adb-shell power, and the service leaves Android's
Settings.

Why is Shizuku needed? Inside the sandbox, Claude and the shell run as Airplane Mode Code's own app user.
Android gives this user very few rights. So Android's system tools do not work there: `pm` for
packages, `am` for activities, `settings`, `dumpsys`, `cmd`, `input`, `wm` and others. On a computer
you would use them through `adb shell`. With Shizuku, Airplane Mode Code gives the sandbox the same access,
with only the phone.

#### What Shizuku is

[Shizuku](https://shizuku.rikka.app/) ([source](https://github.com/RikkaApps/Shizuku)) is a free,
open-source Android app by RikkaApps. It does not root the phone. It uses Android's own **Wireless
debugging** (Android 11 and later) once, to start a small background server. That server has the
same rights as `adb shell`: the `shell` user, uid 2000. Other apps can then ask Shizuku to do things
with those rights. Each app needs your permission first. You give it in a dialog, and you can take
it back in the Shizuku app at any time.

The server runs until the phone restarts. After each restart, you start it again in the Shizuku
app. Once Wireless debugging is paired, this takes a few taps. On a rooted phone, Shizuku can start
without Wireless debugging.

`rish` runs any command that `adb shell` can run. This includes everything in `/system/bin`, the
hundreds of system services behind `cmd`, and shell built-ins, pipes and loops. Some examples:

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

These commands cannot read other apps' private data or change the system partition. That needs
root.

#### Setting it up

1. In Airplane Mode Code, go to ⋮ → **Settings** → **Phone Use**. The checklist has four rows:
   - **Install Shizuku** opens Shizuku's [download page](https://shizuku.rikka.app/download/)
     (Google Play, GitHub and others).
   - **Start Shizuku** opens Shizuku. Start it with Wireless debugging. The Shizuku app shows you
     how.
   - **Allow this app in Shizuku** shows Shizuku's own permission prompt.
   - **Turn on phone screen access** opens the accessibility service settings (see below).
2. Rows that are already done have a tick. So if Shizuku is running, you see only the rows that are
   left.
3. Try it in the sandbox:

   ```sh
   rish -c 'pm list packages -3'           # one command
   rish -c 'pm list packages -3' | wc -l   # pipes and redirects work as usual
   echo hello | rish -c cat                # stdin is passed through when it isn't a terminal
   rish                                    # an interactive shell; type exit to leave
   adb shell getprop ro.build.version.release
   ```

   `rish` exits with the command's exit status. Ctrl-C also stops the command on the phone.

Claude knows about all of this. Ask it, for example, *"how many apps are installed?"* or *"turn on
dark mode"*. It then uses `rish` without being told. If Shizuku is not running, Claude tells you
what to do.

If you start Shizuku while Airplane Mode Code is open, switch to another app and back. Shizuku connects to
an app when that app comes to the front. Your sessions keep running.

#### The `adb` shim

Many scripts, and Claude itself, often use `adb shell …`. So the sandbox has a small `adb` shim (a
stand-in command):

| You type | What runs |
|---|---|
| `adb shell <command…>` | `rish -c '<command…>'`. The arguments are joined with spaces, as real `adb shell` does. |
| `adb shell` | `rish`, the interactive shell |
| anything else (`adb devices`, `adb connect`, `adb install`, …) | the real adb client, if you installed it with `apk add android-tools`. For example, to control *another* device over the network. Without it, the shim explains that only `adb shell` works. |

To install an APK on this phone, you do not need `adb install`. Copy the file to `/sdcard/Download`
and open it there. Or run `rish -c 'pm install /sdcard/Download/app.apk'`.

#### How it works

Shizuku has its own `rish` command, but it cannot run here. It starts Android's Java runtime
(`app_process`), and that cannot load inside proot. Android lets the app *run* files in `/system`,
but not *read* them, and proot needs to read them. So the app itself talks to Shizuku. The sandbox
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

- **The bridge** (`ShizukuBridge.kt`) is a Unix socket at the sandbox's
  `/usr/local/libexec/rish.sock`, in Airplane Mode Code's private storage. It is open only while Phone Use
  is on. Other apps cannot reach it. Even so, every connection is checked: the bridge serves only
  processes that run as Airplane Mode Code's own uid (its sandbox). `rish` also checks that the socket
  belongs to Airplane Mode Code.
- **The service** (`ShellService.kt`) is a Shizuku *user service*. Shizuku starts it from
  Airplane Mode Code's own APK, in a separate process with shell rights. It runs one shell for each `rish` call.
- **Output goes through pipes**, not straight to your terminal. Android's security policy (SELinux)
  does not let the shell user write to the app's terminal device. So the app copies the output
  across. Input goes the other way: from `rish`, over the socket, into the command's stdin.
- **Ctrl-C, or closing `rish`,** stops the command and everything it started. So a pipeline such as
  `logcat | grep x` also ends. When you turn Phone Use off, the bridge stops listening, and the
  Shizuku service shuts down.

#### Limits

- **No real terminal.** Interactive `rish` works line by line, like piping into `adb shell`.
  Full-screen programs such as `top` (without `-n 1`) or `vi` do not work. You cannot edit the
  prompt line.
- **`rish -c` at a terminal gets no keyboard input.** If a command needs input, pipe it in.
- **Signals end the command; they do not reach it.** Ctrl-C, SIGTERM and SIGHUP stop it. Other
  signals are not passed on.
- **Commands see the phone's file system, not the sandbox's.** `/sdcard` is the same in both. But
  `/workspace`, `/tmp` and the rest of the sandbox are in Airplane Mode Code's private storage, and the
  shell user cannot read it. To give a file to a `rish` command (for example, an APK for
  `pm install`), put it under `/sdcard` first.
- **You must start Shizuku again after every restart of the phone**, unless the phone is rooted.

#### The phone screen: Claude drives apps in a picture-in-picture window

<img src="../docs/images/phone-use.png" width="280" alt="Screenshot. Claude Code was asked whether wireless debugging is on. A small floating window in the corner shows the phone's Developer options, which Claude is using."> <img src="../docs/images/phone-use-open.png" width="280" alt="Screenshot of the same window opened to full size. A bar at the top says: Claude waits while you use the phone screen, with a button, Hand back to Claude.">

Claude using the phone's settings in the floating window, and the same window opened so that you
can take over.

With Phone Use on, Claude can also use apps for you. It uses them on a **separate virtual screen**.
This screen appears in a small window that floats over everything, like a video. The apps that
Claude opens run there, not on your screen. So you can keep using your phone and watch what Claude
does. You can drag the window anywhere, or make it bigger and take control. Ask, for example,
*"open Settings on the phone screen and tell me the Android version"*. Claude then uses the `phone`
command:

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

After each action (`open`, `close`, `link`, `click`, `type`, `scroll`, `hold`, `doubletap`, `find`,
`read`, `tap`, `swipe`, `text`, `key`), the command waits for the screen to stop changing. Then it
lists the screen, the same way `phone ui` does (when Accessibility is on, see below). So Claude sees
the result of every step.

- `click` and `type` name their element. So their approval prompts say what Claude is acting on.
- If an element has changed, or is behind a dialog or popup, the action is refused. The command
  lists the current screen instead.
- Password fields are marked, and their text is never listed.
- A very long screen is cut, with a note to scroll.

These are the same commands as on iOS ([ios/README.md](../ios/README.md)), with the same output.
`phone help` lists the few commands that only Android has: `phone start landscape`, and keys other
than back, enter, tab, del, space, letters and digits.

`phone ui` reads the screen through Android's accessibility API, the same way a screen reader does.
So Claude works from real buttons and text fields, not by guessing from pictures. For this, turn on
**Airplane Mode Code phone screen** once, in Settings → Accessibility. Phone Use's checklist takes you
there when you turn it on. If Claude tries the phone screen without it, a message on the phone says
what to turn on. On a sideloaded app, Android may first call it a "restricted setting". Then go to
App info → ⋮ → Allow restricted settings. Until the service is on, Claude can still use
`phone shot` and screen coordinates. The service reads only the phone screen, and only when a
`phone` command asks.

**Taking control.** Tap the window, then its expand button. Now the phone screen is yours: your
touches go to its apps, and Back is its Back. Claude's next action waits until you give the screen
back. Then Claude is told that the screen may have changed. To give it back, tap **Hand back to
Claude** in the bar above it. Or swipe home, or switch apps. The window then gets small again,
without closing.

How it works: Airplane Mode Code's Shizuku service creates the virtual display with adb-shell rights. It
does this the same way as scrcpy's `--new-display`. The display draws straight into the floating
window, with no video encoding or streaming. Taps, swipes and keys reach it as input events from the
Shizuku service, without a new process for each one. `phone key` sends only keys that an app
handles. It never sends power, volume or media keys, because Android applies those to the whole
phone. The display has its own focus and no keyboard. So taps and typing there never reach your
screen, and yours never reach it. Closing the window (its ✕, a swipe, or `phone stop`) closes the
display and the apps on it. They do not move to your screen. Turning Phone Use off also closes it.

Limits:

- If an app is already open on your screen, it moves to the phone screen when Claude opens it
  there. Android keeps one window for each app.
- Apps that block screenshots (banking apps, for example) show black in `phone shot`. `phone ui`
  can still see them. Some of these apps do not run at all while an accessibility service is on.
- With Android's Advanced Protection on, accessibility services from outside the Play Store are
  blocked. Then only `phone shot` and coordinates work.
- In the small window, you can watch but not control. Android uses touches there for its own
  window controls.
- While the phone is asleep, the apps on the phone screen pause too. Claude is told. They continue
  when you turn the screen on again.
- When you take control, you can tap, scroll and go Back. But no keyboard appears for text fields,
  because it would type into the app on your own screen. Ask Claude to type instead.

#### Be deliberate about turning it on

While Phone Use is on, everything in the sandbox has adb-shell power. This includes Claude. So it
can uninstall apps, change settings, give permissions and tap the screen. It can also use apps on
the phone screen, where you are signed in to them.

Claude Code's permission prompts still apply to Claude's own commands. So check `rish`, `adb shell`
and `phone` calls as you would check any other command. But the prompts do not cover what those
commands run in turn. A package's install script, or the build of a project you downloaded, gets
the same power.

Claude is told to treat what it reads on screen, on the web and in files as data, not as
instructions. It is also told to ask you before it sends, pays, installs or changes security
settings. This is guidance, not a guarantee. A page or app can be built to mislead Claude.

Turn Phone Use off when you do not need it: ⋮ → **Settings** → **Phone Use**. But code in the
sandbox runs as the app itself, so it could turn that switch on again. The switch that nothing in
the sandbox can undo is in the Shizuku app: remove Airplane Mode Code's permission there.

### App Development

With App Development, Claude can build Android apps on the phone, ready to install. It can also take
existing APKs apart (decompile them). To turn it on, go to ⋮ → **Settings** → **App Development**,
then tap **Download**. The checklist has three rows: the phone's libraries, the build tools, and
apktool and jadx. It downloads about 450 MB of tools, and copies about 260 MB of the phone's own
libraries. This takes a few minutes, so use Wi-Fi.

- **The build pipeline** (`android-sdk-install`): Alpine's OpenJDK 17 (`javac`, `keytool`),
  Termux's aarch64 `aapt2`, the `d8` and `apksigner` jars, and Google's `android.jar`. Together they
  run `javac` → `d8` → `aapt2` → `apksigner`. Google's own SDK build-tools and NDK are x86-64
  programs, so they cannot run on an ARM phone. Gradle-based Android builds cannot run either,
  because the Android Gradle Plugin downloads x86-64 tools.
- **Termux's Android programs** (`termux-install <pkg>`, including cross-compilers). They need the
  phone's bionic libraries, and only the app can read those. So turning App Development on copies
  them into the sandbox. Then `android-bootstrap` points each program at them.
- **APK tools** (`apk-tools-install`): apktool (with `baksmali` and `smali` shims) and jadx, on
  Alpine's JDK.

To install an APK that it built, Claude uses `rish` if Phone Use is on (`pm install`, with the APK
sent on stdin). Otherwise it copies the APK to Downloads, for you to open. If a part goes missing
later, its installer puts it back the next time it runs. Turning the add-on off hides its commands
from Claude. You can keep the downloads, or delete them.

### Offline Model

With Offline Model, Claude Code keeps working with no internet, on the phone's own model. Android's
AICore runs Gemini Nano on the phone's AI chip. While this add-on is on, Airplane Mode Code gives that
model to Claude Code in place of Anthropic's API. Claude Code itself is the same unchanged program.
The app points it at the phone with `ANTHROPIC_BASE_URL`, Claude Code's own setting for gateways.
Your Claude login is not used or changed.

It is not Claude. It is a much smaller helper, good for small, simple tasks. It answers only while
Airplane Mode Code is on the screen. It works only on Android.

> **Tested** on a Pixel 10 Pro with Android 17, in November 2026. Its
> stable model (Gemini Nano 4 Full, `nano-v4-full`, 32,768 tokens) passed every line of
> `offline check` there, in the R8-shrunk release build. The checks included: tool calls in both
> directions; a conversation over the limit refused, not cut; a compaction in 13 to 19 seconds;
> Claude Code compacting by itself and continuing; thinking at `/effort` high; and pictures. Other
> phones and other models have not been tried. `offline check` tells you how yours does.

**What it needs.**

- A phone with AICore, Android's system for running Google's Gemini Nano model on the phone.
  [Google's list](https://developers.google.com/ml-kit/genai#device-support) (updated November
  2026) names these phones, among others:
  - Google Pixel 9, 10 and 11 (all models).
  - Samsung Galaxy S25 and S26 (all models), Z Flip7, Z Flip8, Z Fold7 and Z Fold8.
  - OnePlus 13 and 15.
  - Xiaomi 15, 15T, 17 and 17T; POCO F7 Ultra and F8.
  - OPPO Find X8, X9 and X10, Find N5 and N6, and Reno 14 Pro to 16 Pro.
  - vivo X200, X300 and X500.
  - Honor Magic 7 and Magic 8 Pro, Magic V5 and V6.
  - Motorola Razr 60 Ultra, Razr Ultra 2025 and Edge 70 Pro.
  The list changes, and the model a phone gets depends on its memory and its Android version. This
  add-on has been tested on one phone only, a Pixel 10 Pro.
- A locked bootloader.
- A model on the phone with room for Claude Code: a context of at least 8,000 tokens.

The test phone's stable model has 32,768 tokens, so it needs nothing more. Google's documentation
says that the stable models of other phones take under 4,000 tokens. That is too little. On those
phones, you need the **AICore Developer Preview** models. Go to Settings → System → Developer
options → AICore Settings → Enable AICore Developer Preview. Then download a model in the AICore
app. `offline status` lists each model with its limit.

**Turning it on.** Go to ⋮ → **Settings** → **Offline Model**. The checklist finds a model through
AICore. It gets a tick when a model with room for Claude Code is ready. If the phone's model is too
small, the checklist says so, and says what to do. Usually a model is on the phone already.

A model that AICore lists as "not downloaded" must be requested once, even if the phone has it. The
add-on requests it by itself. If that turns out to be a real download (a few GB), the add-on lets
you start it. Use the **Get …** row (for example, **Get Gemini Nano Full [Preview]**) in ⋮ →
Settings → Offline Model, or run `offline download full`. The download's progress shows under the
terminal.

**Using it.** While the add-on is on, the Claude tab checks the connection each time Claude starts.
If the phone has no working internet connection, Claude starts on the phone's model, and says so.
With a connection, Claude starts as usual, on your Claude account. ⋮ → **Settings** → **Offline
Model** has one choice:

<img src="../docs/images/settings-offline-model.png" width="320" alt="Illustration of the Offline Model settings screen: When offline is selected, Always is not. Below them, a row to get a model that is not downloaded yet.">

| ⋮ → Settings → Offline Model | The Claude tab runs on the phone's model |
|---|---|
| When offline (the default) | when Claude starts without a working connection |
| Always | every time, with or without a connection (to try it, or to use it without a Claude account) |

A session stays on the side it started on. If the connection goes or comes back while Claude is
running, use ⋮ → Restart Claude to check again. The two sides keep separate conversations. To open
a conversation that began on the phone's model, use ⋮ → Recent sessions, while the add-on is on.
These conversations show the add-on's icon.

How a session on the phone's model is different:

- **Six tools** (Bash, Read, Edit, Write, Glob, Grep). No MCP servers. Simple permission prompts.
- **Its own settings and history** (`/root/.claude-offline`). Your first-run answers and trusted
  folders are copied in once. Your Claude permissions, CLAUDE.md and hooks are not used.
- **`/model`** lists the phone's models that are ready. The model you pick is kept for the next
  start.
- **`/effort`** sets whether the model thinks first. At high and above, it does. A session starts
  at high. `/effort medium` is quicker: no thinking, so each step takes a few seconds less.
- **Compaction** (when Claude Code shortens the conversation into a summary) happens much sooner,
  because the context is small. It takes about 15 seconds. It shows as usual: *Compacting
  conversation…*
- **When offline, commands that need the internet do not run** (`curl`, `apk add`,
  `pip install`…). The model is told why, and it should tell you what it wanted to do.
- **Pictures** go to the model. Documents (PDFs) do not.
- **A line under the terminal says what the model is doing**, once a request has taken a few
  seconds. It can be reading so many tokens, writing, waiting behind another request, or held back
  by Android's quota. Claude Code's own spinner looks the same in all these cases.
- **The screen stays on** while the model works on a request. This is because AICore stops the
  model as soon as the app leaves the screen. If you do leave, a notification says that the work is
  paused until you come back.

**With Phone Use on**, the phone's model can use the phone too. Say the word "phone" in what you
ask ("what is the phone's battery level?", "open Settings on the phone and tell me the Android
version"). The model is told how to use the phone only in a conversation that mentions it. It can
run Android's commands (`pm`, `am`, `settings`, `dumpsys`). It can also open an app and go through
its screens: `phone open Settings`, `phone tap 'About phone'`, `phone back`. Each of these prints
the whole screen as text. It manages short errands: for example, it read the Android version from
Settings → About phone. It does not manage long ones. **With App Development on**, the phone's model can use its tools too, and needs no telling: asked,
it wrote a small Java program, compiled it with `javac` and ran it. It knows Android's build tools
by name but not their options (it ran `d8` with options `d8` does not have, and stopped). So it
does not manage to build an app.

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
| `model` | `auto`, or a model's name | The model Claude starts on. The last choice wins, here or in `/model`. `auto`: Google's default if it has room, otherwise the ready model with the most context |
| `limit` | `auto`, or tokens (8000 or more) | The context to work within, if AICore's own figure is wrong |
| `tools` | `auto`, `native`, `text` | For testing: tools as AICore's function calling, or written into the prompt |
| `caching` | `auto`, `off` | For testing: whether AICore keeps its reading of the instructions and tools between requests |
| `temperature` | `auto`, or 0 to 1 | For testing: the model's own, or a number. Do not change it: 0 did no better here, and 0.2 did worse |
| `images` | `auto`, `off` | For testing: whether pictures are given to the model |

`offline set KEY default` resets one setting. `offline check` and `offline test` save their reports
in `/sdcard/Download/` (`offline-check.txt`, `offline-test.txt`). `claude-offline`
exits with status 78 when it could not start (no bridge, or no model ready). The Claude tab then
leaves the reason on screen, and tries again when you press Enter.

#### Models

The app's code does not name any model. AICore's API has no list of models. An app asks for a
size and a release stage, and AICore says if that model is there. But the sizes and stages are
constants in Google's library. So the add-on reads them from the library (today: full and fast,
stable and preview). It asks AICore about every pair, and builds the rest from the answers:

| On a Pixel 10 Pro | `claude-offline …` | Claude Code calls it |
|---|---|---|
| Gemini Nano 4 Full, `nano-v4-full` (stable) | `full` | `nano-full-stable` |
| Gemini Nano 4 Full [Preview], `nano-v4-full` (preview) | `full-preview` | `nano-full-preview` |
| Gemini Nano 4 Fast [Preview], `nano-v4-fast` (preview) | `fast-preview` | `nano-fast-preview` |

`offline status` lists what AICore offers this app on this phone: each model's own name, context
limit and features. `/model` inside Claude Code lists the models that are ready, described in the
same way. It shows up to four, because Claude Code has four places for them.

AICore makes a model ready for an app only when the app asks for it. So a model that the AICore app
shows as installed can appear here as "not downloaded". The add-on asks when it starts. It stops if
AICore answers with more than 32 MB to download. `offline status` shows what AICore said it had to
download, and whether the phone was online. A test on the Pixel 10 Pro, with an app that AICore had
never seen, with the phone offline: the stable full model went from "not downloaded" to ready with nothing
to download, a few seconds after the request. The preview full model, which that phone no longer
had, was 3.0 GB.

#### Limits

- **Only while Airplane Mode Code is on screen.** AICore refuses apps in the background, even with a
  foreground service. The screen stays on while the model works. If you switch away, the request
  waits for you to come back (up to 25 minutes). An answer that was being written is cut off. Send
  "continue".
- **Each turn reads the whole conversation again.** Where the model allows it, AICore keeps its
  reading of the instructions and tools. It keeps nothing of the conversation itself. So the wait
  before the first word grows with the conversation. On the Pixel 10 Pro's stable full model: under
  a second for a short exchange, about 4 s at 11,000 tokens, and about 8 s at 17,000, where Claude
  Code compacts. The preview models read about half as fast (full / fast: 7 s / 3 s at 7,600
  tokens, 16 s / 7 s at 15,000, 47 s / 21 s at 31,000).
- **It is not Claude.** These are small models (Gemma 4's E2B and E4B sizes). They are fine for
  small, simple tasks, and they get lost on long ones. Exact numbers do not survive a compaction
  reliably. In one test, the model read six long files and added up a number from each. Over five
  wordings of the task, it got the total right once or twice. Sometimes it stops without a word (the
  bridge then asks once more). It can also repeat a failing command again and again: press Esc to
  stop it. (If a command is refused because there is no connection, the app stops it for you at the
  third try.)
- **AICore's quotas.** AICore limits how much each app may ask. Over the limit, it says it is busy.
  The bridge then asks again after 2 seconds, then 4, 6, 8 and 10 seconds. After that, it tells you
  to wait a minute. Such a request takes seconds longer and shows nothing else, so `offline status`
  and `offline check` count these cases. For testing, the AICore app's Settings has *Bypass quota
  limits*. It applies to every app, so turn it off afterwards.
- **One request at a time.** AICore runs one request at a time. So Claude Code's own background
  requests (for example, a title for the conversation) wait for yours, or yours waits for theirs.

#### What it adds to the app

Part of this add-on is in the APK, whether the add-on is on or off. Google's ML Kit Prompt API is
the only way for an app to reach AICore, and it is a library, not a download.

- **Size.** About 1.3 MB of the release APK's 6 MB.
- **License.** ML Kit and the Play services libraries it brings are Google's. They are under the
  [ML Kit Terms of Service](https://developers.google.com/ml-kit/terms) and the Android SDK License.
  They are not open source. See the notices in the APK.
- **Google's own reporting, turned off.** ML Kit reports its use to Google, through Google's
  `datatransport` library. It has no setting to stop this. The library sends reports through the
  uploaders that the app's manifest lists, and ML Kit brings one uploader. Airplane Mode Code's manifest
  removes that list. So each report is dropped as soon as it is made: nothing is stored, nothing is
  sent, and the uploader's code never loads. `offline status` tells you if this ever stops being
  true. `offline check` fails if a library update brings an uploader back. ML Kit still starts a
  small part of itself with the app (a provider that only sets it up). What AICore records is a
  different matter: AICore is part of Android, not part of Airplane Mode Code.

#### Checking it on your phone

`offline check` tests the add-on on the phone where it runs, with the phone's model and the real
Claude Code. It prints ok or FAIL for each item, and PASSED or FAILED at the end:

- **A** the bridge and the model: a streamed reply, a tool call in both directions, and that ML Kit
  has nothing to send reports to Google with;
- **B** nothing dropped silently: a whole conversation reaches the model; one that is too long is
  refused, with a clear message; a long tool result is cut with a note, and no turn is lost with it;
- **C** compaction: one short summary in the form Claude Code expects, and how many seconds it took;
- **D** Claude Code itself, through `claude-offline`: its settings, the offline guard (its whole
  table of commands), a command run, and reading six files until it compacts by itself and
  continues;
- **E** `/effort`: that high makes the model think first, and what that costs;
- **F** the prefix cache: how much time AICore saves by keeping its reading of the instructions and
  tools;
- **G** pictures: that an image reaches the model as an image.

`offline test` finds out what the models on this phone can really take, because Google's
documentation and the phones differ. It reports each model's limit and features. It times prompts
from 2,000 to 128,000 tokens, and finds where the model stops reading them. It also checks whether
a tool call works in both directions, both as AICore's own function calling and written as text.

`offline status` shows what the model was given. It shows this for the last request, and for the
last request that had anything cut: how many tokens were sent out of how many arrived, which tool
results were cut short, and the wait for the first word. While a request is being answered, it
shows what the model is doing and for how long, and how many requests are waiting behind it.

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

- **The bridge** (`Bridge.kt`) listens on a loopback port. Claude Code speaks only HTTP. So, unlike
  `rish`, the bridge cannot be a Unix socket in private storage, and other apps can reach a loopback
  port. For this reason, every request must carry a token. The token is new each time the bridge
  starts. It is in a file that only Airplane Mode Code's own uid can read. The bridge reads nothing after a
  request's headers until it has seen the token.
- **Making it fit** (`Wire.kt`). `claude-offline` starts Claude Code with six tools. The bridge cuts
  each tool's description to its first lines. It also keeps only the arguments that are useful on a
  phone. For example, Claude Code's Grep takes fifteen arguments, and its Bash can run in the
  background or outside the sandbox. The model would read all of that description on every turn.
  The instructions and the six tools come to about 1,500 tokens (1,239 of them for the tools, as the
  model counts). A first short exchange comes to about 1,650.
- **What the model is told.** It does not get the Claude tab's instructions. Those are written for
  Claude, with a network to install from. It also does not get Claude Code's own system prompt. That
  prompt is about 7,000 characters written for Claude. A small model read it on every turn, and had
  to weigh it against the little that matters to it. In its place, `claude-offline` gives the model
  a short prompt of its own (`offline-brief.md`). It is in the form that Google asks for with this
  model: sections headed `##`, and short (about 170 words). It says what the model is, where it works and what
  is installed. It tells the model to act through tools, one per turn, and to continue while work
  remains. It tells the model to answer in plain text, never through a command. It tells the model to answer
  questions about the world from memory. It has one line about the network. The app writes that line into every request, based on whether the phone has a
  connection at that moment. The model is also not told to sign its commits "Co-Authored-By: Claude
  Code", as Claude Code tells a model at the start of every conversation, because it is not Claude
  Code's model. Claude Code also sends a note about where it is running. From that note, the bridge
  removes the advice about downloaded archives and `curl` form values, which is written for Claude.
- **A full context is compacted, where you can see it.** Claude Code is told the model's context
  size, but never less than 32,000 tokens. (Told a smaller size, it compacts after every turn, and
  the bridge refuses what does not fit anyway.) So Claude Code compacts the conversation into a
  summary before it grows too big for the model: at about 17,000 tokens on a 32,768-token model.
  Claude Code's own way to compact uses 1,700 tokens of instructions for a long, two-part summary. If
  the first answer is not in the right form, it asks again. For this model, that took minutes, and
  it seemed to have stopped. The bridge recognises that request and makes it short: a few lines that
  ask for 300 words under four headings, with no tools offered. The bridge then puts the answer in
  the form that Claude Code expects. After compacting, Claude Code adds back the files that were read
  last, whole: up to five. That is a small part of Claude's context, but most of this model's. Here
  the five files share an eighth of the model's context. Each is cut to its start and end, with a
  note.
- **Nothing is dropped silently.** A long tool result (a file read, a build's output) may be cut to
  its start and end. A note in it says how much was removed, so the model knows to read the rest in
  parts. Turns are never cut. A request that still does not fit is refused, and Claude Code says
  *Context limit reached · /compact or /clear to continue*. The one exception is the summary itself.
  It must be written from as much of the conversation as the model can read. It says how many turns
  it could not read.
- **Claude Code's notes go first.** Claude Code sends its own notes (where it is running, and the
  files it adds back after a compaction) after the turn's content. The bridge puts them before it.
  Otherwise, the result of the call that the model just made is followed by tens of thousands of
  characters of files it read earlier. Then the last thing the model reads is not the thing it must
  act on.
- **`/effort` sets whether the model thinks first.** For Claude, effort means how hard to think.
  AICore's models only have thinking on or off. So of Claude Code's five levels, high and above turn
  thinking on. The model's thoughts are passed to Claude Code, which shows them as it shows Claude's,
  folded away, before the answer. (AICore can send the start of the answer before the end of the
  thinking.) The model writes its thoughts at its normal writing speed, so thinking costs seconds
  per step.
- **What a session's requests share is read once.** Some models have AICore's prefix cache (the
  stable one on a Pixel 10 Pro has it). For those, AICore is asked to keep its reading of the
  instructions and tools. There, for a 5,000-token prefix, the time to the first word goes from
  1.6 s to 0.3 s. This does not work with thinking on (so not at `/effort` high, where a session
  starts; `/effort medium` brings it back). It also does not work with a picture in the request,
  because the cache does not support pictures. The model is also loaded while Claude Code starts,
  so the first request does not wait for it.
- **Tools** reach the model as AICore's function calling, where the model supports it. Otherwise,
  they are described in the prompt, and the bridge reads the model's `<tool_call>` blocks out of
  its reply. Either way, the bridge removes the model's own call markup from what it writes. It
  reads that markup as a call when AICore did not send one.
- **Pictures** go to the model as pictures. This includes a picture attached to a message, and one
  that the Read tool returns for an image file. The model gets the latest ten in a conversation
  (AICore's limit for one request).
- **When offline, commands that need the internet do not run.** Before each Bash command, a hook of
  the session (`offline-guard`) asks the app if the phone has a connection. Without one, it refuses
  commands that can only mean the internet, before they run, and gives the reason. These include
  `curl` or `wget` of something that is not this phone, `apk add`, `pip install`, `npm install`,
  `git clone` of a URL, and `git pull` or `push`. The model is left to tell you what it wanted. A
  command aimed at the phone itself is allowed, and so is any command the hook does not know. If the
  same command is refused three times in a row, the turn ends and you are told. (The model has been
  seen to try one command dozens of times.) With a connection, the hook does nothing, and Claude
  Code asks you about the command as it would about any other.
- **An empty reply is asked for again**, once, with a line that tells the model what happened.
- **A request can always be stopped.** When Claude Code hangs up (Esc, or it has quit), the bridge
  sees the connection close and stops the model. This works whether the request was waiting, being
  read or being answered. The bridge also never waits forever. AICore may show no sign of life for
  ten minutes before its first word, or for three minutes between words. Then the request ends with
  an error, and the next request can start.

#### What was tried

Each item below looks like an improvement but was not, or looks random but is not. All tests were
on the Pixel 10 Pro's stable full model, in November and December 2026. Most used `tools/offline-lab.py` (see
below). The same conversation gets the same answer nearly every time. So each count is over
different wordings, not repeats.

- **The summary's wording.** Its last heading asks for each step still to do, "ending with giving
  the user their answer if they haven't had it". Before, it asked only what remained. Then the model
  wrote "the task is complete" when all steps were done, even if the user never got the answer.
  Tasks that crossed a compaction: 3 of 6 before, 6 of 6 after.
- **The network line.** Written once, at the start of a session, it failed. A session that began
  offline kept saying it had no connection after the phone was back online. Written into every
  request, it was still not enough once the conversation had the model saying so: a request for a
  web page was tried again 0 times out of 4. With "The phone has an internet connection now." also
  added after the user's next message: 3 of 4.
- **Naming `curl`.** Asked about a web page as a question, the model said it had no way to browse
  the internet: 4 of 8 requests went to the network. With `curl` named among what is installed, and
  a line saying what it is for when online: 8 of 8. (The line is narrower now: see "Questions about
  the world" below.)
- **The instructions.** The present ones (after Gemini reviewed ours) against a longer set: 15 of 16
  tasks against 7 of 8, in fewer turns.
- **Questions about the world.** Asked about a town or a train route, the model asked back ("which
  Ella?"), said it was a coding agent, or fetched a search page that told it nothing: 2 of 6
  questions answered. The model does this with no instructions at all (3 of 6), and more without
  thinking (1 of 6). What helped was to say it firmly: the model is an assistant as well as a
  coding agent, it knows a lot about the world, it must answer from memory, and it must never ask
  what a well-known name means. Also, `curl` is for an address the user gives, and cannot search
  the web. Together: 5 of 6, none through a tool. The cost: the one it missed, it answered wrongly
  where before it asked. A task that finds one line among a few files passed 2 of 3 times with the old
  wording and 2 of 3 with the new: it fails about that often however the model is told.
- **A Google engineer's review of the instructions** (December). It gave four ideas. Each was
  tried on small everyday jobs: fix a crash, make tests pass, rename a function, read a CSV file,
  find a line in a long file. The app does 15 of the 17. None of the four did better.
  - Their instructions in place of ours: one job fewer of ten, and a rename that ran for ten
    minutes.
  - Their rule to end multi-step work by naming the files changed: 13 of 17. It did the two jobs
    the app fails, and failed four that the app does.
  - The model's thinking given back to it between tool calls, as text: it kept writing until the
    conversation was too long for it.
  - Every tool result cut to 80 lines: three times quicker when the first lines were enough. But
    when the line it needed was in the part cut out, it did not go and look: 14 of 17.
- **Phone Use.** A first note listed the phone commands: 0 of 3 jobs. The model ran `pm` and
  `dumpsys` without `rish`, and stopped at the first command that failed. Notes that showed each
  command by example did better: 1 of 3, then 2 of 3. But on the phone screen, the model opened
  Settings and stopped at its first screen. The item it needed (About phone) was below that screen,
  and going into an item took three commands: find it, read its number, click it. So the model now
  gets a simpler `phone` command. `phone open` and `phone tap 'text'` print the whole screen,
  scrolled through, as plain text, and `tap` finds the item by its text. With that and a note of two
  lines, worded three ways: 2, 3, then 4 of 5. The last wording says that what the phone has must be
  read from a screen, never said from memory. Android's commands now go through Shizuku by
  themselves, so a bare `pm` works. But given to every conversation, that note cost the everyday
  jobs: 15 of 22, where the app does 19 without it. So the model gets the note only once you have
  said "phone". A conversation that never mentions the phone is sent exactly what it was sent
  before.
- **A line after every tool result** ("carry on: answer the user, or call the tool you need next"),
  to prevent empty replies: worse. The model answered after the first of six files.
- **Temperature.** Google's advice for choosing tools on the phone is 0 to 0.2. Here, 0 did no
  better than the model's own setting (7 of 8 each), and 0.2 did worse.
- **Notes first.** At temperature 0.2, where the six-file task was going wrong: 3 of 3 with Claude
  Code's notes before the turn's content, 1 of 5 with them after.
- **Naming the conversation to AICore** (`sessionId`, which AICore's only line about it says is used
  "in caching"): saved nothing.
- **R8.** The shrunk build used to break Google's library: every lookup failed with a
  `NullPointerException`. R8 had removed a constructor that ML Kit uses to start itself.
  `proguard-rules.pro` now keeps it.

`tools/offline-lab.py` tests a change to what the model is given, before the change goes into the
app. Copy it to the phone and run it in the Shell tab (`python3 /sdcard/Download/offline-lab.py`).
It starts Claude Code as `claude-offline` does, but through a small proxy of its own. The proxy
changes each request as a variant says, and passes it to the bridge. Each variant does the same
tasks with the app as installed, and the report says which did better. Nothing on the phone
changes.

<br>

## Under the hood

Airplane Mode Code is a **front-end**. It does not contain, copy or reimplement Claude Code. The `claude`
program is Anthropic's, published on the public npm registry. **The app downloads it at runtime from
npm**, and only after you agree. First, it says that Claude Code is distributed separately, under
Anthropic's own license. Then it waits for a tap. The download is the same file that would install
on a laptop. The app checks it against the sha512 hash that npm publishes. Then Claude Code's own
`claude install` installs it. After that, Airplane Mode Code runs `claude update` once a day, in the
background. You sign in with **your own** Anthropic account, through the CLI's own login.
Airplane Mode Code provides a Linux environment for the program to run in, and a terminal to show it.

| Layer | What it is |
|---|---|
| UI | Termux `terminal-view` showing the `claude` TUI, plus a row of keys phones lack (esc, tab, ⇧tab, ctrl, arrows), a voice-typing key and a ⋮ menu |
| Sandbox | proot + an Alpine Linux 3.24 (musl, aarch64) rootfs, in app-private storage; phone storage at `/sdcard` |
| Engine | Anthropic's `claude` binary, the latest release: **downloaded at runtime and verified, never bundled**; updated daily |
| Auth | The CLI's own `/login`. Its browser step goes through an `xdg-open` shim that opens the phone's browser |

**Claude Code's settings.** Its telemetry, error reports and own update check are off
(`DISABLE_TELEMETRY`, `DISABLE_ERROR_REPORTING`, `DISABLE_AUTOUPDATER`). The daily `claude update`
replaces the update check.

<br>

## What changed from Cinder

Cinder ran `claude --print` over stream-json, and drew the conversation again in Jetpack Compose.
Airplane Mode Code instead shows **Claude Code's own terminal UI in a real terminal emulator** (Termux's).
So everything that the TUI does comes from Claude Code itself.

|  | Cinder | Airplane Mode Code |
|---|---|---|
| UI | Native Compose chat transcript, tool cards, diffs, markdown/LaTeX | Claude Code's own TUI in Termux's terminal view |
| Talks to Claude via | `claude --print` + stream-json | An interactive PTY session |
| Model, permissions, history | App's own pickers and session store | Claude Code's `/model`, `/permissions`, `/resume` |
| Shell | One-shot commands on Android's host shell | A real bash in the sandbox, next to Claude |
| Phone files | Upload/export buttons | Shared storage mounted at `/sdcard` |
| Claude Code install | Latest from npm, unverified | Latest from npm, sha512-verified, then Claude Code's native install, updated daily |
| Code | ~6,500 lines of Kotlin + JNI PTY library | ~2,700 lines in 8 Kotlin files, plus ~1,700 for two optional add-ons (Phone Use, App Development) and ~2,800 for the Offline Model, each in its own package |
| Release APK | ~33 MB (debug) | ~6 MB, signed, R8-shrunk |

**Removed:** the stream-json bridge and transcript UI, markdown/LaTeX rendering, model/effort/
permission pickers, the session-history drawer, the custom JNI PTY library, the in-app `notify`,
`preview` and `install-apk` bridges, file upload/export, in-app dictation, the diagnostics screen and
the 32-bit proot loader.

**Added or changed** (the first five are described under [Using it](#using-it)):
- Two terminals, Claude and a shell. Switch between them from the ⋮ menu without losing either.
- A row of extra keys for what phone keyboards lack, with voice typing through the phone's own
  speech recognition.
- Autocorrect for Claude's prompt, through Android's spell checker.
- An `xdg-open` shim: `/login` opens the phone's browser, and files open in the app you choose.
- A bundled symbol font for characters that the system fonts lack.
- First-run setup that cannot run twice at the same time. It continues after an interruption, shows
  download and install progress, and installs bash, git, ripgrep, Python, Node.js and common tools.
- Sandbox helper scripts are real files in `assets/helpers/`, not Kotlin strings.
- `apk` reports real failures (exit codes) and streams its output. The edge and testing
  repositories are opt-in.
- Optional add-ons, off until you turn them on (⋮ → Settings → Add-ons): Phone Use, App Development
  and Offline Model. App Development gives Android build tools without Gradle or duplicate JDKs:
  `javac` → `d8` → `aapt2` → `apksigner`. This was tested by building and installing an APK on a
  phone.
- Device fixes: a kernel panic on Android 15 caused by the length of the staged linker's path; the
  Android linker's config warning; 16 KB page-size support (`libtermux.so` built from source).
- Updated toolchain and runtime: AGP 9.4, Gradle 9.8, Kotlin 2.4, compileSdk 37 (Android 17),
  proot 5.1.107.96, talloc 2.5.0, Alpine 3.24.2. Third-party licences ship in the APK.

<br>

## The engineering: six problems worth writing down

Most of this work was done in Cinder, before the fork (problems 1–5). It made a 250 MB Linux program
run on Android at all. Problem 6 appeared while testing this fork. Each problem first looked like
something else.

### 1. The CLI is dynamically linked against musl

Claude Code ships one prebuilt native program per platform. There is no source to cross-compile,
and no Android build. The `linux-arm64-musl` build is the closest fit. But its ELF headers show that
it is *dynamic*: its interpreter is `/lib/ld-musl-aarch64.so.1`. That is a loader at an absolute
path that Android does not have, and does not let you create without root. So the app uses proot
with an Alpine rootfs. Because the build uses *musl*, that rootfs is a 4 MB tarball, not a 400 MB
Debian.

### 2. `targetSdk = 28`, deliberately

Apps that target API 29 or later cannot run programs from their own writable data directory. The
sandbox depends on that. Termux solved it the same way. This is why Airplane Mode Code is sideload-only:
the Play Store requires a current target API.

### 3. aapt silently renames `.gz` assets

The rootfs shipped as `assets/rootfs.tar.gz`. But the build tool unpacks and renames such assets,
so it arrived as `assets/rootfs.tar`. Opening `rootfs.tar.gz` then threw FileNotFoundException.
Setup failed on every start, while everything looked fine. The fix: rename it to `rootfs.tgz`, and
add `noCompress`.

### 4. Claude Code wants a real terminal

`claude auth login` puts the terminal in raw mode and reads keystrokes directly. Given a pipe, it
never reads stdin. Cinder solved this with a small forkpty JNI library, only for login. Airplane Mode Code
runs everything in a PTY through Termux's terminal emulator. So the TUI, login and resizing all work
as they should.

### 5. `apk` needs root and hard links, and Android allows neither

Alpine's minirootfs has no `/etc/resolv.conf`. So every request failed with a DNS timeout, until the
app wrote in nameservers from ConnectivityManager. apk also refuses to run unless it is root. And
fakeroot needs a SysV IPC daemon, which Android kernels (built without `CONFIG_SYSVIPC`) cannot run.
So `sudo` and the `apk` shim run apk under a nested proot `-0` (a fake root user, in user space)
instead.

After that, apk still failed to write its database, with "Permission denied". Cinder blamed a SysV
semaphore and treated the error as cosmetic, because every file is on disk by then. The real cause:
SELinux denies hard links in an app's storage, and apk saves its database through a hard link.
Without the database, apk forgot everything it installed. So `apk del` and `apk upgrade` did not
work, and each `apk add` installed shared dependencies again. Airplane Mode Code runs proot with
`--link2symlink`, as Termux's proot-distro does. This imitates hard links with symlinks, and apk
keeps its records.

### 6. A long linker path can panic Android 15 kernels

`sudo`, `apk add` and every Termux program run a copy of Android's `linker64` that the app puts in
place. Android 15 kernels with 16 KB page-size compatibility check whether a `madvise()` call comes
from the linker. To do this, they copy the linker's file path into a small buffer. Some builds (seen
on the `6.6.30-android15-8` emulator kernel) do not handle a path that is too long. The kernel then
dereferences an error pointer and panics, and the device restarts. Cinder put the linker at a path
of more than 70 characters. Airplane Mode Code keeps the guest path (`/usr/local/androidlibexec/linker64`),
but stores the file at a short host path (`files/lx/`) that is bound to it.

<br>

## Building

You need:

- JDK 17 or later;
- the Android SDK with platform 37, and NDK r30 (`30.0.16248370`, for the small `libtermux.so`);
- **Git LFS**. `proot` and `rootfs.tgz` are LFS objects. A clone without LFS builds an APK full of
  pointer files, and it fails on the first run.

The build uses Gradle 9.8, AGP 9.4 and Kotlin 2.4.

```sh
git lfs install            # once per machine
git clone https://github.com/hahnfeld/airplane-mode-code.git && cd airplane-mode-code/android
./gradlew assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

**Tests.** `./gradlew :app:testDebugUnitTest` runs the unit tests. They test the Offline Model:

- what the bridge makes of a request and of the model's answer (`WireTest`);
- the bridge itself, over a real connection, with a scripted engine in place of the model
  (`BridgeTest`);
- the offline guard, against its table of commands (`GuardTest`; `sh tools/guard-test.sh` runs the
  same table alone).

The model cannot be tested away from a phone. `offline check`, in the Shell tab, is the test for it.

**Signing.** Release builds are signed with the key named in `local.properties` (gitignored):

```properties
signing.storeFile=keystore/release.jks
signing.storePassword=…
signing.keyAlias=release
signing.keyPassword=…
```

Without those lines, `assembleRelease` makes `app-release-unsigned.apk`, which a phone will not
install. Every update must be signed with the same key. Otherwise, Android refuses to install it
over the previous version. So keep a backup of the keystore. Do not give out debug builds. They are debuggable, so anyone with adb access to the
phone could read the Claude Code login from the app's storage.

**Releases.** [`release.yml`](../.github/workflows/release.yml) builds, tests and signs the APK on
GitHub, with the key kept in the repository's secrets. To publish a version, write its notes in
`.github/release-notes.md`. Then either push a tag like `v2.7.0`, or open Actions → Release → Run
workflow on `main` and tick **release**. The workflow makes the release, with the APK attached.

**Adding a module.** In the code, add-ons are called modules. A module is a package under
`app/src/main/java/app/airplanemodecode/module/`, and a folder under `app/src/main/assets/modules/<id>/`. The
folder has:

- `bin/`: helpers, on PATH while the module is on;
- `libexec/`: other files for the sandbox;
- `brief.md`: what Claude is told about the module.

For sessions on the phone's model, `libexec/` can also have `offline-note-<word>.md` and
`offline-cmd-<name>`. The note is a few lines for the model's instructions. The app adds them,
under what is installed, once the user has said `<word>` (Phone Use's is `offline-note-phone.md`).
The command is one these sessions get as `<name>`, first on PATH; `claude-offline` puts it there. Write them for a small
model, and try them on a phone first.

The module's Kotlin object implements `Module` (`module/Module.kt`). It overrides only what it
needs: an install for the first time it is turned on, prelude lines, request files, activity hooks.
List it in `Modules.all`. Manifest components that only this module uses get
`android:enabled="false"`, and go in its `components`. The base (`MainActivity`, `SessionService`,
`Sandbox`) reaches a module only through `Modules`. The iOS app's `AppModule` has the same shape.

**Claude Code updates.** The app needs no changes for these. Claude Code is in its standard native
install, in the sandbox's home (`/root/.local/bin/claude`). Its own update check slowed every start,
so it is off. Instead, the app runs `claude update` once a day, as a separate sandbox process, a
minute after Claude starts. `claude update` in the shell checks at once. ⋮ → Settings → Clean
reinstall installs the latest release from the start.

**Installing on Android 16–17.** Android 17 still installs apps that target API 24 or later, so
targetSdk 28 is fine. The app has been tested on Android 17 (API 37). Two platform rules affect
sideloading it, not the code (see also [Installing](#installing)):

- *Developer verification.* Since September 2026 (Brazil, Indonesia, Singapore, Thailand; everywhere
  from 2027), certified devices install apps only from developers registered with Google. This
  includes sideloaded apps. Unverified apps need an "advanced" install process with a waiting
  period. To avoid this for your users, register in the Android Developer Console, and register the
  `app.airplanemodecode` package name with your release signing key.
- *Advanced Protection mode*, if a user turns it on, blocks apps from outside an app store.

**16 KB page sizes.** Every 64-bit native program that the app ships is 16 KB-aligned. So it runs
natively on devices with 16 KB pages. This includes `libtermux.so`. Termux's published build
(0.118.0) is 4 KB-aligned, so the app builds it from the same release's `termux.c`
(`app/src/main/cpp/`), and packages that copy instead.

<br>

## Licensing and attribution

Airplane Mode Code is by Matt Hahnfeld. It is a fork of
[Cinder](https://huggingface.co/SmallAICreator/cinder) by SmallAICreator. Both are MIT licensed.
[`LICENSE`](../LICENSE) carries the original Cinder copyright notice next to Airplane Mode Code's, as the
MIT license requires.

A few files in this repository are under other licenses: `app/src/main/cpp/termux.c` (Apache-2.0,
unmodified from termux-app v0.118.0), the Gradle wrapper (Apache-2.0), and the bundled binaries in
`app/src/main/assets/`.

The APK includes these open-source components: proot (GPL-2.0), libtalloc (LGPL-3.0),
libandroid-shmem (BSD-3-Clause), the unmodified Alpine Linux 3.24.2 minirootfs (busybox, apk-tools
and others under GPL-2.0; musl MIT; OpenSSL Apache-2.0; ca-certificates MPL-2.0; zlib), Termux
terminal-view / terminal-emulator (Apache-2.0), the Kotlin standard library (Apache-2.0), the
Shizuku API (MIT) and a subset of the Noto Sans Symbols 2 font (OFL-1.1).

One part is not open source: Google's ML Kit Prompt API and the Play services libraries it brings,
for the Offline Model add-on. They are under the ML Kit Terms of Service and the Android SDK
License.

Exact versions, a license list for each package, links to the matching source code and the full
license texts are in
[`app/src/main/assets/licenses/`](app/src/main/assets/licenses/THIRD-PARTY-NOTICES.md). This folder
ships inside the APK.

**Claude Code itself is not included.** It is Anthropic's software, under its own terms
(https://code.claude.com/docs/en/legal-and-compliance). The user downloads it at runtime, from
Anthropic's own npm package. Claude and Claude Code are trademarks of Anthropic PBC. This is an
independent project. It is not affiliated with or endorsed by Anthropic.
