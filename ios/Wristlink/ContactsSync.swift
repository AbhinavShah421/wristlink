import Contacts
import Foundation

/// Sends names and phone numbers to the watch. Off until the user turns it on; turning it off
/// erases the copy on the watch. The watch reports the CRC-32 of what it has, and we only send
/// when that differs from our current contacts.
final class ContactsSync: ObservableObject {
    @Published var isEnabled: Bool {
        didSet {
            UserDefaults.standard.set(isEnabled, forKey: Self.enabledKey)
            sentThisConnection = false
            if isEnabled { requestAccessThenSync() } else { syncIfNeeded() }
        }
    }

    @Published private(set) var status = ""

    var send: ((WireMessage) -> Bool)?

    /// Largest single write the watch accepts right now.
    var maxWriteLength: () -> Int = { 20 }

    private static let enabledKey = "contacts.enabled"
    private var watchCrc: UInt32?
    /// Limits automatic resends to one per connection (or per contacts change).
    private var sentThisConnection = false
    private let queue = DispatchQueue(label: "app.wristlink.contacts")

    init() {
        isEnabled = UserDefaults.standard.bool(forKey: Self.enabledKey)
        NotificationCenter.default.addObserver(forName: .CNContactStoreDidChange, object: nil, queue: .main) { [weak self] _ in
            self?.sentThisConnection = false
            self?.syncIfNeeded()
        }
    }

    private var hasAccess: Bool {
        let s = CNContactStore.authorizationStatus(for: .contacts)
        if s == .authorized { return true }
        if #available(iOS 18.0, *) { return s == .limited }
        return false
    }

    func watchDisconnected() {
        watchCrc = nil
        sentThisConnection = false
    }

    func handle(_ message: WireMessage) {
        guard case let .contactsState(crc) = message else { return }
        watchCrc = crc
        syncIfNeeded()
    }

    private func requestAccessThenSync() {
        CNContactStore().requestAccess(for: .contacts) { granted, _ in
            DispatchQueue.main.async {
                if !granted { self.status = "Allow Contacts for Wristlink in Settings." }
                self.syncIfNeeded()
            }
        }
    }

    private func syncIfNeeded() {
        guard let watchCrc, !sentThisConnection else { return } // wait until the watch reports its state
        guard isEnabled else {
            if watchCrc != 0 { transfer(Data(), count: 0) } // erase the watch's copy
            return
        }
        guard hasAccess else { return }
        queue.async {
            let (blob, count) = Self.buildBlob()
            DispatchQueue.main.async {
                if CRC32.checksum(blob) == watchCrc {
                    self.status = "\(count) contacts on the watch"
                } else {
                    self.transfer(blob, count: count)
                }
            }
        }
    }

    private func transfer(_ blob: Data, count: Int) {
        let syncId = UInt32.random(in: 1...UInt32.max)
        guard send?(.contactsBegin(syncId: syncId, totalBytes: UInt32(blob.count))) == true else { return }
        let chunkSize = max(1, maxWriteLength() - WireMessage.contactsChunkHeader)
        var offset = 0
        while offset < blob.count {
            let end = min(offset + chunkSize, blob.count)
            _ = send?(.contactsChunk(syncId: syncId, offset: UInt32(offset), data: blob.subdata(in: offset..<end)))
            offset = end
        }
        _ = send?(.contactsEnd(syncId: syncId, crc32: CRC32.checksum(blob)))
        sentThisConnection = true
        status = count > 0 ? "Sent \(count) contacts to the watch" : "Contacts removed from the watch"
    }

    /// Contacts that have at least one phone number, in the user's sort order.
    private static func buildBlob() -> (Data, Int) {
        let store = CNContactStore()
        let keys: [CNKeyDescriptor] = [
            CNContactFormatter.descriptorForRequiredKeys(for: .fullName),
            CNContactPhoneNumbersKey as CNKeyDescriptor,
        ]
        let request = CNContactFetchRequest(keysToFetch: keys)
        request.sortOrder = .userDefault
        var entries: [ContactEntry] = []
        try? store.enumerateContacts(with: request) { contact, _ in
            let name = CNContactFormatter.string(from: contact, style: .fullName) ?? ""
            let phones = contact.phoneNumbers.map { labeled -> PhoneEntry in
                let label = labeled.label.map { CNLabeledValue<CNPhoneNumber>.localizedString(forLabel: $0) } ?? ""
                return PhoneEntry(label: label, number: labeled.value.stringValue)
            }
            if !name.isEmpty, !phones.isEmpty {
                entries.append(ContactEntry(name: name, phones: phones))
            }
        }
        return (ContactsCodec.encode(entries), entries.count)
    }
}
