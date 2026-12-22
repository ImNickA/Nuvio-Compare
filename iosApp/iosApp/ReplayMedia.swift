import Foundation

// Resolve only a published HLS field on the selected host. Never persist signed links.
enum ReplayMedia {
    static func mediaURL(in document: String) -> URL? {
        guard let regex = try? NSRegularExpression(pattern: #"\sdata-options="([^"]+)""#) else { return nil }
        for match in regex.matches(in: document, range: NSRange(document.startIndex..., in: document)) {
            guard let range = Range(match.range(at: 1), in: document) else { continue }
            let options = String(document[range])
                .replacingOccurrences(of: "&quot;", with: "\"")
                .replacingOccurrences(of: "&#39;", with: "'")
                .replacingOccurrences(of: "&lt;", with: "<")
                .replacingOccurrences(of: "&gt;", with: ">")
                .replacingOccurrences(of: "&amp;", with: "&")
            guard let config = try? JSONSerialization.jsonObject(with: Data(options.utf8)) as? [String:Any],
                  let vars = config["flashvars"] as? [String:Any] else { continue }
            var metadata = vars["metadata"] as? [String:Any]
            if let encoded = vars["metadata"] as? String {
                metadata = try? JSONSerialization.jsonObject(with: Data(encoded.utf8)) as? [String:Any]
            }
            guard let raw = metadata?["hlsManifestUrl"] as? String,
                  let url = URL(string: raw), url.scheme == "https", url.user == nil, url.password == nil,
                  url.port == nil, let host = url.host?.lowercased(),
                  host.hasSuffix(".okcdn.ru") || host.hasSuffix(".vkuser.net") else { continue }
            return url
        }
        return nil
    }

    static func resolve(_ embed: URL) async -> URL? {
        guard embed.scheme == "https", embed.host == "ok.ru", embed.path.hasPrefix("/videoembed/") else { return nil }
        let client = URLSession(configuration: .ephemeral)
        defer { client.finishTasksAndInvalidate() }
        do {
            let (data, response) = try await client.data(for: URLRequest(url: embed, timeoutInterval: 10))
            guard response.url?.host == "ok.ru", (response as? HTTPURLResponse)?.statusCode == 200,
                  let media = mediaURL(in: String(decoding: data, as: UTF8.self)) else { return nil }
            let (manifest, reply) = try await client.data(for: URLRequest(url: media, timeoutInterval: 10))
            guard (reply as? HTTPURLResponse)?.statusCode == 200, reply.url?.scheme == "https",
                  manifest.starts(with: "#EXTM3U".utf8), !Task.isCancelled else { return nil }
            return media
        } catch { return nil }
    }
}
