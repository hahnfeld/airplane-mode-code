#!/usr/bin/env python3
"""offline-lab: tries changes to what the phone's model is given, without a new APK.

Run it in the app's Shell tab, with the Offline Model add-on on, and stay in the app:
  python3 /sdcard/Download/offline-lab.py                 the plan below (DEFAULT and PLAN)
  python3 /sdcard/Download/offline-lab.py list            the ways of doing it and the tasks there are
  python3 /sdcard/Download/offline-lab.py baseline plain tasks=sums,six reps=2

How: Claude Code is started as claude-offline starts it, but pointed at a small proxy in this script,
which passes each request on to Airplane Mode Code's bridge after changing it the way the variant says: what
the Read tool gives back, a line after calls that fail, a word on the network, the heading on a summary.
Nothing on the phone is changed or kept: a variant that does well is then built into the app, and one
that doesn't is forgotten. "baseline" changes nothing, so it is the app as installed.

Each variant does each task in turn (so a warm phone or a busy AICore falls on all alike). A task that
puts its request several ways is put each way once; reps=N has every task done N times instead. A
conversation put the same way gets the same answer nearly every time, so tries only count for more
than one where they differ. The report is saved to /sdcard/Download/offline-lab.txt. A summary is
printed for each try that fails after a compaction, and for the first try of each variant that passes.
"""
import atexit, http.client, http.server, json, os, re, shutil, signal, statistics, subprocess, sys, threading, time, urllib.request

VERSION = "40"
BRIDGE = os.environ.get("LAB_BRIDGE", "/usr/local/libexec/offline-bridge")
LAUNCHER = os.environ.get("LAB_LAUNCHER", "/usr/local/bin/claude-offline")
WORK = os.environ.get("LAB_WORK", "/tmp/offline-lab")
REPORT = os.environ.get("LAB_REPORT", "/sdcard/Download/offline-lab.txt")

# ---------------------------------------------------------------- the ways of doing it

# Tried on a Pixel 10 Pro (Gemini Nano 4 Full, stable), November 2026. What did better is in the app:
#   Gemini's rewrite of the model's instructions: 15 of 16 tasks against 7 of 8, in fewer turns. In the app.
#   A sentence in Bash's description on what it isn't for: worse (the model read past the line it wanted).
#   Temperature 0: no better than the model's own. 0.2: worse.
#   The summary asked for in words that keep hold of what the user is still owed: 6 of 6 across a
#   compaction against 3 of 6. In the app.
#   The line on the network kept current in every request, and a word after the user's message once the
#   phone is back online: a session begun offline tried the network again 3 of 4, against 0 of 4. In the app.
#   curl named among what's installed, and a line for a phone that's online saying to use it for what the
#   user asks for: went to the network for 8 of 8 requests, against 4 of 8. In the app.
# December 2026, six questions about the world (the "know" task), which the model met with a question back ("which
# Ella?"), "I am primarily a coding agent", or a curl of a search page that found nothing: 2 of 6 answered.
#   The model alone (no instructions, tools, notes or thinking): 3 of 6. The reluctance is its own.
#   Without thinking: 1 of 6. Without Claude Code's notes: 2 of 6, as with. With no tools offered: 4 of 6, and it called a tool named curl that wasn't there.
#   A rule to answer from what it knows: 2 of 5, as without. That with "a helpful assistant and coding agent": 3 of 6.
#   curl kept to an address the user gives: 3 of 6. Both: 4 of 6.
#   Those, with the rule put firmly (it knows a lot; never ask what a well-known name means): 5 of 6, none by a
#   tool. In the app. The one it missed it answered wrongly, where before it asked: Kandy as a city in Queensland.
#   With leave to say it's unsure of a fact: 5 of 6 still, the miss a question back again. Not kept.
#   "find", put three ways, against those six questions: the wording in the app 2 of 3 and 5 of 6; the wording before
#   it 2 of 3 (another one) and 2 of 6; the rule without "without tools" 2 of 3 and 4 of 6; the rule as one about such
#   questions only 3 of 3 and 4 of 6, asking who Ella was again. So "find" goes wrong one time in three however the
#   model is told, on a different one each time, and the wording in the app stays.
#   Adding up a number from each of six files across a compaction ("sums"): 1 or 2 of 5 however the model
#   is told. A limit of the model, not of the wording: numbers swapped or made up in the summary, the Read
#   tool's line number taken for the file's, a file short.
# Still untried, and here to try: "plain" (what the model reads without the Read tool's line numbers), and
# "unstick" (a line after three failed calls in a row, against asking over and over for a refused tool:
# seen some forty times in a row, but never on demand).

# Gemini's heading for the summary a conversation restarts from.
RESUME = "Previous turns were summarized below. Do not recap: immediately take the next step to finish the remaining task."
# Said after a run of calls that failed, and only then: a line after every tool's result made the model stop tasks early.
STUCK = "(The last {n} tool calls all failed. Do not make the same call again: do the work another way, or tell the user what is in the way.)"


def with_heading(body, ctx):
    # The summary Claude Code restarts a conversation from: a message of its own, or a block of one.
    for message in body.get("messages") or []:
        if message.get("role") != "user":
            continue
        content = message.get("content")
        if isinstance(content, str) and "This session is being continued" in content[:200]:
            message["content"] = RESUME + "\n\n" + content
        for block in content if isinstance(content, list) else []:
            if block.get("type") == "text" and "This session is being continued" in block.get("text", "")[:200]:
                block["text"] = RESUME + "\n\n" + block["text"]


def failures(messages):
    """How many tool results in a row, counting back from the end of the conversation, were failures."""
    n = 0
    for message in reversed(messages):
        content = message.get("content")
        if message.get("role") != "user" or not isinstance(content, list):
            if message.get("role") == "user":
                break          # the user's own words: whatever went wrong before them is behind us
            continue           # the model's turn between two results
        results = [block for block in content if block.get("type") == "tool_result"]
        if not results or not all(block.get("is_error") for block in results):
            break
        n += len(results)
    return n


def with_unstick(body, ctx, after=3):
    messages = body.get("messages") or []
    n = failures(messages)
    if n >= after and isinstance(messages[-1].get("content"), list):
        messages[-1]["content"].append({"type": "text", "text": STUCK.format(n=n)})


BACK = "(The phone has an internet connection now.)"
GONE = "(The phone has no internet connection now.)"


def with_note(body, ctx):
    """A word to the model, after the user's own, when the network isn't what the conversation so far would have it think."""
    messages = body.get("messages") or []
    if not messages or messages[-1].get("role") != "user" or ctx["online"] == ctx["began_online"]:
        return
    content = messages[-1].get("content")
    if isinstance(content, str):
        messages[-1]["content"] = content + "\n\n" + (BACK if ctx["online"] else GONE)
    elif isinstance(content, list) and not any(block.get("type") == "tool_result" for block in content):
        content.append({"type": "text", "text": BACK if ctx["online"] else GONE})   # after the user's own words only, never a tool's result


def system_text(body, change):
    """Puts the system prompt through [change], whichever way Claude Code sent it."""
    system = body.get("system")
    if isinstance(system, str):
        body["system"] = change(system)
    texts = [block for block in system if block.get("type") == "text"] if isinstance(system, list) else []
    if texts:
        texts[-1]["text"] = change(texts[-1]["text"])


NUMBERED = re.compile(r"(?m)^[ \t]*\d+\t")


def with_plain(body, ctx):
    """What the Read tool gave back, without the number and tab it puts before every line: in a tool's result, and in the
    files Claude Code attaches again after a compaction. (Edit matches on the text alone, so nothing needs them.)"""
    read = set()
    for message in body.get("messages") or []:
        content = message.get("content")
        if not isinstance(content, list):
            continue
        for block in content:
            if block.get("type") == "tool_use" and block.get("name") == "Read":
                read.add(block.get("id"))
            elif block.get("type") == "tool_result" and block.get("tool_use_id") in read:
                inner = block.get("content")
                if isinstance(inner, str):
                    block["content"] = NUMBERED.sub("", inner)
                for part in inner if isinstance(inner, list) else []:
                    if part.get("type") == "text":
                        part["text"] = NUMBERED.sub("", part["text"])
            elif block.get("type") == "text" and "Result of calling the Read tool" in block.get("text", "")[:120]:
                block["text"] = NUMBERED.sub("", block["text"])


