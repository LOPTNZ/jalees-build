import SwiftUI

/// The reader's panel on the iPad (ReaderViewController's iPad extension, design-2.5.md 5.3): «الفهرس» (the chapters
/// with their search) and «الدفتر» (the book's notebook) beside the page. The reader is the one place that looks like
/// Apple Books, so the panel is the system's dark sheet look, as the reader's sheets are.
struct ReaderPadPanel: View {
    @State var tab: String
    let hasNotebook: Bool
    let contents: AnyView
    let notebook: AnyView
    let picked: (String) -> Void

    var body: some View {
        VStack(spacing: 0) {
            if hasNotebook {
                Picker("", selection: Binding(get: { tab }, set: { v in tab = v; picked(v) })) {
                    Text("الفهرس").tag("contents")
                    Text("الدفتر").tag("notes")
                }
                .pickerStyle(.segmented)
                .labelsHidden()
                .padding(.horizontal, 14).padding(.top, 10).padding(.bottom, 6)
            }
            if hasNotebook && tab == "notes" { notebook } else { contents }
        }
        .background(Color(UIColor.systemBackground).ignoresSafeArea())
    }
}
