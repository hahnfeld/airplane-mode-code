import UIKit

/// The two terminals the app keeps, each with its own session: switching keeps both running.
enum Tab {
    case claude, shell

    var title: String { self == .claude ? "Claude" : "Shell" }
    var noun: String { self == .claude ? "Claude Code" : "The shell" }

    var argv: [String] {
        switch self {
        // First-run setup, then Claude Code with the app's brief and hooks (Guest/libexec).
        case .claude: return ["/bin/sh", "/usr/local/libexec/app-claude"]
        // Not a login shell: Alpine's /etc/profile would reset PATH and drop the sandbox's tools.
        // $SHELL is bash once installed, busybox sh before that, so a shell works for recovery too.
        case .shell: return ["/bin/sh", "-c", "cd /workspace && exec \"$SHELL\""]
        }
    }
}

/// One screen: Claude Code's own TUI in iSH-AOK's terminal view, with a row of the keys a phone
/// keyboard lacks above the keyboard. As on Android: Claude and Shell tabs, ⋮ for the rest (its
/// items and the app's dialogs are in TerminalController+Menu.swift).
final class TerminalController: UIViewController {
    struct Session {
        let terminal: Terminal
        let pid: Int32
        var running = true
    }

    private let terminalView = TerminalView()
    private let status = UILabel()
    /// The checklist on screen over the terminal, if any: setup's, or a module's being turned on.
    private(set) var checklist: Checklist?
    private let checklistView = ChecklistView()
    private var checklistTimer: Timer?
    private var fullChecklist: NSLayoutConstraint!
    private var keys: KeysBar!
    private(set) var sessions: [Tab: Session] = [:]
    private(set) var shown = Tab.claude
    private var booted = false
    /// Why the sandbox or a session couldn't start, if one couldn't: its title and detail.
    private var failure: (title: String, detail: String)?
    private(set) var autocorrect: Autocorrect?
    static let autocorrectKey = "autocorrect"
    var autocorrecting: Bool { UserDefaults.standard.object(forKey: Self.autocorrectKey) as? Bool ?? true }
    /// Pinch zoom: a pinch past this range of scales steps the font size by a point, within `fontSizes`.
    private static let pinchSlack: ClosedRange<CGFloat> = 0.87...1.15
    private static let fontSizes = 8...24

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = Colors.background
        keys = KeysBar(controller: self)
        terminalView.translatesAutoresizingMaskIntoConstraints = false
        terminalView.canBecomeFirstResponder = true
        terminalView.inputAccessoryView = keys
        terminalView.controlKey = keys.ctrl   // TerminalView applies (and clears) a sticky ctrl itself
        terminalView.keyboardAppearance = .dark
        view.addSubview(terminalView)
        NSLayoutConstraint.activate([
            terminalView.leadingAnchor.constraint(equalTo: view.safeAreaLayoutGuide.leadingAnchor),
            terminalView.trailingAnchor.constraint(equalTo: view.safeAreaLayoutGuide.trailingAnchor),
            terminalView.topAnchor.constraint(equalTo: view.safeAreaLayoutGuide.topAnchor),
            terminalView.bottomAnchor.constraint(equalTo: view.keyboardLayoutGuide.topAnchor),
        ])
        let pinch = UIPinchGestureRecognizer(target: self, action: #selector(pinched(_:)))
        pinch.delegate = self
        terminalView.addGestureRecognizer(pinch)

        status.textColor = .lightGray
        status.font = .monospacedSystemFont(ofSize: 13, weight: .regular)
        status.numberOfLines = 0
        status.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(status)
        NSLayoutConstraint.activate([
            status.leadingAnchor.constraint(equalTo: view.safeAreaLayoutGuide.leadingAnchor, constant: 12),
            status.trailingAnchor.constraint(equalTo: view.safeAreaLayoutGuide.trailingAnchor, constant: -12),
            status.topAnchor.constraint(equalTo: view.safeAreaLayoutGuide.topAnchor, constant: 12),
        ])
        checklistView.translatesAutoresizingMaskIntoConstraints = false
        checklistView.isHidden = true
        checklistView.onDetails = { [weak self] in self?.toggleDetails() }
        checklistView.onTap = { [weak self] in self?.refresh() }
        view.addSubview(checklistView)
        // Over the whole screen; with Details open, only as tall as it needs, the terminal below.
        fullChecklist = checklistView.bottomAnchor.constraint(equalTo: view.keyboardLayoutGuide.topAnchor)
        NSLayoutConstraint.activate([
            checklistView.leadingAnchor.constraint(equalTo: view.safeAreaLayoutGuide.leadingAnchor),
            checklistView.trailingAnchor.constraint(equalTo: view.safeAreaLayoutGuide.trailingAnchor),
            checklistView.topAnchor.constraint(equalTo: view.safeAreaLayoutGuide.topAnchor),
            checklistView.bottomAnchor.constraint(lessThanOrEqualTo: view.keyboardLayoutGuide.topAnchor),
            fullChecklist,
        ])
        GuestKernel.sessionExited = { [weak self] pid, status in self?.exited(pid: pid, status: status) }
        start()
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        showKeyboard()
        offerReinstall()
    }

