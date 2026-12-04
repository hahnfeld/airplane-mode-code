<img src="docs/images/icon.png" width="80" alt="The app icon: a phone with an airplane flying across it.">

# Airplane Mode Code

**Claude Code with no laptop, and the internet optional.**

<img src="docs/images/claude-code.png" width="360" alt="Screenshot of the app on a phone. Claude Code is cloning a repository to review its code. Under the terminal is a row of keys: esc, tab, ctrl, the arrows and a microphone.">

This app installs the real Claude Code CLI on your Android phone, so you can use Claude Code when
you travel without a laptop. Claude Code runs on the phone itself, in a small Linux system. You
sign in with `/login` and use the Claude plan you already pay for. You need no API key, and you pay
nothing per token. An add-on keeps Claude Code working with no internet, on Android
phones that have Google's AICore: Google Pixel 9 and later, Samsung Galaxy S25 and later, and
recent flagship phones from OnePlus, Xiaomi, OPPO, vivo, Honor and Motorola.

I used to work for an airline, and I built this app for people who travel. The name comes from
airplane mode, the phone setting for flights. The app is for using Claude Code on a plane, even
with no internet, and anywhere you have no laptop.

## What makes it different

- **Claude Code, not changed.** This is Anthropic's own Claude Code CLI, with its own screen, tools,
  commands and sign-in, the same as on a laptop. Once a day, the app updates it with Claude Code's
  own `claude update` command.
