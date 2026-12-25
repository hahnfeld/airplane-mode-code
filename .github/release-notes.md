Airplane Mode Code runs Anthropic's own Claude Code CLI on your Android phone, in a small Linux system. You sign in with `/login` and use the Claude plan you already pay for. An add-on keeps it working with no internet, on the phone's own model. The APK is about 6 MB.

## Install

Download **airplane-mode-code-2.9.1.apk** below and open it on the phone. It installs over 2.9.0 and keeps your login and files. On the home screen its name is "Air Mode Code".

## What's new in 2.9.1

- **Remote Control turns on right in Settings.** Its switch works like any other: Remote Control starts out of sight, and its row says when it's on. The ⋮ menu no longer has a tab for it, since it has nothing to show. Its terminal opens only when something is wrong, to see why.
- **The first time, the app comes back by itself.** Claude Code asks once, "Enable Remote Control? (y/n)", in its terminal. You answer it, and the app goes back to Settings on its own. The app never answers for you.

## New in 2.9.0

- **Use the phone from the Claude app, with one switch.** Turn on ⋮ → Settings → Remote Control, type `y` once when Claude Code asks, and the phone shows up in the Claude app and at claude.ai/code. A session you start there runs on the phone, with the add-ons you have on, Phone Use included.
- **It stays reachable.** Remote Control keeps running in the background. It comes back by itself when the phone is back online, after Android stops the app, after a restart of the phone and after an update. Only Quit stops it.
- **It says what's wrong, in plain words.** If it can't run, its row in Settings says why: log in with a Claude plan, turned off by your organization, or offline. Tap the row to see its terminal and try again.
- **The phone has a name.** The Linux system now goes by the phone's own name (Settings › About phone › Device name) instead of "localhost", so Remote Control sessions and the shell prompt show "Matts-Pixel-9", say.

## Good to know

- Remote Control needs a Claude plan (Pro, Max, Team or Enterprise) and an internet connection. It does not work with an API key or with the Offline Model.
- While Remote Control runs, the app keeps the phone from sleeping, so the Claude app can always reach it. That uses some battery. While it is off or can't run, it does not.
- Offline Model needs a phone with Google's AICore: Pixel 9 and later, Galaxy S25 and later, and other recent flagship phones. It was tested on a Pixel 10 Pro. The phone's model is small: it handles simple tasks, and it can be wrong about facts.
- Phone Use needs the Shizuku app, running. Shizuku must be started again after each restart of the phone.
- This is an independent project. It is not affiliated with or endorsed by Anthropic.

Signing certificate SHA-256: `C7:48:D4:6B:3D:4C:23:04:18:A0:87:97:CE:85:0A:A8:C2:D7:8A:C2:1D:54:78:EB:CF:3E:35:D7:1D:FB:07:08`
