#!/usr/bin/env python3
"""offline check: proves the Offline Model add-on on this phone, with the phone's own model.

Run it in the Shell tab and stay in the app: the model only answers while the app is on screen.
  offline check           every check, on the model a session would start on
  offline check MODEL     on another model, by its name in offline status (fast-preview…)
  offline check quick     without the two slowest (the over-full summary, Claude Code's own compaction): a minute or two

Each line is ok, FAIL, or note (something measured, or that depends on how good the model's answer was).
  A  the bridge and the model: ML Kit left nothing to report to Google with, a streamed reply, a tool call there and back, no call markup in the text
  B  nothing dropped without a word: a whole conversation reaches the model; one too long is refused
     in so many words; a long tool result is cut, with a note, and no turn goes with it
  C  compaction as the bridge answers it: one short summary in the form Claude Code takes, and how long
  D  Claude Code itself, through claude-offline: its settings, a tool call, and its own auto-compact
  E  effort: that /effort high and above has the model think first, what it costs, and what it's worth
  F  the prefix cache: whether AICore keeping its reading of the system prompt and tools saves time
  G  pictures: that an image in the conversation reaches the model as one
"""
import base64, http.client, json, os, re, struct, subprocess, sys, threading, time, urllib.error, urllib.request, zlib

BRIDGE = "/usr/local/libexec/offline-bridge"
REPORT = "/sdcard/Download/offline-check.txt"
WORK = "/tmp/offline-check"
GUARD = "/usr/local/libexec/offline-guard"
WORDS = ("the river station keeps a small lamp near window every morning people carry bread across bridge while gray "
         "birds circle above quiet market old clock tower rings twice before noon and farmers bring apples carrots onions "
         "from valley road children count boats on water teacher writes long notes about weather wind rain snow").split()
BASH = {"name": "Bash", "description": "Runs a shell command and returns its output.",
        "input_schema": {"type": "object", "properties": {"command": {"type": "string", "description": "The command to run"}},
                         "required": ["command"]}}
# Not Claude Code's own instructions, which run to 1,700 tokens: the sentence the bridge knows them by, and the
# gist. Claude Code's real ones are what check D sends.
COMPACT = ("CRITICAL: Respond with TEXT ONLY. Do NOT call any tools.\n\nYour task is to create a detailed summary of the "
           "conversation so far, paying close attention to the user's explicit requests and your previous actions. Write an "
           "<analysis> block and then a <summary> block covering the primary request, key technical concepts, files and "
           "code sections, errors and fixes, problem solving, all user messages, pending tasks, current work and the next step.")

report = None
counts = {"ok": 0, "FAIL": 0, "note": 0}


def finish():
    """The last line, and the report put in place of the one before: only now, so that a check that
    couldn't start leaves the last report as it was."""
    global report
    verdict = "FAILED" if counts["FAIL"] else "PASSED"
    say(f"\nDone: {verdict}. {counts['ok']} ok, {counts['FAIL']} failed, {counts['note']} to note.")
    if report:
        report.close()
        report = None
        os.replace(REPORT + ".part", REPORT)
        print("Saved to " + REPORT)
    return 1 if counts["FAIL"] else 0


def say(line=""):
    print(line, flush=True)
    if report:
        report.write(line + "\n")
        report.flush()


def mark(kind, name, detail=""):
    counts[kind] += 1
    say(f"{kind:<5} {name}" + (f": {detail}" if detail else ""))


def check(name, ok, detail=""):
    mark("ok" if ok else "FAIL", name, detail)
    return ok


def bridge():
    try:
        with open(BRIDGE) as f:
            env = dict(line.strip().split("=", 1) for line in f if "=" in line)
        return env["OFFLINE_URL"], env["OFFLINE_TOKEN"]
    except (OSError, KeyError):
        sys.exit("offline check: the app's bridge isn't running: turn on Offline Model (⋮ → Settings), or restart the app")


def status():
    url, token = bridge()
    request = urllib.request.Request(url + "/bridge/status", headers={"Authorization": "Bearer " + token})
    return json.load(urllib.request.urlopen(request, timeout=120))


