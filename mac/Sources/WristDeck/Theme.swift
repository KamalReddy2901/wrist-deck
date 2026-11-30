import AppKit
import CoreText
import SwiftUI

/// The shared Nothing-style system: black, faint dot grid, Doto for numbers and short titles,
/// Space Mono for small uppercase labels, Space Grotesk for body, white pill primaries and one
/// crimson red that only ever means "needs attention".
enum Theme {
    static let bg = Color.black
    static let surface = Color(white: 0.07)
    static let line = Color(white: 0.17)
    static let text = Color.white
    static let dim = Color(white: 0.55)
    static let faint = Color(white: 0.24)
    static let dot = Color(white: 0.11)
    static let red = Color(red: 0xD7 / 255, green: 0x19 / 255, blue: 0x21 / 255)

    static func doto(_ size: CGFloat) -> Font { .custom("Doto", size: size).weight(.bold) }
    static func mono(_ size: CGFloat, bold: Bool = false) -> Font { .custom(bold ? "SpaceMono-Bold" : "SpaceMono-Regular", size: size) }
    static func body(_ size: CGFloat, medium: Bool = false) -> Font { .custom("Space Grotesk", size: size).weight(medium ? .medium : .regular) }

    /// Registers the bundled fonts (Contents/Resources/Fonts). Missing fonts fall back to system ones.
    static func registerFonts() {
        guard let dir = Bundle.main.resourceURL?.appendingPathComponent("Fonts"),
              let files = try? FileManager.default.contentsOfDirectory(at: dir, includingPropertiesForKeys: nil) else { return }
        for url in files where url.pathExtension.lowercased() == "ttf" {
            CTFontManagerRegisterFontsForURL(url as CFURL, .process, nil)
        }
    }
}

/// Small uppercase mono label.
struct MonoLabel: View {
    let text: String
    var color: Color = Theme.dim
    var size: CGFloat = 10
    init(_ text: String, color: Color = Theme.dim, size: CGFloat = 10) { self.text = text; self.color = color; self.size = size }
    var body: some View {
        Text(text.uppercased()).font(Theme.mono(size)).tracking(0.8).foregroundStyle(color)
    }
}

/// Faint dot grid background, drawn once per size.
struct DotGrid: View {
    var step: CGFloat = 10
    var body: some View {
        Canvas { ctx, size in
            var y = step / 2
            while y < size.height {
                var x = step / 2
                while x < size.width {
                    ctx.fill(Path(ellipseIn: CGRect(x: x - 0.75, y: y - 0.75, width: 1.5, height: 1.5)), with: .color(Theme.dot))
                    x += step
                }
                y += step
            }
        }
        .allowsHitTesting(false)
    }
}

enum Glyph { case ready, busy, attention }

/// Glyph-style ring of dots: all lit = ready, alternate dim = waiting, red centre = attention.
struct GlyphRing: View {
    let glyph: Glyph
    var size: CGFloat = 14
    var dots = 10
    var body: some View {
        Canvas { ctx, sz in
            let r = sz.width / 2
            let dr = r * 0.16
            let ring = r - dr
            for i in 0..<dots {
                let a = 2 * Double.pi * Double(i) / Double(dots) - .pi / 2
                let c: Color
                switch glyph {
                case .ready: c = Theme.text
                case .busy: c = i % 2 == 0 ? Theme.dim : Theme.faint
                case .attention: c = Theme.faint
                }
                let p = CGPoint(x: r + ring * cos(a), y: r + ring * sin(a))
                ctx.fill(Path(ellipseIn: CGRect(x: p.x - dr, y: p.y - dr, width: dr * 2, height: dr * 2)), with: .color(c))
            }
            if glyph == .attention {
                let d = dr * 2.8
                ctx.fill(Path(ellipseIn: CGRect(x: r - d / 2, y: r - d / 2, width: d, height: d)), with: .color(Theme.red))
            }
        }
        .frame(width: size, height: size)
    }
}

/// White pill (primary) or outlined pill (secondary).
struct PillButtonStyle: ButtonStyle {
    var primary = false
    @Environment(\.isEnabled) private var isEnabled
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(Theme.mono(10, bold: true))
            .textCase(.uppercase)
            .tracking(0.6)
            .padding(.horizontal, 12).padding(.vertical, 5)
            .foregroundStyle(primary ? Color.black : Theme.text)
            .background(Capsule().fill(primary ? (configuration.isPressed ? Color(white: 0.75) : Theme.text)
                                              : (configuration.isPressed ? Theme.line : Theme.surface)))
            .overlay(Capsule().stroke(primary ? Color.clear : Theme.line, lineWidth: 1))
            .contentShape(Capsule())
            .opacity(isEnabled ? 1 : 0.35)
    }
}

/// Pill switch with a sliding dot.
struct PillToggleStyle: ToggleStyle {
    func makeBody(configuration: Configuration) -> some View {
        HStack {
            configuration.label
            Spacer()
            ZStack(alignment: configuration.isOn ? .trailing : .leading) {
                Capsule().fill(configuration.isOn ? Theme.text : Theme.bg)
                    .overlay(Capsule().stroke(configuration.isOn ? Theme.text : Theme.faint, lineWidth: 1))
                Circle().fill(configuration.isOn ? Color.black : Theme.dim).frame(width: 11, height: 11).padding(3)
            }
            .frame(width: 34, height: 18)
            .animation(.easeOut(duration: 0.14), value: configuration.isOn)
            .onTapGesture { configuration.isOn.toggle() }
        }
        .contentShape(Rectangle())
    }
}
