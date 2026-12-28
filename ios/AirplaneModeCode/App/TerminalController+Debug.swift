#if DEBUG
import UIKit

private var debugWatcher: DirectoryWatcher?

/// Simulator testing, where nothing can type or tap. Files written to Library/Sandbox/debug/ (in the
/// app's container, on the Mac): `type` is typed into the terminal that's showing, as the
/// keyboard would (through autocorrect and Enter-to-restart); `menu` taps the button it names in the
/// dialog showing or the checklist showing, or else picks the ⋮ item it names.
extension TerminalController {
    func watchDebugInput() {
        let dir = Sandbox.shared.root.deletingLastPathComponent().appendingPathComponent("debug")
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let typed = dir.appendingPathComponent("type"), picked = dir.appendingPathComponent("menu")
        debugWatcher = DirectoryWatcher(dir) { [weak self] in
            guard let self else { return }
            if FileManager.default.fileExists(atPath: typed.path), let data = take(typed) {
                self.sessions[self.shown]?.terminal.sendInput(data)
            }
            if FileManager.default.fileExists(atPath: picked.path), let data = take(picked),
               let title = String(data: data, encoding: .utf8)?.trimmingCharacters(in: .whitespacesAndNewlines) {
                self.pick(title)
            }
        }
    }

    private func pick(_ title: String) {
        // A button of the dialog showing, if there is one (UIKit has no public way to tap it).
        if let alert = presentedViewController as? UIAlertController,
           let action = alert.actions.first(where: { $0.title == title }),
           let handler = action.value(forKey: "handler") {
            typealias Handler = @convention(block) (UIAlertAction) -> Void
            let run = unsafeBitCast(handler as AnyObject, to: Handler.self)
            alert.dismiss(animated: false) { run(action) }
        } else if let list = checklist, case let look = list.look(),
                  let button = (list.steps.indices.flatMap { list.row($0, look).buttons } +
                                checklistActions(list, look)).first(where: { $0.0 == title }) {
            button.1()   // a checklist's button
            refresh()
        } else if let item = (menuItems() + moduleItems()).first(where: { $0.title == title }) {
            item.run()
        }
    }
}
#endif
