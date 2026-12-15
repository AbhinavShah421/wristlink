import CoreBluetooth
import Foundation

/// Wristlink's GATT service, hosted by the watch.
/// Keep in sync with `wear/src/main/java/app/wristlink/wear/companion/WireProtocol.kt`.
enum WristlinkUUID {
    static let service = CBUUID(string: "5A1E0001-7C6B-4D2A-9F3E-8B1D2C3A4F50")
    static let protocolVersion = CBUUID(string: "5A1E0002-7C6B-4D2A-9F3E-8B1D2C3A4F50") // read
    static let watchToPhone = CBUUID(string: "5A1E0003-7C6B-4D2A-9F3E-8B1D2C3A4F50") // notify
    static let phoneToWatch = CBUUID(string: "5A1E0004-7C6B-4D2A-9F3E-8B1D2C3A4F50") // write
}

/// One message per GATT write / notification: `[type: u8][payload…]`.
enum WireMessage: Equatable {
    case findDeviceStart
    case findDeviceStop
    case statusRequest
    case watchStatus(batteryPercent: Int, charging: Bool)

    private static let findStart: UInt8 = 0x10
    private static let findStop: UInt8 = 0x11
    private static let statusRequestType: UInt8 = 0x20
    private static let watchStatusType: UInt8 = 0x21

    func encode() -> Data {
        switch self {
        case .findDeviceStart: return Data([Self.findStart])
        case .findDeviceStop: return Data([Self.findStop])
        case .statusRequest: return Data([Self.statusRequestType])
        case let .watchStatus(battery, charging):
            return Data([Self.watchStatusType, UInt8(clamping: max(0, min(100, battery))), charging ? 1 : 0])
        }
    }

    static func decode(_ data: Data) -> WireMessage? {
        let bytes = [UInt8](data)
        guard let type = bytes.first else { return nil }
        switch type {
        case findStart: return .findDeviceStart
        case findStop: return .findDeviceStop
        case statusRequestType: return .statusRequest
        case watchStatusType:
            guard bytes.count >= 3 else { return nil }
            return .watchStatus(batteryPercent: Int(bytes[1]), charging: bytes[2] != 0)
        default: return nil // unknown types are ignored so newer watches stay compatible
        }
    }
}