class Answer:
    """One /v1/messages request, as Claude Code would make it: streamed, and read event by event."""

    def __init__(self, model, messages, system=None, tools=None, max_tokens=2048, effort=None, lab=None):
        url, token = bridge()
        body = {"model": model, "max_tokens": max_tokens, "stream": True, "messages": messages}
        if system:
            body["system"] = system
        if tools:
            body["tools"] = tools
        if effort:
            body["output_config"] = {"effort": effort}   # as Claude Code sends /effort
        if lab:
            body["bridge"] = lab   # this request's own way of doing something, in place of a setting
        request = urllib.request.Request(url + "/v1/messages?beta=true", data=json.dumps(body).encode(), method="POST", headers={
            "Authorization": "Bearer " + token, "content-type": "application/json", "anthropic-version": "2023-06-01"})
        self.http, self.error, self.text, self.calls, self.stop, self.events, self.input_tokens = 200, None, "", [], None, [], None
        self.thinking = ""
        self.first = None
        started = time.time()
        try:
            response = urllib.request.urlopen(request, timeout=1800)
        except urllib.error.HTTPError as e:
            self.http = e.code
            try:
                self.error = json.loads(e.read().decode(errors="replace")).get("error", {})
            except ValueError:
                self.error = {"type": "unreadable", "message": ""}
            self.seconds = time.time() - started
            return
        except (OSError, http.client.HTTPException) as e:
            self.http, self.error, self.seconds = 0, {"type": "no answer", "message": str(e)}, time.time() - started
            return
        partial = {}
        try:
            self.read(response, started, partial)
        except (OSError, http.client.HTTPException, ValueError, KeyError) as e:
            self.error = {"type": "cut short", "message": f"{type(e).__name__}: {e}"}
        for call in partial.values():
            try:
                call["input"] = json.loads(call.pop("json") or "{}")
            except ValueError:
                call["input"] = None
            self.calls.append(call)
        self.seconds = time.time() - started

    def read(self, response, started, partial):
        event = None
        for raw in response:
            line = raw.decode(errors="replace").rstrip("\n")
            if line.startswith("event: "):
                event = line[7:]
            elif line.startswith("data: "):
                data = json.loads(line[6:])
                self.events.append(event)
                if event == "message_start":
                    self.input_tokens = data["message"]["usage"]["input_tokens"]
                elif event == "content_block_start" and data["content_block"]["type"] == "tool_use":
                    partial[data["index"]] = {"id": data["content_block"]["id"], "name": data["content_block"]["name"], "json": ""}
                elif event == "content_block_delta":
                    if self.first is None:
                        self.first = time.time() - started
                    if data["delta"]["type"] == "text_delta":
                        self.text += data["delta"]["text"]
                    elif data["delta"]["type"] == "thinking_delta":
                        self.thinking += data["delta"]["thinking"]
                    elif data["delta"]["type"] == "input_json_delta":
                        partial[data["index"]]["json"] += data["delta"]["partial_json"]
                elif event == "message_delta":
                    self.stop = data["delta"]["stop_reason"]
                elif event == "error":
                    self.error = data.get("error", {})
    @property
    def refused(self):
        return self.http != 200 or self.error is not None

    def why(self):
        return f"HTTP {self.http}" + (f", {self.error.get('type')}: {self.error.get('message', '')[:160]}" if self.error else "")


def filler(chars, seed):
    """About [chars] characters of plain numbered sentences, the same every time for a seed."""
    out, n, state = [], 0, seed * 7919 + 1
    size = 0
    while size < chars:
        n += 1
        words = []
        for _ in range(12):
            state = (state * 1103515245 + 12345) % (1 << 31)
            words.append(WORDS[state % len(WORDS)])
        line = f"{n}. {' '.join(words).capitalize()}."
        out.append(line)
        size += len(line) + 1
    return "\n".join(out)


def count(model, messages):
    """How many tokens the model counts [messages] as (the bridge asks AICore, without running the model)."""
    url, token = bridge()
    request = urllib.request.Request(url + "/v1/messages/count_tokens", method="POST", headers={"Authorization": "Bearer " + token},
                                     data=json.dumps({"model": model, "messages": messages}).encode())
    return json.load(urllib.request.urlopen(request, timeout=120))["input_tokens"]


def conversation(model, tokens, per_token, opening, closing):
    """A conversation of [tokens] tokens as the model counts them: [opening] first, many turns of text to keep, then
    [closing]. Returns it with its counted size: the first of these checks ran on conversations half the size meant."""
    def build(each):
        messages = [{"role": "user", "content": opening}, {"role": "assistant", "content": "Noted."}]
        for i in range(max(1, round(tokens / 1000) - 1)):
            messages.append({"role": "user", "content": f"Keep this text too, part {i + 1}:\n" + filler(each, i)})
            messages.append({"role": "assistant", "content": "Noted."})
        messages.append({"role": "user", "content": closing})
        return messages

    each = int(1000 * per_token)
    messages = build(each)
    real = count(model, messages)
    if abs(real - tokens) > tokens * 0.1:
        messages = build(int(each * tokens / max(1, real)))
        real = count(model, messages)
    return messages, real


def square(red, green, blue, side=96):
    """A PNG of one colour, as a base64 image block: something to look at that has one right answer."""
    row = b"\x00" + bytes((red, green, blue)) * side

    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))

    png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", side, side, 8, 2, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(row * side)) + chunk(b"IEND", b"")
    return {"type": "image", "source": {"type": "base64", "media_type": "image/png", "data": base64.b64encode(png).decode()}}


def has(text, word):
    return word.lower() in (text or "").lower()


