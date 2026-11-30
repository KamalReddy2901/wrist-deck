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
        VStack(alignment: .leading, spacing: 14) {
            header
            if let p = model.pending { pairingPrompt(p) }
            else if model.pairingUntil != nil { pairingWaiting }
            controls
            rule
            watchesList
            rule
            diagnostics
            rule
            footer
        }
        .padding(16)
        .frame(width: 310)
        .background(ZStack { Theme.bg; DotGrid() })
        .environment(\.colorScheme, .dark)
    }

    private var rule: some View { Rectangle().fill(Theme.line).frame(height: 1) }

    private var header: some View {
        HStack(spacing: 10) {
            GlyphRing(glyph: glyph, size: 18)
            VStack(alignment: .leading, spacing: 2) {
                Text("WRIST DECK").font(Theme.doto(20)).foregroundStyle(Theme.text)
                MonoLabel(model.watchName.map { "Connected · \($0)" } ?? (model.listening ? "Waiting for watch" : "Starting"),
                          color: model.watchName != nil ? Theme.text : Theme.dim)
            }
            Spacer()
        }
    }

    private func pairingPrompt(_ p: PendingPairing) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            MonoLabel("Pair \(p.watchName)?", color: Theme.text)
            Text(p.code.prefix(3) + " " + p.code.suffix(3))
                .font(Theme.doto(40)).foregroundStyle(Theme.text)
            Text("Allow only if the watch shows the same code.").font(Theme.body(11)).foregroundStyle(Theme.dim)
            HStack {
                Button("Deny") { model.decide(false) }.buttonStyle(PillButtonStyle())
                Spacer()
                Button("Allow") { model.decide(true) }.buttonStyle(PillButtonStyle(primary: true)).keyboardShortcut(.defaultAction)
            }
        }
        .padding(12)
        .background(RoundedRectangle(cornerRadius: 14).fill(Theme.surface))
        .overlay(RoundedRectangle(cornerRadius: 14).stroke(Theme.line, lineWidth: 1))
    }

    private var pairingWaiting: some View {
        HStack(spacing: 8) {
            GlyphRing(glyph: .busy, size: 12)
            Text("On the watch: Settings → Mac → pick this Mac").font(Theme.body(11)).foregroundStyle(Theme.text)
            Spacer()
            Button("Cancel") { model.cancelPairing() }.buttonStyle(PillButtonStyle())
        }
    }

    private var controls: some View {
        VStack(alignment: .leading, spacing: 10) {
            Toggle(isOn: $model.inputEnabled) { MonoLabel("Remote input", color: model.inputEnabled ? Theme.text : Theme.red) }
                .toggleStyle(PillToggleStyle())
            HStack(spacing: 8) {
                if model.accessibility {
                    MonoLabel("Accessibility allowed")
                } else {
                    Circle().fill(Theme.red).frame(width: 6, height: 6)
                    MonoLabel("Accessibility needed", color: Theme.red)
                    Spacer()
                    Button("Open") {
                        Injector.promptForTrust()
                        NSWorkspace.shared.open(URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_Accessibility")!)
                    }.buttonStyle(PillButtonStyle(primary: true))
                }
            }
            if let name = model.lastPaired { MonoLabel("Paired \(name)", color: Theme.text) }
        }
    }

    private var watchesList: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                MonoLabel("Paired watches")
                Spacer()
                Button("Pair new watch") { model.openPairing() }
                    .buttonStyle(PillButtonStyle(primary: true))
                    .disabled(model.pairingUntil != nil || model.pending != nil)
            }
            if model.watches.isEmpty {
                Text("None yet").font(Theme.body(11)).foregroundStyle(Theme.dim)
            }
            ForEach(model.watches, id: \.id) { w in
                HStack {
                    Text(w.name).font(Theme.body(12, medium: true)).foregroundStyle(Theme.text)
                    Spacer()
                    Button("Remove") { model.revoke(w) }.buttonStyle(PillButtonStyle())
                }
            }
        }
    }

    private var diagnostics: some View {
        VStack(alignment: .leading, spacing: 4) {
            MonoLabel("Receive → event posted")
            HStack(alignment: .firstTextBaseline, spacing: 14) {
                VStack(alignment: .leading, spacing: 0) {
                    Text(String(format: "%.2f", model.injectP50)).font(Theme.doto(26)).foregroundStyle(Theme.text)
                    MonoLabel("p50 ms", size: 9)
                }
                VStack(alignment: .leading, spacing: 0) {
                    Text(String(format: "%.2f", model.injectP95)).font(Theme.doto(26)).foregroundStyle(Theme.text)
                    MonoLabel("p95 ms", size: 9)
                }
                VStack(alignment: .leading, spacing: 0) {
                    Text("\(model.injectCount)").font(Theme.doto(26)).foregroundStyle(Theme.text)
                    MonoLabel("events", size: 9)
                }
            }
            MonoLabel("Port \(model.port.map { "\($0)" } ?? "–") · round trip shown on watch", size: 9)
        }
    }

    private var footer: some View {
        HStack(spacing: 8) {
            Toggle(isOn: Binding(get: { model.launchAtLogin }, set: { model.setLaunchAtLogin($0) })) { MonoLabel("Login") }
                .toggleStyle(PillToggleStyle())
                .frame(width: 92)
            Spacer()
            if model.watchName != nil {
                Button("Disconnect") { model.server.disconnectAll() }.buttonStyle(PillButtonStyle())
            }
            Button("Quit") { model.server.stop(); NSApp.terminate(nil) }.buttonStyle(PillButtonStyle())
        }
    }
}
