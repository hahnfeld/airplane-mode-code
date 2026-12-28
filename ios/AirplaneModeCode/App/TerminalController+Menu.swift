import UIKit

/// ⋮'s items, in order: title, checked (nil when it isn't a toggle), action.
typealias MenuItem = (title: String, checked: Bool?, run: () -> Void)

/// ⋮, and the questions and notices the app puts on screen.
extension TerminalController {
    /// ⋮'s items, in order; `menu` puts Modules before the last.
    func menuItems() -> [MenuItem] {
        let other: Tab = shown == .claude ? .shell : .claude
        return [
            (other.title, nil, { [weak self] in self?.show(other) }),
            ("Restart \(shown.title)", nil, { [weak self] in self.map { $0.launch($0.shown) } }),
            ("Stop", nil, { [weak self] in self?.stopAll() }),
            ("Autocorrect", autocorrecting, { [weak self] in
                guard let self else { return }
                self.autocorrect?.forget()
                UserDefaults.standard.set(!self.autocorrecting, forKey: Self.autocorrectKey)
            }),
            ("Keep running in background", KeepAlive.shared.enabled, { [weak self] in self?.setKeepAlive(!KeepAlive.shared.enabled) }),
            ("Reinstall sandbox", nil, { [weak self] in self?.reinstall() }),
        ]
    }

    /// ⋮ → Modules: every module, checked once it's on and its checklist is done. Until then a tap
    /// opens the checklist again.
    func moduleItems() -> [MenuItem] {
        Modules.all.map { module in
            let ready = Modules.isOn(module) && module.isReady
            return (module.title, ready, { [weak self] in self?.setModule(module, on: !ready) })
        }
    }

    func menu() -> UIMenu {
        func action(_ item: MenuItem, _ attributes: UIMenuElement.Attributes = []) -> UIAction {
            UIAction(title: item.title, attributes: attributes, state: item.checked == true ? .on : .off) { _ in item.run() }
        }
        let items = menuItems()
        // While setup's checklist shows, only what can't get in its way: Stop, and starting over.
        if settingUp { return UIMenu(children: items.filter { $0.title == "Stop" || $0.title == "Reinstall sandbox" }.map { action($0) }) }
        return UIMenu(children: items.dropLast().map { action($0) } + [
            UIMenu(title: "Modules", children: moduleItems().map { action($0) }),
            action(items[items.count - 1], .destructive),   // Reinstall sandbox
        ])
    }

    /// ⋮ → Modules → a module: on, with its checklist (as on Android); off once the user says so.
    /// Either way Claude learns of it when it next starts: its brief is read at launch.
    func setModule(_ module: AppModule, on: Bool) {
        guard !settingUp else { return }
        guard !on else {
            Modules.set(module, on: true)
            return open(Checklist("Turning on \(module.title)", module.steps(), module: module))
        }
        let message = ["Claude stops seeing its commands when it next starts.", module.offNote].compactMap { $0 }
        confirm("Turn off \(module.title)?", message.joined(separator: " "), "Turn off") { [weak self] off in
            guard off, let self else { return }
            Modules.set(module, on: false)
            if self.checklist?.module === module { self.close() }
            self.offerRestart(module)
        }
    }

    /// Claude reads its brief when it starts, so it learns of a module turned on (its list done) or off
    /// then. The same question either way, as on Android.
    func offerRestart(_ module: AppModule) {
        confirm("\(module.title) is \(Modules.isOn(module) ? "on" : "off")", "Claude finds out when it next starts. " +
                "Restart Claude now? That ends this conversation; claude --continue picks it up again.",
                "Restart Claude", cancel: "Later") { [weak self] restart in
            if restart { self?.launch(.claude) }
        }
    }

    func setKeepAlive(_ on: Bool) {
        let keepAlive = KeepAlive.shared
        guard on else { keepAlive.enabled = false; return }
        keepAlive.turnOn()
        if keepAlive.denied {
            alert("Location is off", "The app stays awake in the background by receiving location updates (the " +
                  "coarsest kind, never stored or sent anywhere). Allow location for it in Settings → " +
                  "Air Mode Code → Location, then come back.")
        } else {
            alert("Keep running in background", "While a session runs, the app now keeps going when you leave " +
                  "it, so Claude can finish a task (or, with Phone Use, work other apps). iOS shows the location " +
                  "indicator meanwhile; the app only asks for location to stay awake, and doesn't keep or " +
                  "send it. It uses more battery: turn it off here when you don't need it.")
        }
    }

    private func reinstall() {
        confirm("Reinstall sandbox?", "Everything installed in the sandbox is removed, the latest Claude Code is " +
                "installed again, and every module turns off. Your login, settings and /workspace are kept. The " +
                "app closes; open it again to set up.", "Reinstall", destructive: true) { [weak self] yes in
            if yes { self?.resetAndQuit() }
        }
    }

    /// Reinstall sandbox: every module off (a clean start, as on Android), and a fresh sandbox at the
    /// next launch. The emulator holds the old root until the process ends, so the app quits.
    func resetAndQuit() {
        for module in Modules.enabled { Modules.set(module, on: false) }
        Sandbox.shared.requestReset()
        exit(0)
    }

    func listen() {
        autocorrect?.forget()
        let voice = VoiceController { [weak self] text in
            if let text { self?.paste(text) }
            self?.showKeyboard()
        }
        if let sheet = voice.sheetPresentationController {
            sheet.detents = [.medium()]
            sheet.prefersGrabberVisible = true
        }
        present(voice, animated: true)
    }

    func alert(_ title: String, _ message: String) {
        let a = UIAlertController(title: title, message: message, preferredStyle: .alert)
        a.addAction(UIAlertAction(title: "OK", style: .default) { [weak self] _ in self?.showKeyboard() })
        present(a, animated: true)
    }

    /// A yes-or-no question; `answer` gets which.
    func confirm(_ title: String, _ message: String, _ yes: String, cancel: String = "Cancel",
                 destructive: Bool = false, answer: @escaping (Bool) -> Void) {
        let a = UIAlertController(title: title, message: message, preferredStyle: .alert)
        a.addAction(UIAlertAction(title: cancel, style: .cancel) { [weak self] _ in self?.showKeyboard(); answer(false) })
        a.addAction(UIAlertAction(title: yes, style: destructive ? .destructive : .default) { [weak self] _ in
            self?.showKeyboard()
            answer(true)
        })
        present(a, animated: true)
    }
}
