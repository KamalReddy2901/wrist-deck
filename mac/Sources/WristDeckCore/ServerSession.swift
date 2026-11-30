import CryptoKit
import Foundation

public struct PairedWatch: Codable, Equatable {
    public let id: Data        // 16-byte device id chosen by the watch
    public var name: String
    public let ltk: Data       // 32-byte long-term key
    public let pairedAt: Date
    public init(id: Data, name: String, ltk: Data, pairedAt: Date = Date()) {
        self.id = id; self.name = name; self.ltk = ltk; self.pairedAt = pairedAt
    }
}

/// What the session needs from the app. Kept as closures so the core stays UI-free and testable.
public struct ServerContext {
    public var macId: Data
    public var macName: String
    public var isPairingOpen: () -> Bool
    public var lookup: (Data) -> PairedWatch?
    public var flags: () -> UInt8
    public init(macId: Data, macName: String, isPairingOpen: @escaping () -> Bool, lookup: @escaping (Data) -> PairedWatch?, flags: @escaping () -> UInt8) {
        self.macId = macId; self.macName = macName; self.isPairingOpen = isPairingOpen; self.lookup = lookup; self.flags = flags
    }
}

/// Server (Mac) side of one connection, as a synchronous state machine: feed it each record body
/// received, and perform the actions it returns. No I/O happens here.
public final class ServerSession {
    public enum Action: Equatable {
        /// Write this record body (framing is added by the caller).
        case send(Data)
        /// Ask the user to compare this code with the watch and approve. Call `decide(approve:)`.
        case askUser(code: String, watchName: String)
        /// Pairing finished; persist this watch.
        case paired(PairedWatch)
        /// Authenticated session is live.
        case established(PairedWatch)
        case input(InputMessage)
        case close(String)
    }

    private enum Phase { case start, pairAwaitReveal, pairAwaitUser, pairAwaitDone, awaitAuth, live, closed }

    private let ctx: ServerContext
    private var phase = Phase.start

    // pairing state
    private var pairHello = Data(), pairKeyMsg = Data(), pairTranscript = Data()
    private var pairWatchId = Data(), pairWatchName = "", pairCommit = Data()
    private var pairPriv: Curve25519.KeyAgreement.PrivateKey?
    private var pairKeys: Kdf.PairKeys?

    // session state
    private var watch: PairedWatch?
    private var transcript = Data()
    private var ephShared = Data()
    private var rx: RecordCipher?
    private var tx: RecordCipher?

    public var isLive: Bool { phase == .live }
    public var watchName: String? { watch?.name }

    public init(context: ServerContext) { ctx = context }

    private func fail(_ code: UInt8, _ why: String) -> [Action] {
        phase = .closed
        return [.send(Data([Proto.error, code])), .close(why)]
    }

    public func receive(_ body: Data) -> [Action] {
        do { return try handle(body) } catch {
            phase = .closed
            return [.close("protocol: \(error)")]
        }
    }

