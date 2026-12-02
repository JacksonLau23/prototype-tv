import Foundation

/// YouTube 24/7 直播源解析（对应 Android 版 YouTubeResolver）。
///
/// YouTube 直播的 HLS 地址带 expire 签名、绑定请求方 IP，几小时后必失效，
/// 所以频道表里只存 `ytlive://<videoId>`，播放前实时换回可用清单并缓存 15 分钟。
/// 端点顺序：YouTube 网页自带的 hlsManifestUrl → Invidious 公共实例兜底。
final class YouTubeResolver {

    static let shared = YouTubeResolver()
    static let prefix = "ytlive://"

    static func isYouTube(_ url: String) -> Bool { url.hasPrefix(prefix) }

    static func videoID(_ url: String) -> String {
        String(url.dropFirst(prefix.count)).trimmingCharacters(in: .whitespacesAndNewlines)
    }

    enum Outcome {
        case success(String)
        case failure(String)
    }

    private struct Entry {
        let url: String
        let at: Date
    }

    private let ttl: TimeInterval = 15 * 60
    private let queue = DispatchQueue(label: "com.lau.tv.youtube", qos: .userInitiated)
    private var cache: [String: Entry] = [:]
    private let cacheLock = NSLock()

    private let userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) "
        + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    /// Invidious 实例优先（2026-12 实测只有第一个稳定可用，其余作冗余），
    /// YouTube 网页放最后兜底 —— 新版网页已不再内联 hlsManifestUrl，成功率很低。
    private let endpoints = [
        "https://yt.chocolatemoo53.com/api/v1/videos/",
        "https://invidious.tiekoetter.com/api/v1/videos/",
        "https://yewtu.be/api/v1/videos/",
        "https://inv.nadeko.net/api/v1/videos/",
        "https://invidious.jing.rocks/api/v1/videos/",
        "https://www.youtube.com/watch?v="
    ]

    private let hlsPattern = "\"hlsManifestUrl\"\\s*:\\s*\"([^\"]+)\""

    // MARK: 对外接口

    /// 同步取缓存（主线程用），命中未过期地址直接返回
    func cachedURL(for id: String) -> String? {
        cacheLock.lock()
        defer { cacheLock.unlock() }
        guard let hit = cache[id], Date().timeIntervalSince(hit.at) < ttl else { return nil }
        return hit.url
    }

    /// 异步解析；回调在主线程
    func resolve(videoID id: String, completion: @escaping (Outcome) -> Void) {
        let id = id.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !id.isEmpty else {
            DispatchQueue.main.async { completion(.failure("YouTube 视频 ID 为空")) }
            return
        }
        if let hit = cachedURL(for: id) {
            completion(.success(hit))
            return
        }
        queue.async {
            self.attempt(id: id, index: 0, lastError: "无可用解析端点", completion: completion)
        }
    }

    // MARK: 内部

    private func attempt(id: String, index: Int, lastError: String,
                         completion: @escaping (Outcome) -> Void) {
        guard index < endpoints.count else {
            DispatchQueue.main.async { completion(.failure(lastError)) }
            return
        }

        let endpoint = endpoints[index]
        var target = endpoint + id
        if endpoint.contains("youtube.com/watch") { target += "&hl=en&gl=US" }

        guard let body = fetch(target) else {
            attempt(id: id, index: index + 1, lastError: "请求失败（\(hostName(endpoint))）", completion: completion)
            return
        }

        var found = endpoint.contains("/api/v1/videos/") ? parseInvidious(body) : parseWatchPage(body)
        if var url = found, url.hasPrefix("http") {
            // Invidious 的分片签名绑定实例后端 IP，加 local=true 让子清单与分片也走实例代理
            if endpoint.contains("/api/v1/videos/") && !url.contains("local=true") {
                url += (url.contains("?") ? "&" : "?") + "local=true"
            }
            cacheLock.lock()
            cache[id] = Entry(url: url, at: Date())
            cacheLock.unlock()
            found = url
            DispatchQueue.main.async { completion(.success(url)) }
        } else {
            attempt(id: id, index: index + 1, lastError: "未返回直播清单（\(hostName(endpoint))）", completion: completion)
        }
    }

    private func parseWatchPage(_ body: String) -> String? {
        guard let g = body.firstGroups(hlsPattern, caseInsensitive: false), g.count >= 2 else { return nil }
        return g[1]
            .replacingOccurrences(of: "\\u0026", with: "&")
            .replacingOccurrences(of: "\\/", with: "/")
    }

    private func parseInvidious(_ body: String) -> String? {
        guard let data = body.data(using: .utf8),
              let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return nil }
        for key in ["hlsUrl", "dashUrl"] {
            if let s = obj[key] as? String, !s.isEmpty, s != "null" { return s }
        }
        return nil
    }

    private func hostName(_ endpoint: String) -> String {
        URL(string: endpoint)?.host ?? endpoint
    }

    /// 在私有队列上同步取页面（不阻塞主线程）
    private func fetch(_ urlString: String) -> String? {
        guard let url = URL(string: urlString) else { return nil }
        var request = URLRequest(url: url, timeoutInterval: 15)
        request.setValue(userAgent, forHTTPHeaderField: "User-Agent")
        request.setValue("*/*", forHTTPHeaderField: "Accept")
        request.setValue("en-US,en;q=0.9", forHTTPHeaderField: "Accept-Language")
        // 绕过欧盟地区同意墙
        request.setValue("SOCS=CAI; CONSENT=YES+cb", forHTTPHeaderField: "Cookie")

        let semaphore = DispatchSemaphore(value: 0)
        var body: String?
        let task = URLSession.shared.dataTask(with: request) { data, response, _ in
            defer { semaphore.signal() }
            guard let data,
                  let http = response as? HTTPURLResponse,
                  (200..<300).contains(http.statusCode),
                  data.count < 8 * 1024 * 1024 else { return }
            body = String(data: data, encoding: .utf8)
        }
        task.resume()
        _ = semaphore.wait(timeout: .now() + 20)
        return body
    }
}