def main():
    args = sys.argv[1:]
    if args[:1] in (["-h"], ["--help"], ["help"]):
        print(__doc__.strip())
        return 0
    try:
        return run("quick" in args, next((a for a in args if a != "quick"), None))
    except KeyboardInterrupt:
        mark("FAIL", "stopped before the end", "Ctrl-C")
    except subprocess.TimeoutExpired as e:
        mark("FAIL", "the check couldn't go on", f"{e.cmd[0]} didn't finish in {e.timeout:.0f} s")
    except (OSError, http.client.HTTPException, ValueError, KeyError) as e:
        # The bridge stopped answering, or answered something this can't read: the app was closed or restarted, most likely.
        mark("FAIL", "the check couldn't go on", f"{type(e).__name__}: {e}. Is the app still open, with Offline Model on?")
    return finish()


class Run:
    """What every part of the check works with: the model being checked, and what the parts before have found."""

    def __init__(self, s, model, ready, quick):
        self.s = s                        # offline status as the check began
        self.model = model
        self.ready = ready                # every model that's ready
        self.quick = quick
        self.name = model["id"]
        self.word = model["word"]
        self.limit = model["token_limit"] or 0
        self.per_token = None             # characters of filler text to a token, as the model counts (part A finds it)
        self.would = None                 # what claude-offline would start a session with (part D finds it)


def run(quick, wanted):
    global report
    s = status()
    try:
        report = open(REPORT + ".part", "w")
    except OSError:
        report = None
    ready = [m for m in s["models"] if m["status"] == "ready"]
    model = next((m for m in ready if wanted in (m["word"], m["id"])), None) if wanted else next((m for m in ready if m["id"] == s["configured"]), None)
    say("Airplane Mode Code offline check, " + time.strftime("%Y-%m-%d %H:%M"))
    for line in s.get("environment", []):
        say(line)
    if not model:
        mark("FAIL", "no model to check", f"{wanted or s['configured']} isn't ready. Ready: {', '.join(m['word'] for m in ready) or 'none'}")
        return finish()
    limit = model["token_limit"] or 0
    say(f"Model: {model['label']} ({model['id']}), {model['name']}, {limit:,} tokens, {', '.join(model['features'])}")
    changed = [f"{k} {s['settings'][k]}" for k in s.get("settings_set", []) if k in s["settings"]]
    say("Settings: " + (", ".join(changed) + " (the rest at their defaults)" if changed else "all at their defaults"))
    if not s["on_screen"]:
        mark("FAIL", "the app isn't on screen, so the model won't answer", "run this from the Shell tab and stay on it")
        return finish()
    say(f"This takes {'a minute or two' if quick else 'several minutes'}. Stay in the app until it says Done.")
    r = Run(s, model, ready, quick)
    for part in (bridge_and_model, nothing_dropped, compaction, claude_code, effort, prefix_cache, pictures):
        part(r)
    return done(r)


def claude(r, prompt, tools, timeout):
    """Claude Code itself, through claude-offline, answering one prompt: its result, every event, and how long it took."""
    started = time.time()
    try:
        run = subprocess.run(["claude-offline", r.word, "-p", prompt, "--allowedTools", tools, "--output-format", "stream-json", "--verbose"],
                             capture_output=True, text=True, timeout=timeout, stdin=subprocess.DEVNULL, cwd=WORK)
    except subprocess.TimeoutExpired:
        return None, [], time.time() - started
    events = []
    for line in run.stdout.splitlines():
        try:
            events.append(json.loads(line))
        except ValueError:
            pass
    result = next((e for e in events if e.get("type") == "result"), None)
    return result, events, time.time() - started


SECRETS = {"one": "ALDER", "two": "BIRCH", "three": "CEDAR", "four": "DOGWOOD", "five": "ELM", "six": "FIR"}


def six(r):
    """Claude Code reading six files of 3,000 tokens one after another, which takes the conversation past where it compacts."""
    os.makedirs(WORK, exist_ok=True)
    for i, (file, secret) in enumerate(SECRETS.items()):
        with open(f"{WORK}/{file}.txt", "w") as f:
            f.write(f"This is file {file}. The code word of this file is {secret}.\n" + filler(int(3000 * r.per_token), 20 + i) + "\n")
    before = status()
    result, events, took = claude(r,
        "Read these six files with the Read tool, one at a time and in this order: " + ", ".join(f"{WORK}/{f}.txt" for f in SECRETS) +
        ". The first line of each gives its code word. When you have read all six, list the six code words.", "Read", 1800)
    return before, status(), result, events, took


def oversize(r, size):
    """Whether a conversation made to be over the model's limit is: said in passing, and only a failure if it isn't."""
    if size > r.limit:
        say(f"      (tried with a conversation of {size:,} tokens, against the model's {r.limit:,})")
    else:
        mark("FAIL", "couldn't make a conversation over the model's limit to try this with", f"{size:,} tokens, against {r.limit:,}")
    return size > r.limit


