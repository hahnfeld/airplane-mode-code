<img src="docs/images/icon.png" width="80" alt="The app icon: a phone with an airplane flying across it.">

# Airplane Mode Code

**Claude Code on your Android phone. It can use the phone, build apps on it, keep working with no
internet, and bring all of that to the Claude app.**

<img src="docs/images/claude-code.png" width="360" alt="Screenshot of the app on a phone. Claude Code is cloning a repository to review its code. Under the terminal is a row of keys: esc, tab, ctrl, the arrows and a microphone.">

Airplane Mode Code puts the real Claude Code on your Android phone, signed in with the Claude plan
you already have. It runs on the phone itself, so you can keep working when your laptop is at home.

I used to work for an airline, and I built this for people who travel. The name comes from the
airplane mode setting on your phone.

## What it can do

1. **Claude can use your phone.** Turn on [Phone Use](android/README.md#phone-use) and Claude opens
   apps, reads the screen, taps, types and scrolls. It works on a second screen in a small floating
   window, so your own screen stays free. It can run adb commands too (`pm`, `am`, `settings`,
   `dumpsys` and the rest), and you do not need a computer for that. The app sets up
   [Shizuku-Next](https://github.com/rushiranpise/Shizuku-Next) for this, and any Shizuku you
   already have works too.

2. **It builds Android apps on the phone.** Turn on
   [App Development](android/README.md#app-development) and Claude compiles an app into an APK that
   you can install. It can also take an existing app apart to see how it works.

3. **It keeps working with no internet.** Turn on [Offline Model](android/README.md#offline-model)
   and, whenever it cannot reach Anthropic, Claude Code carries on with Gemini Nano, the model that
   Android's AICore runs on the phone's own AI chip. Your work stays on the phone. This needs a
   phone with AICore: a Pixel 9 or newer, a Galaxy S25 or newer, or another recent flagship. Gemini
   Nano is far smaller than Claude, so give it small jobs, and read [what to expect](#add-ons)
   before you rely on it.

4. **All of it works from the Claude app.** Turn on ⋮ → Settings → **Remote Control**, and the phone
   shows up in the official Claude app's Code tab and at claude.ai/code. A session you start there
   runs on the phone, with everything above: Claude in the Claude app can use the phone, build and
   install apps on it, and run its commands, while you stay in the Claude app. Remote Control keeps
   running in the background, and comes back by itself after the phone goes offline, restarts or
   updates. [Remote Control](https://code.claude.com/docs/en/remote-control) needs a Claude plan
   and an internet connection, so it does not work with the Offline Model.

   <img src="docs/images/remote-control.png" width="520" alt="Screenshot of claude.ai/code on a computer. The Runs on menu is open at Other machines, which lists the laptop and Pixel-10-Pro, the phone, running Claude Code 2.1.358 in /workspace.">

I have not found another app that does all four.

## Why you can trust it

- **It is Anthropic's own Claude Code, unchanged.** The app downloads Anthropic's release and runs
  it as it is. It looks and works the way it does on a laptop, and the app keeps it up to date with
  `claude update`.
- **It uses your Claude plan.** Type `/login`, and your use counts against your Pro, Max, Ultra,
  Team or Enterprise plan. You do not pay per token. An API key works too, if you would rather use
  one.
- **Your account goes straight to Anthropic.** I run no server, and the app has no analytics and no
  account of its own. Anthropic's rules for apps like this ask for two things: Claude Code must not
  be changed, and you must sign in as yourself. This app does both.
  [More on that below](#your-account-goes-straight-to-anthropic).

## What else is in it

<img src="docs/images/glyphs.png" width="600" alt="The app's icons: Autocorrect, Remote Control, Phone Use, App Development, Offline Model, Clean reinstall and Credits.">

The app is about 6 MB. It is a terminal and a small Linux system.

It is made for a touch screen. Tap a choice in Claude Code to pick it. Pinch to change the text
size. Long-press to select text and copy it. A row of keys above the keyboard gives you esc, tab,
ctrl and the arrows. A microphone key lets you talk instead of type, and you can switch on
autocorrect for what you write to Claude.

Claude Code keeps working when you switch to another app. The phone notifies you when Claude needs
an answer and when a long task is finished.

There is also a Shell tab. It is a normal Linux command line with git, Python and Node.js.

All of this is about the Android app. There is an iOS app with the same Claude Code, and
[Platforms](#platforms) says how it differs.

## Add-ons

The three add-ons are off until you turn them on. On Android, tap ⋮ and then **Settings**. On iOS,
tap ⋮ and then **Modules**. Remote Control is a switch of its own, under **General**: it is not an
add-on, but it brings the add-ons you have on to the Claude app.

<img src="docs/images/settings.png" width="320" alt="Illustration of the Settings screen. General: Autocorrect, which fixes spelling as you type to Claude; Remote Control, on, showing the phone's name as it appears in the Claude app; Phone files; Local network. Add-ons: Phone Use, App Development (about 700 MB) and Offline Model with their switches. Then Clean reinstall and the app's version.">

*This picture and the two checklist pictures further down are drawings of the app's screens. The
other pictures are screenshots.*

| Add-on | On Android | On iOS |
|---|---|---|
| **Phone Use** | Apps open on a second screen in a small floating window. Your own screen stays free | Through [iCTRL](https://github.com/OpenMinis/iCTRL), on your real screen |
| **App Development** | JDK, aapt2, d8 and apksigner to build. apktool and jadx to take apps apart | Not available |
| **Offline Model** | Gemini Nano through Android's AICore ([Google's list of phones](https://developers.google.com/ml-kit/genai#device-support)) | Not available |

<img src="docs/images/phone-use.png" width="280" alt="Screenshot. Claude Code was asked whether wireless debugging is on. A small floating window in the corner shows the phone's Developer options, which Claude is using.">

**The Offline Model is not Claude.** It is the model built into your phone, and it is far smaller.
Give it small jobs. It only answers while the app is on the screen, and it is Android only. I have
only tested it on a Pixel 10 Pro. The [Android guide](android/README.md#offline-model) says what it
can and cannot do.

When you turn an add-on on, the app shows a checklist. Phone Use first says in a short dialog what
Claude can do with it and what setup takes. The checklist installs what it can and shows you the
steps that only you can do, like giving a permission. Nothing is downloaded until you tap
**Download**. A small drawing at the top lights up as each part connects. At the end, tap
**Restart Claude** so that Claude knows about the add-on, or **Later**. On a phone without Google's
AICore, Settings says the Offline Model is not available.

<img src="docs/images/checklist-phone-use.png" width="320" alt="Illustration of the checklist for turning on Phone Use. Download, Install, Start and Allow for Shizuku-Next are ticked. The current row, Turn on phone screen access, has a Turn on button and help for when it stays off. Keep working after a phone restart is next. Turn off and Later are at the bottom.">

When you turn an add-on off, the app removes it. You choose whether to keep its downloads.

## What you need

- A Claude plan that includes Claude Code: Pro, Max, Ultra, Team or Enterprise. A Claude Console
  account or an API key works as well. So do Amazon Bedrock, Google Cloud and Microsoft Foundry.
- An Android phone with an arm64 processor and Android 11 or later. Or an iPhone or iPad with
  iOS 16 or later.
- About 700 MB of free space after setup.
- Wi-Fi for the first start. Claude Code is a download of about 200 MB.
- For the Offline Model, a phone with Google's AICore: a Pixel 9 or later, a Galaxy S25 or later,
  or a recent flagship from OnePlus, Xiaomi, OPPO, vivo, Honor or Motorola.

## Your account goes straight to Anthropic

Claude Code is not inside the app. The first time you open the app, it asks before it downloads
Anthropic's own release of Claude Code from npm. It checks the download against the hash that npm
publishes. Then Claude Code's own installer installs it. I do not change Claude Code.

You sign in through Claude Code's own `/login`, which opens in your phone's browser. Your sign-in
and everything you send go from Claude Code to Anthropic. I run no server, so nothing passes
through me.

Anthropic publishes
[conditions for products that run Claude Code](https://code.claude.com/docs/en/legal-and-compliance).
Two of them matter here: Claude Code must not be changed, and each person signs in with their own
account. This app does both. The same page says that its sign-in rules do not "prevent an end user
from signing in to the unmodified Claude Code binary with their own Claude subscription."

## Platforms

Android is the full version. On iOS, Claude Code runs inside an emulator, so it is slower. You also
have to build the iOS app and install it yourself.

| | [Android](android/) | [iOS](ios/) |
|---|---|---|
| Runs on | Android 11+, arm64 | iOS 16+, iPhone and iPad |
| Sandbox | Alpine under proot, at native speed | Alpine in iSH-AOK's emulator, which is slower: iOS allows no JIT |
| Install | The APK from [Releases](https://github.com/hahnfeld/airplane-mode-code/releases) | Build the IPA and sideload it (SideStore or AltStore) |
| App size | about 6 MB | about 8 MB |
| License | MIT (the APK also carries Google's ML Kit library, for the optional Offline Model, under Google's own terms) | GPL-3.0 (iSH-AOK is GPL) |

The sandbox is the small Linux system that Claude Code runs in. It is kept apart from the rest of
the phone.

## Install on Android

Do this on Wi-Fi before you travel.

1. On your phone, download the APK from
   [Releases](https://github.com/hahnfeld/airplane-mode-code/releases).
2. Open the file. Android asks you to allow installs from your browser or file app. Allow it, then
   install.
3. Open the app. On the home screen it is called "Air Mode Code", because the full name does not
   fit there. Setup first asks to send you alerts and to let Claude use the phone's files. You can
   skip both.
4. Tap **Download** to get Claude Code.
5. When Claude Code starts, type `/login` and sign in. Then a tip at the bottom shows where the
   add-ons are: ⋮ → Settings.

<img src="docs/images/checklist-first-run.png" width="320" alt="Illustration of the first-run checklist: Get alerts from Claude, Let Claude use this phone's files, Unpack Alpine Linux and Get Claude Code are ticked, and Install the base tools is in progress.">

The [Android guide](android/README.md) and the [iOS guide](ios/README.md) cover the rest: using the
app, each add-on, safety, and building it yourself.

## Credits and license

Airplane Mode Code is by Matt Hahnfeld. It started as a fork of
[Cinder](https://huggingface.co/SmallAICreator/cinder) by SmallAICreator. Cinder showed how to
run Claude Code on Alpine Linux on a phone, and this app is built on that.

Everything outside `ios/` is MIT ([LICENSE](LICENSE)). `ios/` is GPL-3.0 ([ios/LICENSE](ios/LICENSE))
because it builds on [iSH-AOK](https://github.com/emkey1/ish-AOK). Each app carries its third-party
notices.

This is an independent project. It is not affiliated with or endorsed by Anthropic. Claude and
Claude Code are trademarks of Anthropic PBC.
