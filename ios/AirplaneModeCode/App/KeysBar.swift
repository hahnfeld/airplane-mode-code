import UIKit

/// The row of keys a phone keyboard lacks, above the keyboard: esc tab ⇧tab ctrl ← ↑ ↓ → 🎤 ⋮.
final class KeysBar: UIInputView {
    let ctrl = UIButton(type: .custom)

    init(controller: TerminalController) {
        super.init(frame: CGRect(x: 0, y: 0, width: 0, height: 44), inputViewStyle: .default)
        allowsSelfSizing = true
        backgroundColor = Colors.bar
        weak let c = controller
        func key(_ label: String, _ button: UIButton = UIButton(type: .custom), action: @escaping () -> Void) -> UIButton {
            button.setTitle(label, for: .normal)
            button.setTitleColor(.lightGray, for: .normal)
            button.setTitleColor(.white, for: .highlighted)
            button.titleLabel?.font = .systemFont(ofSize: 17)
            button.titleLabel?.adjustsFontSizeToFitWidth = true   // ⇧tab, on a narrow phone
            button.titleLabel?.minimumScaleFactor = 0.6
            button.addAction(UIAction { _ in action() }, for: .touchUpInside)
            return button
        }
        let menu = key("⋮") {}
        menu.menu = UIMenu(children: [UIDeferredMenuElement.uncached { done in done(c?.menu().children ?? []) }])
        menu.showsMenuAsPrimaryAction = true
        menu.preferredMenuElementOrder = .fixed   // as listed, the other tab first, as on Android
        ctrl.setTitleColor(Colors.accent, for: .selected)
        let row = UIStackView(arrangedSubviews: [
            key("esc") { c?.send("\u{1b}") },
            key("tab") { c?.send("\t") },
            key("⇧tab") { c?.send("\u{1b}[Z") },   // Claude Code's mode switch
            key("ctrl", ctrl) { [ctrl] in ctrl.isSelected.toggle() },   // sticky: applies to the next key typed
            key("←") { c?.arrow("D") },
            key("↑") { c?.arrow("A") },
            key("↓") { c?.arrow("B") },
            key("→") { c?.arrow("C") },
            key("🎤") { c?.listen() },
            menu,
        ])
        row.distribution = .fillEqually
        row.translatesAutoresizingMaskIntoConstraints = false
        addSubview(row)
        NSLayoutConstraint.activate([
            row.leadingAnchor.constraint(equalTo: safeAreaLayoutGuide.leadingAnchor),
            row.trailingAnchor.constraint(equalTo: safeAreaLayoutGuide.trailingAnchor),
            row.topAnchor.constraint(equalTo: topAnchor),
            row.heightAnchor.constraint(equalToConstant: 44),
            row.bottomAnchor.constraint(equalTo: bottomAnchor),
        ])
    }

    required init?(coder: NSCoder) { fatalError() }
}
