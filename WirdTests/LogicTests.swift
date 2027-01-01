import XCTest
@testable import Wird

/// The logic under the owner's notes, checked without a screen: the replacement rules, the server's address, the
/// orders a site's search is tried in.
@MainActor
final class LogicTests: XCTestCase {
    private let scope = "990001"

    override func tearDown() {
        Replacer.save([], scope)
        super.tearDown()
    }

    private func rule(_ from: String, _ to: String, forms: Bool = true, more: [(String, String)] = []) {
        var r = ReplaceRule()
        r.from = from
        r.to = to
        r.forms = forms
        r.more = more.map { ReplaceRule.Form(from: $0.0, to: $0.1) }
        Replacer.save([r], scope)
    }

    private func apply(_ s: String) -> String { Replacer.apply([s], novel: Int(scope)!)[0] }

    // MARK: undo (2.6.1: a walk tapped «تراجع» as the message faded: nothing came back, and it said «تم التراجع»)

    /// What is pasted in «رواية من موقع»: a link, a message with one in it, an address without https, or a name.
    /// WTR-LAB's marks where names go: a chapter kept with them is asked for again (the site's second sign, end of 2026).
    func testNamesMissingFromAKeptChapter() {
        func t(_ p: String...) -> ChapterText { ChapterText(title: "", paras: p, removed: 0) }
        XCTAssertTrue(Novels.namesMissing(t("Are you a ※6〓 too?", "x")))
        XCTAssertTrue(Novels.namesMissing(t("At ※4⛬, in")))
        XCTAssertFalse(Novels.namesMissing(t("※ a note", "※5.", "١٢")))
        XCTAssertFalse(Novels.namesMissing(t()))
    }

    func testLinkInWhatWasPasted() {
        XCTAssertEqual(NovelAddSheet.link(in: " https://kolnovel.com/series/a/ "), "https://kolnovel.com/series/a/")
        XCTAssertEqual(NovelAddSheet.link(in: "شوف هذي: https://cenele.com/novel/ظل-العبد/ مرة حلوة"), "https://cenele.com/novel/ظل-العبد/")
        XCTAssertEqual(NovelAddSheet.link(in: "(https://wtr-lab.com/en/novel/1/a)."), "https://wtr-lab.com/en/novel/1/a")
        XCTAssertEqual(NovelAddSheet.link(in: "kolnovel.com/series/a"), "https://kolnovel.com/series/a")
        XCTAssertEqual(NovelAddSheet.link(in: "www.rewayat.club"), "https://www.rewayat.club")
        XCTAssertNil(NovelAddSheet.link(in: "ظل العبد"))
        XCTAssertNil(NovelAddSheet.link(in: "Lord of the Mysteries 2.0"))
        XCTAssertEqual(NovelAddSheet.site(of: "شوف https://cenele.com/novel/ظل-العبد/")?.id, "cenele")
        XCTAssertEqual(NovelAddSheet.site(of: "kolnovel.com/series/a")?.id, "kolnovel")
    }

    /// An Arabic line that begins with a Latin word is still an Arabic line.
    func testLatinFirst() {
        XCTAssertEqual(Lang.rightToLeft("Gemini يقرأ الروايات."), "\u{200F}Gemini يقرأ الروايات.")
        XCTAssertEqual(Lang.rightToLeft("«Gemini» يقرأ"), "\u{200F}«Gemini» يقرأ")
        XCTAssertEqual(Lang.rightToLeft("يقرأ Gemini"), "يقرأ Gemini")
        XCTAssertEqual(Lang.rightToLeft("Shadow Slave"), "Shadow Slave")
        XCTAssertEqual(Lang.rightToLeft("12 فصلًا"), "12 فصلًا")
    }

    /// Counts as Arabic says them, the hundreds too («100 فصل», not «100 فصلًا»).
    func testCounts() {
        let f = ["فصل واحد", "فصلان", "فصول", "فصلًا"]
        XCTAssertEqual([1, 2, 3, 10, 11, 99, 100, 102, 103, 111, 1200].map { Words.cnt($0, f) },
                       ["فصل واحد", "فصلان", "3 فصول", "10 فصول", "11 فصلًا", "99 فصلًا", "100 فصل", "102 فصل", "103 فصول", "111 فصلًا", "1200 فصل"])
    }

