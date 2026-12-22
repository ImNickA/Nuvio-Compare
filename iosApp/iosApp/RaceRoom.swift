import SwiftUI
import WebKit
import AVKit

struct ReplaySelection: Identifiable {
    let id = UUID()
    let round: String
    let session: String
    let slug: String
    init?(_ object: Any?) {
        guard let fields = (object as? String)?.components(separatedBy: "|"), fields.count == 3,
              fields[2].range(of: "^[a-z0-9-]+$", options: .regularExpression) != nil else { return nil }
        round = fields[0]
        session = fields[1]
        slug = fields[2]
    }
}

private struct Trace: Decodable {
    let key: Int
    let start: Double
    let path: [[Int]]
    let drivers: [String:String]
    let laps: [Int]
    static let races: [String:Trace] = {
        guard let url = Bundle.main.url(forResource: "RaceTraces", withExtension: "json"),
              let data = try? Data(contentsOf: url) else { return [:] }
        return (try? JSONDecoder().decode([String:Trace].self, from:data)) ?? [:]
    }()
}

private struct Sample: Decodable {
    let date: String
    let driver_number: Int
    let x: Int
    let y: Int
}

private enum ReplaySamples {
    static func decode(_ bytes:Data,trace:Trace) async throws -> [Int:[String:CGPoint]] {
        let rows = try JSONDecoder().decode([Sample].self,from:bytes)
        let fmt = ISO8601DateFormatter()
        let whole = ISO8601DateFormatter()
        fmt.formatOptions = [.withInternetDateTime,.withFractionalSeconds]
        var points = [Int:[String:CGPoint]]()
        var last = [Int:[String:Date]]()
        for row in rows where row.x != 0 || row.y != 0 {
            guard let code = trace.drivers[String(row.driver_number)], let time = fmt.date(from:row.date) ?? whole.date(from:row.date) else { continue }
            let second = Int(floor(time.timeIntervalSince1970-trace.start))
            if let previous=last[second]?[code], previous >= time { continue }
            last[second,default:[:]][code]=time
            points[second,default:[:]][code] = CGPoint(x:row.x,y:row.y)
        }
        return points
    }
}

private struct ReplayMap: View {
    let trace: Trace
    @State private var elapsed = 0
    @State private var running = false
    @State private var selected = "NOR"
    @State private var positions: [Int:[String:CGPoint]] = [:]
    @State private var status = "Load positions to start"
    @State private var enabled = false
    @State private var refresh = 0
    private var lap: Int { trace.laps.lastIndex(where: { $0 <= elapsed }) ?? 0 }
    private var block: Int { elapsed/30 }
    private var limit: Int { (trace.laps.last ?? 0)+120 }
    private func move(_ seconds:Int) { elapsed = min(limit,max(0,seconds)) }
    private func load() async {
        guard enabled else { return }
        let base = block*30
        status = "Loading OpenF1…"
        do {
            try await Task.sleep(nanoseconds: 350_000_000)
            let fmt = ISO8601DateFormatter()
            func stamp(_ t:Int)->String { String(fmt.string(from:Date(timeIntervalSince1970:trace.start+Double(t))).dropLast()) }
            let target = "https://api.openf1.org/v1/location?session_key=\(trace.key)&date%3E=\(stamp(base-1))&date%3C=\(stamp(base+40))"
            guard let url = URL(string:target) else { return }
            let (bytes,response) = try await URLSession.shared.data(from:url)
            guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw URLError(.badServerResponse) }
            let points = try await ReplaySamples.decode(bytes,trace:trace)
            try Task.checkCancellation()
            positions = positions.filter { $0.key >= base-30 && $0.key < base+60 }.merging(points) { _,new in new }
            status = points.isEmpty ? "No positions for this interval" : "OpenF1  ·  Historical positions"
        } catch {
            if !Task.isCancelled { status = "Positions unavailable. Tap retry." }
        }
    }
    var body: some View {
        VStack(alignment:.leading,spacing:12) {
            HStack {
                Text("LAP  \(lap+1)").font(.headline.bold())
                Spacer()
                Text(String(format:"%02d:%02d:%02d", elapsed/3600, elapsed/60%60, elapsed%60)).monospacedDigit()
            }
            Canvas { context,size in
                let xs = trace.path.map { $0[0] }
                let ys = trace.path.map { $0[1] }
                guard let x0=xs.min(),let y0=ys.min(),let x1=xs.max(),let y1=ys.max() else { return }
                let w = CGFloat(max(1,x1-x0)), h = CGFloat(max(1,y1-y0))
                let scale = min(size.width/(w+1),size.height/(h+1))*0.8
                func map(_ p:CGPoint)->CGPoint {
                    CGPoint(x:size.width/2+(p.x-CGFloat(x0)-w/2)*scale,y:size.height/2-(p.y-CGFloat(y0)-h/2)*scale)
                }
                var route = Path()
                route.addLines(trace.path.map { map(CGPoint(x:$0[0],y:$0[1])) })
                route.closeSubpath()
                context.stroke(route,with:.color(.white.opacity(0.15)),lineWidth:10)
                context.stroke(route,with:.color(.white.opacity(0.7)),lineWidth:2)
                let cars=positions[elapsed] ?? [:]
                for code in cars.keys.sorted(by:{ $0 != selected && $1 == selected }) {
                    guard let p=cars[code] else { continue }
                    let q=map(p)
                    let picked = code == selected
                    let r:CGFloat = picked ? 7 : 4
                    context.fill(Path(ellipseIn:CGRect(x:q.x-r,y:q.y-r,width:r*2,height:r*2)),with:.color(picked ? .orange : .mint))
                    if picked { context.draw(Text(code).font(.caption.bold()).foregroundColor(.orange),at:CGPoint(x:q.x,y:q.y-18)) }
                }
            }.frame(minHeight:150).background(Color.white.opacity(0.04),in:RoundedRectangle(cornerRadius:14))
            HStack {
                Text(status).font(.caption).foregroundColor(.secondary)
                Spacer()
                if enabled { Button("Retry") { refresh += 1 } }
            }
            if enabled {
                ScrollView(.horizontal,showsIndicators:false) {
                    HStack {
                        ForEach(trace.drivers.values.sorted(),id:\.self) { code in
                            Button(code) { selected=code }.tint(code == selected ? .orange : .white)
                        }
                    }
                }
            }
            Slider(value:Binding(get:{ Double(elapsed) },set:{ move(Int($0)) }),in:0...Double(limit),step:1)
            HStack {
                Button("−1s") { move(elapsed-1) }
                Spacer()
                Button(running ? "Pause map" : enabled ? "Run map" : "Start map") { enabled=true; running.toggle() }
                Spacer()
                Button("+1s") { move(elapsed+1) }
            }
            HStack {
                Button("‹ Lap") { move(trace.laps[max(0,lap-1)]) }
                Spacer()
                Button("Reset") { running=false; move(0) }
                Spacer()
                Button("Lap ›") { move(trace.laps[min(trace.laps.count-1,lap+1)]) }
            }
            Text("Start at lights out. Pause or adjust separately after video stops or cuts. Positions sampled each second.").font(.caption).foregroundColor(.secondary)
        }.padding().buttonStyle(.bordered).tint(.mint)
        .task(id:"\(block)-\(refresh)-\(enabled)") { await load() }
        .task(id:running) {
            while running && !Task.isCancelled {
                do { try await Task.sleep(nanoseconds:1_000_000_000) } catch { return }
                move(elapsed+1)
                if elapsed >= limit { running=false }
            }
        }
    }
}

