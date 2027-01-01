import Foundation

/// A Double as an Int that can't trap: rounded, not-a-number as 0, and kept within ±1e9 (an absurd typed or saved number
/// shows as 1,000,000,000 instead of crashing the app).
func safeInt(_ x: Double) -> Int {
    guard x.isFinite else { return x.isNaN ? 0 : (x > 0 ? 1_000_000_000 : -1_000_000_000) }
    return Int(min(1e9, max(-1e9, x)).rounded())
}

// The web app's derived values and words (01-core.js, 02-library.js), the same rules in Swift.

enum Unit: String {
    case page, chapter, min
    /// 2.5.1: a book counted by its sections (an EPUB whose parts are not chapters), chosen on its edit page
    case section
    var abbr: String { (Lang.english ? ["page": "p", "chapter": "ch", "min": "", "section": "sec"] : ["page": "ص", "chapter": "الفصل", "min": "", "section": "القسم"])[rawValue]! }
    var name: String { (Lang.english ? ["page": "page", "chapter": "chapter", "min": "minute", "section": "section"] : ["page": "الصفحة", "chapter": "الفصل", "min": "الدقيقة", "section": "القسم"])[rawValue]! }
    var pl: String { (Lang.english ? ["page": "pages", "chapter": "chapters", "min": "minutes", "section": "sections"] : ["page": "صفحة", "chapter": "فصل", "min": "دقيقة", "section": "قسم"])[rawValue]! }
    var plu: String { (Lang.english ? ["page": "pages", "chapter": "chapters", "min": "time", "section": "sections"] : ["page": "الصفحات", "chapter": "الفصول", "min": "الوقت", "section": "الأقسام"])[rawValue]! }
    /// counted like chapters (a number of parts, not pages or time)
    var parts: Bool { self == .chapter || self == .section }
    var time: Bool { self == .min }
    /// plural forms for cnt: one, two, 3–10, 11+
    var forms: [String] {
        switch self {
        case .page: return ["صفحة واحدة", "صفحتان", "صفحات", "صفحة"]
        case .chapter: return ["فصل واحد", "فصلان", "فصول", "فصلًا"]
        case .section: return ["قسم واحد", "قسمان", "أقسام", "قسمًا"]
        case .min: return ["دقيقة واحدة", "دقيقتان", "دقائق", "دقيقة"]
        }
    }
}

/// The words that change between reading and listening.
struct Verbs {
    let doing, now, start, cont, again, time, sess, act: String
    static var read: Verbs { Lang.english ? readEn : readAr }
    static var listen: Verbs { Lang.english ? listenEn : listenAr }
    static let readEn = Verbs(doing: "reading", now: "Reading now", start: "Start reading", cont: "Continue reading", again: "Start a new read",
                              time: "Reading time", sess: "Reading session", act: "reading")
    static let listenEn = Verbs(doing: "listening", now: "Listening now", start: "Start listening", cont: "Continue listening", again: "Start a new listen",
                                time: "Listening time", sess: "Listening session", act: "listening")
    static let readAr = Verbs(doing: "تقرأ", now: "تقرأ الآن", start: "ابدأ القراءة", cont: "تابع القراءة", again: "ابدأ قراءة جديدة",
                            time: "وقت القراءة", sess: "جلسة قراءة", act: "القراءة")
    static let listenAr = Verbs(doing: "تستمع", now: "تستمع الآن", start: "ابدأ الاستماع", cont: "تابع الاستماع", again: "ابدأ استماعًا جديدًا",
                              time: "وقت الاستماع", sess: "جلسة استماع", act: "الاستماع")
}

enum Words {
    /// «قبل ساعتين», in the app's language and with Western digits (ms)
    static func ago(_ ms: Double) -> String {
        let f = RelativeDateTimeFormatter()
        f.locale = Locale(identifier: Lang.english ? "en" : "ar-u-nu-latn")
        f.unitsStyle = .short
        return f.localizedString(for: Millis.date(ms), relativeTo: Date())
    }