    func testAnUndoWorksWhileOfferedAndAnExpiredOneDoesNothingAndSaysNothing() {
        let c = ToastCenter()
        var undone = 0
        c.show("تم حذف «أ»", undo: { undone += 1 })
        guard let first = c.current?.id else { return XCTFail("no message") }
        XCTAssertTrue(c.doUndo(first))
        XCTAssertEqual(undone, 1)
        XCTAssertEqual(c.current?.text, "تم التراجع")
        XCTAssertFalse(c.doUndo(first), "an undo is done once")
        XCTAssertEqual(undone, 1)
        // its time is up, and the button is still fading: it still undoes
        c.show("تم حذف «ب»", undo: { undone += 10 })
        guard let second = c.current?.id else { return XCTFail("no message") }
        c.expire(second)
        XCTAssertTrue(c.doUndo(second), "tapped as it fades out")
        XCTAssertEqual(undone, 11)
        // gone: nothing undone, and «تم التراجع» not said
        c.show("تم حذف «ج»", undo: { undone += 100 })
        guard let third = c.current?.id else { return XCTFail("no message") }
        c.expire(third)
        let gone = expectation(description: "the faded button is gone")
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { gone.fulfill() }
        wait(for: [gone], timeout: 2)
        let said = c.current?.text
        XCTAssertFalse(c.doUndo(third))
        XCTAssertEqual(undone, 11)
        XCTAssertEqual(c.current?.text, said, "nothing claimed")
        // another message's undo is never run by this one's button
        c.show("تم حذف «د»", undo: { undone += 1000 })
        XCTAssertFalse(c.doUndo(UUID()))
        XCTAssertEqual(undone, 11)
        XCTAssertEqual(ToastCenter.undoSeconds, 8)
    }

