import Foundation

/// 通用订阅解析器（与 Android SubscriptionResolver.java 对齐）。
/// 把 TVBox JSON / 文本直播列表（#genre# + 频道名,URL）归一成 M3U 文本，
/// 再交给 M3uParser 处理。点播 spider 配置会被忽略。
enum SubscriptionResolver {

    static let maxDepth = 4
    static let maxSources = 40
    static let maxChannels = 3000

    /// 粗判是否像可解析的订阅
    static func looksLikeSubscription(_ text: String) -> Bool {
        let t = text.trimmingCharacters(in: .whitespacesAndNewlines)
        if t.isEmpty { return false }
        if t.contains("#EXTINF") { return true }
        if t.hasPrefix("{") || t.hasPrefix("[") { return true }
        return isPlainList(t)
    }

    /// 把任意订阅内容解析成 M3U；失败返回 nil
    static func resolve(_ text: String, fetch: ((String) -> String?)? = nil) -> String? {
        resolve(text, fetch: fetch, depth: 0, seen: [])
    }

    private static func resolve(_ text: String, fetch: ((String) -> String?)?,
                                depth: Int, seen: Set<String>) -> String? {
        if depth > maxDepth { return nil }
        let t = stripBom(text).trimmingCharacters(in: .whitespacesAndNewlines)
        if t.isEmpty { return nil }
        if t.contains("#EXTINF") { return t }
        if t.hasPrefix("{") || t.hasPrefix("[") { return fromJson(t, fetch: fetch, depth: depth, seen: seen) }
        if isPlainList(t) { return fromPlain(t) }
        return nil
    }

    private static func stripBom(_ s: String) -> String {
        s.hasPrefix("\u{FEFF}") ? String(s.dropFirst()) : s
    }

    private static func isPlainList(_ t: String) -> Bool {
        if t.contains("#genre#") { return true }
        // 存在形如 "频道名,http" 的行
        for line in t.split(separator: "\n") {
            let l = line.trimmingCharacters(in: .whitespacesAndNewlines)
            if l.hasPrefix("#") || l.isEmpty { continue }
            if let comma = l.firstIndex(of: ",") {
                let url = String(l[l.index(after: comma)...]).trimmingCharacters(in: .whitespaces)
                if url.hasPrefix("http://") || url.hasPrefix("https://") { return true }
            }
        }
        return false
    }

    // MARK: - JSON

    private static func fromJson(_ text: String, fetch: ((String) -> String?)?,
                                 depth: Int, seen: Set<String>) -> String? {
        guard let data = text.data(using: .utf8),
              let root = try? JSONSerialization.jsonObject(with: data) else { return nil }
        var sb = "#EXTM3U\n"
        let count = walk(root, into: &sb, fetch: fetch, depth: depth, seen: seen, count: 0, group: "")
        return count > 0 ? sb : nil
    }

    private static func walk(_ node: Any, into sb: inout String, fetch: ((String) -> String?)?,
                             depth: Int, seen: Set<String>, count: Int, group: String) -> Int {
        if count >= maxChannels { return count }
        var n = count

        if let o = node as? [String: Any] {
            let g = firstString(o, group, ["group", "group-title", "groupTitle", "category", "type_name"])
            let name = firstString(o, "", ["name", "title", "channel", "channel_name"])
            let url = firstString(o, "", ["url", "play_url", "playUrl", "stream", "link"])

            if !name.isEmpty && isLiveUrl(url) {
                if isSubscriptionFile(url) {
                    return fetchChild(url, into: &sb, fetch: fetch, depth: depth, seen: seen, count: n)
                }
                sb += "#EXTINF:-1" + (g.isEmpty ? "" : " group-title=\"\(g)\"") + ",\(name)\n\(url)\n"
                return n + 1
            }

            let keys = ["live", "lives", "liveList", "live_list", "channels", "channelList",
                        "iptv", "tv", "list", "data", "items", "result"]
            for key in keys {
                guard let child = o[key] else { continue }
                if let s = child as? String {
                    if s.hasPrefix("http") { n = fetchChild(s, into: &sb, fetch: fetch, depth: depth, seen: seen, count: n) }
                } else if let c = child as? [String: Any] {
                    let u = firstString(c, "", ["url", "play_url", "stream", "link"])
                    let cname = firstString(c, "", ["name", "title"])
                    if isLiveUrl(u) && cname.isEmpty {
                        n = fetchChild(u, into: &sb, fetch: fetch, depth: depth, seen: seen, count: n)
                    } else {
                        n = walk(c, into: &sb, fetch: fetch, depth: depth, seen: seen, count: n, group: g)
                    }
                } else {
                    n = walk(child, into: &sb, fetch: fetch, depth: depth, seen: seen, count: n, group: g)
                }
                if n >= maxChannels { break }
            }
            return n
        }

        if let a = node as? [Any] {
            for v in a {
                if n >= maxChannels { break }
                if let s = v as? String {
                    if s.hasPrefix("http") { n = fetchChild(s, into: &sb, fetch: fetch, depth: depth, seen: seen, count: n) }
                } else {
                    n = walk(v, into: &sb, fetch: fetch, depth: depth, seen: seen, count: n, group: group)
                }
            }
        }
        return n
    }