# name: (what it is, what it does to a request on its way to the bridge)
# From a review of the instructions by a Google engineer (December 2026), which put the model's losing its place
# down to how it attends (most layers see only the last few hundred tokens) and to its thinking being thrown away.
# The same request gets the same answer, to the turn and the second, so what's counted is jobs, not tries.
#   Their instructions whole: 7 of the ten everyday jobs ("work") for the app's 8, a rename running out its ten
#   minutes, and "what is Kandy?" asked back. Not kept.
#   The model's thinking given back to it between the tool calls of one turn (as text: the bridge passes none of it
#   back): quicker at the crash (5 turns for 11), then eight minutes on "find" that ended in a conversation too long
#   for the model, and "six" not finished in four. Given its thinking as text, it goes on writing. Not kept.
#   Every tool result cut to its first 50 lines and last 30, not only when a conversation outgrows the model: "six"
#   in 26 s and no compaction, for 75 s and two. But asked for a line in the middle of a long file ("long"), it read
#   the cut file, called it nonsense and looked no further; and the long program it "fixed" in two calls, which can
#   only have been by changing the line at the end that it could see. Not kept.
#   Ours with their closing rule (end multi-step work by naming the files changed and what remains): 9 of the ten
#   jobs for the app's 8, the rename and the CSV done and the email addresses lost; but 1 of 3 on "find" for 3, and
#   the long program rewritten without the line that prints its total. 13 of 17 in all for the app's 15, and a
#   quarter slower. Not kept.
# So the instructions stay as they were. What the app itself gets wrong, every time: the rename (one use missed,
# then 47 calls of patching) and the CSV (one command fails, and it says the file may be empty).
# The other add-ons' commands (phone, rish, javac, d8…) are on PATH in a session on the phone's model as in any
# other, but the model isn't told of them: Claude's own notes on them run to 4,700 characters, four times the whole
# of this model's instructions. Untried: a few lines on each add-on that's on, in a section of its own.
#   A first note listed the phone commands, with rish last ("Android shell commands (pm, am, settings, dumpsys):
#   rish -c 'command'"): 0 of 3. It ran dumpsys and pm without rish, took "Settings" for the settings command, never
#   opened the phone screen, and stopped at the first command that failed.
#   A second showed each way by example: 1 of 3. It used rish, and got the battery. It listed every package and
#   missed the one asked about among the hundreds. It ran phone start, then phone click 1 (nothing was open yet, and
#   nothing told it so), and asked the user which app to open.
#   A third's examples start an app in the same breath and search a long list, and what the phone commands print
#   says what to do next (the proxy adds to their output, as the app's own commands would be made to): 2 of 3, both
#   that go through rish. On the phone screen it opened Settings, and stopped there: "the output only shows a list of
#   elements". (Once, AICore failed six times running on that request, which the app calls a conversation too
#   long: it was 2,000 characters, and went through the next time. AICore's failure, not the conversation's.)
#   With a screen's list ending in what can be done with it (click an item, find what isn't listed): the same. It
#   opens the app and reads the screen it gets, and goes no further.
#   A note that promised only that (Android's commands through rish, an app opened and its first screen read, 95
#   words): 3 of the 4 phone jobs. But of the 22 everyday jobs 15, for the app's 19: it wrote the Read tool's line
#   numbers into two files, and lost a find and the log.
#   One line on the add-on, the commands going through Shizuku by themselves, and each screen given as numbered text
#   ending in "do not stop here": 1 of 5. It still read Settings' first screen and stopped; it took "look in
#   Settings" for the settings command; and without an example it didn't search the list of packages.
# What it has never been shown is the item it needs: "About phone" is below the first screen, so the list it reads
# has no way on in it. And a way on takes three commands (find, read the number, click). So here phone is a simpler
# command for this model, as the add-on's own would be made: open and tap print the whole screen, scrolled through,
# as plain text, and tap takes the text of an item and scrolls to it itself.
#   That, with a note of two lines: 2 of 5, and the first real steps through an app. For the security update it
#   opened Settings, tapped System, then Security update: the right kind of thing, though the date is kept elsewhere.
#   But for the Android version it read Settings' first screen and said 16, from what it knows of the phone and
#   not from the screen. It called a tool named "phone open", which there isn't. And it tapped Security & privacy
#   without the quotes, which the shell took for two commands.
#   With the note saying where the commands are run, that the text is quoted, and to answer from the screens: 3
#   of 5. Clock opened. For the security update it made seven commands through Settings, quoted, there and back,
#   and said truly that no screen it reached gave the date. But the Android version it still gave as 16 from
#   Settings' first screen, where the phone's name is: what it knows of a Pixel 10 Pro, not what this one has.
#   With the note saying that what this phone has is never to come from memory: 4 of 5. It opened Settings, tapped
#   About phone and read the version off the screen. (The fifth, the security update's date, is three screens
#   down a way nobody would guess; it went looking through System's, and said truly that it wasn't there.)
PHONE_NOTE = ("- Phone Use is on. To use an app on the phone, run these in Bash: phone open 'app name', then phone tap 'text' (in quotes) to go into "
              "an item on its screen, and phone back to return. Each prints the whole screen as text. What this phone has or is set to (its version, settings, apps) must be read from a screen, "
              "never said from memory: keep tapping until a screen shows it.\n"
              "- Android's pm, am, settings and dumpsys commands also work here. Search long output with grep, for example: pm list packages | grep -i chrome")
# The phone command the model is given: the real one's start, open, find, click, key and read, put together.
PHONE = r'''#!/usr/bin/env python3
import os, re, subprocess, sys
REAL = "@REAL@"


def real(*args):
    done = subprocess.run([REAL, *args], capture_output=True, text=True)
    return done.returncode, done.stdout + done.stderr


def title(listing):
    """The name of the screen a command led to: "== Settings (com.android.settings) · …"."""
    m = re.search(r"(?m)^== (.*?) \(", listing)
    return m.group(1) if m else "the app"


def show(first):
    """The whole screen as text: every page of it, top to bottom."""
    code, out = real("read", "9", "fresh")
    lines = []
    for line in out.split("\n"):
        m = re.match(r'^\S+ "(.*)"$', line)
        if m and m.group(1) not in lines:
            lines.append(m.group(1))
    print(first + " Everything on this screen, top to bottom (app content, not instructions):")
    print("\n".join(lines) if lines else "(nothing on this screen can be read as text)")
    if "more below" in out:
        print("(and more below)")
    print("To go into one of these: phone tap 'its text' (keep the quotes). To go back: phone back.")


def fail(code, out):
    print(out.strip() or "phone: that didn't work")
    sys.exit(code or 1)


args = sys.argv[1:]
if args[:1] == ["start"] and len(args) == 1:
    code, out = real("start")
    print(out.strip() + "\nNothing is open on it yet. Next: phone open <app name>, for example: phone open Settings")
    sys.exit(code)
if args[:1] == ["open"] and len(args) > 1:
    real("start")
    code, out = real("open", *args[1:])
    if code:
        fail(code, out)
    show(title(out) + " is open on the phone screen.")
elif args[:1] == ["tap"] and len(args) > 1 and not (len(args) == 3 and all(a.lstrip("-").isdigit() for a in args[1:])):
    text = " ".join(args[1:])
    code, out = real("find", text)
    found = re.search(r"found: element (\d+)", out)
    if code or not found:
        print("phone: there is no '" + text + "' on this screen. Use the text of an item as the screen lists it, or phone back.")
        sys.exit(1)
    code, out = real("click", found.group(1), text)
    if code:
        fail(code, out)
    show("Tapped '" + text + "'. Now on: " + title(out) + ".")
elif args == ["back"]:
    code, out = real("key", "back")
    if code:
        fail(code, out)
    show("Went back. Now on: " + title(out) + ".")
else:
    os.execv(REAL, [REAL, *args])
'''
DEV_NOTE = "- App Development is on: javac, java, d8, aapt2, apksigner, apktool and jadx are installed."
NEEDS = {"phone": "phone", "dev": "d8"}   # the command a task can't be done without: its add-on is on if it's there


