import Foundation

// MARK: - 频道模型

/// 一路直播频道。同名频道会合并成一条，urls 里保存多条备用线路。
struct Channel: Identifiable, Hashable {
    let id: String          // 合并键（规范化台名），同时作为收藏标识
    var name: String
    var group: String
    var logo: String
    var urls: [String]
    var region: String
    var order: Int
    var platform: String = ""
    /// v1.47：按线路记录自定义请求头（m3u 的 http-user-agent / http-referer）
    var uaByURL: [String: String] = [:]
    var refererByURL: [String: String] = [:]

    func userAgent(for url: String) -> String? { uaByURL[url] }
    func referer(for url: String) -> String? { refererByURL[url] }

    /// 可播放线路：http(s) 直连 + ytlive://（播放前由 YouTubeResolver 换成真实 HLS 地址）
    var playableURLs: [String] {
        urls.filter {
            $0.hasPrefix("http://") || $0.hasPrefix("https://") || $0.hasPrefix("ytlive://")
        }
    }

    var playable: Bool { !playableURLs.isEmpty }

    func hash(into hasher: inout Hasher) { hasher.combine(id) }
    static func == (a: Channel, b: Channel) -> Bool { a.id == b.id }
}

// MARK: - 字符串工具

extension String {
    func isMatching(_ pattern: String) -> Bool {
        range(of: pattern, options: .regularExpression) != nil
    }

    /// Java 版 replaceAll 的等价物（区分大小写）
    func removing(_ pattern: String) -> String {
        replacingOccurrences(of: pattern, with: "", options: .regularExpression)
    }

    func replacing(_ pattern: String, with template: String) -> String {
        replacingOccurrences(of: pattern, with: template, options: .regularExpression)
    }

    /// 返回整段匹配 + 各捕获组；匹配失败返回 nil
    func firstGroups(_ pattern: String, caseInsensitive: Bool = true) -> [String]? {
        let opts: NSRegularExpression.Options = caseInsensitive ? [.caseInsensitive] : []
        guard let re = try? NSRegularExpression(pattern: pattern, options: opts) else { return nil }
        let ns = self as NSString
        guard let m = re.firstMatch(in: self, range: NSRange(location: 0, length: ns.length)) else { return nil }
        var out: [String] = []
        for i in 0..<m.numberOfRanges {
            let r = m.range(at: i)
            out.append(r.location == NSNotFound ? "" : ns.substring(with: r))
        }
        return out
    }

    var hasChinese: Bool { isMatching("[\\u4e00-\\u9fa5]") }
}

// MARK: - 频道目录规则
//
// 与 Android 版 Catalog.java 保持一致：统一台名、归类、排序权重、同名合并。

enum Catalog {

    static let catCCTV = 0
    static let catSAT = 1
    static let catLocal = 2
    static let catHMT = 3
    static let catSport = 4
    static let catOther = 5

    static let categoryNames = ["央视", "卫视", "地方台", "港澳台", "体育", "其他"]

    private static let SAT_ORDER = [
        "湖南卫视", "浙江卫视", "江苏卫视", "东方卫视", "北京卫视", "深圳卫视",
        "安徽卫视", "山东卫视", "广东卫视", "天津卫视", "四川卫视", "湖北卫视",
        "河南卫视", "河北卫视", "福建东南卫视", "东南卫视", "江西卫视", "辽宁卫视",
        "黑龙江卫视", "吉林卫视", "山西卫视", "陕西卫视", "甘肃卫视", "宁夏卫视",
        "青海卫视", "新疆卫视", "西藏卫视", "云南卫视", "贵州卫视", "广西卫视",
        "内蒙古卫视", "海南卫视", "重庆卫视", "厦门卫视", "三沙卫视", "延边卫视",
        "兵团卫视", "康巴卫视", "安多卫视", "海峡卫视", "农林卫视", "山东教育卫视"
    ]

    private static let PROVINCE_ORDER = [
        "北京", "上海", "天津", "重庆", "广东", "江苏", "浙江", "山东", "河南",
        "四川", "湖北", "湖南", "河北", "福建", "安徽", "陕西", "辽宁", "江西",
        "广西", "山西", "云南", "贵州", "黑龙江", "吉林", "内蒙古", "新疆",
        "甘肃", "海南", "宁夏", "青海", "西藏", "香港", "澳门", "台湾"
    ]

