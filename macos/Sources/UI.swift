import SwiftUI
import AVKit
import AppKit
import UniformTypeIdentifiers

// MARK: - 视频呈现

struct PlayerSurface: NSViewRepresentable {
    let player: AVPlayer
    var gravity: AVLayerVideoGravity = .resizeAspect

    func makeNSView(context: Context) -> AVPlayerView {
        let view = AVPlayerView()
        view.player = player
        view.controlsStyle = .none
        view.videoGravity = gravity
        view.showsFullScreenToggleButton = false
        view.showsFrameSteppingButtons = false
        return view
    }

    func updateNSView(_ nsView: AVPlayerView, context: Context) {
        if nsView.player !== player { nsView.player = player }
        nsView.videoGravity = gravity
    }
}

// MARK: - 窗口外观

/// 把 NSWindow 刷成深色（标题栏透明 + darkAqua），避免内容区外露出系统浅色底
struct WindowStyler: NSViewRepresentable {
    func makeNSView(context: Context) -> NSView {
        let view = NSView()
        DispatchQueue.main.async {
            guard let window = view.window else { return }
            window.appearance = NSAppearance(named: .darkAqua)
            window.backgroundColor = NSColor(srgbRed: 0.031, green: 0.039, blue: 0.027, alpha: 1)
            window.titlebarAppearsTransparent = false
        }
        return view
    }

    func updateNSView(_ nsView: NSView, context: Context) {}
}

// MARK: - 根视图

struct ContentView: View {
    @EnvironmentObject var store: ChannelStore
    @EnvironmentObject var player: PlayerEngine

    @State private var category: SidebarCategory = .all
    @State private var query = ""
    @State private var selectedID: String?
    @State private var showSidebar = true
    @State private var theater = false

    private var list: [Channel] {
        store.search(query, in: store.channels(in: category))
    }

    var body: some View {
        ZStack {
            Theme.bg.ignoresSafeArea()
            content
            WindowStyler().frame(width: 0, height: 0)
        }
        .preferredColorScheme(.dark)
        .frame(minWidth: 1040, minHeight: 660)
        .onReceive(NotificationCenter.default.publisher(for: NSWindow.didExitFullScreenNotification)) { _ in
            theater = false
        }
        .onAppear {
            let defaults = UserDefaults.standard
            let target = ProcessInfo.processInfo.environment["PTV_PLAY"]
                ?? defaults.string(forKey: "tv.autoplayName")
            let auto = ProcessInfo.processInfo.environment["PTV_AUTOPLAY"] == "1"
                || defaults.bool(forKey: "tv.autoplay")

            guard selectedID == nil else { return }
            if let target, !target.isEmpty,
               let hit = store.all.first(where: { $0.name.contains(target) && $0.playable }) {
                select(hit)
            } else if auto, let first = list.first {
                select(first)
            }
        }
    }

    private var content: some View {
        HStack(spacing: 0) {
            if showSidebar && !theater {
                SidebarView(category: $category, showSidebar: $showSidebar)
                    .frame(width: 212)
                Rectangle().fill(Theme.stroke).frame(width: 1)
            }

            if !theater {
                ChannelPanel(
                    title: category.title,
                    channels: list,
                    query: $query,
                    selectedID: selectedID,
                    playingID: player.channel?.id,
                    onPick: select
                )
                .frame(width: 306)
                Rectangle().fill(Theme.stroke).frame(width: 1)
            }

            PlayerScreen(theater: $theater, showSidebar: $showSidebar, onPick: select)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        }
    }

    private func select(_ channel: Channel) {
        selectedID = channel.id
        player.play(channel)
        store.markWatched(channel)
    }
}

// MARK: - 侧栏

struct SidebarView: View {
    @EnvironmentObject var store: ChannelStore
    @Binding var category: SidebarCategory
    @Binding var showSidebar: Bool

