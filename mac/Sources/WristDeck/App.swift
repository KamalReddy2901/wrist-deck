import AppKit
import ServiceManagement
import SwiftUI
import WristDeckCore

@main
struct WristDeckApp: App {
    @StateObject private var model = AppModel()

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

private let accent = Color(red: 1.0, green: 0.353, blue: 0.122)

struct MenuContent: View {
    @ObservedObject var model: AppModel

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            header
            Divider()
            if let p = model.pending { pairingPrompt(p) }
            else if model.pairingUntil != nil { pairingWaiting }
            controls
            Divider()
            watchesList
            Divider()
            diagnostics
            Divider()
            footer
        }
        .padding(14)
        .frame(width: 300)
    }

    private var header: some View {
        HStack(spacing: 8) {
            Circle().fill(model.watchName != nil ? accent : Color.secondary.opacity(0.4)).frame(width: 9, height: 9)
            VStack(alignment: .leading, spacing: 1) {
                Text("Wrist Deck").font(.headline)
                Text(model.watchName.map { "Connected · \($0)" } ?? (model.listening ? "Waiting for watch" : "Starting…"))
                    .font(.caption).foregroundStyle(.secondary)
            }
            Spacer()
        }
    }

    private func pairingPrompt(_ p: PendingPairing) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("Pair \(p.watchName)?").font(.subheadline.weight(.semibold))
            Text(p.code.prefix(3) + " " + p.code.suffix(3))
                .font(.system(size: 30, weight: .bold, design: .monospaced))
            Text("Allow only if the watch shows the same code.").font(.caption).foregroundStyle(.secondary)
            HStack {
                Button("Deny") { model.decide(false) }
                Spacer()
                Button("Allow") { model.decide(true) }.keyboardShortcut(.defaultAction)
            }
        }
        .padding(10)
        .background(RoundedRectangle(cornerRadius: 10).fill(Color.secondary.opacity(0.12)))
    }

    private var pairingWaiting: some View {
        HStack {
            ProgressView().controlSize(.small)
            Text("On the watch: Settings → Mac → pick this Mac").font(.caption)
            Spacer()
            Button("Cancel") { model.cancelPairing() }.controlSize(.small)
        }
    }

    private var controls: some View {
        VStack(alignment: .leading, spacing: 8) {
            Toggle("Remote input", isOn: $model.inputEnabled)
                .toggleStyle(.switch).tint(accent)
            HStack {
                Image(systemName: model.accessibility ? "checkmark.circle.fill" : "exclamationmark.triangle.fill")
                    .foregroundStyle(model.accessibility ? accent : Color.yellow)
                Text(model.accessibility ? "Accessibility allowed" : "Accessibility needed to send keys")
                    .font(.caption)
                Spacer()
                if !model.accessibility {
                    Button("Open…") {
                        Injector.promptForTrust()
                        NSWorkspace.shared.open(URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_Accessibility")!)
                    }.controlSize(.small)
                }
            }
            if let name = model.lastPaired { Text("Paired \(name)").font(.caption).foregroundStyle(accent) }
        }
    }

    private var watchesList: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text("Paired watches").font(.caption.weight(.semibold)).foregroundStyle(.secondary)
                Spacer()
                Button("Pair New Watch…") { model.openPairing() }.controlSize(.small)
                    .disabled(model.pairingUntil != nil || model.pending != nil)
            }
            if model.watches.isEmpty {
                Text("None yet").font(.caption).foregroundStyle(.secondary)
            }
            ForEach(model.watches, id: \.id) { w in
                HStack {
                    Text(w.name).font(.caption)
                    Spacer()
                    Button("Remove") { model.revoke(w) }.controlSize(.small)
                }
            }
        }
    }

    private var diagnostics: some View {
        VStack(alignment: .leading, spacing: 3) {
            Text("Diagnostics").font(.caption.weight(.semibold)).foregroundStyle(.secondary)
            Text(String(format: "Receive → event posted: p50 %.2f ms · p95 %.2f ms", model.injectP50, model.injectP95))
                .font(.caption.monospacedDigit())
            Text("\(model.injectCount) events · port \(model.port.map { "\($0)" } ?? "–")")
                .font(.caption.monospacedDigit()).foregroundStyle(.secondary)
            Text("Network round trip is shown on the watch (Settings → Diagnostics).")
                .font(.caption2).foregroundStyle(.secondary)
        }
    }

    private var footer: some View {
        HStack {
            Toggle("Launch at login", isOn: Binding(get: { model.launchAtLogin }, set: { model.setLaunchAtLogin($0) }))
                .toggleStyle(.checkbox).font(.caption)
            Spacer()
            if model.watchName != nil {
                Button("Disconnect") { model.server.disconnectAll() }.controlSize(.small)
            }
            Button("Quit") { model.server.stop(); NSApp.terminate(nil) }.controlSize(.small)
        }
    }
}