    private static let NOT_LIVE = [
        "电影", "剧场", "动画", "动漫", "音乐", "游戏", "付费", "纪录", "测试",
        "公告", "更新时间", "支持作者", "解说", "轮播", "点播", "节目库"
    ]

    private static let JUNK = [
        "支持作者", "打赏", "捐赠", "官网", "izbds", "izbds.com", "www.", "更新时间", "公众号", "扫码"
    ]

    private static let CCTV_PATTERN = #"CCTV[-_ ]?(\d{1,2})(\+)?"#

    private static let PROVINCE_PATTERN =
        "(北京|上海|天津|重庆|广东|江苏|浙江|山东|河南|四川|湖北|湖南|河北|福建|安徽|陕西|辽宁|江西|"
        + "广西|山西|云南|贵州|黑龙江|吉林|内蒙古|新疆|甘肃|海南|宁夏|青海|西藏)"

    static func isJunkName(_ name: String) -> Bool {
        let lower = name.lowercased()
        return JUNK.contains { lower.contains($0.lowercased()) }
    }

    private static func isNotLive(_ group: String) -> Bool {
        NOT_LIVE.contains { group.contains($0) }
    }

    private static func isNotSportShow(_ name: String) -> Bool {
        ["斗地主", "广场舞", "垂钓", "购物", "棋牌"].contains { name.contains($0) }
    }

    /// 判断分组/台名属于哪一类
    static func category(group: String, name: String) -> Int {
        let g = group
        let n = name
        let gl = g.lowercased()
        let upper = n.uppercased()

        if isNotLive(g) || isJunkName(n) { return catOther }
        if g.contains("央视") || upper.hasPrefix("CCTV") || upper.hasPrefix("CGTN") { return catCCTV }
        if gl.contains("sport") { return catSport }
        if g.contains("卫") || n.contains("卫视") || n.contains("凤凰") { return catSAT }
        if g.contains("港澳") || g.contains("港·澳") || g.contains("香港")
            || g.contains("澳门") || g.contains("台湾") || g.contains("HK") { return catHMT }
        if g.contains("体育") || n.contains("体育") { return catSport }
        if isNotSportShow(n) { return catOther }
        if g.contains("频道") || g.contains("地方") || g.contains("省") { return catLocal }
        if (g + n).isMatching(PROVINCE_PATTERN) { return catLocal }
        return catOther
    }

    static func isTvChannel(_ cat: Int) -> Bool { cat <= catSport }

    /// 排序权重：央视 → 体育 → 卫视 → 地方 → 港澳台 → 其他
    static func order(group: String, name: String) -> Int {
        switch category(group: group, name: name) {
        case catCCTV:
            return 1000 + cctvIndex(name)
        case catSport:
            return 2000 + sportIndex(name)
        case catSAT:
            let i = indexOfAny(name, SAT_ORDER)
            return 3000 + (i >= 0 ? i : 300 + abs(stableHash(norm(name)) % 200))
        case catLocal:
            let p = indexOfAny(group + name, PROVINCE_ORDER)
            return 4000 + (p >= 0 ? p : 90) * 10
        case catHMT:
            return 5000
        default:
            return 6000
        }
    }

    private static func sportIndex(_ name: String) -> Int {
        let n = name.uppercased()
        if n.contains("NBA") { return 0 }
        if n.contains("NFL") { return 6 }
        if n.contains("ESPN") { return 12 }
        if n.contains("MLB") || n.contains("NHL") { return 18 }
        if n.contains("UFC") || n.contains("WWE") { return 24 }
        if n.contains("SKY SPORT") || n.contains("TNT") || n.contains("DAZN") { return 30 }
        if n.contains("EUROSPORT") || n.contains("FOX SPORT") || n.contains("BEIN") { return 36 }
        if n.contains("F1") || n.contains("MOTOGP") || n.contains("PREMIER") { return 42 }
        if n.contains("CCTV") || n.contains("体育") || n.contains("足球") || n.contains("篮球") { return 50 }
        return 80 + abs(stableHash(norm(name)) % 40)
    }