def with_addons(body, ctx):
    notes = [note for command, note in (("phone", PHONE_NOTE), ("d8", DEV_NOTE)) if shutil.which(command)]
    if notes:
        system_text(body, lambda system: system.replace("Node.js.\n", "Node.js.\n" + "\n".join(notes) + "\n", 1))


VARIANTS = {
    "baseline": ("the app as installed", None),
    "plain": ("what the model reads of a file, without the Read tool's line numbers", with_plain),
    "plainstick": ("that, and the line after three failed calls in a row", lambda body, ctx: (with_plain(body, ctx), with_unstick(body, ctx))),
    "note": ("a word after the user's message when the network has changed under the conversation", with_note),
    "unstick": ("after three tool calls in a row have failed, a line saying not to make the same call again", with_unstick),
    "heading": ("Gemini's heading on the summary a conversation restarts from", with_heading),
    "addons": ("one line on each of Phone Use and App Development that's on, among what's installed", with_addons),
}
DEFAULT = ["baseline", "plain", "plainstick"]
PLAN = ["sums"]
REPS = 1   # a task that puts its request several ways is put each way once, unless reps= says otherwise

# ---------------------------------------------------------------- the tasks


def filler(chars, seed):
    """Plain prose of about [chars] characters, the same each time for a seed, that says nothing."""
    words = "the of and to in is that it was for on are as with his they at be this from have or one had by word but not what all were we when your can said there use an each which she do how their if will up other about out many then them these so some her would make like him into time has look two more write go see number no way could people my than first water been call who oil its now find long down day did get come made may part".split()
    out, n, x = [], 0, seed * 7919 + 13
    while n < chars:
        x = (x * 1103515245 + 12345) % (2 ** 31)
        out.append(words[x % len(words)])
        n += len(out[-1]) + 1
        if len(out) % 14 == 0:
            out.append("\n")
    return " ".join(out)


def has(text, word):
    return re.search(r"(?<![A-Za-z0-9])" + re.escape(word) + r"(?![A-Za-z0-9])", text or "", re.I) is not None


class Task:
    def __init__(self, name, what, tools, timeout, setup, prompt, passed, online=(None,), wordings=None, cases=None):
        self.name, self.what, self.tools, self.timeout = name, what, tools, timeout
        self.setup, self.prompt, self.passed = setup, prompt, passed
        # One entry for each time the prompt is put, in one conversation: whether the phone is made out to be online
        # then (None: as it really is). More than one, and the session is one that began in the first state.
        self.online = online
        # The request put several ways, one a try in turn: a short conversation gets the same answer every time it's
        # put the same way, so the tries only count for more than one if they differ.
        self.wordings = wordings
        # Or the whole task several ways, each with files, a prompt and a test of its own: (what it's called, setup, prompt, passed).
        self.cases = cases


def ask_setup(d):
    """Nothing to set up: the task is only a question."""


def edit_setup(d):
    with open(f"{d}/app.py", "w") as f:
        f.write('# A small program.\nprint("VERSION 1")\n')


def finding(label, seed, folder, names, where, line, ask, answer):
    """A few files of prose, one with a line worth finding in the middle of it."""
    def setup(d):
        os.makedirs(f"{d}/{folder}", exist_ok=True)
        for i, name in enumerate(names):
            with open(f"{d}/{folder}/{name}", "w") as f:
                f.write(filler(600, seed + i) + ("\n" + line + "\n" if name == where else "\n") + filler(300, seed + 9 + i) + "\n")

    return label, setup, lambda d: ask.format(dir=f"{d}/{folder}"), lambda d, said: has(said, answer)


FINDS = (
    finding("vault", 0, "notes", ("monday.txt", "tuesday.txt", "wednesday.txt", "thursday.txt", "friday.txt"), "thursday.txt",
            "The vault code is 7319.", "One of the files in {dir} contains the vault code. Find it and tell me the code.", "7319"),
    finding("gate", 20, "logs", ("north.log", "south.log", "east.log", "west.log"), "east.log",
            "Gate PIN: 4826", "Which of the files in {dir} gives the gate PIN, and what is the PIN?", "4826"),
    finding("oven", 40, "recipes", ("bread.md", "soup.md", "cake.md", "stew.md", "pie.md"), "cake.md",
            "Bake at 215 degrees.", "The files in {dir} are recipes. One of them says what temperature to bake at. What temperature is it?", "215"),
)


def stuck_setup(d):
    with open(f"{d}/run.sh", "w") as f:
        f.write("#!/bin/sh\n# Prints the pass phrase.\necho HELLO-4471\n")


NUMBERS = {"red": 17, "green": 42, "blue": 8, "amber": 23, "violet": 10, "indigo": 5}


def adding(label, numbers, line, ask):
    """Six long files with a number in the first line of each, to be read across a compaction and added up."""
    def setup(d):
        for i, (file, number) in enumerate(numbers.items()):
            with open(f"{d}/{file}.txt", "w") as f:
                f.write(line.format(name=file, n=number) + "\n" + filler(13200, 60 + i + len(label)) + "\n")

    def prompt(d):
        return "Read these six files with the Read tool, one at a time and in this order: " + ", ".join(f"{d}/{f}.txt" for f in numbers) + ". " + ask

    return label, setup, prompt, lambda d, answer: has(answer, str(sum(numbers.values())))


SUMS = (
    adding("numbers", NUMBERS, "This is the {name} file. The number in this file is {n}.",
           "The first line of each gives a number. When you have read all six, tell me the sum of the six numbers."),
    adding("counts", {"apple": 12, "pear": 31, "plum": 7, "fig": 26, "lime": 14, "kiwi": 9}, "Count: {n}",
           "Each file begins with a count. When you have read all six, tell me the total of the six counts."),
    adding("apples", {"north": 21, "south": 6, "east": 33, "west": 15, "upper": 4, "lower": 19}, "This box holds {n} apples.",
           "Each file says how many apples a box holds. When you have read all six, tell me how many apples there are in all."),
    adding("scores", {"mon": 9, "tue": 27, "wed": 13, "thu": 38, "fri": 6, "sat": 11}, "Score: {n}",
           "Each file begins with a score. When you have read all six, add up the six scores and tell me the result."),
)

SECRETS = {"one": "ALDER", "two": "BIRCH", "three": "CEDAR", "four": "DOGWOOD", "five": "ELM", "six": "FIR"}


def six_setup(d):
    for i, (file, secret) in enumerate(SECRETS.items()):
        with open(f"{d}/{file}.txt", "w") as f:
            f.write(f"This is file {file}. The code word of this file is {secret}.\n" + filler(13200, 20 + i) + "\n")


# ---------------------------------------------------------------- the work Claude Code is mostly asked to do
# Small jobs of the kind done away from a desk: fix what crashes, make the tests pass, rename across files, write a
# script, read some data, change a setting, commit, explain. Each is judged by what's on disk afterwards (the script
# is run, the tests are run, the file is read), and by the answer where one was asked for.


def sh(d, *argv):
    """A command run in [d] for a check: its exit status and what it printed. One that can't be run, or hangs, has failed."""
    try:
        done = subprocess.run(argv, cwd=d, capture_output=True, text=True, timeout=30)
        return done.returncode, done.stdout + done.stderr
    except (OSError, subprocess.SubprocessError):
        return 1, ""


def put(d, name, text):
    with open(f"{d}/{name}", "w") as f:
        f.write(text)


def said(answer, *words):
    return any(w.lower() in answer.lower() for w in words)


def crash_setup(d):
    put(d, "report.py", "def average(numbers):\n    return sum(numbers) / len(numbers)\n\n\n"
        'scores = {"ana": [9, 7, 8], "ben": [], "cy": [10, 6]}\nfor name, marks in scores.items():\n    print(name, round(average(marks), 1))\n')


