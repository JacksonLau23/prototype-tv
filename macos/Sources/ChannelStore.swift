import Foundation

/// 侧栏分类：与 Android 版 chips 一一对应，顺序可自定义持久化。
enum SidebarCategory: String, Hashable, Identifiable, CaseIterable {
    case all, favorites, recent
    case cctv, sat, local, hongkong, taiwan, macao
    case sport, music, movie, animation, youtube
    case us, jp, uk, de, kr, fr, ru, intl
    case other

    var id: String { rawValue }

    /// 默认顺序（「全部」固定首位，与 Android BASE_CHIPS 对齐）
    static let baseOrder: [SidebarCategory] = [
        .all, .favorites, .recent,
        .cctv, .sat, .local, .hongkong, .taiwan, .macao,
        .sport, .music, .movie, .animation, .youtube,
        .us, .jp, .uk, .de, .kr, .fr, .ru, .intl,
        .other
    ]

    /// 分组标题（自适应排序后各自归位，不按此分组重排）
    var section: String {
        switch self {
        case .all, .favorites, .recent: return "常用"
        case .cctv, .sat, .local, .hongkong, .taiwan, .macao: return "国家 / 地区"
        case .sport, .music, .movie, .animation, .youtube: return "内容分类"
        case .us, .jp, .uk, .de, .kr, .fr, .ru, .intl: return "海外频道"
        case .other: return "其他"
        }
    }

    var title: String {
        switch self {
        case .all: return "全部频道"
        case .favorites: return "收藏"
        case .recent: return "最近观看"
        case .cctv: return "央视"
        case .sat: return "卫视"
        case .local: return "地方台"
        case .hongkong: return "香港"
        case .taiwan: return "台湾"
        case .macao: return "澳门"
        case .sport: return "体育"
        case .music: return "音乐"
        case .movie: return "电影"
        case .animation: return "动画"
        case .youtube: return "YouTube"
        case .us: return "美国"
        case .jp: return "日本"
        case .uk: return "英国"
        case .de: return "德国"
        case .kr: return "韩国"
        case .fr: return "法国"
        case .ru: return "俄罗斯"
        case .intl: return "国际"
        case .other: return "其他频道"
        }
    }

    var symbol: String {
        switch self {
        case .all: return "square.grid.2x2"
        case .favorites: return "star.fill"
        case .recent: return "clock.arrow.circlepath"
        case .cctv: return "tv"
        case .sat: return "antenna.radiowaves.left.and.right"
        case .local: return "building.2"
        case .hongkong, .taiwan, .macao, .us, .jp, .uk, .de, .kr, .fr, .ru, .intl:
            return "globe"
        case .sport: return "sportscourt"
        case .music: return "music.note"
        case .movie: return "film"
        case .animation: return "sparkles.rectangle.stack"
        case .youtube: return "play.rectangle.fill"
        case .other: return "square.stack.3d.up"
        }
    }

    /// 海外国别 chip 对应的国家名
    var overseasName: String? {
        switch self {
        case .us: return "美国"
        case .jp: return "日本"
        case .uk: return "英国"
        case .de: return "德国"
        case .kr: return "韩国"
        case .fr: return "法国"
        case .ru: return "俄罗斯"
        case .intl: return "国际"
        default: return nil
        }
    }

    /// 收藏 / 最近为空时不显示（与 Android orderedChips 一致）
    @MainActor func isVisible(store: ChannelStore) -> Bool {
        switch self {
        case .favorites: return !store.favorites.isEmpty
        case .recent: return !store.recentIDs.isEmpty
        case .youtube: return store.all.contains { $0.platform == "YouTube" && $0.playable }
        default: return true
        }
    }
}

@MainActor
final class ChannelStore: ObservableObject {

    @Published private(set) var all: [Channel] = []
    @Published private(set) var sourceName = "内置频道表"
    @Published private(set) var errorText: String?

    @Published var favorites: Set<String> = [] {
        didSet { UserDefaults.standard.set(Array(favorites), forKey: "tv.favorites") }
    }
    @Published var recentIDs: [String] = [] {
        didSet { UserDefaults.standard.set(recentIDs, forKey: "tv.recent") }
    }
    /// 用户自定义分类顺序；「全部」始终固定在首位
    @Published var categoryOrder: [SidebarCategory] = SidebarCategory.baseOrder {
        didSet {
            UserDefaults.standard.set(categoryOrder.map(\.rawValue), forKey: "tv.categoryOrder")
        }
    }

    private var index: [String: Channel] = [:]