private struct HostVideo: UIViewRepresentable {
    let url: URL
    final class Guard: NSObject, WKNavigationDelegate {
        let player: URL
        init(player: URL) { self.player=player }
        func webView(_ webView:WKWebView,decidePolicyFor action:WKNavigationAction,decisionHandler:@escaping (WKNavigationActionPolicy)->Void) {
            guard let frame=action.targetFrame, let destination=action.request.url else {
                decisionHandler(.cancel)
                return
            }
            // Keep the outer document stationary. Only the chosen player may occupy its child frame.
            let allowed = frame.isMainFrame ? destination.absoluteString == "about:blank" :
                destination == player && action.navigationType == .other
            decisionHandler(allowed ? .allow : .cancel)
        }
    }
    func makeCoordinator()->Guard { Guard(player:url) }
    func makeUIView(context:Context)->WKWebView {
        let config=WKWebViewConfiguration()
        config.websiteDataStore = .nonPersistent()
        config.allowsInlineMediaPlayback = true
        config.allowsAirPlayForMediaPlayback = true
        let web=WKWebView(frame:.zero,configuration:config)
        web.navigationDelegate=context.coordinator
        let src=url.absoluteString.replacingOccurrences(of:"&",with:"&amp;").replacingOccurrences(of:"\"",with:"&quot;").replacingOccurrences(of:"<",with:"&lt;")
        web.loadHTMLString("""
        <meta name="viewport" content="width=device-width, initial-scale=1">
        <body style="background:black;margin:0"><iframe style="border:0;width:100%;height:100%" sandbox="allow-scripts allow-same-origin allow-presentation" allow="fullscreen; picture-in-picture; encrypted-media" allowfullscreen src="\(src)"></iframe></body>
        """,baseURL:nil)
        return web
    }
    func updateUIView(_ web:WKWebView,context:Context) {}
    static func dismantleUIView(_ web:WKWebView,coordinator:Guard) { web.stopLoading(); web.pauseAllMediaPlayback(completionHandler:nil) }
}

