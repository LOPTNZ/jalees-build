import AppIntents
import Foundation

/// The door from outside into what he reads (2.7): Siri, the iPhone's Action button and the Control Centre open the last
/// thing he was reading, at his place. The intent runs in the app (it opens it); the app says here how a link is opened, and
/// takes one left before it was up.
enum ReadingDoor {
    static var open: ((URL) -> Void)? {
        didSet { if let u = waiting, let o = open { waiting = nil; o(u) } }
    }
    private static var waiting: URL?
    static func go(_ s: String) {
        guard let u = URL(string: s) else { return }
        if let o = open { o(u) } else { waiting = u }
    }
}

struct ContinueReading: AppIntent {
    static var title: LocalizedStringResource = "كمّل قراءتي"
    static var description = IntentDescription("يفتح آخر رواية أو كتاب كنت تقرأه، على مكانك.")
    static var openAppWhenRun = true

    @MainActor
    func perform() async throws -> some IntentResult {
        ReadingDoor.go("wird://continue")
        return .result()
    }
}
