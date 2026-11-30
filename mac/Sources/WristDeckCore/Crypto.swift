import CryptoKit
import Security
import Foundation

/// CryptoKit wrappers matching android/core/.../Crypto.kt.
/// X25519, HKDF-SHA256, HMAC-SHA256, AES-256-GCM. No hand-rolled primitives.
public enum WDCrypto {
    public static func randomBytes(_ n: Int) -> Data {
        var b = [UInt8](repeating: 0, count: n)
        let status = SecRandomCopyBytes(kSecRandomDefault, n, &b)
        precondition(status == errSecSuccess)
        return Data(b)
    }

    public static func agree(_ priv: Curve25519.KeyAgreement.PrivateKey, _ peerRaw: Data) throws -> Data {
        guard peerRaw.count == 32 else { throw ProtocolError.malformed("key length") }
        let peer = try Curve25519.KeyAgreement.PublicKey(rawRepresentation: peerRaw)
        let shared = try priv.sharedSecretFromKeyAgreement(with: peer)
        let raw = shared.withUnsafeBytes { Data($0) }
        if raw.allSatisfy({ $0 == 0 }) { throw ProtocolError.authentication }
        return raw
    }

    public static func sha256(_ parts: Data...) -> Data {
        var h = SHA256()
        for p in parts { h.update(data: p) }
        return Data(h.finalize())
    }

    public static func hmac(_ key: Data, _ parts: Data...) -> Data {
        var h = HMAC<SHA256>(key: SymmetricKey(data: key))
        for p in parts { h.update(data: p) }
        return Data(h.finalize())
    }

    public static func hkdf(_ ikm: Data, salt: Data, info: Data, count: Int) -> Data {
        let k = HKDF<SHA256>.deriveKey(inputKeyMaterial: SymmetricKey(data: ikm), salt: salt, info: info, outputByteCount: count)
        return k.withUnsafeBytes { Data($0) }
    }

    /// Constant-time comparison.
    public static func equal(_ a: Data, _ b: Data) -> Bool {
        guard a.count == b.count else { return false }
        var diff: UInt8 = 0
        for (x, y) in zip(a, b) { diff |= x ^ y }
        return diff == 0
    }
}

/// One direction of the AES-256-GCM record stream; nonce = 4 zero bytes + 64-bit counter.
public final class RecordCipher {
    private let key: SymmetricKey
    public private(set) var counter: UInt64 = 0

    public init(key: Data) { self.key = SymmetricKey(data: key) }

    private func nextNonce() throws -> AES.GCM.Nonce {
        var n = Data(count: 4)
        for i in (0..<8).reversed() { n.append(UInt8(truncatingIfNeeded: counter >> (8 * UInt64(i)))) }
        counter += 1
        return try AES.GCM.Nonce(data: n)
    }

    public func seal(_ plain: Data) throws -> Data {
        let box = try AES.GCM.seal(plain, using: key, nonce: try nextNonce())
        return box.ciphertext + box.tag
    }

    public func open(_ record: Data) throws -> Data {
        guard record.count >= 16 else { throw ProtocolError.authentication }
        let nonce = try nextNonce()
        do {
            let box = try AES.GCM.SealedBox(nonce: nonce, ciphertext: record.prefix(record.count - 16), tag: record.suffix(16))
            return try AES.GCM.open(box, using: key)
        } catch {
            throw ProtocolError.authentication
        }
    }
}

public enum Kdf {
    public static func commit(pub: Data, nonce: Data) -> Data { WDCrypto.sha256(Proto.labelCommit, pub, nonce) }

    public struct PairKeys { public let sas: String; public let ltk: Data; public let confirm: Data }

    public static func pairKeys(shared: Data, transcript: Data) -> PairKeys {
        let s = WDCrypto.hkdf(shared, salt: transcript, info: Proto.infoSas, count: 4)
        let n = s.reduce(UInt32(0)) { $0 << 8 | UInt32($1) }
        return PairKeys(
            sas: String(format: "%06u", n % 1_000_000),
            ltk: WDCrypto.hkdf(shared, salt: transcript, info: Proto.infoLtk, count: 32),
            confirm: WDCrypto.hkdf(shared, salt: transcript, info: Proto.infoConfirm, count: 32)
        )
    }

    public struct SessionKeys { public let watchToMac: Data; public let macToWatch: Data }

    public static func sessionKeys(ltk: Data, ephemeralShared: Data, transcript: Data) -> SessionKeys {
        let okm = WDCrypto.hkdf(ltk + ephemeralShared, salt: transcript, info: Proto.infoSession, count: 64)
        return SessionKeys(watchToMac: okm.prefix(32), macToWatch: okm.suffix(32))
    }
}
