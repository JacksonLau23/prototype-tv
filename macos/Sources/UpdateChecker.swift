import Foundation
import AppKit

/// 弹窗展示检查结果，避免额外引入 SwiftUI 状态管理
@MainActor
final class UpdateChecker {
    static let shared = UpdateChecker()
    private var checking = false

    func check() {
        guard !checking else { return }
        checking = true
        Updater.check { [weak self] result in
            guard let self else { return }
            self.checking = false
            switch result {
            case .update(let rel):
                let alert = NSAlert()
                alert.messageText = "发现新版本 \(rel.tag)"
                alert.informativeText = """
                当前版本 \(Updater.currentVersion)，最新版本 \(rel.tag)。

                \(rel.name)

                \(String(rel.notes.prefix(600)))
                """
                alert.addButton(withTitle: "前往下载")
                alert.addButton(withTitle: "稍后")
                alert.alertStyle = .informational
                if alert.runModal() == .alertFirstButtonReturn {
                    Updater.openDownload(rel)
                }
            case .current:
                let alert = NSAlert()
                alert.messageText = "已是最新版本"
                alert.informativeText = "当前版本 \(Updater.currentVersion)，暂无可用更新。"
                alert.addButton(withTitle: "好")
                alert.runModal()
            case .failure(let err):
                let alert = NSAlert()
                alert.messageText = "检查更新失败"
                alert.informativeText = err
                alert.addButton(withTitle: "好")
                alert.alertStyle = .warning
                alert.runModal()
            }
        }
    }
}