    /// A percentage, the same everywhere: «30%», kept as one piece inside Arabic words (alone it read «30%», after Arabic
    /// words «%30», and the PDF and the reader wrote «30٪»: QA 2.5 #2)
    static func pct(_ fraction: Double) -> String { pctOf(Int((fraction * 100).rounded())) }
    static func pctOf(_ n: Int) -> String { Lang.english ? "\(n)%" : "\u{2066}\(n)%\u{2069}" }
    static let months = ["يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو", "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر"]
    static let ordinals = ["الأولى", "الثانية", "الثالثة", "الرابعة", "الخامسة", "السادسة", "السابعة", "الثامنة", "التاسعة", "العاشرة"]
    static let books = ["كتاب واحد", "كتابان", "كتب", "كتابًا"]
    /// The app's everyday Arabic counts as people say it: 3 to 10 take the plural («6 فصول», «8 روايات»), 11 and over the
    /// «فصلًا» («40 فصلًا») (QA 2.6: «8 فصل محفوظ» on the downloads).
    static func few(_ n: Int) -> Bool { let m = abs(n) % 100; return m >= 3 && m <= 10 }
    static func fasl(_ n: Int) -> String { few(n) ? "فصول" : abs(n) % 100 > 10 ? "فصلًا" : "فصل" }
    /// «1090 Chapters» in a site's own line → «1090 فصلًا»
    static func chapters(in s: String) -> String {
        var t = s
        while let r = t.range(of: #"[0-9][0-9,]*\s+chapters?"#, options: [.regularExpression, .caseInsensitive]) {
            let n = t[r].prefix { $0.isNumber || $0 == "," }
            t.replaceSubrange(r, with: n + " " + fasl(Int(n.filter(\.isNumber)) ?? 0))
        }
        return t
    }
    /// «فصل محفوظ» the same way
    static func kept(_ n: Int) -> String { few(n) ? "فصول محفوظة" : abs(n) % 100 > 10 ? "فصلًا محفوظًا" : "فصل محفوظ" }
    static func riwaya(_ n: Int) -> String { few(n) ? "روايات" : "رواية" }
    static let days = ["يوم واحد", "يومان", "أيام", "يومًا"]
    static let times = ["مرة واحدة", "مرتين", "مرات", "مرة"]
    static let minutes = ["دقيقة واحدة", "دقيقتان", "دقائق", "دقيقة"]
    static let hours = ["ساعة", "ساعتان", "ساعات", "ساعة"]
    static let novels = ["رواية واحدة", "روايتان", "روايات", "رواية"]
    /// «8 دقائق», «12 دقيقة», «3 صفحات»: a whole number with its word as people count (a fixed «8 دقيقة» was in 20 places)
    static func cnt(_ n: Int, _ f: [String]) -> String { cnt(Double(n), f) }
    /// «ساعتان و10 دقائق»
    static func long(_ minutes: Int) -> String {
        let h = minutes / 60, r = minutes % 60
        if h == 0 { return cnt(minutes, Self.minutes) }
        return cnt(h, hours) + (r == 0 ? "" : (Lang.english ? " " : " و") + cnt(r, Self.minutes))
    }
    static let sessions = ["جلسة واحدة", "جلستان", "جلسات", "جلسة"]
    static let vols = ["مجلد واحد", "مجلدان", "مجلدات", "مجلدًا"]

    static let monthsEn = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"]
    static let ordinalsEn = ["first", "second", "third", "fourth", "fifth", "sixth", "seventh", "eighth", "ninth", "tenth"]

    static func ord(_ n: Int) -> String {
        if Lang.english { return n >= 1 && n <= 10 ? ordinalsEn[n - 1] : "number \(n)" }
        return n >= 1 && n <= 10 ? ordinals[n - 1] : "رقم \(n)"
    }

    /// The English nouns for the Arabic counting forms (by their 11+ form).
    static let nounsEn: [String: (String, String)] = [
        "جلسة": ("session", "sessions"), "دقيقة": ("minute", "minutes"), "صفحة": ("page", "pages"),
        "فصلًا ما قرأته": ("unread chapter", "unread chapters"), "فصلًا": ("chapter", "chapters"), "كتابًا": ("book", "books"),
        "كلمة": ("word", "words"), "مجلدًا": ("volume", "volumes"), "مرة": ("time", "times"), "نتيجة": ("result", "results"),
        "يومًا": ("day", "days"), "ساعة": ("hour", "hours"), "رواية": ("novel", "novels"), "سطرًا": ("line", "lines")
    ]

