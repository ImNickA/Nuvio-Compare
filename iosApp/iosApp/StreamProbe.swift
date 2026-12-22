import Foundation
#if canImport(Libavformat)
import Libavformat
import Libavcodec
import Libavutil
#endif

struct ProbeResult: Sendable {
    let label: String
    let seconds: Double
    let rate: Double
    var mediaURL: URL? = nil
    var englishInSample = false
    var decoded = false
    var needsConversion = false

    static func failed(_ reason: String) -> Self {
        Self(label: reason, seconds: .infinity, rate: 0)
    }

    // Project the observed end-to-end sample time to two MB.
    var cost: Double {
        rate > 0 ? 16 / rate : (seconds.isFinite ? 100 + seconds : .infinity)
    }
}

final class StreamProbe: NSObject, URLSessionDataDelegate, @unchecked Sendable {
    private var limit = 512 * 1024
    private var decode = false
    private var start = 0.0
    private var first: Double?
    private var count = 0
    private var prefix = Data()
    private var continuation: CheckedContinuation<ProbeResult, Never>?
    private var clock: Double { ProcessInfo.processInfo.systemUptime }

    static func recover(_ url: URL, configuration: URLSessionConfiguration = .ephemeral) async -> ProbeResult {
        var result = ProbeResult.failed("Cancelled")
        for (index, delay) in [0, 700, 1800].enumerated() {
            if delay > 0 {
                do { try await Task.sleep(nanoseconds: UInt64(delay) * 1_000_000) }
                catch { break }
            }
            guard !Task.isCancelled else { break }
            result = await measure(url, configuration: configuration, useRange: index != 1)
            if result.mediaURL != nil || ["HTTP 401", "HTTP 403", "HTTP 404", "HTTP 410", "HTTP 429"].contains(result.label) {
                break
            }
        }
        return result
    }