    private func handle(_ body: Data) throws -> [Action] {
        switch phase {
        case .start:
            var r = ByteReader(body)
            let type = try r.u8()
            guard try r.u8() == Proto.version else { return fail(Proto.errBadVersion, "version") }
            if type == Proto.pairHello {
                guard ctx.isPairingOpen() else { return fail(Proto.errNotPairing, "pairing not open") }
                pairWatchId = try r.bytes(16)
                pairWatchName = try r.string()
                pairCommit = try r.bytes(32)
                try r.end()
                let priv = Curve25519.KeyAgreement.PrivateKey()
                pairPriv = priv
                pairHello = body
                pairKeyMsg = ByteWriter().u8(Proto.pairKey).u8(Proto.version).bytes(ctx.macId).string(ctx.macName)
                    .bytes(priv.publicKey.rawRepresentation).bytes(WDCrypto.randomBytes(16)).data
                phase = .pairAwaitReveal
                return [.send(pairKeyMsg)]
            } else if type == Proto.hello {
                let id = try r.bytes(16)
                let ephW = try r.bytes(32)
                _ = try r.bytes(16)
                try r.end()
                guard let w = ctx.lookup(id) else { return fail(Proto.errUnknownDevice, "unknown watch") }
                let eph = Curve25519.KeyAgreement.PrivateKey()
                let ackNoTag = ByteWriter().u8(Proto.helloAck).u8(Proto.version).bytes(ctx.macId)
                    .bytes(eph.publicKey.rawRepresentation).bytes(WDCrypto.randomBytes(16)).data
                transcript = WDCrypto.sha256(body, ackNoTag)
                ephShared = try WDCrypto.agree(eph, ephW)
                watch = w
                phase = .awaitAuth
                return [.send(ackNoTag + WDCrypto.hmac(w.ltk, Proto.roleMac, transcript))]
            }
            throw ProtocolError.malformed("unexpected first record")

        case .pairAwaitReveal:
            var r = ByteReader(body)
            guard try r.u8() == Proto.pairReveal else { throw ProtocolError.malformed("expected reveal") }
            let pubW = try r.bytes(32)
            let nonceW = try r.bytes(16)
            try r.end()
            guard WDCrypto.equal(pairCommit, Kdf.commit(pub: pubW, nonce: nonceW)) else {
                phase = .closed
                return [.close("pairing commitment mismatch")]
            }
            pairTranscript = WDCrypto.sha256(pairHello, pairKeyMsg, body)
            let keys = Kdf.pairKeys(shared: try WDCrypto.agree(pairPriv!, pubW), transcript: pairTranscript)
            pairKeys = keys
            phase = .pairAwaitUser
            return [.askUser(code: keys.sas, watchName: pairWatchName)]

        case .pairAwaitDone:
            var r = ByteReader(body)
            guard try r.u8() == Proto.pairDone else { throw ProtocolError.malformed("expected done") }
            let tag = try r.bytes(32)
            try r.end()
            guard let k = pairKeys, WDCrypto.equal(tag, WDCrypto.hmac(k.confirm, Proto.roleWatch, pairTranscript)) else {
                phase = .closed
                return [.close("pairing confirmation failed")]
            }
            phase = .closed
            return [.paired(PairedWatch(id: pairWatchId, name: pairWatchName, ltk: k.ltk)), .close("paired")]

        case .awaitAuth:
            var r = ByteReader(body)
            guard try r.u8() == Proto.auth else { throw ProtocolError.malformed("expected auth") }
            let tag = try r.bytes(32)
            try r.end()
            guard let w = watch, WDCrypto.equal(tag, WDCrypto.hmac(w.ltk, Proto.roleWatch, transcript)) else {
                phase = .closed
                return [.close("watch failed authentication")]
            }
            let keys = Kdf.sessionKeys(ltk: w.ltk, ephemeralShared: ephShared, transcript: transcript)
            rx = RecordCipher(key: keys.watchToMac)
            tx = RecordCipher(key: keys.macToWatch)
            phase = .live
            return [.send(try tx!.seal(Data([Proto.ready, ctx.flags()]))), .established(w)]

        case .live:
            let plain = try rx!.open(body)
            let msg = try InputMessage.parse(plain)
            if case .bye = msg { phase = .closed; return [.input(.releaseAll), .close("watch said bye")] }
            return [.input(msg)]

        case .pairAwaitUser, .closed:
            throw ProtocolError.malformed("unexpected record")
        }
    }

    /// The user compared codes and clicked Allow or Deny.
    public func decide(approve: Bool) -> [Action] {
        guard phase == .pairAwaitUser, let k = pairKeys else { return [] }
        let status: UInt8 = approve ? 0 : 1
        let msg = ByteWriter().u8(Proto.pairResult).u8(status)
            .bytes(WDCrypto.hmac(k.confirm, Proto.roleMac, pairTranscript, Data([status]))).data
        if approve { phase = .pairAwaitDone; return [.send(msg)] }
        phase = .closed
        return [.send(msg), .close("declined")]
    }

    /// Encrypt a Mac → watch message (PONG, STATUS, BYE). Nil before the session is live.
    public func seal(_ plain: Data) -> Data? {
        guard phase == .live, let tx else { return nil }
        return try? tx.seal(plain)
    }

    public static func pong(echo t: UInt64, injectP50: UInt32, injectP95: UInt32) -> Data {
        ByteWriter().u8(Proto.pong).u64(t).u32(injectP50).u32(injectP95).data
    }
}
