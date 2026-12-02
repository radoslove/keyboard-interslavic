import Foundation
import MetricKit
import UIKit

/// The diagnostic log (owner 261202: "opcja przesłania logu diagnostycznego na
/// takiej samej zasadzie jak wysłanie gestów"): off by default; when on, the
/// APP writes what happens in it - launches, tabs, language changes, errors,
/// and the system's own crash and hang reports (MetricKit, delivered on a
/// later launch) - as JSON lines in its own folder. Never what is typed.
/// Nothing leaves the phone by itself: the file goes out only by the user's
/// mail, from ⚙. The keyboard extension writes nothing here.
enum Diag {
    private static let key = "diag_on"
    private static let cap = 400
    private static let queue = DispatchQueue(label: "diag")

    static var on: Bool {
        get { UserDefaults.standard.bool(forKey: key) }
        set {
            UserDefaults.standard.set(newValue, forKey: key)
            if newValue { start(); log("on", header) } else { clear() }
        }
    }

    private static var file: URL {
        let dir = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir.appendingPathComponent("diag.jsonl")
    }

    /// What every report needs first: which build, which phone, which languages.
    static var header: [String: Any] {
        var sys = utsname(); uname(&sys)
        let model = withUnsafeBytes(of: &sys.machine) { String(decoding: $0.prefix(while: { $0 != 0 }), as: UTF8.self) }
        let info = Bundle.main.infoDictionary ?? [:]
        return [
            "version": info["CFBundleShortVersionString"] as? String ?? "?",
            "build": info["CFBundleVersion"] as? String ?? "?",
            "device": model, "system": UIDevice.current.systemVersion,
            "ui": Ui.current, "typing": Shared.store.string(forKey: "language") ?? "",
        ]
    }

    static func log(_ event: String, _ info: [String: Any] = [:]) {
        guard on else { return }
        var row = info
        row["t"] = ISO8601DateFormatter().string(from: Date())
        row["e"] = event
        guard JSONSerialization.isValidJSONObject(row),
              let data = try? JSONSerialization.data(withJSONObject: row, options: [.sortedKeys]) else { return }
        queue.sync {
            var all = (try? String(contentsOf: file, encoding: .utf8))?.split(separator: "\n").map(String.init) ?? []
            all.append(String(decoding: data, as: UTF8.self))
            if all.count > cap { all.removeFirst(all.count - cap) }
            try? (all.joined(separator: "\n") + "\n").write(to: file, atomically: true, encoding: .utf8)
        }
    }

    static func lines() -> [Any] {
        queue.sync {
            ((try? String(contentsOf: file, encoding: .utf8)) ?? "").split(separator: "\n")
                .compactMap { try? JSONSerialization.jsonObject(with: Data($0.utf8)) }
        }
    }

    static func clear() { queue.sync { try? FileManager.default.removeItem(at: file) } }

    // MARK: launch

    private static var started = false
    private static let reports = Reports()

    /// At launch, and when the switch goes on: the launch line, the system's
    /// reports, and the last words of an Objective-C exception.
    static func start() {
        guard on, !started else { return }
        started = true
        MXMetricManager.shared.add(reports)
        NSSetUncaughtExceptionHandler { e in
            Diag.log("exception", ["name": e.name.rawValue, "reason": e.reason ?? "",
                                   "stack": Array(e.callStackSymbols.prefix(12))])
        }
        log("launch", header)
    }

    /// Crash, hang and disk-write reports the system collected since the last
    /// launch. A Swift trap cannot write its own line, so this is the only way
    /// a crash reaches the log.
    private final class Reports: NSObject, MXMetricManagerSubscriber {
        func didReceive(_ payloads: [MXMetricPayload]) {}
        func didReceive(_ payloads: [MXDiagnosticPayload]) {
            for p in payloads {
                let json = (try? JSONSerialization.jsonObject(with: p.jsonRepresentation())) ?? [:]
                Diag.log("system_report", ["report": json])
            }
        }
    }
}
