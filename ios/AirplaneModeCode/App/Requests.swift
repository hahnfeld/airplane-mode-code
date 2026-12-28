import Foundation

/// Calls `changed` on the main queue whenever an entry is added to, removed from or renamed in `dir`.
final class DirectoryWatcher {
    private let source: DispatchSourceFileSystemObject

    init?(_ dir: URL, changed: @escaping () -> Void) {
        let fd = open(dir.path, O_EVTONLY)
        if fd < 0 { return nil }
        source = DispatchSource.makeFileSystemObjectSource(fileDescriptor: fd, eventMask: .write, queue: .main)
        source.setEventHandler(handler: changed)
        source.setCancelHandler { close(fd) }
        source.resume()
        changed()   // anything left from before the watch started
    }

    deinit { source.cancel() }
}

/// Reads a request file and removes it. Anything in the sandbox can write these, so only a small
/// regular file is read: not a link (to /dev/zero, say), a pipe that would block, or a huge file. The
/// checks are on what was opened, so nothing swapped in between can get past them.
func take(_ file: URL) -> Data? {
    defer { unlink(file.path) }
    let fd = open(file.path, O_RDONLY | O_NOFOLLOW | O_NONBLOCK)
    if fd < 0 { return nil }
    let handle = FileHandle(fileDescriptor: fd, closeOnDealloc: true)
    var st = stat()
    guard fstat(fd, &st) == 0, st.st_mode & S_IFMT == S_IFREG,
          let data = try? handle.read(upToCount: (1 << 16) + 1), data.count <= 1 << 16 else { return nil }
    return data
}

/// The sandbox's requests to the app: files in /root/.app-requests, each name to its handler, with one
/// watcher for the folder (Android's SessionService has the same table). Anything else there, such as
/// a request still being written under another name, is left alone.
enum Requests {
    private static var handlers: [String: (Data) -> Void] = [:]
    private static var watcher: DirectoryWatcher?

    static func handle(_ name: String, with handler: @escaping (Data) -> Void) {
        handlers[name] = handler
        if watcher == nil { watcher = DirectoryWatcher(Sandbox.shared.requests, changed: scan) } else { scan() }
    }

    private static func scan() {
        for (name, handler) in handlers {
            let file = Sandbox.shared.requests.appendingPathComponent(name)
            if FileManager.default.fileExists(atPath: file.path), let data = take(file) { handler(data) }
        }
    }
}
