import XCTest
import UIKit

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

    /// Selecting words as a reader does (2.6.2, his note: iOS folded «نسخ» behind «›»; nothing should be folded, pages
    /// to swipe between, copy first and read aloud last). The bar shows Jalees's own actions near the words and never on
    /// them, every one a finger wide; «نسخ» is on the first page and «اقرأ من هنا» behind; the pages swipe both ways and
    /// the arrow goes back; «للدفتر» opens its kinds in place and comes back; «نسخ» copies and the bar goes with the
    /// selection. The system's own menu never shows.
    func test44JourneySelectingWords() {
        let web = openReader()
        let at = web.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.42))
        let copy = app.buttons["sel-copy"]
        for _ in 0..<3 where !copy.exists {
            at.press(forDuration: 1.3)
            if copy.waitForExistence(timeout: 3) { break }
            web.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.8)).tap()
            sleep(2)
        }
        guard copy.waitForExistence(timeout: 3) else { shot("j44-no-bar"); XCTFail("no selection bar over the selected words"); return }
        sleep(1)
        shot("j44-bar")
        XCTAssertEqual(app.menuItems.count, 0, "the system's menu showed with the bar")
        // where it is: wholly on the screen, and off the selected words (the bar is 8 points over its buttons, 18 under;
        // the words chosen are where the page says, not always under the finger)
        let f = copy.frame
        XCTAssertTrue(onScreen(copy), "the bar is off the screen")
        let anchor = app.descendants(matching: .any)["sel-anchor"].firstMatch
        let span = ((anchor.value as? String) ?? "").split(separator: ",").compactMap { Double($0) }
        if span.count == 2 {
            let barTop = f.minY - 8, barBottom = f.maxY + 18
            XCTAssertTrue(barBottom <= span[0] - 4 || barTop >= span[1] + 4, "the bar is on the selected words (\(span) and \(barTop)…\(barBottom))")
        } else {
            XCTFail("the bar does not say where the words are")
        }
        // the first page: what is used most, each a finger wide
        for id in ["sel-highlight", "sel-copy", "sel-note", "sel-notebook", "sel-replace"] {
            let b = app.buttons[id]
            XCTAssertTrue(b.exists && b.isHittable, "\(id) is not on the first page")
            if b.exists {
                XCTAssertGreaterThanOrEqual(b.frame.height, 44, "\(id) is smaller than a finger")
                XCTAssertGreaterThanOrEqual(b.frame.width, 44, "\(id) is narrower than a finger")
            }
        }
        let aloud = app.buttons["sel-aloud"], lookup = app.buttons["sel-lookup"]
        XCTAssertFalse(aloud.exists && aloud.isHittable, "«اقرأ من هنا» is on the first page (it goes last)")
        // the next page, swiped the way an Arabic book turns (to the right)
        copy.swipeRight()
        sleep(1)
        XCTAssertTrue(lookup.waitForExistence(timeout: 3) && lookup.isHittable, "a swipe did not bring the second page")
        XCTAssertFalse(copy.exists && copy.isHittable, "the first page stayed after the swipe")
        shot("j44-page2")
        // on to the last page with the arrow (how many pages depends on his named colours): «اقرأ من هنا» is there, last
        let next = app.buttons["sel-next"], prev = app.buttons["sel-prev"]
        var n = 0
        while !(aloud.exists && aloud.isHittable) && n < 6 && next.exists && next.isHittable { next.tap(); sleep(1); n += 1 }
        XCTAssertTrue(aloud.exists && aloud.isHittable, "«اقرأ من هنا» is not on the last page")
        XCTAssertFalse(next.exists && next.isHittable, "a page after «اقرأ من هنا»")
        shot("j44-last")
        // back to the first page with the other arrow
        n = 0
        while !(copy.exists && copy.isHittable) && n < 6 && prev.exists && prev.isHittable { prev.tap(); sleep(1); n += 1 }
        XCTAssertTrue(copy.exists && copy.isHittable, "the arrows did not come back to the first page")
        // «للدفتر»: its kinds in place, and back
        tap(app.buttons["sel-notebook"], "«للدفتر»")
        sleep(1)
        let quote = app.buttons["sel-kind:quote"]
        XCTAssertTrue(quote.waitForExistence(timeout: 2) && quote.isHittable, "«للدفتر» did not show its kinds")
        shot("j44-kinds")
        tap(app.buttons["sel-kinds-back"], "back from the kinds")
        sleep(1)
        XCTAssertTrue(copy.exists && copy.isHittable, "back from the kinds did not show the first page")
        // «نسخ»: the words copied, the bar gone with the selection
        tap(copy, "«نسخ»")
        XCTAssertTrue(app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "انتسخ النص")).firstMatch.waitForExistence(timeout: 3),
                      "nothing said the text was copied")
        sleep(1)
        XCTAssertFalse(copy.exists && copy.isHittable, "the bar stayed after copying")
        XCTAssertTrue(UIPasteboard.general.hasStrings, "nothing on the pasteboard")
        shot("j44-copied")
        audit("the selection bar")
    }

    /// A character's face (2.6.2, his note: the circle sat oddly high and was awkward to move). The circle is in the
    /// middle of its area, a finger wide or more; the picture moves under it and settles back so the circle is always
    /// full; a pinch zooms; «تم» gives a square cut no larger than 520.
    func test45JourneyFaceCircle() {
        app.terminate()
        app.launchArguments += ["-JaleesRoute", "facecrop", "-JaleesSilent"]
        app.launch()
        let area = app.descendants(matching: .any)["face-crop"].firstMatch
        guard area.waitForExistence(timeout: 15) else { shot("j45-no-crop"); XCTFail("the face circle did not open"); return }
        sleep(2)
        shot("j45-circle")
        func state() -> (full: Bool, d: CGFloat, cx: CGFloat, cy: CGFloat) {
            let v = (area.value as? String) ?? ""
            let parts = v.split(separator: " ")
            let d = CGFloat(Double(parts.first { $0.hasPrefix("d") }?.dropFirst() ?? "") ?? 0)
            let c = (parts.first { $0.hasPrefix("c") }?.dropFirst() ?? "").split(separator: ",").map { CGFloat(Double($0) ?? 0) }
            return (v.hasPrefix("full"), d, c.first ?? 0, c.count > 1 ? c[1] : 0)
        }
        let s0 = state()
        let f = area.frame
        XCTAssertTrue(s0.full, "the picture does not fill the circle when it opens")
        XCTAssertGreaterThanOrEqual(s0.d, 200, "the circle is small (\(s0.d))")
        XCTAssertEqual(s0.cx, f.width / 2, accuracy: 2, "the circle is not in the middle across")
        XCTAssertEqual(s0.cy, f.height / 2, accuracy: 2, "the circle is not in the middle up and down (his note: it sat oddly high)")
        XCTAssertTrue(f.minY > 40 && f.maxY < app.frame.maxY - 60, "the circle's area runs under the title or the button")
        // the picture dragged far to one side: it settles back with the circle full
        area.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.98, dy: 0.5)))
        sleep(1)
        XCTAssertTrue(state().full, "dragged away, the picture left part of the circle empty")
        // a pinch out and in
        area.pinch(withScale: 2.2, velocity: 2)
        sleep(1)
        XCTAssertTrue(state().full, "after zooming in, the circle is not full")
        area.pinch(withScale: 0.3, velocity: -2)
        sleep(1)
        XCTAssertTrue(state().full, "zoomed out past the circle, the picture did not come back to fill it")
        shot("j45-moved")
        tap(button("تم"), "«تم»")
        let result = app.staticTexts["face-result"]
        XCTAssertTrue(result.waitForExistence(timeout: 4), "«تم» gave nothing")
        let size = result.label.split(separator: "x").compactMap { Int($0) }
        XCTAssertEqual(size.count, 2, "the cut's size: \(result.label)")
        if size.count == 2 {
            XCTAssertEqual(size[0], size[1], "the cut is not square: \(result.label)")
            XCTAssertLessThanOrEqual(size[0], 520, "the cut is larger than a face needs: \(result.label)")
            XCTAssertGreaterThanOrEqual(size[0], 100, "the cut is tiny: \(result.label)")
        }
        shot("j45-cut")
    }

    /// «من النت» (2.6.2, his note): the search opens with the character's name typed; a long press on a small preview
    /// says to open it first, a long press on a picture (even under something laid over it) takes it. A page of the
    /// walk's own stands in for the search (the build machine's walk has no internet).
    func test46JourneyPictureFromTheWeb() {
        app.terminate()
        app.launchArguments += ["-JaleesRoute", "webpic-local", "-JaleesSilent"]
        app.launch()
        let field = app.textFields["web-pic-query"]
        guard field.waitForExistence(timeout: 15) else { shot("j46-no-picker"); XCTFail("«من النت» did not open"); return }
        XCTAssertEqual(field.value as? String, "فانغ يوان القس المجنون", "the search is not the character's name")
        sleep(3)
        shot("j46-picker")
        let page = app.webViews.firstMatch
        XCTAssertTrue(page.exists, "no page in the picker")
        // the small preview (90 points, 20 from the top-left of the page)
        let pf = page.frame
        page.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: 65, dy: 65)).press(forDuration: 1.0)
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "مصغّرة")).firstMatch.waitForExistence(timeout: 3),
                      "a small preview was taken as the picture")
        // the big one, under a layer laid over it (the way image searches cover their pictures)
        page.coordinate(withNormalizedOffset: .zero).withOffset(CGVector(dx: 170, dy: 130 + 150)).press(forDuration: 1.0)
        let result = app.staticTexts["face-result"]
        XCTAssertTrue(result.waitForExistence(timeout: 6), "a long press on the picture gave nothing (page \(pf))")
        XCTAssertEqual(result.label, "400x400", "the picture taken is not the one pressed")
        shot("j46-taken")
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