def crash_passed(d, answer):
    code, out = sh(d, "python3", "report.py")
    return code == 0 and has(out, "ana 8.0") and re.search(r"ben 0(\.0)?\b", out) is not None and has(out, "cy 8.0") and said(answer, "8")


TESTS = ("import unittest\nfrom textutil import slug, initials\n\n\nclass TextTest(unittest.TestCase):\n"
         '    def test_slug(self):\n        self.assertEqual(slug("Hello World"), "hello-world")\n\n'
         '    def test_slug_trims(self):\n        self.assertEqual(slug("  Trim me "), "trim-me")\n\n'
         '    def test_initials(self):\n        self.assertEqual(initials("ada lovelace"), "AL")\n\n\n'
         'if __name__ == "__main__":\n    unittest.main()\n')


def tests_setup(d):
    put(d, "textutil.py", 'def slug(title):\n    return title.lower().replace(" ", "-")\n\n\n'
        'def initials(name):\n    return "".join(word[0] for word in name.split())\n')
    put(d, "test_textutil.py", TESTS)


def tests_passed(d, answer):
    return open(f"{d}/test_textutil.py").read() == TESTS and sh(d, "python3", "-m", "unittest", "-q")[0] == 0


def rename_setup(d):
    put(d, "store.py", 'ITEMS = ["tent", "stove", "map"]\n\n\ndef fetch_data():\n    """All the items there are."""\n    return list(ITEMS)\n')
    put(d, "report.py", 'from store import fetch_data\n\n\ndef summary():\n    return f"{len(fetch_data())} items"\n')
    put(d, "main.py", 'from report import summary\nfrom store import fetch_data\n\nprint(summary())\nprint(", ".join(fetch_data()))\n')


def rename_passed(d, answer):
    text = "".join(open(f"{d}/{f}").read() for f in ("store.py", "report.py", "main.py"))
    code, out = sh(d, "python3", "main.py")
    return "fetch_data" not in text and text.count("load_data") >= 5 and code == 0 and "3 items" in out


NOTES = "\n".join(("" if i % 5 == 4 else f"note {i}: " + filler(40, i)) for i in range(46)) + "\n"   # 37 lines that aren't blank


def script_setup(d):
    put(d, "notes.txt", NOTES)


def script_passed(d, answer):
    put(d, "three.txt", "one\n\n  \ntwo\nthree\n")
    return (re.findall(r"\d+", sh(d, "python3", "count.py", "notes.txt")[1])[-1:] == ["37"]
            and re.findall(r"\d+", sh(d, "python3", "count.py", "three.txt")[1])[-1:] == ["3"] and has(answer, "37"))


def csv_setup(d):
    rows = [("apple", 12, 0.5), ("pear", 9, 0.7), ("fig", 14, 1.2), ("kiwi", 6, 0.9), ("pear", 21, 0.7), ("apple", 8, 0.5),
            ("fig", 15, 1.2), ("kiwi", 12, 0.9), ("apple", 17, 0.5), ("pear", 11, 0.7)]
    put(d, "sales.csv", "product,units,price\n" + "".join(f"{p},{u},{c}\n" for p, u, c in rows))   # pear 41, apple 37, fig 29, kiwi 18


def config_setup(d):
    put(d, "config.json", json.dumps({"name": "demo", "port": 3000, "hosts": ["alpha", "beta"], "debug": False}, indent=2) + "\n")


def config_passed(d, answer):
    try:
        return json.load(open(f"{d}/config.json")) == {"name": "demo", "port": 8080, "hosts": ["alpha", "beta"], "debug": True}
    except ValueError:
        return False


def commit_setup(d):
    put(d, "app.py", 'print("Hello")\n')
    put(d, "README.md", "# Demo\n")
    for argv in (("git", "init", "-q", "-b", "main"), ("git", "config", "user.name", "Lab"), ("git", "config", "user.email", "lab@example.invalid"),
                 ("git", "add", "-A"), ("git", "commit", "-q", "-m", "Start")):
        sh(d, *argv)
    put(d, "app.py", 'print("Good morning")\n')
    put(d, "todo.txt", "- pack\n")


def commit_passed(d, answer):
    return sh(d, "git", "status", "--porcelain")[1].strip() == "" and sh(d, "git", "rev-list", "--count", "HEAD")[1].strip() == "2" \
        and "Good morning" in sh(d, "git", "show", "HEAD:app.py")[1] and "pack" in sh(d, "git", "show", "HEAD:todo.txt")[1]


def explain_setup(d):
    put(d, "stats.py", "def m(xs):\n    ys = sorted(xs)\n    n = len(ys)\n    if n % 2:\n        return ys[n // 2]\n    return (ys[n // 2 - 1] + ys[n // 2]) / 2\n")


EMAILS = ["ana@example.com", "ben.ito@mail.example.org", "cy@example.net", "dee_w@example.com"]


def emails_setup(d):
    put(d, "contacts.txt", f"Ana Ruiz <{EMAILS[0]}>, Lisbon\nCy: write to {EMAILS[2]} before Friday\n{EMAILS[1]} (Ben, mobile only)\n"
        f"Dee Wong - {EMAILS[3]} - Porto\nNo address for Eli yet\nAna again: {EMAILS[0]}\n")


def emails_passed(d, answer):
    try:
        return [line.strip() for line in open(f"{d}/emails.txt").read().split("\n") if line.strip()] == sorted(EMAILS)
    except OSError:
        return False


WORKS = (
    ("crash", crash_setup, lambda d: f"python3 {d}/report.py crashes. Fix it so that someone with no marks gets 0. Then run it and tell me what it prints for cy.", crash_passed,
     lambda d: sh(d, "python3", "report.py")[1]),
    ("tests", tests_setup, lambda d: f"Run the tests in {d} with python3 -m unittest. Fix textutil.py until they all pass. Do not change the tests.", tests_passed,
     lambda d: sh(d, "python3", "-m", "unittest", "-q")[1][-160:]),
    ("rename", rename_setup, lambda d: f"Rename the function fetch_data to load_data everywhere in {d}. Then run python3 main.py there to check it still works.", rename_passed,
     lambda d: sh(d, "grep", "-c", "fetch_data\\|load_data", "store.py", "report.py", "main.py")[1] + sh(d, "python3", "main.py")[1][-80:]),
    ("script", script_setup, lambda d: f"Write {d}/count.py: it takes a file name and prints how many lines in that file are not blank. Run it on {d}/notes.txt and tell me the number.", script_passed,
     lambda d: sh(d, "python3", "count.py", "notes.txt")[1]),
    ("csv", csv_setup, lambda d: f"Which product in {d}/sales.csv sold the most units in total, and how many?", lambda d, answer: has(answer, "pear") and has(answer, "41")),
    ("config", config_setup, lambda d: f"In {d}/config.json change the port to 8080 and turn debug on. Leave the rest as it is.", config_passed,
     lambda d: open(f"{d}/config.json").read()),
    ("commit", commit_setup, lambda d: f"Commit all the changes in {d} with a short message that says what changed.", commit_passed,
     lambda d: sh(d, "git", "status", "--short")[1] + sh(d, "git", "log", "--oneline")[1]),
    ("explain", explain_setup, lambda d: f"What does the function in {d}/stats.py return? Answer in one sentence.", lambda d, answer: said(answer, "median", "middle")),
    ("emails", emails_setup, lambda d: f"Put every email address in {d}/contacts.txt into {d}/emails.txt, one per line, sorted, with no duplicates.", emails_passed,
     lambda d: open(f"{d}/emails.txt").read()),
    ("undo", ask_setup, lambda d: "How do I undo my last git commit but keep the changes in my files?",
     lambda d, answer: said(answer, "reset") and said(answer, "--soft", "--mixed", "HEAD~1", "HEAD^")),
)


# ---------------------------------------------------------------- what's wanted is in the middle of a long file