- **Your own Claude plan.** You sign in with your own Claude account. Your use counts against the
  plan you already pay for, with no charge per token. An API key also works.
  [Your account goes straight to Anthropic](#your-account-goes-straight-to-anthropic) explains what
  Anthropic's terms say about apps like this one, and what this app does.
- **Claude can use the phone.** With [Phone Use](android/README.md#phone-use), Claude can open apps,
  read them, tap, type and scroll. It can also run adb commands (Android's commands for controlling
  a phone, which normally need a computer) on the phone itself. This works through the
  [Shizuku](https://shizuku.rikka.app) app and an Android accessibility service.
- **Build and take apart Android apps.** With [App Development](android/README.md#app-development),
  you can build Android apps on the phone, ready to install, and take existing apps apart.
- **Carry on from the Claude app.** Type `/remote-control`, and you can continue the session from
  the Claude app or claude.ai/code while Claude Code keeps running on the phone. This
  [Claude Code feature](https://code.claude.com/docs/en/remote-control) needs a Claude plan (not an
  API key) and the internet, so it does not work with the Offline Model.
- **Works with no internet.** When Anthropic's servers cannot be reached, the
  [Offline Model](android/README.md#offline-model) add-on keeps Claude Code working on the phone's
  own model, fully offline. With Phone Use also on, this model can do short errands on the phone.
  Read its limits under [Add-ons](#add-ons) first.

I do not know of another app that does all of these.

## What you get

<img src="docs/images/glyphs.png" width="600" alt="The app's icons: Autocorrect, Phone Use, App Development, Offline Model, Clean reinstall and Credits.">

- **Small and simple.** The Android app is about 6 MB. It contains a terminal and a small Linux
  system, and nothing more. There are no accounts, no analytics and no servers of ours.
- **Made for touch.** In Claude Code, tap an option, a button or a choice to select it. Pinch with
  two fingers to make the text bigger or smaller. Long-press to select text and copy it. A row of
  extra keys gives you esc, tab, ctrl and the arrow keys. A microphone key lets you speak instead of
  type. Autocorrect fixes typing mistakes in what you write to Claude.
- **Keeps working in the background.** Claude Code keeps working when you switch to another app.
  Your phone shows a notification when Claude needs you, and when a long task is done.
- **A second tab, Shell.** It is a normal Linux command line, with git, Python and Node.js.

These lists describe the Android app. The iOS app has the same Claude Code, tabs and keys. The
[Platforms](#platforms) section lists the differences.

## Add-ons

An add-on is an optional part of the app. Each add-on is off until you turn it on. On Android, tap
the ⋮ key (the menu), then **Settings**. The add-ons are under **Add-ons**. On iOS, tap ⋮, then
**Modules**.

<img src="docs/images/settings.png" width="320" alt="Illustration of the Settings screen: Autocorrect, then the three add-ons with their switches, then Clean reinstall and the app's version.">

*The screen pictures in this file are illustrations, drawn from the app's own layout, text and
icons. They are not photos of a phone.*

| Add-on | Android | iOS |
|---|---|---|
| **Phone Use** | Apps open on a separate screen, in a small floating window, so you can keep using your own screen | Through [iCTRL](https://github.com/OpenMinis/iCTRL), on your real screen |
| **App Development** | JDK, aapt2, d8, apksigner (to build); apktool, jadx (to take apart) | — |
| **Offline Model** | Google's Gemini Nano, through Android's AICore ([Google's list of phones](https://developers.google.com/ml-kit/genai#device-support)) | — |

<img src="docs/images/phone-use.png" width="280" alt="Screenshot. Claude Code was asked whether wireless debugging is on. A small floating window in the corner shows the phone's Developer options, which Claude is using.">

**Offline Model is not Claude.** With no internet, Claude Code uses the phone's own built-in model
instead. This model runs on the phone's AI chip. It is much smaller and weaker than Claude, so use
it for small, simple tasks. It works only while the app is on the screen. It works only on Android.
So far it has been tested on one phone, a Pixel 10 Pro. The
[Android guide](android/README.md#offline-model) explains what it needs.

**Turning an add-on on.** The app shows a checklist. The checklist installs what the add-on needs.
It also shows each step that only you can do, such as giving a permission. A small drawing at the
top lights up as each part connects.
At the end, the app asks if it should restart Claude, so that Claude knows about the add-on.

<img src="docs/images/checklist-phone-use.png" width="320" alt="Illustration of the checklist for turning on Phone Use. Three rows are ticked. The current row asks you to turn on phone screen access, with an Open Settings button.">

**Turning an add-on off.** The app removes the add-on. You can keep its downloads for next time,
or delete them.

## What you need

- A Claude plan that includes Claude Code: Pro, Max, Ultra, Team or Enterprise. A Claude Console
  account or an API key also works. So do Amazon Bedrock, Google Cloud and Microsoft Foundry.
- An Android phone with an arm64 processor and Android 11 or later. Or an iPhone or iPad with
  iOS 16 or later (see [Platforms](#platforms)).
- About 700 MB of free space after setup.
- Wi-Fi for the first start, if possible. Claude Code is a download of about 200 MB.

## Your account goes straight to Anthropic

The app does not contain Claude Code. On the first start, the app asks for your permission. Then it
downloads Anthropic's own release of Claude Code from npm. It checks the download against the hash
that npm publishes. Then Claude Code's own installer installs it. The app does not change Claude
Code.

You sign in with your own Claude account, through Claude Code's own `/login`. The sign-in page
opens in your phone's browser. Your sign-in and your requests go from Claude Code straight to
Anthropic. The app has no server, and nothing passes through us.

Anthropic publishes
[conditions for products that run Claude Code](https://code.claude.com/docs/en/legal-and-compliance).
Two of them are: the Claude Code program must not be changed, and each user signs in with their own
account. This app follows both. The same page also says that its sign-in rules do not "prevent an
end user from signing in to the unmodified Claude Code binary with their own Claude subscription."

## Platforms

Android gives the full experience. The iOS app runs the same Claude Code inside an emulator: a
program that imitates a different kind of computer. So the iOS app is slower. You also build it and
sideload it yourself. To sideload an app means to install it from outside the app store.

| | [Android](android/) | [iOS](ios/) |
|---|---|---|
| Runs on | Android 11+, arm64 | iOS 16+, iPhone and iPad |
| Sandbox | Alpine under proot, at native speed | Alpine in iSH-AOK's emulator, which is slower: iOS allows no JIT |
| Install | The APK from [Releases](https://github.com/hahnfeld/airplane-mode-code/releases) | Build the IPA and sideload it (SideStore or AltStore) |
| App size | about 6 MB | about 8 MB |
| License | MIT (the APK also carries Google's ML Kit library, for the optional Offline Model, under Google's own terms) | GPL-3.0 (iSH-AOK is GPL) |

The sandbox is the small Linux system that Claude Code runs in. It is separate from the rest of
the phone.

## Install on Android

Do this on Wi-Fi, before you travel.

1. On your phone, download the APK from
   [Releases](https://github.com/hahnfeld/airplane-mode-code/releases). An APK is an Android app file.
2. Open the file. Allow your browser or file app to install apps. Then install.
3. Open the app, and allow access to your files. On the home screen, its name is "Air Mode Code",
   because the full name is too long.
4. Tap **Download** to get Claude Code.
5. When Claude Code starts, type `/login` and sign in.

<img src="docs/images/checklist-first-run.png" width="320" alt="Illustration of the first-run checklist: Unpack Alpine Linux and Get Claude Code are ticked, and Install the base tools is in progress.">

The [Android guide](android/README.md) and the [iOS guide](ios/README.md) have all the details:
installing, using the app, each add-on, safety and building.

## Credits and license

Airplane Mode Code is by Matt Hahnfeld. It is a fork of
[Cinder](https://huggingface.co/SmallAICreator/cinder) by SmallAICreator. (A fork is a project that
starts from a copy of another project.) Cinder found out how to run Claude Code on Alpine Linux on a
phone. This app is built on that work.

Everything outside `ios/` is MIT ([LICENSE](LICENSE)). `ios/` is GPL-3.0 ([ios/LICENSE](ios/LICENSE)),
because it is built on [iSH-AOK](https://github.com/emkey1/ish-AOK). Each app includes its
third-party notices.

This is an independent project. It is not affiliated with or endorsed by Anthropic. Claude and
Claude Code are trademarks of Anthropic PBC.
