#!/usr/bin/env python3
"""cinder-lab: tries changes to what the phone's model is given, without a new APK.

Run it in Cinder Lite's Shell tab, with the Offline Model module on, and stay on Cinder Lite:
  python3 /sdcard/Download/cinder-lab.py                 the plan below (DEFAULT and PLAN), REPS times each
  python3 /sdcard/Download/cinder-lab.py list            the ways of doing it and the tasks there are
  python3 /sdcard/Download/cinder-lab.py baseline plain tasks=sums,six

How: Claude Code is started as claude-offline starts it, but pointed at a small proxy in this script,
which passes each request on to Cinder Lite's bridge after changing it the way the variant says (the
system prompt, a tool's description, the message after a compaction, the temperature, and the words
the bridge asks for a summary in). Nothing on the
phone is changed or kept: a variant that does well is then built into the app, and one that doesn't
is forgotten. "baseline" changes nothing, so it is the app as installed.

Each variant does each task REPS times, in turn (so a warm phone or a busy AICore falls on all alike).
The report is saved to /sdcard/Download/cinder-lab.txt. A summary is printed for each try that fails
after a compaction, and for the first try of each variant that passes, to see what the wording does.
"""
import http.client, http.server, json, os, re, shutil, signal, statistics, subprocess, sys, threading, time, urllib.request

VERSION = "12"
BRIDGE = os.environ.get("LAB_BRIDGE", "/usr/local/libexec/offline-bridge")
LAUNCHER = os.environ.get("LAB_LAUNCHER", "/usr/local/bin/claude-offline")
WORK = os.environ.get("LAB_WORK", "/tmp/cinder-lab")
REPORT = os.environ.get("LAB_REPORT", "/sdcard/Download/cinder-lab.txt")

# ---------------------------------------------------------------- the ways of doing it

# Tried so far, on a Pixel 10 Pro (Gemini Nano 4 Full), and built into the app where it did better:
#   Gemini's rewrite of the system prompt: 15 of 16 tasks against 7 of 8, in fewer turns (in the app from build 41).
#   A sentence in Bash's description on what it isn't for: the model twice read past the line it was looking for.
#   Temperature 0: no better than the model's own. 0.2: worse.
#   The summary asked for in words that keep hold of what the user is still owed: 6 of 6 tasks across a compaction
#   against 3 of 6 (in the app from build 42).
#   A line after three failed calls in a row, against asking over and over for a tool that's refused: never said,
#   in twelve runs the model didn't fail three in a row. Untried, and left here ("unstick").
#   A session that began offline, once the phone was back online: it went on saying it had no connection, and
#   didn't try again, three times of three. With the system prompt's line on the network kept current it tried
#   again three of three (the app writes that line into every request from build 43); a word after the user's
#   message as well made no difference. The "back" task plays it out without airplane mode: the proxy answers
#   for the app that the phone is offline, then that it's online.
#   Asked in plain words to fetch a page, online from the start: it fetched it nine times of nine, however told.
#   The same after a spell offline: not at all as installed (0 of 3), every time with curl named among what's
#   installed (3 of 3), and not at all with that and a line saying what curl is for (0 of 3). Which says less than
#   it seems to: the three tries of each were the same word for word. With a short conversation the model answers
#   the same thing every time, so three tries are one, and a change of a few words tips it either way.
#   Put four ways, once each: tried again once back online 0 of 4 as installed, 1 of 4 with curl named, and 3 of 4
#   with a word after the user's message that the phone has a connection now (which the app says itself from
#   build 44). The fourth, "What is the title of the web page at example.com?", it wouldn't try however it was
#   told, online or off: "I do not have the capability to browse the internet."
#   Asked about a web page as a question, and the offline-then-online four again, eight requests in all: gone to
#   the network for 4 of 8 as installed, 6 of 8 with curl named among what's installed, and 8 of 8 with that and
#   a line for a phone that's online saying to use curl for what the user asks for (in the app from build 45).
#   The adding-up put five ways, as the app is (build 45) and with build 44's instructions: 1 of 5 and 2 of 5.
#   So it wasn't build 45: carrying numbers across a compaction and adding them up is something this model does
#   badly whatever it's told, and the nine passes before were one case, the same every time. What went wrong, in
#   ten runs: a file's number taken to be 1, the number the Read tool gives its first line (three times); numbers
#   swapped or made up in the summary (twice); a file short (twice); and, refused Bash to do the sum with, asking
#   for it again some forty times until stopped (twice).
# What this one is for: the two of those with a cause that can be got at. "plain" gives the model what it reads
# without the Read tool's line numbers, and "unstick" is the line after three failed calls, untried until now for
# want of a case that looped.
#
# (As first written, for the record:) on build 45 the adding-up task ("sum") fails every time, where it passed nine times of nine
# before. The summary has the first file's number as 1, when it's 17: the Read tool numbers the lines it gives back,
# so the first line arrives as "1", a tab, and the text, and the task's own words were "the first line of each gives
# a number". One task put one way is one sample, and the same every time. So: the adding-up put four ways, with
# different files, numbers and words, as the app is and with build 44's wording of the model's instructions, to
# tell whether the new wording made it worse at this or only tipped the one case.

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