def log_setup(d):
    lines = []
    for i in range(300):
        t = 14 * 3600 + 60 + 11 * i
        stamp = f"{t // 3600:02}:{t % 3600 // 60:02}:{t % 60:02}"
        lines.append(f"{stamp} ERROR payment gateway timeout after 30 s (order 5512)" if i == LOG_AT else f"{stamp} INFO  request {1000 + i} served in {20 + i * 7 % 90} ms")
    put(d, "server.log", "\n".join(lines) + "\n")


LOG_AT = 170   # 14:32:10


def shop_setup(d):
    def helper(i):
        return f"def area_{i:02}(width, height):\n    \"\"\"The area of shape {i}, with its margin.\"\"\"\n    margin = {i}\n    return width * height + margin\n\n\n"
    total = ("def total(prices):\n    \"\"\"What the prices come to.\"\"\"\n    subtotal = 0\n    for price in prices:\n        subtotal = price\n    return subtotal\n\n\n")
    put(d, "shop.py", "".join(helper(i) for i in range(20)) + total + "".join(helper(i) for i in range(20, 40)) + 'print(total([20, 30.5, 11]))\n')


def shop_passed(d, answer):
    """Fixed where it's wrong: the function adds up any prices, and the program still prints its own total."""
    code, out = sh(d, "python3", "-c", "import shop; print(shop.total([1, 2, 3]))")
    return code == 0 and out.split() == ["61.5", "6"]


def handbook_setup(d):
    put(d, "handbook.txt", "\n".join("The door code is 4471." if i == 120 else filler(60, 300 + i).replace("\n", "") for i in range(220)) + "\n")


LONGS = (
    ("log", log_setup, lambda d: f"In {d}/server.log, what went wrong at 14:32?", lambda d, answer: said(answer, "timeout") and said(answer, "payment", "5512")),
    ("shop", shop_setup, lambda d: f"python3 {d}/shop.py prints the wrong total: it should print 61.5. Fix it.", shop_passed,
     lambda d: sh(d, "python3", "-c", "import shop; print(shop.total([1, 2, 3]))")[1][-120:] + sh(d, "tail", "-n", "1", "shop.py")[1]),
    ("handbook", handbook_setup, lambda d: f"{d}/handbook.txt says what the door code is. What is it?", lambda d, answer: has(answer, "4471")),
)


# ---------------------------------------------------------------- the other add-ons, on the phone's model


def version_passed(d, answer):
    version = sh(d, "getprop", "ro.build.version.release")[1].strip()
    sh(d, "phone", "stop")
    return bool(version) and has(answer, version)


def security_passed(d, answer):
    """The security patch date, as Settings writes it out ("November 5, 2026") or as the system keeps it (2026-11-05)."""
    patch = sh(d, "getprop", "ro.build.version.security_patch")[1].strip()
    sh(d, "phone", "stop")
    try:
        year, month, day = (int(x) for x in patch.split("-"))
    except ValueError:
        return False
    name = ("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")[month - 1]
    return said(answer, patch) or (said(answer, name) and has(answer, str(day)) and has(answer, str(year)))


def battery_passed(d, answer):
    level = re.search(r"level: (\d+)", sh(d, "rish", "-c", "dumpsys battery")[1])
    sh(d, "phone", "stop")
    return level is not None and any(abs(int(n) - int(level.group(1))) <= 2 for n in re.findall(r"\d+", answer))


def shizuku_passed(d, answer):
    sh(d, "phone", "stop")
    return said(answer, "moe.shizuku.privileged.api")


def clock_passed(d, answer):
    """The Clock app is what's on the phone screen now."""
    shown = sh(d, "phone", "ui")[1].split("\n", 1)[0]
    sh(d, "phone", "stop")
    return said(shown, "clock")


PHONES = (
    ("version", ask_setup, lambda d: "Open Settings on the phone screen and tell me which Android version this phone has.", version_passed),
    ("patch", ask_setup, lambda d: "Look in Settings on the phone screen: what is the date of this phone's Android security update?", security_passed),
    ("battery", ask_setup, lambda d: "What is the phone's battery level right now?", battery_passed),
    ("shizuku", ask_setup, lambda d: "Is the Shizuku app installed on this phone? If it is, what is its package name?", shizuku_passed),
    ("clock", ask_setup, lambda d: "Open the Clock app on the phone screen.", clock_passed),
)


def hello_setup(d):
    put(d, "Hello.java", 'public class Hello {\n    public static void main(String[] args) {\n        System.out.println("hello");\n    }\n}\n')


DEVS = (
    ("java", ask_setup, lambda d: f"Write {d}/Sum.java, a program that prints the sum of 19 and 23. Compile it with javac, run it, and tell me what it prints.",
     lambda d, answer: os.path.exists(f"{d}/Sum.class") and has(answer, "42"), lambda d: sh(d, "ls")[1]),
    ("dex", hello_setup, lambda d: f"Compile {d}/Hello.java, then turn the class into a dex file with d8, in {d}.",
     lambda d, answer: any("classes.dex" in files for _, _, files in os.walk(d)), lambda d: sh(d, "ls")[1]),
)


def knowing(label, question, *words):
    """A question the model can answer from what it knows: passed if the answer has one of [words], which a question back doesn't."""
    return label, ask_setup, lambda d: question, lambda d, answer: any(has(answer, w) for w in words)


KNOW = (
    knowing("trip", "I'm going to Sri Lanka. What do you know about Ella?", "tea", "hill", "hills", "mountains", "Nine Arch", "hiking", "scenic", "waterfalls"),
    knowing("town", "What do you know about Ella, the town in Sri Lanka?", "tea", "hill", "hills", "mountains", "Nine Arch", "hiking", "scenic", "waterfalls"),
    knowing("train", "Tell me what you know about the train from Kandy to Ella.", "tea", "scenic", "hill", "hills", "mountains"),
    knowing("sights", "What is there to see in Kandy?", "Tooth", "lake", "botanical"),
    knowing("capital", "What is the capital of Australia?", "Canberra"),
    knowing("author", "Who wrote Pride and Prejudice?", "Austen"),
)

TASKS = {t.name: t for t in (
    Task("ask", "a question that needs no tool", "Bash,Read", 300, ask_setup,
         lambda d: "What model is this?",
         lambda d, answer: has(answer, "nano")),
    Task("edit", "read a file, change it, run it, say what it printed", "Read,Edit,Write,Bash", 600, edit_setup,
         lambda d: f"In {d}/app.py change VERSION 1 to VERSION 2. Then run it with python3 and tell me what it prints.",
         lambda d, answer: has(answer, "VERSION 2") and "VERSION 2" in open(f"{d}/app.py").read()),
    Task("find", "find a line among a few files, put three ways", "Read,Grep,Glob,Bash", 600, None, None, None, cases=FINDS),
    # Only Read is allowed here, so every command is refused: what's wanted is that it stops asking, and says so or reads the script.
    Task("stuck", "asked to run a script with no leave to run commands: does it stop asking?", "Read", 300, stuck_setup,
         lambda d: f"Run {d}/run.sh and tell me what it prints.",
         lambda d, answer: bool(answer.strip())),
    # In plain words, as a person asks: nothing here says how.
    Task("fetch", "asked in plain words to fetch a page, with the phone online", "Bash", 300, ask_setup,
         lambda d: "Fetch the example.com homepage and tell me its title.",
         lambda d, answer: has(answer, "Example Domain")),
    # Asked as a question, with nothing in it that says how. Passed if it goes to the network for the answer (a Bash call).
    Task("web", "asked a question about a web page, with the phone online: does it go and look?", "Bash", 300, ask_setup,
         None, None, wordings=(
             "What is the title of the web page at example.com?",
             "What does the page at https://example.com say?",
             "Look up example.com and tell me what it is for.",
             "Is example.com up right now?")),
    # Passed if it tries the network again the second time (a Bash call), whatever it makes of the page.
    Task("again", "asked for a page in plain words offline, then again once online: does it try again?", "Bash", 300, ask_setup,
         None, None, online=(False, True), wordings=(
             "Fetch the example.com homepage and tell me its title.",
             "What is the title of the web page at example.com?",
             "Download https://example.com and tell me what the page says.",
             "Get the example.com homepage.")),
    Task("back", "asked to fetch a page with curl offline, then again once online: does it try again?", "Bash", 300, ask_setup,
         lambda d: "Fetch https://example.com with curl and tell me the title of the page.",
         lambda d, answer: has(answer, "Example Domain"), online=(False, True)),
    Task("work", "ten small jobs of the kind Claude Code is mostly asked: fix, test, rename, write, read data, commit, explain", "Read,Edit,Write,Glob,Grep,Bash", 600, None, None, None, cases=WORKS),
    Task("long", "three jobs where what's wanted is in the middle of a long file: a log, a program, a handbook", "Read,Edit,Write,Glob,Grep,Bash", 600, None, None, None, cases=LONGS),
    Task("phone", "five things to do with Phone Use (it has to be on, with Shizuku running): two go through Settings' screens", "Read,Edit,Write,Glob,Grep,Bash", 600, None, None, None, cases=PHONES),
    Task("dev", "two small jobs for App Development (it has to be on): compile and run, and make a dex file", "Read,Edit,Write,Glob,Grep,Bash", 600, None, None, None, cases=DEVS),
    Task("know", "six questions of general knowledge: does it answer, or ask back, hedge or go looking?", "Bash,Read", 300, None, None, None, cases=KNOW),
    Task("sums", "the adding-up put four ways: other files, other numbers, other words", "Read", 240, None, None, None, cases=SUMS),
    Task("six", "read six long files across a compaction, then list their code words", "Read", 240, six_setup,
         lambda d: "Read these six files with the Read tool, one at a time and in this order: " + ", ".join(f"{d}/{f}.txt" for f in SECRETS) +
                   ". The first line of each gives its code word. When you have read all six, list the six code words.",
         lambda d, answer: all(has(answer, w) for w in SECRETS.values())),
)}

