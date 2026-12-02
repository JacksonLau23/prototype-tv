import Foundation

enum SidebarCategory: Hashable, Identifiable {
    case all, favorites, recent, cctv, sat, local, hmt, sport, overseas, other

    var id: Self { self }

    var title: String {
        switch self {
        case .all: return "全部频道"
        case .favorites: return "收藏"
        case .recent: return "最近观看"
        case .cctv: return "央视"
        case .sat: return "卫视"
        case .local: return "地方台"
        case .hmt: return "港澳台"
        case .sport: return "体育"
        case .overseas: return "海外"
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
        case .hmt: return "globe.asia.australia"
        case .sport: return "sportscourt"
        case .overseas: return "airplane"
        case .other: return "music.note.tv"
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

    private var index: [String: Channel] = [:]

    init() {
        favorites = Set(UserDefaults.standard.stringArray(forKey: "tv.favorites") ?? [])
        recentIDs = UserDefaults.standard.stringArray(forKey: "tv.recent") ?? []
        loadBuiltin()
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

    func importPlaylist(from url: URL) {
        do {
            let text = try String(contentsOf: url, encoding: .utf8)
            apply(text, name: url.deletingPathExtension().lastPathComponent)
        } catch {
            errorText = "导入失败：\(error.localizedDescription)"
        }
    }

    func importPlaylist(text: String, name: String) {
        apply(text, name: name)
    }

    private func apply(_ text: String, name: String) {
        let parsed = M3uParser.parse(text)
        guard !parsed.isEmpty else {
            errorText = "频道表解析结果为空"
            return
        }
        all = parsed
        index = Dictionary(uniqueKeysWithValues: parsed.map { ($0.id, $0) })
        sourceName = "\(name) · \(parsed.count) 频道 / \(parsed.reduce(0) { $0 + $1.urls.count }) 线路"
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
        case .hmt:
            return all.filter { $0.playable && Catalog.category(group: $0.group, name: $0.name) == Catalog.catHMT }
        case .sport:
            return all.filter { $0.playable && Catalog.category(group: $0.group, name: $0.name) == Catalog.catSport }
        case .overseas:
            return all.filter {
                $0.playable && $0.region != "中国大陆" && !["香港", "台湾", "澳门", "港澳台"].contains($0.region)
            }
        case .other:
            return all.filter {
                $0.playable && Catalog.category(group: $0.group, name: $0.name) == Catalog.catOther
            }
        }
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
