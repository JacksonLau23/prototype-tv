// 生成 1024×1024 应用图标 PNG（CoreGraphics 绘制，无第三方依赖）
import AppKit

let S: CGFloat = 1024
guard let ctx = CGContext(data: nil, width: Int(S), height: Int(S),
                          bitsPerComponent: 8, bytesPerRow: 0,
                          space: CGColorSpaceCreateDeviceRGB(),
                          bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else {
    exit(1)
}

func color(_ hex: UInt32, _ a: CGFloat = 1) -> CGColor {
    CGColor(srgbRed: CGFloat((hex >> 16) & 0xff) / 255,
            green: CGFloat((hex >> 8) & 0xff) / 255,
            blue: CGFloat(hex & 0xff) / 255,
            alpha: a)
}

// 背景圆角矩形
let inset: CGFloat = 74
let rect = CGRect(x: inset, y: inset, width: S - inset * 2, height: S - inset * 2)
let bgPath = CGPath(roundedRect: rect, cornerWidth: 196, cornerHeight: 196, transform: nil)

ctx.saveGState()
ctx.addPath(bgPath)
ctx.clip()
let gradient = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(),
                          colors: [color(0x445533), color(0x1B2116), color(0x080A07)] as CFArray,
                          locations: [0, 0.55, 1])!
ctx.drawLinearGradient(gradient, start: CGPoint(x: rect.minX, y: rect.maxY),
                       end: CGPoint(x: rect.maxX, y: rect.minY), options: [])
ctx.restoreGState()

// 顶部微光
ctx.saveGState()
ctx.addPath(bgPath)
ctx.clip()
let glow = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(),
                      colors: [color(0x8A9B62, 0.22), color(0x8A9B62, 0)] as CFArray,
                      locations: [0, 1])!
ctx.drawRadialGradient(glow,
                       startCenter: CGPoint(x: S * 0.32, y: S * 0.78), startRadius: 0,
                       endCenter: CGPoint(x: S * 0.32, y: S * 0.78), endRadius: S * 0.55,
                       options: [])
ctx.restoreGState()

// 电视外框
let tv = CGRect(x: 236, y: 356, width: 552, height: 372)
let tvPath = CGPath(roundedRect: tv, cornerWidth: 62, cornerHeight: 62, transform: nil)
ctx.setStrokeColor(color(0xF2F4EC, 0.94))
ctx.setLineWidth(30)
ctx.addPath(tvPath)
ctx.strokePath()

// 屏幕内发光底
ctx.saveGState()
ctx.addPath(tvPath)
ctx.clip()
let inner = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(),
                       colors: [color(0x8A9B62, 0.30), color(0x8A9B62, 0.02)] as CFArray,
                       locations: [0, 1])!
ctx.drawLinearGradient(inner, start: CGPoint(x: tv.midX, y: tv.maxY),
                       end: CGPoint(x: tv.midX, y: tv.minY), options: [])
ctx.restoreGState()

// 播放三角
let tri = CGMutablePath()
tri.move(to: CGPoint(x: 452, y: 440))
tri.addLine(to: CGPoint(x: 452, y: 638))
tri.addLine(to: CGPoint(x: 632, y: 539))
tri.closeSubpath()
ctx.setFillColor(color(0x8A9B62))
ctx.addPath(tri)
ctx.fillPath()

// 底座
ctx.setFillColor(color(0xF2F4EC, 0.9))
let stand = CGPath(roundedRect: CGRect(x: 456, y: 296, width: 112, height: 34),
                   cornerWidth: 17, cornerHeight: 17, transform: nil)
ctx.addPath(stand)
ctx.fillPath()

// 频道指示点
for (i, x) in [436.0, 512.0, 588.0].enumerated() {
    ctx.setFillColor(i == 1 ? color(0x8A9B62) : color(0xF2F4EC, 0.32))
    ctx.fillEllipse(in: CGRect(x: x - 15, y: 232, width: 30, height: 30))
}

guard let image = ctx.makeImage() else { exit(1) }
let rep = NSBitmapImageRep(cgImage: image)
guard let data = rep.representation(using: .png, properties: [:]) else { exit(1) }
let out = CommandLine.arguments.count > 1 ? CommandLine.arguments[1] : "icon_1024.png"
try data.write(to: URL(fileURLWithPath: out))
print("wrote \(out)")