    @State private var dropTarget: SidebarCategory?
    @State private var showSubURL = false
    @State private var subURL = "https://16409.kstore.vip/tv/ngzmods.json"
    /// v1.49：订阅叠加（保留当前频道表，把新源接在后面）
    @State private var subMerge = false

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            header
            HStack(spacing: 4) {
                Text("分类 · 可拖动排序")
                    .font(.system(size: 10, weight: .semibold))
                    .foregroundStyle(Theme.dim)
                Spacer()
                Button {
                    store.resetCategoryOrder()
                } label: {
                    Image(systemName: "arrow.counterclockwise")
                        .font(.system(size: 11))
                        .foregroundStyle(Theme.dim)
                }
                .buttonStyle(.plain)
                .help("恢复默认分类顺序")
            }
            .padding(.horizontal, 20)
            .padding(.bottom, 6)
            ScrollView {
                VStack(alignment: .leading, spacing: 2) {
                    ForEach(store.visibleCategories) { item in
                        row(item)
                            .overlay(alignment: .top) {
                                if dropTarget == item {
                                    Rectangle()
                                        .fill(Theme.accent)
                                        .frame(height: 2)
                                        .padding(.horizontal, 12)
                                }
                            }
                            .onDrag { NSItemProvider(object: item.rawValue as NSString) }
                            .onDrop(of: [.text], isTargeted: Binding(
                                get: { dropTarget == item },
                                set: { if $0 { dropTarget = item } else if dropTarget == item { dropTarget = nil } }
                            )) { providers in
                                guard let p = providers.first else { return false }
                                p.loadObject(ofClass: NSString.self) { value, _ in
                                    guard let key = value as? String,
                                          let from = SidebarCategory(rawValue: key) else { return }
                                    DispatchQueue.main.async {
                                        guard let source = store.visibleCategories.firstIndex(of: from),
                                              let dest = store.visibleCategories.firstIndex(of: item)
                                        else { return }
                                        store.moveCategory(from: source, to: dest)
                                        dropTarget = nil
                                    }
                                }
                                return true
                            }
                    }
                }
                .padding(.horizontal, 10)
                .padding(.top, 2)
                .padding(.bottom, 16)
            }
            Spacer(minLength: 0)
            footer
        }
        .background(Theme.panel)
    }

    private var header: some View {
        VStack(alignment: .leading, spacing: 3) {
            HStack(spacing: 8) {
                Image(systemName: "play.tv.fill")
                    .font(.system(size: 14, weight: .bold))
                    .foregroundStyle(Theme.accent)
                Text("PROTOTYPE TV")
                    .font(.system(size: 13, weight: .heavy))
                    .tracking(1.4)
                    .foregroundStyle(Theme.text)
                Spacer()
            }
            Text(store.sourceName)
                .font(.system(size: 10.5))
                .foregroundStyle(Theme.dim)
                .lineLimit(2)
        }
        .padding(.horizontal, 20)
        .padding(.top, 22)
        .padding(.bottom, 14)
    }

    private func row(_ item: SidebarCategory) -> some View {
        let selected = category == item
        let count = store.count(in: item)
        return Button {
            category = item
        } label: {
            HStack(spacing: 9) {
                Image(systemName: item.symbol)
                    .font(.system(size: 12, weight: .medium))
                    .frame(width: 16)
                    .foregroundStyle(selected ? Theme.accent : Theme.sub)
                Text(item.title)
                    .font(.system(size: 12.5, weight: selected ? .semibold : .regular))
                    .foregroundStyle(selected ? Theme.text : Theme.sub)
                Spacer(minLength: 4)
                Text("\(count)")
                    .font(.system(size: 10.5, weight: .medium))
                    .foregroundStyle(selected ? Theme.accent : Theme.dim)
                    .monospacedDigit()
            }
            .padding(.horizontal, 10)
            .padding(.vertical, 7)
            .background(
                RoundedRectangle(cornerRadius: 8)
                    .fill(selected ? Theme.accentSoft : Color.clear)
            )
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private var footer: some View {
        VStack(spacing: 8) {
            Divider().overlay(Theme.stroke)
            Button {
                importPlaylist()
            } label: {
                HStack(spacing: 7) {
                    Image(systemName: "square.and.arrow.down")
                        .font(.system(size: 11, weight: .medium))
                    Text("导入 M3U 频道表")
                        .font(.system(size: 11.5))
                    Spacer()
                }
                .foregroundStyle(Theme.sub)
                .padding(.horizontal, 20)
                .padding(.vertical, 10)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            Button {
                showSubURL = true
            } label: {
                HStack(spacing: 7) {
                    Image(systemName: "link.badge.plus")
                        .font(.system(size: 11, weight: .medium))
                    Text("从订阅地址导入…")
                        .font(.system(size: 11.5))
                    Spacer()
                }
                .foregroundStyle(Theme.sub)
                .padding(.horizontal, 20)
                .padding(.vertical, 10)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .help("支持 m3u / TVBox json / txt 订阅")
            .sheet(isPresented: $showSubURL) {
                VStack(alignment: .leading, spacing: 12) {
                    Text("输入订阅地址").font(.headline)
                    TextField("https://example.com/list.json", text: $subURL)
                        .textFieldStyle(.roundedBorder)
                        .frame(width: 420)
                    Text("支持 m3u / TVBox JSON / txt；kstore 订阅需设备鉴权，可能在 Mac 上无法加载。")
                        .font(.caption).foregroundStyle(.secondary)
                        .frame(width: 420, alignment: .leading)
                    Toggle("叠加到当前频道表（不替换，同名频道并成多线路）", isOn: $subMerge)
                        .toggleStyle(.checkbox)
                        .font(.caption)
                        .frame(width: 420, alignment: .leading)
                    HStack {
                        Spacer()
                        Button("取消") { showSubURL = false }
                        Button("加载") {
                            let url = subURL
                            let merge = subMerge
                            showSubURL = false
                            store.importSubscription(url: url, merge: merge)
                        }
                        .keyboardShortcut(.defaultAction)
                    }
                }
                .padding(20)
                .frame(width: 460)
            }
        }
        .padding(.bottom, 8)
    }

    private func importPlaylist() {
        let panel = NSOpenPanel()
        panel.allowsMultipleSelection = false
        panel.canChooseDirectories = false
        panel.title = "选择 M3U / M3U8 频道表"
        if let t = UTType(filenameExtension: "m3u") { panel.allowedContentTypes = [t] }
        if panel.runModal() == .OK, let url = panel.url {
            store.importPlaylist(from: url)
        }
    }
}

// MARK: - 频道列表

struct ChannelPanel: View {
    let title: String
    let channels: [Channel]
    @Binding var query: String
    let selectedID: String?
    let playingID: String?
    let onPick: (Channel) -> Void

    @EnvironmentObject var store: ChannelStore

    var body: some View {
        VStack(spacing: 0) {
            HStack(alignment: .firstTextBaseline) {
                Text(title)
                    .font(.system(size: 17, weight: .bold))
                    .foregroundStyle(Theme.text)
                Text("\(channels.count)")
                    .font(.system(size: 11, weight: .medium))
                    .foregroundStyle(Theme.dim)
                    .monospacedDigit()
                Spacer()
            }
            .padding(.horizontal, 18)
            .padding(.top, 20)
            .padding(.bottom, 12)

            searchField
                .padding(.horizontal, 14)
                .padding(.bottom, 10)

            if channels.isEmpty {
                VStack(spacing: 8) {
                    Image(systemName: "antenna.radiowaves.left.and.right.slash")
                        .font(.system(size: 22))
                    Text(query.isEmpty ? "这个分类暂无频道" : "没有匹配的频道")
                        .font(.system(size: 12))
                }
                .foregroundStyle(Theme.dim)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                ScrollViewReader { proxy in
                    ScrollView {
                        LazyVStack(spacing: 2) {
                            ForEach(Array(channels.enumerated()), id: \.element.id) { idx, channel in
                                ChannelRow(
                                    channel: channel,
                                    number: idx + 1,
                                    selected: selectedID == channel.id,
                                    playing: playingID == channel.id,
                                    favorite: store.isFavorite(channel)
                                ) { onPick(channel) }
                                .id(channel.id)
                            }
                        }
                        .padding(.horizontal, 8)
                        .padding(.bottom, 14)
                    }
                    .onChange(of: selectedID) { id in
                        guard let id else { return }
                        withAnimation(.easeOut(duration: 0.2)) { proxy.scrollTo(id, anchor: .center) }
                    }
                }
            }
        }
        .background(Theme.panelAlt)
    }

    private var searchField: some View {
        HStack(spacing: 7) {
            Image(systemName: "magnifyingglass")
                .font(.system(size: 11, weight: .medium))
                .foregroundStyle(Theme.dim)
            TextField("搜索频道 / 分组 / 地区", text: $query)
                .textFieldStyle(.plain)
                .font(.system(size: 12))
                .foregroundStyle(Theme.text)
            if !query.isEmpty {
                Button { query = "" } label: {
                    Image(systemName: "xmark.circle.fill")
                        .font(.system(size: 11))
                        .foregroundStyle(Theme.dim)
                }
                .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 7)
        .background(RoundedRectangle(cornerRadius: 8).fill(Color.white.opacity(0.05)))
    }
}

struct ChannelRow: View {
    let channel: Channel
    /// v1.48：台号（当前分类内的序号，与 Android 版一致）
    var number: Int = 0
    let selected: Bool
    let playing: Bool
    let favorite: Bool
    let onTap: () -> Void

    @State private var hover = false

    var body: some View {
        Button(action: onTap) {
            HStack(spacing: 10) {
                if number > 0 {
                    Text("\(number)")
                        .font(.system(size: 10.5, weight: .semibold))
                        .foregroundStyle(Theme.dim)
                        .monospacedDigit()
                        .frame(width: 22, alignment: .trailing)
                }

                ChannelLogo(urlString: channel.logo, name: channel.name, size: 32)

                VStack(alignment: .leading, spacing: 2) {
                    HStack(spacing: 5) {
                        Text(channel.name)
                            .font(.system(size: 12.5, weight: selected ? .semibold : .regular))
                            .foregroundStyle(selected ? Theme.text : Theme.text.opacity(0.86))
                            .lineLimit(1)
                        if playing {
                            LiveDot()
                        }
                    }
                    Text(subtitle)
                        .font(.system(size: 10))
                        .foregroundStyle(Theme.dim)
                        .lineLimit(1)
                }

                Spacer(minLength: 2)

                if favorite {
                    Image(systemName: "star.fill")
                        .font(.system(size: 9))
                        .foregroundStyle(Theme.accent.opacity(0.85))
                }
            }
            .padding(.horizontal, 9)
            .padding(.vertical, 6)
            .background(
                RoundedRectangle(cornerRadius: 8)
                    .fill(selected ? Theme.accentSoft : (hover ? Theme.cardHover : Color.clear))
            )
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .onHover { hover = $0 }
    }

    private var subtitle: String {
        var parts: [String] = []
        if channel.platform == "YouTube" { parts.append("YouTube") }
        if !channel.group.isEmpty { parts.append(channel.group) }
        if channel.urls.count > 1 { parts.append("\(channel.urls.count) 线路") }
        if parts.isEmpty { parts.append(channel.playable ? "直播" : "暂不支持") }
        return parts.joined(separator: " · ")
    }
}

// MARK: - 播放区

struct PlayerScreen: View {
    @EnvironmentObject var store: ChannelStore
    @EnvironmentObject var player: PlayerEngine

    @Binding var theater: Bool
    @Binding var showSidebar: Bool
    let onPick: (Channel) -> Void

    @State private var showControls = true
    @State private var hideTask: DispatchWorkItem?

    var body: some View {
        VStack(spacing: 0) {
            videoArea
            if !theater {
                infoBar
                controlBar
            }
        }
        .background(theater ? Color.black : Theme.bg)
    }

    // MARK: 视频

    private var videoArea: some View {
        ZStack {
            Color.black

            if player.channel != nil {
                PlayerSurface(player: player.player, gravity: player.videoGravity)
                    // 切台/失败时先把旧频道的残留画面藏起来，避免「选的是中视、画面还是 CCTV-15」
                    .opacity(player.waitingForPicture ? 0 : 1)
            } else {
                emptyState
            }

            if let c = player.channel, player.waitingForPicture {
                waitingOverlay(channel: c)
            }

            if player.isBuffering && player.channel != nil && !player.waitingForPicture {
                ProgressView()
                    .progressViewStyle(.circular)
                    .controlSize(.large)
                    .tint(Theme.accent)
            }

            if showControls {
                VStack {
                    topOverlay
                    Spacer()
                    bottomOverlay
                }
                .transition(.opacity)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color.black)
        .onHover { inside in
            if inside { revealControls() } else { scheduleHide() }
        }
        .onTapGesture(count: 2) { toggleFullScreen() }
    }

    private var emptyState: some View {
        VStack(spacing: 14) {
            Image(systemName: "play.tv")
                .font(.system(size: 42, weight: .light))
                .foregroundStyle(Theme.accent.opacity(0.8))
            Text("从左侧选择一个频道开始播放")
                .font(.system(size: 13))
                .foregroundStyle(Theme.sub)
            Text("共 \(store.playableCount) 个可播放频道")
                .font(.system(size: 11))
                .foregroundStyle(Theme.dim)
        }
    }

    /// 切台等待 / 线路失败：铺满视频区的遮罩，不让旧频道画面留在屏幕上
    private func waitingOverlay(channel c: Channel) -> some View {
        VStack(spacing: 12) {
            if player.failed {
                Image(systemName: "antenna.radiowaves.left.and.right.slash")
                    .font(.system(size: 34, weight: .light))
                    .foregroundStyle(Theme.accent.opacity(0.85))
            } else {
                ProgressView()
                    .progressViewStyle(.circular)
                    .controlSize(.large)
                    .tint(Theme.accent)
            }

            Text(c.name)
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(.white)

            Text(player.failed
                 ? (player.notice.isEmpty ? "这条线路没有响应，源可能已失效" : player.notice)
                 : "正在连接…")
                .font(.system(size: 12))
                .foregroundStyle(player.failed ? Color(hex: 0xE8B24A) : Theme.sub)
                .multilineTextAlignment(.center)

            if player.failed {
                Button {
                    player.selectLine(player.lineIndex)
                } label: {
                    Label("重新连接", systemImage: "arrow.clockwise")
                        .font(.system(size: 12, weight: .semibold))
                }
                .buttonStyle(.borderedProminent)
                .tint(Theme.accent)
                .padding(.top, 4)
            }
        }
        .padding(28)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color.black.opacity(0.94))
    }

    private var topOverlay: some View {        HStack(spacing: 10) {
            if let c = player.channel {
                LiveDot()
                Text(c.name)
                    .font(.system(size: 12.5, weight: .semibold))
                    .foregroundStyle(.white)
                if !player.notice.isEmpty {
                    Text(player.notice)
                        .font(.system(size: 10.5))
                        .foregroundStyle(Color(hex: 0xE8B24A))
                }
            }
            Spacer()
            if !player.speedText.isEmpty {
                Text(player.speedText)
                    .font(.system(size: 10, weight: .medium))
                    .monospacedDigit()
                    .foregroundStyle(.white.opacity(0.6))
            }
            IconButton(symbol: theater ? "arrow.down.right.and.arrow.up.left" : "arrow.up.left.and.arrow.down.right") {
                toggleFullScreen()
            }
        }
        .padding(.horizontal, 16)
        .padding(.top, 12)
        .background(
            LinearGradient(colors: [.black.opacity(0.65), .clear], startPoint: .top, endPoint: .bottom)
                .frame(height: 78).allowsHitTesting(false)
                .offset(y: -12)
        )
    }

    private var bottomOverlay: some View {
        VStack(spacing: 0) {
            Spacer()
            HStack(spacing: 14) {
                Button { player.togglePlay() } label: {
                    Image(systemName: player.isPlaying ? "pause.fill" : "play.fill")
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(.white)
                        .frame(width: 30, height: 30)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)

                Button { player.isMuted.toggle() } label: {
                    Image(systemName: player.isMuted || player.volume == 0 ? "speaker.slash.fill" : "speaker.wave.2.fill")
                        .font(.system(size: 12))
                        .foregroundStyle(.white.opacity(0.85))
                        .frame(width: 24, height: 28)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)

                Slider(value: $player.volume, in: 0...1)
                    .frame(width: 92)
                    .tint(Theme.accent)

                Spacer()

                if player.lineCount > 1 {
                    Menu {
                        ForEach(Array(0..<player.lineCount), id: \.self) { i in
                            Button("线路 \(i + 1) / \(player.lineCount)") { player.selectLine(i) }
                        }
                    } label: {
                        HStack(spacing: 4) {
                            Image(systemName: "arrow.triangle.branch")
                                .font(.system(size: 10))
                            Text("线路 \(player.lineIndex + 1)/\(player.lineCount)")
                                .font(.system(size: 10.5, weight: .medium))
                        }
                        .foregroundStyle(.white.opacity(0.85))
                    }
                    .menuStyle(.borderlessButton)
                    .menuIndicator(.hidden)
                    .fixedSize()
                }

                if !player.resolutionText.isEmpty {
                    Text(player.resolutionText)
                        .font(.system(size: 10, weight: .medium))
                        .monospacedDigit()
                        .foregroundStyle(.white.opacity(0.5))
                }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 12)
            .padding(.top, 26)
            .background(
                LinearGradient(colors: [.clear, .black.opacity(0.72)], startPoint: .top, endPoint: .bottom)
            )
        }
    }

    // MARK: 信息栏

    private var infoBar: some View {
        HStack(spacing: 12) {
            if let c = player.channel {
                ChannelLogo(urlString: c.logo, name: c.name, size: 44)
                VStack(alignment: .leading, spacing: 3) {
                    HStack(spacing: 7) {
                        Text(c.name)
                            .font(.system(size: 16, weight: .bold))
                            .foregroundStyle(Theme.text)
                        if c.urls.count > 1 {
                            Pill(text: "\(c.urls.count) 线路")
                        }
                        if !c.region.isEmpty && c.region != "其他" {
                            Pill(text: c.region, color: Theme.sub)
                        }
                    }
                    Text(c.group.isEmpty ? "直播频道" : c.group)
                        .font(.system(size: 11))
                        .foregroundStyle(Theme.dim)
                }
                Spacer()
                IconButton(
                    symbol: store.isFavorite(c) ? "star.fill" : "star",
                    active: store.isFavorite(c),
                    size: 14
                ) {
                    store.toggleFavorite(c)
                }
            } else {
                Text("未选择频道")
                    .font(.system(size: 12))
                    .foregroundStyle(Theme.dim)
                Spacer()
            }
        }
        .padding(.horizontal, 22)
        .padding(.vertical, 14)
        .background(Theme.panel)
        .overlay(alignment: .top) { Rectangle().fill(Theme.stroke).frame(height: 1) }
    }

    // MARK: 控制条

    private var controlBar: some View {
        HStack(spacing: 10) {
            Button { player.togglePlay() } label: {
                Label(player.isPlaying ? "暂停" : "播放",
                      systemImage: player.isPlaying ? "pause.fill" : "play.fill")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(Theme.bg)
                    .padding(.horizontal, 14)
                    .padding(.vertical, 7)
                    .background(Capsule().fill(Theme.accent))
            }
            .buttonStyle(.plain)
            .disabled(player.channel == nil)

            if let c = player.channel {
                Button { onPick(c) } label: {
                    Label("重新连接", systemImage: "arrow.clockwise")
                        .font(.system(size: 12))
                        .foregroundStyle(Theme.sub)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 7)
                        .background(Capsule().fill(Color.white.opacity(0.06)))
                }
                .buttonStyle(.plain)
            }

            Spacer()

            if !player.currentURL.isEmpty {
                Text(shortURL)
                    .font(.system(size: 10, design: .monospaced))
                    .foregroundStyle(Theme.dim)
                    .lineLimit(1)
                    .truncationMode(.middle)
            }

            Button {
                showSidebar.toggle()
            } label: {
                Image(systemName: "sidebar.left")
                    .font(.system(size: 12))
                    .foregroundStyle(Theme.sub)
            }
            .buttonStyle(.plain)
        }
        .padding(.horizontal, 22)
        .padding(.vertical, 10)
        .background(Theme.panel)
    }

    private var shortURL: String {
        guard let u = URL(string: player.currentURL), let host = u.host else { return player.currentURL }
        return host + (u.path.count > 26 ? String(u.path.prefix(26)) + "…" : u.path)
    }

    // MARK: 交互

    private func revealControls() {
        withAnimation(.easeOut(duration: 0.15)) { showControls = true }
        scheduleHide()
    }

    private func scheduleHide() {
        hideTask?.cancel()
        let task = DispatchWorkItem {
            guard player.isPlaying else { return }
            withAnimation(.easeInOut(duration: 0.25)) { showControls = false }
        }
        hideTask = task
        DispatchQueue.main.asyncAfter(deadline: .now() + 3, execute: task)
    }

    private func toggleFullScreen() {
        theater.toggle()
        NSApp.keyWindow?.toggleFullScreen(nil)
    }
}