def busy_note(entry):
    """A note for a timing, if the request it timed (its entry in offline status) was one AICore put off first."""
    n = (entry or {}).get("busy_retries", 0)
    return f" (AICore said busy {n} time{'' if n == 1 else 's'} first: {sum(2 * i for i in range(1, n + 1))} s of that was waiting)" if n else ""


def done(r):
    # AICore's quota for the app shows only as requests that took seconds longer: said here, so the timings above can be read.
    busy = status().get("busy_replies", 0) - r.s.get("busy_replies", 0)
    if busy:
        mark("note", "AICore said it was busy, and was asked again after a wait", f"{busy} time{'' if busy == 1 else 's'} during this check: "
             "its quota for this app, most likely. Each adds 2 s or more to a timing above; the AICore app's Settings has Bypass quota limits, for testing")
    return finish()


def bridge_and_model(r):
    """A: the bridge and the model."""
    name = r.name
    say("\nA. The bridge and the model")
    # ML Kit reports its use to Google with whatever uploaders the installed app's manifest lists: Airplane Mode Code's takes them out.
    reporters = r.s.get("reporters")
    check("ML Kit's usage reports to Google are off", reporters == [],
          "the app has nothing to send them with" if reporters == [] else ("the app can't say" if reporters is None else "sent with " + ", ".join(reporters)))
    check("a model with room for Claude Code", r.limit >= 8000, f"{r.limit:,} tokens (it needs 8,000)")
    a = Answer(name, [{"role": "user", "content": "Reply with the single word READY."}], max_tokens=64)
    order = [e for e in a.events if e != "ping"]
    shaped = order[:1] == ["message_start"] and order[-2:] == ["message_delta", "message_stop"] and "content_block_start" in order
    check("a streamed reply, in the events Claude Code expects", not a.refused and shaped and has(a.text, "ready"),
          a.why() if a.refused else f"\"{a.text.strip()[:40]}\", first word after {a.first or 0:.1f} s")
    first = Answer(name, [{"role": "user", "content": "Which files are in /tmp? Use the Bash tool to find out."}], tools=[BASH], max_tokens=256)
    call = first.calls[0] if first.calls else None
    check("a tool call comes back as one", not first.refused and first.stop == "tool_use" and call is not None and call["name"] == "Bash"
          and isinstance(call["input"], dict) and "command" in call["input"],
          first.why() if first.refused else (f"Bash {json.dumps(call['input'])}" if call else f"no call; it wrote \"{first.text[:80]}\""))
    check("the model's own call markup isn't in the text", "<ctrl" not in first.text, first.text[:80])
    if call:
        second = Answer(name, [{"role": "user", "content": "Which files are in /tmp? Use the Bash tool to find out."},
                               {"role": "assistant", "content": [{"type": "tool_use", "id": call["id"], "name": "Bash", "input": call["input"] or {}}]},
                               {"role": "user", "content": [{"type": "tool_result", "tool_use_id": call["id"], "content": "notes.txt\nzebra.log"}]}],
                        tools=[BASH], max_tokens=256)
        check("the tool's result is used", not second.refused and has(second.text, "zebra"), second.why() if second.refused else f"\"{second.text.strip()[:80]}\"")
    # Where the model was found answering with nothing: it had given its answer through a command, and was then
    # handed that command's output and no more. The bridge asks again when that happens, which costs a reading
    # of the prompt: what's checked is that an answer comes of it, and the note says whether it took the asking.
    told = Answer(name, [{"role": "user", "content": "What are the three code words? They are in /tmp/words.txt."},
                         {"role": "assistant", "content": [{"type": "tool_use", "id": "toolu_checkecho", "name": "Bash", "input": {"command": "echo \"ALDER, BIRCH, CEDAR\""}}]},
                         {"role": "user", "content": [{"type": "tool_result", "tool_use_id": "toolu_checkecho", "content": "ALDER, BIRCH, CEDAR"}]}],
                  tools=[BASH], max_tokens=256)
    again = (status().get("last_request") or {}).get("asked_again", 0)
    check("after a tool's result that holds the whole answer, something still comes back",
          not told.refused and bool(told.text.strip() or told.calls),
          told.why() if told.refused else (f"\"{told.text.strip()[:60]}\"" if told.text.strip() else ("a call" if told.calls else "nothing")) +
          ("; the model answered nothing at first and was asked again" if again else "; at the first asking"))

    # How many characters of this text make a token, by the model's own count of two lengths of it (so that
    # what every request costs besides its text cancels out): the conversations below are sized by it.
    short, long = count(name, [{"role": "user", "content": filler(8000, 99)}]), count(name, [{"role": "user", "content": filler(24000, 99)}])
    r.per_token = 16000 / max(1, long - short)
    say(f"(this text is {r.per_token:.1f} characters to a token, as the model counts)")