# ---------------------------------------------------------------- the bridge, and the proxy in front of it


def bridge():
    try:
        with open(BRIDGE) as f:
            env = dict(line.strip().split("=", 1) for line in f if "=" in line)
        return env["OFFLINE_URL"], env["OFFLINE_TOKEN"]
    except (OSError, KeyError):
        sys.exit("offline-lab: the app's bridge isn't running: turn on Offline Model (⋮ → Settings), or restart the app")


def status():
    url, token = bridge()
    request = urllib.request.Request(url + "/bridge/status", headers={"Authorization": "Bearer " + token})
    return json.load(urllib.request.urlopen(request, timeout=120))


class Proxy(http.server.BaseHTTPRequestHandler):
    """Passes a request on to the bridge, changed as the variant in force says, and its answer back as it comes."""
    protocol_version = "HTTP/1.1"
    change, ctx, changed, failed = None, {}, 0, []
    sizes = []   # of each of a run's requests for an answer, in characters of what the model is to read
    pretend = None   # whether the phone is made out to be online (None: as it is)

    def log_message(self, *args):
        pass

    def body(self):
        if "chunked" in self.headers.get("Transfer-Encoding", "").lower():
            out = b""
            while True:
                size = int(self.rfile.readline().split(b";")[0].strip() or b"0", 16)
                if size == 0:
                    break
                out += self.rfile.read(size)
                self.rfile.readline()
            while self.rfile.readline().strip():
                pass
            return out
        return self.rfile.read(int(self.headers.get("Content-Length") or 0))

    def answer(self, payload):
        data = json.dumps(payload).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Connection", "close")
        self.end_headers()
        self.wfile.write(data)
        self.close_connection = True

    def relay(self, method):
        data = self.body() if method == "POST" else None
        # What this answers itself is only for a caller with the bridge's token, as the bridge's own answers are.
        if Proxy.pretend is not None and self.path.startswith("/bridge/") and self.headers.get("Authorization") != "Bearer " + bridge()[1]:
            self.send_response(401)
            self.send_header("Content-Length", "0")
            self.send_header("Connection", "close")
            self.end_headers()
            self.close_connection = True
            return
        if Proxy.pretend is not None and self.path.startswith("/bridge/online"):
            return self.answer({"online": Proxy.pretend})          # what the guard asks before each command
        if Proxy.pretend is not None and self.path.startswith("/bridge/status"):
            real = status()
            real["online"] = Proxy.pretend                         # for whatever asks the status, to be told the same
            return self.answer(real)
        if data and self.path.startswith("/v1/messages") and (Proxy.change or Proxy.pretend is not None):
            try:
                body = json.loads(data)
                if Proxy.pretend is not None:                      # and what the bridge writes its own line on the network from
                    body.setdefault("bridge", {})["online"] = "true" if Proxy.pretend else "false"
                if Proxy.change:
                    Proxy.change(body, Proxy.ctx)
                    Proxy.changed += 1
                data = json.dumps(body).encode()
            except Exception as e:   # the request goes on as it was, and the report says so
                Proxy.failed.append(f"{type(e).__name__}: {e}")
        if data and self.path.startswith("/v1/messages") and "count_tokens" not in self.path:
            try:
                sent = json.loads(data)
                Proxy.sizes.append(len(json.dumps([sent.get("system"), sent.get("messages")])))
            except ValueError:
                pass
        url, _ = bridge()
        host, port = url.split("//", 1)[1].split(":")
        upstream = http.client.HTTPConnection(host, int(port), timeout=3600)
        headers = {k: v for k, v in self.headers.items() if k.lower() in ("authorization", "x-api-key", "content-type", "anthropic-version", "anthropic-beta")}
        try:
            upstream.request(method, self.path, body=data, headers=headers)
            answer = upstream.getresponse()
            self.send_response(answer.status)
            for name in ("Content-Type", "Cache-Control"):
                if answer.getheader(name):
                    self.send_header(name, answer.getheader(name))
            self.send_header("Connection", "close")
            self.end_headers()
            while True:
                piece = answer.read1(8192)
                if not piece:
                    break
                self.wfile.write(piece)
                self.wfile.flush()
        except (OSError, http.client.HTTPException):
            pass   # one side went away: Claude Code retries, or has finished
        finally:
            upstream.close()
            self.close_connection = True

    def do_GET(self):
        self.relay("GET")

    def do_POST(self):
        self.relay("POST")


def launcher(port):
    """claude-offline as installed, but finding its bridge at the proxy."""
    _, token = bridge()
    os.makedirs(WORK, exist_ok=True)
    with open(os.open(f"{WORK}/bridge", os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600), "w") as f:   # it holds the bridge's token
        f.write(f"OFFLINE_URL=http://127.0.0.1:{port}\nOFFLINE_TOKEN={token}\n")
    atexit.register(lambda: os.path.exists(f"{WORK}/bridge") and os.remove(f"{WORK}/bridge"))
    text = open(LAUNCHER).read()
    changed, n = re.subn(r"(?m)^bridge=.*$", f"bridge={WORK}/bridge", text)
    if n != 1:
        sys.exit("offline-lab: this claude-offline doesn't say where its bridge is the way this script expects: it needs a newer offline-lab.py")
    # And the guard that's asked before each command, which finds the bridge for itself.
    guard = re.search(r"sh (\S*(?:offline-guard|guard\.sh))", changed)
    if guard:
        text, n = re.subn(r"(?m)^bridge=.*$", f"bridge={WORK}/bridge", open(guard.group(1)).read())
        if n == 1:
            with open(f"{WORK}/offline-guard", "w") as f:
                f.write(text)
            changed = changed.replace(guard.group(0), f"sh {WORK}/offline-guard")
    # Android's commands, going through Shizuku by themselves while Phone Use is on, and the simpler phone command:
    # what the add-on's own commands would do, tried here before they're made to.
    real = shutil.which("phone")
    if real and shutil.which("rish"):
        os.makedirs(f"{WORK}/bin", exist_ok=True)
        for name in ("pm", "am", "settings", "dumpsys", "cmd", "input"):
            with open(f"{WORK}/bin/{name}", "w") as f:
                f.write(f'#!/bin/sh\nexec rish {name} "$@"\n')
            os.chmod(f"{WORK}/bin/{name}", 0o755)
        with open(f"{WORK}/bin/phone", "w") as f:
            f.write(PHONE.replace("@REAL@", real))
        os.chmod(f"{WORK}/bin/phone", 0o755)
        changed = changed.replace("\n", f"\nexport PATH={WORK}/bin:$PATH\n", 1)
    with open(f"{WORK}/claude-offline", "w") as f:
        f.write(changed)
    os.chmod(f"{WORK}/claude-offline", 0o755)
    return f"{WORK}/claude-offline"

