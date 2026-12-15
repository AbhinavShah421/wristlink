// Protocol checks run on the macOS CI runner:
//   swiftc Wristlink/WireProtocol.swift Tests/main.swift -o wire-tests && ./wire-tests
// The byte vectors match wear/src/test/.../WireProtocolTest.kt, so both sides agree on the format.
import Foundation

var failures = 0

func check(_ condition: Bool, _ message: String, line: Int = #line) {
    if !condition {
        failures += 1
        print("FAIL (line \(line)): \(message)")
    }
}

let messages: [WireMessage] = [
    .findDeviceStart, .findDeviceStop, .statusRequest,
    .watchStatus(batteryPercent: 87, charging: true),
    .healthSyncRequest(afterId: 0xFFFF_FFFE),
    .healthSyncDone(lastId: 1234, more: true),
    .healthAck(lastId: 99),
    .healthDataAvailable,
    .healthBatch(epoch: 0xCAFE_BABE, records: []),
    .healthBatch(epoch: 7, records: [
        HealthRecord(id: 1, type: HealthRecord.heartRate, startEpochSeconds: 1_781_000_000, durationSeconds: 0, value: 72),
        HealthRecord(id: 2, type: HealthRecord.steps, startEpochSeconds: 1_781_000_060, durationSeconds: 60, value: 103),
        HealthRecord(id: 3, type: HealthRecord.distance, startEpochSeconds: 1_781_000_060, durationSeconds: 65_535, value: 81.5),
    ]),
]
for m in messages {
    check(WireMessage.decode(m.encode()) == m, "round trip \(m)")
}

// Same vector as encodesHealthBatchLittleEndian() in the Kotlin tests.
let batch = WireMessage.healthBatch(epoch: 0x0403_0201, records: [
    HealthRecord(id: 0x0A, type: HealthRecord.steps, startEpochSeconds: 0x1122_3344, durationSeconds: 300, value: 1),
])
let expected: [UInt8] = [
    0x31, 0x01, 0x02, 0x03, 0x04, 0x01,
    0x0A, 0x00, 0x00, 0x00, 0x02,
    0x44, 0x33, 0x22, 0x11,
    0x2C, 0x01,
    0x00, 0x00, 0x80, 0x3F,
]
check([UInt8](batch.encode()) == expected, "health batch bytes")
check([UInt8](WireMessage.watchStatus(batteryPercent: 140, charging: false).encode()) == [0x21, 100, 0], "status clamp")

check(WireMessage.decode(Data()) == nil, "empty")
check(WireMessage.decode(Data([0x7F, 1, 2])) == nil, "unknown type")
check(WireMessage.decode(Data([0x21, 50])) == nil, "short status")
let full = WireMessage.healthBatch(epoch: 1, records: [
    HealthRecord(id: 1, type: 1, startEpochSeconds: 1, durationSeconds: 0, value: 60),
]).encode()
check(WireMessage.decode(full.dropLast()) == nil, "truncated batch")

if failures > 0 {
    print("\(failures) check(s) failed")
    exit(1)
}
print("All wire protocol checks passed")
