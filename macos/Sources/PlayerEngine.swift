import AVFoundation
import Combine
import SwiftUI

/// 播放引擎：负责起播、备用线路自动切换、卡顿看门狗与码率显示。
@MainActor
final class PlayerEngine: ObservableObject {

    let player = AVPlayer()

    @Published private(set) var channel: Channel?
    @Published private(set) var lineIndex = 0
    @Published private(set) var lineCount = 0
    @Published private(set) var currentURL = ""
    @Published private(set) var notice = ""
    @Published private(set) var isPlaying = false
    @Published private(set) var isBuffering = false
    /// 新频道还没有出画（或彻底失败）时置 true：UI 会遮住旧频道的残留画面
    @Published private(set) var waitingForPicture = false
    /// 线路彻底失败（无备用线路可切）
    @Published private(set) var failed = false
    @Published private(set) var speedText = ""
    @Published private(set) var resolutionText = ""
    /// 画面比例：0 = 自动（4:3 片源拉伸铺满），1 = 适应（保留黑边），2 = 拉伸铺满
    @Published var aspectMode: Int = 0 {
        didSet {
            if let size = player.currentItem?.presentationSize, size.width > 0 {
                updateGravity(for: size)
            }
        }
    }
    @Published private(set) var videoGravity: AVLayerVideoGravity = .resizeAspect

    @Published var volume: Double = 1.0 {
        didSet {
            player.volume = Float(volume)
            if volume > 0 && isMuted { isMuted = false }
        }
    }
    @Published var isMuted = false {
        didSet { player.isMuted = isMuted }
    }

    private var statusSub: AnyCancellable?
    private var keepUpSub: AnyCancellable?
    private var ticker: Timer?
    private var lastTime: Double = 0
    private var stallTicks = 0
    private var triedLines: Set<Int> = []
    private var switching = false

    init() {
        player.automaticallyWaitsToMinimizeStalling = true
        player.allowsExternalPlayback = true
        player.volume = 1.0
        ticker = Timer.scheduledTimer(withTimeInterval: 1.0, repeats: true) { [weak self] _ in
            Task { @MainActor in self?.tick() }
        }
        NotificationCenter.default.addObserver(
            forName: AVPlayerItem.didPlayToEndTimeNotification,
            object: nil, queue: .main
        ) { [weak self] _ in
            Task { @MainActor in self?.replay() }
        }
    }

    // MARK: 起播

    func play(_ channel: Channel) {
        self.channel = channel
        let lines = channel.playableURLs
        lineCount = lines.count
        triedLines = []
        failed = false
        waitingForPicture = true
        guard !lines.isEmpty else {
            notice = "该频道暂无 macOS 可播放线路"
            stop()
            return
        }
        triedLines.insert(0)
        load(line: 0)
    }

    func replay() {
        player.seek(to: .zero)
        player.play()
    }

    func stop() {
        player.pause()
        player.replaceCurrentItem(with: nil)
        statusSub = nil
        keepUpSub = nil
        isPlaying = false
        isBuffering = false
        waitingForPicture = false
        failed = false
        speedText = ""
        resolutionText = ""
        stallTicks = 0
        lastTime = 0
    }

    func togglePlay() {
        guard channel != nil else { return }
        if player.timeControlStatus == .paused {
            player.play()
        } else {
            player.pause()
        }
        isPlaying = player.timeControlStatus != .paused
    }

    /// 手动切到第 n 条线路
    func selectLine(_ n: Int) {
        guard let c = channel else { return }
        let lines = c.playableURLs
        guard lines.indices.contains(n) else { return }
        triedLines = [n]
        load(line: n)
    }

    // MARK: 内部

    private func load(line n: Int) {
        guard let c = channel else { return }
        let lines = c.playableURLs
        guard lines.indices.contains(n) else { return }
        let urlString = lines[n]

        lineIndex = n
        currentURL = urlString
        switching = false
        stallTicks = 0
        lastTime = 0
        notice = ""
        failed = false
        waitingForPicture = true

        // YouTube 直播：地址带签名且绑 IP，先换成实时 HLS 清单再交给 AVPlayer
        if YouTubeResolver.isYouTube(urlString) {
            let id = YouTubeResolver.videoID(urlString)
            if let cached = YouTubeResolver.shared.cachedURL(for: id) {
                startPlayback(cached, line: n)
                return
            }
            notice = "正在解析 YouTube 直播…"
            isBuffering = true
            YouTubeResolver.shared.resolve(videoID: id) { [weak self] result in
                guard let self, self.channel?.id == c.id, self.lineIndex == n else { return }
                switch result {
                case .success(let hls):
                    self.startPlayback(hls, line: n)
                case .failure(let why):
                    self.isBuffering = false
                    self.fallback(reason: "YouTube 解析失败（\(why)）")
                }
            }
            return
        }

        startPlayback(urlString, line: n)
    }