    /// What waits for the undo (a removed novel's chapters) goes only when «تراجع» can no longer be tapped, and never after it.
    func testWhatWaitsForTheUndo() {
        let c = ToastCenter()
        var gone = 0
        c.offerUndo("أ", undo: {}, final: { gone += 1 })
        c.doUndo(c.current!.id)
        XCTAssertEqual(gone, 0, "undone: nothing goes")
        c.offerUndo("ب", undo: {}, final: { gone += 10 })
        let id = c.current!.id
        XCTAssertEqual(gone, 0, "offered: nothing goes yet")
        c.expire(id)
        XCTAssertEqual(gone, 0, "still fading, and still undoable")
        let faded = expectation(description: "faded")
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) { faded.fulfill() }
        wait(for: [faded], timeout: 2)
        XCTAssertEqual(gone, 10)
        // two removals one after another: the first can no longer be undone
        c.offerUndo("ج", undo: {}, final: { gone += 100 })
        c.offerUndo("د", undo: {}, final: { gone += 1000 })
        XCTAssertEqual(gone, 110)
    }

    // MARK: replacement rules

    /// «اميليا» catches «إميليا» (the owner's example): hamza and alef forms don't matter.
    func testHamzaDoesNotMatter() {
        rule("اميليا", "العبده")
        XCTAssertEqual(apply("قالت إميليا شيئًا"), "قالت العبده شيئًا")
        XCTAssertEqual(apply("قالت أميليا شيئًا"), "قالت العبده شيئًا")
        XCTAssertEqual(apply("قالت اميليا شيئًا"), "قالت العبده شيئًا")
    }

    /// His note (2.6): «فنغ جيو غي» → «فنغ جيو جي» stayed as it was before «؛» (Arabic punctuation counted as a letter,
    /// so the name never ended); the «و» of the next word and the words around stay as they are.
    func testRulesApplyBeforeArabicPunctuation() {
        rule("فنغ جيو غي", "فنغ جيو جي")
        XCTAssertEqual(apply("وبسالة أبيها، فنغ جيو غي؛ فبدت ذات طبع مهيب"), "وبسالة أبيها، فنغ جيو جي؛ فبدت ذات طبع مهيب")
        XCTAssertEqual(apply("الجنية فنغ جيو غي، وبسالة"), "الجنية فنغ جيو جي، وبسالة")
        XCTAssertEqual(apply("من هو فنغ جيو غي؟"), "من هو فنغ جيو جي؟")
        XCTAssertEqual(apply("انكب فنغ جيو غي وباي تشينغ على التفكير"), "انكب فنغ جيو جي وباي تشينغ على التفكير")
        XCTAssertEqual(apply("وفنغ جيو غي."), "وفنغ جيو جي.")
        // a longer word that only starts with it is another word
        XCTAssertEqual(apply("فنغ جيو غيث"), "فنغ جيو غيث")
    }

    func testDiacriticsAndTaMarbuta() {
        rule("مكتبه", "دار")
        XCTAssertEqual(apply("في المكتبة القديمة"), "في الدار القديمة")
        XCTAssertEqual(apply("في مَكْتَبَة"), "في دار")
    }

    /// The forms with و ف ب ك ل ال and endings keep their pieces around the new word.
    func testFormsKeepPrefixesAndEndings() {
        rule("اله", "رب")
        XCTAssertEqual(apply("والإله قال"), "والرب قال")
        XCTAssertEqual(apply("بالإله"), "بالرب")
        XCTAssertEqual(apply("إلهه"), "ربه")
        XCTAssertEqual(apply("للإله"), "للرب")
    }

    /// Without forms only the word itself changes.
    func testWithoutForms() {
        rule("سالم", "سليم", forms: false)
        XCTAssertEqual(apply("سالم وبسالم"), "سليم وبسالم")
    }

    /// A word inside another word is left alone.
    func testWholeWordsOnly() {
        rule("ال", "X", forms: false)
        XCTAssertEqual(apply("المكتبة"), "المكتبة")
    }

    /// One rule, a family: each word becomes its own.
    func testFamilyInOneRule() {
        rule("إله", "رب", more: [("آلهة", "أرباب"), ("ألوهية", "ربوبية")])
        XCTAssertEqual(apply("الإله والآلهة والألوهية"), "الرب والأرباب والربوبية")
    }

    /// An empty «to» in a family member means the rule's own word.
    func testFamilyMemberWithoutItsOwnWord() {
        rule("اميليا", "العبده", more: [("ايمي", "")])
        XCTAssertEqual(apply("ايمي هنا"), "العبده هنا")
    }

    func testLatinNamesAnyCase() {
        rule("Emilia", "Emy")
        XCTAssertEqual(apply("EMILIA and emilia"), "Emy and Emy")
    }

    /// A rule turned off changes nothing.
    func testRuleOff() {
        var r = ReplaceRule()
        r.from = "سالم"
        r.to = "سليم"
        r.on = false
        Replacer.save([r], scope)
        XCTAssertEqual(apply("سالم"), "سالم")
    }

    /// His two rules (2.6.3): «سيد عظيم أعلى ← سيد عظيم» then «سيد عظيم ← سيد كبير». As before, the second changes the
    /// first one's result; with the first rule's switch off, what it wrote stays, and the second still works elsewhere.
    func testARuleWhoseResultStaysIsLeftAloneByTheOthers() {
        func two(chain: Bool) {
            var a = ReplaceRule()
            a.from = "سيد عظيم أعلى"
            a.to = "سيد عظيم"
            a.chain = chain
            var b = ReplaceRule()
            b.from = "سيد عظيم"
            b.to = "سيد كبير"
            Replacer.save([b, a], scope)
        }
        two(chain: true)
        XCTAssertEqual(apply("جاء سيد عظيم أعلى إلى القاعة"), "جاء سيد كبير إلى القاعة")
        two(chain: false)
        XCTAssertEqual(apply("جاء سيد عظيم أعلى إلى القاعة"), "جاء سيد عظيم إلى القاعة")
        XCTAssertEqual(apply("سيد عظيم أعلى، ثم سيد عظيم وحده"), "سيد عظيم، ثم سيد كبير وحده")
        XCTAssertFalse(apply("سيد عظيم أعلى").contains("\u{E0B0}"), "a mark was left in the words")
    }

    /// Rules saved by an older build (no «more», no «on») still load.
    func testOldRulesDecode() throws {
        let old = #"[{"id":"x","from":"سالم","to":"سليم","forms":true}]"#.data(using: .utf8)!
        let list = try JSONDecoder().decode([ReplaceRule].self, from: old)
        XCTAssertEqual(list.first?.from, "سالم")
        XCTAssertEqual(list.first?.on, true)
        XCTAssertEqual(list.first?.chain, true)
        XCTAssertEqual(list.first?.more.count, 0)
    }

    func testPlain() {
        XCTAssertEqual(Replacer.plain("إِمِيلْيَا"), "اميليا")
        XCTAssertEqual(Replacer.plain("مكتبة"), "مكتبه")
        XCTAssertEqual(Replacer.plain("على"), "علي")
    }

    // MARK: searching sites

    /// The owner's novel: «Deep Sea Embers», searched as «embers of the deep sea».
    func testRotationsFindTheTitleOrder() {
        XCTAssertTrue(SearchWords.rotations("embers of the deep sea").contains("deep sea embers"))
    }

    func testRotationsLeaveArabicAlone() {
        XCTAssertTrue(SearchWords.rotations("جمرات البحر العميق").isEmpty)
        XCTAssertTrue(SearchWords.rotations("ember").isEmpty)
    }

    func testHasArabic() {
        XCTAssertTrue(SearchWords.hasArabic("جمرات"))
        XCTAssertFalse(SearchWords.hasArabic("Deep Sea"))
    }

    // MARK: the server's address

    func testServerAddress() {
        XCTAssertEqual(ServerLink.normalized("100.75.48.114"), "http://100.75.48.114:8790")
        XCTAssertEqual(ServerLink.normalized(" http://100.75.48.114:8790/ "), "http://100.75.48.114:8790")
        XCTAssertEqual(ServerLink.normalized("100.75.48.114:8790/novels"), "http://100.75.48.114:8790")
        XCTAssertEqual(ServerLink.normalized("https://jalees.example.com"), "https://jalees.example.com")
        // a domain of its own is https (2.6.2); Tailscale and home names stay http on the server's port
        XCTAssertEqual(ServerLink.normalized("jalees.example.com"), "https://jalees.example.com")
        XCTAssertEqual(ServerLink.normalized("Jalees.Example.com/novels"), "https://jalees.example.com")
        XCTAssertEqual(ServerLink.normalized("dell-server.tail1234.ts.net"), "http://dell-server.tail1234.ts.net:8790")
        XCTAssertEqual(ServerLink.normalized("dell-server"), "http://dell-server:8790")
        XCTAssertEqual(ServerLink.normalized(""), "")
    }

    // MARK: 2.2.1

    /// «deep sea»: the novel named so comes before ones that only hold the words somewhere.
    func testSearchRanksTheNameFirst() {
        let items: [[String: Any]] = [
            ["title": "Lighthouse Survival: The Deep Sea Calls"],
            ["title": "I Promise You a Love As Deep As the Sea"],
            ["title": "Deep Sea Embers"],
            ["title": "deep sea"],
        ]
        let titles = SearchWords.ranked(items, for: "Deep sea").compactMap { $0["title"] as? String }
        XCTAssertEqual(titles, ["deep sea", "Deep Sea Embers", "Lighthouse Survival: The Deep Sea Calls", "I Promise You a Love As Deep As the Sea"])
        // Arabic: hamza and marks don't matter
        let ar = SearchWords.ranked([["title": "سيد التمني"], ["title": "لورد الغوامض"]], for: "لُورد")
        XCTAssertEqual(ar.first?["title"] as? String, "لورد الغوامض")
    }

    func testTailscaleAddresses() {
        XCTAssertTrue(ServerLink.isTailscale("100.75.48.114"))
        XCTAssertTrue(ServerLink.isTailscale("100.127.0.1"))
        XCTAssertFalse(ServerLink.isTailscale("100.128.0.1"))
        XCTAssertFalse(ServerLink.isTailscale("192.168.0.194"))
        XCTAssertFalse(ServerLink.isTailscale("jalees.example.com"))
    }

    /// A drag starts where the covers are (they follow the finger from there), and letting go settles on a book.
    /// A book just added comes to the middle once the list has it (QA 2.5 #16: the words said the new book while
    /// another book's cover stood in the middle)
    func testCarouselFocusesABookAddedThisMoment() {
        let car = CarouselState()
        car.setBooks(["a", "b", "c"], start: "b")
        XCTAssertEqual(car.centerID, "b")
        car.focus("new")                       // not in the list yet: waits for it
        XCTAssertEqual(car.centerID, "b")
        car.setBooks(["a", "b", "c", "new"], start: "b")
        XCTAssertEqual(car.centerID, "new")
        XCTAssertEqual(car.pos, 3)
        // a book already there: the carousel goes to it
        car.focus("a")
        XCTAssertEqual(car.index(car.target), 0)   // the short way round (the carousel wraps)
    }

    func testCarouselDragStartsInPlace() {
        let car = CarouselState()
        car.setBooks(["a", "b", "c", "d"], start: "b")
        XCTAssertEqual(car.pos, 1)
        car.grab()
        car.dragTo(1.3)
        XCTAssertEqual(car.finger, 1.3, accuracy: 0.0001)
        // no jump: the covers move on the display's clock, not all at once with the touch
        XCTAssertEqual(car.pos, 1, accuracy: 0.0001)
        car.go(to: 2)
        XCTAssertFalse(car.dragging)
        XCTAssertEqual(car.target, 2)
    }

    private func utc(_ s: String) -> Double { ISO8601DateFormatter().date(from: s)!.timeIntervalSince1970 }

    /// Daily allowances start again at midnight in California (PST in winter, PDT in summer), plus a minute.
    func testGeminiResetIsPacificMidnight() {
        // 02:00 PST on 16 Nov -> reset at 00:00 PST on 17 Nov = 08:00 UTC
        XCTAssertEqual(GeminiKeyRotation.nextReset(after: utc("2026-11-16T10:00:00Z")), utc("2026-11-17T08:01:00Z"))
        // 23:30 PST on 16 Nov is already 17 Nov in UTC; still the same reset
        XCTAssertEqual(GeminiKeyRotation.nextReset(after: utc("2026-11-17T07:30:00Z")), utc("2026-11-17T08:01:00Z"))
        // summer: 05:00 PDT on 1 Jul -> 00:00 PDT on 2 Jul = 07:00 UTC
        XCTAssertEqual(GeminiKeyRotation.nextReset(after: utc("2026-07-01T12:00:00Z")), utc("2026-07-02T07:01:00Z"))
    }

    /// The first key that isn't out is used; a key that ran out is skipped until its reset, then key 1 is back.
    func testGeminiKeyRotation() {
        let ids = ["a", "b", "c"]
        let now = utc("2026-11-16T10:00:00Z")
        let reset = GeminiKeyRotation.nextReset(after: now)
        XCTAssertEqual(GeminiKeyRotation.pick(ids: ids, outUntil: [:], now: now), "a")
        XCTAssertEqual(GeminiKeyRotation.pick(ids: ids, outUntil: ["a": reset], now: now), "b")
        XCTAssertEqual(GeminiKeyRotation.pick(ids: ids, outUntil: ["a": reset, "b": reset], now: now), "c")
        XCTAssertNil(GeminiKeyRotation.pick(ids: ids, outUntil: ["a": reset, "b": reset, "c": reset], now: now))
        // b is out but a is fine: a stays first
        XCTAssertEqual(GeminiKeyRotation.pick(ids: ids, outUntil: ["b": reset], now: now), "a")
        // after the reset key 1 is used again
        XCTAssertEqual(GeminiKeyRotation.pick(ids: ids, outUntil: ["a": reset, "b": reset], now: reset + 1), "a")
        XCTAssertEqual(GeminiKeyRotation.usable(ids: ids, outUntil: ["a": reset], now: now), ["b", "c"])
    }

    func testGeminiKeyIsMasked() {
        XCTAssertEqual(GeminiKeyRotation.mask("AIzaSyABCDEFGHIJKLMNOP1234"), "AIza…1234")
        XCTAssertEqual(GeminiKeyRotation.mask("short"), "••••••")
    }

    func testNotFoundIsKnown() {
        if case NovelError.http(404) = NovelError.http(404) {} else { XCTFail() }
        XCTAssertEqual(NovelError.http(404).localizedDescription, "الصفحة مو موجودة في الموقع (404)")
    }

    // MARK: his notes after 2.5.0 (2.5.1)

    /// Reading a novel only looked at never adds it to the library (his note: one chapter read added it): the novel page's
    /// «read» opens the reader without a book. Before the fix it called adopt, which made the book.
    func testReadingANovelOnlyLookedAtDoesNotAddIt() {
        let db = DB.shared
        let url = "sample://preview-\(UUID().uuidString)"
        let id = Int(db.run("INSERT INTO novels(source,url,title,author,cover,summary,status,total,added) VALUES('sample',?,'ضيف من موقع','',' ','','',3,?)",
                            [url, Date().timeIntervalSince1970]))
        for i in 0..<3 { db.run("INSERT INTO chapters(novel,idx,num,title,url) VALUES(?,?,?,?,?)", [id, i, String(i + 1), "فصل", url + "/\(i)"]) }
        defer {
            db.run("DELETE FROM chapters WHERE novel=?", [id])
            db.run("DELETE FROM novels WHERE id=?", [id])
        }
        Novels.shared.reload()
        guard let n = Novels.shared.novel(id) else { return XCTFail("the novel was not made") }
        let before = Library.shared.state.books.count
        let model = NovelPageModel(novel: n, book: "", look: Appearance.shared.look)
        model.read(0)
        let exp = expectation(description: "a moment for anything asynchronous")
        DispatchQueue.main.asyncAfter(deadline: .now() + 1) { exp.fulfill() }
        wait(for: [exp], timeout: 3)
        XCTAssertEqual(Library.shared.state.books.count, before, "reading it added a book")
        XCTAssertFalse(Library.shared.state.books.contains { $0.novel?.novelID == id })
    }

    /// An EPUB's parts are chapters when its contents call them so, sections otherwise (his note: some EPUBs are chapters).
    func testAnEpubIsCountedByChaptersOrSectionsAsItsContentsSay() {
        XCTAssertEqual(EpubUnits.guess(["الفصل 1 - قرمزي", "الفصل 2 - الموقف", "الفصل 3 - ميليسا"]), "chapters")
        XCTAssertEqual(EpubUnits.guess(["Chapter 1: Crimson", "Chapter 2", "Interlude"]), "chapters")
        XCTAssertEqual(EpubUnits.guess(["كلمة المؤلف", "افتتاح الستارة", "بداية الرحلة"]), "sections")
        XCTAssertEqual(EpubUnits.guess(["القسم 1", "القسم 2"]), "sections")
        XCTAssertEqual(EpubUnits.guess([]), "sections")
        // a book counted by sections says «القسم» and «الأقسام»
        XCTAssertEqual(Unit.section.abbr, "القسم")
        XCTAssertEqual(Unit.section.plu, "الأقسام")
        XCTAssertTrue(Unit.section.parts && Unit.chapter.parts && !Unit.page.parts)
    }

    /// The shelf (his note: it looked abandoned): a row never runs past the shelf, its books keep their order, a pile is
    /// never split between rows; a book's drawn height is the same on every launch, and the books' heights differ.
    @MainActor
    func testShelfRowsFitTheShelfAndKeepTheirPiles() throws {
        let books = Library.shared.state.books
        try XCTSkipIf(books.count < 4, "the demo library has its books on the first run")
        // every book standing, then the first two lying in one pile, then the rest standing again
        var row = books.map { ShelfItem(["id": .string($0.id), "pose": .string("spine")]) }
        row[0] = ShelfItem(["id": .string(books[0].id), "pose": .string("flat")])
        row[1] = ShelfItem(["id": .string(books[1].id), "pose": .string("flat")])
        let avail: CGFloat = 200
        let rows = ShelfStore.fit(row, avail)
        XCTAssertEqual(rows.flatMap { $0 }.map(\.id), row.map(\.id), "the books keep their order")
        for r in rows {
            let slots = ShelfEditor.slots(r)
            let wide = (slots.last.map { $0.off + $0.w } ?? 0) * ShelfSize.K
            XCTAssertTrue(wide <= avail || slots.count == 1, "a row of \(r.count) runs \(wide) over \(avail)")
        }
        XCTAssertTrue(rows.contains { r in r.contains { $0.id == books[0].id } && r.contains { $0.id == books[1].id } },
                      "the pile stays on one row")
        // a row that fits is left alone
        XCTAssertEqual(ShelfStore.fit(Array(row.prefix(1)), avail).count, 1)
        // heights: stable for a book, different between books
        XCTAssertEqual(ShelfSize.seed("abc"), ShelfSize.seed("abc"))
        XCTAssertEqual(ShelfSize.seed(""), 2166136261)
        let heights = Set(books.map { ShelfSize.defH($0) })
        XCTAssertGreaterThan(heights.count, 1, "every drawn book was the same height")
        for b in books { XCTAssertTrue((17...26).contains(ShelfSize.defH(b)), "\(b.title): \(ShelfSize.defH(b)) cm") }
    }

    /// His note (2.6): a character's first mention became the chapter he added her in. The saved chapters are read in
    /// order, her name as written (diacritics, before «،», after «و»); a longer word is not her; a chapter before it that
    /// is not on the phone makes the answer unsure, and once it is there the answer is sure.
    func testFirstMentionReadsTheSavedChaptersAsWritten() async {
        let db = DB.shared
        let url = "sample://first-\(UUID().uuidString)"
        let id = Int(db.run("INSERT INTO novels(source,url,title,author,cover,summary,status,total,added) VALUES('sample',?,'أول ذكر','',' ','','',4,?)",
                            [url, Date().timeIntervalSince1970]))
        var ch: [Int] = []
        for i in 0..<4 { ch.append(Int(db.run("INSERT INTO chapters(novel,idx,num,title,url) VALUES(?,?,?,?,?)", [id, i, String(i + 1), "فصل", url + "/\(i)"]))) }
        defer {
            db.run("DELETE FROM texts WHERE chapter IN (SELECT id FROM chapters WHERE novel=?)", [id])
            db.run("DELETE FROM chapters WHERE novel=?", [id])
            db.run("DELETE FROM novels WHERE id=?", [id])
        }
        func save(_ i: Int, _ paras: [String]) {
            let json = String(data: (try? JSONSerialization.data(withJSONObject: paras)) ?? Data(), encoding: .utf8) ?? "[]"
            db.run("INSERT INTO texts(chapter,title,paras,removed,fetched) VALUES(?,?,?,?,?)", [ch[i], "", json, 0, 0])
        }
        save(1, ["باي تشينغي ليست اسمًا."])
        save(2, ["ورثت الوديع لأمها، الجنية بَاي تشِينغ، وبسالة أبيها."])
        save(3, ["انكب فنغ جيو جي وباي تشينغ على التفكير."])
        let f = await Novels.shared.firstMention(id, names: ["باي تشينغ"])
        XCTAssertEqual(f?.num, 3, "the first chapter that names her, before «،» and with diacritics")
        XCTAssertEqual(f?.sure, false, "chapter 1 is not on the phone")
        XCTAssertEqual(Novels.shared.missingBefore(id, num: 4), 1)
        save(0, ["لا أحد هنا."])
        let g = await Novels.shared.firstMention(id, names: ["باي تشينغ"])
        XCTAssertEqual(g?.num, 3)
        XCTAssertEqual(g?.sure, true, "every chapter before it is on the phone now")
        let h = await Novels.shared.firstMention(id, names: ["فنغ جيو جي"])
        XCTAssertEqual(h?.num, 4)
        // what web pages put between words: a no-break space and a direction mark
        XCTAssertEqual(Novels.mentionText("باي\u{00A0}\u{200F}تشينغ"), "باي تشينغ")
        XCTAssertEqual(Novels.mentionSource((num: 3, sure: false, server: false)), " (من الفصول اللي على جوالك)")
        XCTAssertEqual(Novels.mentionSource((num: 3, sure: true, server: true)), " (من أرشيف سيرفرك)")
    }

    /// NovelUpdates' words in Jalees's (2.6.2): its fields read in Arabic, the name matched however it is written, and
    /// what it said kept with the novel and read back the same.
    func testNovelUpdatesWordsAndStore() {
        XCTAssertEqual(NUWords.status("2334 Chapters (Completed)"), "2334 فصلًا (مكتملة)")
        XCTAssertEqual(NUWords.status("8 Chapters (Ongoing)"), "8 فصول (مستمرة)")
        XCTAssertEqual([1, 2, 8, 11, 40, 100, 103, 2334].map { Words.fasl($0) }, ["فصل", "فصل", "فصول", "فصلًا", "فصلًا", "فصل", "فصول", "فصلًا"])
        XCTAssertEqual(Words.chapters(in: "مستمرة · 1,090 chapters · ★ 4.1"), "مستمرة · 1,090 فصلًا · ★ 4.1")
        XCTAssertEqual([1, 9, 44].map { Words.kept($0) }, ["فصل محفوظ", "فصول محفوظة", "فصلًا محفوظًا"])
        XCTAssertEqual(NUWords.status("1 Volume (Ongoing)"), "1 مجلد (مستمرة)")
        XCTAssertEqual(NUWords.type("Web Novel"), "رواية ويب")
        XCTAssertEqual(NUWords.lang("Chinese"), "الصينية")
        XCTAssertEqual(NUWords.yesNo("No"), "لا")
        XCTAssertEqual(NUWords.yesNo("Yes (Wuxiaworld)"), "نعم")
        XCTAssertEqual(NUWords.genre("Martial Arts"), "فنون قتالية")
        XCTAssertEqual(NUWords.genre("Something New"), "Something New", "a genre it does not know stays as it is")
        XCTAssertEqual(NUWords.number(1234567), "1,234,567")
        XCTAssertEqual(NUStore.key("Reverend Insanity"), NUStore.key("reverend-insanity"))
        XCTAssertNotEqual(NUStore.key("Reverend Insanity"), NUStore.key("Reverend Insanity 2"))
        XCTAssertFalse(NUSection.when(0).contains { "٠١٢٣٤٥٦٧٨٩".contains($0) }, "the date is in Western digits")
        let id = 987_654
        NUStore.remove(id)
        XCTAssertNil(NUStore.get(id))
        var i = NUInfo(url: "https://www.novelupdates.com/series/reverend-insanity/", title: "Reverend Insanity")
        i.names = ["Gu Zhen Ren", "蛊真人"]
        i.rating = 4.5; i.votes = 12_345; i.readers = 60_000
        i.related = [NUInfo.Link(title: "Reverend Insanity 2", url: "https://www.novelupdates.com/series/x/", note: "sequel")]
        NUStore.save(i, novel: id)
        XCTAssertEqual(NUStore.get(id), i)
        NUStore.remove(id)
        XCTAssertNil(NUStore.get(id))
    }

    /// Relations (2.6.2, his note: «فنغ جين هوانغ» daughter of both parents showed «أم» on one side): each side reads the
    /// relation in its own words, old hand-written ones too, and saving one side writes the other.
    func testRelationsReadFromBothSides() {
        func c(_ id: String, _ g: String, _ rel: [(String, String)]) -> BookCharacter {
            BookCharacter(["id": .string(id), "name": .string(id), "gender": .string(g),
                           "rel": .array(rel.map { .object(["to": .string($0.0), "label": .string($0.1)]) })])
        }
        let father = c("jiu", "m", [("jin", "ابنة"), ("bai", "زوجة")])
        let mother = c("bai", "f", [("jin", "ابنة")])
        let daughter = c("jin", "f", [("bai", "أم")])
        let all = [father, mother, daughter]
        func words(_ x: BookCharacter) -> [String: String] {
            var out: [String: String] = [:]
            for r in Relations.of(x, among: all) {
                let o = all.first { $0.id == r.to }
                out[r.to] = r.kind.word(female: Relations.female(o, hint: r.female))
            }
            return out
        }
        XCTAssertEqual(words(father), ["jin": "ابنة", "bai": "زوجة"])
        XCTAssertEqual(words(mother), ["jin": "ابنة", "jiu": "زوج"], "the husband read from his side")
        XCTAssertEqual(words(daughter), ["bai": "أم", "jiu": "أب"], "the father read from his side, in his gender")
        XCTAssertEqual(RelKind.read("الأم")?.kind, .parent)
        XCTAssertEqual(RelKind.read("زميلة")?.female, true)
        XCTAssertNil(RelKind.read("رفيق السلاح"), "his own words stay his own")
        // said as his or hers
        XCTAssertEqual(RelKind.read("أخوه")?.kind, .sibling)
        XCTAssertEqual(RelKind.read("أخته")?.female, true)
        XCTAssertEqual(RelKind.read("زوجته")?.kind, .spouse)
        XCTAssertEqual(RelKind.read("زوجها")?.female, false)
        XCTAssertEqual(RelKind.read("أمها")?.kind, .parent)
        XCTAssertNil(RelKind.read("خطيبته"))
        // saving the daughter: her parents hold her as their daughter, and a relation she drops goes from the other side
        var list = all.map(\.raw)
        var d = daughter.raw
        d.set("rel", objects: [CharRel(to: "bai", kind: .parent).raw, CharRel(to: "jiu", kind: .parent).raw])
        list[2] = d
        Relations.mirror(&list, a: d)
        let fatherAfter = BookCharacter(list[0]), motherAfter = BookCharacter(list[1])
        XCTAssertEqual(Relations.own(fatherAfter).filter { $0.to == "jin" }.map(\.kind), [.child])
        XCTAssertEqual(Relations.own(motherAfter).filter { $0.to == "jin" }.map(\.kind), [.child])
        XCTAssertEqual(Relations.own(fatherAfter).filter { $0.to == "bai" }.map(\.kind), [.spouse], "the parents' own relation stays")
        d.set("rel", objects: [CharRel(to: "bai", kind: .parent).raw])
        list[2] = d
        Relations.mirror(&list, a: d)
        XCTAssertTrue(Relations.own(BookCharacter(list[0])).filter { $0.to == "jin" }.isEmpty, "dropped on her side, gone on his")
        // his own heading written as dashes, and one marked as a heading
        let f = BookCharacter(["id": .string("x"), "custom": .array([.object(["k": .string("التحصيلات:"), "v": .string("————")]),
                                                                       .object(["k": .string("مسار الدم"), "v": .string("سيد كبير")]),
                                                                       .object(["k": .string("ألقاب"), "v": .string(""), "h": .bool(true)])])])
        XCTAssertEqual(Relations.fields(f), [Relations.Field(key: "التحصيلات", value: "", heading: true),
                                             Relations.Field(key: "مسار الدم", value: "سيد كبير", heading: false),
                                             Relations.Field(key: "ألقاب", value: "", heading: true)])
    }

    // MARK: the lines between scenes (his note on ملوك الروايات; the server's copies and the phone's old ones had none)

    func testLinesAreNeverParagraphs() {
        let m = SceneLines.mark
        let s = SceneLines.split([m, "أ", "ب", m, m, "ج", m, "د", m])
        XCTAssertEqual(s.paras, ["أ", "ب", "ج", "د"])
        XCTAssertEqual(s.breaks, [2, 3])
    }

    /// The site's page changed since the copy was saved (a word fixed, a paragraph added): each line stays by its words.
    func testLinesFindTheirPlaceInAnotherCopy() {
        let page = ["ملاحظة المترجم", "أ", "ب مصححة", "ج", "د"], saved = ["أ", "ب", "ج", "د"]
        XCTAssertEqual(SceneLines.align([3], from: page, to: saved), [2])
        XCTAssertEqual(SceneLines.align([2], from: page, to: saved), [1], "its own words changed: after the ones before it")
        XCTAssertEqual(SceneLines.align([1], from: page, to: saved), [], "a line over the first paragraph separates nothing")
        XCTAssertEqual(SceneLines.align([1, 3], from: saved, to: saved), [1, 3])
    }

    /// A copy learns its lines and keeps them when the same text arrives again from somewhere that does not know them; the
    /// copies 2.6.3 saved with a line as a paragraph become text and lines, with the places after them.
    func testKeptTextAndItsLines() throws {
        let db = DB.shared
        let n = Int(db.run("INSERT INTO novels(source,url,title) VALUES('kolnovel','test://lines','x')"))
        defer { db.run("DELETE FROM novels WHERE id=?", [n]) }
        let c = Int(db.run("INSERT INTO chapters(novel,idx,num,title,url) VALUES(?,0,'1','','test://lines/1')", [n]))
        XCTAssertGreaterThan(c, 0)
        let t = ChapterText(title: "", paras: ["أ", "ب", "ج"], removed: 0)
        db.keepText(c, t)
        XCTAssertNil(Novels.shared.stored(c)?.breaks)
        db.keepBreaks(c, [2])
        db.keepText(c, t)
        XCTAssertEqual(Novels.shared.stored(c)?.breaks, [2], "the same text again forgot its lines")
        db.keepText(c, ChapterText(title: "", paras: ["أ", "ب٢", "ج"], removed: 0))
        XCTAssertNil(Novels.shared.stored(c)?.breaks, "another text must not take the old one's lines")

        db.keepText(c, ChapterText(title: "", paras: ["أ", SceneLines.mark, "ب", "ج", SceneLines.mark, "د"], removed: 0))
        db.run("UPDATE chapters SET pos_p=3 WHERE id=?", [c])
        XCTAssertEqual(db.linesOutOfTexts()[c], [1, 4])
        XCTAssertEqual(Novels.shared.stored(c)?.paras, ["أ", "ب", "ج", "د"])
        XCTAssertEqual(Novels.shared.stored(c)?.breaks, [1, 3])
        XCTAssertEqual(Novels.shared.place(in: c)?.p, 2, "the place moved off its words")
    }
}