    /// At launch, and on every return to the app.
    func showKeyboard() {
        if checklist != nil && !checklistView.showDetails { terminalView.resignFirstResponder(); return }
        if terminalView.terminal != nil && presentedViewController == nil { terminalView.becomeFirstResponder() }
    }

    // MARK: Setup and sessions

    /// Unpacks the sandbox (first launch only), boots it, and starts Claude. Claude Code's own
    /// setup (base tools, and Claude Code once the user agrees to its download) runs in the Claude
    /// tab, from app-claude, while setup's checklist shows how far it's got.
    private func start() {
        let setup = setupChecklist()
        if !setup.look().complete { open(setup) }
        DispatchQueue.global(qos: .userInitiated).async {
            do {
                try Sandbox.shared.bootstrap()
                DispatchQueue.main.async {
                    do {
                        Sandbox.shared.writeHelpers()
                        try Sandbox.shared.boot()
                        self.booted = true
                        Modules.start()
                        Notifier.shared.start()
                        FileOpener.shared.start(presenter: self)
                        ClaudeInstaller.shared.start()
                        self.launch(.claude)
                        #if DEBUG
                        self.watchDebugInput()
                        #endif
                    } catch {
                        self.failed("Couldn't start the sandbox", error)
                    }
                }
            } catch {
                DispatchQueue.main.async { self.failed("Couldn't start the sandbox", error) }
            }
        }
    }

    /// Shows what couldn't start, instead of any checklist, and offers the way out.
    private func failed(_ title: String, _ error: Error) {
        close()
        failure = (title, error.localizedDescription)
        status.text = "\(title): \(error.localizedDescription)\n\nCheck the free space, then open the app again, or reinstall the sandbox."
        offerReinstall()
    }

    /// After a failure, Reinstall sandbox in a dialog: ⋮ is in the keys bar, which only shows with a terminal.
    private func offerReinstall() {
        guard let (title, detail) = failure, view.window != nil, presentedViewController == nil else { return }
        confirm(title, "\(detail)\n\nCheck the free space, then open the app again. Or reinstall the sandbox: " +
                "everything installed in it is removed and set up again; your login, settings and /workspace are kept.",
                "Reinstall", cancel: "Not now", destructive: true) { [weak self] yes in
            if yes { self?.resetAndQuit() }
        }
    }

    // MARK: Checklists

