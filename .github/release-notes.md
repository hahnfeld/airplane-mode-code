Airplane Mode Code runs Anthropic's own Claude Code CLI on your Android phone, in a small Linux system. You sign in with `/login` and use the Claude plan you already pay for. An add-on keeps it working with no internet, on the phone's own model. The APK is about 6 MB.

## Install

Download **airplane-mode-code-2.11.2.apk** below and open it on the phone. It installs over 2.11.1 and keeps your login and files. On the home screen its name is "Air Mode Code".

## What's new in 2.11.2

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
