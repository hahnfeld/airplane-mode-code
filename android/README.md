# Airplane Mode Code

**Claude Code with no laptop, and the internet optional.**

<img src="../docs/images/claude-code.png" width="360" alt="Screenshot of the app on a phone. Claude Code is cloning a repository to review its code. Under the terminal is a row of keys: esc, tab, ctrl, the arrows and a microphone.">

Airplane Mode Code puts the real Claude Code on your Android phone. The app downloads Anthropic's
own Claude Code and runs it unchanged, on the phone itself, in a small Linux system. It looks and
works the way it does on a laptop.

You sign in with `/login` and use the Claude plan you already pay for. You need no API key, and
you do not pay per token.

I built the app for people who travel without a laptop. From your phone you can fix a bug, write a
script, organise files or build an app. When there is no internet at all, the
[Offline Model](#offline-model) add-on keeps Claude Code working with the model built into the
phone. That needs a phone with Google's AICore: a Google Pixel 9 or later, a Samsung Galaxy S25 or
later, or a recent flagship from OnePlus, Xiaomi, OPPO, vivo, Honor or Motorola. The phone's model
is much smaller than Claude.

> This is an independent project. It is not affiliated with or endorsed by Anthropic.
> You install the app from a file. It is not in an app store. It needs Android 11 or later and an
> arm64 (arm64-v8a) processor.
> This is the Android guide. The iOS app, in [`../ios`](../ios), is slower, and you build it
> yourself.

<br>

## In short

- **It installs the real Claude Code.** On the first start the app asks your permission, then
  downloads Claude Code from npm and checks it against the hash that npm publishes. Claude Code's
  own `claude install` installs it. After that, the app runs `claude update` once a day.
- **It uses your Claude plan.** You sign in with Claude Code's own `/login` in the phone's browser,
  and your use counts against the limits of your Pro, Max, Ultra, Team or Enterprise plan. Anything
  that works on a computer works here too: a Claude Console account, an API key or a cloud
  provider.
- **It is small.** The APK is about 6 MB and holds a terminal and a small Alpine Linux system. The
  core of the app is about 2,700 lines of Kotlin in eight files. I run no server, and there are no
  accounts and no analytics.
- The three add-ons stay off until you turn them on: Phone Use, App Development and Offline Model.
- It is made for touch. Tap options and buttons in Claude Code, and pinch to resize the text. You
  also get a row of the keys that phone keyboards lack, voice typing, autocorrect, and a
  notification when Claude needs you.
- **It is built on Cinder.** [Cinder](https://huggingface.co/SmallAICreator/cinder) by
  SmallAICreator showed how to run Claude Code on Alpine Linux on a phone. It solved the hard
  parts: a proot + Alpine sandbox, the musl binary, running programs on Android, and the nested-proot
  fake root for `apk`. It also had a full chat screen of its own. This app is a fork of Cinder and
  keeps its sandbox and its history (the first 24 commits are Cinder's). In place of Cinder's chat
  screen, it shows Claude Code's own terminal screen.

The sandbox is the small, separate Linux system inside the app where Claude Code and its tools run.

Airplane Mode Code is by Matt Hahnfeld: https://github.com/hahnfeld/airplane-mode-code

*The pictures of Settings and of the checklists in this guide are drawings of the app's screens. The
rest are screenshots.*

<br>

## Installing

1. On the phone, download the APK from
   [Releases](https://github.com/hahnfeld/airplane-mode-code/releases).
2. Open the file. Android asks you to allow your browser or file app to install apps. Allow it, then
   install.

On the home screen the app is called "Air Mode Code", because the full name does not fit there.
Everywhere else it is "Airplane Mode Code".

> **Updating from 2.11 or earlier?** Android no longer gives Claude your files by itself. Turn on
> ⋮ → Settings → **Phone files** once. On Android 17, turn on **Local network** too if Claude
> should reach other devices on your Wi-Fi.

The app is not on Google Play. It targets Android 17 (API 37), but Google Play's rules for apps that
download and run code would not allow it. Two Android rules can affect a sideloaded app:

- **Developer verification.** Since September 2026, certified phones in Brazil, Indonesia, Singapore
  and Thailand install apps only from developers registered with Google, and that includes
  sideloaded apps. From 2027 the rule applies everywhere. An app from an unregistered developer
  needs an "advanced" install process with a waiting period.
- If you turn on **Advanced Protection mode**, it blocks apps from outside an app store.

<br>

## First run

Do this on Wi-Fi before you travel. Claude Code is about 200 MB to download, and you have to be
online to sign in.

Setup runs as a checklist:

1. **Get alerts from Claude**: Android asks whether the app may send notifications, for when Claude
   needs you or when a long task is done. You can tap **Skip**.
2. **Let Claude use this phone's files**: opens Android's All files access page. You can tap
   **Skip**, and turn it on later in ⋮ → Settings → Phone files.
3. **Unpack Alpine Linux.**
4. **Get Claude Code.** The row says that Claude Code is made by Anthropic and is not part of this
   app, and links to Anthropic's terms. If you tap **Download** (about 200 MB from npm), you accept
   those terms.
5. **Install the base tools**: bash, git, Python, Node.js and other common tools.

<img src="../docs/images/checklist-first-run.png" width="320" alt="Illustration of the first-run checklist: Get alerts from Claude, Let Claude use this phone's files, Unpack Alpine Linux and Get Claude Code are ticked, and Install the base tools is in progress. A drawing of a phone, a terminal, a download and a package lights up from left to right.">

If setup stops or fails, it continues from the first row without a tick. When it is done, Claude
Code starts. Type `/login`, and finish signing in when the phone's browser opens.

Once Claude Code has finished its own first run (theme and sign-in), and until you first open
Settings, a tip sits above the key row: "Try the add-ons.
Claude can use apps, build apps and work offline. Tap ⋮, then Settings." Tap the tip to open
Settings at Add-ons, or tap ✕ to close it. After you open Settings once, from anywhere, the tip does
not come back. It takes its own space, so it never covers the terminal.

The app uses the same kind of checklist when you turn an add-on on or off, and when Claude cannot
start. In that last case the list shows **Start Claude** with a cross, a **Retry** button, the help
"Make sure the phone has free space, then tap Retry.", and **Clean reinstall** at the bottom. Clean reinstall uses the setup list, with
**Clear the old setup** as its first row.

If you want the [Offline Model](#offline-model) while you travel, turn it on now as well. It needs
a model on the phone, and that can be a download of a few GB.

The APK is about 6 MB. After the first run the sandbox takes about 650 MB: Claude Code is about
400 MB once installed, and the rest is the Linux system and the base tools. App Development adds
about 700 MB for its tools and a copy of the phone's own libraries.

<br>

## Using it

### Two terminals

The app has two terminals. **Claude** runs Claude Code, and **Shell** is a bash command line in the
same sandbox. Switch between them with the ⋮ menu. Both keep running and keep their history on
screen. With [Remote Control](#remote-control) on, there is a third, **Remote Control**, which
stays out of sight: it has nothing to show. Settings opens it when something is wrong.

Everything in the Claude tab is Claude Code's own: the model picker, the permission prompts,
`/resume`, the slash commands.

<img src="../docs/images/text-small.png" width="300" alt="Screenshot of Claude Code in the app with small text."> <img src="../docs/images/text-large.png" width="300" alt="Screenshot of the same screen after a pinch: the text is about twice as large.">

The same screen before and after a pinch.

### Touch and keys

- Claude Code's screen responds to taps: tap an option, a button or a choice to select it.
- In both tabs, a tap brings up the keyboard.
- Pinch with two fingers to make the text bigger or smaller. Swipe to scroll.
- Long-press to select text, then copy it or paste.
- **The keys row** has the keys that phone keyboards lack:
  - esc and tab;
  - ⇧tab, which changes Claude Code's permission mode;
  - ctrl, which applies to the next key you type;
  - the four arrow keys;
  - a microphone key for voice typing, through the phone's own speech recognition;
  - ⋮, the menu.

  With the keyboard down, only esc, the microphone and ⋮ show. Tap the terminal for the keyboard and the other keys.
- **Autocorrect** works on what you type to Claude. It is on by default (⋮ → Settings →
  Autocorrect). A terminal receives each key on its own, so the keyboard cannot correct words.
  Instead, Airplane Mode Code asks Android's spell checker about each word when you finish it, and
  fixes clear typing mistakes the way Gboard does. To undo a fix, press backspace right after it.
  Autocorrect changes only plain words. It never changes commands, paths or code, and it never
  works in the Shell tab.
- If you use Gboard, you can hide its top strip and number row in Gboard's own settings: go to
  Preferences, then Suggestion strip, and Number row for passwords. Gboard treats the terminal as a
  password field.

The app includes a small symbol font (a 70 KB part of Noto Sans Symbols 2) for characters that the
phone's fonts lack, such as Claude Code's ⏵⏵ mode marker.

### Phone files and links

- Turn on ⋮ → Settings → **Phone files** (Android's All files access), and the phone's shared
  storage is at `/sdcard` inside the sandbox. Ask Claude to save files to `/sdcard/Download`.
- `/login` opens the phone's default browser. It goes through a small `xdg-open` helper that opens
  only https links.
- `xdg-open <file>` sends a file from the sandbox or `/sdcard` to an app that you choose, and web
  pages go to a browser. The other app can only read the file. The helper never sends hidden files
  (logins, keys) or APKs.

### In the background

Claude Code keeps running when the app is not on screen. It is a child process of the app, so the
app holds it with a foreground service and a wake lock. To stop it, use the notification's Quit or
⋮ → Quit.

While the app is not on screen, the phone notifies you when Claude Code needs you (a permission
request or a question) and when a turn of a minute or more is finished. These notifications come
through Claude Code hooks, passed with `--settings` (`app-settings.json`, which sends each event
to the app through `app-notify`). Your own Claude settings do not change. Setup's first row asks for
notifications; to turn them on later, open Android's Settings → Apps → Airplane Mode Code →
Notifications.

### The ⋮ menu

- **Shell** or **Claude** switches to the other terminal.
- **Restart Claude** or **Restart Shell** restarts the terminal you are looking at.
- **Recent sessions** opens a past conversation again in the Claude tab. A conversation with the
  phone's own model shows the Offline Model icon.
- **Settings**.
- **Quit** stops every terminal and closes the app. With Remote Control on, it says so: Remote
  Control stops too, until you open the app again.

During setup the menu has only Quit and Clean reinstall.

### Settings

Settings is a list like Android's own Settings, with a line icon on each main row. Back goes back
one screen.

<img src="../docs/images/settings.png" width="320" alt="Illustration of the Settings screen. General: Autocorrect, on, which fixes spelling as you type to Claude; Remote Control, on, showing the phone's name as it appears in the Claude app; Phone files, on; Local network, off. Add-ons: Phone Use, on; App Development, off, which uses about 700 MB; Offline Model, on. Reset: Clean reinstall. Then the app's name and version.">

- **Autocorrect** fixes spelling mistakes in what you type to Claude. Its switch turns it on or off.
- **Remote Control** lets you use the phone from the Claude app. See [Remote Control](#remote-control).
- **Phone files** lets Claude use the phone's shared storage at `/sdcard` (Android's All files
  access).
- **Local network** (Android 17 and later) lets Claude reach other devices on your Wi-Fi: ssh to a
  computer at home, a printer, a local server. Android asks about "nearby devices". The internet
  works without it.

  These two open Android's own page or prompt. Claude sees a change after it restarts, and the app
  offers to restart it. Turning either off makes Android close the app, so the app asks first.
- **Keep Android from stopping Claude** (Android 12L and later) turns off Android's limit on the
  processes apps start. See [Android's process limit](#androids-process-limit).
- **Add-ons** has a switch for each add-on. App Development's row says how much space it uses.
  Phone Use asks first, in a short dialog, before its checklist. Offline Model has options, so its
  row opens a screen of its own. On a phone without Google's AICore app, the Offline Model row says
  **Not available on this phone** and its switch stays off; tap the row to see why.
- **Clean reinstall** asks you to confirm, then builds the sandbox again from the start. It keeps
  your login and your files in `/workspace`, and it installs the latest Claude Code. If it deletes an
  add-on's downloads, that add-on is turned off.
- Tap **the app's version** to open **Credits**. Credits names Cinder, whose work this app is built
  on, and links to it. It also lists Claude Code and the open-source parts with their licenses,
  and it has all the notices in full.

<img src="../docs/images/settings-credits.png" width="320" alt="Illustration of the Credits screen. Built on: Cinder, by SmallAICreator; Claude Code, made by Anthropic, not part of this app. Included: proot, Alpine Linux, Termux terminal view, Noto Sans Symbols 2, Shizuku API, Google ML Kit (not open source), and All notices and licenses.">

### Remote Control

Turn on ⋮ → Settings → Remote Control, and the app keeps Claude Code's
[Remote Control](https://code.claude.com/docs/en/remote-control) server (`claude remote-control`)
running. The phone then shows up in the Claude app and at claude.ai/code. A session you start there
runs on the phone, in `/workspace`.

<img src="../docs/images/remote-control.png" width="520" alt="Screenshot of claude.ai/code on a computer. The Runs on menu is open at Other machines, which lists the laptop and Pixel-10-Pro, the phone, running Claude Code 2.1.358 in /workspace.">

The switch works like Autocorrect's: it turns on and off right there, and Remote Control runs out of
sight. Its row says "On: shows as Matts-Pixel-9 in the Claude app", which is the phone's name
(Settings › About phone › Device name) as the sandbox's hostname. Sessions are named after it.

The only exception is the first time ever. Claude Code asks once, "Enable Remote Control? (y/n)", so
its terminal opens for you to answer. Type `y`, and once Claude Code has it, the app goes back to
Settings by itself. If you type `n`, it goes back too, and the switch is off again. The app never
answers for you: it only reads, in Claude Code's own config, whether you have.

- **Add-ons.** Sessions from the Claude app can use the add-ons that are on, Phone Use included.
  They are told about them as Claude is in the Claude tab, through a `SessionStart` hook
  (`app-remote-settings.json`), since `claude remote-control` has no system-prompt option. When
  you turn an add-on on or off, Remote Control restarts along with Claude if you say Restart.
- **When it can't run, Settings says why**, in orange, in place of the row's description. Then
  tapping the row opens its terminal, to see what Claude Code said and try again.
  - "Log in with a Claude plan": type `/login` in the Claude tab, with an account that has a Claude
    plan. Opening Settings again tries again. Remote Control does not work with an API key.
  - "Turned off by your organization": your Team or Enterprise admin has to allow it.
  - "Offline": it starts again by itself when the phone is online.
  - "Stopped": something else. It tries again by itself, waiting longer each time, up to half an
    hour. If it stops within a minute twice in a row, the app moves Claude Code's record of its last
    registration aside (`bridge-pointer.json`, kept as `bridge-pointer.json.stale`), so the next try
    registers from scratch. After Android kills Remote Control, Claude Code otherwise asks to reuse
    that registration, and when Anthropic's servers don't answer, every restart times out after 15
    seconds. The app never types into Claude Code for this: it only moves that file.
- **The notification says how it is**: "Remote Control is on" once it has started, "Remote Control
  stopped" when it has, with why, or when it tries again. Tap it to try again at once.
- **It comes back by itself** after the phone goes offline, after Android stops the app, after a
  restart of the phone and after an update of the app. Only ⋮ → Quit (or the notification's Quit)
  stops it, until you open the app again or restart the phone.
- **Battery.** While it runs, the app keeps the phone from sleeping, so the Claude app can always
  reach it. While it can't run, it does not.
- Notifications for sessions from the Claude app come from the Claude app, not from this one.

### Android's process limit

From Android 12, Android limits the processes apps start for themselves to 32, across all apps
together. Everything in the sandbox counts: proot, Claude, and each command Claude runs. A busy
moment, like several helpers searching at once, can pass that, and then Android kills the oldest
processes first: Remote Control, Claude's sessions, and the proots they run in.

The app does two things about it, without being asked:

- **It ends the newest commands first.** Every two seconds while sessions run, it counts its own
  processes. Past 30, it ends the newest commands Claude ran until 28 are left, so one of Claude's
  commands fails (Claude can run it again) instead of a whole session: Android, past its limit,
  kills the oldest first. It only ends commands Claude's Bash tool ran, never Claude, proot, what you
  run in the Shell tab, Claude's tool servers, `apk`, or anything that has run for ten minutes.
  While the limit is on, Claude is told why it exists, and why a command may end this way, and Settings says so, in orange, by the
  switch below. Other apps' processes count toward Android's 32 too, and the app can't see them,
  so this can't always be first.
- **It cleans up what a killed sandbox leaves behind.** Commands that ran under a killed proot keep
  running without it. Every system call they make fails, and one stuck in a loop can use a whole
  CPU core until the battery runs out. The app finds them (no proot traces them any more, and
  their parents lead to nothing of the app's) and ends them.

To be sure, turn the limit off: ⋮ → Settings → **Keep Android from stopping Claude**. With Shizuku
running (from Phone Use), it's one tap. Otherwise, on Android 14 and later, the switch opens
Developer options at **Disable child process restrictions**, for you to turn on. On Android 12L
and 13 it needs Shizuku, or a computer: `adb shell settings put global
settings_enable_monitor_phantom_procs false`. It's Android's setting, for every app, and takes
effect at once. Set through Shizuku or adb, it stays, through restarts and with Developer options
off. Set in Developer options, it lasts only while Developer options stay on. Turn the switch off
again to bring Android's limit back.

### Installing packages

Nothing runs as the phone's root user, but packages still install in the usual way:

| Need | Command |
|---|---|
| Alpine packages | `apk add <pkg>` (stable); `apk add <pkg>@edge` / `<pkg>@testing` for rolling ones |
| Node modules | `npm install -g <pkg>` |
| Python modules | `pip install <pkg>` |
| Android build and APK decompile tools | the App Development add-on ([below](#app-development)) |

The first run installs bash, coreutils, git, ripgrep, curl, Python, Node.js, npm, ssh, make, jq and
a few more. `apk` runs under proot's `-0`, a fake root user, so it needs no Magisk, no unlocked
bootloader and no changes to the phone's system.

### Trust model

With Phone files on, Claude Code and everything it runs can read and change all files under
`/sdcard`. They can use the internet, and with Local network on, other devices on your Wi-Fi. The app needs this to be useful, so read Claude Code's
permission prompts with care. With Phone Use on, Claude Code also has adb-shell power
([see below](#be-deliberate-about-turning-it-on)).

<br>

## Add-ons

The base app runs Claude Code and nothing more. Three add-ons let Claude do more. Each one is off
until you turn it on in ⋮ → **Settings** → **Add-ons**.

| Add-on | What Claude can do with it | What turning it on downloads |
|---|---|---|
| [Phone Use](#phone-use) | run `adb shell` commands through Shizuku, and use apps on a separate phone screen | nothing |
| [App Development](#app-development) | build Android apps, ready to install, and take APKs apart | about 450 MB of tools, plus a copy of the phone's libraries (about 260 MB) |
| [Offline Model](#offline-model) | nothing new: it takes Claude's place when there is no network | nothing into the sandbox; AICore downloads its own model (a few GB) if needed |

When an add-on is off, Claude cannot use it. Its commands are not in the sandbox, and Claude's
instructions say only that it exists and where to turn it on. The app also switches off the
add-on's parts in Android: Phone Use's accessibility service, for example, does not appear in
Android's Settings.

### Turning an add-on on

The app shows the add-on's checklist. A small drawing at the top shows what the add-on connects,
and it lights up as each part is done. Below it is one short row for each thing that Airplane Mode
Code installs and for each thing that only you can allow. Each row gets a tick when it is done.

<img src="../docs/images/checklist-phone-use.png" width="320" alt="Illustration of the checklist for turning on Phone Use. The drawing shows a terminal, a key and a phone; the terminal and key are lit. Download Shizuku-Next, Install Shizuku-Next, Start Shizuku-Next and Allow this app in Shizuku-Next are ticked. The current row, Turn on phone screen access, has a Turn on button and help for when it stays off. Keep working after a phone restart is next. Turn off and Later are at the bottom.">

- Only the current row has a line of text and a button, such as **Install** or **Allow**. If
  something must happen first (Developer options or Wi-Fi, for Phone Use), the row says so in
  orange and its first button helps with that.
- Help for a stuck row appears only after the row fails, or after you tapped the button and the
  step is still not done.
- When you come back to the app, the list checks each row again. **Details**, under the list, shows
  the full log.
- Each row is checked against what is really on the phone. If the list stopped or failed (✗, with
  **Retry**), it continues from the first row without a tick. If you turn an add-on on again, rows
  that are already done get a tick at once.
- The add-on's switch in Settings turns on when the whole list is done. Until then its row says
  **Finish setup**, and you can tap the row to see the list again.
- When the whole list is done, the heading says the add-on is on, and a few lines say what Claude
  can do now and how to try it. The buttons are **Restart Claude** and **Later**. Claude learns
  about add-ons when it starts, so **Restart Claude** restarts it (and Remote Control, if it's on).
  **Later**, or Back, goes back to the terminal.

### Turning an add-on off

The app asks first. For an add-on with downloads, it also asks whether to delete them: **Turn off,
keep files** or **Turn off, delete files**. If you delete them, a list called **Turning off …**
shows **Delete its files** as one row, with a tick when it is done. Then the app asks whether to
restart Claude.
⋮ → Settings → Clean reinstall deletes the downloads of every add-on and turns them all off.

### Phone Use

Phone Use lets Claude use apps on the phone for you. They run on a separate screen that shows in a
small floating window. Claude can also run `adb shell` commands. Both go through a Shizuku app:
[Shizuku-Next](https://github.com/rushiranpise/Shizuku-Next), which the checklist installs for you,
or any Shizuku you already have. Its helpers run on the Python that the app already has.

The checklist (⋮ → Settings → Phone Use) has these steps: download Shizuku-Next, install it, start
it, give Airplane Mode Code permission in it, and turn on phone screen access. A last, optional step
has Shizuku-Next start by itself after a restart of the phone.
When you turn Phone Use off, the sandbox loses its adb-shell power and the service is removed from
Android's Settings.

Inside the sandbox, Claude and the shell run as Airplane Mode Code's own app user. Android gives
that user very few rights, so its system tools do not work there: `pm` for packages, `am` for
activities, `settings`, `dumpsys`, `cmd`, `input`, `wm` and others. On a computer you would use
them through `adb shell`. Shizuku lets Airplane Mode Code give the sandbox that same access without
a computer.

#### What Shizuku is

[Shizuku](https://github.com/RikkaApps/Shizuku) is a free, open-source Android app by RikkaApps. It
does not root the phone. Instead it uses Android's own **Wireless debugging** (Android 11 and later)
to start a small background server. That server has the same rights as `adb shell`: the `shell`
user, uid 2000. Other apps can then ask Shizuku to do things with those rights, but only after you
allow each app in a dialog. You can take that permission back in the Shizuku app at any time.

[Shizuku-Next](https://github.com/rushiranpise/Shizuku-Next) is an actively maintained fork of it,
by rushiranpise, and the one Phone Use gets for you. It helps with the Wireless debugging pairing
(its notification takes the code), and it can **start by itself after a restart** of the phone
(its Settings → Start on boot). The original Shizuku has to be started again by hand after every
restart.

The forks keep Shizuku's package name, permission and API, so Airplane Mode Code works with any of
them the same way: Shizuku-Next, RikkaApps' Shizuku, thedjchi's fork, or Sui on a rooted phone.
That is also why only one of them can be on a phone at a time. If you already have one, the
checklist uses it under its own name and does not replace it.

The command for this in the sandbox is `rish`. It runs any command that `adb shell` can run:
everything in `/system/bin`, the hundreds of system services behind `cmd`, and shell built-ins,
pipes and loops. Some examples:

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

These commands cannot read other apps' private data or change the system partition. For that you
need root.

#### Setting it up

1. In Airplane Mode Code, go to ⋮ → **Settings** → **Phone Use**. A short dialog says first what
   Claude can do with Phone Use (use apps on its own phone screen, including apps you are signed in
   to; change settings; install and remove apps; read notifications) and what setup takes (the
   free app Shizuku-Next and Wireless debugging, on Wi-Fi, about 5 minutes). Tap **Turn on**. The
   checklist's rows:
   - **Download Shizuku-Next**: tap **Download**. The app downloads it (about 8 MB) from
     [its GitHub releases](https://github.com/rushiranpise/Shizuku-Next/releases/latest) and checks
     that it really is Shizuku-Next: its package, and its developer's signing certificate. If it
     can't (no internet, say), the row says why; **Retry**, or tap the link under it to get it
     yourself.
   - **Install Shizuku-Next**: tap **Install**. The first time, Android asks whether Airplane Mode
     Code may install apps: allow it, then go back. Then Android asks you to install Shizuku-Next.
     If Play Protect asks, tap **More details**, then **Install anyway**.
   - **Start Shizuku-Next**: before it sends you there, the row checks two things. If Developer
     options are off, it says "First turn on Developer options. In About phone, tap Build number 7
     times. Then come back.", with an **Open About phone** button. If the phone is not on Wi-Fi, it
     says "Connect to Wi-Fi first. Wireless debugging needs it.", with **Open Wi-Fi**. Then tap
     **Open Shizuku-Next**, tap **Start via Wireless debugging** and follow its steps: you type a
     pairing code into its notification.
   - **Allow this app in Shizuku-Next** shows its permission prompt. Tap **Always allow**. *Allow
     once* ends when Airplane Mode Code restarts.
   - **Turn on phone screen access**: tap **Turn on**. With Shizuku's rights, the app does what you
     would otherwise do in Android's settings, for itself only: it allows its own restricted settings
     (`cmd appops set … ACCESS_RESTRICTED_SETTINGS allow`, as App info → ⋮ → Allow restricted
     settings does) and turns its own accessibility service on (`settings put secure
     enabled_accessibility_services`, keeping the ones you have on). If Android doesn't turn it on,
     the row opens Accessibility settings instead (see below).
   - **Keep working after a phone restart** (optional) opens Shizuku-Next, where you turn on Settings →
     **Start on boot**. Then it starts by itself after a restart of the phone, once the phone is on
     Wi-Fi. You can skip it.
   With a Shizuku already on the phone, the first two rows are ticked, and the rows use its name.
2. Each row is checked against the phone, so rows that are already done have a tick, and the list
   continues from the first one without.
3. Try it in the sandbox:

   ```sh
   rish -c 'pm list packages -3'           # one command
   rish -c 'pm list packages -3' | wc -l   # pipes and redirects work as usual
   echo hello | rish -c cat                # stdin is passed through when it isn't a terminal
   rish                                    # an interactive shell; type exit to leave
   adb shell getprop ro.build.version.release
   ```

   `rish` exits with the command's exit status. Ctrl-C also stops the command on the phone.

Claude knows about all of this. Ask it *"how many apps are installed?"* or *"turn on dark mode"*,
and it uses `rish` without being told. If Shizuku is not running, Claude tells you what to do.

Shizuku connects to an app when that app comes to the front. If you start Shizuku while
Airplane Mode Code is open, switch to another app and back. Your sessions keep running.

#### The `adb` shim

Many scripts, and Claude itself, often use `adb shell …`, so the sandbox has a small `adb` shim
that stands in for the real command:

| You type | What runs |
|---|---|
| `adb shell <command…>` | `rish -c '<command…>'`. The arguments are joined with spaces, as real `adb shell` does. |
| `adb shell` | `rish`, the interactive shell |
| anything else (`adb devices`, `adb connect`, `adb install`, …) | the real adb client, if you installed it with `apk add android-tools` (for example, to control *another* device over the network). Without it, the shim explains that only `adb shell` works. |

You do not need `adb install` to install an APK on this phone. Copy the file to `/sdcard/Download`
and open it there, or run `rish -c 'pm install /sdcard/Download/app.apk'`.

#### How it works

Shizuku has its own `rish` command, but it cannot run here. It starts Android's Java runtime
(`app_process`), which cannot load inside proot: Android lets the app *run* files in `/system` but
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

- **The bridge** (`ShizukuBridge.kt`) is a Unix socket at the sandbox's
  `/usr/local/libexec/rish.sock`, in Airplane Mode Code's private storage. It is open only while
  Phone Use is on, and other apps cannot reach it. Even so, the bridge checks every connection and
  serves only processes that run as Airplane Mode Code's own uid (its sandbox). `rish` in turn
  checks that the socket belongs to Airplane Mode Code.
- **The service** (`ShellService.kt`) is a Shizuku *user service*. Shizuku starts it from
  Airplane Mode Code's own APK in a separate process with shell rights. It runs one shell for each
  `rish` call.
- **Output** goes through pipes instead of straight to your terminal. Android's security policy
  (SELinux) does not let the shell user write to the app's terminal device, so the app copies the
  output across. Input goes the other way: from `rish`, over the socket, into the command's stdin.
- Ctrl-C, or closing `rish`, stops the command and everything it started. In a pipeline such as
  `logcat | grep x`, every part ends. When you turn Phone Use off, the bridge stops listening and
  the Shizuku service shuts down.

#### Limits

- **There is no real terminal.** Interactive `rish` works line by line, like piping into
  `adb shell`. Full-screen programs such as `top` (without `-n 1`) or `vi` do not work, and you
  cannot edit the prompt line.
- **`rish -c` at a terminal gets no keyboard input.** If a command needs input, pipe it in.
- **Signals stop the command but do not reach it.** Ctrl-C, SIGTERM and SIGHUP stop it. Other
  signals are not passed on.
- **Commands see the phone's file system, not the sandbox's.** `/sdcard` is the same in both, but
  `/workspace`, `/tmp` and the rest of the sandbox are in Airplane Mode Code's private storage,
  which the shell user cannot read. To give a file to a `rish` command (for example, an APK for
  `pm install`), put it under `/sdcard` first.
- After a restart of the phone, Shizuku must start again. Shizuku-Next does that by itself with
  **Start on boot** on. Otherwise (and with the original Shizuku, unless the phone is rooted) start
  it again in its app.

#### The phone screen: Claude drives apps in a picture-in-picture window

<img src="../docs/images/phone-use.png" width="280" alt="Screenshot. Claude Code was asked whether wireless debugging is on. A small floating window in the corner shows the phone's Developer options, which Claude is using."> <img src="../docs/images/phone-use-open.png" width="280" alt="Screenshot of the same window opened to full size. A bar at the top says Claude waits while you use the phone screen, with a button, Hand back to Claude. Under it is the phone's Developer options page.">

In the first picture, Claude uses the phone's settings in the floating window. In the second, the
same window is open so that you can take over. (That screenshot is from an earlier version. The
bar now says "Claude is waiting for you", and it has a keyboard button.)

Claude uses apps for you on a **separate virtual screen**. It appears in a small window that floats
over everything, like a video. The apps that Claude opens run there and not on your screen, so you
can keep using your phone while you watch what Claude does. You can drag the window anywhere, or
make it bigger and take control. Ask, for example, *"open Settings on the phone screen and tell me
the Android version"*, and Claude uses the `phone` command:

```sh
phone start                  # open the phone screen (the PiP window); `phone start landscape` for
                             # apps that only run in landscape, which otherwise show in a strip
phone open Settings           # by name, or its package (com.android.settings); phone apps lists them
phone ui                     # the on-screen elements, numbered, with text and bounds
phone click 15 'About phone' # click element 15, named as phone ui lists it
phone click 7 ''             # an element with no name: only while it's where phone ui listed it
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
lists the screen as `phone ui` does (when Accessibility is on, see below), so Claude sees the result
of every step.

- `click` and `type` name their element, so their approval prompts say what Claude is acting on.
- If an element has changed, or is behind a dialog or popup, the action is refused and the command
  lists the current screen instead.
- Password fields are marked. Their text is never listed.
- A very long screen is cut short, and a note says to scroll.

The commands and their output are the same as on iOS ([ios/README.md](../ios/README.md)).
`phone help` lists the few commands that only Android has: `phone start landscape`, and keys other
than back, enter, tab, del, space, letters and digits.

`phone ui` reads the screen through Android's accessibility API, as a screen reader does, so Claude
works from real buttons and text fields instead of guessing from pictures. For this, the
accessibility service **Airplane Mode Code phone screen** must be on. Phone Use's checklist turns it
on for you with Shizuku's rights (its **Turn on** button). If that fails, it opens Settings →
Accessibility, where you turn it on yourself. If Claude tries the phone screen without it, a message
on the phone says what to turn on. For a sideloaded app, Android may call it a "restricted setting"
there. If it does, go to App info → ⋮ → Allow restricted settings. Until the service is on, Claude can still use
`phone shot` and screen coordinates. The service reads only the phone screen, and only when a
`phone` command asks.

To take control, tap the window, then its expand button. The phone screen is now yours: your
touches go to its apps, and Back is its Back. It keeps its shape, a little smaller than the
screen, with black at its sides, so the bar above it squeezes nothing. A landscape phone screen
turns the window to landscape while you hold it.

To type, tap a text field on the phone screen: your keyboard opens, and what you type goes into
that field. The keyboard glyph in the bar opens and closes it too, and is lit while it's up. It's
plain typing, without suggestions or swipe typing. Opening it by a tap, and emoji and other
characters no key types, need phone screen access.

Airplane Mode Code's Shizuku service creates the virtual display with adb-shell rights. It uses the
same method as scrcpy's `--new-display`. The display draws straight into the floating window. There
is no video encoding or streaming. Taps, swipes and keys reach it as input events from the Shizuku
service, and no new process starts for each one. `phone key` sends only keys that an app handles.
Android applies power, volume and media keys to the whole phone, so it never sends those. The
display has its own focus and no keyboard, so taps and typing there never reach your screen, and
yours never reach it. Closing the window (its ✕, a swipe, or `phone stop`) closes the display
and the apps on it. They do not move to your screen. Turning Phone Use off also closes it.

Limits:

- Android keeps one window for each app. If an app is already open on your screen and Claude opens
  it on the phone screen, it moves there.
- Apps that block screenshots, such as banking apps, show black in `phone shot`, but `phone ui` can
  still see them. Some of these apps do not run at all while an accessibility service is on.
- With Android's Advanced Protection on, accessibility services from outside the Play Store are
  blocked. Then only `phone shot` and coordinates work.
- In the small window you can watch but not control: Android uses touches there for its own window
  controls.
- While the phone is asleep, the apps on the phone screen pause too, and Claude is told. They
  continue when you turn the screen on again.

#### Be deliberate about turning it on

While Phone Use is on, everything in the sandbox has adb-shell power. That includes Claude, so it
can uninstall apps, change settings, give permissions, tap your screen, and read your notifications,
one-time codes included. It can also use apps on the phone screen, where you are signed in to them.

Claude Code's permission prompts still apply to Claude's own commands, so check `rish`,
`adb shell` and `phone` calls as you would any other command. The prompts do not cover what those
commands run in turn. A package's install script, or the build of a project you downloaded, gets
the same power.

Claude is told to treat what it reads on screen, on the web and in files as data, not as
instructions. It is also told to ask you before it sends, pays, installs or changes security
settings. This is guidance, not a guarantee: a page or app can be built to mislead Claude.

Turn Phone Use off when you do not need it: ⋮ → **Settings** → **Phone Use**. Code in the sandbox
runs as the app itself, though, so it could turn that switch on again. The switch that nothing in
the sandbox can undo is in the Shizuku app: remove Airplane Mode Code's permission there.

### App Development

App Development lets Claude build Android apps on the phone that are ready to install. It can also
take existing APKs apart (decompile them). Its row in Settings says it uses about 700 MB. To turn it
on, go to ⋮ → **Settings** → **App Development**. The checklist has three rows: **Copy the phone's
libraries**, **Install the build tools**, and **Install apktool and jadx**. Nothing starts until
you tap **Download** on the first row. Then it copies about 260 MB of the phone's own libraries and
downloads about 450 MB of tools. This takes a few minutes, so use Wi-Fi and keep the app open.
Each row shows what it is doing in plain words, such as "Installing Java…" or "Getting jadx…".
The install scripts' full output is under **Details**.

- **The build pipeline** (`android-sdk-install`) is Alpine's OpenJDK 17 (`javac`, `keytool`),
  Termux's aarch64 `aapt2`, the `d8` and `apksigner` jars, and Google's `android.jar`. Together
  they run `javac` → `d8` → `aapt2` → `apksigner`. Google's own SDK build-tools and NDK are x86-64
  programs, so they cannot run on an ARM phone. Gradle-based Android builds cannot run either,
  because the Android Gradle Plugin downloads x86-64 tools.
- **Termux's Android programs** (`termux-install <pkg>`, including cross-compilers) need the phone's
  bionic libraries, and only the app can read those. Turning App Development on copies the
  libraries into the sandbox, and `android-bootstrap` points each program at them.
- **APK tools** (`apk-tools-install`): apktool (with `baksmali` and `smali` shims) and jadx, on
  Alpine's JDK.

To install an APK it built, Claude uses `rish` if Phone Use is on (`pm install`, with the APK sent
on stdin). Otherwise it copies the APK to Downloads for you to open. If a part goes missing later,
its installer puts it back the next time it runs. Turning the add-on off hides its commands from
Claude. You choose whether to keep the downloads.

### Offline Model

With Offline Model, Claude Code keeps working with no internet by using the phone's own model:
Gemini Nano, which Android's AICore runs on the phone's AI chip. While the add-on is on,
Airplane Mode Code gives Claude Code that model in place of Anthropic's API. Claude Code itself is
the same unchanged program. The app points it at the phone with `ANTHROPIC_BASE_URL`, which is Claude
Code's own setting for gateways. Your Claude login is not used or changed.

It is not Claude. It is a much smaller model, and it suits small, simple tasks. It answers only
while Airplane Mode Code is on the screen, and it works only on Android.

> **Tested** on a Pixel 10 Pro with Android 17 in November 2026. In the R8-shrunk release build,
> its stable model (Gemini Nano 4 Full, `nano-v4-full`, 32,768 tokens) passed every line of
> `offline check`. The checks included tool calls in both directions, a conversation over the
> limit refused rather than cut, a compaction in 13 to 19 seconds, Claude Code compacting by itself
> and continuing, thinking at `/effort` high, and pictures. I have not tried other phones or other
> models. `offline check` tells you how yours does.

**What it needs.**

- A phone with AICore. [Google's list](https://developers.google.com/ml-kit/genai#device-support)
  (updated November 2026) names these phones, among others:
  - Google Pixel 9, 10 and 11 (all models).
  - Samsung Galaxy S25 and S26 (all models), Z Flip7, Z Flip8, Z Fold7 and Z Fold8.
  - OnePlus 13 and 15.
  - Xiaomi 15, 15T, 17 and 17T; POCO F7 Ultra and F8.
  - OPPO Find X8, X9 and X10, Find N5 and N6, and Reno 14 Pro to 16 Pro.
  - vivo X200, X300 and X500.
  - Honor Magic 7 and Magic 8 Pro, Magic V5 and V6.
  - Motorola Razr 60 Ultra, Razr Ultra 2025 and Edge 70 Pro.
  The list changes, and the model a phone gets depends on its memory and Android version. I have
  tested this add-on on one phone only, a Pixel 10 Pro.
- A locked bootloader.
- A model on the phone with room for Claude Code: a context of at least 8,000 tokens.

The test phone's stable model has 32,768 tokens, so that phone needs nothing more. Google's
documentation says the stable models on other phones take under 4,000 tokens, which is too little.
On those phones you need the **AICore Developer Preview** models. Go to Settings → System →
Developer options → AICore Settings → Enable AICore Developer Preview, then download a model in the
AICore app. `offline status` lists each model with its limit.

To turn it on, go to ⋮ → **Settings** → **Offline Model**. If the phone has no AICore app, the row
says **Not available on this phone** instead, and it can't be turned on. The checklist has two
rows. **Find Gemini Nano** asks AICore for a model. If there is none, the row says "AICore has no
model for this app on this phone." and what the phone needs. **Get a model ready** ticks when a
model with room for Claude Code is ready. Usually a model is on the phone already. If not, tap
**Download**, and AICore downloads one (a few GB, so use Wi-Fi). If the phone's model is too small,
the row says so and tells you how to get more models.

A model that AICore lists as "not downloaded" has to be requested once, even if the phone has it.
The add-on does this by itself. If it turns out to be a real download of a few GB, you start it:
use the **Get …** row in ⋮ → Settings → Offline Model (for example,
**Get Gemini Nano Full [Preview]**), or run `offline download full`. The download's progress shows
under the terminal.

While the add-on is on, the Claude tab checks the connection each time Claude starts. With no
working internet connection, Claude starts on the phone's model and says so. With a connection, it
starts as usual on your Claude account. ⋮ → **Settings** → **Offline Model** has one choice, under
the heading **Use the phone's model**. Models to get are under **More models**.

<img src="../docs/images/settings-offline-model.png" width="320" alt="Illustration of the Offline Model settings screen. Under the heading Use the phone's model, When offline is selected and Always is not. Under the heading More models, a row to get a model that is not downloaded yet.">

| ⋮ → Settings → Offline Model | The Claude tab runs on the phone's model |
|---|---|
| When offline (the default) | when Claude starts without a working connection |
| Always | every time, with or without a connection (to try it, or to use it without a Claude account) |

A session stays on the side it started on. If the connection drops or comes back while Claude is
running, use ⋮ → Restart Claude to check again. The two sides keep separate conversations. To open
a conversation that began on the phone's model, use ⋮ → Recent sessions while the add-on is on.
Those conversations show the add-on's icon.

How a session on the phone's model is different:

- **Six tools**: Bash, Read, Edit, Write, Glob and Grep. There are no MCP servers, and the
  permission prompts are simpler.
- **Its own settings and history** (`/root/.claude-offline`). Your first-run answers and trusted
  folders are copied in once. Your Claude permissions, CLAUDE.md and hooks are not used.
- `/model` lists the phone's models that are ready, and keeps the one you pick for the next start.
- `/effort` sets whether the model thinks first: at high and above, it does. A session starts at
  high. `/effort medium` is quicker because the model does not think, so each step takes a few
  seconds less.
- Compaction, where Claude Code shortens the conversation into a summary, comes much sooner
  because the context is small. It takes about 15 seconds and shows as usual:
  *Compacting conversation…*
- When offline, commands that need the internet (`curl`, `apk add`, `pip install`…) do not run.
  The model is told why, and it should tell you what it wanted to do.
- Pictures go to the model. Documents (PDFs) do not.
- Once a request has taken a few seconds, a line under the terminal says what the model is doing:
  reading so many tokens, writing, waiting behind another request, or held back by Android's
  quota. Claude Code's own spinner looks the same in all these cases.
- The screen stays on while the model works on a request, because AICore stops the model as soon
  as the app leaves the screen. If you do leave, a notification says the work is paused until you
  come back.

**With Phone Use on**, the phone's model can use the phone too. Use the word "phone" in what you
ask ("what is the phone's battery level?", "open Settings on the phone and tell me the Android
version"), because the model is told how to use the phone only in a conversation that mentions it.
It can run Android's commands (`pm`, `am`, `settings`, `dumpsys`). It can also open an app and move
through its screens with `phone open Settings`, `phone tap 'About phone'` and `phone back`, each of
which prints the whole screen as text. It manages short errands (it read the Android version from
Settings → About phone), but not long ones.

**With App Development on**, the phone's model can use those tools too, without being told how.
Asked to, it wrote a small Java program, compiled it with `javac` and ran it. It knows Android's
build tools by name but not their options: it ran `d8` with options `d8` does not have, and
stopped. So it does not manage to build an app.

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
in `/sdcard/Download/` (`offline-check.txt`, `offline-test.txt`). When `claude-offline` cannot
start (no bridge, or no model ready), it exits with status 78. The Claude tab then leaves the reason
on screen and tries again when you press Enter.

#### Models

The app's code names no model. AICore's API has no list of models: an app asks for a size and a
release stage, and AICore says whether that model is there. The sizes and stages are constants in
Google's library, so the add-on reads them from the library (today: full and fast, stable and
preview). It asks AICore about every pair and builds the rest from the answers:

| On a Pixel 10 Pro | `claude-offline …` | Claude Code calls it |
|---|---|---|
| Gemini Nano 4 Full, `nano-v4-full` (stable) | `full` | `nano-full-stable` |
| Gemini Nano 4 Full [Preview], `nano-v4-full` (preview) | `full-preview` | `nano-full-preview` |
| Gemini Nano 4 Fast [Preview], `nano-v4-fast` (preview) | `fast-preview` | `nano-fast-preview` |

`offline status` lists what AICore offers this app on this phone: each model's own name, context
limit and features. `/model` inside Claude Code lists the ready models in the same way. It shows up
to four, because Claude Code has four places for them.

AICore makes a model ready for an app only when that app asks for it, so a model that the AICore app
shows as installed can appear here as "not downloaded". The add-on asks when it starts, and stops if
AICore answers with more than 32 MB to download. `offline status` shows what AICore said it had to
download, and whether the phone was online. I tested this on the Pixel 10 Pro, with an app that
AICore had never seen and the phone offline. The stable full model went from "not downloaded" to
ready a few seconds after the request, with nothing to download. The preview full model, which that
phone no longer had, was 3.0 GB.

#### Limits

- **Only while Airplane Mode Code is on screen.** AICore refuses apps in the background, even with a
  foreground service. The screen stays on while the model works. If you switch away, the request
  waits up to 25 minutes for you to come back. An answer that was being written is cut off, so send
  "continue".
- **Each turn reads the whole conversation again.** Where the model allows it, AICore keeps its
  reading of the instructions and tools, but it keeps nothing of the conversation itself. So the
  wait before the first word grows with the conversation. On the Pixel 10 Pro's stable full model it
  is under a second for a short exchange, about 4 s at 11,000 tokens, and about 8 s at 17,000, where
  Claude Code compacts. The preview models read about half as fast (full / fast: 7 s / 3 s at 7,600
  tokens, 16 s / 7 s at 15,000, 47 s / 21 s at 31,000).
- **It is not Claude.** These are small models (Gemma 4's E2B and E4B sizes). They are fine for
  small, simple tasks and get lost on long ones. Exact numbers do not reliably survive a
  compaction. In one test, the model read six long files and added up a number from each. Over five
  wordings of the task, it got the total right once or twice. Sometimes it stops without a word,
  and the bridge then asks once more. It can also repeat a failing command again and again: press
  Esc to stop it. If a command is refused because there is no connection, the app stops it for you
  at the third try.
- **AICore's quotas.** AICore limits how much each app may ask, and over the limit it says it is
  busy. The bridge then asks again after 2 seconds, then 4, 6, 8 and 10 seconds. After that, it
  tells you to wait a minute. Such a request takes seconds longer and shows nothing else, so
  `offline status` and `offline check` count these cases. For testing, the AICore app's Settings
  has *Bypass quota limits*. It applies to every app, so turn it off afterwards.
- **One request at a time.** AICore runs one request at a time, so Claude Code's own background
  requests (a title for the conversation, for example) wait for yours, or yours waits for theirs.

#### What it adds to the app

Part of this add-on is in the APK whether the add-on is on or off. Google's ML Kit Prompt API is
the only way for an app to reach AICore, and it is a library, not a download.

- **Size.** About 1.3 MB of the release APK's 6 MB.
- **License.** ML Kit and the Play services libraries it brings are Google's. They come under the
  [ML Kit Terms of Service](https://developers.google.com/ml-kit/terms) and the Android SDK License,
  and they are not open source. See the notices in the APK.
- **Google's own reporting, turned off.** ML Kit reports its use to Google through Google's
  `datatransport` library, and it has no setting to stop this. That library sends reports through
  the uploaders listed in the app's manifest, and ML Kit brings one uploader. Airplane Mode Code's
  manifest removes that list. So each report is dropped as soon as it is made: nothing is stored or
  sent, and the uploader's code never loads. `offline status` tells you if this ever stops being
  true, and `offline check` fails if a library update brings an uploader back. ML Kit still starts a
  small part of itself with the app (a provider that only sets it up). What AICore records is a
  separate matter, because AICore is part of Android, not part of Airplane Mode Code.

#### Checking it on your phone

`offline check` tests the add-on on the phone it runs on, with the phone's model and the real
Claude Code. It prints ok or FAIL for each item, then PASSED or FAILED at the end:

- **A** the bridge and the model: a streamed reply, a tool call in both directions, and that ML Kit
  has nothing to send reports to Google with;
- **B** nothing dropped silently: a whole conversation reaches the model; one that is too long is
  refused with a clear message; a long tool result is cut with a note, and no turn is lost with it;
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
from 2,000 to 128,000 tokens to find where the model stops reading them. It also checks whether a
tool call works in both directions, both as AICore's own function calling and written as text.

`offline status` shows what the model was given, for the last request and for the last request that
had anything cut: how many tokens were sent out of how many arrived, which tool results were cut
short, and the wait for the first word. While a request is being answered, it shows what the model
is doing and for how long, and how many requests are waiting behind it.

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

- **The bridge** (`Bridge.kt`) listens on a loopback port. Claude Code speaks only HTTP, so unlike
  `rish` the bridge cannot be a Unix socket in private storage, and other apps can reach a loopback
  port. That is why every request must carry a token. The token is new each time the bridge starts,
  and it is in a file that only Airplane Mode Code's own uid can read. The bridge reads nothing after
  a request's headers until it has seen the token.
- **Making it fit** (`Fitting.kt`). `claude-offline` starts Claude Code with six tools. The bridge cuts
  each tool's description to its first lines and keeps only the arguments that are useful on a
  phone. Claude Code's Grep, for example, takes fifteen arguments, and its Bash can run in the
  background or outside the sandbox. The model would read all of that on every turn. The
  instructions and the six tools come to about 1,500 tokens (1,239 of them for the tools, as the
  model counts). A first short exchange comes to about 1,650.
- **What the model is told.** It does not get the Claude tab's instructions, which are written for
  Claude, with a network to install from. Nor does it get Claude Code's own system prompt: about
  7,000 characters written for Claude, which a small model read on every turn and had to weigh
  against the little that matters to it. In its place, `claude-offline` gives the model a short
  prompt of its own (`offline-brief.md`), in the form that Google asks for with this model: short
  (about 170 words), with sections headed `##`. It says what the model is, where it works and what
  is installed. It tells the model to act through tools, one per turn, and to continue while work
  remains. It tells the model to answer in plain text, never through a command, and to answer
  questions about the world from memory. It has one line about the network, which the app writes
  into every request based on whether the phone has a connection at that moment. Claude Code tells
  a model at the start of every conversation to sign its commits "Co-Authored-By: Claude Code".
  This model is not told that, because it is not Claude Code's model. Claude Code also sends a note
  about where it is running. From that note, the bridge removes the advice about downloaded
  archives and `curl` form values, which is written for Claude.
- **A full context is compacted, where you can see it.** Claude Code is told the model's context
  size, but never less than 32,000 tokens. (Told a smaller size, it compacts after every turn, and
  the bridge refuses what does not fit anyway.) So Claude Code compacts the conversation into a
  summary before it grows too big for the model: at about 17,000 tokens on a 32,768-token model.
  Claude Code's own way to compact uses 1,700 tokens of instructions for a long, two-part summary,
  and asks again if the first answer is not in the right form. For this model that took minutes,
  and it looked as if it had stopped. The bridge recognises that request and makes it short: a few
  lines that ask for 300 words under four headings, with no tools offered. The bridge then puts the
  answer in the form that Claude Code expects. After compacting, Claude Code adds back up to five
  of the files read last, whole. That is a small part of Claude's context, but most of this
  model's. Here the five files share an eighth of the model's context, and each is cut to its start
  and end with a note.
- **Nothing is dropped silently.** A long tool result (a file read, a build's output) may be cut to
  its start and end. A note in it says how much was removed, so the model knows to read the rest in
  parts. Turns are never cut. A request that still does not fit is refused, and Claude Code says
  *Context limit reached · /compact or /clear to continue*. The one exception is the summary itself,
  which must be written from as much of the conversation as the model can read. It says how many
  turns it could not read.
- **Claude Code's notes go first.** Claude Code sends its own notes (where it is running, and the
  files it adds back after a compaction) after the turn's content, and the bridge moves them before
  it. Otherwise the result of the call that the model just made would be followed by tens of
  thousands of characters of files it read earlier, and the last thing the model read would not be
  the thing it must act on.
- **`/effort` sets whether the model thinks first.** For Claude, effort means how hard to think, but
  AICore's models only have thinking on or off. So of Claude Code's five levels, high and above turn
  thinking on. The model's thoughts are passed to Claude Code, which shows them folded away before
  the answer, as it does Claude's. (AICore can send the start of the answer before the end of the
  thinking.) The model writes its thoughts at its normal writing speed, so thinking costs seconds
  per step.
- **What a session's requests share is read once.** Some models have AICore's prefix cache (the
  stable one on a Pixel 10 Pro has it). For those, AICore is asked to keep its reading of the
  instructions and tools. There, for a 5,000-token prefix, the time to the first word drops from
  1.6 s to 0.3 s. This does not work with thinking on, so not at `/effort` high, where a session
  starts (`/effort medium` brings it back). Nor does it work with a picture in the request, because
  the cache does not support pictures. The model is also loaded while Claude Code starts, so the
  first request does not wait for it.
- **Tools** reach the model as AICore's function calling where the model supports it. Otherwise
  they are described in the prompt, and the bridge reads the model's `<tool_call>` blocks out of its
  reply. Either way, the bridge removes the model's own call markup from what it writes, and reads
  that markup as a call when AICore did not send one.
- **Pictures** go to the model as pictures: a picture attached to a message, and one that the Read
  tool returns for an image file. The model gets the latest ten in a conversation, which is
  AICore's limit for one request.
- **When offline, commands that need the internet do not run.** Before each Bash command, a hook of
  the session (`offline-guard`) asks the app whether the phone has a connection. Without one, it
  refuses commands that can only mean the internet before they run, and gives the reason. These
  include `curl` or `wget` of something that is not this phone, `apk add`, `pip install`,
  `npm install`, `git clone` of a URL, and `git pull` or `push`. The model is left to tell you what
  it wanted. A command aimed at the phone itself is allowed, and so is any command the hook does
  not know. If the same command is refused three times in a row, the turn ends and you are told. (I
  have seen the model try one command dozens of times.) With a connection, the hook does nothing,
  and Claude Code asks you about the command as it would about any other.
- **An empty reply is asked for again** once, with a line that tells the model what happened.
- **A request can always be stopped.** When Claude Code hangs up (Esc, or it has quit), the bridge
  sees the connection close and stops the model, whether the request was waiting, being read or
  being answered. The bridge also never waits forever. If AICore shows no sign of life for ten
  minutes before its first word, or for three minutes between words, the request ends with an
  error and the next request can start.

#### What was tried

Each item below looks like an improvement but was not, or looks random but is not. All tests were
on the Pixel 10 Pro's stable full model in November and December 2026, and most used
`tools/offline-lab.py` (see below). The same conversation gets the same answer nearly every time,
so each count is over different wordings, not repeats.

- **The summary's wording.** Its last heading asks for each step still to do, "ending with giving
  the user their answer if they haven't had it". When it asked only what remained, the model wrote
  "the task is complete" once all steps were done, even if the user never got the answer. Tasks
  that crossed a compaction: 3 of 6 before, 6 of 6 after.
- **The network line.** Written once, at the start of a session, it failed: a session that began
  offline kept saying it had no connection after the phone was back online. Written into every
  request, it was still not enough once the conversation had the model saying so: a request for a
  web page was tried again 0 times out of 4. With "The phone has an internet connection now." also
  added after the user's next message: 3 of 4.
- **Naming `curl`.** Asked about a web page as a question, the model said it had no way to browse
  the internet: 4 of 8 requests went to the network. With `curl` named among what is installed, and
  a line saying what it is for when online: 8 of 8. (The line is narrower now: see "Questions about
  the world" below.)
- **The instructions.** The present ones (after Gemini reviewed mine) against a longer set: 15 of 16
  tasks against 7 of 8, in fewer turns.
- **Questions about the world.** Asked about a town or a train route, the model asked back ("which
  Ella?"), said it was a coding agent, or fetched a search page that told it nothing: 2 of 6
  questions answered. It does the same with no instructions at all (3 of 6), and more so without
  thinking (1 of 6). What helped was to say it firmly: the model is an assistant as well as a
  coding agent, it knows a lot about the world, it must answer from memory, and it must never ask
  what a well-known name means. Also, `curl` is for an address the user gives and cannot search
  the web. Together: 5 of 6, none through a tool. The cost: the one it missed, it answered wrongly
  where before it asked. A task that finds one line among a few files passed 2 of 3 times with the
  old wording and 2 of 3 with the new. It fails about that often however the model is told.
- **A Google engineer's review of the instructions** (December). It gave four ideas, and I tried
  each on small everyday jobs: fix a crash, make tests pass, rename a function, read a CSV file,
  find a line in a long file. The app does 15 of the 17. None of the four did better.
  - Their instructions in place of mine: one job fewer of ten, and a rename that ran for ten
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
  Settings and stopped at its first screen. The item it needed (About phone) was further down, and
  going into an item took three commands: find it, read its number, click it. So the model now
  gets a simpler `phone` command. `phone open` and `phone tap 'text'` print the whole screen,
  scrolled through, as plain text, and `tap` finds the item by its text. With that and a note of two
  lines, worded three ways: 2, 3, then 4 of 5. The last wording says that what the phone has must be
  read from a screen, never said from memory. Android's commands now go through Shizuku by
  themselves, so a bare `pm` works. But given to every conversation, that note cost the everyday
  jobs: 15 of 22, where the app does 19 without it. So the model gets the note only once you have
  said "phone", and a conversation that never mentions the phone is sent exactly what it was sent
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
  `NullPointerException`, because R8 had removed a constructor that ML Kit uses to start itself.
  `proguard-rules.pro` now keeps it.

`tools/offline-lab.py` tests a change to what the model is given before the change goes into the
app. Copy it to the phone and run it in the Shell tab (`python3 /sdcard/Download/offline-lab.py`).
It starts Claude Code as `claude-offline` does, but through a small proxy of its own. The proxy
changes each request as a variant says, and passes it to the bridge. Each variant does the same
tasks with the app as installed, and the report says which did better. Nothing on the phone
changes.

<br>

## Under the hood

Airplane Mode Code is a front-end. It does not contain, copy or reimplement Claude Code. The `claude`
program is Anthropic's, and it is on the public npm registry. The app downloads it from npm at
runtime, and only after you agree: it first says that Claude Code is distributed separately under
Anthropic's own license, and then waits for a tap. The download is the same file a laptop would
install. The app checks it against the sha512 hash that npm publishes, and then Claude Code's own
`claude install` installs it. After that, the app runs `claude update` once a day in the background.
You sign in with **your own** Anthropic account through the CLI's own login. Airplane Mode Code
provides the Linux environment the program runs in and the terminal that shows it.

| Layer | What it is |
|---|---|
| UI | Termux `terminal-view` showing the `claude` TUI, plus a row of keys phones lack (esc, tab, ⇧tab, ctrl, arrows), a voice-typing key and a ⋮ menu |
| Sandbox | proot + an Alpine Linux 3.24 (musl, aarch64) rootfs, in app-private storage; phone storage at `/sdcard` |
| Engine | Anthropic's `claude` binary, the latest release: **downloaded at runtime and verified, never bundled**; updated daily |
| Auth | The CLI's own `/login`. Its browser step goes through an `xdg-open` shim that opens the phone's browser |

The app turns off Claude Code's telemetry, error reports and own update check
(`DISABLE_TELEMETRY`, `DISABLE_ERROR_REPORTING`, `DISABLE_AUTOUPDATER`). The daily `claude update`
takes the place of the update check.

<br>

## What changed from Cinder

Cinder ran `claude --print` over stream-json and drew the conversation again in Jetpack Compose.
Airplane Mode Code instead shows Claude Code's own terminal UI in a real terminal emulator
(Termux's), so everything the TUI does comes from Claude Code itself.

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

**Removed:** the stream-json bridge and transcript UI, markdown/LaTeX rendering,
model/effort/permission pickers, the session-history drawer, the custom JNI PTY library, the in-app
`notify`, `preview` and `install-apk` bridges, file upload/export, in-app dictation, the diagnostics
screen and the 32-bit proot loader.

**Added or changed** (the first five are described under [Using it](#using-it)):
- Two terminals, Claude and a shell. You switch between them from the ⋮ menu without losing either.
- A row of extra keys for what phone keyboards lack. Voice typing uses the phone's own speech
  recognition.
- Autocorrect for Claude's prompt through Android's spell checker.
- An `xdg-open` shim: `/login` opens the phone's browser, and files open in the app you choose.
- A bundled symbol font for characters that the system fonts lack.
- First-run setup that cannot run twice at the same time and continues after an interruption. It
  shows download and install progress, and installs bash, git, ripgrep, Python, Node.js and common
  tools. Once Claude Code's own first run is over (`hasCompletedOnboarding` in its config, read
  only) and until Settings is first opened, a tip card over the key row says where the add-ons are
  (`AddOnsTip`, `MainActivity.tipCard`).
- Sandbox helper scripts are real files in `assets/helpers/`, not Kotlin strings.
- `apk` reports real failures (exit codes) and streams its output. The edge and testing
  repositories are opt-in.
- Optional add-ons, off until you turn them on (⋮ → Settings → Add-ons): Phone Use, App Development
  and Offline Model. App Development gives Android build tools without Gradle or duplicate JDKs:
  `javac` → `d8` → `aapt2` → `apksigner`. I tested it by building an APK on a phone and installing
  it.
- Device fixes: a kernel panic on Android 15 caused by the length of the staged linker's path; the
  Android linker's config warning; 16 KB page-size support (`libtermux.so` built from source).
- Updated toolchain and runtime: AGP 9.4, Gradle 9.8, Kotlin 2.4, compileSdk 37 (Android 17),
  proot 5.1.107.96, talloc 2.5.0, Alpine 3.24.2. Third-party licenses ship in the APK.

<br>

## The engineering: six problems worth writing down

Most of this work was done in Cinder, before the fork (problems 1–5). That work is what made a
250 MB Linux program run on Android at all. Problem 6 came up while I was testing this fork. Each
problem first looked like something else.

### 1. The CLI is dynamically linked against musl

Claude Code ships one prebuilt native program per platform. There is no source to cross-compile and
no Android build. The `linux-arm64-musl` build is the closest fit, but its ELF headers show that it
is *dynamic*: its interpreter is `/lib/ld-musl-aarch64.so.1`. Android has no loader at that absolute
path, and it does not let you create one without root. So the app uses proot with an Alpine rootfs.
Because the build uses *musl*, that rootfs is a 4 MB tarball instead of a 400 MB Debian.

### 2. Android won't run programs from an app's own files

Apps that target API 29 or later cannot run programs from their own writable data directory, and
the sandbox depends on doing that. Cinder, like Termux before it, targeted API 28 to keep the old
rule. Airplane Mode Code targets API 37: proot and its loader ship in the APK as native
libraries (`jniLibs/arm64-v8a/libproot.so`, `libproot-loader.so`, with legacy packaging), which
Android unpacks to the one directory an app may run programs from. Everything else, Claude Code
included, runs under proot, whose loader maps each program into memory rather than asking Android
to run the file. The nested proot that `sudo` and `apk` use is the same binary, bound into the
sandbox at `/usr/local/applib`.

### 3. aapt silently renames `.gz` assets

The rootfs shipped as `assets/rootfs.tar.gz`. The build tool unpacks and renames such assets, so it
arrived as `assets/rootfs.tar`, and opening `rootfs.tar.gz` threw FileNotFoundException. Setup
failed on every start while everything looked fine. The fix was to rename it to `rootfs.tgz` and
add `noCompress`.

### 4. Claude Code wants a real terminal

`claude auth login` puts the terminal in raw mode and reads keystrokes directly. Given a pipe, it
never reads stdin. For login only, Cinder solved this with a small forkpty JNI library.
Airplane Mode Code runs everything in a PTY through Termux's terminal emulator, so the TUI, login and
resizing all work as they should.

### 5. `apk` needs root and hard links, and Android allows neither

Alpine's minirootfs has no `/etc/resolv.conf`, so every request failed with a DNS timeout until the
app wrote in nameservers from ConnectivityManager. apk also refuses to run unless it is root.
fakeroot needs a SysV IPC daemon, and Android kernels cannot run one because they are built without
`CONFIG_SYSVIPC`. So `sudo` and the `apk` shim run apk under a nested proot `-0` instead: a fake
root user, in user space.

After that, apk still failed to write its database with "Permission denied". Cinder blamed a SysV
semaphore and treated the error as cosmetic, because every file is on disk by then. The real cause
is that SELinux denies hard links in an app's storage, and apk saves its database through a hard
link. Without the database, apk forgot everything it had installed: `apk del` and `apk upgrade` did
not work, and each `apk add` installed shared dependencies again. Airplane Mode Code runs proot with
`--link2symlink`, as Termux's proot-distro does. It imitates hard links with symlinks, and apk keeps
its records.

### 6. A long linker path can panic Android 15 kernels

`sudo`, `apk add` and every Termux program run a copy of Android's `linker64` that the app puts in
place. Android 15 kernels with 16 KB page-size compatibility check whether a `madvise()` call comes
from the linker, and to do that they copy the linker's file path into a small buffer. Some builds do
not handle a path that is too long (seen on the `6.6.30-android15-8` emulator kernel). The kernel
then dereferences an error pointer and panics, and the device restarts. Cinder put the linker at a
path of more than 70 characters. Airplane Mode Code keeps the guest path
(`/usr/local/androidlibexec/linker64`) but stores the file at a short host path (`files/lx/`) that
is bound to it.

<br>

## Building

You need:

- JDK 17 or later;
- the Android SDK with platform 37, and NDK r30 (`30.0.16248370`, for the small `libtermux.so`);
- **Git LFS**, because proot's native libraries (`jniLibs`) and `rootfs.tgz` are LFS objects. A clone without LFS builds an APK
  full of pointer files that fails on its first run.

The build uses Gradle 9.8, AGP 9.4 and Kotlin 2.4.

```sh
git lfs install            # once per machine
git clone https://github.com/hahnfeld/airplane-mode-code.git && cd airplane-mode-code/android
./gradlew assembleRelease
adb install -r app/build/outputs/apk/release/app-release.apk
```

**Tests.** `./gradlew :app:testDebugUnitTest` runs the unit tests. They cover the plain logic,
apart from Android:

- what Claude's brief says of what it can't reach (`AccessTest`); the sandbox's hostname, Alpine
  branch and unpacking (`SandboxTest`); what `xdg-open` may hand another app (`SharedFilesTest`);
  ⋮ → Recent sessions (`SessionsTest`);
- what Remote Control's stopping means, and what its sessions are given (`RemoteControlTest`); what
  the app ends of its own processes as Android's process limit nears (`ProcessGuardTest`);
- Phone Use: the `phone` command's checks (`PhoneCommandsTest`), the phone screen's size
  (`PhoneScreenSizeTest`), its checklist, with its Developer options and Wi-Fi checks
  (`PhoneUseStepsTest`), and Shizuku-Next (`ShizukuNextTest`);
- the add-ons tip under the terminal and setup's closing lines (`AddOnsTipTest`); App Development's
  plain progress words for its scripts' lines (`DevProgressTest`);
- the Offline Model: what the bridge makes of a request and of the model's answer, and fitting it
  to a small model (`MessagesTest`); the bridge itself, over a real connection, with a scripted
  engine in place of the model (`BridgeTest`); the offline guard, against its table of commands
  (`GuardTest`; `sh tools/guard-test.sh` runs the same table alone).

The model itself can only be tested on a phone. Run `offline check` in the Shell tab.

**Signing.** Release builds are signed with the key named in `local.properties` (gitignored):

```properties
signing.storeFile=keystore/release.jks
signing.storePassword=…
signing.keyAlias=release
signing.keyPassword=…
```

Without those lines, `assembleRelease` makes `app-release-unsigned.apk`, which a phone will not
install. Android refuses to install an update over the previous version unless both are signed with
the same key, so keep a backup of the keystore. Do not give out debug builds. They are debuggable,
so anyone with adb access to the phone could read the Claude Code login from the app's storage.

**Releases.** [`release.yml`](../.github/workflows/release.yml) builds, tests and signs the APK on
GitHub with the key kept in the repository's secrets. To publish a version, write its notes in
`.github/release-notes.md`. Then push a tag like `v2.7.0`, or open Actions → Release → Run workflow
on `main` and tick **release**. The workflow makes the release and attaches the APK.

**Adding a module.** In the code, add-ons are called modules. A module is a package under
`app/src/main/java/app/airplanemodecode/module/` and a folder under
`app/src/main/assets/modules/<id>/`. The folder has:

- `bin/`: helpers, on PATH while the module is on;
- `libexec/`: other files for the sandbox;
- `brief.md`: what Claude is told about the module.

For sessions on the phone's model, `libexec/` can also have `offline-note-<word>.md` and
`offline-cmd-<name>`. The note is a few lines for the model's instructions. Once the user has said
`<word>`, the app adds them under what is installed (Phone Use's note is `offline-note-phone.md`).
The command is one that these sessions get as `<name>`, first on PATH, where `claude-offline` puts
it. Write both for a small model, and try them on a phone first.

The module's Kotlin object implements `Module` (`module/Module.kt`) and overrides only what it
needs: an install for the first time it is turned on, prelude lines, request files, activity hooks.
List it in `Modules.all`. Manifest components that only this module uses get
`android:enabled="false"` and go in its `components`. The base (`MainActivity`, `SessionService`,
`Sandbox`) reaches a module only through `Modules`, except Phone Use's `ShizukuBridge` and
`PhoneScreenActivity` (see `module/Module.kt`). The iOS app's `AppModule` has the same shape.

**Claude Code updates.** The app needs no changes for these. Claude Code is in its standard native
install in the sandbox's home (`/root/.local/bin/claude`). Its own update check slowed every start,
so it is off. Instead, the app runs `claude update` once a day as a separate sandbox process. It
starts a minute after Claude does. `claude update` in the shell checks at once. ⋮ → Settings → Clean
reinstall installs the latest release from the start.

**Targeting Android 17.** The app targets API 37 and is tested on Android 17. What that target
asks of it: it draws edge to edge and makes room for the bars and the keyboard itself (`Fitted`);
Back goes through Android's predictive back callbacks; the phone's files need All files access
(`MANAGE_EXTERNAL_STORAGE`) and the local network needs `ACCESS_LOCAL_NETWORK`, both of which the
user allows (`Access`, and the lines Claude's brief gets while they're off); notifications are
asked for at first start; Remote Control's retries use exact alarms, since only those may start
its foreground service (type `specialUse`) when it isn't running. Two platform rules affect
sideloading it, but not the code (see also [Installing](#installing)):

- *Developer verification.* Since September 2026 in Brazil, Indonesia, Singapore and Thailand, and
  everywhere from 2027, certified devices install apps only from developers registered with Google.
  Sideloaded apps are included. An unverified app needs an "advanced" install process with a
  waiting period. To avoid this for your users, register in the Android Developer Console and
  register the `app.airplanemodecode` package name with your release signing key.
- *Advanced Protection mode*, if a user turns it on, blocks apps from outside an app store.

**16 KB page sizes.** Every 64-bit native program that the app ships is 16 KB-aligned, including
`libtermux.so`, so all of them run natively on devices with 16 KB pages. Termux's published build
(0.118.0) is 4 KB-aligned. The app builds its own from the same release's `termux.c`
(`app/src/main/cpp/`) and packages that copy instead.

<br>

## Licensing and attribution

Airplane Mode Code is by Matt Hahnfeld. It is a fork of
[Cinder](https://huggingface.co/SmallAICreator/cinder) by SmallAICreator. Both are MIT licensed.
[`LICENSE`](../LICENSE) carries the original Cinder copyright notice next to Airplane Mode Code's,
as the MIT license requires.

A few files in this repository are under other licenses: `app/src/main/cpp/termux.c` (Apache-2.0,
unmodified from termux-app v0.118.0), the Gradle wrapper (Apache-2.0), and the bundled binaries in
`app/src/main/assets/`.

The APK includes these open-source components: proot (GPL-2.0), libtalloc (LGPL-3.0),
libandroid-shmem (BSD-3-Clause), the unmodified Alpine Linux 3.24.2 minirootfs (busybox, apk-tools
and others under GPL-2.0; musl MIT; OpenSSL Apache-2.0; ca-certificates MPL-2.0; zlib), Termux
terminal-view / terminal-emulator (Apache-2.0), the Kotlin standard library (Apache-2.0), the
Shizuku API (MIT) and a subset of the Noto Sans Symbols 2 font (OFL-1.1).

One part is not open source. The Offline Model add-on uses Google's ML Kit Prompt API and the Play
services libraries it brings in. They are under the ML Kit Terms of Service and the Android SDK
License.

Exact versions, a license list for each package, links to the matching source code and the full
license texts are in
[`app/src/main/assets/licenses/`](app/src/main/assets/licenses/THIRD-PARTY-NOTICES.md). This folder
ships inside the APK.

**Claude Code itself is not included.** It is Anthropic's software, under its own terms
(https://code.claude.com/docs/en/legal-and-compliance). The user downloads it at runtime from
Anthropic's own npm package. Claude and Claude Code are trademarks of Anthropic PBC. This is an
independent project. It is not affiliated with or endorsed by Anthropic.
