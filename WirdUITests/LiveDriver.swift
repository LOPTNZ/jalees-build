import XCTest
import Network

/// The live session's finger (tools/live): one endless test that listens on 127.0.0.1:7788 and does what it is asked to
/// the app, in order: taps, holds, drags at a chosen speed, typing, pictures, the list of what is on the screen. It runs
/// only when asked for (LIVE=1); in a normal build it ends at once.
final class LiveDriver: XCTestCase {
    private var app: XCUIApplication!

    func testLive() throws {
        guard ProcessInfo.processInfo.environment["LIVE"] == "1" else { throw XCTSkip("only in a live session") }
        continueAfterFailure = true
        executionTimeAllowance = 21_000
        app = XCUIApplication()
        let port = try NWListener(using: .tcp, on: 7788)
        let asked = NSCondition()
        var waiting: [(NWConnection, [[String: Any]])] = []
        port.newConnectionHandler = { c in
            c.start(queue: .global())
            Self.read(c, Data()) { body in
                let list = (try? JSONSerialization.jsonObject(with: body)) as? [[String: Any]] ?? []
                asked.lock(); waiting.append((c, list)); asked.unlock()
            }
        }
        port.start(queue: .global())
        while true {
            asked.lock()
            let next = waiting.isEmpty ? nil : waiting.removeFirst()
            asked.unlock()
            guard let (c, list) = next else { RunLoop.current.run(until: Date().addingTimeInterval(0.05)); continue }
            var out: [Any] = []
            for step in list { out.append(act(step)) }
            let body = (try? JSONSerialization.data(withJSONObject: out, options: [.sortedKeys, .withoutEscapingSlashes])) ?? Data("[]".utf8)
            c.send(content: Data("HTTP/1.1 200 OK\r\nContent-Length: \(body.count)\r\nConnection: close\r\n\r\n".utf8) + body,
                   completion: .contentProcessed { _ in c.cancel() })
        }
    }

    private static func read(_ c: NWConnection, _ so: Data, _ done: @escaping (Data) -> Void) {
        c.receive(minimumIncompleteLength: 1, maximumLength: 1 << 20) { d, _, end, err in
            var all = so
            if let d = d { all.append(d) }
            if let r = all.range(of: Data("\r\n\r\n".utf8)) {
                let head = String(decoding: all[..<r.lowerBound], as: UTF8.self).lowercased()
                let n = head.components(separatedBy: "content-length:").dropFirst().first
                    .flatMap { Int($0.prefix { $0 != "\r" && $0 != "\n" }.trimmingCharacters(in: .whitespaces)) } ?? 0
                if all.count - r.upperBound >= n { done(all[r.upperBound...]); return }
                if head.contains("expect: 100-continue"), so.isEmpty { c.send(content: Data("HTTP/1.1 100 Continue\r\n\r\n".utf8), completion: .contentProcessed { _ in }) }
            }
            if end || err != nil { c.cancel(); return }
            read(c, all, done)
        }
    }

    private func at(_ v: Any?) -> XCUICoordinate {
        let p = (v as? [Double]) ?? [0, 0]
        return app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: p[0], dy: p.count > 1 ? p[1] : 0))
    }

    /// The first thing on the screen with this name (its label or identifier; «name*» for one that starts with it).
    private func find(_ name: String) -> XCUIElement? {
        let f = name.hasSuffix("*") ? NSPredicate(format: "label BEGINSWITH %@", String(name.dropLast()))
                                    : NSPredicate(format: "label == %@ OR identifier == %@", name, name)
        let q = app.descendants(matching: .any).matching(f)
        for i in 0..<min(q.count, 12) {
            let e = q.element(boundBy: i), r = e.frame
            if !r.isEmpty, r.midX.isFinite, app.frame.contains(CGPoint(x: r.midX, y: r.midY)) { return e }
        }
        return nil
    }

    private func act(_ s: [String: Any]) -> [String: Any] {
        let t0 = Date()
        var r: [String: Any] = ["do": (s["do"] as? String) ?? ""]
        switch r["do"] as? String ?? "" {
        case "launch":
            app = XCUIApplication()
            app.launchArguments = ["-AppleLanguages", "(ar)", "-AppleLocale", "ar_SA"] + ((s["args"] as? [String]) ?? [])
            app.launch()
        case "attach":
            app.activate()
        case "tap":
            if let n = s["name"] as? String {
                guard let e = find(n) else { r["error"] = "not on the screen: " + n; break }
                let f = e.frame
                r["at"] = [Double(f.midX), Double(f.midY)]
                app.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: f.midX, dy: f.midY)).tap()
            } else { at(s["at"]).tap() }
        case "double": at(s["at"]).doubleTap()
        case "hold": at(s["at"]).press(forDuration: (s["for"] as? Double) ?? 0.8)
        case "drag":
            // speed in points a second (a slow read ≈ 300, a flick ≈ 2500); hold: how long the finger rests before and after
            at(s["from"]).press(forDuration: (s["hold"] as? Double) ?? 0.02, thenDragTo: at(s["to"]),
                                withVelocity: XCUIGestureVelocity(CGFloat((s["speed"] as? Double) ?? 900)), thenHoldForDuration: (s["rest"] as? Double) ?? 0)
        case "pinch": app.pinch(withScale: CGFloat((s["scale"] as? Double) ?? 0.5), velocity: CGFloat((s["speed"] as? Double) ?? -1))
        case "type":
            // (typing with no field open ends the test, and the finger with it)
            guard app.descendants(matching: .any).matching(NSPredicate(format: "hasKeyboardFocus == true")).firstMatch.waitForExistence(timeout: 3) else { r["error"] = "no field is open"; break }
            app.typeText((s["text"] as? String) ?? "")
        case "turn": XCUIDevice.shared.orientation = (s["to"] as? String) == "side" ? .landscapeLeft : .portrait
        case "home": XCUIDevice.shared.press(.home)
        case "wait": Thread.sleep(forTimeInterval: (s["for"] as? Double) ?? 0.5)
        case "shot":
            let p = (s["to"] as? String) ?? "/tmp/live.png"
            try? XCUIScreen.main.screenshot().pngRepresentation.write(to: URL(fileURLWithPath: p))
            r["to"] = p
        case "tree":
            // what a finger could reach, top to bottom: kind, name, value, frame
            var out: [String] = []
            func walk(_ n: XCUIElementSnapshot) {
                let f = n.frame, name = n.label.isEmpty ? n.identifier : n.label
                if !name.isEmpty || (n.value as? String)?.isEmpty == false, f.intersects(app.frame), !f.isEmpty {
                    let kind = [.button: "button", .staticText: "text", .image: "image", .textField: "field", .textView: "editor", .cell: "cell", .switch: "switch",
                                .slider: "slider", .searchField: "search", .link: "link", .navigationBar: "bar", .tab: "tab"][n.elementType] ?? "·"
                    let v = (n.value as? String).map { $0 == name || $0.isEmpty ? "" : " = " + $0.prefix(60) } ?? ""
                    out.append("\(kind) «\(name.prefix(90))»\(v) \(Int(f.minX)),\(Int(f.minY)) \(Int(f.width))×\(Int(f.height))\(n.isEnabled ? "" : " off")\(n.isSelected ? " on" : "")")
                }
                n.children.forEach(walk)
            }
            if let snap = try? app.snapshot() { walk(snap) }
            r["tree"] = out
        case "state": r["state"] = app.state == .runningForeground ? "front" : "\(app.state.rawValue)"
        default: r["error"] = "unknown"
        }
        r["ms"] = Int(Date().timeIntervalSince(t0) * 1000)
        return r
    }
}
