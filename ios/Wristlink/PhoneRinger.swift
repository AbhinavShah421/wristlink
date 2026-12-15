import AVFoundation
import UserNotifications

/// Rings the iPhone when the watch asks "find my iPhone".
///
/// Plays a looping sound (works even in silent mode while the app may play audio) and also posts a
/// notification with a sound, which is what you get if iOS does not let the app start audio.
final class PhoneRinger: ObservableObject {
    @Published private(set) var isRinging = false

    private var player: AVAudioPlayer?
    private var timeout: DispatchWorkItem?
    private static let notificationId = "find-my-iphone"

    /// Called when ringing stops by itself after a minute.
    var onTimeout: (() -> Void)?

    func start() {
        guard !isRinging else { return }
        isRinging = true

        let content = UNMutableNotificationContent()
        content.title = "Find my iPhone"
        content.body = "Your watch is looking for this iPhone."
        content.sound = UNNotificationSound(named: UNNotificationSoundName(rawValue: "find.wav"))
        UNUserNotificationCenter.current().add(
            UNNotificationRequest(identifier: Self.notificationId, content: content, trigger: nil)
        )

        if let url = Bundle.main.url(forResource: "find", withExtension: "wav") {
            do {
                try AVAudioSession.sharedInstance().setCategory(.playback, mode: .default)
                try AVAudioSession.sharedInstance().setActive(true)
                let p = try AVAudioPlayer(contentsOf: url)
                p.numberOfLoops = -1
                p.play()
                player = p
            } catch {
                // The notification sound above still plays.
            }
        }

        let work = DispatchWorkItem { [weak self] in
            self?.stop()
            self?.onTimeout?()
        }
        timeout = work
        DispatchQueue.main.asyncAfter(deadline: .now() + 60, execute: work)
    }

    func stop() {
        timeout?.cancel()
        timeout = nil
        player?.stop()
        player = nil
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        let center = UNUserNotificationCenter.current()
        center.removeDeliveredNotifications(withIdentifiers: [Self.notificationId])
        center.removePendingNotificationRequests(withIdentifiers: [Self.notificationId])
        isRinging = false
    }
}
