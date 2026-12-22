import AVFoundation
import Foundation

enum FrameCheck {
    // Muted, offscreen player. Check actual decoded pixels, including for live HLS.
    @MainActor static func live(_ url: URL) async -> Bool {
        let item = AVPlayerItem(url: url)
        item.preferredForwardBufferDuration = 1
        let output = AVPlayerItemVideoOutput(pixelBufferAttributes: nil)
        item.add(output)
        let player = AVPlayer(playerItem: item)
        player.isMuted = true
        player.allowsExternalPlayback = false
        player.automaticallyWaitsToMinimizeStalling = false
        defer {
            player.pause()
            item.remove(output)
            player.replaceCurrentItem(with: nil)
        }
        player.playImmediately(atRate: 1)
        for _ in 0..<100 {
            guard !Task.isCancelled, item.status != .failed else { return false }
            if item.status == .readyToPlay && output.hasNewPixelBuffer(forItemTime: item.currentTime()) {
                return true
            }
            do { try await Task.sleep(nanoseconds: 100_000_000) } catch { return false }
        }
        return false
    }

    static func local(_ data: Data) -> Bool {
        let file = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: file) }
        do { try data.write(to: file, options: .atomic) } catch { return false }
        return compareFrame(file.path) == 1
    }

    static func apple(_ url: URL) async -> Bool {
        let asset = AVURLAsset(url: url)
        let generator = AVAssetImageGenerator(asset: asset)
        generator.maximumSize = CGSize(width: 192, height: 108)
        let timer = Task {
            try await Task.sleep(nanoseconds: 7_000_000_000)
            generator.cancelAllCGImageGeneration()
            asset.cancelLoading()
        }
        defer { timer.cancel() }
        return await withTaskCancellationHandler {
            do {
                _ = try await generator.image(at: .zero)
                return !Task.isCancelled
            } catch { return false }
        } onCancel: {
            generator.cancelAllCGImageGeneration()
            asset.cancelLoading()
        }
    }
}

enum TVError: String, LocalizedError {
    case storage = "This file is too large for temporary conversion. Use Screen Mirroring instead."
    case response = "Conversion needs a complete video file with a known size."
    case english = "No English audio track was identified."
    case codec = "Conversion supports H.264 or HEVC video only."
    case conversion = "This file couldn’t be converted. Try Screen Mirroring instead."
    var errorDescription: String? { rawValue }
}

// Each conversion has its own ephemeral session. Reject unbounded downloads and
// preserve enough storage for both files, AAC expansion and system headroom.
final class TVDownload: NSObject, URLSessionDownloadDelegate, @unchecked Sendable {
    private let folder: URL
    private var continuation: CheckedContinuation<URL, Error>?
    private var expected: Int64?
    private var percent = -1
    private let progress: @Sendable (Int) -> Void
    init(folder: URL, progress: @escaping @Sendable (Int) -> Void) {
        self.folder = folder
        self.progress = progress
    }

    func fetch(_ url: URL) async throws -> URL {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.urlCredentialStorage = nil
        configuration.httpCookieStorage = nil
        configuration.timeoutIntervalForRequest = 25
        configuration.timeoutIntervalForResource = 1800
        let session = URLSession(configuration: configuration, delegate: self, delegateQueue: nil)
        defer { session.invalidateAndCancel() }
        let task = session.downloadTask(with: url)
        return try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { reply in
                continuation = reply
                task.resume()
                if Task.isCancelled { task.cancel() }
            }
        } onCancel: { task.cancel() }
    }

    private func finish(_ result: Result<URL, Error>) {
        let reply = continuation
        continuation = nil
        reply?.resume(with: result)
    }
    func urlSession(_ session: URLSession, task: URLSessionTask,
                    willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        completionHandler(request.url?.scheme == "https" && request.url?.user == nil && request.url?.password == nil ? request : nil)
    }

    func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask,
                    didWriteData bytesWritten: Int64, totalBytesWritten: Int64, totalBytesExpectedToWrite size: Int64) {
        guard continuation != nil else { return }
        if expected == nil {
            let free = (try? folder.resourceValues(forKeys: [.volumeAvailableCapacityKey]).volumeAvailableCapacity) ?? 0
            guard size > 0, (downloadTask.response as? HTTPURLResponse)?.statusCode == 200 else {
                finish(.failure(TVError.response)); downloadTask.cancel(); return
            }
            guard size <= 3_000_000_000, Int64(free) > 2 * size + 1_500_000_000 else {
                finish(.failure(TVError.storage)); downloadTask.cancel(); return
            }
            expected = size
        }
        if size > 0 && totalBytesWritten <= size {
            let current = Int(100 * totalBytesWritten / size)
            if current > percent { percent = current; progress(current) }
        }
        if totalBytesWritten > size || size != expected {
            finish(.failure(TVError.response)); downloadTask.cancel()
        }
    }
    func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask,
                    didFinishDownloadingTo location: URL) {
        guard continuation != nil else { return }
        guard let expected, expected == downloadTask.countOfBytesReceived else { finish(.failure(TVError.response)); return }
        let input = folder.appendingPathComponent("original")
        do {
            try FileManager.default.moveItem(at: location, to: input)
            finish(.success(input))
        } catch { finish(.failure(error)) }
    }
    func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        if let error { finish(.failure(error)) }
    }
}

enum TVConversion {
    static func prepare(_ url: URL, folder: URL, progress: @escaping @Sendable (Int) -> Void) async throws -> URL {
        let fm = FileManager.default
        try fm.createDirectory(at: folder, withIntermediateDirectories: true)
        do {
            let input = try await TVDownload(folder: folder, progress: progress).fetch(url)
            defer { try? fm.removeItem(at: input) }
            try Task.checkCancellation()
            let output = folder.appendingPathComponent("video.mp4")
            let result = compareMP4(input.path, output.path) { Task.isCancelled ? 1 : 0 }
            try Task.checkCancellation()
            switch result {
            case 0: return output
            case -2: throw TVError.english
            case -3: throw TVError.codec
            default: throw TVError.conversion
            }
        } catch {
            try? fm.removeItem(at: folder)
            throw error
        }
    }
}
