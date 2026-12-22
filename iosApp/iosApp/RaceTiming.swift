import Foundation

// Public timing splits only. Do not treat standings, or the initial snapshot, as live coordinates.
struct SplitTracker {
    typealias Object = [String:Any]
    private struct Driver {
        var name = ""
        var counts = [0,0,0]
        var inPit = false
        var stopped = false
        var retired = false
        var lap = 90.0
        var marker: (Int,Date)?
    }
    private var drivers = [String:Driver]()
    private var active = false
    private var red = false
    private var matching = false
    let expectedStart: Date
    let session: String
    init(expectedStart:Date, session:String) {
        self.expectedStart=expectedStart
        self.session=session
    }
    private func indexed(_ value:Any?) -> [(Int,Object)] {
        if let array=value as? [Object] { return array.enumerated().map { ($0.offset,$0.element) } }
        guard let dict=value as? Object else { return [] }
        return dict.compactMap { key,value -> (Int,Object)? in
            guard let i=Int(key), let item=value as? Object else { return nil }
            return (i,item)
        }.sorted { $0.0 < $1.0 }
    }
    mutating func ingest(_ topic:String,_ body:Object,at time:Date?=nil) {
        switch topic {
        case "SessionInfo":
            guard let start=body["StartDate"] as? String, let offset=body["GmtOffset"] as? String else { return }
            let zone=(offset.hasPrefix("-") || offset.hasPrefix("+") ? "" : "+")+String(offset.prefix(offset.hasPrefix("-") || offset.hasPrefix("+") ? 6 : 5))
            let date=ISO8601DateFormatter().date(from:String(start.prefix(19))+zone)
            matching=(body["Name"] as? String)?.lowercased()==session.lowercased() &&
                abs(date?.timeIntervalSince(expectedStart) ?? .infinity)<5400
        case "SessionStatus":
            if let status=body["Status"] as? String { active=status=="Started" }
        case "TrackStatus":
            if let status=body["Status"] as? String { red=status=="5" }
        case "DriverList":
            for (number,row) in body {
                if let code=(row as? Object)?["Tla"] as? String,code.count==3 {
                    drivers[number,default:Driver()].name=code
                }
            }
        case "TimingData":
            guard let lines=body["Lines"] as? Object else { return }
            for (number,line) in lines {
                guard let row=line as? Object else { continue }
                var d=drivers[number] ?? Driver()
                d.inPit=row["InPit"] as? Bool ?? d.inPit
                d.stopped=row["Stopped"] as? Bool ?? d.stopped
                d.retired=row["Retired"] as? Bool ?? d.retired
                if let last=(row["LastLapTime"] as? Object)?["Value"] as? String {
                    let parts=last.split(separator:":").compactMap { Double($0) }
                    if parts.count==2 {
                        let lap=parts[0]*60+parts[1]
                        if (40...240).contains(lap) { d.lap=lap }
                    }
                }
                if d.inPit || d.stopped || d.retired { d.marker=nil }
                for (sector,data) in indexed(row["Sectors"]) where (0...2).contains(sector) {
                    let segments=indexed(data["Segments"])
                    if let last=segments.last { d.counts[sector]=max(d.counts[sector],last.0+1) }
                    guard let time, matching, active, !red, !d.inPit, !d.retired, !d.stopped,
                          d.counts.allSatisfy({ $0>0 }), segments.count==1,
                          let (i,segment)=segments.first,i>=0,
                          let status=segment["Status"] as? Int, [2048,2049,2051].contains(status) else { continue }
                    if time >= (d.marker?.1 ?? .distantPast) {
                        d.marker=(d.counts.prefix(sector).reduce(0,+)+i+1,time)
                    }
                }
                drivers[number]=d
            }
        default: break
        }
        if topic != "TimingData" && (!matching || !active || red) {
            for key in Array(drivers.keys) { drivers[key]?.marker=nil }
        }
    }
    func output(at now:Date) -> String {
        guard matching,active,!red else { return "" }
        return drivers.values.compactMap { d -> String? in
            guard let (index,stamp)=d.marker,!d.name.isEmpty else { return nil }
            let age=now.timeIntervalSince(stamp)
            guard age >= -1 && age < 12 else { return nil }
            let total=Double(d.counts.reduce(0,+))
            let estimate=(Double(index)/total+min(max(0,age)/d.lap,1/total)).truncatingRemainder(dividingBy:1)
            return d.name+"="+String(estimate)
        }.sorted().joined(separator:",")
    }
}