    static func isSportWanted(_ name: String) -> Bool {
        if name.hasChinese { return true }
        let n = name.uppercased()
        let keys = ["NBA", "NFL", "MLB", "NHL", "ESPN", "DAZN", "TNT", "SKY SPORT",
                    "EUROSPORT", "FOX SPORT", "BEIN", "UFC", "WWE", "F1", "MOTOGP",
                    "PREMIER", "CBS SPORT", "NBC SPORT", "GOLF", "PGA", "TENNIS",
                    "MMA", "FIFA", "FITE", "BELLATOR"]
        return keys.contains { n.contains($0) }
    }

    private static func cctvIndex(_ name: String) -> Int {
        let n = name.uppercased()
        if n.contains("CGTN") {
            if n.contains("纪录") || n.contains("DOC") { return 890 }
            return 800 + abs(stableHash(norm(name)) % 50)
        }
        if n.contains("8K") { return 785 }
        if n.contains("4K") { return 780 }
        // CCTV-4 欧洲 / 美洲 是海外版，排在 CCTV-17 之后，不插在国内频道序列中间
        if n.contains("欧洲") || n.contains("EUROPE") { return 175 }
        if n.contains("美洲") || n.contains("AMERICA") { return 176 }
        if let g = name.firstGroups(CCTV_PATTERN), g.count >= 3, let num = Int(g[1]) {
            return num * 10 + (g[2].isEmpty ? 0 : 5)
        }
        return 700 + abs(stableHash(norm(name)) % 50)
    }

    private static func indexOfAny(_ text: String, _ table: [String]) -> Int {
        for (i, k) in table.enumerated() where text.contains(k) { return i }
        return -1
    }

