Airplane Mode Code runs Anthropic's own Claude Code CLI on your Android phone, in a small Linux system. You sign in with `/login` and use the Claude plan you already pay for. An add-on keeps it working with no internet, on the phone's own model. The APK is about 6 MB.

## Install

Download **airplane-mode-code-2.8.0.apk** below and open it on the phone. It installs over 2.7.0 and keeps your login and files. On the home screen its name is "Air Mode Code".

## What's new in 2.8.0

- **Phone Use works with the phone's own model.** With the Phone Use and Offline Model add-ons both on, the phone's model can now use the phone too. Say the word "phone" in what you ask: "what is the phone's battery level?", or "open Settings on the phone and tell me the Android version". It can run Android's commands, open an app, and go through its screens.
- **It manages short errands, not long ones.** Reading something two screens into an app works. A long chain of steps does not, yet.
- **Java, with App Development on.** The phone's model can write, compile and run a small Java program. It does not manage to build a whole app.
- **A truer message when the phone's model fails.** Before, a failure inside Android's AICore could be reported as "the conversation is too long". Now the app says what happened, and that you can send your message again.

Nothing changes for Claude itself: with internet, Phone Use works as it did.

## Good to know

- Offline Model needs a phone with Google's AICore: Pixel 9 and later, Galaxy S25 and later, and other recent flagship phones. It was tested on a Pixel 10 Pro. The phone's model is small: it handles simple tasks, and it can be wrong about facts.
- Phone Use needs the Shizuku app, running. Shizuku must be started again after each restart of the phone.
- This is an independent project. It is not affiliated with or endorsed by Anthropic.

Signing certificate SHA-256: `C7:48:D4:6B:3D:4C:23:04:18:A0:87:97:CE:85:0A:A8:C2:D7:8A:C2:1D:54:78:EB:CF:3E:35:D7:1D:FB:07:08`