def nothing_dropped(r):
    """B: nothing dropped without a word."""
    name, limit, per_token = r.name, r.limit, r.per_token
    say("\nB. Nothing is dropped without a word")
    talk, size = conversation(name, 12000, per_token, "Remember this for later: the code word is MARIGOLD.",
                              "What was the code word I gave you at the very start? Answer with just the word.")
    whole = Answer(name, talk, max_tokens=64)
    last = status().get("last_request") or {}
    check("a long conversation reaches the model whole", not whole.refused and has(whole.text, "marigold") and not last.get("trimmed", True)
          and last.get("sent_tokens", 0) >= 10000,
          whole.why() if whole.refused else f"{last.get('sent_tokens', 0):,} tokens sent, nothing left out; it recalled the first turn (\"{whole.text.strip()[:30]}\"); "
          f"first word after {whole.first or 0:.1f} s")
    before = status()["requests"]
    talk, size = conversation(name, int(limit * 1.3), per_token, "Remember this for later: the code word is MARIGOLD.",
                              "What was the code word I gave you at the very start?")
    if oversize(r, size):
        over = Answer(name, talk, max_tokens=64)
        refused = over.http == 400 and (over.error or {}).get("type") == "invalid_request_error" and "prompt is too long" in (over.error or {}).get("message", "")
        check("a conversation too long for the model is refused, not cut down", refused and status()["requests"] == before,
              over.why() + f", in {over.seconds:.1f} s" if over.refused else f"it was answered: \"{over.text[:60]}\"")
    big = "CODE WORD AT THE START: LANTERN\n" + filler(200000, 5) + "\nMARKER AT THE END: OSPREY"
    cut = Answer(name, [{"role": "user", "content": "Show me big.log with the Bash tool."},
                        {"role": "assistant", "content": [{"type": "tool_use", "id": "toolu_check1", "name": "Bash", "input": {"command": "cat big.log"}}]},
                        {"role": "user", "content": [{"type": "tool_result", "tool_use_id": "toolu_check1", "content": big},
                                                     {"type": "text", "text": "What is the code word at the start of that output, and the marker at its end? Was any of it left out?"}]}],
                 tools=[BASH], max_tokens=256)
    last = status().get("last_request") or {}
    check("a tool result too long for the model is cut, and no turn is dropped", not cut.refused and last.get("results_cut", 0) >= 1 and last.get("turns_dropped", 1) == 0,
          cut.why() if cut.refused else f"{last.get('sent_tokens', 0):,} tokens sent of about {last.get('received_tokens', 0):,}; {last.get('results_cut')} result cut, {last.get('turns_dropped')} turns dropped")
    if not cut.refused:
        kept = has(cut.text, "lantern") and has(cut.text, "osprey")
        mark("ok" if kept else "note", "its start and end are what's kept", f"\"{cut.text.strip()[:140]}\"")


def compaction(r):
    """C: compaction, as the bridge answers it."""
    name, limit, per_token = r.name, r.limit, r.per_token
    say("\nC. Compaction")
    seen = []
    watching = threading.Event()

    def watch():
        while not watching.is_set():
            try:
                doing = status().get("in_progress")
                if doing:
                    seen.append(doing["doing"])
            except Exception:
                pass
            watching.wait(3)

    watcher = threading.Thread(target=watch, daemon=True)
    watcher.start()
    summaries = status()["summaries"]
    # The size Claude Code compacts at, on a model of this size.
    talk, size = conversation(name, 18000, per_token, "My goal: build a kite named HERON, and write its plan to /workspace/kite.md.", COMPACT)
    c = Answer(name, talk, tools=[BASH], max_tokens=2048)
    watching.set()
    after = status()
    it = after.get("last_summary") or {}
    text = c.text.strip()
    check("the bridge knows Claude Code's request to compact, and answers it once", not c.refused and after["summaries"] == summaries + 1, c.why() if c.refused else "")
    check("the summary is in the form Claude Code takes", text.startswith("<summary>") and text.endswith("</summary>") and not c.calls,
          f"{len(text):,} characters" + (f", and {len(c.calls)} tool calls" if c.calls else ""))
    read, total = (it.get("first_word_ms") or 0) / 1000, (it.get("total_ms") or 0) / 1000
    check("it's quick: under two minutes", not c.refused and 0 < total < 120 and it.get("sent_tokens", 0) >= 15000,
          f"{total:.0f} s for {it.get('sent_tokens', 0):,} tokens: {read:.0f} s reading, {total - read:.0f} s writing {it.get('written_chars', 0):,} characters")
    mark("ok" if has(text, "heron") else "note", "the summary keeps what the conversation was for", f"\"{re.sub(chr(10), ' ', text)[:200]}\"")
    check("offline status says what the model is doing meanwhile", any("reading" in d or "writing" in d for d in seen), ", ".join(sorted(set(seen))) or "nothing seen")
    if not r.quick:
        talk, size = conversation(name, int(limit * 1.3), per_token, "My goal: build a kite named HERON.", COMPACT)
        if oversize(r, size):
            full = Answer(name, talk, max_tokens=2048)
            it = status().get("last_summary") or {}
            check("a conversation too long to read is still summarised, and the summary says what it couldn't cover",
                  not full.refused and "[The earliest" in full.text and it.get("turns_dropped", 0) > 0,
                  full.why() if full.refused else f"{it.get('turns_dropped')} of {it.get('turns')} turns not read, said so in the summary; {(it.get('total_ms') or 0) / 1000:.0f} s")


