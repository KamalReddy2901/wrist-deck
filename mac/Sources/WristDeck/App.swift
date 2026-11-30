import AppKit
import ServiceManagement
import SwiftUI
import WristDeckCore

@main
struct WristDeckApp: App {
    @StateObject private var model = AppModel()

    init() { Theme.registerFonts() }

    var body: some Scene {
        MenuBarExtra {
            MenuContent(model: model)
        } label: {
            Image(systemName: model.watchName != nil ? "applewatch.radiowaves.left.and.right" : "applewatch")
        }
        .menuBarExtraStyle(.window)
    }
}

struct PendingPairing: Equatable {
    let code: String
    let watchName: String
    let connection: ObjectIdentifier
}

@MainActor
final class AppModel: ObservableObject, ServerDelegate {
    @Published var listening = false
    @Published var port: UInt16?
    @Published var watchName: String?
    @Published var accessibility = Injector.isTrusted
    @Published var inputEnabled = true { didSet { server.inputEnabled = inputEnabled } }
    @Published var pairingUntil: Date?
    @Published var pending: PendingPairing?
    @Published var lastPaired: String?
    @Published var watches: [PairedWatch] = []
    @Published var injectP50 = 0.0
    @Published var injectP95 = 0.0
    @Published var injectCount: UInt64 = 0
    @Published var launchAtLogin = SMAppService.mainApp.status == .enabled

    let store = WatchStore()
    let server: Server
    private var timer: Timer?

    init() {
        server = Server(store: store)
        server.delegate = self
        watches = store.all
        server.start()
        timer = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in
            Task { @MainActor in self?.tick() }
        }
        let ws = NSWorkspace.shared.notificationCenter
        ws.addObserver(forName: NSWorkspace.willSleepNotification, object: nil, queue: .main) { [weak self] _ in
            Task { @MainActor in self?.server.disconnectAll() }
        }
        let srv = server
        NotificationCenter.default.addObserver(forName: NSApplication.willTerminateNotification, object: nil, queue: .main) { _ in
            srv.stop() // releases any held key or button before the process exits
        }
        if !Injector.isTrusted { Injector.promptForTrust() }
    }

    private func tick() {
        let trusted = Injector.isTrusted
        if trusted != accessibility { accessibility = trusted; server.pushStatus() }
        if let until = pairingUntil, until < Date() { pairingUntil = nil }
        injectP50 = Double(server.injectStats.percentile(0.5)) / 1000
        injectP95 = Double(server.injectStats.percentile(0.95)) / 1000
        injectCount = server.injectStats.total
    }

    // MARK: Actions

    func openPairing() {
        let until = Date().addingTimeInterval(120)
        server.pairingUntil = until
        pairingUntil = until
        lastPaired = nil
    }

    func cancelPairing() {
        server.pairingUntil = .distantPast
        pairingUntil = nil
        if let p = pending { server.decide(p.connection, approve: false) }
        pending = nil
    }

    func decide(_ approve: Bool) {
        guard let p = pending else { return }
        server.decide(p.connection, approve: approve)
        pending = nil
        if !approve { cancelPairing() }
    }

    func revoke(_ w: PairedWatch) {
        server.revoke(w.id)
        watches = store.all
    }

    func setLaunchAtLogin(_ on: Bool) {
        do {
            if on { try SMAppService.mainApp.register() } else { try SMAppService.mainApp.unregister() }
        } catch { NSLog("WristDeck: login item \(error)") }
        launchAtLogin = SMAppService.mainApp.status == .enabled
    }

    // MARK: ServerDelegate (main queue)

    nonisolated func serverStateChanged(listening: Bool, port: UInt16?) {
        Task { @MainActor in self.listening = listening; self.port = port }
    }
    nonisolated func sessionChanged(watchName: String?) {
        Task { @MainActor in self.watchName = watchName }
    }
    nonisolated func pairingRequest(code: String, watchName: String, connection: ObjectIdentifier) {
        Task { @MainActor in
            self.pending = PendingPairing(code: code, watchName: watchName, connection: connection)
            NSApp.activate(ignoringOtherApps: true)
        }
    }
    nonisolated func pairingFinished(_ watch: PairedWatch?) {
        Task { @MainActor in
            self.pending = nil
            if let watch {
                self.lastPaired = watch.name
                self.pairingUntil = nil
                self.server.pairingUntil = .distantPast
            }
            self.watches = self.store.all
        }
    }
}

// MARK: - Menu UI

struct MenuContent: View {
    @ObservedObject var model: AppModel

