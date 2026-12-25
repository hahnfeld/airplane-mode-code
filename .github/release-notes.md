Airplane Mode Code runs Anthropic's own Claude Code CLI on your Android phone, in a small Linux system. You sign in with `/login` and use the Claude plan you already pay for. An add-on keeps it working with no internet, on the phone's own model. The APK is about 6 MB.

## Install

Download **airplane-mode-code-2.10.1.apk** below and open it on the phone. It installs over 2.10.0 and keeps your login and files. On the home screen its name is "Air Mode Code".

## What's new in 2.10.1

- **No wrong turn to Shizuku-Next's download page.** If the Shizuku app on your phone has no screen of its own (a companion app that stands in for another one), Phone Use's checklist now asks you to open the app that runs your Shizuku, rather than sending you to download Shizuku-Next.

## New in 2.10.0

- **Phone Use sets up Shizuku for you.** Its checklist now gets [Shizuku-Next](https://github.com/rushiranpise/Shizuku-Next), an actively maintained Shizuku: tap Download, then Install, and Android asks you to confirm. The app checks the download really is Shizuku-Next (its package and its developer's signing certificate) before it's kept. No more hunting for Shizuku's download page.
- **Clearer help at every step.** Starting Shizuku-Next says what usually stands in the way (Wi-Fi, Developer options, its pairing notification). If the download fails, the row says why in plain words, with a link to get it yourself.
- **Phone screen access in one tap.** "Turn on" switches on the app's own accessibility service for you, with Shizuku's rights, so you don't have to find it in Android's settings or get past its "Restricted setting" block. If that doesn't work, it opens the settings as before.
- **Keeps working after a restart.** An optional last step turns on Shizuku-Next's Start on boot, so Phone Use doesn't stop every time the phone restarts.
- **Any Shizuku still works.** If you already have Shizuku, another fork, or Sui on a rooted phone, the checklist uses it under its own name and doesn't replace it.

## Good to know

- Phone Use needs a Shizuku app, running. Shizuku-Next starts by itself after a restart with its Start on boot on, once the phone is on Wi-Fi; any other Shizuku must be started again by hand.
- The first time, Android asks whether Airplane Mode Code may install apps (for Shizuku-Next). On a Pixel, Play Protect may ask too: More details, then Install anyway.
- Remote Control needs a Claude plan (Pro, Max, Team or Enterprise) and an internet connection. It does not work with an API key or with the Offline Model. While it runs, the app keeps the phone from sleeping.
- Offline Model needs a phone with Google's AICore: Pixel 9 and later, Galaxy S25 and later, and other recent flagship phones. The phone's model is small: it handles simple tasks, and it can be wrong about facts.
- This is an independent project. It is not affiliated with or endorsed by Anthropic, nor with Shizuku or Shizuku-Next.

Signing certificate SHA-256: `C7:48:D4:6B:3D:4C:23:04:18:A0:87:97:CE:85:0A:A8:C2:D7:8A:C2:1D:54:78:EB:CF:3E:35:D7:1D:FB:07:08`