    private static func fetchChild(_ url: String, into sb: inout String, fetch: ((String) -> String?)?,
                                   depth: Int, seen: Set<String>, count: Int) -> Int {
        var seen = seen
        guard let fetch = fetch, seen.count < maxSources, !seen.contains(url) else { return count }
        seen.insert(url)
        guard let child = fetch(url), let m3u = resolve(child, fetch: fetch, depth: depth + 1, seen: seen) else {
            return count
        }
        var n = count
        for line in m3u.split(separator: "\n") {
            let l = line.trimmingCharacters(in: .whitespacesAndNewlines)
            if l.isEmpty || l.hasPrefix("#EXTM3U") { continue }
            sb += l + "\n"
            if l.hasPrefix("#EXTINF") { n += 1 }
        }
        return n
    }

    // MARK: - 文本订阅

    private static func fromPlain(_ text: String) -> String? {
        var sb = "#EXTM3U\n"
        var group = ""
        var count = 0
        for raw in text.split(separator: "\n") {
            let line = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            if line.isEmpty { continue }
            if line.hasPrefix("#genre#") {
                group = String(line.dropFirst("#genre#".count)).trimmingCharacters(in: .whitespaces)
                continue
            }
            if line.hasPrefix("#") { continue }
            guard let comma = line.firstIndex(of: ",") else { continue }
            let name = String(line[..<comma]).trimmingCharacters(in: .whitespaces)
            var url = String(line[line.index(after: comma)...]).trimmingCharacters(in: .whitespaces)
            if name.isEmpty || !isLiveUrl(url) { continue }
            if let sep = url.firstIndex(of: "#") { url = String(url[..<sep]) }
            if let sep = url.firstIndex(of: "|") { url = String(url[..<sep]) }
            sb += "#EXTINF:-1" + (group.isEmpty ? "" : " group-title=\"\(group)\"") + ",\(name)\n\(url)\n"
            count += 1
            if count >= maxChannels { break }
        }
        return count > 0 ? sb : nil
    }

    // MARK: - 工具

    private static func firstString(_ o: [String: Any], _ fallback: String, _ keys: [String]) -> String {
        for k in keys {
            guard let v = o[k] else { continue }
            let s = String(describing: v).trimmingCharacters(in: .whitespaces)
            if !s.isEmpty && s.lowercased() != "null" { return s }
        }
        return fallback
    }

    private static func isSubscriptionFile(_ s: String) -> Bool {
        var l = s.lowercased()
        if let q = l.firstIndex(of: "?") { l = String(l[..<q]) }
        return l.hasSuffix(".m3u") || l.hasSuffix(".txt") || l.hasSuffix(".json") || l.contains("/list.")
    }

    private static func isLiveUrl(_ s: String) -> Bool {
        let l = s.lowercased()
        return l.hasPrefix("http://") || l.hasPrefix("https://")
            || l.hasPrefix("rtmp://") || l.hasPrefix("rtsp://")
    }
}
