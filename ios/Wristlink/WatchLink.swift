import CoreBluetooth
import Foundation

/// Connects to the Wristlink watch app's GATT service.
///
/// The iPhone is usually already connected to the watch at the system level (for notifications),
/// so we first look among connected peripherals, then a remembered watch, and only then scan.
/// State restoration lets iOS relaunch the app in the background when the watch sends something.
final class WatchLink: NSObject, ObservableObject {
    enum State: Equatable {
        case bluetoothOff
        case unauthorized
        case searching
        case connecting
        case connected(name: String)
    }

    @Published private(set) var state: State = .searching
    @Published private(set) var batteryPercent: Int?
    @Published private(set) var charging = false

    /// Messages from the watch, delivered on the main queue.
    var onMessage: ((WireMessage) -> Void)?

    /// Called (main queue) each time the link to the watch app is ready.
    var onConnected: ((String) -> Void)?

    /// Called (main queue) when the link to the watch drops.
    var onDisconnected: (() -> Void)?

    /// Largest single write the watch accepts (MTU − 3).
    var maxWriteLength: Int { watch?.maximumWriteValueLength(for: .withoutResponse) ?? 20 }

    private static let restoreIdentifier = "app.wristlink.ios.central"
    private static let savedWatchKey = "watchIdentifier"

    private var central: CBCentralManager!
    private var watch: CBPeripheral?
    private var toWatch: CBCharacteristic?

    override init() {
        super.init()
        central = CBCentralManager(
            delegate: self,
            queue: .main,
            options: [CBCentralManagerOptionRestoreIdentifierKey: Self.restoreIdentifier]
        )
    }

    var isConnected: Bool {
        if case .connected = state { return toWatch != nil }
        return false
    }

    @discardableResult
    func send(_ message: WireMessage) -> Bool {
        guard let watch, let toWatch, watch.state == .connected else { return false }
        let type: CBCharacteristicWriteType = toWatch.properties.contains(.write) ? .withResponse : .withoutResponse
        watch.writeValue(message.encode(), for: toWatch, type: type)
        return true
    }

    /// Forget the remembered watch and search again.
    func forget() {
        UserDefaults.standard.removeObject(forKey: Self.savedWatchKey)
        if let watch { central.cancelPeripheralConnection(watch) }
        watch = nil
        toWatch = nil
        batteryPercent = nil
        findWatch()
    }

    private func findWatch() {
        guard central.state == .poweredOn, watch == nil else { return }

        if let connected = central.retrieveConnectedPeripherals(withServices: [WristlinkUUID.service]).first {
            connect(connected)
        } else if let id = UserDefaults.standard.string(forKey: Self.savedWatchKey).flatMap(UUID.init(uuidString:)),
                  let known = central.retrievePeripherals(withIdentifiers: [id]).first {
            // A pending connection never times out: iOS completes it whenever the watch is in range.
            connect(known)
        } else {
            state = .searching
            central.scanForPeripherals(withServices: [WristlinkUUID.service], options: nil)
        }
    }

    private func connect(_ p: CBPeripheral) {
        central.stopScan()
        watch = p
        p.delegate = self
        state = .connecting
        if p.state == .connected {
            p.discoverServices([WristlinkUUID.service])
        } else {
            central.connect(p, options: nil)
        }
    }
}

extension WatchLink: CBCentralManagerDelegate {
    func centralManager(_ central: CBCentralManager, willRestoreState dict: [String: Any]) {
        if let restored = (dict[CBCentralManagerRestoredStatePeripheralsKey] as? [CBPeripheral])?.first {
            watch = restored
            restored.delegate = self
        }
    }

    func centralManagerDidUpdateState(_ central: CBCentralManager) {
        switch central.state {
        case .poweredOn:
            if let watch {
                connect(watch) // restored by iOS
            } else {
                findWatch()
            }
        case .unauthorized:
            state = .unauthorized
        default:
            state = .bluetoothOff
            toWatch = nil
        }
    }

    func centralManager(_ central: CBCentralManager, didDiscover p: CBPeripheral,
                        advertisementData: [String: Any], rssi RSSI: NSNumber) {
        connect(p)
    }

    func centralManager(_ central: CBCentralManager, didConnect p: CBPeripheral) {
        p.discoverServices([WristlinkUUID.service])
    }

    func centralManager(_ central: CBCentralManager, didFailToConnect p: CBPeripheral, error: Error?) {
        reconnect(p)
    }

    func centralManager(_ central: CBCentralManager, didDisconnectPeripheral p: CBPeripheral, error: Error?) {
        toWatch = nil
        onDisconnected?()
        reconnect(p)
    }

    private func reconnect(_ p: CBPeripheral) {
        guard p == watch else { return }
        state = .connecting
        central.connect(p, options: nil)
    }
}

extension WatchLink: CBPeripheralDelegate {
    func peripheral(_ p: CBPeripheral, didDiscoverServices error: Error?) {
        guard let service = p.services?.first(where: { $0.uuid == WristlinkUUID.service }) else {
            // Not a Wristlink watch (or its app is not running): go back to searching.
            central.cancelPeripheralConnection(p)
            watch = nil
            findWatch()
            return
        }
        p.discoverCharacteristics(
            [WristlinkUUID.protocolVersion, WristlinkUUID.watchToPhone, WristlinkUUID.phoneToWatch],
            for: service
        )
    }

    func peripheral(_ p: CBPeripheral, didDiscoverCharacteristicsFor service: CBService, error: Error?) {
        for c in service.characteristics ?? [] {
            switch c.uuid {
            case WristlinkUUID.watchToPhone: p.setNotifyValue(true, for: c) // triggers pairing if needed
            case WristlinkUUID.phoneToWatch: toWatch = c
            default: break
            }
        }
    }

    func peripheral(_ p: CBPeripheral, didUpdateNotificationStateFor c: CBCharacteristic, error: Error?) {
        guard c.uuid == WristlinkUUID.watchToPhone, c.isNotifying, error == nil else { return }
        UserDefaults.standard.set(p.identifier.uuidString, forKey: Self.savedWatchKey)
        let name = p.name ?? "Watch"
        state = .connected(name: name)
        send(.statusRequest)
        onConnected?(name)
    }

    func peripheral(_ p: CBPeripheral, didUpdateValueFor c: CBCharacteristic, error: Error?) {
        guard c.uuid == WristlinkUUID.watchToPhone, let data = c.value, let message = WireMessage.decode(data) else {
            return
        }
        if case let .watchStatus(battery, charging) = message {
            batteryPercent = battery
            self.charging = charging
        }
        onMessage?(message)
    }
}