def claude_code(r):
    """D: Claude Code itself, through claude-offline."""
    s, limit, ready, word = r.s, r.limit, r.ready, r.word
    say("\nD. Claude Code, through claude-offline")
    try:
        dry = subprocess.run(["claude-offline", word], env=dict(os.environ, CLAUDE_OFFLINE_DRY="1"), capture_output=True, text=True, timeout=180)
        said = (dry.stderr or dry.stdout).strip()[:200]
        would = json.loads(dry.stdout[dry.stdout.index("{"):])
    except subprocess.TimeoutExpired:
        would, said = None, "it didn't answer in three minutes"
    except ValueError:
        would = None
    r.would = would
    if check("claude-offline has a session to start", would is not None, said if would is None else would["model"]):
        env = would["env"]
        told = int(env.get("CLAUDE_CODE_MAX_CONTEXT_TOKENS", 0))
        # offline set limit, if the user has set one, is the context to work within; and never less than 32,000 (see claude-offline).
        real = int(s["settings"]["limit"]) if str(s["settings"].get("limit", "")).isdigit() else limit
        check("Claude Code is told the model's real context", told == max(real, 32000), f"{told:,} tokens")
        check("its auto-compact is on", "DISABLE_AUTO_COMPACT" not in env and "DISABLE_COMPACT" not in env)
        check("the million-token form of its default model is off", env.get("CLAUDE_CODE_DISABLE_1M_CONTEXT") == "1")
        check("it has settings of its own, apart from Claude's", env.get("CLAUDE_CONFIG_DIR") == "/root/.claude-offline", env.get("CLAUDE_CONFIG_DIR", "unset"))
        signs = would["settings"].get("attribution", {})
        check("the model isn't told to sign commits as Claude Code", signs.get("commit") == "" and signs.get("pr") == "")
        listed = would["settings"].get("availableModels", [])
        check("/model lists the models that are ready, and only those", sorted(listed) == sorted(m["id"] for m in ready), ", ".join(listed))
    offline_guard(r)

    os.makedirs(WORK, exist_ok=True)
    result, _, took = claude(r, "Run this exact command with the Bash tool: echo offline-check-works . Then tell me what it printed.", "Bash", 600)
    check("Claude Code runs a command with the phone's model", result is not None and not result.get("is_error") and has(str(result.get("result")), "offline-check-works"),
          "it didn't finish in ten minutes" if result is None else f"{result.get('num_turns')} turns in {took:.0f} s: \"{str(result.get('result')).strip()[:80]}\"")
    # Claude Code's own system prompt, written for Claude and several times the size, is left out: the model gets the module's.
    ran = status().get("last_request") or {}
    told_chars = ran.get("system_chars")
    if ran.get("sent_tokens"):
        mark("note", "what that short exchange was to read, all told", f"{ran['sent_tokens']:,} tokens: the instructions, the tools, and two turns")
    if "told_online" in ran:
        check("the model's instructions say of the network what's so now", ran["told_online"] == status()["online"],
              f"told it's {'online' if ran['told_online'] else 'offline'}")
    if "advice_chars" in ran:
        mark("ok" if ran["advice_chars"] else "note", "Claude Code's advice on downloads, written for Claude, is left out of what the model reads",
             f"{ran['advice_chars']:,} characters" if ran["advice_chars"] else "none found: Claude Code may word it differently now")
    if told_chars is not None:
        check("the model is given the module's instructions and not Claude Code's as well", 0 < told_chars < 3000, f"a system prompt of {told_chars:,} characters")
    if not r.quick:
        own_compaction(r)