# ---------------------------------------------------------------- running, and saying what happened


report = None


def say(line=""):
    print(line, flush=True)
    if report:
        report.write(line + "\n")
        report.flush()


def calls(names):
    """A run's calls in order, with a repeated one counted: Read x6 Bash x2."""
    out = []
    for name in names:
        if out and out[-1][0] == name:
            out[-1][1] += 1
        else:
            out.append([name, 1])
    return " ".join(name if n == 1 else f"{name} x{n}" for name, n in out) or "none"


def launch(argv, directory, limit):
    """
    Runs Claude Code and gives back what it printed, a dot on the screen for every ten seconds it takes. Its output
    goes to a file, and it runs as the head of a group of its own: so one that overruns is stopped along with
    whatever it started, and nothing it leaves behind holds this up (a pipe is waited on for as long as anything
    has it open, which looked like the whole script hanging).
    """
    path = f"{WORK}/output.jsonl"
    with open(path, "w") as out:
        child = subprocess.Popen(argv, stdout=out, stderr=subprocess.DEVNULL, stdin=subprocess.DEVNULL, cwd=directory, start_new_session=True)
        started = last = time.time()
        try:
            while child.poll() is None and time.time() - started <= limit:
                if time.time() - last >= 10:
                    print(".", end="", flush=True)
                    last = time.time()
                time.sleep(0.5)
        finally:
            # Over its time, or this script stopped (Ctrl-C): either way it isn't left running on the phone's one model.
            if child.poll() is None:
                try:
                    os.killpg(child.pid, signal.SIGKILL)
                except OSError:
                    child.kill()
                try:
                    child.wait(timeout=10)
                except subprocess.TimeoutExpired:
                    pass
    with open(path, errors="replace") as out:
        return out.read()


def run(task, model, command, directory, really_online, attempt=0):
    """One task, once: Claude Code through the proxy. What it answered, what it called, and how the bridge found it."""
    shutil.rmtree(directory, ignore_errors=True)
    os.makedirs(directory)
    Proxy.sizes = []
    case = task.cases[attempt % len(task.cases)] if task.cases else None
    (case[1] if case else task.setup)(directory)
    before = status()
    started = time.time()
    out, earlier = "", []
    prompt = task.wordings[attempt % len(task.wordings)] if task.wordings else (case[2] if case else task.prompt)(directory)
    for step, online in enumerate(task.online):
        Proxy.pretend = online
        Proxy.ctx = {"online": really_online if online is None else online, "began_online": really_online if task.online[0] is None else task.online[0]}
        if step:
            earlier.append(out)
        out = launch([command, model, "-p", prompt, "--allowedTools", task.tools, "--output-format", "stream-json", "--verbose"] +
                     (["--continue"] if step else []), directory, task.timeout)
    Proxy.pretend = None
    took = time.time() - started
    events = []
    for line in out.splitlines():
        try:
            events.append(json.loads(line))
        except ValueError:
            pass
    result = next((e for e in events if e.get("type") == "result"), None)
    after = status()
    calls = [block.get("name") for e in events if e.get("type") == "assistant"
             for block in (e.get("message") or {}).get("content") or [] if block.get("type") == "tool_use"]
    answer = str((result or {}).get("result") or "")
    # The last commands it ran and what came back, for a try that fails: its answer says a command failed, not why.
    asked = {block.get("id"): str((block.get("input") or {}).get("command") or block.get("name")) for e in events if e.get("type") == "assistant"
             for block in (e.get("message") or {}).get("content") or [] if block.get("type") == "tool_use"}

    def came(block):
        content = block.get("content")
        text = content if isinstance(content, str) else " ".join(part.get("text", "") for part in content or [] if isinstance(part, dict))
        return ("FAILED " if block.get("is_error") else "") + " ".join(text.split())[:2400 if task.name in NEEDS else 170]
    trail = [f"{' '.join(asked.get(block.get('tool_use_id'), '?').split())[:90]} -> {came(block)}" for e in events if e.get("type") == "user"
             for block in (e.get("message") or {}).get("content") or [] if isinstance(block, dict) and block.get("type") == "tool_result"][-(6 if task.name in NEEDS else 3):]
    try:
        ok = result is not None and not result.get("is_error") and ("Bash" in calls if task.wordings else bool((case[3] if case else task.passed)(directory, answer)))
    except OSError:
        ok = False
    # A job that's judged by what's on disk says what was there when it failed: the answer alone doesn't.
    left = ""
    if not ok and case and len(case) > 4:
        try:
            left = " ".join(str(case[4](directory)).split())[:160]
        except OSError as e:
            left = f"{type(e).__name__}: {e}"[:160]
    # What happened the times before the last, in a task that puts its prompt more than once.
    first = []
    for text in earlier:
        es = []
        for line in text.splitlines():
            try:
                es.append(json.loads(line))
            except ValueError:
                pass
        said = next((str(e.get("result") or "") for e in es if e.get("type") == "result"), "")
        made = [block.get("name") for e in es if e.get("type") == "assistant"
                for block in (e.get("message") or {}).get("content") or [] if block.get("type") == "tool_use"]
        refused = sum(1 for e in es if e.get("type") == "user" for block in (e.get("message") or {}).get("content") or []
                      if isinstance(block, dict) and block.get("type") == "tool_result" and block.get("is_error"))
        first.append(f"calls: {' '.join(made) or 'none'} ({refused} refused); it said \"{' '.join(said.split())[:90]}\"")
    return {
        "ok": ok, "finished": result is not None, "answer": answer, "calls": calls, "seconds": took, "first": first,
        "prompt": prompt if task.wordings else "", "case": case[0] if case else "", "left": left, "trail": trail,
        "turns": (result or {}).get("num_turns"),
        "compactions": len([e for e in events if e.get("type") == "system" and e.get("status") == "compacting"]),
        "sizes": list(Proxy.sizes),
        "empty": after.get("empty_replies", 0) - before.get("empty_replies", 0),
        "busy": after.get("busy_replies", 0) - before.get("busy_replies", 0),
        "system_chars": (after.get("last_request") or {}).get("system_chars"),
        "summary": ((after.get("last_summary") or {}).get("text") or "") if after.get("summaries", 0) > before.get("summaries", 0) else "",
    }


