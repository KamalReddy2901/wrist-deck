import Foundation

/// Wrist Deck wire protocol v1. Must match android/core/.../Protocol.kt byte for byte.
/// See docs/PROTOCOL.md.
public enum Proto {
    public static let version: UInt8 = 1
    public static let serviceType = "_wristdeck._tcp"
    public static let defaultPort: UInt16 = 47820
    public static let maxRecord = 1024 + 16

    // Handshake (plaintext)
    public static let pairHello: UInt8 = 0x10
    public static let pairKey: UInt8 = 0x11
    public static let pairReveal: UInt8 = 0x12
    public static let pairResult: UInt8 = 0x13
    public static let pairDone: UInt8 = 0x14
    public static let hello: UInt8 = 0x20
    public static let helloAck: UInt8 = 0x21
    public static let auth: UInt8 = 0x22
    public static let error: UInt8 = 0x2F

    public static let errNotPairing: UInt8 = 1
    public static let errUnknownDevice: UInt8 = 2
    public static let errBadVersion: UInt8 = 3
    public static let errDisabled: UInt8 = 4
    public static let errBusy: UInt8 = 5

    // Encrypted messages
    public static let ready: UInt8 = 0x30
    public static let keyTap: UInt8 = 0x40
    public static let keyDown: UInt8 = 0x41
    public static let keyUp: UInt8 = 0x42
    public static let move: UInt8 = 0x50
    public static let buttonDown: UInt8 = 0x51
    public static let buttonUp: UInt8 = 0x52
    public static let click: UInt8 = 0x53
    public static let scroll: UInt8 = 0x54
    public static let releaseAll: UInt8 = 0x55
    public static let ping: UInt8 = 0x60
    public static let pong: UInt8 = 0x61
    public static let status: UInt8 = 0x62
    public static let bye: UInt8 = 0x70

    public static let flagAccessibility: UInt8 = 1
    public static let flagInputEnabled: UInt8 = 2

    public static let fixedOne: Double = 16

    static let labelCommit = Data("wd commit v1".utf8)
    static let infoSas = Data("wd sas v1".utf8)
    static let infoLtk = Data("wd ltk v1".utf8)
    static let infoConfirm = Data("wd pair confirm v1".utf8)
    static let infoSession = Data("wd session v1".utf8)
    static let roleMac = Data([UInt8(ascii: "M")])
    static let roleWatch = Data([UInt8(ascii: "W")])
}

public enum Key: UInt8 { case left = 1, right = 2, space = 3 }
public enum Button: UInt8 { case left = 1, right = 2 }

/// The complete set of things a watch is allowed to ask for. Anything else closes the session.
public enum InputMessage: Equatable {
    case keyTap(Key)
    case keyDown(Key)
    case keyUp(Key)
    /// Points, fractional.
    case move(dx: Double, dy: Double)
    case buttonDown(Button, clicks: Int)
    case buttonUp(Button, clicks: Int)
    case click(Button, clicks: Int)
    /// Pixels, CGEvent convention: +dy scrolls up, +dx scrolls left.
    case scroll(dx: Double, dy: Double)
    case releaseAll
    case ping(UInt64)
    case bye

    public static func parse(_ b: Data) throws -> InputMessage {
        var r = ByteReader(b)
        let type = try r.u8()
        func key() throws -> Key {
            guard let k = Key(rawValue: try r.u8()) else { throw ProtocolError.malformed("key") }
            return k
        }
        func button() throws -> (Button, Int) {
            guard let btn = Button(rawValue: try r.u8()) else { throw ProtocolError.malformed("button") }
            let clicks = Int(try r.u8())
            guard (1...3).contains(clicks) else { throw ProtocolError.malformed("clicks") }
            return (btn, clicks)
        }
        let m: InputMessage
        switch type {
        case Proto.keyTap: m = .keyTap(try key())
        case Proto.keyDown: m = .keyDown(try key())
        case Proto.keyUp: m = .keyUp(try key())
        case Proto.move:
            let dx = Double(try r.i16()) / Proto.fixedOne, dy = Double(try r.i16()) / Proto.fixedOne
            m = .move(dx: dx, dy: dy)
        case Proto.scroll:
            let dx = Double(try r.i16()) / Proto.fixedOne, dy = Double(try r.i16()) / Proto.fixedOne
            m = .scroll(dx: dx, dy: dy)
        case Proto.buttonDown: let (btn, c) = try button(); m = .buttonDown(btn, clicks: c)
        case Proto.buttonUp: let (btn, c) = try button(); m = .buttonUp(btn, clicks: c)
        case Proto.click: let (btn, c) = try button(); m = .click(btn, clicks: c)
        case Proto.releaseAll: m = .releaseAll
        case Proto.ping: m = .ping(try r.u64())
        case Proto.bye: m = .bye
        default: throw ProtocolError.malformed(String(format: "unknown message 0x%02x", type))
        }
        try r.end()
        return m
    }
}

public enum ProtocolError: Error, Equatable {
    case malformed(String)
    case authentication
    case rejected(UInt8)
}

public struct ByteReader {
    private let d: [UInt8]
    private var pos: Int
    public init(_ data: Data, offset: Int = 0) { d = [UInt8](data); pos = offset }
    public mutating func u8() throws -> UInt8 {
        guard pos < d.count else { throw ProtocolError.malformed("truncated") }
        defer { pos += 1 }
        return d[pos]
    }
    public mutating func bytes(_ n: Int) throws -> Data {
        guard pos + n <= d.count else { throw ProtocolError.malformed("truncated") }
        defer { pos += n }
        return Data(d[pos..<pos + n])
    }
    public mutating func i16() throws -> Int16 {
        let hi = UInt16(try u8()), lo = UInt16(try u8())
        return Int16(bitPattern: hi << 8 | lo)
    }
    public mutating func u64() throws -> UInt64 {
        var v: UInt64 = 0
        for _ in 0..<8 { v = v << 8 | UInt64(try u8()) }
        return v
    }
    public mutating func string() throws -> String {
        let n = Int(try u8())
        return String(decoding: try bytes(n), as: UTF8.self)
    }
    public func end() throws { guard pos == d.count else { throw ProtocolError.malformed("trailing bytes") } }
}

public final class ByteWriter {
    public private(set) var data = Data()
    public init() {}
    @discardableResult public func u8(_ v: UInt8) -> ByteWriter { data.append(v); return self }
    @discardableResult public func bytes(_ b: Data) -> ByteWriter { data.append(b); return self }
    @discardableResult public func u32(_ v: UInt32) -> ByteWriter {
        for i in (0..<4).reversed() { data.append(UInt8(truncatingIfNeeded: v >> (8 * UInt32(i)))) }
        return self
    }
    @discardableResult public func u64(_ v: UInt64) -> ByteWriter {
        for i in (0..<8).reversed() { data.append(UInt8(truncatingIfNeeded: v >> (8 * UInt64(i)))) }
        return self
    }
    @discardableResult public func string(_ s: String) -> ByteWriter {
        var b = Data(s.utf8)
        if b.count > 64 { b = b.prefix(64) }
        data.append(UInt8(b.count)); data.append(b)
        return self
    }
}

extension Data {
    public var hex: String { map { String(format: "%02x", $0) }.joined() }
    public init?(hex: String) {
        var out = Data()
        var it = hex.makeIterator()
        while let a = it.next() {
            guard let b = it.next(), let v = UInt8(String([a, b]), radix: 16) else { return nil }
            out.append(v)
        }
        self = out
    }
}
