import Foundation
import AppKit

/// macOS 版在线更新：查询 GitHub Release（只认 Prototype-TV-macOS-*.zip / .dmg 附件）。
/// 与 Android Updater 对应，但 Mac 端只提示并打开浏览器下载，不自动替换自身。
enum Updater {

    static let repo = "JacksonLau23/prototype-tv"
    private static let api = "https://api.github.com/repos/\(repo)/releases/latest"

    struct Release {
        let tag: String
        let name: String
        let notes: String
        let htmlURL: String
        let assetName: String
        let assetURL: String
        let size: Int64

        func newerThan(_ current: String) -> Bool {
            Self.compare(tag, current) > 0
        }

        static func compare(_ a: String, _ b: String) -> Int {
            let pa = strip(a).split(separator: ".").map { Int($0) ?? 0 }
            let pb = strip(b).split(separator: ".").map { Int($0) ?? 0 }
            for i in 0..<max(pa.count, pb.count) {
                let x = i < pa.count ? pa[i] : 0
                let y = i < pb.count ? pb[i] : 0
                if x != y { return x > y ? 1 : -1 }
            }
            return 0
        }

        private static func strip(_ s: String) -> String {
            let t = s.trimmingCharacters(in: .whitespaces)
            if t.hasPrefix("v") || t.hasPrefix("V") { return String(t.dropFirst()) }
            return t
        }
    }

    enum Result {
        case update(Release)
        case current
        case failure(String)
    }

    static var currentVersion: String {
        Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0"
    }

    static func check(completion: @escaping (Result) -> Void) {
        DispatchQueue.global(qos: .userInitiated).async {
            let r = doCheck()
            DispatchQueue.main.async { completion(r) }
        }
    }

    private static func doCheck() -> Result {
        guard let url = URL(string: api) else { return .failure("更新地址无效") }
        var req = URLRequest(url: url, timeoutInterval: 15)
        req.setValue("Prototype-TV/\(currentVersion)", forHTTPHeaderField: "User-Agent")
        req.setValue("application/vnd.github+json", forHTTPHeaderField: "Accept")

        do {
            let (data, resp) = try Self.syncData(req)
            guard let http = resp as? HTTPURLResponse, http.statusCode == 200 else {
                return .failure("GitHub 返回 \( (resp as? HTTPURLResponse)?.statusCode ?? 0 )")
            }
            guard let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
                return .failure("解析更新数据失败")
            }
            let tag = json["tag_name"] as? String ?? ""
            let name = json["name"] as? String ?? tag
            let notes = json["body"] as? String ?? ""
            let html = json["html_url"] as? String ?? "https://github.com/\(repo)/releases"
            let assets = (json["assets"] as? [[String: Any]]) ?? []
            // 优先 DMG，其次 zip（兼容旧 Release）
            let candidates = assets.filter {
                let n = ($0["name"] as? String ?? "").lowercased()
                return n.contains("macos") && (n.hasSuffix(".dmg") || n.hasSuffix(".zip"))
            }
            let dmg = candidates.first { ($0["name"] as? String ?? "").lowercased().hasSuffix(".dmg") }
            let chosen = dmg ?? candidates.first
            let assetName = chosen?["name"] as? String ?? ""
            let assetURL = chosen?["browser_download_url"] as? String ?? html
            let size = chosen?["size"] as? Int64 ?? 0

            let release = Release(tag: tag, name: name, notes: notes, htmlURL: html,
                                  assetName: assetName, assetURL: assetURL, size: size)
            return release.newerThan(currentVersion) ? .update(release) : .current
        } catch {
            return .failure(error.localizedDescription)
        }
    }

    private static func syncData(_ req: URLRequest) throws -> (Data, URLResponse) {
        var result: (Data, URLResponse)?
        var failure: Error?
        let sem = DispatchSemaphore(value: 0)
        URLSession.shared.dataTask(with: req) { data, resp, err in
            if let err = err { failure = err }
            else if let data = data, let resp = resp { result = (data, resp) }
            sem.signal()
        }.resume()
        _ = sem.wait(timeout: .now() + 20)
        if let failure = failure { throw failure }
        guard let result = result else { throw NSError(domain: "Updater", code: -1,
                                                userInfo: [NSLocalizedDescriptionKey: "更新请求超时"]) }
        return result
    }

    /// 在浏览器打开 Release / 安装包页面
    static func openDownload(_ release: Release) {
        let u = release.assetURL.isEmpty ? release.htmlURL : release.assetURL
        if let url = URL(string: u) { NSWorkspace.shared.open(url) }
    }
}
