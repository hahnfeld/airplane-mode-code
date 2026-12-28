import QuickLook
import UIKit

/// xdg-open on a file: /root/.app-requests/open-request names it, and it opens in iOS's preview, whose share
/// button hands it to the app the user picks. Never to an app chosen for them, since anything in the
/// sandbox can call xdg-open; hidden files (logins, keys) aren't handed out.
final class FileOpener: NSObject, QLPreviewControllerDataSource {
    static let shared = FileOpener()
    private weak var presenter: UIViewController?
    private var file: URL?

    func start(presenter: UIViewController) {
        self.presenter = presenter
        Requests.handle("open-request") { [weak self] data in
            guard let guest = String(data: data, encoding: .utf8)?.trimmingCharacters(in: .whitespacesAndNewlines) else { return }
            self?.open(guest)
        }
    }

    /// Only a file the sandbox can see, and nothing hidden on the way to it, as named or after its links
    /// are followed: a link in /workspace can't hand out /root/.claude/.credentials.json.
    private func open(_ guest: String) {
        func hidden<S: StringProtocol>(_ path: S) -> Bool { path.split(separator: "/").contains { $0.hasPrefix(".") } }
        guard guest.hasPrefix("/"), !hidden(guest) else { return }
        let file = Sandbox.shared.hostFile(guest).resolvingSymlinksInPath()
        let fm = FileManager.default
        var isDir: ObjCBool = false
        guard let root = Sandbox.shared.visible.map({ $0.resolvingSymlinksInPath().path + "/" }).first(where: file.path.hasPrefix),
              !hidden(file.path.dropFirst(root.count)),
              fm.fileExists(atPath: file.path, isDirectory: &isDir), !isDir.boolValue,
              var top = presenter else { return }
        while let shown = top.presentedViewController { top = shown }
        self.file = file
        let preview = QLPreviewController()
        preview.dataSource = self
        top.present(preview, animated: true)
    }

    func numberOfPreviewItems(in _: QLPreviewController) -> Int { file == nil ? 0 : 1 }
    func previewController(_: QLPreviewController, previewItemAt _: Int) -> QLPreviewItem { file! as NSURL }
}
