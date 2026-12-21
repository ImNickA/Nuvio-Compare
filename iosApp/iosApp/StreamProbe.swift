import Foundation

struct ProbeResult: Sendable {
    let label: String
    let seconds: Double
    let rate: Double
    var mediaURL: URL? = nil

    static func failed(_ reason: String) -> Self {
        Self(label: reason, seconds: .infinity, rate: 0)
    }

    // Project the observed end-to-end sample time to two MB.
    var cost: Double {
        rate > 0 ? 16 / rate : (seconds.isFinite ? 100 + seconds : .infinity)
    }
}

final class StreamProbe: NSObject, URLSessionDataDelegate, @unchecked Sendable {
    private static let limit = 512 * 1024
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

    static func measure(_ url: URL, configuration: URLSessionConfiguration = .ephemeral, useRange: Bool = true) async -> ProbeResult {
        guard url.scheme == "https", url.user == nil, url.password == nil else {
            return .failed("Unsupported URL")
        }
        let probe = StreamProbe()
        let config = configuration
        config.timeoutIntervalForResource = 5
        config.timeoutIntervalForRequest = 3
        config.urlCache = nil
        config.httpCookieStorage = nil
        config.urlCredentialStorage = nil
        let session = URLSession(configuration: config, delegate: probe, delegateQueue: nil)
        defer { session.invalidateAndCancel() }
        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData)
        request.setValue("no-cache", forHTTPHeaderField: "Cache-Control")
        if useRange { request.setValue("bytes=0-\(limit - 1)", forHTTPHeaderField: "Range") }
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
        prefix.append(data.prefix(512 - prefix.count))
        count += data.count
        if count >= Self.limit {
            complete(dataTask.response)
            dataTask.cancel()
        }
    }

    private func complete(_ response: URLResponse?) {
        guard let first else { return finish(.failed("Empty response")) }
        let delay = first - start
        let signature = String(decoding: prefix.dropFirst(4).prefix(4), as: UTF8.self)
        let container = ["ftyp", "moov", "wide", "mdat", "styp", "free"].contains(signature)
            || prefix.starts(with: [0x1a, 0x45, 0xdf, 0xa3])
            || prefix.starts(with: [0x00, 0x00, 0x01, 0xba])
            || (prefix.first == 0x47 && prefix.count > 376 && prefix[188] == 0x47 && prefix[376] == 0x47)
        let header = String(decoding: prefix, as: UTF8.self).trimmingCharacters(in: .whitespacesAndNewlines)
        if header.hasPrefix("#EXTM3U") {
            finish(ProbeResult(label: "HLS playlist only", seconds: delay, rate: 0, mediaURL: response?.url))
        } else if !container {
            finish(.failed("No recognizable video header"))
        } else if count < 65536 {
            finish(ProbeResult(label: "Short sample", seconds: delay, rate: 0, mediaURL: response?.url))
        } else {
            // Include connection setup in the short sample so a single buffered callback
            // cannot look like an instantaneous transfer.
            let rate = Double(min(count, Self.limit)) * 8e-6 / max(0.01, clock - start)
            finish(ProbeResult(label: String(format: "%.1f Mbps", rate), seconds: delay, rate: rate, mediaURL: response?.url))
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
