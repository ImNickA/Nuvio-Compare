import Foundation

final class Fixture: URLProtocol, @unchecked Sendable {
    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func stopLoading() {}
    override func startLoading() {
        let range = request.value(forHTTPHeaderField: "Range")
        if request.url?.lastPathComponent != "transient" { precondition(request.url?.lastPathComponent == "retry" ? range == nil : range == "bytes=0-524287") }
        let url = request.url!
        let path = url.lastPathComponent
        let response = HTTPURLResponse(url: url, statusCode: path == "bad" ? 403 : 206,
            httpVersion: nil, headerFields: ["Content-Type": "video/mp4"])!
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        if path == "retry" || (path == "transient" && range == nil) {
            client?.urlProtocol(self, didLoad: Data([0x1a, 0x45, 0xdf, 0xa3]) + Data(repeating: 1, count: 80000))
        } else if path == "json" {
            client?.urlProtocol(self, didLoad: Data("{}".utf8))
        } else if path == "avi" {
            client?.urlProtocol(self, didLoad: Data("RIFF0000AVI ".utf8) + Data(repeating: 0, count: 80000))
        } else if path == "m2ts" {
            var data = Data(repeating: 0, count: 80000)
            for i in stride(from: 4, to: data.count, by: 192) { data[i] = 0x47 }
            client?.urlProtocol(self, didLoad: data)
        } else if path == "invalid" {
            client?.urlProtocol(self, didLoad: Data(repeating: 0, count: 524288))
        } else if path == "video" {
            client?.urlProtocol(self, didLoad: Data([0, 0, 0, 24]) + Data("ftyp".utf8) + Data(repeating: 0, count: 524280))
        } else {
            client?.urlProtocol(self, didLoad: Data((path == "hls" ? "#EXTM3U" : "<html>").utf8))
        }
        client?.urlProtocolDidFinishLoading(self)
    }
}

@main struct Checks {
    static func main() async {
        for path in ["video","bad","hls","html","json","avi","m2ts","invalid","retry"] {
            let config = URLSessionConfiguration.ephemeral
            config.protocolClasses = [Fixture.self]
            let result = await StreamProbe.measure(URL(string:"https://example.invalid/" + path)!, configuration: config, useRange: path != "retry")
            print(path, result.label)
            switch path {
            case "retry": precondition(result.mediaURL?.lastPathComponent == "retry")
            case "json": precondition(result.label == "Server returned a data message")
            case "html": precondition(result.label == "Web page returned")
            case "video", "avi", "m2ts": precondition(result.rate > 0 && result.cost.isFinite)
            case "bad": precondition(result.label == "HTTP 403")
            case "hls": precondition(result.rate == 0 && result.label == "HLS playlist only")
            default: precondition(result.cost.isInfinite)
            }
        }
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [Fixture.self]
        let recovered = await StreamProbe.recover(URL(string:"https://example.invalid/transient")!, configuration: configuration)
        precondition(recovered.mediaURL != nil)
        print("Transient failure recovered")
        let slow = ProbeResult(label:"slow",seconds:0.1,rate:2)
        let fast = ProbeResult(label:"fast",seconds:0.4,rate:20)
        precondition(fast.cost < slow.cost)
        print("Ranking passed")
    }
}