    private func startPlayback(_ urlString: String, line n: Int) {
        guard let url = URL(string: urlString) else {
            fallback(reason: "线路地址无效")
            return
        }

        currentURL = urlString
        notice = ""

        // v1.47：带条目自定义 UA / Referer 的源（凤凰转发、咪咕鉴权等）用 AVURLAsset 注入请求头
        var headers: [String: String] = [:]
        if let c = channel {
            if let ua = c.userAgent(for: urlString) { headers["User-Agent"] = ua }
            if let rf = c.referer(for: urlString) { headers["Referer"] = rf }
        }
        let item: AVPlayerItem
        if headers.isEmpty {
            item = AVPlayerItem(url: url)
        } else {
            let asset = AVURLAsset(url: url, options: ["AVURLAssetHTTPHeaderFieldsKey": headers])
            item = AVPlayerItem(asset: asset)
        }
        item.preferredForwardBufferDuration = 4
        player.replaceCurrentItem(with: item)
        player.play()
        isPlaying = true

        statusSub = item.publisher(for: \.status)
            .receive(on: RunLoop.main)
            .sink { [weak self] status in
                guard let self else { return }
                if status == .failed {
                    self.fallback(reason: "线路 \(n + 1) 无法播放")
                } else if status == .readyToPlay {
                    self.notice = ""
                    self.waitingForPicture = false
                    self.failed = false
                }
            }

        keepUpSub = item.publisher(for: \.isPlaybackLikelyToKeepUp)
            .receive(on: RunLoop.main)
            .sink { [weak self] ok in
                self?.isBuffering = !ok
            }
    }

    /// 当前线路失败或卡死：自动尝试下一条未试过的线路
    private func fallback(reason: String) {
        guard let c = channel, !switching else { return }
        let lines = c.playableURLs
        switching = true

        if let next = lines.indices.first(where: { !triedLines.contains($0) }), triedLines.count < 3 {
            triedLines.insert(next)
            notice = "\(reason)，切换到线路 \(next + 1)"
            load(line: next)
        } else {
            notice = lines.count > 1 ? "所有线路均不可用" : reason
            isPlaying = false
            player.pause()
            // 彻底失败：保留遮罩，不要再露出上一个频道的残留画面
            failed = true
            waitingForPicture = true
        }
        switching = false
    }

    /// 4:3 之类窄画幅按 16:9 拉伸，避免左右留黑边（国内 SD 台多为 16:9 压扁的变形流）
    private func updateGravity(for size: CGSize) {
        guard size.height > 0 else { return }
        let aspect = size.width / size.height
        let target: AVLayerVideoGravity
        switch aspectMode {
        case 1: target = .resizeAspect
        case 2: target = .resize
        default: target = aspect < 1.5 ? .resize : .resizeAspect
        }
        if videoGravity.rawValue != target.rawValue { videoGravity = target }
    }

    private func tick() {
        guard channel != nil else { return }

        if let log = player.currentItem?.accessLog(), let e = log.events.last {
            let bps = e.observedBitrate
            if bps > 0 {
                speedText = bps >= 1_000_000
                    ? String(format: "%.1f Mbps", bps / 1_000_000)
                    : String(format: "%.0f Kbps", bps / 1_000)
            } else {
                speedText = ""
            }
        }

        if let size = player.currentItem?.presentationSize, size.width > 0 {
            resolutionText = "\(Int(size.width))×\(Int(size.height))"
            updateGravity(for: size)
        }

        isPlaying = player.timeControlStatus != .paused

        // 卡顿看门狗：播放中但进度连续 12 秒不前进，换线路
        guard player.timeControlStatus != .paused else {
            stallTicks = 0
            return
        }
        let t = player.currentTime().seconds
        if t.isFinite && t > 0.2 {
            waitingForPicture = false
        }
        if t.isFinite && t > 0 && abs(t - lastTime) > 0.2 {
            lastTime = t
            stallTicks = 0
        } else if isPlaying {
            stallTicks += 1
            if stallTicks >= 12 {
                stallTicks = 0
                fallback(reason: "线路缓冲超时")
            }
        }
    }
}
