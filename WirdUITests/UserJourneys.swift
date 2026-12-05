import XCTest

/// Using Jalees as a person does (2.6, his order: a whole part of the tests uses the app like a real user, to find the
/// flaws reading the code never shows). Long journeys across screens, and a run of random steps from a fixed seed. After
/// every step the walk reads the app's own audit (Wird/App/Audit.swift): the carousel draws the library's list, nothing
/// points at a book that is gone, no sheet was asked for and lost. Counts are read on one screen and checked on another.
extension FlowTests {

    // MARK: what every journey uses

    /// The app agrees with itself after this step. A change still settling (an animation, a list being read) gets a few
    /// seconds; a fault that stays fails the step, with its words and a picture.
    func audit(_ step: String, file: StaticString = #filePath, line: UInt = #line) {
        let probe = app.descendants(matching: .any)["jalees-audit"].firstMatch
        var seen = ""
        for _ in 0..<10 {
            if probe.exists {
                seen = (probe.value as? String) ?? ""
                if seen == "ok" { return }
            }
            usleep(500_000)
        }
        shot("audit-" + String(step.replacingOccurrences(of: " ", with: "-").prefix(40)))
        XCTFail("after «\(step)»: \(seen.isEmpty ? "the audit could not be read" : seen)", file: file, line: line)
    }

    var carousel: XCUIElement { app.otherElements.matching(NSPredicate(format: "label BEGINSWITH %@", "مكتبتك")).firstMatch }

