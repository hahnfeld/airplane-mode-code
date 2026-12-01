# Cinder Lite

**Claude Code with no laptop, and the internet optional.**

You're in seat 23C, or on a layover, or on a train with one bar of signal, and the laptop is at
home. This app installs the real Claude Code CLI on your Android phone and runs it there, in a small
Linux system of its own. Sign in with `/login` and use the Claude plan you already pay for: no API
key, no per-token billing. Ask it to fix a bug, write a script, sort out files or build an app,
from wherever you're sitting. And on a phone that supports it, an experimental add-on keeps it going
in airplane mode, on the phone's own built-in model.

## Why I built this

I used to work for an airline. A lot of life happens in airports, on planes and in hotel rooms,
usually without a laptop and often without a signal. I built this so Claude Code could come along
anyway.

## What you get

- **A real install, on the phone itself.** Anthropic's own Claude Code CLI, unmodified, running
  natively on Android in a real Linux system. Not a remote control for a session on another
  computer, not a chat app that calls the API, not a copy. Its own screen, tools, slash commands
  and `/login`, as on a laptop, kept up to date with its own `claude update` once a day. A second
  tab is a plain shell with git, Python and Node.js.
- **Your own Claude plan.** Because it's the real Claude Code, you sign in exactly as on a laptop
  and use your Pro, Max, Ultra, Team or Enterprise plan's included usage, within its limits. No API
  key, no paying per token. An API key works too, if that's what you have.
- **Light and simple.** The Android app is about 6 MB. It's a terminal and a small Alpine Linux,
  and nothing else: a handful of Kotlin files, no accounts, no analytics, no servers of its own.
- **Made for a phone.** Pinch to make the text bigger or smaller. Tap to bring up the keyboard.
  Long-press to select and copy. A row of keys phones lack (esc, tab, ctrl, arrows), a microphone
  key for voice typing, and autocorrect for what you type to Claude.
- **Keeps going in your pocket.** Claude keeps working when you switch apps, and the phone tells
  you when it needs you, or when a long turn is done.
- **Works offline, on some phones.** See Offline Model below.

This list is the Android app. The iOS version has the same Claude Code, tabs and keys, with the
differences under [Platforms](#platforms).

## Add-ons

Everything beyond Claude Code is an optional add-on. Each stays off, and out of the way, until you
turn it on in ⋮ → **Settings** → **Add-ons** on Android, ⋮ → **Modules** on iOS.

| Add-on | What Claude can do | Android | iOS |
|---|---|---|---|
| **Phone Use** | Use apps on the phone for you: open, read, tap, type, scroll | Through [Shizuku](https://shizuku.rikka.app), on a separate screen in a small floating window, plus adb-shell commands | Through [iCTRL](https://github.com/OpenMinis/iCTRL), on your real screen |
| **App Development** | Build Android apps on the phone, ready to install, and take existing ones apart | JDK, aapt2, d8, apksigner, apktool, jadx | — |
| **Offline Model** (experimental) | Keep working with no internet, on the phone's own model | Gemini Nano through Android's AICore, on phones that have it | — |

**About Offline Model.** It is not Claude. With no connection, Claude Code runs on the phone's own
built-in model, on its AI chip: a much smaller helper, good for small, plain tasks. It's Android
only, works only while the app is on screen, and has been tested on one phone so far (a Pixel 10
Pro). [The Android guide](android/README.md#offline-model-experimental) has what it needs and how
it does.

Turning an add-on on downloads what it needs, the first time only, asks for any permissions right
then, and offers to restart Claude so Claude knows about it. Turning it off takes all of it away
again; you can keep its downloads for next time or delete them.

## What you need

- A Claude plan that includes Claude Code (Pro, Max, Ultra, Team or Enterprise), or a Claude
  Console account or API key. Claude Code's cloud providers (Amazon Bedrock, Google Cloud,
  Microsoft Foundry) work too, set up as on any computer.
- An arm64 phone on Android 11 or later. Or an iPhone or iPad on iOS 16 or later, with the
  differences below.
- About 500 MB free once set up. Wi-Fi is best for the first run, a ~240 MB download.

## Your own account, nothing in between

The app doesn't contain Claude Code. On first run it asks, then downloads Anthropic's own release
from npm, checks it against the hash npm publishes, and lets Claude Code's own installer set it up.
It isn't changed in any way. You sign in with your own Claude account through Claude Code's own
`/login`, in your phone's browser. Your sign-in and your requests to Claude go straight from Claude
Code to Anthropic: nothing is proxied or shared, and there's no server of ours in between.

Anthropic's [published conditions](https://code.claude.com/docs/en/legal-and-compliance) for
products that run Claude Code include that the binary is not modified and that each user signs in
with their own account. Both hold here. The same page says its rules on subscription sign-in don't
prevent "an end user from signing in to the unmodified Claude Code binary with their own Claude
subscription."

## Platforms

Android is the full experience. iOS runs the same Claude Code, but inside an emulator, so it is
slower, and you build and sideload it yourself.

| | [Android](android/) | [iOS](ios/) |
|---|---|---|
| Runs on | Android 11+, arm64 | iOS 16+, iPhone and iPad |
| Sandbox | Alpine under proot, at native speed | Alpine in iSH-AOK's emulator, which is slower: iOS allows no JIT |
| Install | The APK from [Releases](https://github.com/hahnfeld/cinder-lite/releases) | Build the IPA and sideload it (SideStore or AltStore) |
| App size | about 6 MB | about 8 MB |
| License | MIT (the APK also carries Google's ML Kit library, for the optional Offline Model, under Google's own terms) | GPL-3.0 (iSH-AOK is GPL) |

## Install

On Android, download the APK from [Releases](https://github.com/hahnfeld/cinder-lite/releases),
open it and allow the install. On first run, allow storage access, tap **Download** to get Claude
Code (about 240 MB), then type `/login`. Do this on Wi-Fi before you travel.

[android/README.md](android/README.md) and [ios/README.md](ios/README.md) have the details:
installing, using it, each add-on, the trust model and building.

## Credits and license

Cinder Lite is by Matt Hahnfeld, a lighter fork of
[Cinder](https://huggingface.co/SmallAICreator/cinder) by SmallAICreator. Cinder is the project
that worked out how to run Claude Code on Alpine Linux on a phone, and this app is built on that
work.

Everything outside `ios/` is MIT ([LICENSE](LICENSE)). `ios/` is GPL-3.0 ([ios/LICENSE](ios/LICENSE)),
because it's built on [iSH-AOK](https://github.com/emkey1/ish-AOK). Third-party notices ship inside
each app.

This is an independent project, not affiliated with or endorsed by Anthropic. Claude and Claude Code
are trademarks of Anthropic PBC.