    /// Arabic counting: 0 → "0 كتاب", 1 → "كتاب واحد", 2 → "كتابان", 3–10 → "3 كتب", 11+ → "11 كتابًا".
    static func cnt(_ n: Double, _ f: [String]) -> String {
        let n = safeInt(n)
        if Lang.english {
            let w = f.count > 3 ? nounsEn[f[3]] : nil
            let one = w?.0 ?? f[0].tr, many = w?.1 ?? (f.count > 2 ? f[2] : f[0]).tr
            return "\(n) " + (n == 1 ? one : many)
        }
        if n == 0 { return "0 " + f[3] }
        if n == 1 { return f[0] }
        if n == 2 { return f[1] }
        let m = n % 100
        // «100 فصل», «102 فصل», as «11 فصلًا»
        if m <= 2 { return "\(n) " + f[3].replacingOccurrences(of: "ًا", with: "") }
        return "\(n) " + (m <= 10 ? f[2] : f[3])
    }

    static func fmtMin(_ m: Double) -> String {
        if m > 0 && m < 1 { return Lang.english ? "under a minute" : "أقل من دقيقة" }
        let m = safeInt(m)
        let en = Lang.english
        if m < 60 { return en ? "\(m) min" : "\(m) د" }
        let h = m / 60, r = m % 60
        if en { return r > 0 ? "\(h) h \(r) min" : "\(h) h" }
        return r > 0 ? "\(h) س \(r) د" : "\(h) س"
    }

    static func hm(_ m: Double) -> String {
        let m = max(0, safeInt(m))
        return "\(m / 60):" + String(format: "%02d", m % 60)
    }

    /// "12 نوفمبر" (with the year when asked, or when it is not this year)
    static func date(_ ms: Double?, year: Bool = false) -> String {
        guard let ms = ms, ms > 0 else { return "" }
        let c = Calendar.greg.dateComponents([.day, .month, .year], from: Millis.date(ms))
        let thisYear = Calendar.greg.component(.year, from: Date())
        let withYear = year || c.year != thisYear
        if Lang.english { return "\(monthsEn[(c.month ?? 1) - 1]) \(c.day ?? 1)" + (withYear ? ", \(c.year ?? thisYear)" : "") }
        return "\(c.day ?? 1) \(months[(c.month ?? 1) - 1])" + (withYear ? " \(c.year ?? thisYear)" : "")
    }

    private static let n0Formatter: NumberFormatter = {
        let f = NumberFormatter()
        f.locale = Locale(identifier: "en_US")
        f.numberStyle = .decimal
        f.maximumFractionDigits = 0
        return f
    }()

    static func n0(_ x: Double) -> String {
        n0Formatter.string(from: NSNumber(value: x.rounded())) ?? (x.isFinite ? String(Int(x.rounded())) : "0")
    }

    /// "★★★½": half stars as ½ (ratings go in halves, answers-round2 س64)
    static func stars(_ r: Double) -> String {
        let h = (min(5, max(0, r)) * 2).rounded() / 2
        return String(repeating: "★", count: Int(h)) + (h - Double(Int(h)) >= 0.5 ? "½" : "")
    }
    /// five places: full, half and empty stars, for cards and the summary
    static func starsOf5(_ r: Double) -> String {
        let h = (min(5, max(0, r)) * 2).rounded() / 2, full = Int(h), half = h - Double(full) >= 0.5
        return String(repeating: "★", count: full) + (half ? "½" : "") + String(repeating: "☆", count: max(0, 5 - full - (half ? 1 : 0)))
    }