    /// First-run setup, the same rows as Android's: the app unpacks Alpine and downloads Claude Code
    /// (once the user taps Download); app-setup, in the Claude tab, installs it and then the base
    /// tools. Each row is checked against the guest's own files (fakefs keeps them as real files under
    /// root/data).
    private func setupChecklist() -> Checklist {
        let sandbox = Sandbox.shared, fm = FileManager.default
        func read(_ file: SetupFile) -> String? {
            (try? String(contentsOf: file.url, encoding: .utf8))?.trimmingCharacters(in: .whitespacesAndNewlines)
        }
        let request = { _ = fm.createFile(atPath: SetupFile.request.url.path, contents: nil) }

        let claudeCode = Step("Download and install Claude Code", Self.claudeNotice, .download(request),
                              done: { (try? fm.attributesOfItem(atPath: sandbox.guestFile("/root/.local/bin/claude").path)) != nil })
        claudeCode.progress = { fm.fileExists(atPath: SetupFile.installer.url.path) ? "Installing…" : read(.progress) }
        let base = Step("Install the base tools", "bash, Python, Node.js, git and the usual command-line tools. In the " +
                        "emulator this takes several minutes; keep the app open.", done: { sandbox.hasBaseTools })
        let list = Checklist("Setting up", [Step("Unpack Alpine Linux", done: { sandbox.isBootstrapped }), claudeCode, base])
        // app-claude reports a failure in setup-error and waits for Enter; a Claude tab that's gone
        // (⋮ → Stop) has stopped setup too. What happened is in the Claude tab (Details).
        list.failure = { [weak self] in
            read(.setupError) ?? (self?.booted == true && self?.sessions[.claude]?.running != true ? "Setup stopped." : nil)
        }
        list.retry = { [weak self] in
            guard let self else { return }
            for file in [SetupFile.error, .setupError] { try? fm.removeItem(at: file.url) }
            if !claudeCode.done() { request() }
            if self.sessions[.claude]?.running == true { self.sessions[.claude]?.terminal.sendInput(Data("\r".utf8)) }
            else { self.launch(.claude) }
        }
        return list
    }

    /// Shown before Claude Code is downloaded; the Android app says the same. Claude Code isn't this
    /// app's to hand out: it's Anthropic's, under its own license. So its download is the user's call,
    /// made by a tap, never automatic.
    private static let claudeNotice = "Airplane Mode Code runs Claude Code, but doesn't include it. Claude Code is " +
        "Anthropic's software, distributed separately under its own license (© Anthropic PBC, all rights " +
        "reserved). Its use is subject to Anthropic's legal agreements: " +
        "https://code.claude.com/docs/en/legal-and-compliance\n\nTap Download to get the latest " +
        "version from npm (about 200 MB) and install it here. By downloading it, you accept Anthropic's terms for it."