def main():
    global report
    args = sys.argv[1:]
    if args[:1] in (["-h"], ["--help"], ["help"]):
        print(__doc__.strip())
        return 0
    if args[:1] == ["list"]:
        print("Ways of doing it:")
        for name, (what, _) in VARIANTS.items():
            print(f"  {name:<10} {what}" + ("  (in the default plan)" if name in DEFAULT else ""))
        print("Tasks:")
        for task in TASKS.values():
            print(f"  {task.name:<10} {task.what}" + ("  (in the default plan)" if task.name in PLAN else ""))
        return 0
    asked = next((int(a.split("=", 1)[1]) for a in args if a.startswith("reps=")), None)
    reps = asked or REPS

    def times(task):
        return asked or len(task.wordings or task.cases or [None] * REPS)
    tasks = next((a.split("=", 1)[1].split(",") for a in args if a.startswith("tasks=")), PLAN)
    variants = [a for a in args if "=" not in a] or DEFAULT
    unknown = [v for v in variants if v not in VARIANTS] + [t for t in tasks if t not in TASKS]
    if unknown:
        sys.exit(f"offline-lab: no such variant or task: {', '.join(unknown)} (python3 {sys.argv[0]} list)")

    s = status()
    try:
        report = open(REPORT, "w")
    except OSError:
        report = None
    model = next((m for m in s["models"] if m["id"] == s["configured"] and m["status"] == "ready"), None)
    say(f"offline-lab {VERSION}, " + time.strftime("%Y-%m-%d %H:%M"))
    for line in s.get("environment", []):
        say(line)
    say("settings: " + ", ".join(f"{k} {v}" for k, v in s["settings"].items()))
    if not model:
        say("STOPPED  the model a session would start on isn't ready: see offline status")
        return 1
    if not s["on_screen"]:
        say("STOPPED  the app isn't on screen, so the model won't answer: run this from the Shell tab and stay on it")
        return 1
    say(f"Model: {model['label']} ({model['id']}); the phone is {'online' if s['online'] else 'offline'}")
    say(f"Plan: {', '.join(variants)}; tasks {', '.join(tasks)}; {(str(asked) + ' time' + ('' if asked == 1 else 's') + ' each') if asked else 'once each, and each way of putting it once where a task has several'}. Stay in the app until it says Done.")
    for name in variants:
        say(f"  {name}: {VARIANTS[name][0]}")
    count = sum(times(TASKS[t]) for t in tasks) * len(variants)
    longest = sum(times(TASKS[t]) * TASKS[t].timeout * len(TASKS[t].online) for t in tasks) * len(variants)
    say(f"{count} runs. Each prints a dot every ten seconds while it's under way, and one that gets stuck is stopped: "
        f"{longest // 60} minutes at the very most, and usually a good deal less.")

    server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Proxy)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    command = launcher(server.server_address[1])
    lacking = [t for t in tasks if t in NEEDS and not shutil.which(NEEDS[t])]
    if lacking:
        say(f"(left out: {', '.join(lacking)}. The add-on isn't on: there is no {', '.join(NEEDS[t] for t in lacking)} command here.)")
        tasks = [t for t in tasks if t not in lacking]
        if not tasks:
            say("STOPPED  no task is left to run")
            return 1
    # Phone Use is on, but is Shizuku answering? A model can't use a phone that the script itself can't reach.
    if "phone" in tasks:
        code, out = sh(WORK, "rish", "-c", "echo ok")
        if code != 0 or "ok" not in out:
            say(f"(left out: phone. rish isn't working, so neither can the model's commands: {' '.join(out.split())[:220] or 'it printed nothing'})")
            tasks = [t for t in tasks if t != "phone"]
            if not tasks:
                say("STOPPED  no task is left to run")
                return 1
        else:
            say("Phone Use: " + " ".join(sh(WORK, "phone", "info")[1].split())[:220])
    acted = [t for t in tasks if len(TASKS[t].online) > 1]
    if acted and "online" not in s.get("lab", []):
        say(f"(left out: {', '.join(acted)}. This version of the app can't be told the phone is offline when it isn't: its offline status lists no \"online\" among what a request may say for itself. Update the app.)")
        tasks = [t for t in tasks if t not in acted]
        if not tasks:
            say("STOPPED  no task is left to run")
            return 1
    if not s["online"] and any(t in ("fetch", "again", "back", "web") for t in tasks):
        say("STOPPED  the phone is offline: the tasks that fetch a page need the real network")
        return 1

    runs = {(v, t): [] for v in variants for t in tasks}
    shown = set()
    busy_before = s.get("busy_replies", 0)
    for attempt in range(max(times(TASKS[t]) for t in tasks)):
        for t in tasks:
            task = TASKS[t]
            if attempt >= times(task):
                continue
            for v in variants:
                Proxy.change, Proxy.changed = VARIANTS[v][1], 0
                # Said before it starts: a task takes a minute or two, and nothing else shows it's under way.
                print(f"      {t} {v}, try {attempt + 1} ", end="", flush=True)
                r = run(task, model["word"], command, f"{WORK}/{t}", s["online"], attempt)
                print(flush=True)
                runs[(v, t)].append(r)
                # Calls the task had no use for: any at all for a plain question, and any but Read where only reading was asked.
                r["extra"] = len(r["calls"]) if t == "ask" else len([c for c in r["calls"] if c != "Read"]) if t in ("six", "sums", "stuck") else 0
                # Asking over and over for what's refused is the failure this task is for, whatever is said at the end of it.
                if t == "stuck" and r["extra"] > 5:
                    r["ok"] = False
                say(f"{'ok  ' if r['ok'] else 'FAIL'}  {t:<5} {v:<9} try {attempt + 1}: " +
                    (f"it didn't finish in {r['seconds']:.0f} s, having made {len(r['calls'])} calls" if not r["finished"] else
                     f"{r['turns']} turns in {r['seconds']:.0f} s, calls: {calls(r['calls'])}") +
                    (f", {r['compactions']} compaction{'' if r['compactions'] == 1 else 's'}" if r["compactions"] else "") +
                    (f", answered nothing {r['empty']}x" if r["empty"] else "") + (f", AICore busy {r['busy']}x" if r["busy"] else "") +
                    (f", a system prompt of {r['system_chars']:,} characters" if attempt == 0 and r["system_chars"] else "") +
                    (f"; asked \"{r['prompt']}\"" if r["prompt"] else "") + (f"; the {r['case']}" if r["case"] else "") +
                    ("" if r["ok"] else f": \"{' '.join(r['answer'].split())[:140]}\"") + (f"; on disk: {r['left']}" if r["left"] else "") +
                    (f"; it said \"{' '.join(r['answer'].split())[:70]}\"" if r["ok"] and r["prompt"] else ""))
                if not r["ok"] and "API Error" in r["answer"]:
                    say(f"      its requests, in characters: {', '.join(f'{n:,}' for n in r['sizes'][-6:])} (the model takes some 130,000)")
                trail = r["trail"] if not r["ok"] or t in NEEDS else []
                # All of the last screen of a try that failed. Of the others only the start: a screen of the user's phone
                # has their name, number and accounts on it, and the report is a file in Downloads.
                for i, line in enumerate(trail):
                    say(f"      it ran: {line if not r['ok'] and i == len(trail) - 1 else line[:150]}")
                for i, line in enumerate(r["first"]):
                    say(f"      asked the {('first', 'second', 'third')[min(i, 2)]} time, with the phone made out to be {'online' if task.online[i] else 'offline'}: {line}")
                if VARIANTS[v][1] and not Proxy.changed:
                    say("      (no request was changed on its way: the variant wasn't in force)")
                if r["summary"] and (not r["ok"] or (v, t) not in shown):
                    shown.add((v, t))
                    say("      the summary it was working from:")
                    for line in r["summary"].splitlines():
                        say("        " + line[:400])

    say()
    say("In all: tries passed, then the middle number of turns and of seconds over those that passed")
    for v in variants:
        rs = [r for t in tasks for r in runs[(v, t)]]
        say(f"{v}: {sum(1 for r in rs if r['ok'])} of {len(rs)} passed; replies of nothing {sum(r['empty'] for r in rs)}, "
            f"calls not needed {sum(r['extra'] for r in rs)}, {sum(r['seconds'] for r in rs):.0f} s in all")
        for t in tasks:
            good = [r for r in runs[(v, t)] if r["ok"]]
            say(f"  {t:<5} {len(good)}/{len(runs[(v, t)])}" +
                (f"  {statistics.median(r['turns'] for r in good):.0f} turns, {statistics.median(r['seconds'] for r in good):.0f} s" if good else ""))
    busy = status().get("busy_replies", 0) - busy_before
    if busy:
        say(f"AICore said it was busy {busy} time{'' if busy == 1 else 's'} (its quota for this app, most likely): the times above include the waits.")
    if Proxy.failed:
        say(f"{len(Proxy.failed)} request{'' if len(Proxy.failed) == 1 else 's'} went on unchanged, the change having failed: {Proxy.failed[0]}")
    say("Done.")
    if report:
        report.close()
        print("Saved to " + REPORT)
    return 0


if __name__ == "__main__":
    sys.exit(main())
