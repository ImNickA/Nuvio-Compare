import Combine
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
    @State private var viewer: ViewerRequest?
    @State private var checks: [String: Task<Void, Never>] = [:]
    @State private var comparison: Comparison?
    @State private var choice: (String, [Int])?

    func body(content: Content) -> some View {
        content.onReceive(NotificationCenter.default.publisher(for: Notification.Name("NuvioCompareSources"))) {
            comparison = Comparison($0)
        }
        .onReceive(NotificationCenter.default.publisher(for: Notification.Name("NuvioVerifyBackup"))) { note in
            guard let event = note.userInfo?["event"] as? String,
                  let raw = note.object as? String, let url = URL(string: raw) else { return }
            checks[event] = Task { @MainActor in
                defer { checks[event] = nil }
                let result = await StreamProbe.measure(url, backup: true)
                guard !Task.isCancelled else { return }
                var verified = result.englishInSample
                if !verified && result.seconds.isFinite {
                    verified = await EnglishAudio.check(url, timeoutSeconds: 8)
                }
                guard !Task.isCancelled else { return }
                let status = verified ? "yes" : (result.seconds.isFinite ? "English unconfirmed" : result.label)
                NotificationCenter.default.post(name: Notification.Name(event), object: status)
            }
        }
        .onReceive(NotificationCenter.default.publisher(for: Notification.Name("NuvioCancelBackup"))) { note in
            if let event = note.object as? String { checks[event]?.cancel() }
        }
        .onReceive(NotificationCenter.default.publisher(for: Notification.Name("NuvioViewerAirPlay"))) { note in
            guard let event = note.userInfo?["event"] as? String else { return }
            guard viewer == nil, comparison == nil, let raw = note.object as? String,
                  let url = URL(string: raw), url.scheme?.lowercased() == "https",
                  url.host != nil, url.user == nil, url.password == nil else {
                NotificationCenter.default.post(name: Notification.Name(event), object: "")
                return
            }
            let start = Double(note.userInfo?["start"] as? String ?? "") ?? 0
            viewer = ViewerRequest(id: event, url: url, start: max(0, start / 1000))
        }
        .onReceive(NotificationCenter.default.publisher(for: Notification.Name("NuvioDismissAirPlay"))) { note in
            if let event = note.object as? String, event == viewer?.id { viewer = nil }
        }
        .fullScreenCover(item: $viewer) { ViewerAirPlay(request: $0) }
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

private struct ViewerRequest: Identifiable {
    let id: String
    let url: URL
    let start: Double
}

private struct TVPicker: UIViewRepresentable {
    func makeUIView(context: Context) -> AVRoutePickerView {
        let view = AVRoutePickerView()
        view.prioritizesVideoDevices = true
        view.tintColor = .white
        view.activeTintColor = .systemBlue
        return view
    }
    func updateUIView(_ view: AVRoutePickerView, context: Context) {}
}

private struct ViewerAirPlay: View {
    let request: ViewerRequest
    @Environment(\.dismiss) private var dismiss
    @State private var player = AVPlayer()
    @State private var failure: String?
    @State private var ready = false

    var body: some View {
        VStack(spacing: 0) {
            HStack {
                Button("Done") { dismiss() }.padding()
                Spacer()
                Text("AirPlay").font(.headline)
                Spacer()
                TVPicker().frame(width: 48, height: 48).padding(.horizontal)
            }
            ZStack {
                VideoPlayer(player: player)
                if let failure {
                    VStack(spacing: 14) {
                        Text(failure).font(.headline)
                        Text("Tap Done, then try Screen Mirroring in Control Centre or choose another stream.")
                    }.multilineTextAlignment(.center).padding().background(.regularMaterial, in: RoundedRectangle(cornerRadius: 14))
                } else if !ready {
                    ProgressView("Preparing video…").padding()
                }
            }
        }
        .background(Color.black.ignoresSafeArea())
        .onReceive(player.publisher(for: \.currentItem).compactMap { $0 }
            .map { $0.publisher(for: \.status) }.switchToLatest()) { status in
            if status == .failed { failure = "Apple’s player couldn’t open this stream." }
        }
        .task {
            let asset = AVURLAsset(url: request.url)
            do {
                guard try await asset.load(.isPlayable), !Task.isCancelled else {
                    failure = "Apple’s player can’t play this format."
                    return
                }
                let group = try await asset.loadMediaSelectionGroup(for: .audible)
                guard !Task.isCancelled else { return }
                let item = AVPlayerItem(asset: asset)
                if let group {
                    guard let option = EnglishAudio.option(in: group) else {
                        failure = "No selectable English audio track."
                        return
                    }
                    item.select(option, in: group)
                }
                player.allowsExternalPlayback = true
                player.replaceCurrentItem(with: item)
                if request.start > 0 {
                    await player.seek(to: CMTime(seconds: request.start, preferredTimescale: 1000))
                }
                guard !Task.isCancelled, failure == nil else { return }
                ready = true
                player.play()
            } catch {
                failure = "Apple’s player couldn’t load this stream."
            }
        }
        .onDisappear {
            player.pause()
            let time = player.currentTime().seconds
            let valid = ready && failure == nil && time.isFinite && time > 0 && time < 1e9
            player.replaceCurrentItem(with: nil)
            NotificationCenter.default.post(name: Notification.Name(request.id),
                                            object: valid ? String(Int64(time * 1000)) : "")
        }
    }
}