    static func measure(_ url: URL, configuration: URLSessionConfiguration = .ephemeral, useRange: Bool = true, backup: Bool = false) async -> ProbeResult {
        guard url.scheme == "https", url.user == nil, url.password == nil else {
            return .failed("Unsupported URL")
        }
        let probe = StreamProbe()
        probe.decode = backup
        if backup { probe.limit = 2 * 1024 * 1024 }
        let config = configuration
        config.timeoutIntervalForResource = backup ? 14 : 5
        config.timeoutIntervalForRequest = backup ? 10 : 3
        config.urlCache = nil
        config.httpCookieStorage = nil
        config.urlCredentialStorage = nil
        let session = URLSession(configuration: config, delegate: probe, delegateQueue: nil)
        defer { session.invalidateAndCancel() }
        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData)
        request.setValue("no-cache", forHTTPHeaderField: "Cache-Control")
        if useRange { request.setValue("bytes=0-\(probe.limit - 1)", forHTTPHeaderField: "Range") }
        let task = session.dataTask(with: request)
        return await withTaskCancellationHandler {
            await withCheckedContinuation { continuation in
                probe.continuation = continuation
                probe.start = probe.clock
                task.resume()
                if Task.isCancelled { task.cancel() }
            }
        } onCancel: {
            task.cancel()
        }
    }

    // URLSession delivers callbacks on its serial delegate queue.
    private func finish(_ result: ProbeResult) {
        let waiting = continuation
        continuation = nil
        waiting?.resume(returning: result)
    }

    func urlSession(_ session: URLSession, task: URLSessionTask,
                    willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        completionHandler(request.url?.scheme == "https" ? request : nil)
    }

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive response: URLResponse,
                    completionHandler: @escaping (URLSession.ResponseDisposition) -> Void) {
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        guard status == 200 || status == 206 else {
            finish(.failed("HTTP \(status)"))
            completionHandler(.cancel)
            return
        }
        completionHandler(.allow)
    }

    func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive data: Data) {
        guard continuation != nil else { return }
        if first == nil { first = clock }
        prefix.append(data.prefix(limit - prefix.count))
        count += data.count
        if count >= limit {
            complete(dataTask.response)
            dataTask.cancel()
        }
    }

    // Read only the bounded local sample, using the same demuxers as the Nuvio player.
    private static func hasEnglishTrack(_ data: Data) -> Bool {
        #if canImport(Libavformat)
        let file = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: file) }
        do { try data.write(to: file, options: .atomic) } catch { return false }
        var context: UnsafeMutablePointer<AVFormatContext>?
        var options: OpaquePointer?
        av_dict_set(&options, "protocol_whitelist", "file", 0)
        av_dict_set(&options, "format_whitelist", "matroska,webm,avi", 0)
        defer { av_dict_free(&options); avformat_close_input(&context) }
        guard avformat_open_input(&context, file.path, nil, &options) >= 0, let ctx = context else { return false }
        for index in 0..<Int(ctx.pointee.nb_streams) {
            guard let stream = ctx.pointee.streams[index],
                  stream.pointee.codecpar?.pointee.codec_type == AVMEDIA_TYPE_AUDIO,
                  let entry = av_dict_get(stream.pointee.metadata, "language", nil, 0),
                  let value = entry.pointee.value else { continue }
            if EnglishAudio.matches(String(cString: value)) { return true }
        }
        #endif
        return false
    }

    private func complete(_ response: URLResponse?) {
        guard let first else { return finish(.failed("Empty response")) }
        let delay = first - start
        let signature = String(decoding: prefix.dropFirst(4).prefix(4), as: UTF8.self)
        let matroska = prefix.starts(with: [0x1a, 0x45, 0xdf, 0xa3])
        let avi = prefix.starts(with: "RIFF".utf8) && prefix.dropFirst(8).starts(with: "AVI ".utf8)
        let container = ["ftyp", "moov", "wide", "mdat", "styp", "free"].contains(signature)
            || matroska || avi || prefix.starts(with: "FLV".utf8)
            || prefix.starts(with: [0x30, 0x26, 0xb2, 0x75, 0x8e, 0x66, 0xcf, 0x11])
            || (prefix.count > 388 && prefix[4] == 0x47 && prefix[196] == 0x47 && prefix[388] == 0x47)
            || prefix.starts(with: [0x00, 0x00, 0x01, 0xba])
            || (prefix.first == 0x47 && prefix.count > 376 && prefix[188] == 0x47 && prefix[376] == 0x47)
        let header = String(decoding: prefix.prefix(512), as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
        if header.hasPrefix("#EXTM3U") {
            finish(ProbeResult(label: "HLS playlist only", seconds: delay, rate: 0, mediaURL: response?.url))
        } else if !container {
            let text = header.lowercased()
            let page = text.hasPrefix("<") || response?.mimeType == "text/html"
            let json = text.hasPrefix("{") || text.hasPrefix("[")
            let label = page ? "Web page returned" : (json ? "Server returned a data message" : "Unknown media format")
            finish(.failed(label))
        } else if count < 65536 {
            finish(ProbeResult(label: "Short sample", seconds: delay, rate: 0, mediaURL: response?.url))
        } else {
            // Include connection setup in the short sample so a single buffered callback
            // cannot look like an instantaneous transfer.
            let rate = Double(min(count, limit)) * 8e-6 / max(0.01, clock - start)
            finish(ProbeResult(label: String(format: "%.1f Mbps", rate), seconds: delay, rate: rate, mediaURL: response?.url,
                               englishInSample: (matroska || avi) && Self.hasEnglishTrack(prefix),
                               decoded: decode && FrameCheck.local(prefix), needsConversion: matroska || avi))
        }
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        guard continuation != nil else { return }
        if let error {
            finish(.failed((error as? URLError)?.code == .timedOut ? "Timed out" : "Test failed"))
        } else {
            complete(task.response)
        }
    }
}
