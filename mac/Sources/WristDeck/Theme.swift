import AppKit
import CoreText
import SwiftUI

/// Nothing OS 5.0 tokens, shared with the watch app (android/wear/.../ui/Components.kt).
/// Pure black, #1B1B1B surfaces with a 12 % white hairline, white text at 100 / 50 / 18 %, Geist
/// for words, Geist Mono for numbers, Doto for at most one hero numeral, white primaries, and one
/// red (#D71921) that only means "needs attention". No shadows, gradients, blur or dot textures.
enum Theme {
    static let bg = Color.black
    static let surface = Color(red: 0x1B / 255, green: 0x1B / 255, blue: 0x1B / 255)
    static let surfaceHigh = Color(red: 0x2A / 255, green: 0x2A / 255, blue: 0x2A / 255)
    static let hairline = Color.white.opacity(0.12)
    static let text = Color.white
    static let dim = Color.white.opacity(0.5)
    static let disabled = Color.white.opacity(0.18)
    static let dotOff = Color.white.opacity(0.14)
    static let invertPressed = Color(white: 0xD1 / 255)
    static let red = Color(red: 0xD7 / 255, green: 0x19 / 255, blue: 0x21 / 255)

    /// Motion: cubic-bezier(0.2, 0, 0, 1), 100 ms for micro interactions. Never bouncy.
    static func ease(_ ms: Double = 100) -> Animation { .timingCurve(0.2, 0, 0, 1, duration: ms / 1000) }

    static func doto(_ size: CGFloat) -> Font { .custom("Doto", size: size).weight(.bold) }
    static func mono(_ size: CGFloat, medium: Bool = true) -> Font { .custom("Geist Mono", size: size).weight(medium ? .medium : .regular) }
    static func body(_ size: CGFloat, weight: Font.Weight = .regular) -> Font { .custom("Geist", size: size).weight(weight) }

    /// Registers the bundled fonts (Contents/Resources/Fonts). Missing fonts fall back to system ones.
    static func registerFonts() {
        guard let dir = Bundle.main.resourceURL?.appendingPathComponent("Fonts"),
              let files = try? FileManager.default.contentsOfDirectory(at: dir, includingPropertiesForKeys: nil) else { return }
        for url in files where url.pathExtension.lowercased() == "ttf" {
            CTFontManagerRegisterFontsForURL(url as CFURL, .process, nil)
        }
    }
}

/// Small uppercase kicker: Geist 500, +0.10 em, 50 % white. The only place uppercase is used.
struct Kicker: View {
    let text: String
    var color: Color = Theme.dim
    var size: CGFloat = 10
    init(_ text: String, color: Color = Theme.dim, size: CGFloat = 10) { self.text = text; self.color = color; self.size = size }
    var body: some View {
        Text(text.uppercased()).font(Theme.body(size, weight: .medium)).tracking(size * 0.10).foregroundStyle(color)
    }
}

/// Sentence-case title, Geist 600, −0.01 em.
struct TitleText: View {
    let text: String
    var size: CGFloat = 16
    init(_ text: String, size: CGFloat = 16) { self.text = text; self.size = size }
    var body: some View {
        Text(text).font(Theme.body(size, weight: .semibold)).tracking(-size * 0.01).foregroundStyle(Theme.text)
    }
}

enum Glyph { case ready, busy, attention }

/// One status dot. Solid white = ready, breathing white = connecting / waiting, red = attention.
/// Dots encode status only; they are never decoration.
struct StatusDot: View {
    let glyph: Glyph
    var size: CGFloat = 8
    // The SwiftUI State macro plugin is unavailable with Command Line Tools alone.
    private typealias DotState = SwiftUI.State<Bool>
    @DotState private var dim = false
    var body: some View {
        Circle()
            .fill(glyph == .attention ? Theme.red : Theme.text)
            .frame(width: size, height: size)
            .opacity(glyph == .busy && dim ? 0.25 : 1)
            .onAppear { breathe() }
            .onChange(of: glyph) { _ in breathe() }
    }
    private func breathe() {
        if glyph == .busy {
            withAnimation(.timingCurve(0.2, 0, 0, 1, duration: 0.8).repeatForever(autoreverses: true)) { dim = true }
        } else {
            withAnimation(Theme.ease()) { dim = false }
        }
    }
}

/// #1B1B1B card with a 12 % hairline. Whitespace, not dividers, separates cards.
struct Card: ViewModifier {
    func body(content: Content) -> some View {
        content
            .padding(12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(RoundedRectangle(cornerRadius: 14).fill(Theme.surface))
            .overlay(RoundedRectangle(cornerRadius: 14).stroke(Theme.hairline, lineWidth: 1))
    }
}

extension View {
    func card() -> some View { modifier(Card()) }
}

/// White pill (primary, black label) or #1B1B1B pill with a hairline (secondary). Never red.
struct PillButtonStyle: ButtonStyle {
    var primary = false
    @Environment(\.isEnabled) private var isEnabled
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(Theme.body(12, weight: .semibold))
            .padding(.horizontal, 12).padding(.vertical, 6)
            .foregroundStyle(primary ? Color.black : Theme.text)
            .background(Capsule().fill(primary ? (configuration.isPressed ? Theme.invertPressed : Theme.text)
                                              : (configuration.isPressed ? Theme.surfaceHigh : Theme.surface)))
            .overlay(Capsule().stroke(primary ? Color.clear : Theme.hairline, lineWidth: 1))
            .contentShape(Capsule())
            .opacity(isEnabled ? 1 : 0.35)
            .animation(Theme.ease(), value: configuration.isPressed)
    }
}

/// Pill switch. On inverts: white track, black knob. Off: hairline track, 50 % knob.
struct PillToggleStyle: ToggleStyle {
    func makeBody(configuration: Configuration) -> some View {
        HStack {
            configuration.label
            Spacer()
            ZStack(alignment: configuration.isOn ? .trailing : .leading) {
                Capsule().fill(configuration.isOn ? Theme.text : Color.clear)
                    .overlay(Capsule().stroke(configuration.isOn ? Theme.text : Theme.hairline, lineWidth: 1))
                Circle().fill(configuration.isOn ? Color.black : Theme.dim).frame(width: 12, height: 12).padding(3)
            }
            .frame(width: 36, height: 20)
            .animation(Theme.ease(), value: configuration.isOn)
            .onTapGesture { configuration.isOn.toggle() }
        }
        .contentShape(Rectangle())
    }
}
