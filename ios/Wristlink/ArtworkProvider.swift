import Foundation
import UIKit

/// Finds cover art for what is playing on the iPhone, so the watch can show it.
///
/// iOS does not let apps read another app's artwork, and the Apple Media Service the watch uses
/// carries none. Instead we look the track up by name in Apple's public iTunes Search catalogue
/// and send the watch a small JPEG. Covers can be missing or wrong, e.g. for podcasts.
final class ArtworkProvider: ObservableObject {
    @Published var isEnabled: Bool {
        didSet { UserDefaults.standard.set(isEnabled, forKey: Self.enabledKey) }
    }

    private static let enabledKey = "artwork.enabled"
    /// Longest side sent to the watch, in pixels. About 10–15 KB as JPEG.
    private static let size: CGFloat = 180
    private static let quality: CGFloat = 0.55

    private let session: URLSession
    /// Finished lookups by album (or title); an empty value means "nothing found".
    private var cache: [String: Data] = [:]
    private var cacheOrder: [String] = []
    private static let cacheLimit = 32

    init() {
        isEnabled = UserDefaults.standard.object(forKey: Self.enabledKey) as? Bool ?? true
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 10
        config.timeoutIntervalForResource = 20
        session = URLSession(configuration: config)
    }

    /// Calls `completion` on the main queue with a JPEG, or nil if lookup is off or nothing was found.
    func lookUp(title: String, artist: String, album: String, completion: @escaping (Data?) -> Void) {
        guard isEnabled, !(title.isEmpty && artist.isEmpty) else { return completion(nil) }
        let key = [artist, album.isEmpty ? "title:\(title)" : album].joined(separator: "|").lowercased()
        if let cached = cache[key] { return completion(cached.isEmpty ? nil : cached) }

        // The app may be woken in the background by the watch; ask for time to finish.
        var task = UIBackgroundTaskIdentifier.invalid
        task = UIApplication.shared.beginBackgroundTask(withName: "artwork") {
            UIApplication.shared.endBackgroundTask(task)
            task = .invalid
        }
        search(title: title, artist: artist, album: album) { [weak self] jpeg in
            DispatchQueue.main.async {
                self?.remember(key, jpeg ?? Data())
                completion(jpeg)
                if task != .invalid { UIApplication.shared.endBackgroundTask(task) }
            }
        }
    }

    private func remember(_ key: String, _ value: Data) {
        if cache.updateValue(value, forKey: key) == nil { cacheOrder.append(key) }
        while cacheOrder.count > Self.cacheLimit { cache[cacheOrder.removeFirst()] = nil }
    }

    // MARK: - iTunes Search

    private struct SearchResponse: Decodable {
        struct Item: Decodable {
            let artistName: String?
            let collectionName: String?
            let trackName: String?
            let artworkUrl100: String?
        }

        let results: [Item]
    }

    private func search(title: String, artist: String, album: String, completion: @escaping (Data?) -> Void) {
        let byAlbum = !album.isEmpty
        var components = URLComponents(string: "https://itunes.apple.com/search")!
        components.queryItems = [
            URLQueryItem(name: "term", value: [artist, byAlbum ? album : title].filter { !$0.isEmpty }.joined(separator: " ")),
            URLQueryItem(name: "media", value: "music"),
            URLQueryItem(name: "entity", value: byAlbum ? "album" : "song"),
            URLQueryItem(name: "limit", value: "10"),
            URLQueryItem(name: "country", value: Self.storeCountry),
        ]
        guard let url = components.url else { return completion(nil) }
        session.dataTask(with: url) { [weak self] data, _, _ in
            guard let self, let data,
                  let response = try? JSONDecoder().decode(SearchResponse.self, from: data),
                  let item = Self.bestMatch(response.results, title: title, artist: artist, album: album),
                  let small = item.artworkUrl100,
                  // The catalogue serves any size by rewriting the file name.
                  let imageURL = URL(string: small.replacingOccurrences(of: "100x100bb", with: "300x300bb"))
            else { return completion(nil) }
            self.session.dataTask(with: imageURL) { data, _, _ in
                completion(data.flatMap(UIImage.init(data:)).flatMap(Self.thumbnail))
            }.resume()
        }.resume()
    }

    /// Prefers a result by the same artist (and album, if known); otherwise the top result.
    private static func bestMatch(
        _ items: [SearchResponse.Item], title: String, artist: String, album: String
    ) -> SearchResponse.Item? {
        func same(_ a: String?, _ b: String) -> Bool {
            guard let a, !b.isEmpty else { return false }
            return a.compare(b, options: [.caseInsensitive, .diacriticInsensitive]) == .orderedSame
        }
        let withArt = items.filter { $0.artworkUrl100 != nil }
        return withArt.first { same($0.artistName, artist) && (same($0.collectionName, album) || same($0.trackName, title)) }
            ?? withArt.first { same($0.artistName, artist) }
            ?? withArt.first
    }

    private static var storeCountry: String {
        let code: String?
        if #available(iOS 16, *) { code = Locale.current.region?.identifier } else { code = Locale.current.regionCode }
        return (code ?? "US").lowercased()
    }

    /// Square, center-cropped, small JPEG.
    private static func thumbnail(_ image: UIImage) -> Data? {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        let target = CGSize(width: size, height: size)
        let scale = max(size / image.size.width, size / image.size.height)
        let drawn = CGSize(width: image.size.width * scale, height: image.size.height * scale)
        let origin = CGPoint(x: (size - drawn.width) / 2, y: (size - drawn.height) / 2)
        let jpeg = UIGraphicsImageRenderer(size: target, format: format).jpegData(withCompressionQuality: quality) { _ in
            image.draw(in: CGRect(origin: origin, size: drawn))
        }
        return jpeg.isEmpty ? nil : jpeg
    }
}
