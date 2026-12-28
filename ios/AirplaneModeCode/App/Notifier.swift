import UIKit
import UserNotifications

/// Claude Code's hooks (app-settings.json, through app-notify) write each event to
/// /root/.app-requests/notify-request.
/// Stop notifies only for turns that ran a minute or more; Notification does when Claude needs
/// something (permission, a question), but not its idle "waiting for your input" reminder, which
/// would ping after every reply. Nothing is posted while the app is on screen.
final class Notifier {
    static let shared = Notifier()
    private var turnStarted = Date.distantFuture   // unknown start: never counts as long

    func start() {
        Requests.handle("notify-request") { [weak self] data in
            guard let event = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else { return }
            self?.onHook(event)
        }
    }

    /// Asked when Keep running in background is turned on: only then can Claude finish (and
    /// notify) while the app is away.
    func requestPermission() {
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { _, _ in }
    }

    private func onHook(_ event: [String: Any]) {
        let message: String
        switch event["hook_event_name"] as? String {
        case "UserPromptSubmit":
            turnStarted = Date()
            KeepAlive.shared.claudeTurn(running: true)
            return
        case "Stop":
            KeepAlive.shared.claudeTurn(running: false)
            let took = Date().timeIntervalSince(turnStarted)
            turnStarted = .distantFuture
            if took < 60 { return }
            message = "Claude has finished"
        default:
            if event["notification_type"] as? String == "idle_prompt" { return }
            guard let text = event["message"] as? String, !text.trimmingCharacters(in: .whitespaces).isEmpty else { return }
            message = text
        }
        if UIApplication.shared.applicationState == .active { return }   // on screen: Claude's own UI says it
        let content = UNMutableNotificationContent()
        content.title = "Claude Code"   // fixed: the sandbox writes these events, and could pose as another app
        content.body = String(message.prefix(200))
        content.sound = .default
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: "claude", content: content, trigger: nil))
    }

    /// Back in the app: Claude's alert has done its job.
    func clear() {
        UNUserNotificationCenter.current().removeDeliveredNotifications(withIdentifiers: ["claude"])
    }
}
