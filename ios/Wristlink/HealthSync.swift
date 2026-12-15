import Foundation
import HealthKit

/// Copies heart rate, steps and distance recorded on the watch into Apple Health.
///
/// Sync is pull-based: we ask the watch for records after the last id we saved, collect the
/// batches, save them, then acknowledge so the watch can delete them. Every sample carries a
/// HealthKit sync identifier, so re-sending the same record never creates duplicates.
final class HealthSync: ObservableObject {
    @Published private(set) var isAuthorized = false
    @Published private(set) var isSyncing = false
    @Published private(set) var lastSync: Date?
    @Published private(set) var savedTotal: Int
    @Published private(set) var lastError: String?

    /// Sends a message to the watch; returns false when it is not connected.
    var send: ((WireMessage) -> Bool)?
    var watchName = "Wear OS watch"

    private let store = HKHealthStore()
    private var pending: [HKQuantitySample] = []
    private var timeout: DispatchWorkItem?

    private let defaults = UserDefaults.standard
    private static let lastIdKey = "health.lastId"
    private static let lastSyncKey = "health.lastSync"
    private static let savedTotalKey = "health.savedTotal"

    private var lastId: UInt32 {
        get { UInt32(truncatingIfNeeded: defaults.integer(forKey: Self.lastIdKey)) }
        set { defaults.set(Int(newValue), forKey: Self.lastIdKey) }
    }

    private static let shareTypes: Set<HKSampleType> = {
        let identifiers: [HKQuantityTypeIdentifier] = [.heartRate, .stepCount, .distanceWalkingRunning]
        var types = Set<HKSampleType>()
        for id in identifiers {
            if let type = HKQuantityType.quantityType(forIdentifier: id) { types.insert(type) }
        }
        return types
    }()

    init() {
        savedTotal = UserDefaults.standard.integer(forKey: Self.savedTotalKey)
        lastSync = UserDefaults.standard.object(forKey: Self.lastSyncKey) as? Date
        refreshAuthorization()
    }

    var isAvailable: Bool { HKHealthStore.isHealthDataAvailable() }

    func refreshAuthorization() {
        isAuthorized = isAvailable && Self.shareTypes.allSatisfy { store.authorizationStatus(for: $0) == .sharingAuthorized }
    }

    func requestAuthorization() {
        guard isAvailable else {
            lastError = "Apple Health is not available on this device."
            return
        }
        store.requestAuthorization(toShare: Self.shareTypes, read: []) { _, error in
            DispatchQueue.main.async {
                if let error {
                    // With some signing setups (e.g. a free Apple ID) the HealthKit entitlement may be missing.
                    self.lastError = "Apple Health: \(error.localizedDescription)"
                }
                self.refreshAuthorization()
                if self.isAuthorized { self.syncNow() }
            }
        }
    }

    func syncNow() {
        guard isAuthorized, !isSyncing else { return }
        pending = []
        guard send?(.healthSyncRequest(afterId: lastId)) == true else { return }
        isSyncing = true
        let work = DispatchWorkItem { [weak self] in
            self?.isSyncing = false // the watch went away mid-sync; try again later
            self?.pending = []
        }
        timeout = work
        DispatchQueue.main.asyncAfter(deadline: .now() + 60, execute: work)
    }

    /// Handles health messages from the watch (main queue).
    func handle(_ message: WireMessage) {
        switch message {
        case .healthDataAvailable:
            syncNow()
        case let .healthBatch(epoch, records):
            pending += records.compactMap { sample(for: $0, epoch: epoch) }
        case let .healthSyncDone(lastId, more):
            save(lastId: lastId, more: more)
        default:
            break
        }
    }

    private func save(lastId: UInt32, more: Bool) {
        let samples = pending
        pending = []
        guard !samples.isEmpty else {
            finish(lastId: lastId, saved: 0, more: more)
            return
        }
        store.save(samples) { ok, error in
            DispatchQueue.main.async {
                if ok {
                    self.finish(lastId: lastId, saved: samples.count, more: more)
                } else {
                    // Not acknowledged, so the watch keeps the data. HealthKit refuses writes while
                    // the iPhone is locked; the next sync after unlocking will succeed.
                    self.lastError = error?.localizedDescription
                    self.endSync()
                }
            }
        }
    }

    private func finish(lastId: UInt32, saved: Int, more: Bool) {
        self.lastId = lastId
        _ = send?(.healthAck(lastId: lastId))
        savedTotal += saved
        defaults.set(savedTotal, forKey: Self.savedTotalKey)
        lastSync = Date()
        defaults.set(lastSync, forKey: Self.lastSyncKey)
        lastError = nil
        endSync()
        if more { syncNow() }
    }

    private func endSync() {
        timeout?.cancel()
        timeout = nil
        isSyncing = false
    }

    private func sample(for r: HealthRecord, epoch: UInt32) -> HKQuantitySample? {
        let identifier: HKQuantityTypeIdentifier
        let unit: HKUnit
        switch r.type {
        case HealthRecord.heartRate:
            identifier = .heartRate
            unit = HKUnit.count().unitDivided(by: .minute())
        case HealthRecord.steps:
            identifier = .stepCount
            unit = .count()
        case HealthRecord.distance:
            identifier = .distanceWalkingRunning
            unit = .meter()
        default:
            return nil
        }
        guard let type = HKQuantityType.quantityType(forIdentifier: identifier), r.value.isFinite, r.value >= 0 else {
            return nil
        }
        let start = Date(timeIntervalSince1970: TimeInterval(r.startEpochSeconds))
        let end = start.addingTimeInterval(TimeInterval(r.durationSeconds))
        let device = HKDevice(name: watchName, manufacturer: nil, model: "Wear OS", hardwareVersion: nil,
                              firmwareVersion: nil, softwareVersion: nil, localIdentifier: nil,
                              udiDeviceIdentifier: nil)
        let metadata: [String: Any] = [
            HKMetadataKeySyncIdentifier: "wristlink.\(epoch).\(r.id)",
            HKMetadataKeySyncVersion: 1,
        ]
        return HKQuantitySample(type: type, quantity: HKQuantity(unit: unit, doubleValue: Double(r.value)),
                                start: start, end: end, device: device, metadata: metadata)
    }
}