    init() {
        let defaults = UserDefaults.standard
        favorites = Set(defaults.stringArray(forKey: "tv.favorites") ?? [])
        recentIDs = defaults.stringArray(forKey: "tv.recent") ?? []
        if let saved = defaults.stringArray(forKey: "tv.categoryOrder"), !saved.isEmpty {
            var order = saved.compactMap(SidebarCategory.init(rawValue:)).filter { $0 != .all }
            for c in SidebarCategory.baseOrder where c != .all && !order.contains(c) {
                order.append(c)
            }
            categoryOrder = [.all] + order
        }
        loadBuiltin()
    }

    // MARK: 分类顺序

    var visibleCategories: [SidebarCategory] {
        categoryOrder.filter { $0.isVisible(store: self) }
    }

    func moveCategory(from source: Int, to destination: Int) {
        let visible = visibleCategories
        guard visible.indices.contains(source), visible.indices.contains(destination) else { return }
        let moved = visible[source]
        guard moved != .all else { return }  // 「全部」固定首位
        var order = categoryOrder
        order.removeAll { $0 == moved }
        // 插到目标分类在原顺序中的位置，保证未显示项不丢失
        let anchor = visible[destination]
        if let idx = order.firstIndex(of: anchor) {
            let insertAfter = anchor == .all || source < destination
            order.insert(moved, at: insertAfter ? idx + 1 : idx)
        } else {
            order.append(moved)
        }
        categoryOrder = order
    }

    func resetCategoryOrder() {
        categoryOrder = SidebarCategory.baseOrder
    }

    // MARK: 加载

    func loadBuiltin() {
        let candidates = [
            Bundle.main.url(forResource: "bjunicom", withExtension: "m3u"),
            Bundle.main.resourceURL?.appendingPathComponent("bjunicom.m3u")
        ].compactMap { $0 }

        for url in candidates {
            if let text = try? String(contentsOf: url, encoding: .utf8), !text.isEmpty {
                apply(text, name: "内置频道表")
                return
            }
        }
        errorText = "找不到内置频道表 bjunicom.m3u"
    }

    /// v1.49：当前生效的频道表原文，用于「订阅叠加」
    private var rawText = ""

    func importPlaylist(from url: URL, merge: Bool = false) {
        do {
            let text = try String(contentsOf: url, encoding: .utf8)
            apply(text, name: url.deletingPathExtension().lastPathComponent, merge: merge)
        } catch {
            errorText = "导入失败：\(error.localizedDescription)"
        }
    }

    func importPlaylist(text: String, name: String, merge: Bool) {
        apply(text, name: name, merge: merge)
    }

    /// 从订阅 URL 加载（m3u / TVBox json / txt），在后台抓取并解析，主线程回填。
    func importSubscription(url: String, merge: Bool = false) {
        guard let u = URL(string: url), ["http", "https"].contains(u.scheme?.lowercased() ?? "") else {
            errorText = "请输入 http(s) 开头的订阅地址"
            return
        }
        errorText = nil
        sourceName = "正在加载订阅…"
        URLSession.shared.dataTask(with: u) { [weak self] data, response, error in
            guard let self = self else { return }
            if let error = error {
                Task { @MainActor in self.errorText = "订阅加载失败：\(error.localizedDescription)" }
                return
            }
            guard let data = data, let raw = String(data: data, encoding: .utf8) else {
                Task { @MainActor in self.errorText = "订阅内容无法读取（编码或为空）" }
                return
            }
            let resolved = SubscriptionResolver.resolve(raw) { subUrl in
                guard let su = URL(string: subUrl) else { return nil }
                var req = URLRequest(url: su, timeoutInterval: 20)
                req.setValue("Mozilla/5.0", forHTTPHeaderField: "User-Agent")
                guard let d = try? URLSession.shared.synchronousData(with: req) else { return nil }
                return String(data: d, encoding: .utf8)
            }
            Task { @MainActor in
                if let m3u = resolved {
                    self.apply(m3u, name: "订阅 · \(u.host ?? "")", merge: merge)
                } else {
                    self.errorText = "这个订阅没解析出频道（支持 m3u/json/txt）"
                }
            }
        }.resume()
    }

