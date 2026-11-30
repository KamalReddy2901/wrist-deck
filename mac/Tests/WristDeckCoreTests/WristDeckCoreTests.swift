import CryptoKit
import XCTest
@testable import WristDeckCore

/// The same vectors as android/core/src/test/.../CryptoTest.kt (protocolVectors). If both suites
/// pass, the watch and the Mac derive identical codes, keys and ciphertexts.
final class VectorTests: XCTestCase {
    let watchPriv = Data(hex: "77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a")!
    let macPriv = Data(hex: "5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb")!

    func testX25519Rfc7748() throws {
        let a = try Curve25519.KeyAgreement.PrivateKey(rawRepresentation: watchPriv)
        let b = try Curve25519.KeyAgreement.PrivateKey(rawRepresentation: macPriv)
        XCTAssertEqual(a.publicKey.rawRepresentation.hex, "8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a")
        XCTAssertEqual(try WDCrypto.agree(a, b.publicKey.rawRepresentation).hex, "4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742")
    }

    func testHkdfRfc5869() {
        let okm = WDCrypto.hkdf(Data(repeating: 0x0b, count: 22), salt: Data(hex: "000102030405060708090a0b0c")!, info: Data(hex: "f0f1f2f3f4f5f6f7f8f9")!, count: 42)
        XCTAssertEqual(okm.hex, "3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865")
    }

    func testProtocolVectorsMatchKotlin() throws {
        let watch = try Curve25519.KeyAgreement.PrivateKey(rawRepresentation: watchPriv)
        let mac = try Curve25519.KeyAgreement.PrivateKey(rawRepresentation: macPriv)
        let wPub = watch.publicKey.rawRepresentation, mPub = mac.publicKey.rawRepresentation
        let deviceId = Data(repeating: 0xd0, count: 16), macId = Data(repeating: 0xe0, count: 16)
        let nonceW = Data(repeating: 0xa0, count: 16), nonceM = Data(repeating: 0xb0, count: 16)

        let pairHello = ByteWriter().u8(Proto.pairHello).u8(1).bytes(deviceId).string("Galaxy Watch7").bytes(Kdf.commit(pub: wPub, nonce: nonceW)).data
        let pairKey = ByteWriter().u8(Proto.pairKey).u8(1).bytes(macId).string("MacBook").bytes(mPub).bytes(nonceM).data
        let reveal = ByteWriter().u8(Proto.pairReveal).bytes(wPub).bytes(nonceW).data
        let pth = WDCrypto.sha256(pairHello, pairKey, reveal)
        let pk = Kdf.pairKeys(shared: try WDCrypto.agree(mac, wPub), transcript: pth)
        XCTAssertEqual(pth.hex, "cbec85e5eeb2bc79d36d74c10a8c630bfc167dbb7158a2e0cfa206cd1704a9fe")
        XCTAssertEqual(pk.sas, "800303")
        XCTAssertEqual(pk.ltk.hex, "1389ba8d086b888f172e2c0c8749a95dceae31ff8f384592fd6379e62bff2ebf")
        XCTAssertEqual(pk.confirm.hex, "2160d816680ee1bb392a0d60abdea0cb339750d29029937de10d1f816ef28ed5")

        let hello = ByteWriter().u8(Proto.hello).u8(1).bytes(deviceId).bytes(wPub).bytes(nonceW).data
        let ack = ByteWriter().u8(Proto.helloAck).u8(1).bytes(macId).bytes(mPub).bytes(nonceM).data
        let th = WDCrypto.sha256(hello, ack)
        XCTAssertEqual(th.hex, "b84efd9675dae4e009af7b49813fc04462733c51e20218a2032840d69cb8b816")
        XCTAssertEqual(WDCrypto.hmac(pk.ltk, Proto.roleMac, th).hex, "250ff3b5d0d97e14254193ce116cce5e4f8ffb5a6ab69539da604f9b9a2c5ddd")
        XCTAssertEqual(WDCrypto.hmac(pk.ltk, Proto.roleWatch, th).hex, "026c9fd500a420ca60494d468214280a9821bb7d4b2d988392565db33d354e93")
        let keys = Kdf.sessionKeys(ltk: pk.ltk, ephemeralShared: try WDCrypto.agree(mac, wPub), transcript: th)
        XCTAssertEqual(keys.watchToMac.hex, "52622f366bc68479caae706580194ecd559c4350ed3b3aae0dc2461791f992bb")
        XCTAssertEqual(keys.macToWatch.hex, "82d56fe2d79042d1dba78f208ff2017a7d6b44d37951b08960544918d86c6d20")
        let rec0 = Data(hex: "cd0c78b97868551eca726d2dd5b561ec1ff4")!
        XCTAssertEqual(try RecordCipher(key: keys.watchToMac).seal(Data([Proto.keyTap, 2])).hex, rec0.hex)
        XCTAssertEqual(try InputMessage.parse(try RecordCipher(key: keys.watchToMac).open(rec0)), .keyTap(.right))
    }
}

/// Drives ServerSession with a minimal Swift client that follows the Kotlin client exactly.
final class SessionTests: XCTestCase {
    var paired: [Data: PairedWatch] = [:]
    var pairingOpen = true

    func makeSession() -> ServerSession {
        ServerSession(context: ServerContext(
            macId: Data(repeating: 0xe0, count: 16), macName: "Test Mac",
            isPairingOpen: { self.pairingOpen }, lookup: { self.paired[$0] },
            flags: { Proto.flagAccessibility | Proto.flagInputEnabled }))
    }