def offline_guard(r):
    """The guard Claude Code runs before each command of a session, asked directly: what it does depends on
    whether the phone has a connection as this runs."""
    def guard(command):
        run = subprocess.run(["sh", GUARD], input=json.dumps({"tool_name": "Bash", "tool_input": {"command": command}}), capture_output=True, text=True, timeout=30)
        return "deny" if '"deny"' in run.stdout else ("pass" if not run.stdout.strip() else run.stdout.strip()[:80])

    is_online = status()["online"]
    fetches, lists = guard("curl -s https://example.com"), guard("ls -la /tmp")
    if r.would is not None:
        guarded = any(GUARD in h.get("command", "") for entry in r.would["settings"].get("hooks", {}).get("PreToolUse", []) for h in entry.get("hooks", []))
        check("a session's commands go past the offline guard", guarded)
    check("a command that needs no network is let through", lists == "pass", lists)
    if is_online:
        check("the phone is online: a command that needs the internet is left for you to allow", fetches == "pass", f"curl: {fetches}")
    else:
        check("the phone is offline: a command that needs the internet is refused, with the reason", fetches == "deny", f"curl: {fetches}")
    # And what it would do with the phone offline, whichever it is now: its own table of commands, each one
    # asked of it with a bridge that says "offline" (offline-guard-test).
    try:
        table = subprocess.run(["sh", GUARD + "-test", GUARD], capture_output=True, text=True, timeout=120)
        said = (table.stdout.strip().splitlines() or [table.stderr.strip()[:200] or "it printed nothing"])
        check("offline, the guard refuses what needs the internet and nothing else: its table of cases", table.returncode == 0, "; ".join(said[-4:])[:400])
    except (OSError, subprocess.TimeoutExpired) as e:
        check("offline, the guard refuses what needs the internet and nothing else: its table of cases", False, str(e)[:200])


def own_compaction(r):
    """Claude Code's own auto-compact, as six files read one after another fill the context."""
    before, after, result, events, took = six(r)
    summaries = before["summaries"]
    compacted = [e for e in events if e.get("type") == "system" and e.get("status") == "compacting"]
    outcome = [e.get("compact_result") for e in events if e.get("type") == "system" and e.get("compact_result")]
    made = after["summaries"] - summaries
    it = after.get("last_summary") or {}
    check("Claude Code compacts by itself as the context fills", len(compacted) >= 1 and made >= 1,
          f"{len(compacted)} compactions ({', '.join(outcome) or 'no outcome reported'}), {made} summary requests to the model" +
          ("" if compacted else f"; the conversation ended at {(after.get('last_request') or {}).get('sent_tokens', 0):,} tokens"))
    check("and doesn't compact again at every step after", 1 <= len(compacted) <= 2,
          f"{len(compacted)} compactions to read six files; {after.get('last_request', {}).get('restored_cut', 0)} files it put back were cut to their share")
    if made:
        check("one short request each, and quick", made <= len(compacted) and 0 < (it.get("total_ms") or 0) < 120000,
              f"the last took {(it.get('total_ms') or 0) / 1000:.0f} s for {it.get('sent_tokens', 0):,} tokens")
    answer = str((result or {}).get("result"))
    empty = after.get("empty_replies", 0) - before.get("empty_replies", 0)
    check("and carries on to the end afterwards", result is not None and not result.get("is_error") and has(answer, "fir"),
          "it didn't finish in 30 minutes" if result is None else f"{result.get('num_turns')} turns in {took:.0f} s" +
          (f"; the model answered nothing {'once' if empty == 1 else f'{empty} times'} and was asked again" if empty else ""))
    found = [w for w in SECRETS.values() if has(answer, w)]
    mark("ok" if len(found) == 6 else "note", "what was read before the compaction came through it", f"{len(found)} of 6 code words in its answer: \"{answer.strip()[:160]}\"")
    check("no turn was dropped along the way", not (after.get("last_request") or {}).get("turns_dropped"),
          f"{after['requests'] - before['requests']} requests; {after['requests_trimmed'] - before['requests_trimmed']} had a file or result cut, with a note of it")


def effort(r):
    """E: that /effort high and above has the model think first, what it costs, and what it's worth."""
    name = r.name
    say("\nE. Effort")
    if "thinking" not in r.model["features"]:
        mark("note", "this model doesn't think", "AICore reports no thinking for it, so /effort changes nothing")
        return
    # One that small models get wrong by answering at once (17 - 9), and right by reading it again.
    riddle = [{"role": "user", "content": "A farmer has 17 sheep. All but 9 run away. How many sheep does the farmer have left? Answer with just the number."}]
    plain = Answer(name, riddle, max_tokens=2048, effort="medium")
    off = status().get("last_request") or {}
    check("at /effort medium the model answers straight away", not plain.refused and not off.get("thinking", True) and not plain.thinking,
          plain.why() if plain.refused else f"\"{plain.text.strip()[:40]}\" in {plain.seconds:.1f} s" + busy_note(off))
    deep = Answer(name, riddle, max_tokens=2048, effort="high")
    on = status().get("last_request") or {}
    check("at /effort high it thinks first, and Claude Code is given its thinking", not deep.refused and on.get("thinking") and len(deep.thinking) > 0,
          deep.why() if deep.refused else f"{len(deep.thinking):,} characters of thinking, then \"{deep.text.strip()[:40]}\", in {deep.seconds:.1f} s" + busy_note(on))
    if not plain.refused and not deep.refused:
        right = [has(a.text, "9") and not has(a.text, "8") for a in (plain, deep)]
        mark("note", "what thinking cost, and whether it helped here", f"{deep.seconds - plain.seconds:+.1f} s; the answer is 9: without thinking "
             f"{'right' if right[0] else 'wrong'}, with it {'right' if right[1] else 'wrong'}")
    tooled = Answer(name, [{"role": "user", "content": "Which files are in /tmp? Use the Bash tool to find out."}], tools=[BASH], max_tokens=1024, effort="high")
    check("a tool call still comes back with thinking on", not tooled.refused and tooled.stop == "tool_use" and bool(tooled.calls),
          tooled.why() if tooled.refused else (f"Bash {json.dumps(tooled.calls[0]['input'])} after {len(tooled.thinking):,} characters of thinking" if tooled.calls
                                               else f"no call; it wrote \"{tooled.text[:80]}\""))


