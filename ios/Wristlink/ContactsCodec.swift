import Foundation

struct PhoneEntry: Equatable {
    var label: String
    var number: String
}

struct ContactEntry: Equatable {
    var name: String
    var phones: [PhoneEntry]
}

/// The contacts blob sent to the watch: UTF-8, one contact per line,
/// `name \t label \u{1F} number \t label \u{1F} number …`.
/// Keep in sync with `wear/src/main/java/app/wristlink/wear/contacts/ContactsCodec.kt`.
enum ContactsCodec {
    private static let separators: Set<Unicode.Scalar> = ["\t", "\n", "\r", "\u{1F}"]

    static func encode(_ contacts: [ContactEntry]) -> Data {
        let lines = contacts.map { c -> String in
            ([clean(c.name)] + c.phones.map { clean($0.label) + "\u{1F}" + clean($0.number) })
                .joined(separator: "\t")
        }
        return Data(lines.joined(separator: "\n").utf8)
    }

    static func clean(_ s: String) -> String {
        var out = String.UnicodeScalarView()
        for u in s.unicodeScalars {
            out.append(separators.contains(u) ? " " : u)
        }
        return String(out).trimmingCharacters(in: .whitespaces)
    }
}

/// CRC-32 (IEEE, as zlib and java.util.zip.CRC32).
enum CRC32 {
    private static let table: [UInt32] = (0..<256).map { i -> UInt32 in
        var c = UInt32(i)
        for _ in 0..<8 { c = (c & 1) != 0 ? 0xEDB8_8320 ^ (c >> 1) : c >> 1 }
        return c
    }

    static func checksum(_ data: Data) -> UInt32 {
        var c: UInt32 = 0xFFFF_FFFF
        for b in data { c = table[Int((c ^ UInt32(b)) & 0xFF)] ^ (c >> 8) }
        return c ^ 0xFFFF_FFFF
    }
}
