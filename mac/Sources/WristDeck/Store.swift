import Foundation
import Security
import WristDeckCore

/// Paired watches live in the login Keychain (one generic-password item per watch, so each
/// long-term key is protected by the Keychain, not a plist). The Mac's own id is not secret.
final class WatchStore {
    private let service = "app.wristdeck.paired-watch"
    private var cache: [Data: PairedWatch] = [:]
    private let lock = NSLock()

    init() { loadAll() }

    var macId: Data {
        if let s = UserDefaults.standard.string(forKey: "macId"), let d = Data(hex: s), d.count == 16 { return d }
        let d = WDCrypto.randomBytes(16)
        UserDefaults.standard.set(d.hex, forKey: "macId")
        return d
    }

    var all: [PairedWatch] {
        lock.lock(); defer { lock.unlock() }
        return cache.values.sorted { $0.pairedAt < $1.pairedAt }
    }

    func lookup(_ id: Data) -> PairedWatch? {
        lock.lock(); defer { lock.unlock() }
        return cache[id]
    }

    func save(_ w: PairedWatch) {
        guard let data = try? JSONEncoder().encode(w) else { return }
        let query: [String: Any] = [kSecClass as String: kSecClassGenericPassword,
                                    kSecAttrService as String: service,
                                    kSecAttrAccount as String: w.id.hex]
        SecItemDelete(query as CFDictionary)
        var add = query
        add[kSecValueData as String] = data
        add[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        add[kSecAttrLabel as String] = "Wrist Deck – \(w.name)"
        SecItemAdd(add as CFDictionary, nil)
        lock.lock(); cache[w.id] = w; lock.unlock()
    }

    func remove(_ id: Data) {
        let query: [String: Any] = [kSecClass as String: kSecClassGenericPassword,
                                    kSecAttrService as String: service,
                                    kSecAttrAccount as String: id.hex]
        SecItemDelete(query as CFDictionary)
        lock.lock(); cache[id] = nil; lock.unlock()
    }

    private func loadAll() {
        let query: [String: Any] = [kSecClass as String: kSecClassGenericPassword,
                                    kSecAttrService as String: service,
                                    kSecMatchLimit as String: kSecMatchLimitAll,
                                    kSecReturnData as String: true]
        var out: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &out) == errSecSuccess, let items = out as? [Data] else { return }
        for d in items { if let w = try? JSONDecoder().decode(PairedWatch.self, from: d) { cache[w.id] = w } }
    }
}
