import SwiftUI
import UserNotifications

/// Owns the Bluetooth link. Created at launch even when iOS relaunches the app in the background
/// for Bluetooth state restoration (when no UI is shown).
final class AppDelegate: NSObject, UIApplicationDelegate, ObservableObject {
    let link = WatchLink()
    let ringer = PhoneRinger()
    let health = HealthSync()
    let contacts = ContactsSync()
    let camera = CameraController()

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
        health.send = { [weak self] message in self?.link.send(message) ?? false }
        contacts.send = { [weak self] message in self?.link.send(message) ?? false }
        contacts.maxWriteLength = { [weak self] in self?.link.maxWriteLength ?? 20 }
        camera.onStateChange = { [weak self] open in self?.link.send(.cameraState(open: open)) }
        camera.onResult = { [weak self] ok in self?.link.send(.cameraResult(ok: ok)) }
        link.onConnected = { [weak self] name in
            guard let self else { return }
            self.health.watchName = name
            self.health.syncNow()
            if self.camera.isRunning { self.link.send(.cameraState(open: true)) }
        }
        link.onDisconnected = { [weak self] in self?.contacts.watchDisconnected() }
        // HealthKit refuses writes while the iPhone is locked; retry once it is unlocked.
        NotificationCenter.default.addObserver(
            forName: UIApplication.protectedDataDidBecomeAvailableNotification, object: nil, queue: .main
        ) { [weak self] _ in self?.health.syncNow() }
        return true
    }

    private func handle(_ message: WireMessage) {
        switch message {
        case .findDeviceStart:
            ringer.start()
        case .findDeviceStop:
            ringer.stop()
            findingWatch = false // the watch was found
        case .healthBatch, .healthSyncDone, .healthDataAvailable:
            health.handle(message)
        case .contactsState:
            contacts.handle(message)
        case let .cameraShutter(delay):
            camera.capture(after: Int(delay))
        case .cameraSwitch:
            camera.switchCamera()
        case .statusRequest, .watchStatus, .healthSyncRequest, .healthAck, .contactsBegin, .contactsChunk,
             .contactsEnd, .cameraState, .cameraResult:
            break // phone → watch only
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
            ContentView(app: appDelegate, link: appDelegate.link, ringer: appDelegate.ringer,
                        health: appDelegate.health, contacts: appDelegate.contacts)
        }
    }
}
