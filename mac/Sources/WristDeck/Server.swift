import Foundation
import Network
import SystemConfiguration
import WristDeckCore

/// Events the server reports to the UI (always delivered on the main queue).
protocol ServerDelegate: AnyObject {
    func serverStateChanged(listening: Bool, port: UInt16?)
    func sessionChanged(watchName: String?)
    func pairingRequest(code: String, watchName: String, connection: ObjectIdentifier)
    func pairingFinished(_ watch: PairedWatch?)
}

/// Local-network listener for paired devices (watch and phone). One TCP connection per device
/// session, TCP_NODELAY on, DSCP voice class, Bonjour-advertised. Several paired devices can be
/// live at once (say the watch and the phone); a device that reconnects replaces only its own
/// stale session. Only connections from private/link-local addresses are
/// accepted, nothing is processed before authentication, and the only things an authenticated
/// watch can do are the arrow/space keys and pointer actions in `InputMessage`.
final class Server {
    let queue = DispatchQueue(label: "app.wristdeck.net", qos: .userInteractive)
    weak var delegate: ServerDelegate?

    private let store: WatchStore
    private let injector = Injector()
    private var listener: NWListener?
    private var connections: [ObjectIdentifier: Connection] = [:]
    private var live: [Connection] = []
    let injectStats = LatencyRing()

    // Read on the network queue, written from the main queue.
    private let flagLock = NSLock()
    private var _inputEnabled = true
    private var _pairingUntil = Date.distantPast
    var inputEnabled: Bool {
        get { flagLock.lock(); defer { flagLock.unlock() }; return _inputEnabled }
        set {
            flagLock.lock(); _inputEnabled = newValue; flagLock.unlock()
            queue.async { [self] in
                if !newValue { injector.releaseAll() }
                pushStatus()
            }
        }
    }
    var pairingUntil: Date {
        get { flagLock.lock(); defer { flagLock.unlock() }; return _pairingUntil }
        set { flagLock.lock(); _pairingUntil = newValue; flagLock.unlock() }
    }
    /// Computer name from System Settings → General → Sharing (fast, no DNS lookup).
    lazy var macName: String = (SCDynamicStoreCopyComputerName(nil, nil) as String?) ?? "Mac"

    init(store: WatchStore) { self.store = store }

    // MARK: Listener

    func start() {
        queue.async { [self] in startListener(port: Proto.defaultPort) }
    }

    private func startListener(port: UInt16) {
        listener?.cancel()
        let tcp = NWProtocolTCP.Options()
        tcp.noDelay = true
        tcp.enableKeepalive = true
        tcp.keepaliveIdle = 5
        let params = NWParameters(tls: nil, tcp: tcp)
        params.serviceClass = .interactiveVoice
        params.includePeerToPeer = false
        params.acceptLocalOnly = true
        params.allowLocalEndpointReuse = true
        let l: NWListener
        do {
            l = try NWListener(using: params, on: NWEndpoint.Port(rawValue: port) ?? .any)
        } catch {
            NSLog("WristDeck: listen on \(port) failed: \(error); using any port")
            guard let any = try? NWListener(using: params, on: .any) else { return }
            l = any
        }
        let txt = NetService.data(fromTXTRecord: [
            "id": Data(store.macId.hex.utf8),
            "name": Data(macName.utf8),
            "v": Data("1".utf8),
        ])
        l.service = NWListener.Service(name: macName, type: Proto.serviceType, domain: nil, txtRecord: txt)
        l.stateUpdateHandler = { [weak self, weak l] state in
            guard let self else { return }
            switch state {
            case .ready:
                let p = l?.port?.rawValue
                DispatchQueue.main.async { self.delegate?.serverStateChanged(listening: true, port: p) }
            case .failed(let e):
                NSLog("WristDeck: listener failed \(e); restarting")
                DispatchQueue.main.async { self.delegate?.serverStateChanged(listening: false, port: nil) }
                self.queue.asyncAfter(deadline: .now() + 1) { self.startListener(port: port) }
            default: break
            }
        }
        l.newConnectionHandler = { [weak self] nw in self?.accept(nw) }
        l.start(queue: queue)
        listener = l
    }

    func stop() {
        queue.sync {
            injector.releaseAll()
            for c in connections.values { c.close("quit") }
            listener?.cancel()
            listener = nil
        }
    }