    /// the middle book's own words under the carousel (an empty place has none)
    var middleWords: XCUIElement {
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@ OR label BEGINSWITH %@ OR label BEGINSWITH %@",
                                         "تابع", "ابدأ", "العودة")).firstMatch
    }

    /// back from a page: the edge swipe (Arabic: from the right edge); a page still there after it is closed by its own
    /// «المكتبة» at the top, as a person would (build 104: the swipe left the page open once, and the steps after it
    /// worked on the hidden library under it)
    func edgeBack() {
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.99, dy: 0.5))
            .press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.3, dy: 0.5)))
        sleep(2)
        let top = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "المكتبة")).allElementsBoundByIndex
            .filter { $0.exists && $0.isHittable && $0.frame.minY < 300 }
        if let back = top.first { back.tap(); sleep(2) }
    }

    /// the library in front (its header's view menu can be tapped)
    var libraryInFront: Bool { let b = button("طريقة العرض"); return b.exists && b.isHittable }

    /// The library's look from its header menu: «دائري», «رفوف» or «شبكة».
    @discardableResult
    func libraryView(_ name: String) -> Bool {
        if !libraryInFront { edgeBack() }
        XCTAssertTrue(libraryInFront, "the library is in front before its view menu")
        guard tap(button("طريقة العرض"), "the library's view menu") else { return false }
        sleep(1)
        let ok = tap(buttonStarting(name), "«\(name)»")
        sleep(2)
        return ok
    }

    /// The library's books by its «عرض:» menu: «المحمّلة», «كل الكتب»…
    @discardableResult
    func libraryShows(_ name: String) -> Bool {
        if !libraryInFront { edgeBack() }
        guard tap(app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "عرض:")).firstMatch, "the «عرض» menu") else { return false }
        sleep(1)
        let ok = tap(buttonStarting(name), "«\(name)»")
        sleep(2)
        return ok
    }

    /// The shelf's own count of its books («7 كتب»), nil when it isn't on screen.
    func shelfCount() -> Int? {
        let t = app.staticTexts.matching(NSPredicate(format: "label MATCHES %@", "^[0-9]+ (كتب|كتابًا)$")).firstMatch
        guard t.waitForExistence(timeout: 3) else { return nil }
        return Int(t.label.split(separator: " ").first ?? "")
    }

    /// A notebook kind's count as its tile says it (its value).
    func kindCount(_ kind: String) -> Int? {
        let tile = app.buttons["nb-kind-" + kind]
        guard tile.waitForExistence(timeout: 4) else { return nil }
        return Int((tile.value as? String) ?? "")
    }

    /// On a book's page (a web novel's or a book's): its way out of the library, then its confirmation.
    @discardableResult
    func removeFromItsPage() -> Bool {
        let novel = buttonStarting("حذف من المكتبة"), book = buttonStarting("حذف الكتاب")
        if novel.waitForExistence(timeout: 3) {
            reveal(novel)
            guard tap(novel, "«حذف من المكتبة»") else { return false }
            sleep(2)
            return tap(app.buttons["remove-confirm"], "«احذف من المكتبة» in its sheet")
        }
        reveal(book)
        guard tap(book, "«حذف الكتاب»") else { return false }
        sleep(1)
        return tap(app.buttons.matching(NSPredicate(format: "label == %@", "حذف")).firstMatch, "«حذف» in its question")
    }

    // MARK: the journeys

    /// Looking through the library the ways he does: the covers swiped both ways, a book's page and back, the shelves (a
    /// book from a spine and back), the grid, «المحمّلة» and back to every book. The audit after each step.
    func test40JourneyBrowsingTheLibrary() {
        tab("المكتبة")
        if !carousel.waitForExistence(timeout: 4) { libraryView("دائري") }
        guard carousel.waitForExistence(timeout: 6) else { XCTFail("no carousel"); return }
        audit("the library opened")
        for (i, left) in [true, true, false, true, false].enumerated() {
            if left { carousel.swipeLeft() } else { carousel.swipeRight() }
            sleep(1)
            XCTAssertTrue(middleWords.waitForExistence(timeout: 3), "a book in the middle with its words after swipe \(i + 1)")
            audit("swipe \(i + 1)")
        }
        carousel.swipeUp()
        sleep(3)
        shot("j40-page")
        audit("a book's page over the library")
        edgeBack()
        audit("back from the book's page")
        XCTAssertTrue(libraryInFront, "back on the library after the book's page")
        XCTAssertTrue(carousel.exists && carousel.isHittable, "the carousel in front after the book's page")

        if libraryView("رفوف") {
            shot("j40-shelf")
            audit("the shelf")
            let before = shelfCount()
            XCTAssertNotNil(before, "the shelf says how many books it holds")
            let spine = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "shelf-book-")).firstMatch
            if tap(spine, "a book on the shelf") {
                sleep(3)
                shot("j40-page-from-shelf")
                audit("a book's page from the shelf")
                edgeBack()
                audit("back on the shelf")
                XCTAssertEqual(shelfCount(), before, "the shelf's count after a book's page")
            }
        }
        if libraryView("شبكة") {
            shot("j40-grid")
            audit("the grid")
        }
        libraryView("دائري")
        audit("the carousel again")
        // («المحمّلة» is listed only while a novel has chapters on the phone: the walk before took that one out)
        if libraryShows("أقرأه الآن") {
            shot("j40-reading-now")
            audit("only the books being read")
            libraryShows("كل الكتب")
            audit("every book again")
        }
    }

    /// Taking a book out of the library and changing his mind: from its page on the shelf, the shelf counts one less and
    /// stays whole; the undo puts it back and the count with it. Then on the carousel: the middle book's page, out, the
    /// carousel whole while swiping, the undo.
    func test41JourneyRemovingAndUndoing() {
        tab("المكتبة")
        guard libraryView("رفوف") else { return }
        guard let before = shelfCount() else { XCTFail("the shelf's count"); return }
        let spine = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "shelf-book-")).firstMatch
        guard tap(spine, "a book on the shelf") else { return }
        sleep(3)
        guard removeFromItsPage() else { return }
        sleep(2)
        shot("j41-shelf-after-removal")
        XCTAssertEqual(shelfCount(), before - 1, "the shelf counts one book less")
        let undo = button("تراجع")
        if undo.waitForExistence(timeout: 3) {
            undo.tap()
            sleep(2)
            shot("j41-shelf-undone")
            XCTAssertEqual(shelfCount(), before, "the undo puts the book back on the shelf")
        } else {
            XCTFail("the undo was gone before a person could reach it")
        }
        audit("the shelf after the undo")

        libraryView("دائري")
        guard carousel.waitForExistence(timeout: 6) else { XCTFail("no carousel"); return }
        carousel.swipeUp()
        sleep(3)
        guard removeFromItsPage() else { return }
        sleep(2)
        audit("the carousel after a removal")
        XCTAssertTrue(middleWords.waitForExistence(timeout: 3), "a book in the middle after the removal")
        let back = button("تراجع")
        if back.waitForExistence(timeout: 2) { back.tap(); sleep(2) }
        carousel.swipeLeft()
        sleep(1)
        audit("the carousel after the undo and a swipe")
    }

    /// Keeping a quote and changing his mind: the quotes tile counts it, its list shows it, deleting it counts one less,
    /// the undo brings it back. The counts are read on the tile, the actions done in the list.
    func test42JourneyKeepingAQuote() {
        tab("دفتري")
        sleep(1)
        let before = kindCount("quote") ?? 0
        audit("the notebook")
        guard tap(app.buttons["nb-add"], "the notebook's +") else { return }
        sleep(1)
        guard tap(button("اقتباس"), "a new quote", timeout: 10) else { return }
        sleep(1)
        let pick = app.descendants(matching: .any)["pickBook"].firstMatch
        if tap(pick, "choose the book") {
            sleep(1)
            tap(button("لكنود"), "the book لكنود")
            sleep(1)
        }
        let words = "اقتباس رحلة المستخدم"
        let text = app.textViews.firstMatch
        guard tap(text, "the quote's text") else { return }
        text.typeText(words)
        guard tap(button("حفظ"), "save") else { return }
        sleep(2)
        audit("a quote kept")
        XCTAssertEqual(kindCount("quote"), before + 1, "the quotes tile counts the new one")
        guard tap(app.buttons["nb-kind-quote"], "the quotes") else { return }
        sleep(2)
        let row = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", words)).firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 4), "the quotes list shows it")
        // a long press: its menu, delete
        row.press(forDuration: 1.2)
        sleep(1)
        shot("j42-row-menu")
        guard tap(app.buttons.matching(NSPredicate(format: "label == %@", "حذف")).firstMatch, "«حذف» in its menu") else { return }
        sleep(1)
        let gone = !(row.exists && row.isHittable)
        let undo = button("تراجع")
        if undo.waitForExistence(timeout: 3) { undo.tap(); sleep(2) } else { XCTFail("no undo for a deleted quote") }
        XCTAssertTrue(gone, "the quote left the list")
        XCTAssertTrue(row.waitForExistence(timeout: 4), "the undo brought the quote back")
        audit("the quote back")
        tap(app.buttons["nb-back"], "back to the notebook's home")
        sleep(1)
        XCTAssertEqual(kindCount("quote"), before + 1, "the tile counts it again")
    }

    /// A run of random steps from a fixed seed (the same run every build, so a fault can be walked again): tabs of both
    /// groups, the covers swiped, books' pages opened and left, lists opened and closed, pages scrolled. Jalees must stay
    /// open and agree with itself after every step. The steps go to random-run.txt next to the pictures.
    func test43RandomUse() {
        var seed: UInt64 = 2026_12_05
        func next(_ n: Int) -> Int {
            seed = seed &* 6364136223846793005 &+ 1442695040888963407
            return Int((seed >> 33) % UInt64(max(1, n)))
        }
        let mainTabs = ["المكتبة", "دفتري", "إنجازاتي", "الإعدادات"]
        let novelTabs = ["تصفّح", "التحديثات", "التحميلات", "السجل"]
        var log: [String] = []
        func say(_ s: String) { log.append(s) }
        func pick(_ group: [String]) {
            if let open = group.map({ self.button($0) }).first(where: { $0.exists && $0.isHittable }) { open.tap(); sleep(1) }
            let t = group[next(group.count)]
            let b = self.button(t)
            if b.exists && b.isHittable { say("  tab " + t); b.tap(); sleep(1) }
        }
        func leaveOverlays() {
            // whatever a step left open (a sheet, a menu, the keyboard): closed the way a person would
            if app.keyboards.firstMatch.exists { app.swipeDown(velocity: .fast); usleep(500_000) }
            let close = app.buttons.matching(NSPredicate(format: "label == %@ OR label == %@", "إغلاق", "إلغاء")).firstMatch
            if close.exists && close.isHittable { close.tap(); sleep(1) }
        }
        let steps: [(String, () -> Void)] = [
            // a folded group shows one round button (the tab it was left at): it opens the group, then a tab of it
            ("a tab of Jalees", { pick(mainTabs) }),
            ("a tab of the novels", { pick(novelTabs) }),
            ("swipe the covers", {
                guard self.carousel.exists && self.carousel.isHittable else { return }
                if next(2) == 0 { self.carousel.swipeLeft() } else { self.carousel.swipeRight() }
            }),
            ("a book's page and back", {
                guard self.carousel.exists && self.carousel.isHittable else { return }
                self.carousel.swipeUp(); sleep(2); self.edgeBack()
            }),
            ("scroll the page", { if next(2) == 0 { self.app.swipeUp() } else { self.app.swipeDown() } }),
            ("a notebook kind and back", {
                let kinds = ["quote", "mark", "thought", "word", "char"]
                let tile = self.app.buttons["nb-kind-" + kinds[next(kinds.count)]]
                guard tile.exists && tile.isHittable else { return }
                tile.tap(); sleep(1)
                let back = self.app.buttons["nb-back"]
                if back.exists { back.tap() }
            }),
            ("the library's look", {
                guard self.libraryInFront else { return }
                let looks = ["دائري", "رفوف", "شبكة", "دائري"]
                let l = looks[next(looks.count)]; say("  look " + l); self.libraryView(l)
            }),
            ("a settings topic and back", {
                let row = self.app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "المظهر")).firstMatch
                guard self.app.staticTexts["الإعدادات"].exists, row.exists, row.isHittable else { return }
                row.tap(); sleep(1); self.edgeBack()
            }),
        ]
        for i in 1...90 {
            let s = steps[next(steps.count)]
            say("\(i) \(s.0)")
            s.1()
            usleep(600_000)
            if app.state != .runningForeground {
                XCTFail("Jalees closed after step \(i) (\(s.0)): " + log.suffix(6).joined(separator: " / "))
                break
            }
            leaveOverlays()
            audit("random step \(i): \(s.0)")
        }
        shot("j43-random-end")
        // as it was, for the walk after this one: Jalees's group, the library, the carousel
        if let open = mainTabs.map({ button($0) }).first(where: { $0.exists && $0.isHittable }) { open.tap(); sleep(1) }
        if button("المكتبة").exists { button("المكتبة").tap(); sleep(1) }
        if button("طريقة العرض").exists { libraryView("دائري") }
        if let d = Self.dir { try? log.joined(separator: "\n").write(to: d.appendingPathComponent("random-run.txt"), atomically: true, encoding: .utf8) }
    }
}
