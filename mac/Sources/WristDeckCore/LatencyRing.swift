import Foundation

/// Fixed ring of recent samples (microseconds). Record is O(1); percentiles on demand.
public final class LatencyRing {
    private var samples: [UInt32]
    private var next = 0
    private var size = 0
    public private(set) var total: UInt64 = 0
    private let lock = NSLock()

    public init(capacity: Int = 512) { samples = [UInt32](repeating: 0, count: capacity) }

    public func record(_ micros: UInt32) {
        lock.lock(); defer { lock.unlock() }
        samples[next] = micros
        next = (next + 1) % samples.count
        if size < samples.count { size += 1 }
        total += 1
    }

    public func percentile(_ p: Double) -> UInt32 {
        lock.lock(); defer { lock.unlock() }
        guard size > 0 else { return 0 }
        let sorted = samples.prefix(size).sorted()
        return sorted[Int(Double(size - 1) * p)]
    }
}