    /// The web app's search form: lowercase, no marks or tatweel, one form for alef, ya, ta marbuta, hamza seats.
    static func norm(_ s: String) -> String {
        var t = s.lowercased().decomposedStringWithCompatibilityMapping
        // ٧٤٧ is found by 747 (the marks' range below holds the Arabic digits too: they were dropped)
        if t.unicodeScalars.contains(where: { (0x0660...0x0669).contains($0.value) }) {
            t = String(String.UnicodeScalarView(t.unicodeScalars.map { (0x0660...0x0669).contains($0.value) ? Unicode.Scalar($0.value - 0x0660 + 0x30)! : $0 }))
        }
        t = t.unicodeScalars.filter { !(0x0300...0x036F).contains($0.value) && !(0x064B...0x0670).contains($0.value) && $0.value != 0x065F && $0.value != 0x0640 }
            .map(String.init).joined()
        let map: [Character: Character] = ["أ": "ا", "إ": "ا", "آ": "ا", "ٱ": "ا", "ى": "ي", "ة": "ه", "ؤ": "و", "ئ": "ي"]
        t = String(t.map { map[$0] ?? $0 })
        return t.split(whereSeparator: \.isWhitespace).joined(separator: " ")
    }

    /// A local day as yyyy-mm-dd.
    static func dkey(_ ms: Double) -> String {
        let c = Calendar.greg.dateComponents([.year, .month, .day], from: Millis.date(ms))
        return String(format: "%04d-%02d-%02d", c.year ?? 0, c.month ?? 0, c.day ?? 0)
    }

    /// yyyy-mm-dd to noon that day.
    static func fromIso(_ s: String) -> Double? {
        let p = s.split(separator: "-").compactMap { Int($0) }
        guard p.count >= 3 else { return nil }
        var c = DateComponents(); c.year = p[0]; c.month = p[1]; c.day = p[2]; c.hour = 12
        return Calendar.greg.date(from: c).map(Millis.ms)
    }
}

let DAY: Double = 86_400_000

extension Book {
    var isAudio: Bool { format == .audio }
    var unit: Unit {
        if isAudio { return audioBy == "time" ? .min : .chapter }
        return structure == "volume" ? .page : (structure == "sections" ? .section : .chapter)
    }
    var verbs: Verbs { isAudio ? .listen : .read }
    var curVolume: Volume? { volumes.isEmpty ? nil : volumes[min(max(vi, 0), volumes.count - 1)] }
    var allKnown: Bool { volumes.allSatisfy { ($0.total ?? 0) > 0 } }
    var sumTotal: Double { volumes.reduce(0) { $0 + ($1.total ?? 0) } }
    var doneUnits: Double {
        var s = 0.0
        for i in 0..<max(0, min(vi, volumes.count)) { s += volumes[i].total ?? 0 }
        return s + pos
    }
    /// 0…1, nil when a total is unknown
    var pct: Double? {
        if status == .done { return 1 }
        guard allKnown else { return nil }
        let t = sumTotal
        return t > 0 ? min(1, max(0, doneUnits / t)) : nil
    }
    func uv(_ n: Double) -> String { unit.time ? Words.hm(n) : Words.n0(n) }

    var posLabel: String {
        // a web novel or an EPUB: where its reader is, as the reader's pill says it («ف 690 / 2334»)
        if let n = novel, !n.curNum.isEmpty { return unit.abbr + " " + n.curNum + " / " + n.lastNum }
        let v = curVolume, tot = v?.total
        let p = uv(pos) + (tot.map { " / " + uv($0) } ?? "")
        let volTitle = "المجلد \(vi + 1)" + ((v?.title.isEmpty ?? true) ? "" : " · " + (v?.title ?? ""))
        if unit.time { return (series ? volTitle + " · " : "") + p }
        if series { return volTitle + " · " + unit.abbr + " " + p }
        return unit.abbr + " " + p + (tot == nil && ongoing ? " · مستمرة" : "")
    }

    var shortPos: String {
        if let n = novel, !n.curNum.isEmpty { return n.curNum + "/" + n.lastNum }
        return (series ? "م\(vi + 1) · " : "") + uv(pos) + "/" + (curVolume?.total.map { uv($0) } ?? "؟")
    }

    var coverAspect: Double { min(0.78, max(0.5, coverRatio ?? 0.66)) }
}

extension AppState {
    func sessions(of id: String, read: Int? = nil) -> [Session] { sessions.filter { $0.bookId == id && (read == nil || $0.read == read) } }

    func lastTs(_ b: Book) -> Double {
        var t = b.opened
        for s in sessions where s.bookId == b.id && s.start > t { t = s.start }
        return t > 0 ? t : b.added
    }