    private static func isLocal(_ endpoint: NWEndpoint) -> Bool {
        guard case let .hostPort(host, _) = endpoint else { return false }
        switch host {
        case .ipv4(let a):
            let b = [UInt8](a.rawValue)
            guard b.count == 4 else { return false }
            return b[0] == 10 || b[0] == 127 || (b[0] == 172 && (16...31).contains(b[1])) ||
                (b[0] == 192 && b[1] == 168) || (b[0] == 169 && b[1] == 254) ||
                (b[0] == 100 && (64...127).contains(b[1])) // CGNAT, e.g. phone hotspots
        case .ipv6(let a):
            if a.isLoopback || a.isLinkLocal { return true }
            let b = [UInt8](a.rawValue)
            if b.count == 16, (b[0] & 0xFE) == 0xFC { return true } // fc00::/7 unique local
            if let v4 = a.asIPv4 { return isLocal(.hostPort(host: .ipv4(v4), port: 1)) }
            return false
        default:
            return false
        }
    }

    private func accept(_ nw: NWConnection) {
        guard Server.isLocal(nw.endpoint) else {
            NSLog("WristDeck: refused non-local connection from \(nw.endpoint)")
            nw.cancel()
            return
        }
        let ctx = ServerContext(
            macId: store.macId, macName: macName,
            isPairingOpen: { [weak self] in (self?.pairingUntil ?? .distantPast) > Date() },
            lookup: { [weak self] id in self?.store.lookup(id) },
            flags: { [weak self] in self?.flags ?? 0 }
        )
        let c = Connection(nw, session: ServerSession(context: ctx), server: self)
        connections[ObjectIdentifier(c)] = c
        c.start()
    }

    var flags: UInt8 {
        (Injector.isTrusted ? Proto.flagAccessibility : 0) | (inputEnabled ? Proto.flagInputEnabled : 0)
    }

    // MARK: Called by Connection (network queue)

    fileprivate func established(_ c: Connection, _ w: PairedWatch) {
        for old in live where old !== c && old.watchId == w.id {
            injector.releaseAll()
            old.close("replaced by a newer session")
        }
        if !live.contains(where: { $0 === c }) { live.append(c) }
        reportSessions()
    }

    private func reportSessions() {
        let names = live.compactMap { $0.deviceName }
        let label: String? = names.isEmpty ? nil : names.joined(separator: ", ")
        DispatchQueue.main.async { self.delegate?.sessionChanged(watchName: label) }
    }

    fileprivate func input(_ c: Connection, _ m: InputMessage, receivedAt t0: UInt64) {
        guard live.contains(where: { $0 === c }) else { return }
        switch m {
        case .ping(let t):
            let pong = ServerSession.pong(echo: t, injectP50: injectStats.percentile(0.5), injectP95: injectStats.percentile(0.95))
            c.sendEncrypted(pong)
        case .releaseAll:
            injector.releaseAll()
        default:
            guard inputEnabled, Injector.isTrusted else { return }
            injector.handle(m)
            let dt = (DispatchTime.now().uptimeNanoseconds - t0) / 1000
            injectStats.record(UInt32(clamping: dt))
        }
    }

    fileprivate func closed(_ c: Connection) {
        connections[ObjectIdentifier(c)] = nil
        if let i = live.firstIndex(where: { $0 === c }) {
            live.remove(at: i)
            injector.releaseAll() // never leave a key or button held when a device goes away
            reportSessions()
        }
    }

    fileprivate func askUser(_ c: Connection, code: String, watchName: String) {
        let id = ObjectIdentifier(c)
        DispatchQueue.main.async { self.delegate?.pairingRequest(code: code, watchName: watchName, connection: id) }
    }

    fileprivate func paired(_ w: PairedWatch) {
        store.save(w)
        DispatchQueue.main.async { self.delegate?.pairingFinished(w) }
    }

    fileprivate func pairingFailed() {
        DispatchQueue.main.async { self.delegate?.pairingFinished(nil) }
    }

    // MARK: Called from the UI (main queue)

    func decide(_ id: ObjectIdentifier, approve: Bool) {
        queue.async { [self] in connections[id]?.decide(approve: approve) }
    }

    func pushStatus() {
        queue.async { [self] in
            let status = Data([Proto.status, flags])
            for c in live { c.sendEncrypted(status) }
        }
    }