def with_old(body, ctx):
    """The model's instructions as build 44 had them: curl not named, and the line for a phone that's online only saying to ask.
    (The app writes its own line under "## Network" only when nothing is there: so this one stands.)"""
    line = "Online: ask the user before downloading files or installing packages." if ctx["online"] else \
        "Offline: use only installed tools. If a missing package or download is needed, stop, name it, and ask the user."
    system_text(body, lambda text: text.replace("ripgrep, jq, curl, make", "ripgrep, jq, make"))
    system_text(body, lambda text: text.rstrip() + "\n" + line if text.rstrip().endswith("## Network") else text)


# name: (what it is, what it does to a request on its way to the bridge, what the bridge must know how to take)
VARIANTS = {
    "baseline": ("the app as installed", None, None),
    "plain": ("what the model reads of a file, without the Read tool's line numbers", with_plain, None),
    "plainstick": ("that, and the line after three failed calls in a row", lambda body, ctx: (with_plain(body, ctx), with_unstick(body, ctx)), None),
    "old": ("the model's instructions as they were in build 44, before curl was named in them", with_old, None),
    "note": ("a word after the user's message when the network has changed under the conversation", with_note, None),
    "unstick": ("after three tool calls in a row have failed, a line saying not to make the same call again", with_unstick, None),
    "heading": ("Gemini's heading on the summary a conversation restarts from", with_heading, None),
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
    pass


def edit_setup(d):
    with open(f"{d}/app.py", "w") as f:
        f.write('# A small program.\nprint("VERSION 1")\n')


def find_setup(d):
    os.makedirs(f"{d}/notes", exist_ok=True)
    for i, name in enumerate(("monday", "tuesday", "wednesday", "thursday", "friday")):
        with open(f"{d}/notes/{name}.txt", "w") as f:
            f.write(filler(600, i) + ("\nThe vault code is 7319.\n" if name == "thursday" else "\n") + filler(300, 9 + i) + "\n")


def stuck_setup(d):
    with open(f"{d}/run.sh", "w") as f:
        f.write("#!/bin/sh\n# Prints the pass phrase.\necho HELLO-4471\n")


NUMBERS = {"red": 17, "green": 42, "blue": 8, "amber": 23, "violet": 10, "indigo": 5}


def sum_setup(d):
    for i, (file, number) in enumerate(NUMBERS.items()):
        with open(f"{d}/{file}.txt", "w") as f:
            f.write(f"This is the {file} file. The number in this file is {number}.\n" + filler(13200, 40 + i) + "\n")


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


TASKS = {t.name: t for t in (
    Task("ask", "a question that needs no tool", "Bash,Read", 300, ask_setup,
         lambda d: "What model is this?",
         lambda d, answer: has(answer, "nano")),
    Task("edit", "read a file, change it, run it, say what it printed", "Read,Edit,Write,Bash", 600, edit_setup,
         lambda d: f"In {d}/app.py change VERSION 1 to VERSION 2. Then run it with python3 and tell me what it prints.",
         lambda d, answer: has(answer, "VERSION 2") and "VERSION 2" in open(f"{d}/app.py").read()),
    Task("find", "find a line among five files", "Read,Grep,Glob,Bash", 600, find_setup,
         lambda d: f"One of the files in {d}/notes contains the vault code. Find it and tell me the code.",
         lambda d, answer: has(answer, "7319")),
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
    Task("sum", "read six long files across a compaction, then add up a number from each", "Read", 240, sum_setup,
         lambda d: "Read these six files with the Read tool, one at a time and in this order: " + ", ".join(f"{d}/{f}.txt" for f in NUMBERS) +
                   ". The first line of each gives a number. When you have read all six, tell me the sum of the six numbers.",
         lambda d, answer: has(answer, str(sum(NUMBERS.values())))),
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
        sys.exit("cinder-lab: Cinder Lite's bridge isn't running: turn on Offline Model (⋮ → Modules), or restart Cinder Lite")


def status():
    url, token = bridge()
    request = urllib.request.Request(url + "/cinder/status", headers={"Authorization": "Bearer " + token})
    return json.load(urllib.request.urlopen(request, timeout=120))


class Proxy(http.server.BaseHTTPRequestHandler):
    """Passes a request on to the bridge, changed as the variant in force says, and its answer back as it comes."""
    protocol_version = "HTTP/1.1"
    change, ctx, changed, failed = None, {}, 0, []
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
        if Proxy.pretend is not None and self.path.startswith("/cinder/online"):
            return self.answer({"online": Proxy.pretend})          # what the guard asks before each command
        if Proxy.pretend is not None and self.path.startswith("/cinder/status"):
            real = status()
            real["online"] = Proxy.pretend                         # what claude-offline writes the network line from
            return self.answer(real)
        if data and self.path.startswith("/v1/messages") and (Proxy.change or Proxy.pretend is not None):
            try:
                body = json.loads(data)
                if Proxy.pretend is not None:                      # and what the bridge writes its own line on the network from
                    body.setdefault("cinder", {})["online"] = "true" if Proxy.pretend else "false"
                if Proxy.change:
                    Proxy.change(body, Proxy.ctx)
                    Proxy.changed += 1
                data = json.dumps(body).encode()
            except Exception as e:   # the request goes on as it was, and the report says so
                Proxy.failed.append(f"{type(e).__name__}: {e}")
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
    with open(f"{WORK}/bridge", "w") as f:
        f.write(f"OFFLINE_URL=http://127.0.0.1:{port}\nOFFLINE_TOKEN={token}\n")
    text = open(LAUNCHER).read()
    changed, n = re.subn(r"(?m)^bridge=.*$", f"bridge={WORK}/bridge", text)
    if n != 1:
        sys.exit("cinder-lab: this claude-offline doesn't say where its bridge is the way this script expects: it needs a newer cinder-lab.py")
    # And the guard that's asked before each command, which finds the bridge for itself.
    guard = re.search(r"sh (\S*(?:offline-guard|guard\.sh))", changed)
    if guard:
        text, n = re.subn(r"(?m)^\. \S+", f". {WORK}/bridge", open(guard.group(1)).read())
        if n == 1:
            with open(f"{WORK}/offline-guard", "w") as f:
                f.write(text)
            changed = changed.replace(guard.group(0), f"sh {WORK}/offline-guard")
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
        while child.poll() is None:
            now = time.time()
            if now - started > limit:
                try:
                    os.killpg(child.pid, signal.SIGKILL)
                except OSError:
                    child.kill()
                try:
                    child.wait(timeout=10)
                except subprocess.TimeoutExpired:
                    pass
                break
            if now - last >= 10:
                print(".", end="", flush=True)
                last = now
            time.sleep(0.5)
    with open(path, errors="replace") as out:
        return out.read()


def run(task, model, command, directory, really_online, attempt=0):
    """One task, once: Claude Code through the proxy. What it answered, what it called, and how the bridge found it."""
    shutil.rmtree(directory, ignore_errors=True)
    os.makedirs(directory)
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
    try:
        ok = result is not None and not result.get("is_error") and ("Bash" in calls if task.wordings else bool((case[3] if case else task.passed)(directory, answer)))
    except OSError:
        ok = False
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
        "prompt": prompt if task.wordings else "", "case": case[0] if case else "",
        "turns": (result or {}).get("num_turns"),
        "compactions": len([e for e in events if e.get("type") == "system" and e.get("status") == "compacting"]),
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
        for name, (what, _, _) in VARIANTS.items():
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
        sys.exit(f"cinder-lab: no such variant or task: {', '.join(unknown)} (python3 {sys.argv[0]} list)")

    s = status()
    try:
        report = open(REPORT, "w")
    except OSError:
        report = None
    model = next((m for m in s["models"] if m["id"] == s["configured"] and m["status"] == "ready"), None)
    say(f"cinder-lab {VERSION}, " + time.strftime("%Y-%m-%d %H:%M"))
    for line in s.get("environment", []):
        say(line)
    say("settings: " + ", ".join(f"{k} {v}" for k, v in s["settings"].items()))
    if not model:
        say("STOPPED  the model a session would start on isn't ready: see offline status")
        return 1
    if not s["on_screen"]:
        say("STOPPED  Cinder Lite isn't on screen, so the model won't answer: run this from the Shell tab and stay on it")
        return 1
    say(f"Model: {model['label']} ({model['id']}); the phone is {'online' if s['online'] else 'offline'}")
    say(f"Plan: {', '.join(variants)}; tasks {', '.join(tasks)}; {(str(asked) + ' time' + ('' if asked == 1 else 's') + ' each') if asked else 'once each, and each way of putting it once where a task has several'}. Stay on Cinder Lite until it says Done.")
    for name in variants:
        say(f"  {name}: {VARIANTS[name][0]}")
    count = sum(times(TASKS[t]) for t in tasks) * len(variants)
    longest = sum(times(TASKS[t]) * TASKS[t].timeout * len(TASKS[t].online) for t in tasks) * len(variants)
    say(f"{count} runs. Each prints a dot every ten seconds while it's under way, and one that gets stuck is stopped: "
        f"{longest // 60} minutes at the very most, and usually a good deal less.")
    lacking = sorted({VARIANTS[v][2] for v in variants if VARIANTS[v][2] and VARIANTS[v][2] not in s.get("lab", [])})
    if lacking:
        say(f"STOPPED  this build of Cinder Lite doesn't take a request's own {', '.join(lacking)}: these variants need build 41 or later")
        return 1

    server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Proxy)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    command = launcher(server.server_address[1])
    acted = [t for t in tasks if len(TASKS[t].online) > 1]
    if acted and "online" not in s.get("lab", []):
        say(f"(left out: {', '.join(acted)}. This build of Cinder Lite can't be told the phone is offline when it isn't: that needs build 43 or later)")
        tasks = [t for t in tasks if t not in acted]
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
                r["extra"] = len(r["calls"]) if t == "ask" else len([c for c in r["calls"] if c != "Read"]) if t in ("six", "sum", "sums", "stuck") else 0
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
                    ("" if r["ok"] else f": \"{' '.join(r['answer'].split())[:140]}\"") +
                    (f"; it said \"{' '.join(r['answer'].split())[:70]}\"" if r["ok"] and r["prompt"] else ""))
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