@MainActor final class RaceTiming {
    static let shared=RaceTiming()
    private var current: String?
    private var task: Task<Void,Never>?
    private var socket: URLSessionWebSocketTask?
    private var tracker: SplitTracker?
    func command(_ request:String) {
        let args=request.components(separatedBy:"|")
        guard let id=args.first, args.count==3 || current==id else { return }
        task?.cancel()
        socket?.cancel(with:.goingAway,reason:nil)
        current=nil
        tracker=nil
        guard args.count==3,let t=Double(args[1]) else { return }
        current=id
        task=Task {
            for attempt in 0..<3 {
                guard !Task.isCancelled else { return }
                tracker=SplitTracker(expectedStart: Date(timeIntervalSince1970:t/1000),session:args[2])
                do { try await listen(id) } catch {
                    guard !Task.isCancelled,current==id else { return }
                    NotificationCenter.default.post(name:Notification.Name(id),object:"")
                    if attempt<2 { try? await Task.sleep(nanoseconds:5_000_000_000) }
                }
            }
        }
    }
    private func listen(_ id:String) async throws {
        let client=URLSession(configuration:.ephemeral)
        defer { client.invalidateAndCancel() }
        var req=URLRequest(url:URL(string:"https://livetiming.formula1.com/signalrcore/negotiate?negotiateVersion=1")!,timeoutInterval:12)
        req.httpMethod="POST"
        let (data,_)=try await client.data(for:req)
        try Task.checkCancellation()
        guard let config=try JSONSerialization.jsonObject(with:data) as? [String:Any],
              let token=config["connectionToken"] as? String else { throw URLError(.badServerResponse) }
        var parts=URLComponents(string:"wss://livetiming.formula1.com/signalrcore")!
        parts.queryItems=[URLQueryItem(name:"id",value:token)]
        guard let url=parts.url else { throw URLError(.badURL) }
        let ws=client.webSocketTask(with:url)
        socket=ws
        ws.resume()
        try await ws.send(.string(#"{"protocol":"json","version":1}"#+"\u{1e}"))
        _=try await ws.receive()
        try await ws.send(.string(#"{"type":1,"invocationId":"1","target":"Subscribe","arguments":[["TimingData","DriverList","SessionInfo","SessionStatus","TrackStatus"]]}"#+"\u{1e}"))
        let ticker=Task { @MainActor in
            var ticks=0
            while !Task.isCancelled && current==id {
                try await Task.sleep(nanoseconds:500_000_000)
                ticks+=1
                NotificationCenter.default.post(name:Notification.Name(id),object:tracker?.output(at:Date()) ?? "")
                if ticks%24==0 {
                    do { try await ws.send(.string("{\"type\":6}\u{1e}")) }
                    catch { ws.cancel(with:.goingAway,reason:nil); return }
                }
            }
        }
        defer { ticker.cancel();ws.cancel(with:.goingAway,reason:nil) }
        while !Task.isCancelled {
            let frame=try await ws.receive()
            try Task.checkCancellation()
            let text:String
            switch frame {
            case .string(let s):text=s
            case .data(let d):text=String(decoding:d,as:UTF8.self)
            @unknown default:continue
            }
            for part in text.split(separator:"\u{1e}") {
                guard let msg=try? JSONSerialization.jsonObject(with:Data(part.utf8)) as? [String:Any] else { continue }
                if let initial=msg["result"] as? [String:Any] {
                    for (topic,value) in initial {
                        if let fields=value as? [String:Any] { tracker?.ingest(topic,fields) }
                    }
                } else if let args=msg["arguments"] as? [Any],args.count>=2,let topic=args[0] as? String,let body=args[1] as? [String:Any] {
                    tracker?.ingest(topic,body,at:Date())
                } else if msg["error"] != nil || msg["type"] as? Int == 7 { throw URLError(.badServerResponse) }
            }
        }
    }
}
