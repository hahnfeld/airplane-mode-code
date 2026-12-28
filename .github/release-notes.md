Airplane Mode Code runs Anthropic's own Claude Code CLI on your Android phone, in a small Linux system. You sign in with `/login` and use the Claude plan you already pay for. An add-on keeps it working with no internet, on the phone's own model. The APK is about 6 MB.

## Install

Download **airplane-mode-code-2.12.4.apk** below and open it on the phone. It installs over 2.12.3 and earlier, and keeps your login and files. On the home screen its name is "Air Mode Code".

**Updating from 2.11 or earlier?** Android no longer gives Claude your files by itself: turn on ⋮ → Settings → **Phone files** once. On Android 17, turn on **Local network** too if Claude should reach other devices on your Wi-Fi.

## What's new in 2.12.4

- **Claude can tap buttons that have no name.** Many apps leave some buttons unlabeled. `phone click N ''` now taps element N while it's still where `phone ui` listed it, instead of Claude copying its coordinates into `phone tap X Y`. If the screen has changed, the tap is refused, as a wrong name is.

## New in 2.12.3

- **Claude closes the phone screen when it's done.** Its brief says again that the phone screen and its apps stay open until `phone stop`.

## New in 2.12.2

- **Smoother Phone Use.** Claude is told again how the phone screen works: open an app, act and look (each action already shows the next screen), read long lists with `phone read`, and use a screenshot for elements with no name. 2.11.1 had cut this down too far.
- **Long text isn't mistaken for clipped text.** `phone ui` marks text it shortens with …, and Claude is told `phone read` gives more.

## New in 2.12.1

- **Claude Code's welcome screen fits again.** The add-ons tip waits until Claude Code has finished its own first run (theme and sign-in). In 2.12.0 it showed at once and pushed the welcome screen's logo off the top.

## New in 2.12.0

- **Built for Android 17.** The app now targets the newest Android instead of Android 9. It draws edge to edge, makes room for the keyboard itself, and Back follows Android's newest rules. Everything runs as before.
- **Phone files.** Claude uses the phone's files (`/sdcard`, your Download folder) through Android's All files access. Setup asks, and you can skip it; the switch is in ⋮ → Settings → Phone files. When it's off, Claude knows, and says where to turn it on.
- **Local network.** On Android 17, apps can't reach other devices on your Wi-Fi unless you allow it. ⋮ → Settings → Local network lets Claude ssh to a computer at home or reach a printer or a local server. Android asks about "nearby devices". The internet works without it.
- **Setup asks for alerts.** It says what they are for, and you can skip it.
- **Find the add-ons.** Until you first open Settings, a small tip above the keys says where they are. Tap it to see them.
- **The full-size phone screen fills the window again**, and its keyboard opens from a text field or the keyboard glyph every time. Handing back brings the terminal's keyboard back.
- **A nicer key row.** The keys look like keys, and the microphone and ⋮ match the app's other icons. With the keyboard down, only esc (to stop Claude), the microphone and ⋮ show; the other keys come back with the keyboard.
- **Remote Control tries again while the app is closed.** It uses an exact alarm, because only that kind can start the app's service when the app isn't running.
- **Phone Use says what it means first.** Before its checklist, a short dialog says what Claude can do with it and what setup takes (about 5 minutes).
- **Phone Use's Start row checks first.** If Developer options are off or the phone isn't on Wi-Fi, the row says so and opens the right page, before it sends you to Shizuku-Next.
- **Finish with Restart Claude.** When an add-on's checklist is done, tap **Restart Claude** (or **Later**) instead of Done and a second question.
- **App Development waits for your tap.** Nothing is copied or downloaded until you tap **Download**, and its rows say what they're doing in plain words. Its Settings row says it uses about 700 MB.
- **Offline Model on phones without AICore.** Settings says "Not available on this phone" instead of letting you turn on something that can't work. Its options screen now has headings.
- **Clearer words.** Setup, Settings, the add-on checklists, dialogs and notifications use shorter, plainer English. Each add-on's checklist ends with how to try it. TalkBack reads the key row's keys by name.
- **Slightly smaller.** proot ships once, inside the APK's native libraries.
- **Your login stays on this phone.** Moving to a new phone with Android's transfer no longer copies the sandbox or your Claude login.
- **The phone screen waits for you.** `phone stop`, or a switch to landscape, waits until you hand the screen back instead of closing it under you. `phone setup` turns phone screen access on by itself when Shizuku is running.
- **Small fixes.** `apk update` works without sudo; Python's shared memory (`/dev/shm`) works; reopening the app after Quit starts Claude at once; Clean reinstall isn't offered while setup is working, and says exactly what it deletes and keeps.