    private func apply(_ text: String, name: String, merge: Bool = false) {
        // v1.43：json / txt 订阅先归一成 m3u
        let m3u = text.contains("#EXTINF") ? text : (SubscriptionResolver.resolve(text) ?? text)
        // v1.49：叠加模式把新源接在当前频道表后面，同名频道由解析器并成多线路
        let combined = (merge && rawText.contains("#EXTINF")) ? rawText + "\n" + m3u : m3u
        let parsed = M3uParser.parse(combined)
        guard !parsed.isEmpty else {
            errorText = "频道表解析结果为空"
            return
        }
        let before = merge ? all.count : 0
        rawText = combined
        all = parsed
        index = Dictionary(uniqueKeysWithValues: parsed.map { ($0.id, $0) })
        if merge {
            sourceName = "\(name) · 叠加 \(max(parsed.count - before, 0)) 个新频道，共 \(parsed.count) 个"
        } else {
            sourceName = "\(name) · \(parsed.count) 频道 / \(parsed.reduce(0) { $0 + $1.urls.count }) 线路"
        }
        errorText = nil
    }

    // MARK: 查询

    func channel(id: String) -> Channel? { index[id] }

    var playableCount: Int { all.filter(\.playable).count }

    func channels(in category: SidebarCategory) -> [Channel] {
        switch category {
        case .all:
            return all.filter(\.playable)
        case .favorites:
            return all.filter { favorites.contains($0.id) && $0.playable }
        case .recent:
            return recentIDs.compactMap { index[$0] }.filter(\.playable)
        case .cctv:
            return all.filter { $0.playable && Catalog.category(group: $0.group, name: $0.name) == Catalog.catCCTV }
        case .sat:
            return all.filter { $0.playable && Catalog.category(group: $0.group, name: $0.name) == Catalog.catSAT }
        case .local:
            return all.filter { $0.playable && Catalog.category(group: $0.group, name: $0.name) == Catalog.catLocal }
        case .hongkong, .taiwan, .macao:
            let region = category == .hongkong ? "香港" : category == .taiwan ? "台湾" : "澳门"
            return all.filter { $0.playable && $0.region == region }
        case .sport:
            return all.filter {
                $0.playable && (Catalog.category(group: $0.group, name: $0.name) == Catalog.catSport
                    || $0.name.replacingOccurrences(of: " ", with: "").uppercased().hasPrefix("CCTV-5"))
            }
        case .music:
            return all.filter { $0.playable && Catalog.isMusic($0) }
        case .movie:
            return all.filter { $0.playable && Catalog.isMovie($0) }
        case .animation:
            return all.filter { $0.playable && Catalog.isAnimation($0) }
        case .youtube:
            return all.filter { $0.playable && $0.platform == "YouTube" }
        case .us, .jp, .uk, .de, .kr, .fr, .ru, .intl:
            guard let country = category.overseasName else { return [] }
            return all.filter {
                $0.playable && $0.platform.isEmpty && Catalog.overseasChip($0) == country
            }
        case .other:
            let assigned = assignedChannelIDs
            return all.filter { $0.playable && !assigned.contains($0.id) }
        }
    }

    /// 已被任一其他分类收纳的频道 id，用于「其他频道」兜底去重
    private var assignedChannelIDs: Set<String> {
        var ids = Set<String>()
        for c in SidebarCategory.baseOrder where c != .all && c != .other {
            for channel in channels(in: c) { ids.insert(channel.id) }
        }
        return ids
    }

    func count(in category: SidebarCategory) -> Int { channels(in: category).count }

    /// 支持台名、分组、地区、拼音首字母无关的简单子串匹配
    func search(_ query: String, in list: [Channel]) -> [Channel] {
        let q = query.trimmingCharacters(in: .whitespaces)
        guard !q.isEmpty else { return list }
        let lower = q.lowercased()
        return list.filter {
            $0.name.lowercased().contains(lower)
                || $0.group.lowercased().contains(lower)
                || $0.region.contains(q)
        }
    }

    // MARK: 收藏 / 最近

    func isFavorite(_ c: Channel) -> Bool { favorites.contains(c.id) }

    func toggleFavorite(_ c: Channel) {
        if favorites.contains(c.id) {
            favorites.remove(c.id)
        } else {
            favorites.insert(c.id)
        }
    }

    func markWatched(_ c: Channel) {
        var list = recentIDs.filter { $0 != c.id }
        list.insert(c.id, at: 0)
        if list.count > 30 { list = Array(list.prefix(30)) }
        recentIDs = list
    }
}

// 同步 GET，仅供 SubscriptionResolver 的嵌套抓取回调使用（后台线程调用）
extension URLSession {
    func synchronousData(with request: URLRequest) throws -> Data {
        let semaphore = DispatchSemaphore(value: 0)
        var result: Data?
        var failure: Error?
        let task = self.dataTask(with: request) { data, _, err in
            result = data
            failure = err
            semaphore.signal()
        }
        task.resume()
        _ = semaphore.wait(timeout: .now() + 25)
        if let failure = failure { throw failure }
        return result ?? Data()
    }
}
