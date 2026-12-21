import SwiftUI
import AVKit

struct TestSource: Identifiable {
    let id: Int
    let url: URL
    let title: String
    let detail: String
}

private struct Comparison: Identifiable {
    let id: String
    let sources: [TestSource]

    init?(_ note: Notification) {
        guard let key = note.userInfo?["event"] as? String,
              let rows = note.object as? [[String]] else { return nil }
        id = key
        sources = rows.enumerated().compactMap { index, row in
            guard row.count == 3, let url = URL(string: row[0]),
                  url.scheme?.lowercased() == "https", url.host != nil,
                  url.user == nil, url.password == nil else { return nil }
            return TestSource(id: index, url: url, title: row[1], detail: row[2])
        }
    }
}

struct StreamComparisonPresenter: ViewModifier {
    @State private var comparison: Comparison?
    @State private var choice: (String, [Int])?

    func body(content: Content) -> some View {
        content.onReceive(NotificationCenter.default.publisher(for: Notification.Name("NuvioCompareSources"))) {
            comparison = Comparison($0)
        }
        .onReceive(NotificationCenter.default.publisher(for: Notification.Name("NuvioVerifyBackup"))) { note in
            guard let event = note.userInfo?["event"] as? String,
                  let raw = note.object as? String, let url = URL(string: raw) else { return }
            Task { @MainActor in
                let result = await StreamProbe.measure(url)
                var verified = result.englishInSample
                if !verified && result.seconds.isFinite { verified = await EnglishAudio.check(url) }
                NotificationCenter.default.post(name: Notification.Name(event), object: verified ? "yes" : "no")
            }
        }
        .sheet(item: $comparison, onDismiss: {
            if let (event, index) = choice {
                choice = nil
                NotificationCenter.default.post(name: Notification.Name(event), object: index.map { String($0) }.joined(separator: ","))
            }
        }) { test in
            ComparisonList(test: test) { index in
                choice = (test.id, index)
                comparison = nil
            }
        }
    }
}

private struct ComparisonList: View {
    let test: Comparison
    let select: ([Int]) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var results: [Int: ProbeResult] = [:]
    @State private var video: TestSource?
    @State private var running = true
    @State private var english = Set<Int>()

    var ordered: [TestSource] {
        test.sources.filter { english.contains($0.id) }.sorted { a, b in
            let left = results[a.id]?.cost ?? .infinity
            let right = results[b.id]?.cost ?? .infinity
            return left == right ? a.id < b.id : left < right
        }
    }

    var body: some View {
        NavigationStack {
            List {
                Section {
                    if running {
                        ProgressView("Checking speed and English audio…")
                    } else if english.isEmpty {
                        Text("No English audio confirmed. Try another provider or broaden your resolution filter.")
                    }
                    ForEach(ordered) { source in
                        VStack(alignment: .leading, spacing: 7) {
                            Text(source.title).font(.headline)
                            Text("English audio · Source \(source.id + 1)").font(.subheadline).foregroundStyle(.green)
                            if source.detail != source.title && !source.detail.isEmpty {
                                Text(source.detail).font(.subheadline).lineLimit(2)
                            }
                            if let result = results[source.id] {
                                let time = result.seconds.isFinite ? String(format: " · %.2f s to first byte", result.seconds) : ""
                                Text(result.label + time).monospacedDigit().foregroundStyle(.secondary)
                            }
                            HStack(spacing: 20) {
                                Button("Play in Nuvio") { running = false
                                    select([source.id] + ordered.map(\.id).filter { $0 != source.id }) }
                                if results[source.id]?.englishInSample != true {
                                    Button { running = false; video = source } label: {
                                        Label("AirPlay", systemImage: "airplayvideo")
                                    }
                                }
                            }.buttonStyle(.bordered)
                        }.padding(.vertical, 4)
                    }
                } header: {
                    Text("\(results.count) of \(test.sources.count) tested · \(english.count) English")
                } footer: {
                    Text("Play in Nuvio tries the next tested English source if playback fails to start. Sorted by sample speed including connection time. Speed tests sample up to 512 KB. Audio checks use additional data. Links without a confirmed English track are hidden. Playlist timing measures only the playlist. AirPlay opens Apple’s player for compatible video. Choose your TV in its controls. Progress in Apple’s player is separate from Nuvio.")
                }
            }
            .navigationTitle("Compare streams")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Close") { dismiss() } }
                ToolbarItem(placement: .primaryAction) {
                    Button(running ? "Stop" : "Retest") {
                        if !running { results.removeAll(); english.removeAll() }
                        running.toggle()
                    }
                }
            }
        }
        .task(id: running) {
            guard running else { return }
            for source in test.sources {
                guard !Task.isCancelled else { return }
                let result = await StreamProbe.measure(source.url)
                guard !Task.isCancelled else { return }
                var verified = result.englishInSample
                if !verified && result.seconds.isFinite { verified = await EnglishAudio.check(source.url) }
                if verified {
                    guard !Task.isCancelled else { return }
                    english.insert(source.id)
                }
                results[source.id] = result
            }
            running = false
        }
        .fullScreenCover(item: $video) { source in
            ApplePlayback(url: source.url).ignoresSafeArea()
        }
    }
}

private struct ApplePlayback: UIViewControllerRepresentable {
    let url: URL
    func makeUIViewController(context: Context) -> AVPlayerViewController {
        let controller = AVPlayerViewController()
        let player = AVPlayer(url: url)
        player.allowsExternalPlayback = true
        controller.player = player
        player.setMediaSelectionCriteria(AVPlayerMediaSelectionCriteria(
            preferredLanguages: ["en", "eng"], preferredMediaCharacteristics: [.isMainProgramContent]
        ), forMediaCharacteristic: .audible)
        if let item = player.currentItem {
            Task { @MainActor [weak controller] in
                do {
                    let group = try await item.asset.loadMediaSelectionGroup(for: .audible)
                    guard controller?.player === player else { return }
                    if let group {
                        guard let option = EnglishAudio.option(in: group) else { return }
                        item.select(option, in: group)
                    }
                    player.play()
                } catch {
                    controller?.dismiss(animated: true)
                }
            }
        }
        return controller
    }
    func updateUIViewController(_ controller: AVPlayerViewController, context: Context) {}
    static func dismantleUIViewController(_ controller: AVPlayerViewController, coordinator: ()) {
        controller.player?.pause()
        controller.player = nil
    }
}
