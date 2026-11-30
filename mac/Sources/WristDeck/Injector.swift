import ApplicationServices
import CoreGraphics
import Foundation
import WristDeckCore

/// Turns authorised watch messages into real keyboard and mouse events with Core Graphics.
/// Called only on the network queue, so it needs no locking. Tracks everything it holds down
/// so `releaseAll()` can always lift it (on disconnect, on disable, on quit).
final class Injector {
    private let source: CGEventSource?

    private var heldKeys = Set<Key>()
    private var heldButtons = Set<Button>()
    private var position: CGPoint?   // virtual, fractional cursor position
    private var lastPosted: CGPoint?
    private var scrollRemX = 0.0, scrollRemY = 0.0
    private var deltaRemX = 0.0, deltaRemY = 0.0

    init() {
        source = CGEventSource(stateID: .hidSystemState)
        source?.localEventsSuppressionInterval = 0
    }

    static var isTrusted: Bool { AXIsProcessTrusted() }

    static func promptForTrust() {
        let opts = [kAXTrustedCheckOptionPrompt.takeUnretainedValue() as String: true] as CFDictionary
        _ = AXIsProcessTrustedWithOptions(opts)
    }

    func handle(_ m: InputMessage) {
        switch m {
        case .keyTap(let k): key(k, down: true); key(k, down: false)
        case .keyDown(let k): key(k, down: true)
        case .keyUp(let k): key(k, down: false)
        case .move(let dx, let dy): move(dx, dy)
        case .buttonDown(let b, let c): button(b, down: true, clicks: c)
        case .buttonUp(let b, let c): button(b, down: false, clicks: c)
        case .click(let b, let c): button(b, down: true, clicks: c); button(b, down: false, clicks: c)
        case .scroll(let dx, let dy): scroll(dx, dy)
        case .releaseAll: releaseAll()
        case .ping, .bye: break
        }
    }

    // MARK: Keyboard

    private func keyCode(_ k: Key) -> CGKeyCode {
        switch k {
        case .left: return 0x7B   // kVK_LeftArrow
        case .right: return 0x7C  // kVK_RightArrow
        case .space: return 0x31  // kVK_Space
        }
    }

    private func key(_ k: Key, down: Bool) {
        guard let e = CGEvent(keyboardEventSource: source, virtualKey: keyCode(k), keyDown: down) else { return }
        // Arrow keys from a real keyboard carry the fn and numeric-pad flags; some apps check.
        // No other modifiers, so a held Shift/Cmd on the Mac can't turn → into ⌘→.
        e.flags = (k == .space) ? [] : [.maskSecondaryFn, .maskNumericPad]
        e.post(tap: .cghidEventTap)
        if down { heldKeys.insert(k) } else { heldKeys.remove(k) }
    }

    // MARK: Pointer

    private func currentCursor() -> CGPoint { CGEvent(source: nil)?.location ?? .zero }

    private func move(_ dx: Double, _ dy: Double) {
        let actual = currentCursor()
        var p = position ?? actual
        // If a real mouse or trackpad moved the cursor since our last event, start from there.
        if let last = lastPosted, abs(actual.x - last.x) > 1.5 || abs(actual.y - last.y) > 1.5 { p = actual }
        let target = clampToDisplays(from: p, to: CGPoint(x: p.x + dx, y: p.y + dy))
        position = target

        let type: CGEventType
        let btn: CGMouseButton
        if heldButtons.contains(.left) { type = .leftMouseDragged; btn = .left }
        else if heldButtons.contains(.right) { type = .rightMouseDragged; btn = .right }
        else { type = .mouseMoved; btn = .left }
        guard let e = CGEvent(mouseEventSource: source, mouseType: type, mouseCursorPosition: target, mouseButton: btn) else { return }
        // Raw deltas for apps that read them (games, some canvases), with fractions carried over.
        deltaRemX += dx; deltaRemY += dy
        let ix = deltaRemX.rounded(.towardZero), iy = deltaRemY.rounded(.towardZero)
        deltaRemX -= ix; deltaRemY -= iy
        e.setIntegerValueField(.mouseEventDeltaX, value: Int64(ix))
        e.setIntegerValueField(.mouseEventDeltaY, value: Int64(iy))
        e.post(tap: .cghidEventTap)
        lastPosted = CGPoint(x: target.x.rounded(.down), y: target.y.rounded(.down))
    }

    /// Keeps the cursor on a display. Moving onto an adjacent display works because the target is
    /// checked against every display first; only if it is off all of them is it clamped to the
    /// display the cursor came from.
    private func clampToDisplays(from: CGPoint, to: CGPoint) -> CGPoint {
        var count: UInt32 = 0
        var id = CGDirectDisplayID()
        if CGGetDisplaysWithPoint(to, 1, &id, &count) == .success, count > 0 { return to }
        var fromId = CGMainDisplayID()
        var c2: UInt32 = 0
        _ = CGGetDisplaysWithPoint(from, 1, &fromId, &c2)
        let b = CGDisplayBounds(c2 > 0 ? fromId : CGMainDisplayID())
        return CGPoint(x: min(max(to.x, b.minX), b.maxX - 1), y: min(max(to.y, b.minY), b.maxY - 1))
    }

    private func button(_ b: Button, down: Bool, clicks: Int) {
        if !down && !heldButtons.contains(b) { return } // nothing to release
        if down && heldButtons.contains(b) { return }   // never double-press
        let p = position ?? currentCursor()
        let type: CGEventType
        let cg: CGMouseButton
        switch (b, down) {
        case (.left, true): type = .leftMouseDown; cg = .left
        case (.left, false): type = .leftMouseUp; cg = .left
        case (.right, true): type = .rightMouseDown; cg = .right
        case (.right, false): type = .rightMouseUp; cg = .right
        }
        guard let e = CGEvent(mouseEventSource: source, mouseType: type, mouseCursorPosition: p, mouseButton: cg) else { return }
        e.setIntegerValueField(.mouseEventClickState, value: Int64(clicks))
        e.post(tap: .cghidEventTap)
        if down { heldButtons.insert(b) } else { heldButtons.remove(b) }
    }

    private func scroll(_ dx: Double, _ dy: Double) {
        scrollRemX += dx; scrollRemY += dy
        let ix = scrollRemX.rounded(.towardZero), iy = scrollRemY.rounded(.towardZero)
        scrollRemX -= ix; scrollRemY -= iy
        if ix == 0 && iy == 0 { return }
        guard let e = CGEvent(scrollWheelEvent2Source: source, units: .pixel, wheelCount: 2,
                              wheel1: Int32(clamping: Int(iy)), wheel2: Int32(clamping: Int(ix)), wheel3: 0) else { return }
        e.setIntegerValueField(.scrollWheelEventIsContinuous, value: 1)
        e.post(tap: .cghidEventTap)
    }

    /// Lifts every key and button this app pressed. Safe to call any time, any number of times.
    func releaseAll() {
        for k in heldKeys { key(k, down: false) }
        for b in heldButtons { button(b, down: false, clicks: 1) }
        heldKeys.removeAll(); heldButtons.removeAll()
        position = nil; lastPosted = nil
        scrollRemX = 0; scrollRemY = 0; deltaRemX = 0; deltaRemY = 0
    }
}