def prefix_cache(r):
    """F: whether AICore keeping its reading of the system prompt and tools saves time."""
    name = r.name
    say("\nF. The prefix cache")
    if "prefix caching" not in r.model["features"]:
        mark("note", "this model has no prefix cache", "AICore reports none for it: every request is read from its first token")
        return
    # A system prompt and a tool the size of Claude Code's, and a question that changes: what a session's requests share.
    rules = "You are a careful assistant. Keep these notes in mind.\n" + filler(int(5000 * r.per_token), 41)

    # (Whether a request uses the cache is the request's to say here: a setting changed for the test would stay
    # changed if the test were stopped halfway.)
    def ask(n, cache=True):
        a = Answer(name, [{"role": "user", "content": f"Question {n}: reply with the single word READY."}], system=rules, tools=[BASH],
                   max_tokens=64, lab=None if cache else {"caching": "off"})
        return a, (status().get("last_request") or {})

    ask(0, cache=False)                 # so that loading the model isn't in what's timed
    without, sent = ask(1, cache=False)
    first, made = ask(2)                # makes the cache
    again, used = ask(3)                # and this one can use it
    if check("requests are answered with the cache on", not without.refused and not first.refused and not again.refused and has(again.text, "ready"),
             next((a.why() for a in (without, first, again) if a.refused), f"{sent.get('sent_tokens', 0):,} tokens each")):
        # Less whatever of each was a wait AICore imposed (its quota for the app), which is no part of reading the prompt.
        def net(answer, entry):
            return max(0.0, (answer.first or 0) - sum(2 * i for i in range(1, (entry or {}).get("busy_retries", 0) + 1)))
        saved = net(without, sent) - net(again, used)
        put_off = sum((e or {}).get("busy_retries", 0) for e in (sent, made, used))
        mark("ok" if saved > 0.3 else "note", "what the cache saves, to the first word",
             f"without it {net(without, sent):.1f} s; the request that makes it {net(first, made):.1f} s; the next {net(again, used):.1f} s"
             f" ({saved:+.1f} s saved)" + ("" if used.get("prefix_cache") else "; the bridge didn't ask for it") +
             (f"; not counting the waits AICore imposed, having said it was busy {put_off} time{'' if put_off == 1 else 's'}" if put_off else ""))


def pictures(r):
    """G: that an image in the conversation reaches the model as one."""
    name = r.name
    say("\nG. Pictures")
    seen = Answer(name, [{"role": "user", "content": [square(220, 30, 30), {"type": "text", "text": "What colour is this square? Answer with one word."}]}], max_tokens=64)
    it = status().get("last_request") or {}
    check("an image in the conversation reaches the model as one", not seen.refused and it.get("images") == 1 and has(seen.text, "red"),
          seen.why() if seen.refused else f"asked the colour of a red square: \"{seen.text.strip()[:40]}\"; {it.get('sent_tokens', 0):,} tokens, first word after {seen.first or 0:.1f} s")
    read = Answer(name, [{"role": "user", "content": "Read /tmp/square.png and tell me its colour."},
                         {"role": "assistant", "content": [{"type": "tool_use", "id": "toolu_check2", "name": "Read", "input": {"file_path": "/tmp/square.png"}}]},
                         {"role": "user", "content": [{"type": "tool_result", "tool_use_id": "toolu_check2", "content": [square(30, 60, 220)]}]}],
                  tools=[{"name": "Read", "description": "Reads a file.", "input_schema": {"type": "object", "properties": {"file_path": {"type": "string"}}, "required": ["file_path"]}}],
                  max_tokens=64)
    check("and so does one a tool gives back (Read, of an image file)", not read.refused and has(read.text, "blue"),
          read.why() if read.refused else f"asked the colour of a blue square: \"{read.text.strip()[:60]}\"")


if __name__ == "__main__":
    sys.exit(main())