    /// 同名合并键
    static func key(_ name: String) -> String {
        var s = name.trimmingCharacters(in: .whitespacesAndNewlines)
        s = s.removing(#"[\(（\[【「].*?[\)）\]】」]"#)
        let upper = s.uppercased()
        if upper.contains("CCTV") && (upper.contains("4K") || upper.contains("8K")) {
            return "CCTV" + (upper.contains("8K") ? "8K" : "4K")
        }
        if upper.contains("CCTV"), let g = s.firstGroups(CCTV_PATTERN), g.count >= 3 {
            // CCTV-4 欧洲/美洲是独立频道，不能被归并为同一个 CCTV4
            if upper.contains("欧洲") { return "CCTV4EU" }
            if upper.contains("美洲") { return "CCTV4US" }
            return "CCTV" + g[1] + (g[2].isEmpty ? "" : "PLUS")
        }
        if upper.contains("CGTN") {
            return "CGTN" + norm(s.replacingOccurrences(of: "CGTN", with: ""))
        }
        if let r = s.range(of: "卫视"), s.distance(from: s.startIndex, to: r.lowerBound) > 0 {
            var head = String(s[s.startIndex..<r.lowerBound])
            head = head.removing("^(高清|超清|蓝光|HD|SD|CCTV台|电视)")
            return head + "卫视"
        }
        var k = norm(s)
        for w in COUNTRY_WORDS { k = k.replacingOccurrences(of: w, with: "") }
        return k
    }

    private static let COUNTRY_WORDS = [
        "LATINAMERICA", "ARGENTINA", "COLOMBIA", "MEXICO", "BRAZIL", "CHILE",
        "PERU", "GERMANY", "PORTUGAL", "NETHERLANDS", "SPAIN", "ITALY",
        "FRANCE", "TURKEY", "POLAND", "UNITEDSTATES", "USA"
    ]

    /// 去掉画质、线路后缀，只留台名主干
    static func norm(_ s: String) -> String {
        var r = s.uppercased()
        r = r.removing("HIGH|FHD|UHD|HD|SD|H265|H264|HEVC|1080P|720P|4K|8K")
        r = r.removing("高清|超清|标清|蓝光|原画|备用|线路|移动|电信|联通|测试")
        r = r.replacingOccurrences(of: #"[^\u4e00-\u9fa5A-Z0-9+]"#, with: "", options: .regularExpression)
        return r
    }

    static func display(_ name: String) -> String {
        let s = name.trimmingCharacters(in: .whitespacesAndNewlines)
        if s.isEmpty { return "未命名频道" }
        return s.replacing(#"\s+"#, with: " ")
    }

    static func groupLabel(_ group: String, _ name: String) -> String {
        if category(group: group, name: name) == catCCTV { return "央视" }
        if group.isEmpty { return "" }
        var g = group.removing(#"[\p{So}\p{Cn}]"#)
        g = g.replacingOccurrences(of: "央视频道", with: "央视")
        g = g.replacingOccurrences(of: "卫视频道", with: "卫视")
        return g.trimmingCharacters(in: .whitespaces)
    }

    // MARK: 地区

    private static let CC_NAME: [String: String] = [
        "cn": "中国大陆", "hk": "香港", "mo": "澳门", "tw": "台湾",
        "us": "美国", "uk": "英国", "gb": "英国", "jp": "日本", "kr": "韩国",
        "de": "德国", "fr": "法国", "it": "意大利", "es": "西班牙",
        "nl": "荷兰", "pt": "葡萄牙", "br": "巴西", "ar": "阿根廷",
        "mx": "墨西哥", "ca": "加拿大", "au": "澳大利亚", "in": "印度",
        "ru": "俄罗斯", "tr": "土耳其", "pl": "波兰", "se": "瑞典"
    ]

    private static let REGION_ORDER = [
        "中国大陆", "港澳台", "香港", "台湾", "澳门", "美国", "英国", "日本", "韩国", "加拿大", "澳大利亚",
        "德国", "法国", "意大利", "西班牙", "荷兰", "葡萄牙", "俄罗斯", "印度"
    ]

    static func regionRank(_ region: String) -> Int {
        if region == "中国" { return 0 }
        if let i = REGION_ORDER.firstIndex(of: region) { return i }
        return 90
    }

    static func regionOf(name: String, group: String, tvgId: String) -> String {
        if !tvgId.isEmpty, let g = tvgId.firstGroups(#"\.([a-z]{2})(?:@|$|[-_])"#), g.count >= 2,
           let cn = CC_NAME[g[1]] {
            return cn
        }
        // 央视 / CGTN 一律算国内，否则纯英文台名会掉进「其他」影响排序
        let up0 = name.uppercased()
        if up0.hasPrefix("CCTV") || up0.hasPrefix("CGTN") || group.contains("央视") {
            return "中国大陆"
        }
        // 分组已明确标注港澳台时直接采用（TVBS 等英文台名会被 TVB 关键词误判成香港）
        let g = group.trimmingCharacters(in: .whitespaces)
        if ["香港", "澳门", "台湾", "港澳台"].contains(g) { return g }
        let text = name + " " + group
        if name.hasChinese {
            if text.isMatching("澳门|澳视|澳亚|莲花|澳广视") { return "澳门" }
            if text.isMatching("香港|翡翠|明珠|TVB|ViuTV|HOY|开电视|港台电视|RTHK|凤凰|有线|HKIBC") { return "香港" }
            if text.isMatching("台湾|台视|中视|华视|民视|东森|三立|纬来|非凡|年代|八大|中天|TVBS|公视|龙华|龙祥|靖天|寰宇|大爱|客家|原民|爱尔达|博斯") { return "台湾" }
            if text.isMatching("港澳|港台") { return "港澳台" }
            return "中国大陆"
        }
        let up = text.uppercased()
        let kw: [(String, String)] = [
            ("UNITED STATES|USA|\\bUS\\b", "美国"), ("UNITED KINGDOM|\\bUK\\b", "英国"),
            ("JAPAN", "日本"), ("KOREA", "韩国"), ("GERMANY|DEUTSCH", "德国"),
            ("FRANCE", "法国"), ("ITALY|ITALIA", "意大利"), ("SPAIN|ESPAÑA", "西班牙"),
            ("NETHERLANDS", "荷兰"), ("PORTUGAL", "葡萄牙"), ("BRAZIL|BRASIL", "巴西"),
            ("ARGENTINA", "阿根廷"), ("MEXICO", "墨西哥"), ("CANADA", "加拿大"),
            ("INDIA", "印度"), ("TURKEY|TURKIYE", "土耳其"), ("AUSTRALIA", "澳大利亚"),
            ("RUSSIA", "俄罗斯"), ("POLAND", "波兰"), ("CHINA", "中国大陆")
        ]
        for (p, cn) in kw where up.isMatching(p) { return cn }
        return "其他"
    }

    // MARK: - 内容分类（与 Android MainActivity 保持一致）

    /// 音乐频道：音乐 / MTV / 嘻哈 / 说唱 / 古典 / 演唱会
    static func isMusic(name: String, group: String) -> Bool {
        let text = name + " " + group
        let up = text.uppercased()
        let u = up.replacingOccurrences(of: " ", with: "")
        if u.contains("CCTV15") || u.contains("CCTV-15") { return true }
        let cn = ["音乐", "音樂", "演唱会", "演唱會", "点歌", "點歌", "古典", "KTV", "金曲",
                  "音乐节", "嘻哈", "说唱", "說唱", "饶舌", "饒舌"]
        if cn.contains(where: text.contains) { return true }
        let en = ["MTV", "CHANNELV", "VH1", "MUSIC", "HIPHOP", "HIP-HOP", "RAP", "VEVO",
                  "REVOLT", "TRACEURBAN", "R&B", "DELUXE"]
        if en.contains(where: u.contains) { return true }
        // BET 按单词边界匹配，否则 "YouTube TalkSPORT" 里的 YOUTUBE+T 会误命中
        return up.isMatching("(^|[^A-Z])BET($|[^A-Z])")
    }

    static func isMusic(_ c: Channel) -> Bool { isMusic(name: c.name, group: c.group) }

    /// 电影 / 剧场 / 影院频道（v1.36）
    static func isMovie(name: String, group: String) -> Bool {
        let text = name + " " + group
        let up = (name + group).uppercased().replacingOccurrences(of: " ", with: "")
        if up.contains("CHC") { return true }
        let words = ["电影", "電影", "剧场", "劇場", "影院", "影劇", "影剧", "大片", "动作电影", "動作電影"]
        return words.contains(where: text.contains)
    }

    static func isMovie(_ c: Channel) -> Bool { isMovie(name: c.name, group: c.group) }

    /// 动画 / 动漫 / 少儿频道（v1.36）
    static func isAnimation(name: String, group: String) -> Bool {
        let text = name + " " + group
        let up = (name + group).uppercased().replacingOccurrences(of: " ", with: "")
        let words = ["动画", "動畫", "动漫", "動漫", "卡通", "少儿", "少兒", "儿童", "兒童", "宝贝", "寶貝", "亲子", "親子"]
        return words.contains(where: text.contains)
            || ["CARTOON", "NICKELODEON", "DISNEY", "BABYTV", "KIDS"].contains(where: up.contains)
    }

    static func isAnimation(_ c: Channel) -> Bool { isAnimation(name: c.name, group: c.group) }

    // MARK: - 海外国家 / 地区分类

    static let overseasChips = ["美国", "日本", "英国", "德国", "韩国", "法国", "俄罗斯", "国际"]

    private static let domesticGroups: Set<String> = [
        "央视", "卫视", "地方台", "香港", "台湾", "澳门", "港澳台", "联通IPTV", "影视", "北京"
    ]

    /// 台名里能直接判定国家的关键词，数组顺序即优先级
    private static let overseasKW: [(String, String)] = [
        ("BBC|SKY NEWS|CHANNEL 4|S4C|ITV", "英国"),
        ("CNN|FOX|ABC|CBS|NBC|PBS|BLOOMBERG|CNBC|ESPN|NBA|NFL|NHL|MLB|AMC|DISNEY|"
            + "NICKELODEON|PARAMOUNT|SHOWTIME|STARZ|SYFY|ION|TENNIS|GOLF|BET|MTV|VH1|"
            + "VEVO|REVOLT|HIPHOP|HIP-HOP|RAP|BIG TEN|SEC NETWORK|FOOD NETWORK|"
            + "TASTEMADE|WORLD POKER", "美国"),
        ("NHK|JAPAN", "日本"),
        ("ARIRANG|KOREA|KBS|MBC|SBS", "韩国"),
        ("DW|DEUTSCH|GERMANY|ARD|ZDF|RTL|BIBEL|3SAT|ARTE", "德国"),
        ("FRANCE|TV5|13EME|ALPE", "法国"),
        ("RUSSIA|RUSSIAN|MATCH!|MATCH4", "俄罗斯")
    ]

    static func isOverseasChip(_ chip: String) -> Bool { overseasChips.contains(chip) }

    /// 返回频道归属的海外国别；国内频道返回 nil。平台源（YouTube）单独成类。
    static func overseasChip(name: String, group: String, region: String) -> String? {
        let g = group.trimmingCharacters(in: .whitespaces)
        if domesticGroups.contains(g) { return nil }
        for c in overseasChips where c != "国际" && c == g { return c }
        for c in overseasChips where c != "国际" && c == region { return c }
        let up = name.uppercased()
        for (pattern, chip) in overseasKW where up.isMatching(pattern) { return chip }
        // 体育 / 音乐是混合分组，纯中文台名按国内台处理
        if (g == "体育" || g == "音乐") && name.hasChinese && !name.isMatching("[A-Za-z]{2,}") {
            return nil
        }
        // 已判定为国内地区的频道：只有明确的海外新闻台才进「国际」，
        // 否则 CCTV-5+ 这类台名会被兜底成海外频道
        if ["中国大陆", "香港", "台湾", "澳门", "港澳台"].contains(region) {
            if g == "海外新闻"
                && name.isMatching("半岛|欧洲新闻|法广|德国之声|今日俄罗斯|NHK|CNN|BBC|Alarm|France|DW|RT") {
                return "国际"
            }
            if category(group: g, name: name) != catOther { return nil }
            if name.hasChinese { return nil }
        }
        return "国际"
    }

    static func overseasChip(_ c: Channel) -> String? {
        overseasChip(name: c.name, group: c.group, region: c.region)
    }

    /// 海外国别 / 平台分类内部的二次分区
    static func overseasTag(_ c: Channel) -> String {
        if isMusic(c) { return "音乐" }
        let cat = category(group: c.group, name: c.name)
        if cat == catSport || c.group.lowercased().contains("sport") { return "体育" }
        let n = c.name.uppercased()
        if c.group == "海外新闻" || n.isMatching("NEWS|CNN|BBC|AL JAZEERA|EURONEWS|BLOOMBERG|CNBC|SKY|FRANCE 24|TRT|ARIRANG|NHK WORLD|DW ENGLISH") {
            return "新闻"
        }
        return "综合"
    }

    /// 稳定的字符串散列（避免 Swift Hasher 每次启动随机化导致排序抖动）
    static func stableHash(_ s: String) -> Int {
        var h: UInt32 = 2166136261
        for b in s.utf8 {
            h ^= UInt32(b)
            h = h &* 16777619
        }
        return Int(h % 100000)
    }

    /// 自然排序：CCTV-2 排在 CCTV-10 前
    static func naturalLess(_ a: String, _ b: String) -> Bool {
        let ac = Array(a), bc = Array(b)
        var i = 0, j = 0
        while i < ac.count && j < bc.count {
            let ca = ac[i], cb = bc[j]
            if ca.isNumber && cb.isNumber {
                let sa = i, sb = j
                while i < ac.count && ac[i].isNumber { i += 1 }
                while j < bc.count && bc[j].isNumber { j += 1 }
                var na = String(ac[sa..<i]), nb = String(bc[sb..<j])
                while na.count > 1 && na.hasPrefix("0") { na.removeFirst() }
                while nb.count > 1 && nb.hasPrefix("0") { nb.removeFirst() }
                if na.count != nb.count { return na.count < nb.count }
                if na != nb { return na < nb }
                if (i - sa) != (j - sb) { return (i - sa) < (j - sb) }
            } else {
                if ca != cb { return ca < cb }
                i += 1; j += 1
            }
        }
        return (ac.count - i) < (bc.count - j)
    }
}

// MARK: - M3U 解析

enum M3uParser {

    static func parse(_ text: String) -> [Channel] {
        let raw = parseRaw(text)
        var merged: [String: Channel] = [:]
        var order: [String] = []

        for c in raw {
            let k = Catalog.key(c.name)
            if k.isEmpty { continue }
            if var exist = merged[k] {
                for u in c.urls where !exist.urls.contains(u) && exist.urls.count < 8 {
                    exist.urls.append(u)
                }
                exist.uaByURL.merge(c.uaByURL) { a, _ in a }
                exist.refererByURL.merge(c.refererByURL) { a, _ in a }
                if exist.platform.isEmpty && !c.platform.isEmpty { exist.platform = c.platform }
                if (exist.group.isEmpty || exist.group.contains("更新时间")) && !c.group.isEmpty {
                    exist.group = c.group
                }
                merged[k] = exist
            } else {
                merged[k] = c
                order.append(k)
            }
        }

        let list = order.compactMap { merged[$0] }
        return list.sorted { a, b in
            let ra = Catalog.regionRank(a.region), rb = Catalog.regionRank(b.region)
            if ra != rb { return ra < rb }
            let oa = Catalog.order(group: a.group, name: a.name)
            let ob = Catalog.order(group: b.group, name: b.name)
            if oa != ob { return oa < ob }
            return Catalog.naturalLess(a.name, b.name)
        }
    }

    private static func parseRaw(_ text: String) -> [Channel] {
        var out: [Channel] = []
        var name: String?
        var group = ""
        var logo = ""
        var tvgId = ""
        var pendingUA: String?
        var pendingReferer: String?

        for rawLine in text.components(separatedBy: .newlines) {
            let line = rawLine.trimmingCharacters(in: .whitespaces)
            if line.isEmpty { continue }

            if line.hasPrefix("#EXTINF") {
                group = attr(line, "group-title") ?? ""
                logo = attr(line, "tvg-logo") ?? ""
                let tvgName = attr(line, "tvg-name") ?? ""
                tvgId = attr(line, "tvg-id") ?? ""
                pendingUA = attr(line, "http-user-agent")
                pendingReferer = attr(line, "http-referer")
                if let header = attr(line, "http-header") {
                    for part in header.components(separatedBy: CharacterSet(charactersIn: "&|")) {
                        guard let eq = part.firstIndex(of: "=") else { continue }
                        let k = part[..<eq].trimmingCharacters(in: .whitespaces).lowercased()
                        let v = String(part[part.index(after: eq)...]).trimmingCharacters(in: .whitespaces)
                        if v.isEmpty { continue }
                        if k == "referer" || k == "referrer" { pendingReferer = v }
                        else if k == "user-agent" { pendingUA = v }
                    }
                }
                var display = ""
                if let comma = line.lastIndex(of: ",") {
                    display = String(line[line.index(after: comma)...]).trimmingCharacters(in: .whitespaces)
                }
                if display.isEmpty { display = tvgName }
                if display.isEmpty { display = "未命名频道" }
                name = Catalog.display(clean(display))
            } else if line.hasPrefix("#EXTGRP:") {
                group = String(line.dropFirst("#EXTGRP:".count)).trimmingCharacters(in: .whitespaces)
            } else if line.hasPrefix("#") {
                continue
            } else if line.hasPrefix("http://") || line.hasPrefix("https://")
                        || line.hasPrefix("rtmp://") || line.hasPrefix("rtsp://")
                        || line.hasPrefix("ytlive://") || line.hasPrefix("twitchlive://") {
                let channelName = name ?? "频道 \(out.count + 1)"
                var c = Channel(id: Catalog.key(channelName),
                                name: channelName,
                                group: group,
                                logo: logo,
                                urls: [line],
                                region: Catalog.regionOf(name: channelName, group: group, tvgId: tvgId),
                                order: Catalog.order(group: group, name: channelName))
                if line.hasPrefix("ytlive://") { c.platform = "YouTube" }
                else if line.hasPrefix("twitchlive://") { c.platform = "Twitch" }
                if let ua = pendingUA { c.uaByURL[line] = ua }
                if let rf = pendingReferer { c.refererByURL[line] = rf }
                out.append(c)
                name = nil; group = ""; logo = ""; tvgId = ""
                pendingUA = nil; pendingReferer = nil
            }
        }
        return out
    }

    private static func clean(_ s: String) -> String {
        var r = s.removing(#"[\(（\[【「].*?[\)）\]】」]"#).trimmingCharacters(in: .whitespaces)
        r = r.removing(#"\s*[-_·|]+\s*$"#)
        return r.isEmpty ? s.trimmingCharacters(in: .whitespaces) : r
    }

    private static func attr(_ line: String, _ key: String) -> String? {
        let needle = key + "=\""
        guard let r = line.range(of: needle) else { return nil }
        let rest = line[r.upperBound...]
        guard let end = rest.firstIndex(of: "\"") else { return nil }
        return String(rest[rest.startIndex..<end])
    }
}