    func sent(_ actions: [ServerSession.Action]) -> Data? {
        for a in actions { if case .send(let d) = a { return d } }
        return nil
    }

    func pair(approve: Bool = true) throws -> PairedWatch? {
        let s = makeSession()
        let deviceId = WDCrypto.randomBytes(16)
        let kp = Curve25519.KeyAgreement.PrivateKey()
        let nonce = WDCrypto.randomBytes(16)
        let hello = ByteWriter().u8(Proto.pairHello).u8(1).bytes(deviceId).string("Watch").bytes(Kdf.commit(pub: kp.publicKey.rawRepresentation, nonce: nonce)).data
        guard let keyMsg = sent(s.receive(hello)), keyMsg.first == Proto.pairKey else { return nil }
        var r = ByteReader(keyMsg, offset: 2)
        _ = try r.bytes(16); _ = try r.string()
        let pubM = try r.bytes(32)
        let reveal = ByteWriter().u8(Proto.pairReveal).bytes(kp.publicKey.rawRepresentation).bytes(nonce).data
        let ask = s.receive(reveal)
        guard case .askUser(let code, _)? = ask.first else { XCTFail("no prompt"); return nil }
        let th = WDCrypto.sha256(hello, keyMsg, reveal)
        let keys = Kdf.pairKeys(shared: try WDCrypto.agree(kp, pubM), transcript: th)
        XCTAssertEqual(code, keys.sas)
        let result = sent(s.decide(approve: approve))!
        XCTAssertEqual(result[result.startIndex + 1], approve ? 0 : 1)
        if !approve { return nil }
        let done = ByteWriter().u8(Proto.pairDone).bytes(WDCrypto.hmac(keys.confirm, Proto.roleWatch, th)).data
        for a in s.receive(done) { if case .paired(let w) = a { paired[w.id] = w; XCTAssertEqual(w.ltk, keys.ltk); return w } }
        return nil
    }

    func connect(_ w: PairedWatch, ltk: Data? = nil) throws -> (ServerSession, RecordCipher, RecordCipher)? {
        let s = makeSession()
        let eph = Curve25519.KeyAgreement.PrivateKey()
        let hello = ByteWriter().u8(Proto.hello).u8(1).bytes(w.id).bytes(eph.publicKey.rawRepresentation).bytes(WDCrypto.randomBytes(16)).data
        guard let ack = sent(s.receive(hello)), ack.first == Proto.helloAck else { return nil }
        var r = ByteReader(ack, offset: 2)
        _ = try r.bytes(16)
        let ephM = try r.bytes(32)
        let th = WDCrypto.sha256(hello, ack.prefix(ack.count - 32))
        let key = ltk ?? w.ltk
        let authActions = s.receive(ByteWriter().u8(Proto.auth).bytes(WDCrypto.hmac(key, Proto.roleWatch, th)).data)
        guard let readyRec = sent(authActions) else { return nil }
        let k = Kdf.sessionKeys(ltk: key, ephemeralShared: try WDCrypto.agree(eph, ephM), transcript: th)
        let rx = RecordCipher(key: k.macToWatch)
        XCTAssertEqual(try rx.open(readyRec).first, Proto.ready)
        return (s, RecordCipher(key: k.watchToMac), rx)
    }

    func testPairConnectAndSendInput() throws {
        let w = try XCTUnwrap(try pair())
        let (s, tx, _) = try XCTUnwrap(try connect(w))
        XCTAssertTrue(s.isLive)
        let a = s.receive(try tx.seal(Data([Proto.keyTap, Proto.Key_right])))
        XCTAssertEqual(a, [.input(.keyTap(.right))])
        let mv = s.receive(try tx.seal(Data([Proto.move, 0x00, 0x18, 0xFF, 0xF0])))
        XCTAssertEqual(mv, [.input(.move(dx: 1.5, dy: -1))])
    }

    func testReplayedRecordClosesSession() throws {
        let w = try XCTUnwrap(try pair())
        let (s, tx, _) = try XCTUnwrap(try connect(w))
        let rec = try tx.seal(Data([Proto.keyTap, 1]))
        _ = s.receive(rec)
        guard case .close? = s.receive(rec).last else { return XCTFail("replay accepted") }
    }

    func testUnknownMessageClosesSession() throws {
        let w = try XCTUnwrap(try pair())
        let (s, tx, _) = try XCTUnwrap(try connect(w))
        guard case .close? = s.receive(try tx.seal(Data([0x99]))).last else { return XCTFail("accepted unknown") }
        XCTAssertFalse(s.isLive)
    }

    func testWrongKeyIsRejected() throws {
        let w = try XCTUnwrap(try pair())
        XCTAssertNil(try connect(w, ltk: WDCrypto.randomBytes(32)))
    }

    func testPairingClosedOrDenied() throws {
        pairingOpen = false
        XCTAssertNil(try pair())
        pairingOpen = true
        XCTAssertNil(try pair(approve: false))
        XCTAssertTrue(paired.isEmpty)
    }

    func testUnknownWatchGetsError() {
        let s = makeSession()
        let hello = ByteWriter().u8(Proto.hello).u8(1).bytes(WDCrypto.randomBytes(16)).bytes(Curve25519.KeyAgreement.PrivateKey().publicKey.rawRepresentation).bytes(WDCrypto.randomBytes(16)).data
        XCTAssertEqual(sent(s.receive(hello)), Data([Proto.error, Proto.errUnknownDevice]))
    }
}

private extension Proto { static let Key_right: UInt8 = 2 }