    /// Shows `list` over the terminal and keeps looking at it, every second, until it's closed.
    func open(_ list: Checklist) {
        checklist = list
        checklistView.showDetails = false
        fullChecklist.isActive = true
        checklistView.isHidden = false
        terminalView.resignFirstResponder()
        checklistTimer?.invalidate()
        checklistTimer = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in self?.refresh() }
        refresh()
    }

    func close() {
        checklist = nil
        checklistTimer?.invalidate()
        checklistTimer = nil
        checklistView.isHidden = true
        showKeyboard()
    }

    private func toggleDetails() {
        checklistView.showDetails.toggle()
        fullChecklist.isActive = !checklistView.showDetails
        refresh()
        showKeyboard()
    }

    /// Draws the checklist as it now stands. Setup's closes once it's done (Claude Code starts in the
    /// Claude tab); a module's stays, with its buttons, until the user leaves it.
    func refresh() {
        guard let list = checklist else { return }
        let look = list.look()
        if list.module == nil && look.complete { return close() }
        checklistView.show(list, look, actions: checklistActions(list, look))
    }

    /// A module's list's buttons at the foot, as on Android; setup's has none.
    func checklistActions(_ list: Checklist, _ look: Checklist.Look) -> [(String, () -> Void)] {
        guard let module = list.module else { return [] }
        // Finished: just Done. Unfinished: leave it for later, or don't want it after all.
        if look.complete { return [("Done", { [weak self] in self?.close(); self?.offerRestart(module) })] }
        return [("Turn off", { [weak self] in self?.setModule(module, on: false) }), ("Later", { [weak self] in self?.close() })]
    }

    /// Setup's checklist is showing: until it's done, the rest of the app waits.
    var settingUp: Bool { checklist != nil && checklist?.module == nil }

    /// Starts `tab` in a fresh session (ending its old one, if any) and shows it.
    func launch(_ tab: Tab) {
        guard booted else { return }
        if let old = sessions[tab] {
            sessions[tab] = nil   // its exit, when it comes, is no longer news
            if old.running {
                GuestKernel.signalSession(old.pid, signal: SIGKILL)
                old.terminal.destroy()   // a finished one was already (see exited)
            }
        }
        autocorrect?.forget()
        var pid: Int32 = 0
        do {
            let terminal = try GuestKernel.startSession(tab.argv, environment: Sandbox.shared.environment, pid: &pid)
            terminal.inputFilter = { [weak self] input in self?.filter(input, for: tab) ?? input }
            sessions[tab] = Session(terminal: terminal, pid: pid)
        } catch {
            return failed("Couldn't start the \(tab.title) tab", error)
        }
        failure = nil
        status.text = nil
        show(tab)
        KeepAlive.shared.sessionsRunning(true)
        KeepAlive.shared.touch()
    }

    /// Switches the screen to `tab`, starting its session the first time. The other keeps running.
    func show(_ tab: Tab) {
        if checklist?.module != nil { close() }   // a module's list: as if Later
        autocorrect?.forget()
        shown = tab
        guard let session = sessions[tab] else { return launch(tab) }
        terminalView.terminal = session.terminal
        showKeyboard()
    }

    /// Ends both sessions, and whatever any module has running (⋮ → Stop); Enter starts one again.
    func stopAll() {
        for (_, s) in sessions where s.running { GuestKernel.signalSession(s.pid, signal: SIGKILL) }
        for module in Modules.all { module.stop() }
    }

    /// A session's leader exited. Its screen starts over (scrollback is kept) with normal terminal
    /// state and a plain notice, as on Android: Claude's TUI may have left anything on it.
    private func exited(pid: Int32, status: Int32) {
        guard let tab = sessions.first(where: { $0.value.pid == pid })?.key else { return }
        sessions[tab]?.running = false
        KeepAlive.shared.sessionsRunning(sessions.values.contains { $0.running })
        let signal = status & 0x7f, code = (status >> 8) & 0xff
        let how = signal != 0 ? "was stopped" : code == 0 ? "exited" : "exited with code \(code)"
        let notice = "\u{1b}[?1049l\u{1b}[0m\u{1b}[?25h\u{1b}[2J\u{1b}[H\(tab.noun) \(how). Press Enter to start it again.\r\n"
        let bytes = Array(notice.utf8)
        guard let terminal = sessions[tab]?.terminal else { return }
        _ = terminal.sendOutput(bytes, length: Int32(bytes.count))
        // The emulator finds terminals by pty number, and the next session may get this one's: let
        // go of it now, so that session gets a terminal of its own. This one stays on screen.
        terminal.destroy()
    }

    // MARK: Input

    /// Every keyboard input to a terminal comes through here first: a finished session restarts on
    /// Enter; Claude's prompt gets autocorrect (⋮ → Autocorrect, on by default), the shell never does.
    private func filter(_ input: Data, for tab: Tab) -> Data? {
        guard let session = sessions[tab] else { return nil }
        if !session.running {
            if input.contains(13) { DispatchQueue.main.async { self.launch(tab) } }
            return nil
        }
        guard tab == .claude, autocorrecting, let text = String(data: input, encoding: .utf8) else { return input }
        let fixer = autocorrect ?? Autocorrect()
        autocorrect = fixer
        return Data(fixer.filter(text).utf8)
    }

    /// The keys bar's keys: the word being typed is unknown after any of them.
    func send(_ text: String) {
        autocorrect?.forget()
        sessions[shown]?.terminal.sendRawInput(Data(text.utf8))
    }

    func arrow(_ direction: Character) {
        guard let terminal = sessions[shown]?.terminal, let ascii = direction.asciiValue else { return }
        send(terminal.arrow(CChar(ascii)))
    }

    func paste(_ text: String) {
        autocorrect?.forget()
        guard let terminal = sessions[shown]?.terminal else { return }
        guard let sequence = ISHPasteSequence(text, terminal.bracketedPasteEnabled) else { return }
        terminal.sendRawInput(Data(sequence.utf8))
    }


    @objc private func pinched(_ pinch: UIPinchGestureRecognizer) {
        guard pinch.state == .changed, !Self.pinchSlack.contains(pinch.scale) else { return }
        let prefs = UserPreferences.shared()
        let size = prefs.fontSize.intValue + (pinch.scale > 1 ? 1 : -1)
        prefs.fontSize = NSNumber(value: min(Self.fontSizes.upperBound, max(Self.fontSizes.lowerBound, size)))
        terminalView.updateStyle()
        pinch.scale = 1
    }
}

extension TerminalController: UIGestureRecognizerDelegate {
    func gestureRecognizer(_ g: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { true }
}
