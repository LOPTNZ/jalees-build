import AppIntents

/// What Siri and the Shortcuts app show for Jalees without being set up: «كمّل قراءتي في جليس».
struct JaleesShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(intent: ContinueReading(), phrases: [
            "كمّل قراءتي في \(.applicationName)", "كمل قراءتي في \(.applicationName)", "كمّل القراءة في \(.applicationName)", "كمل القراءة في \(.applicationName)",
            "افتح روايتي في \(.applicationName)", "Continue reading in \(.applicationName)", "Keep reading in \(.applicationName)"
        ], shortTitle: "كمّل قراءتي", systemImageName: "book")
    }
}