private struct ReplayVideo: UIViewControllerRepresentable {
    let url: URL
    func makeUIViewController(context: Context) -> AVPlayerViewController {
        let controller = AVPlayerViewController()
        let player = AVPlayer(url: url)
        player.allowsExternalPlayback = true
        controller.player = player
        player.play()
        return controller
    }
    func updateUIViewController(_ controller: AVPlayerViewController, context: Context) {}
    static func dismantleUIViewController(_ controller: AVPlayerViewController, coordinator: ()) {
        controller.player?.pause()
        controller.player = nil
    }
}

struct RaceRoom: View {
    let transfer: (URL) -> Void
    @State private var direct: URL?
    @State private var useEmbed = false
    @State private var resolving = false
    let replay: ReplaySelection
    init(transfer: @escaping (URL) -> Void, replay: ReplaySelection) {
        self.transfer = transfer
        self.replay = replay
    }
    @Environment(\.dismiss) private var dismiss
    @State private var feeds=[URL]()
    @State private var chosen=0
    @State private var showMap=true
    @State private var loading=true
    @State private var retry=0
    private var trace:Trace? { replay.session == "Race" ? Trace.races[replay.round] : nil }
    static func sources(_ html:String)->[URL] {
        guard let regex=try? NSRegularExpression(pattern:#"(?i)<iframe\b[^>]*?\ssrc\s*=\s*["']([^"']+)["']"#) else { return [] }
        var result=[URL]()
        for m in regex.matches(in:html,range:NSRange(html.startIndex...,in:html)) {
            guard let range=Range(m.range(at:1),in:html) else { continue }
            let raw=String(html[range]).replacingOccurrences(of:"&amp;",with:"&")
            guard let u=URL(string:raw.hasPrefix("//") ? "https:"+raw : raw),u.scheme=="https",u.user==nil,u.password==nil,u.port==nil,
                  ["ok.ru","bysesukior.com","luluvdo.com","luluvid.com","vidara.so"].contains(u.host ?? ""),!result.contains(u) else { continue }
            result.append(u)
        }
        return result
    }
    var body: some View {
        VStack {
            HStack {
                Button("Done") { dismiss() }
                Spacer()
                Text("R\(replay.round)   /   \(replay.session)").bold()
                Spacer()
                if trace != nil { Button(showMap ? "Hide map" : "Show map") { showMap.toggle() } }
            }.padding()
            GeometryReader { box in
                let layout = box.size.width > 850 ? AnyLayout(HStackLayout()) : AnyLayout(VStackLayout())
                layout {
                    VStack {
                        if loading { ProgressView().frame(maxHeight:.infinity) }
                        else if feeds.indices.contains(chosen) {
                            ZStack {
                                if useEmbed {
                                    HostVideo(url:feeds[chosen]).id(feeds[chosen])
                                } else if let direct {
                                    ReplayVideo(url:direct).id(direct)
                                } else if resolving {
                                    ProgressView("Checking video…")
                                } else {
                                    Text("No direct video. Choose another source or open its embedded player.")
                                }
                            }.frame(maxWidth:.infinity,maxHeight:.infinity)
                            .task(id:feeds[chosen]) {
                                let target = feeds[chosen]
                                resolving = true
                                let value = await ReplayMedia.resolve(target)
                                guard !Task.isCancelled else { return }
                                direct = value
                                resolving = false
                            }
                            ScrollView(.horizontal,showsIndicators:false) {
                                HStack {
                                    if let direct, !useEmbed {
                                        Button("Nuvio player") { transfer(direct); dismiss() }
                                    }
                                    if !resolving {
                                        Button(useEmbed ? "Close embed" : "Web player") { useEmbed.toggle() }
                                    }
                                    ForEach(feeds.indices,id:\.self) { i in
                                        Button("\(i+1) · "+(feeds[i].host ?? "Feed")) { if chosen != i { direct=nil; useEmbed=false; resolving=true; chosen=i } }.tint(chosen==i ? .mint : .white)
                                    }
                                }
                            }
                        } else {
                            Text("No supported embedded player found.").frame(maxHeight:.infinity)
                            Button("Retry") { retry += 1 }
                        }
                        Text("FullRaces · Stay here for the map. The web player may show ads or spoilers.").font(.caption).foregroundColor(.secondary)
                    }.frame(maxWidth:.infinity,maxHeight:.infinity)
                    if showMap,let trace {
                        ScrollView { ReplayMap(trace:trace) }.frame(maxWidth:box.size.width > 850 ? 360 : .infinity)
                    }
                }
            }
        }.padding().background(Color.black.ignoresSafeArea()).preferredColorScheme(.dark).buttonStyle(.bordered)
        .task(id:retry) {
            loading=true
            defer { loading=false }
            guard let url=URL(string:"https://fullraces.com/"+replay.slug),
                  let (data,response)=try? await URLSession.shared.data(from:url),
                  response.url?.host=="fullraces.com" else { return }
            let sources=Self.sources(String(decoding:data,as:UTF8.self))
            feeds=sources.filter { $0.host=="ok.ru" } + sources.filter { $0.host != "ok.ru" }
        }
    }
}
