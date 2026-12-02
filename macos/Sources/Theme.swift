import SwiftUI

enum Theme {
    static let bg = Color(hex: 0x080A07)
    static let panel = Color(hex: 0x0F110C)
    static let panelAlt = Color(hex: 0x141710)
    static let card = Color(hex: 0x171A13)
    static let cardHover = Color(hex: 0x1E2218)
    static let stroke = Color(hex: 0x24291E)
    static let accent = Color(hex: 0x8A9B62)
    static let accentSoft = Color(hex: 0x8A9B62).opacity(0.16)
    static let text = Color(hex: 0xEDEFE8)
    static let sub = Color(hex: 0x8E9585)
    static let dim = Color(hex: 0x5E6457)

    static let heroGradient = LinearGradient(
        colors: [Color(hex: 0x34422B), Color(hex: 0x0C0F0A)],
        startPoint: .topLeading, endPoint: .bottomTrailing
    )

    static func font(_ size: CGFloat, _ weight: Font.Weight = .regular) -> Font {
        .system(size: size, weight: weight, design: .default)
    }
}

extension Color {
    init(hex: UInt32) {
        self.init(
            .sRGB,
            red: Double((hex >> 16) & 0xff) / 255,
            green: Double((hex >> 8) & 0xff) / 255,
            blue: Double(hex & 0xff) / 255,
            opacity: 1
        )
    }
}

// MARK: - 台标

struct ChannelLogo: View {
    let urlString: String
    let name: String
    var size: CGFloat = 34

    var body: some View {
        Group {
            if let url = URL(string: urlString), !urlString.isEmpty {
                AsyncImage(url: url) { phase in
                    switch phase {
                    case .success(let image):
                        image.resizable().scaledToFit()
                    default:
                        placeholder
                    }
                }
            } else {
                placeholder
            }
        }
        .frame(width: size, height: size)
        .background(RoundedRectangle(cornerRadius: size * 0.24).fill(Color.white.opacity(0.06)))
        .clipShape(RoundedRectangle(cornerRadius: size * 0.24))
    }

    private var placeholder: some View {
        Text(initial)
            .font(.system(size: size * 0.42, weight: .bold))
            .foregroundStyle(Theme.sub)
    }

    private var initial: String {
        let trimmed = name.trimmingCharacters(in: .whitespaces)
        guard let ch = trimmed.first else { return "·" }
        if ch.isLetter || ch.isNumber { return String(ch).uppercased() }
        return "·"
    }
}

// MARK: - 通用小控件

struct LiveDot: View {
    @State private var on = false
    var body: some View {
        Circle()
            .fill(Color(hex: 0xE0574A))
            .frame(width: 6, height: 6)
            .opacity(on ? 1 : 0.35)
            .onAppear {
                withAnimation(.easeInOut(duration: 1.1).repeatForever(autoreverses: true)) { on = true }
            }
    }
}

struct Pill: View {
    let text: String
    var color: Color = Theme.accent
    var body: some View {
        Text(text)
            .font(.system(size: 10.5, weight: .semibold))
            .foregroundStyle(color)
            .padding(.horizontal, 7)
            .padding(.vertical, 2.5)
            .background(Capsule().fill(color.opacity(0.14)))
    }
}

struct IconButton: View {
    let symbol: String
    var active = false
    var size: CGFloat = 15
    let action: () -> Void
    @State private var hover = false

    var body: some View {
        Button(action: action) {
            Image(systemName: symbol)
                .font(.system(size: size, weight: .semibold))
                .foregroundStyle(active ? Theme.accent : Theme.text)
                .frame(width: size + 20, height: size + 16)
                .background(
                    RoundedRectangle(cornerRadius: 9)
                        .fill(hover ? Color.white.opacity(0.08) : Color.clear)
                )
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .onHover { hover = $0 }
    }
}