## New in 2.11.2

- **Claude knows how to build an APK here again.** With App Development on, its brief names the build chain (javac, d8, aapt2, zip, apksigner), since there's no Gradle on the phone. 2.11.1's shorter briefs had left it out.

## New in 2.11.1

- **The process guard works.** In 2.11.0 it read the time from a file Android keeps from apps, so ending commands near Android's limit never happened, and the app's log filled with the same error every two seconds. It now uses Android's own clock, and a failure is logged once.
- **Claude runs as many agents in parallel as before.** 2.11.0 told Claude in every session that Android ends processes past about 30, and Claude took that as a reason to run fewer agents at once. Now Claude is told only why the limit exists, while it's on, and works out the rest itself.
- **Shorter briefs.** What the app tells Claude about the phone and its add-ons is now facts only, about half as long, so it takes less of Claude's context. Claude decides how to work; `phone help` lists the phone screen's commands.

## New in 2.11.0

- **Android stops Claude less often.** Android limits the processes apps start to 32, across all apps, and past that it kills the oldest: Remote Control and Claude's sessions. The app now counts its own and, near the limit, ends the newest short-lived commands first, so a command fails and Claude can run it again, rather than a whole session ending. Settings says when it has had to.
- **Or turn Android's limit off.** ⋮ → Settings → Keep Android from stopping Claude. With Shizuku running it's one tap; otherwise, on Android 14 and later, it opens Developer options at "Disable child process restrictions". It's Android's setting, for every app.
- **No battery drain after a kill.** If Android kills a sandbox anyway, what was running in it is cleaned up, instead of carrying on without it, where one could use a whole CPU core until the battery ran out.
- **Remote Control comes back after Android kills it.** If it stops within a minute twice in a row, the app has Claude Code register afresh, instead of asking again and again to reuse a registration Anthropic's servers no longer answer.
- **The notification says when Remote Control has stopped**, why, and when it tries again. Tap it to try at once.
- **The phone screen isn't squeezed at full size.** Expanded, Phone Use's phone screen keeps its shape, a little smaller with black at its sides, instead of being squashed under the bar at the top.
- **Type on the phone screen.** Expanded, tap a text field and your keyboard opens and types into it. The keyboard glyph in the bar at the top opens and closes it too. It's plain typing, without suggestions or swipe typing.

## Good to know

- Phone Use needs a Shizuku app, running. Shizuku-Next starts by itself after a restart with its Start on boot on, once the phone is on Wi-Fi; any other Shizuku must be started again by hand.
- The first time, Android asks whether Airplane Mode Code may install apps (for Shizuku-Next). On a Pixel, Play Protect may ask too: More details, then Install anyway.
- Remote Control needs a Claude plan (Pro, Max, Team or Enterprise) and an internet connection. It does not work with an API key or with the Offline Model. While it runs, the app keeps the phone from sleeping.
- Offline Model needs a phone with Google's AICore: Pixel 9 and later, Galaxy S25 and later, and other recent flagship phones. The phone's model is small: it handles simple tasks, and it can be wrong about facts.
- This is an independent project. It is not affiliated with or endorsed by Anthropic, nor with Shizuku or Shizuku-Next.

Signing certificate SHA-256: `C7:48:D4:6B:3D:4C:23:04:18:A0:87:97:CE:85:0A:A8:C2:D7:8A:C2:1D:54:78:EB:CF:3E:35:D7:1D:FB:07:08`
