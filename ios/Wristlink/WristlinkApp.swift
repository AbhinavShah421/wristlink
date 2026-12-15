import SwiftUI
import UserNotifications

/// Owns the Bluetooth link. Created at launch even when iOS relaunches the app in the background
/// for Bluetooth state restoration (when no UI is shown).
final class AppDelegate: NSObject, UIApplicationDelegate, ObservableObject {
    let link = WatchLink()
    let ringer = PhoneRinger()

    /// True while this iPhone is asking the watch to ring.
    @Published var findingWatch = false

    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        UNUserNotificationCenter.current().delegate = self
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { _, _ in }

        link.onMessage = { [weak self] message in self?.handle(message) }
        ringer.onTimeout = { [weak self] in self?.link.send(.findDeviceStop) }
        return true
    }

    private func handle(_ message: WireMessage) {
        switch message {
        case .findDeviceStart:
            ringer.start()
        case .findDeviceStop:
            ringer.stop()
            findingWatch = false // the watch was found
        case .statusRequest, .watchStatus:
            break
        }
    }

    func setFindingWatch(_ start: Bool) {
        if link.send(start ? .findDeviceStart : .findDeviceStop) {
            findingWatch = start
        } else {
            findingWatch = false
        }
    }

    /// Stop ringing here and tell the watch its user found the iPhone.
    func stopRinging() {
        ringer.stop()
        link.send(.findDeviceStop)
    }
}

extension AppDelegate: UNUserNotificationCenterDelegate {
    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        completionHandler([.banner, .sound])
    }

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse,
        withCompletionHandler completionHandler: @escaping () -> Void
    ) {
        stopRinging() // tapping the "Find my iPhone" notification means it was found
        completionHandler()
    }
}

@main
struct WristlinkApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate

    var body: some Scene {
        WindowGroup {
            ContentView(app: appDelegate, link: appDelegate.link, ringer: appDelegate.ringer)
        }
    }
}
