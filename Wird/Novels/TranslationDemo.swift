import Foundation

/// The simulator's checks have no key: with -JaleesFakeGemini the translation's questions are answered here, in the shape
/// Gemini answers them (every item, the title, terms, a note), a moment later. Never in the app on a phone.
enum FakeGemini {
    #if targetEnvironment(simulator)
    static let on = ProcessInfo.processInfo.arguments.contains("-JaleesFakeGemini")
    #else
    static let on = false
    #endif

    private static let lines = ["وقف سالم أمام الباب العتيق، وأصغى إلى الصمت الذي خلّفه المطر.", "قال العجوز: \"تأخرت الليلة، وقد كاد الفانوس ينطفئ\".", "لم يكن في الطريق ما يؤخره، غير أنه مشى على مهل كأن المكان ينتظره منذ زمن.",
                                "انتشر عبق الورق القديم في أرجاء المكتبة الأخيرة.", "رفع سالم الكتاب بيدين حذرتين، فإذا عنوانه مكتوب بخط يشبه خطه."]

    static func answer(_ user: String) async -> String {
        try? await Task.sleep(nanoseconds: 700_000_000)
        guard let a = user.range(of: "[{"), let d = String(user[a.lowerBound...]).data(using: .utf8),
              let items = (try? JSONSerialization.jsonObject(with: d)) as? [[String: Any]] else { return "{\"items\":[]}" }
        var o: [String: Any] = ["items": []]
        if user.contains("ترجم:") {
            o["items"] = items.map { x -> [String: Any] in ["i": x.int("i"), "t": lines[x.int("i") % lines.count]] }
            o["title"] = "الباب الذي لا يُفتح"
            o["terms"] = [["s": "Salem", "t": "سالم", "k": "person", "g": "m"], ["s": "The Last Library", "t": "المكتبة الأخيرة", "k": "place"]]
            o["note"] = "وصل سالم إلى المكتبة ليلًا."
        }
        return (try? JSONSerialization.data(withJSONObject: o)).flatMap { String(data: $0, encoding: .utf8) } ?? ""
    }
}
