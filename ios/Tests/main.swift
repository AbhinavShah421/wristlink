// Protocol checks run on the macOS CI runner:
//   swiftc Wristlink/WireProtocol.swift Wristlink/ContactsCodec.swift Tests/main.swift -o wire-tests && ./wire-tests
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
    .contactsBegin(syncId: 42, totalBytes: 100_000),
    .contactsChunk(syncId: 42, offset: 180, data: Data([1, 2, 3])),
    .contactsChunk(syncId: 42, offset: 0, data: Data()),
    .contactsEnd(syncId: 42, crc32: 0xFFFF_FFFF),
    .contactsState(crc32: 0),
    .cameraState(open: true),
    .cameraShutter(delaySeconds: 3),
    .cameraResult(ok: false),
    .cameraSwitch,
    .artworkRequest(requestId: 7, title: "Clair de Lune", artist: "Debussy", album: ""),
    .artworkRequest(requestId: 8, title: "", artist: "", album: "Ω"),
    .artworkBegin(requestId: 7, totalBytes: 9_000),
    .artworkChunk(requestId: 7, offset: 360, data: Data([0xFF, 0xD8])),
    .artworkEnd(requestId: 7, crc32: 123),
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

// Same vectors as the Kotlin tests (encodesContactsChunk, ContactsCodecTest).
check([UInt8](WireMessage.contactsChunk(syncId: 42, offset: 16, data: Data("ab".utf8)).encode())
      == [0x41, 0x2A, 0, 0, 0, 0x10, 0, 0, 0, 0x61, 0x62], "contacts chunk bytes")
let contactsBlob = ContactsCodec.encode([
    ContactEntry(name: "Alice Ångström", phones: [PhoneEntry(label: "mobile", number: "+1 555 0100"),
                                                  PhoneEntry(label: "Home", number: "555-0199")]),
    ContactEntry(name: "Bob", phones: [PhoneEntry(label: "", number: "07700 900123")]),
    ContactEntry(name: "No Number", phones: []),
])
check(contactsBlob == Data("Alice Ångström\tmobile\u{1F}+1 555 0100\tHome\u{1F}555-0199\nBob\t\u{1F}07700 900123\nNo Number".utf8),
      "contacts blob")
check(ContactsCodec.clean("Tab\tName\r\n") == "Tab Name", "clean separators")
check(CRC32.checksum(Data("123456789".utf8)) == 0xCBF4_3926, "crc32 check value")
check(CRC32.checksum(Data()) == 0, "crc32 empty")

// Same vector as encodesArtworkRequest() in the Kotlin tests.
var artworkRequestBytes: [UInt8] = [0x60, 7, 0, 0, 0]
artworkRequestBytes += Array("Song".utf8) + [0]
artworkRequestBytes += Array("Artist".utf8) + [0, 0]
check([UInt8](WireMessage.artworkRequest(requestId: 7, title: "Song", artist: "Artist", album: "").encode())
      == artworkRequestBytes, "artwork request bytes")
check(WireMessage.decode(Data([0x60, 7, 0, 0, 0, 0x41, 0, 0x42, 0])) == nil, "artwork request missing a field")

// A blob sent in chunks reassembles exactly, and an empty one is just begin + end.
let blob = Data((0..<1000).map { UInt8(truncatingIfNeeded: $0 * 7) })
var sent: [WireMessage] = []
let ok = BlobTransfer.send(
    blob, maxWriteLength: 182, via: { sent.append($0); return true },
    begin: { .artworkBegin(requestId: 1, totalBytes: $0) },
    chunk: { .artworkChunk(requestId: 1, offset: $0, data: $1) },
    end: { .artworkEnd(requestId: 1, crc32: $0) }
)
var rebuilt = Data()
for case let .artworkChunk(_, offset, part) in sent {
    check(Int(offset) == rebuilt.count, "chunk offset")
    check(WireMessage.artworkChunk(requestId: 1, offset: offset, data: part).encode().count <= 182, "chunk fits")
    rebuilt.append(part)
}
check(ok && rebuilt == blob, "blob reassembles")
check(sent.first == .artworkBegin(requestId: 1, totalBytes: 1000), "blob begin")
check(sent.last == .artworkEnd(requestId: 1, crc32: CRC32.checksum(blob)), "blob end")
sent = []
BlobTransfer.send(Data(), maxWriteLength: 182, via: { sent.append($0); return true },
                  begin: { .artworkBegin(requestId: 2, totalBytes: $0) },
                  chunk: { .artworkChunk(requestId: 2, offset: $0, data: $1) },
                  end: { .artworkEnd(requestId: 2, crc32: $0) })
check(sent == [.artworkBegin(requestId: 2, totalBytes: 0), .artworkEnd(requestId: 2, crc32: 0)], "empty blob")

if failures > 0 {
    print("\(failures) check(s) failed")
    exit(1)
}
print("All wire protocol checks passed")
