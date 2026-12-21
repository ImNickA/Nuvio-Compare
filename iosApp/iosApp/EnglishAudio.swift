import AVFoundation

enum EnglishAudio {
    static func matches(_ tag: String?) -> Bool {
        guard let tag else { return false }
        let code = tag.lowercased().split(whereSeparator: { $0 == "-" || $0 == "_" }).first
        return code == "en" || code == "eng"
    }

    static func option(in group: AVMediaSelectionGroup) -> AVMediaSelectionOption? {
        group.options.filter { option in
            option.isPlayable && matches(option.extendedLanguageTag ?? option.locale?.identifier)
        }.sorted { left, right in
            left.hasMediaCharacteristic(.isMainProgramContent) && !right.hasMediaCharacteristic(.isMainProgramContent)
        }.first
    }

    static func check(_ url: URL, timeoutSeconds: UInt64 = 5) async -> Bool {
        let asset = AVURLAsset(url: url)
        let timeout = Task {
            try await Task.sleep(nanoseconds: timeoutSeconds * 1_000_000_000)
            asset.cancelLoading()
        }
        defer { timeout.cancel() }
        return await withTaskCancellationHandler {
            do {
                if let group = try await asset.loadMediaSelectionGroup(for: .audible) {
                    return option(in: group) != nil
                }
                let tracks = try await asset.loadTracks(withMediaType: .audio)
                guard tracks.count == 1, let track = tracks.first else { return false }
                if let tag = try await track.load(.extendedLanguageTag) { return matches(tag) }
                let code = try await track.load(.languageCode)
                return matches(code)
            } catch {
                return false
            }
        } onCancel: {
            asset.cancelLoading()
        }
    }
}
