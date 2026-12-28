import UIKit

/// The app's colours, the Android app's. The background is the terminal's own (UserPreferences.m,
/// which hands it to hterm), so the screens around the terminal match it.
enum Colors {
    static let background = UIColor(hex: UserPreferences.shared().backgroundColor)
    static let bar = UIColor(hex: "#1D1A15")
    static let accent = UIColor(hex: "#E07A3A")
    /// A checklist row's ✓ and ✗.
    static let done = UIColor(hex: "#7DB342")
    static let failed = UIColor(hex: "#E6544A")
}

private extension UIColor {
    /// From "#RRGGBB".
    convenience init(hex: String) {
        let rgb = UInt32(hex.dropFirst(), radix: 16) ?? 0
        self.init(red: CGFloat(rgb >> 16 & 0xFF) / 255, green: CGFloat(rgb >> 8 & 0xFF) / 255,
                  blue: CGFloat(rgb & 0xFF) / 255, alpha: 1)
    }
}
