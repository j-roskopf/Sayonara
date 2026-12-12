import Foundation

enum ShareURLParser {
    static let appGroup = "group.com.sayonara.app"
    static let pendingFile = "pending-shares.json"

    static func firstURL(in text: String) -> String? {
        let pattern = #"https?://[^\s<>"']+"#
        guard let regex = try? NSRegularExpression(pattern: pattern) else { return nil }
        let range = NSRange(text.startIndex..<text.endIndex, in: text)
        guard let match = regex.firstMatch(in: text, range: range),
              let matchRange = Range(match.range, in: text) else { return nil }
        return String(text[matchRange])
    }

    /// Only the source forms Sayonara accepts. The extension mirrors :api's SourceParser.
    static func isSupportedSource(_ value: String) -> Bool {
        let text = value.trimmingCharacters(in: .whitespacesAndNewlines)
        if text.hasPrefix("spotify:"), text.split(separator: ":").count == 3 { return true }
        if text.hasPrefix("listenbrainz:"), text.split(separator: ":").count <= 3 { return true }
        guard let url = URL(string: text), let host = url.host?.lowercased() else { return false }
        switch host {
        case "open.spotify.com", "play.spotify.com":
            let parts = url.path.split(separator: "/").map(String.init)
            let filtered = parts.first?.hasPrefix("intl-") == true ? Array(parts.dropFirst()) : parts
            return filtered.count >= 2 && ["track", "album", "playlist"].contains(filtered[0])
        case "music.youtube.com", "www.music.youtube.com", "youtube.com", "www.youtube.com", "m.youtube.com":
            if url.path == "/watch" { return URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems?.contains { $0.name == "v" && !($0.value ?? "").isEmpty } == true }
            if url.path == "/playlist" { return URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems?.contains { $0.name == "list" && !($0.value ?? "").isEmpty } == true }
            return false
        case "listenbrainz.org", "www.listenbrainz.org":
            return url.path.hasPrefix("/playlist/") || url.path.hasPrefix("/user/")
        default:
            return false
        }
    }

    static func pendingShares(base: [String], appending value: String) -> [String] {
        var result = base
        if !result.contains(value) { result.append(value) }
        return result
    }

    static func encodePending(_ values: [String]) -> Data? {
        try? JSONSerialization.data(withJSONObject: values, options: [])
    }

    static func decodePending(_ data: Data) -> [String] {
        (try? JSONSerialization.jsonObject(with: data)) as? [String] ?? []
    }

    static var containerURL: URL? {
        FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: appGroup)
    }

    static func appendPending(_ value: String) {
        guard let container = containerURL else { return }
        let file = container.appendingPathComponent(pendingFile)
        let existing = (try? Data(contentsOf: file)).map(decodePending) ?? []
        let updated = pendingShares(base: existing, appending: value)
        if let data = encodePending(updated) { try? data.write(to: file, options: .atomic) }
    }
}
