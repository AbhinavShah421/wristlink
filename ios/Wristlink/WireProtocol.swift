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

/// One health reading recorded on the watch.
struct HealthRecord: Equatable {
    static let heartRate: UInt8 = 1 // beats per minute, instantaneous
    static let steps: UInt8 = 2 // count over the interval
    static let distance: UInt8 = 3 // meters over the interval

    var id: UInt32
    var type: UInt8
    var startEpochSeconds: UInt32
    var durationSeconds: UInt16
    var value: Float
}

/// One message per GATT write / notification: `[type: u8][payload…]`, integers little-endian.
enum WireMessage: Equatable {
    case findDeviceStart
    case findDeviceStop
    case statusRequest
    case watchStatus(batteryPercent: Int, charging: Bool)
    case healthSyncRequest(afterId: UInt32)
    case healthBatch(epoch: UInt32, records: [HealthRecord])
    case healthSyncDone(lastId: UInt32, more: Bool)
    case healthAck(lastId: UInt32)
    case healthDataAvailable

    private static let findStart: UInt8 = 0x10
    private static let findStop: UInt8 = 0x11
    private static let statusRequestType: UInt8 = 0x20
    private static let watchStatusType: UInt8 = 0x21
    private static let healthSyncRequestType: UInt8 = 0x30
    private static let healthBatchType: UInt8 = 0x31
    private static let healthSyncDoneType: UInt8 = 0x32
    private static let healthAckType: UInt8 = 0x33
    private static let healthDataAvailableType: UInt8 = 0x34
    private static let healthRecordSize = 15

    func encode() -> Data {
        var w = ByteWriter()
        switch self {
        case .findDeviceStart: w.u8(Self.findStart)
        case .findDeviceStop: w.u8(Self.findStop)
        case .statusRequest: w.u8(Self.statusRequestType)
        case let .watchStatus(battery, charging):
            w.u8(Self.watchStatusType)
            w.u8(UInt8(clamping: max(0, min(100, battery))))
            w.u8(charging ? 1 : 0)
        case let .healthSyncRequest(afterId):
            w.u8(Self.healthSyncRequestType)
            w.u32(afterId)
        case let .healthBatch(epoch, records):
            w.u8(Self.healthBatchType)
            w.u32(epoch)
            w.u8(UInt8(clamping: records.count))
            for r in records.prefix(255) {
                w.u32(r.id)
                w.u8(r.type)
                w.u32(r.startEpochSeconds)
                w.u16(r.durationSeconds)
                w.u32(r.value.bitPattern)
            }
        case let .healthSyncDone(lastId, more):
            w.u8(Self.healthSyncDoneType)
            w.u32(lastId)
            w.u8(more ? 1 : 0)
        case let .healthAck(lastId):
            w.u8(Self.healthAckType)
            w.u32(lastId)
        case .healthDataAvailable:
            w.u8(Self.healthDataAvailableType)
        }
        return w.data
    }

    static func decode(_ data: Data) -> WireMessage? {
        var r = ByteReader(data)
        guard let type = r.u8() else { return nil }
        switch type {
        case findStart: return .findDeviceStart
        case findStop: return .findDeviceStop
        case statusRequestType: return .statusRequest
        case watchStatusType:
            guard let battery = r.u8(), let charging = r.u8() else { return nil }
            return .watchStatus(batteryPercent: Int(battery), charging: charging != 0)
        case healthSyncRequestType:
            guard let afterId = r.u32() else { return nil }
            return .healthSyncRequest(afterId: afterId)
        case healthBatchType:
            guard let epoch = r.u32(), let count = r.u8(), r.remaining >= Int(count) * healthRecordSize else {
                return nil
            }
            var records: [HealthRecord] = []
            for _ in 0..<count {
                guard let id = r.u32(), let recordType = r.u8(), let start = r.u32(),
                      let duration = r.u16(), let bits = r.u32() else { return nil }
                records.append(HealthRecord(id: id, type: recordType, startEpochSeconds: start,
                                            durationSeconds: duration, value: Float(bitPattern: bits)))
            }
            return .healthBatch(epoch: epoch, records: records)
        case healthSyncDoneType:
            guard let lastId = r.u32(), let more = r.u8() else { return nil }
            return .healthSyncDone(lastId: lastId, more: more != 0)
        case healthAckType:
            guard let lastId = r.u32() else { return nil }
            return .healthAck(lastId: lastId)
        case healthDataAvailableType:
            return .healthDataAvailable
        default:
            return nil // unknown types are ignored so newer watches stay compatible
        }
    }
}

struct ByteWriter {
    private(set) var data = Data()

    mutating func u8(_ v: UInt8) { data.append(v) }

    mutating func u16(_ v: UInt16) {
        data.append(UInt8(v & 0xFF))
        data.append(UInt8(v >> 8))
    }

    mutating func u32(_ v: UInt32) {
        for shift in stride(from: 0, to: 32, by: 8) { data.append(UInt8((v >> UInt32(shift)) & 0xFF)) }
    }
}

struct ByteReader {
    private let bytes: [UInt8]
    private var pos = 0

    init(_ data: Data) { bytes = [UInt8](data) }

    var remaining: Int { bytes.count - pos }

    mutating func u8() -> UInt8? {
        guard pos < bytes.count else { return nil }
        defer { pos += 1 }
        return bytes[pos]
    }

    mutating func u16() -> UInt16? {
        guard remaining >= 2 else { return nil }
        defer { pos += 2 }
        return UInt16(bytes[pos]) | UInt16(bytes[pos + 1]) << 8
    }

    mutating func u32() -> UInt32? {
        guard remaining >= 4 else { return nil }
        defer { pos += 4 }
        var v: UInt32 = 0
        for i in 0..<4 { v |= UInt32(bytes[pos + i]) << UInt32(8 * i) }
        return v
    }
}