    private var glyph: Glyph {
        if !model.accessibility || !model.inputEnabled || !model.listening { return .attention }
        return model.watchName != nil ? .ready : .busy
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 18) {
            header
            if let p = model.pending { pairingPrompt(p) }
            else if model.pairingUntil != nil { pairingWaiting }
            controls
            watchesList
            diagnostics
            footer
        }
        .padding(16)
        .frame(width: 310)
        .background(Theme.bg)
        .environment(\.colorScheme, .dark)
    }

    private var header: some View {
        HStack(spacing: 10) {
            StatusDot(glyph: glyph, size: 8)
            VStack(alignment: .leading, spacing: 2) {
                TitleText("Wrist Deck")
                Text(model.watchName.map { "Connected to \($0)" } ?? (model.listening ? "Waiting for watch or phone" : "Starting"))
                    .font(Theme.body(12)).foregroundStyle(model.watchName != nil ? Theme.text : Theme.dim)
            }
            Spacer()
        }
    }

    // The pairing code is the one Doto hero numeral while it is on screen.
    private func pairingPrompt(_ p: PendingPairing) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Kicker("Pairing code")
            Text(p.code.prefix(3) + " " + p.code.suffix(3))
                .font(Theme.doto(40)).foregroundStyle(Theme.text)
            Text("Allow \(p.watchName) only if it shows the same code.")
                .font(Theme.body(12)).foregroundStyle(Theme.dim)
            HStack {
                Button("Deny") { model.decide(false) }.buttonStyle(PillButtonStyle())
                Spacer()
                Button("Allow") { model.decide(true) }.buttonStyle(PillButtonStyle(primary: true)).keyboardShortcut(.defaultAction)
            }
        }
        .card()
    }

    private var pairingWaiting: some View {
        HStack(spacing: 10) {
            StatusDot(glyph: .busy, size: 8)
            Text("On your watch or phone, open Settings, then Mac, and pick this Mac.")
                .font(Theme.body(12)).foregroundStyle(Theme.text)
                .fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: 4)
            Button("Cancel") { model.cancelPairing() }.buttonStyle(PillButtonStyle())
        }
        .card()
    }

    private var controls: some View {
        VStack(alignment: .leading, spacing: 10) {
            Toggle(isOn: $model.inputEnabled) {
                Text(model.inputEnabled ? "Remote input" : "Remote input is off")
                    .font(Theme.body(13, weight: .medium)).foregroundStyle(model.inputEnabled ? Theme.text : Theme.red)
            }
            .toggleStyle(PillToggleStyle())
            HStack(spacing: 8) {
                if model.accessibility {
                    Text("Accessibility allowed").font(Theme.body(12)).foregroundStyle(Theme.dim)
                } else {
                    Text("Accessibility needed").font(Theme.body(13, weight: .medium)).foregroundStyle(Theme.red)
                    Spacer()
                    Button("Open settings") {
                        Injector.promptForTrust()
                        NSWorkspace.shared.open(URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_Accessibility")!)
                    }.buttonStyle(PillButtonStyle(primary: true))
                }
            }
            if let name = model.lastPaired {
                Text("Paired with \(name)").font(Theme.body(12)).foregroundStyle(Theme.text)
            }
        }
    }

    private var watchesList: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Kicker("Paired devices")
                Spacer()
                Button("Pair new device") { model.openPairing() }
                    .buttonStyle(PillButtonStyle(primary: true))
                    .disabled(model.pairingUntil != nil || model.pending != nil)
            }
            if model.watches.isEmpty {
                Text("None yet").font(Theme.body(12)).foregroundStyle(Theme.dim)
            }
            ForEach(model.watches, id: \.id) { w in
                HStack {
                    Text(w.name).font(Theme.body(13, weight: .medium)).foregroundStyle(Theme.text)
                    Spacer()
                    Button("Remove") { model.revoke(w) }.buttonStyle(PillButtonStyle())
                }
            }
        }
    }

    private func stat(_ value: String, _ unit: String, hero: Bool = false) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(value).font(hero ? Theme.doto(30) : Theme.mono(20)).foregroundStyle(Theme.text)
            Kicker(unit, size: 9)
        }
    }

    // p50 is the hero numeral unless the pairing code already holds that role.
    private var diagnostics: some View {
        VStack(alignment: .leading, spacing: 8) {
            Kicker("Receive to event posted")
            HStack(alignment: .lastTextBaseline, spacing: 18) {
                stat(String(format: "%.2f", model.injectP50), "p50 ms", hero: model.pending == nil)
                stat(String(format: "%.2f", model.injectP95), "p95 ms")
                stat("\(model.injectCount)", "events")
            }
            Text("Port \(model.port.map { "\($0)" } ?? "–"). Round trip is shown on the watch or phone.")
                .font(Theme.body(11)).foregroundStyle(Theme.dim)
        }
        .card()
    }

    private var footer: some View {
        HStack(spacing: 8) {
            Toggle(isOn: Binding(get: { model.launchAtLogin }, set: { model.setLaunchAtLogin($0) })) {
                Text("Open at login").font(Theme.body(12)).foregroundStyle(Theme.dim)
            }
            .toggleStyle(PillToggleStyle())
            .frame(width: 136)
            Spacer()
            if model.watchName != nil {
                Button("Disconnect") { model.server.disconnectAll() }.buttonStyle(PillButtonStyle())
            }
            Button("Quit") { model.server.stop(); NSApp.terminate(nil) }.buttonStyle(PillButtonStyle())
        }
    }
}