    func speed(_ list: [Session], _ u: Unit) -> Double? {
        var m = 0.0, p = 0.0
        for s in list where s.unit == u.rawValue { m += s.minutes; p += s.units }
        return m >= 5 && p > 0 ? p / (m / 60) : nil
    }

    func speed(for b: Book) -> Double? { speed(sessions(of: b.id), b.unit) ?? speed(sessions, b.unit) }

    func remainUnits(_ b: Book) -> Double? { b.allKnown ? max(0, b.sumTotal - b.doneUnits) : nil }

    /// minutes left at your speed
    func estRemain(_ b: Book) -> Double? {
        guard let r = remainUnits(b) else { return nil }
        let sp = speed(for: b)
        if b.unit.time { return sp.map { r / $0 * 60 } ?? r / (b.speed > 0 ? b.speed : 1) }
        return sp.map { r / $0 * 60 }
    }

    /// When you would finish at your pace of the last 21 days.
    func estFinishDate(_ b: Book) -> Double? {
        guard let r = remainUnits(b), r > 0, b.status == .reading else { return nil }
        let since = Millis.now - 21 * DAY
        let u = sessions(of: b.id, read: b.readNo).filter { $0.start >= since }.reduce(0) { $0 + $1.units }
        let perDay = u / 21
        guard perDay > 0 else { return nil }
        return Millis.now + (r / perDay).rounded(.up) * DAY
    }

    func minutesByDay() -> [String: Double] {
        // Built once per set of sessions: streak, goals and today's minutes ask for it on every redraw. The key is the
        // count with the sums of the sessions' minutes and start times, so adding, deleting or editing one rebuilds it.
        var sumMin = 0.0, sumStart = 0.0
        for s in sessions { sumMin += s.minutes; sumStart += s.start }
        let key = MinutesCache.Key(count: sessions.count, minutes: sumMin, start: sumStart)
        MinutesCache.lock.lock()
        if MinutesCache.key == key { let v = MinutesCache.value; MinutesCache.lock.unlock(); return v }
        MinutesCache.lock.unlock()
        var m: [String: Double] = [:]
        for s in sessions { m[Words.dkey(s.start), default: 0] += s.minutes }
        MinutesCache.lock.lock()
        MinutesCache.key = key
        MinutesCache.value = m
        MinutesCache.lock.unlock()
        return m
    }

    var todayMin: Double { minutesByDay()[Words.dkey(Millis.now)] ?? 0 }

    func lastBookId() -> String? {
        if let t = timer?.str("bookId"), book(t) != nil { return t }
        if let l = lastBook, book(l) != nil { return l }
        return books.max { lastTs($0) < lastTs($1) }?.id
    }

