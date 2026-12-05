import SwiftUI

@main
struct PrototypeTVApp: App {
    @StateObject private var store = ChannelStore()
    @StateObject private var player = PlayerEngine()

    var body: some Scene {
        WindowGroup("Prototype TV") {
            ContentView()
                .environmentObject(store)
                .environmentObject(player)
        }
        .defaultSize(width: 1440, height: 880)
        .commands {
            CommandGroup(after: .newItem) {
                Button("重新载入内置频道表") { store.loadBuiltin() }
                    .keyboardShortcut("r", modifiers: [.command, .shift])
            }
            CommandMenu("帮助") {
                Button("检查更新…") { UpdateChecker.shared.check() }
                    .keyboardShortcut("u", modifiers: [.command, .shift])
            }
            CommandMenu("播放") {
                Button(player.isPlaying ? "暂停" : "播放") { player.togglePlay() }
                    .disabled(player.channel == nil)
                Button("重新连接当前频道") {
                    if let c = player.channel { player.play(c) }
                }
                .keyboardShortcut("r", modifiers: [.command])
                .disabled(player.channel == nil)
                Divider()
                Button(player.isMuted ? "取消静音" : "静音") { player.isMuted.toggle() }
                    .keyboardShortcut("m", modifiers: [.command])
                Divider()
                Picker("画面比例", selection: $player.aspectMode) {
                    Text("自动（4:3 自动铺满）").tag(0)
                    Text("适应屏幕（保留黑边）").tag(1)
                    Text("拉伸铺满").tag(2)
                }
            }
        }
    }
}