    func revoke(_ id: Data) {
        store.remove(id)
        queue.async { [self] in
            for c in connections.values where c.watchId == id { c.close("revoked") }
        }
    }

    func disconnectAll() {
        queue.async { [self] in
            injector.releaseAll()
            for c in connections.values { c.sendEncrypted(Data([Proto.bye])); c.close("disconnected from Mac") }
        }
    }
}

/// One TCP connection: u16 length-prefixed records, feeding a ServerSession.
private final class Connection {
    private let nw: NWConnection
    private let session: ServerSession
    private unowned let server: Server
    private var lastRx = DispatchTime.now()
    private var watchdog: DispatchSourceTimer?
    private var closed = false
    private var pairingAsked = false
    private var pairedDone = false
    private(set) var watchId: Data?
    private(set) var deviceName: String?

    init(_ nw: NWConnection, session: ServerSession, server: Server) {
        self.nw = nw; self.session = session; self.server = server
    }

    func start() {
        nw.stateUpdateHandler = { [weak self] state in
            switch state {
            case .failed, .cancelled: self?.close("connection ended")
            default: break
            }
        }
        nw.start(queue: server.queue)
        let t = DispatchSource.makeTimerSource(queue: server.queue)
        t.schedule(deadline: .now() + 1, repeating: 1)
        t.setEventHandler { [weak self] in
            guard let self else { return }
            // Handshakes must finish in 10 s (pairing waits up to 2 min for the user); a live
            // session pings every second, so 4 s of silence means the watch is gone.
            let limit: UInt64 = self.session.isLive ? 4 : (self.pairingAsked ? 125 : 10)
            if DispatchTime.now().uptimeNanoseconds - self.lastRx.uptimeNanoseconds > limit * 1_000_000_000 {
                self.close("timed out")
            }
        }
        t.resume()
        watchdog = t
        readHeader()
    }

    private func readHeader() {
        nw.receive(minimumIncompleteLength: 2, maximumLength: 2) { [weak self] data, _, done, error in
            guard let self, !self.closed else { return }
            guard let data, data.count == 2, error == nil else { self.close(done ? "closed" : "read error"); return }
            let len = Int(data[data.startIndex]) << 8 | Int(data[data.startIndex + 1])
            guard len > 0, len <= Proto.maxRecord else { self.close("bad length"); return }
            self.readBody(len)
        }
    }

    private func readBody(_ len: Int) {
        nw.receive(minimumIncompleteLength: len, maximumLength: len) { [weak self] data, _, done, error in
            guard let self, !self.closed else { return }
            guard let data, data.count == len, error == nil else { self.close(done ? "closed" : "read error"); return }
            let t0 = DispatchTime.now().uptimeNanoseconds
            self.lastRx = DispatchTime.now()
            self.perform(self.session.receive(Data(data)), t0: t0)
            if !self.closed { self.readHeader() }
        }
    }

    private func perform(_ actions: [ServerSession.Action], t0: UInt64 = 0) {
        for a in actions {
            switch a {
            case .send(let body): write(body)
            case .askUser(let code, let name): pairingAsked = true; server.askUser(self, code: code, watchName: name)
            case .paired(let w): pairedDone = true; server.paired(w)
            case .established(let w): watchId = w.id; deviceName = w.name; server.established(self, w)
            case .input(let m): server.input(self, m, receivedAt: t0)
            case .close(let why):
                // Let queued writes (e.g. an ERROR record) flush before closing.
                server.queue.asyncAfter(deadline: .now() + 0.05) { [weak self] in self?.close(why) }
            }
        }
    }

    func decide(approve: Bool) { perform(session.decide(approve: approve)) }

    func sendEncrypted(_ plain: Data) {
        guard let rec = session.seal(plain) else { return }
        write(rec)
    }

    private func write(_ body: Data) {
        var framed = Data([UInt8(body.count >> 8), UInt8(body.count & 0xFF)])
        framed.append(body)
        nw.send(content: framed, completion: .contentProcessed { _ in })
    }

    func close(_ why: String) {
        guard !closed else { return }
        closed = true
        NSLog("WristDeck: connection closed (\(why))")
        if pairingAsked && !pairedDone { server.pairingFailed() }
        watchdog?.cancel()
        nw.cancel()
        server.closed(self)
    }
}