    /// What the library shows: the filters, the search, the order (libList).
    func libList(query: String) -> [Book] {
        let st = settings, f = st.filter, q = Words.norm(query)
        let fs = f.str("status", "all"), fmt = f.str("format", "all"), genre = f.str("genre"), col = f.str("col"), ser = f.str("series", "all")
        let hideDone = f.bool("hideDone")
        var list = books.filter { b in
            if fs == "lent" {
                if !(b.format == .physical && (b.loan.bool("lent") || b.loan.bool("borrowed"))) { return false }
            } else if fs == "dl" {
                // «المحمّلة»: web novels with chapters on the phone
                if !b.hasDownloads { return false }
            } else if fs != "all" && b.status.rawValue != fs { return false }
            if hideDone && b.status == .done && fs != "done" { return false }
            if fmt != "all" && b.format.rawValue != fmt { return false }
            if !genre.isEmpty && !b.genres.contains(genre) { return false }
            if !col.isEmpty && !b.cols.contains(col) { return false }
            if ser == "series" && !b.series { return false }
            if ser == "single" && b.series { return false }
            if !q.isEmpty && !Words.norm([b.title, b.author, b.translator, b.narrator, b.cols.joined(separator: " "), b.genres.joined(separator: " ")].joined(separator: " ")).contains(q) { return false }
            return true
        }
        let asc = st.dir == "asc"
        // ties keep the library's own order, so the list is the same every time it is drawn
        let order = Dictionary(books.enumerated().map { ($1.id, $0) }, uniquingKeysWith: { a, _ in a })
        func tie(_ x: Book, _ y: Book) -> Bool { (order[x.id] ?? 0) < (order[y.id] ?? 0) }
        // the latest session of each book, read once (lastTs for every book would go through every session each time)
        var latest: [String: Double] = [:]
        if !["title", "author", "added", "started", "finished", "progress", "rating", "length"].contains(st.sort) {
            for s in sessions where s.start > (latest[s.bookId] ?? 0) { latest[s.bookId] = s.start }
        }
        func num(_ b: Book) -> Double {
            switch st.sort {
            case "added": return b.added
            case "started": return b.start ?? 0
            case "finished": return b.finish ?? 0
            case "progress": return b.pct ?? -1
            case "rating": return b.rating
            case "length": return b.sumTotal
            default:
                let t = max(b.opened, latest[b.id] ?? 0)
                return t > 0 ? t : b.added
            }
        }
        if st.sort == "title" || st.sort == "author" {
            let ar = Locale(identifier: "ar")
            let names = Dictionary(list.map { ($0.id, Words.norm(st.sort == "title" ? $0.title : $0.author)) }, uniquingKeysWith: { a, _ in a })
            list.sort { x, y in
                let a = names[x.id] ?? "", b = names[y.id] ?? ""
                let c = a.compare(b, locale: ar)
                if c == .orderedSame { return tie(x, y) }
                return asc ? c == .orderedAscending : c == .orderedDescending
            }
        } else {
            let keys = Dictionary(list.map { ($0.id, num($0)) }, uniquingKeysWith: { a, _ in a })
            list.sort { x, y in
                let a = keys[x.id] ?? 0, b = keys[y.id] ?? 0
                if a == b { return tie(x, y) }
                return asc ? a < b : a > b
            }
        }
        return list
    }

    /// Collection name → how many books carry it.
    var allCols: [String: Int] {
        var m: [String: Int] = [:]
        for b in books { for c in b.cols { m[c, default: 0] += 1 } }
        return m
    }

    /// The status line under a book's title (statusText).
    func statusText(_ b: Book) -> String {
        let v = b.verbs
        if timer?.str("bookId") == b.id { return v.sess + " جارية" }
        if b.isNovel, let n = b.novel, b.status == .reading, !n.isEpub {
            if n.unread > 0 { return Words.cnt(Double(n.unread), ["فصل ما قرأته", "فصلان ما قرأتهما", "فصول ما قرأتها", "فصلًا ما قرأته"]) }
            if n.ongoing { return "ملحّق بآخر فصل" }
        }
        switch b.status {
        case .want: return "لم تبدأ بعد"
        case .done: return "أنهيته" + (b.rating > 0 ? " · " + Words.stars(b.rating) : "")
        case .dnf: return "تركته"
        case .paused: return "وقفت مؤقتًا".tr + (b.pct.map { " · " + Words.pct($0) } ?? "")
        case .reading:
            return (b.isAudio ? "تستمع له" : "تقرأه").tr + (b.pct.map { " · " + Words.pct($0) } ?? "") + (b.readNo > 1 ? " · " + "القراءة \(Words.ord(b.readNo))".tr : "")
        }
    }

    /// The main button's words (readLabel).
    func readLabel(_ b: Book) -> String {
        let v = b.verbs
        if let n = b.novel { return n.curLabel.isEmpty ? "ابدأ القراءة" : "تابع · " + n.curLabel }
        if timer?.str("bookId") == b.id { return "العودة للجلسة" }
        if b.status == .done { return v.again }
        if b.status == .reading || b.pos > 0 { return v.cont }
        return v.start
    }
}

/// The last result of AppState.minutesByDay and what it was made from.
enum MinutesCache {
    struct Key: Equatable { var count: Int; var minutes: Double; var start: Double }
    static let lock = NSLock()
    static var key: Key?
    static var value: [String: Double] = [:]
}

extension String {
    /// A sentence with its value in the place of {}, in the app's language: "باقي {}".with(Words.cnt(8, Words.minutes)).
    func with(_ value: String) -> String { tr.replacingOccurrences(of: "{}", with: value) }
}
