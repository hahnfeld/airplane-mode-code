import CryptoKit
import UIKit

/// Installs the latest Claude Code, when setup's checklist asks (the user tapped Download).
/// The official linux-arm64-musl build of npm's current release is downloaded, what `npm install`
/// would fetch on a laptop, and checked against the sha512 npm publishes for it. Its `claude` is
/// handed to the guest as /usr/local/dl/claude-installer, whose own `claude install` sets up the
/// native install in /root. From there Claude Code keeps itself up to date. As on Android.
/// Main thread only, the session's callbacks too; the hashing and unpacking run off it.
final class ClaudeInstaller: NSObject, URLSessionDownloadDelegate {
    static let shared = ClaudeInstaller()
    private static let npmLatest = URL(string: "https://registry.npmjs.org/@anthropic-ai/claude-code-linux-arm64-musl/latest")!

    private var watcher: DirectoryWatcher?
    private var running = false
    private var version = ""
    private var expected = ""
    private var nextReport: Int64 = 0
    private var finished: ((Result<URL, Error>) -> Void)?
    private lazy var session = URLSession(configuration: .default, delegate: self, delegateQueue: .main)
    private var dl: URL { Sandbox.shared.downloads }

    func start() {
        guard watcher == nil else { return }
        // A download this process isn't running was cut short (the app was killed mid-way): its last
        // progress line would keep app-setup waiting for it, so setup asks again instead.
        try? FileManager.default.removeItem(at: SetupFile.progress.url)
        watcher = DirectoryWatcher(dl) { [weak self] in
            guard let self else { return }
            let request = SetupFile.request.url
            guard FileManager.default.fileExists(atPath: request.path) else { return }
            try? FileManager.default.removeItem(at: request)   // even while downloading: one download answers it
            if !self.running { self.install() }
        }
    }

    private func install() {
        let installer = SetupFile.installer.url
        if FileManager.default.fileExists(atPath: installer.path) { return }   // downloaded already
        running = true
        // A minute or so more if the user leaves mid-download; Keep running in background does the rest.
        let task = UIApplication.shared.beginBackgroundTask(withName: "Claude Code download")
        func done(_ error: Error?) {
            if let error { try? "Downloading Claude Code failed: \(error.localizedDescription)".write(to: SetupFile.error.url, atomically: true, encoding: .utf8) }
            running = false
            UIApplication.shared.endBackgroundTask(task)
        }
        report("Looking up the latest Claude Code…")
        session.dataTask(with: Self.npmLatest) { data, _, error in
            guard let data, let meta = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any],
                  let version = meta["version"] as? String, let dist = meta["dist"] as? [String: Any],
                  let integrity = dist["integrity"] as? String, integrity.hasPrefix("sha512-"),
                  let tarball = (dist["tarball"] as? String).flatMap(URL.init(string:)), tarball.scheme == "https"
            else { return done(error ?? InstallError("npm's answer wasn't what was expected")) }
            self.version = version
            self.expected = String(integrity.dropFirst("sha512-".count))
            self.nextReport = 0
            self.finished = { result in
                // Hashing and unpacking a few hundred MB: off the main queue.
                DispatchQueue.global(qos: .userInitiated).async {
                    let error: Error?
                    do { try self.unpack(try result.get(), to: installer); error = nil } catch let e { error = e }
                    DispatchQueue.main.async { done(error) }
                }
            }
            self.report("Downloading Claude Code \(version)…")
            self.session.downloadTask(with: tarball).resume()
        }.resume()
    }

    /// Checks the archive's sha512 and copies `package/claude` out of it, to `installer` last
    /// (app-setup waits for that name).
    private func unpack(_ archive: URL, to installer: URL) throws {
        defer { try? FileManager.default.removeItem(at: archive) }
        report("Checking the download…")
        guard try sha512(archive) == expected else { throw InstallError("the download failed verification (sha512 mismatch)") }
        let part = dl.appendingPathComponent(".claude-installer.part")
        try? FileManager.default.removeItem(at: part)
        try GuestKernel.extractEntry("package/claude", fromArchive: archive.path, to: part.path)
        try FileManager.default.moveItem(at: part, to: installer)
    }

    private func sha512(_ file: URL) throws -> String {
        let handle = try FileHandle(forReadingFrom: file)
        defer { try? handle.close() }
        var hash = SHA512()
        while let chunk = try handle.read(upToCount: 1 << 20), !chunk.isEmpty { hash.update(data: chunk) }
        return Data(hash.finalize()).base64EncodedString()
    }

    /// What app-setup shows while it waits.
    private func report(_ line: String) {
        try? line.write(to: SetupFile.progress.url, atomically: true, encoding: .utf8)
    }

    func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask, didWriteData _: Int64,
                    totalBytesWritten: Int64, totalBytesExpectedToWrite total: Int64) {
        guard totalBytesWritten >= nextReport else { return }
        nextReport = totalBytesWritten + (5 << 20)
        report("Downloading Claude Code \(version): \(totalBytesWritten >> 20) MB" + (total > 0 ? " of \(total >> 20)" : ""))
    }

    func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask, didFinishDownloadingTo location: URL) {
        // The file at `location` is gone once this returns.
        let kept = dl.appendingPathComponent(".claude.tgz")
        try? FileManager.default.removeItem(at: kept)
        let code = (downloadTask.response as? HTTPURLResponse)?.statusCode ?? 0
        if code != 200 { finished?(.failure(InstallError("npm answered HTTP \(code)"))); finished = nil; return }
        do {
            try FileManager.default.moveItem(at: location, to: kept)
            finished?(.success(kept))
        } catch {
            finished?(.failure(error))
        }
        finished = nil
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        guard let error, task is URLSessionDownloadTask else { return }
        finished?(.failure(error))
        finished = nil
    }
}

struct InstallError: LocalizedError {
    let errorDescription: String?
    init(_ message: String) { errorDescription = message }
}
