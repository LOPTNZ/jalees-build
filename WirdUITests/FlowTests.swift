import XCTest

/// Walks the app the way the owner uses it, across screens (the paths that broke before), keeping a picture of each
/// step. Pictures go to the folder in the SHOTS environment value (set with TEST_RUNNER_SHOTS on the build machine)
/// and into the test results. Tests run in name order on one install: the demo library first, then what they add.
final class FlowTests: XCTestCase {
    var app: XCUIApplication!
    /// how many times longer things are waited for: an Intel build machine once took 19 s to answer whether a page was there
    #if arch(x86_64)
    static let slow = 4.0
    #else
    static let slow = 1.0
    #endif
    static var dir: URL? { ProcessInfo.processInfo.environment["SHOTS"].map { URL(fileURLWithPath: $0) } }

    override func setUp() {
        continueAfterFailure = true
        app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(ar)", "-AppleLocale", "ar_SA"]
        // the app writes down its own late frames next to the marks (StallWatch)
        if let d = Self.dir { app.launchEnvironment["JALEES_STALLS"] = d.appendingPathComponent("stalls.txt").path }
        // (what is offered for a few seconds is offered for longer on a machine that takes several to find a button)
        // (much longer: a tap on «تراجع» came 65 s after the removal, with a look at the carousel and two swipes in between)
        if Self.slow > 1 { app.launchEnvironment["JALEES_SLOW"] = String(Int(Self.slow * 6)) }
        app.launch()
        _ = app.buttons["المكتبة"].waitForExistence(timeout: 15)
        sleep(3) // the splash
    }

    // MARK: helpers

    func shot(_ name: String) {
        let s = XCUIScreen.main.screenshot()
        let a = XCTAttachment(screenshot: s)
        a.name = name
        a.lifetime = .keepAlways
        add(a)
        if let d = Self.dir {
            try? FileManager.default.createDirectory(at: d, withIntermediateDirectories: true)
            try? s.pngRepresentation.write(to: d.appendingPathComponent(name + ".png"))
        }
    }

    @discardableResult
    func tap(_ e: XCUIElement, _ what: String, timeout: Double = 6) -> Bool {
        guard e.waitForExistence(timeout: timeout) else { XCTFail("not found: \(what)"); return false }
        // (isHittable is only asked of an element on screen: off it, in a row that scrolls sideways, it fails the test)
        if !onScreen(e) || !e.isHittable { sleep(1) }
        e.tap()
        return true
    }

    /// The whole element inside the screen (its frame, not isHittable, which fails for one off the screen sideways).
    func onScreen(_ e: XCUIElement) -> Bool {
        guard e.exists else { return false }
        let f = e.frame, w = app.frame
        return !f.isEmpty && f.minX >= w.minX - 1 && f.maxX <= w.maxX + 1 && f.minY >= w.minY && f.maxY <= w.maxY
    }

    /// Drags a row that scrolls sideways, at the height of `y` (0…1 of the screen), until `e` is wholly on screen. When
    /// `e` is not built yet (a lazy row), the row is dragged the way its later items are (right, in Arabic), then back.
    func dragRow(until e: XCUIElement, y: CGFloat, tries: Int = 8) {
        var n = 0
        while !onScreen(e) && n < tries {
            // off the left edge: drag the row to the right; off the right edge: to the left
            let left = e.exists ? e.frame.midX < app.frame.midX : n < tries / 2
            let yy = max(0.05, min(0.95, e.exists && e.frame.height > 0 ? e.frame.midY / app.frame.height : y))
            let from = app.coordinate(withNormalizedOffset: CGVector(dx: left ? 0.3 : 0.7, dy: yy))
            from.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: left ? 0.8 : 0.2, dy: yy)))
            sleep(1)
            n += 1
        }
    }

    /// The button on screen with this name: on the iPad the tabs are in the sidebar, and the hidden tab bar keeps its own
    /// buttons (never laid out, at infinity), which the first match would be.
    func button(_ label: String) -> XCUIElement {
        let all = app.buttons.matching(NSPredicate(format: "identifier == %@ OR label == %@", label, label))
        let n = all.count
        if n > 1 {
            for i in 0..<n {
                let e = all.element(boundBy: i)
                let f = e.frame
                if !f.isEmpty, f.minX.isFinite, f.minY.isFinite { return e }
            }
        }
        return app.buttons[label].firstMatch
    }

    func buttonStarting(_ prefix: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", prefix)).firstMatch
    }

    /// A moment the build machine's recording is cut at (tools/sim/frames.swift): the name and the time now.
    func mark(_ name: String) {
        guard let d = Self.dir else { return }
        try? FileManager.default.createDirectory(at: d, withIntermediateDirectories: true)
        let f = d.appendingPathComponent("marks.txt")
        let line = "\(name) \(Date().timeIntervalSince1970)\n"
        if let h = try? FileHandle(forWritingTo: f) {
            h.seekToEndOfFile()
            h.write(Data(line.utf8))
            h.closeFile()
        } else {
            try? line.write(to: f, atomically: true, encoding: .utf8)
        }
    }

    /// The page's own back button (the tab bar has a button with the same name, lower down).
    func pageBack() {
        let all = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "المكتبة")).allElementsBoundByIndex.filter { $0.isHittable }
        if let top = all.min(by: { $0.frame.minY < $1.frame.minY }), top.frame.minY < 300 { top.tap() } else { XCTFail("no back button") }
    }

    func tab(_ name: String) { tap(button(name), "tab " + name); sleep(1) }

    /// A chip in a row that scrolls sideways (the notebook's lists): the row is dragged until the chip is on screen.
    func chip(_ label: String) -> XCUIElement {
        let e = buttonStarting(label)
        guard e.waitForExistence(timeout: 4) else { return e }
        dragRow(until: e, y: e.frame.midY / max(1, app.frame.height), tries: 6)
        return e
    }

    /// Scrolls until the element sits clear of the tab bar (a tap under it would land on a tab).
    func reveal(_ e: XCUIElement) {
        var n = 0
        while n < 10 && (!e.exists || e.frame.maxY > app.frame.maxY - 170) { app.swipeUp(velocity: .slow); n += 1 }
    }

    // MARK: flows

    /// Every tab of both groups opens, and coming back to the library keeps it as it was.
    func test01Tabs() {
        shot("ui01-library")
        for (t, n) in [("دفتري", "ui02-notebook"), ("المجتمع", "ui03-progress"), ("الإعدادات", "ui04-settings")] { tab(t); shot(n) }
        tab("تصفّح"); shot("ui05-browse")
        for (t, n) in [("التحديثات", "ui06-updates"), ("التحميلات", "ui07-downloads"), ("السجل", "ui08-history")] { tab(t); shot(n) }
        // the main group is now a round button showing the tab it was left at
        tab("الإعدادات"); tab("المكتبة"); shot("ui09-library-again")
        XCTAssertTrue(button("إضافة كتاب").exists, "the library header is back")
    }

    /// A book typed by hand: + → كتاب واحد → title → save → it shows in the library.
    func test02AddBookByHand() {
        tap(button("إضافة كتاب"), "add")
        tap(app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "كتاب واحد")).firstMatch, "one book")
        sleep(1)
        shot("ui10-form")
        let title = app.textFields["العنوان"].firstMatch
        if tap(title, "title field") {
            title.typeText("كتاب تجربة الواجهة")
            // the page count is required for a book read by pages; ✓ right after typing must keep it
            let pages = app.textFields["صفحات"].firstMatch
            if tap(pages, "pages field") { pages.typeText("240") }
            shot("ui11-form-typed")
            tap(app.buttons["form.save"].firstMatch, "save")
            sleep(2)
            shot("ui12-after-add")
            XCTAssertTrue(app.staticTexts["كتاب تجربة الواجهة"].waitForExistence(timeout: 4), "the new book is in the library")
        }
    }

    /// The middle book: quick progress sheet, then its page (swipe up), its edit form and back.
    func test03BookPage() {
        if tap(button("تحديث التقدم"), "quick progress") {
            sleep(1)
            shot("ui13-quick-progress")
            tap(button("إغلاق"), "close quick progress")
            sleep(1)
        }
        let car = app.otherElements.matching(NSPredicate(format: "label BEGINSWITH %@", "مكتبتك")).firstMatch
        if car.waitForExistence(timeout: 4) { car.swipeUp() } else { app.swipeUp() }
        sleep(2)
        shot("ui14-book-page")
        if tap(button("تعديل الكتاب"), "edit book") {
            sleep(1)
            shot("ui15-edit-form")
            tap(button("إغلاق"), "close form", timeout: UIDevice.current.userInterfaceIdiom == .pad ? 25 : 6)
            sleep(1)
        }
        app.swipeUp()
        shot("ui16-book-page-lower")
        // back: the edge swipe
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.99, dy: 0.5)).press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.3, dy: 0.5)))
        sleep(2)
        shot("ui17-back-to-library")
        XCTAssertTrue(button("طريقة العرض").exists && button("طريقة العرض").isHittable, "the swipe from the edge goes back to the library")
    }

    /// A reading session: start from the library, let it run, end it and save it.
    func test04Session() {
        let go = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@ OR label BEGINSWITH %@", "تابع", "ابدأ")).firstMatch
        guard tap(go, "start reading") else { return }
        sleep(3)
        shot("ui18-session")
        // the session card swipes down to its chip (as Apple Music's player), and the chip brings it back
        mark("session-swipe-down")
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.1)).press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.9)))
        sleep(2)
        shot("ui18b-session-minimised")
        if tap(button("العودة للجلسة"), "back to the session") { sleep(2) }
        if tap(button("إنهاء"), "end") {
            sleep(1)
            shot("ui19-session-end")
            tap(button("حفظ الجلسة"), "save session")
            sleep(2)
            shot("ui20-session-saved")
        }
    }

    /// The notebook: a new quote typed and saved, then searched.
    func test05NotebookQuote() {
        tab("دفتري")
        // adding is the floating + (its menu), the one way in the notebook
        if tap(button("إضافة للدفتر"), "notebook +") { sleep(1) }
        tap(button("اقتباس"), "new quote", timeout: 15)   // (the iPad simulator can be slow to show the menu)
        sleep(1)
        // from the notebook the form asks which book (it no longer guesses the last one read)
        // SwiftUI's Menu is not always a «button» to the test: found by its words among everything on screen
        let pick = app.descendants(matching: .any)["pickBook"].firstMatch
        if tap(pick, "choose the book") {
            sleep(1)
            tap(button("لكنود"), "the book لكنود")
            sleep(1)
        }
        let text = app.textViews.firstMatch
        if tap(text, "quote text") {
            text.typeText("نص اقتباس من اختبار الواجهة")
            shot("ui21-quote-form")
            tap(button("حفظ"), "save quote")
            sleep(2)
            shot("ui22-notebook-after")
            // the saved quote, first in the quotes of every book (a card: a button or its text): its form, then its card
            tap(chip("اقتباسات"), "quotes list")
            sleep(1)
            let row = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", "نص اقتباس من اختبار")).firstMatch
            if tap(row, "the saved quote") {
                sleep(1)
                reveal(buttonStarting("بطاقة الاقتباس"))
                if tap(buttonStarting("بطاقة الاقتباس"), "quote card") {
                    sleep(2)
                    shot("ui22b-quote-card")
                    // its close button (on an iPad the card is a sheet in the middle: a swipe there moves the picture)
                    if button("إغلاق").exists { button("إغلاق").tap() } else { app.swipeDown(velocity: .fast) }
                    sleep(1)
                }
            }
        }
        tap(chip("أفكار"), "thoughts list")
        shot("ui23-thoughts")
        tap(chip("شخصيات"), "characters")
        shot("ui24-characters")
        tap(chip("تظليلات"), "highlights")
        shot("ui25-highlights")
    }

    /// The notebook's floating +: its menu, then a thought from it.
    func test05bNotebookFab() {
        tab("دفتري")
        // 2.6.2 (his note): the floating + at the bottom right on every page of the notebook, the home too
        let fab = app.buttons["nb-add"]
        if fab.waitForExistence(timeout: 4) {
            XCTAssertGreaterThan(fab.frame.midX, app.frame.width * 0.6, "the + is not on the right")
            XCTAssertGreaterThan(fab.frame.midY, app.frame.height * 0.6, "the + is not at the bottom")
        }
        if tap(fab, "the home's floating +") {
            sleep(1)
            shot("ui25b-fab-menu")
            tap(buttonStarting("فكرة"), "thought from the menu")
            sleep(1)
            shot("ui25c-thought-form")
            tap(button("إغلاق"), "close the form")
            sleep(1)
        }
        // in a kind's list the floating + stays: a long press on it adds to that list (quotes here)
        tap(app.buttons["nb-kind-quote"], "the quotes' tile")
        sleep(1)
        XCTAssertTrue(app.buttons["nb-add"].exists, "the + is on the lists too")
        let plus = button("إضافة للدفتر")
        if plus.waitForExistence(timeout: 4) {
            plus.press(forDuration: 0.9)
            sleep(1)
            shot("ui25c2-fab-hold")
            XCTAssertTrue(app.staticTexts["إضافة اقتباس"].waitForExistence(timeout: 3) || app.navigationBars["إضافة اقتباس"].exists, "hold opens a new quote")
            tap(button("إغلاق"), "close the held form")
        }
    }

    /// A book page's card and PDF summary.
    func test05cCardAndPDF() {
        let car = app.otherElements.matching(NSPredicate(format: "label BEGINSWITH %@", "مكتبتك")).firstMatch
        if car.waitForExistence(timeout: 4) { car.swipeUp() } else { app.swipeUp() }
        sleep(2)
        // 2.5.1 (his note): the book card and the PDF summary are one «ملخص الكتاب», kept as a PDF or as pictures
        XCTAssertFalse(buttonStarting("بطاقة الكتاب").exists, "the card is no longer a separate option")
        // (a web novel's page says «ملخص الرواية», 2.6.2)
        let summary = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@ OR label BEGINSWITH %@", "ملخص الكتاب", "ملخص الرواية")).firstMatch
        reveal(summary)
        if tap(summary, "book summary") {
            sleep(3)
            shot("ui25e-pdf")
            XCTAssertTrue(button("صور").exists, "the summary can be kept as pictures")
            tap(button("صور"), "as pictures")
            sleep(1)
            XCTAssertTrue(buttonStarting("أنشئ الصور").exists, "its button says pictures")
            shot("ui25d-summary-pictures")
            app.swipeUp()
            sleep(1)
            shot("ui25f-pdf-preview")
        }
    }

    /// A novel in the reader: the menu, reading aloud from it, the next paragraph, stopping, closing.
    /// The novel page's main button opens the reader.
    func test08aPageOpensReader() {
        app.terminate()
        app.launchArguments += ["-JaleesRoute", "page"]
        app.launch()
        sleep(5)
        // the visible one: the library tab underneath has the same book's button
        let all = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@ OR label BEGINSWITH %@", "ابدأ القراءة", "تابع القراءة"))
        // (the page first: on a slow machine the library's own button, by the same name, was picked before the page came over
        // it, and the tap fell on nothing)
        let rules = button("قواعد الاستبدال")
        XCTAssertTrue(rules.waitForExistence(timeout: 20 * Self.slow), "the novel's page is not there")
        sleep(1)
        let below = rules.frame.minY
        guard let go = all.allElementsBoundByIndex.first(where: { $0.isHittable && $0.frame.maxY < below }) else { XCTFail("no visible read button"); shot("ui40-no-reader"); return }
        go.tap()
        sleep(4)
        shot("ui40-reader-open")
        XCTAssertTrue(app.webViews.firstMatch.waitForExistence(timeout: 6 * Self.slow), "the reader's page is not there")
        // with its buttons showing, the page pulled down closes the reader (as Apple Books), back on the novel's page
        if !button("القائمة").waitForExistence(timeout: 2) {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.45)).tap()
            sleep(1)
        }
        mark("reader-pull-close")
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.3)).press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.85)))
        sleep(2)
        shot("ui40b-reader-pulled-closed")
        XCTAssertFalse(button("القائمة").exists, "the reader did not close when pulled down")
    }

    func test08ReaderAloud() {
        app.terminate()
        app.launchArguments += ["-JaleesRoute", "reader", "-JaleesSilent"]
        app.launch()
        sleep(6)
        // the reader's buttons show with a tap on the text (they may be showing already)
        if !button("القائمة").waitForExistence(timeout: 2) {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.4)).tap()
            sleep(1)
        }
        if tap(button("القائمة"), "reader menu") {
            sleep(1)
            shot("ui41-reader-menu")
            tap(buttonStarting("القراءة الصوتية"), "read aloud")
            sleep(4)
            shot("ui42-read-aloud")
            tap(button("الفقرة التالية"), "next paragraph")
            sleep(3)
            shot("ui43-read-aloud-next")
            tap(button("خيارات القراءة الصوتية"), "read aloud options")
            sleep(1)
            shot("ui44-read-aloud-options")
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.15)).tap()
            sleep(1)
            tap(button("إيقاف القراءة الصوتية"), "stop reading aloud")
            sleep(1)
        }
        // the controls come with a tap (one tap may hide them if stopping showed them)
        for _ in 0..<3 where !button("إغلاق").exists {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
            sleep(1)
        }
        tap(button("إغلاق"), "close the reader")
        sleep(2)
        shot("ui45-after-reader")
    }

    /// The animations: opening and closing books from the carousel, the tabs, the notebook's + held down. The build
    /// machine records the screen and cuts each marked moment into a sheet of frames.
    func test09Transitions() {
        tab("المكتبة")
        sleep(2)
        mark("open-book")
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.40)).tap()
        sleep(2)
        shot("ui50-book-open")
        mark("close-book")
        pageBack()
        sleep(2)
        shot("ui51-back")
        mark("carousel-swipe")
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.75, dy: 0.40)).press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.25, dy: 0.40)))
        sleep(2)
        // a finger put down and moved slowly, held, as the owner does: the first move must glide, not jump a book
        mark("carousel-slow")
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.3, dy: 0.40)).press(forDuration: 0.15, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.7, dy: 0.40)),
                                                                              withVelocity: XCUIGestureVelocity(rawValue: 260), thenHoldForDuration: 0.4)
        sleep(2)
        mark("open-second")
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.40)).tap()
        sleep(2)
        shot("ui52-second-open")
        mark("close-second")
        pageBack()
        sleep(2)
        shot("ui53-second-back")
        mark("tab-notebook")
        tab("دفتري")
        mark("tab-progress")
        tab("المجتمع")
        mark("tab-library")
        tab("المكتبة")
        sleep(1)
        // Bookly's way: swipe the cover up to open the book in place, pull its page down to close it
        mark("swipe-up-open")
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.45)).press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.12)))
        sleep(2)
        shot("ui55-swipe-opened")
        mark("pull-down-close")
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.3)).press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.9)))
        sleep(2)
        shot("ui56-pulled-closed")
        // a short swipe up is not enough: back to the library
        mark("swipe-up-cancel")
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.45)).press(forDuration: 0.3, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.40)), withVelocity: .slow, thenHoldForDuration: 0.2)
        sleep(2)
        shot("ui57-short-swipe")
        tab("دفتري")
        sleep(1)
        mark("fab-hold")
        let plus = app.buttons["إضافة للدفتر"].firstMatch
        if plus.waitForExistence(timeout: 4) { plus.press(forDuration: 0.6) } else { XCTFail("no + in the notebook") }
        sleep(2)
        shot("ui54-fab-hold-form")
    }

    /// إنجازاتي: goals with the achievements, then stats with the charts.
    func test06Progress() {
        tab("المجتمع")
        tap(button("زد"), "daily goal +")
        shot("ui26-goals")
        app.swipeUp(); app.swipeUp()
        shot("ui27-achievements")
        tap(button("أنقص"), "daily goal −", timeout: 2)
        app.swipeDown(); app.swipeDown(); app.swipeDown()
        // (its name inside «المجتمع», 2.7)
        tap(button("إحصائياتي"), "stats")
        sleep(1)
        shot("ui28-stats")
        tap(button("30 يومًا"), "30 days")
        shot("ui29-stats-30")
        app.swipeUp()
        shot("ui30-stats-lower")
        app.swipeUp(); app.swipeUp()
        shot("ui31-stats-bottom")
    }

    /// Settings: dark, light, an accent, a bigger text size, and back.
    func test07Settings() {
        tab("الإعدادات")
        shot("ui31b-settings-root")
        // settings are pages now: the look's controls are one row down
        tap(buttonStarting("المظهر"), "look page")
        sleep(1)
        tap(button("فاتح"), "light")
        sleep(1)
        shot("ui32-settings-light")
        tap(button("نيلي"), "indigo")
        tap(button("كبير"), "large text")
        sleep(1)
        shot("ui33-settings-indigo-large")
        tab("المكتبة")
        shot("ui34-library-light-indigo")
        tab("الإعدادات")
        // the tab keeps its page; if it came back at its root, the look page again
        if !button("زمردي").waitForExistence(timeout: 2) { tap(buttonStarting("المظهر"), "look page again"); sleep(1) }
        tap(button("زمردي"), "teal")
        tap(button("متوسط"), "medium text")
        tap(button("حسب الجهاز"), "system")
        settingsBack()
        // design 2.5: seven topics (the session, the reminder and the notebook's settings are «القراءة والدفتر»; the
        // privacy and the data one page)
        tap(buttonStarting("القراءة والدفتر"), "reading page")
        sleep(1)
        shot("ui35-settings-lower")
        settingsBack()
        tap(buttonStarting("الخصوصية والبيانات"), "data page")
        sleep(1)
        shot("ui36-settings-data")
        settingsBack()
        // the search: a word about a setting finds it, and its page opens at it
        let field = app.textFields["ابحث في الإعدادات"].firstMatch
        if tap(field, "settings search") {
            field.typeText("اشعار")
            sleep(1)
            shot("ui36b-settings-search")
            if tap(buttonStarting("ذكّرني بالقراءة"), "the reminder found") {
                sleep(2)
                shot("ui36c-settings-found")
                settingsBack()
            }
            if app.buttons["مسح"].firstMatch.exists { app.buttons["مسح"].firstMatch.tap() }
        }
    }

    /// Back from a settings page on the phone (on the iPad the page sits beside the topics, with no bar).
    func settingsBack() {
        let b = app.navigationBars.buttons.firstMatch
        if b.waitForExistence(timeout: 2) { b.tap() }
        sleep(1)
    }

    // MARK: the owner's notes after 2.1.3, one walk each (2.2)

    /// The reader opened on the sample novel, its buttons hidden.
    func openReader() -> XCUIElement {
        app.terminate()
        app.launchArguments += ["-JaleesRoute", "reader", "-JaleesSilent"]
        app.launch()
        sleep(6)
        let web = app.webViews.firstMatch
        XCTAssertTrue(web.waitForExistence(timeout: 20 * Self.slow), "the reader's page is not there")
        // (the first page of a simulator just made takes a minute to draw, and taps before it are lost)
        _ = web.staticTexts.firstMatch.waitForExistence(timeout: 30 * Self.slow)
        return web
    }

    /// The chapter the reader says it is in: its bottom pill «4 من 40», shown with its buttons.
    func readerChapter() -> Int? {
        let pill = app.staticTexts.matching(NSPredicate(format: "label MATCHES %@", "^[0-9]+ من [0-9]+$")).firstMatch
        // the buttons show with a tap; a tap that only ends a selection needs one more (the menu button tells)
        // tapped low on the page: a selection (and its menu) sits where the walks hold the text, mid-screen
        for _ in 0..<4 where !button("القائمة").exists {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.74)).tap()
            sleep(2)
        }
        guard pill.waitForExistence(timeout: 3) else { return nil }
        let n = Int(pill.label.split(separator: " ").first ?? "")
        // the buttons go again, so the next swipe reaches the page
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.74)).tap()
        sleep(1)
        return n
    }

    /// One swipe is one chapter each way (it took two forward, and back skipped one), and the reader knows where it is.
    func test10ReaderChapters() {
        let web = openReader()
        guard let start = readerChapter() else { XCTFail("no chapter pill"); shot("ui60-no-pill"); return }
        mark("chapter-forward")
        web.swipeRight()
        sleep(3)
        shot("ui60-chapter-forward")
        XCTAssertEqual(readerChapter(), start + 1, "one swipe forward is one chapter")
        web.swipeRight()
        sleep(3)
        XCTAssertEqual(readerChapter(), start + 2, "a second swipe forward is one more")
        mark("chapter-back")
        web.swipeLeft()
        sleep(3)
        shot("ui61-chapter-back")
        XCTAssertEqual(readerChapter(), start + 1, "one swipe back is one chapter, not two")
        web.swipeLeft()
        sleep(3)
        XCTAssertEqual(readerChapter(), start, "back where it started")
    }

    /// Text held and dragged sideways is a selection: the chapter stays.
    func test11SelectionKeepsChapter() {
        let web = openReader()
        guard let start = readerChapter() else { XCTFail("no chapter pill"); return }
        let from = web.coordinate(withNormalizedOffset: CGVector(dx: 0.55, dy: 0.42))
        from.press(forDuration: 1.3, thenDragTo: web.coordinate(withNormalizedOffset: CGVector(dx: 0.12, dy: 0.44)))
        sleep(2)
        shot("ui62-selection-drag")
        XCTAssertEqual(readerChapter(), start, "a selection dragged sideways changed the chapter")
    }

    /// A rule written without hamza («اخر») catches «آخر» and «آخرها», and shows in the open chapter at once,
    /// reached through the reader's settings (pages with back and «تم»).
    func test12ReplaceRuleLive() {
        let web = openReader()
        XCTAssertTrue(web.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "آخر")).firstMatch.waitForExistence(timeout: 4), "the sample has «آخر»")
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        sleep(1)
        guard tap(button("القائمة"), "reader menu") else { return }
        sleep(1)
        tap(buttonStarting("السمات والإعدادات"), "themes and settings")
        sleep(1)
        tap(buttonStarting("إعدادات القراءة"), "reading settings")
        sleep(1)
        shot("ui63-reading-settings")
        let rules = buttonStarting("قواعد الاستبدال لهذه الرواية")
        var n = 0
        while n < 6 && !(rules.exists && rules.isHittable) { app.swipeUp(velocity: .slow); n += 1 }
        guard tap(rules, "this novel's rules") else { return }
        sleep(1)
        tap(buttonStarting("قاعدة جديدة"), "new rule")
        sleep(1)
        let word = app.textFields["الكلمة"].firstMatch
        if tap(word, "the word") { word.typeText("اخر") }
        let to = app.textFields["تصير"].firstMatch
        if tap(to, "what it becomes") { to.typeText("زمرد") }
        shot("ui64-rule-typed")
        tap(button("تم"), "done")
        sleep(3)
        shot("ui65-rule-on-page")
        XCTAssertTrue(web.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "زمرد")).firstMatch.waitForExistence(timeout: 6),
                      "the rule did not show in the open chapter")
        XCTAssertFalse(web.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "آخر")).firstMatch.exists, "«آخر» is still there")
        // the rule goes again (the next walks read the sample as it was), this time from the menu's own row (reader
        // 2.4: the replacement rules are one tap from the menu, with how many this novel has)
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        sleep(1)
        if tap(button("القائمة"), "reader menu again") {
            sleep(1)
            if tap(buttonStarting("قواعد الاستبدال"), "the rules' row") {
                sleep(1)
                shot("ui65b-rules-list")
                // 2.6.2: each rule is one line («اخر ← زمرد») that opens to edit; a lone rule opens by itself
                let delete = buttonStarting("حذف القاعدة")
                // (the panel is half a screen: an open rule's last line is under its edge)
                if !delete.waitForExistence(timeout: 2), app.textFields.matching(NSPredicate(format: "value == %@", "زمرد")).firstMatch.exists {
                    let from = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.9))
                    from.press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.45)))
                    sleep(1)
                }
                if !delete.waitForExistence(timeout: 2) {
                    let row = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "زمرد")).firstMatch
                    XCTAssertTrue(row.waitForExistence(timeout: 3), "the new rule is not a line in the list (newest first)")
                    if row.exists { XCTAssertLessThan(row.frame.minY, app.frame.height * 0.6, "the newest rule is not near the top") }
                    tap(row, "the rule's line")
                    sleep(1)
                }
                tap(delete, "delete the rule")
                sleep(1)
                XCTAssertFalse(app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "زمرد")).firstMatch.exists, "the rule stayed after deleting it")
                tap(button("تم"), "done")
            }
        }
    }

    /// A character's first appearance: each digit shows as it is typed (it showed nothing, then all of them).
    func test13NumberFieldShowsDigits() {
        tab("دفتري")
        guard tap(button("إضافة للدفتر"), "notebook +") else { return }
        sleep(1)
        tap(buttonStarting("شخصية"), "a character")
        sleep(1)
        let pick = app.descendants(matching: .any)["pickBook"].firstMatch
        if tap(pick, "choose the book") { sleep(1); tap(button("لكنود"), "the book لكنود"); sleep(1) }
        let first = app.textFields["num-first"].firstMatch
        var n = 0
        while n < 6 && !(first.exists && first.isHittable) { app.swipeUp(velocity: .slow); n += 1 }
        guard tap(first, "first appearance") else { shot("ui66-no-number-field"); return }
        first.typeText("12")
        shot("ui66-number-typed")
        XCTAssertEqual(first.value as? String, "12", "the typed digits do not show")
        first.typeText("٣")
        XCTAssertEqual(first.value as? String, "123", "an Arabic digit counts")
        tap(button("إغلاق"), "close the form")
        sleep(1)
        // leaving with something typed asks first
        if app.buttons["تجاهل"].waitForExistence(timeout: 2) { app.buttons["تجاهل"].tap() }
        else if app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "بدون حفظ")).firstMatch.exists {
            app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "بدون حفظ")).firstMatch.tap()
        }
    }

    /// تصفّح: the sites as cards, and WTR-LAB's own search finds «Deep Sea Embers» (the owner's novel).
    func test14BrowseSites() {
        tab("تصفّح")
        sleep(3)
        shot("ui67-browse")
        let kol = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "ملوك الروايات")).firstMatch
        XCTAssertTrue(kol.waitForExistence(timeout: 10), "the sites are not listed")
        let wtr = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "WTR-LAB")).firstMatch
        reveal(wtr)
        shot("ui68-browse-lower")
        guard tap(wtr, "WTR-LAB") else { return }
        sleep(4)
        shot("ui69-wtrlab")
        // a short page (ten novels) once froze the list: it must answer, and ask for no more than fills the screen
        let list = app.otherElements["browse-list"]
        XCTAssertTrue(list.waitForExistence(timeout: 10), "WTR-LAB's list does not answer")
        let n0 = Int((list.value as? String) ?? "") ?? 0
        sleep(10)
        let n1 = Int((list.value as? String) ?? "") ?? 0
        XCTAssertLessThanOrEqual(n1, max(n0, 10) + 30, "WTR-LAB's list kept loading by itself: \(n0) → \(n1)")
        let field = app.textFields["ابحث في WTR-LAB"].firstMatch
        // the field reads as not hittable inside its row: tapped where it is
        if field.waitForExistence(timeout: 6) {
            field.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
            sleep(1)
            // two words only: the site's finder (most read first) and the ranking bring the novel to the top
            field.typeText("deep sea\n")
            sleep(8)
            shot("ui70-wtrlab-search")
            // the site may refuse the build machine: then this is noted, not a failure of the app
            XCTExpectFailure("the site may block the build machine's address", strict: false) {
                let hit = app.buttons.matching(NSPredicate(format: "label CONTAINS[c] %@", "Deep Sea Embers")).firstMatch
                XCTAssertTrue(hit.waitForExistence(timeout: 15), "Deep Sea Embers is not among the results")
                let first = app.buttons.matching(NSPredicate(format: "label CONTAINS[c] %@", "deep")).firstMatch
                XCTAssertTrue(first.label.localizedCaseInsensitiveContains("Deep Sea Embers"), "the closest name is not first: \(first.label)")
            }
        }
        XCTAssertEqual(app.alerts.count, 0, "an alert came up while browsing")
        app.navigationBars.buttons.firstMatch.tap()
        sleep(1)
    }

    /// A site's list loads one page and waits: nothing more comes until the end of the list is reached, and a page
    /// that fails never turns into alerts (it once loaded every page by itself, then an alert every second).
    func test14bSourceStaysPut() {
        tab("تصفّح")
        sleep(2)
        let kol = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "ملوك الروايات")).firstMatch
        guard tap(kol, "ملوك الروايات") else { return }
        let list = app.otherElements["browse-list"]
        XCTAssertTrue(list.waitForExistence(timeout: 10), "the site's list is missing")
        sleep(8)
        let first = Int((list.value as? String) ?? "") ?? 0
        sleep(15)
        let later = Int((list.value as? String) ?? "") ?? 0
        shot("ui73-kol-still")
        XCTAssertLessThanOrEqual(later, first + 25, "the list kept loading by itself: \(first) → \(later)")
        XCTAssertEqual(app.alerts.count, 0, "an alert came up on the site's list")
        // the end of the list brings the next page
        if first > 0 {
            for _ in 0..<8 { app.swipeUp(velocity: .fast) }
            sleep(8)
            let more = Int((list.value as? String) ?? "") ?? 0
            shot("ui74-kol-more")
            XCTExpectFailure("the site may block the build machine's address", strict: false) {
                XCTAssertGreaterThan(more, first, "the end of the list brought nothing")
            }
        }
        // another tab: no alert follows there either
        tab("التحديثات")
        sleep(5)
        XCTAssertEqual(app.alerts.count, 0, "an alert from the site's list came up in another tab")
        tab("تصفّح")
        app.navigationBars.buttons.firstMatch.tap()
        sleep(1)
    }

    /// One search over everything: a book by its title, opened from the result.
    func test15GlobalSearch() {
        tab("المكتبة")
        guard tap(button("بحث"), "search") else { return }
        sleep(1)
        let field = app.textFields.firstMatch
        if field.waitForExistence(timeout: 3) { field.tap(); field.typeText("لكنود") }
        sleep(2)
        shot("ui71-global-search")
        let hit = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "لكنود")).firstMatch
        if tap(hit, "a result") {
            sleep(3)
            shot("ui72-search-opened")
            pageBack()
        }
    }

    /// The header's choices as menus: the view style changes from its menu and comes back.
    func test16HeaderMenus() {
        tab("المكتبة")
        guard tap(button("طريقة العرض"), "view menu") else { return }
        sleep(1)
        shot("ui73-view-menu")
        tap(button("شبكة"), "grid")
        sleep(2)
        shot("ui74-grid")
        tap(button("طريقة العرض"), "view menu again")
        sleep(1)
        tap(button("دائري"), "carousel")
        sleep(2)
        shot("ui75-carousel-again")
        // design 2.5: the options menu is «الترتيب والتصفية» (the covers' marks moved to «طريقة العرض»)
        if tap(button("الترتيب والتصفية"), "order and filters") { sleep(1); shot("ui76-options-menu"); app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.15)).tap() }
    }

    /// The word review: its start (ways to review), a card, and back out.
    func test17WordReview() {
        tab("دفتري")
        tap(chip("كلمات"), "words")
        sleep(1)
        // the words' review panel (دفتري 2.4): «مراجعة المستحقة», or «مراجعة» when none is due
        guard tap(buttonStarting("مراجعة"), "review") else { return }
        sleep(1)
        shot("ui77-review-start")
        let start = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@ OR label BEGINSWITH %@ OR label BEGINSWITH %@", "ابدأ", "راجع الكل", "ابدأ المستحقة")).firstMatch
        if tap(start, "start") {
            sleep(1)
            shot("ui78-review-card")
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.45)).tap()
            sleep(1)
            shot("ui79-review-flipped")
        }
        app.swipeDown(velocity: .fast)
        sleep(1)
    }

    /// A note's place in the novel from its form: the reader opens and stays (it closed with the form).
    func test18OpenPlaceFromNote() {
        // a word saved from the reader carries its place
        let web = openReader()
        let at = web.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.42))
        at.press(forDuration: 1.3)
        sleep(2)
        // (2.6.2: the selection's actions are Jalees's own bar, «للدفتر» on its first page)
        let toNotebook = app.buttons["sel-notebook"]
        if !toNotebook.waitForExistence(timeout: 4) {
            web.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.8)).tap()
            sleep(2)
            at.press(forDuration: 1.5)
            sleep(2)
        }
        shot("ui80-word-selected")
        if toNotebook.waitForExistence(timeout: 5) {
            toNotebook.tap()
            sleep(1)
            let word = app.buttons["sel-kind:word"]
            if tap(word, "as a word") {
                sleep(2)
                shot("ui81-word-form-from-reader")
                tap(button("حفظ"), "save the word")
                sleep(2)
            }
        } else {
            XCTFail("no «للدفتر» on the selection bar")
        }
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        sleep(1)
        tap(button("إغلاق"), "close the reader")
        sleep(2)
        // a fresh start for the notebook half (the word is saved): after the reader, the simulator's look at the whole
        // screen took longer than the walk waits (build 76)
        app.terminate()
        app.launchArguments = ["-AppleLanguages", "(ar)", "-AppleLocale", "ar_SA"]   // not the reader's route again
        app.launch()
        _ = app.buttons["المكتبة"].waitForExistence(timeout: 15)
        sleep(4)
        tab("دفتري")
        sleep(1)
        tap(chip("كلمات"), "words")
        sleep(1)
        // a word's card (identifier nb-word-…) that names the sample novel (the shelf's cover of it is another button)
        let row = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@ AND label CONTAINS %@", "nb-word-", "حارس المكتبة")).firstMatch
        guard tap(row, "the word from the sample novel") else { return }
        sleep(1)
        let place = buttonStarting("افتح مكانه في القارئ")
        reveal(place)
        guard tap(place, "its place in the reader") else { return }
        // (the simulator is slow by this point of the walk: the reader's page may take a while to be there)
        let opened = app.webViews.firstMatch.waitForExistence(timeout: 12)
        sleep(1)
        shot("ui82-place-in-reader")
        XCTAssertTrue(opened, "the reader closed with the form")
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        sleep(1)
        tap(button("إغلاق"), "close the reader")
    }

    /// Reader 2.3: the one menu, the book's notebook in the reader, and a highlight with a note made from a selection
    /// that shows in the reader's list and in دفتري ← تظليلات ← ملاحظات (one thing in both places).
    func test19ReaderNotebook() {
        let web = openReader()
        func showButtons() {
            for _ in 0..<4 where !button("القائمة").exists {
                app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.74)).tap()
                sleep(2)
            }
        }
        showButtons()
        guard tap(button("القائمة"), "reader menu") else { return }
        sleep(1)
        shot("ui83-reader-menu")
        XCTAssertTrue(buttonStarting("المحتويات").exists, "the contents row")
        XCTAssertTrue(button("المزيد").exists, "the «more» button")
        XCTAssertFalse(buttonStarting("الوقفات والتمييزات").exists, "the old list's row is gone")
        // reader 2.4's default: the rules and the chapter bar one tap away, the line guide in «المزيد»
        XCTAssertTrue(buttonStarting("قواعد الاستبدال").exists, "the rules' row")
        XCTAssertTrue(buttonStarting("اذهب لفصل").exists, "the chapter bar (its number goes to any chapter)")
        XCTAssertFalse(button("دليل السطر").exists, "the line guide is in «المزيد» by default")
        guard tap(buttonStarting("دفتر الرواية"), "the book's notebook") else { return }
        sleep(1)
        shot("ui84-reader-notebook")
        tap(button("تم"), "close the list")
        sleep(1)

        // a highlight with a note, from a selection
        let note = "ملاحظة من الاختبار"
        let at = web.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.42))
        at.press(forDuration: 1.3)
        sleep(2)
        let noteItem = app.buttons["sel-note"]
        if !noteItem.waitForExistence(timeout: 4) {
            web.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.8)).tap()
            sleep(2)
            at.press(forDuration: 1.5)
            sleep(2)
        }
        guard noteItem.waitForExistence(timeout: 5) else {
            XCTFail("no «ملاحظة» on the selection bar")
            return
        }
        noteItem.tap()
        sleep(2)
        app.typeText(note)
        shot("ui85-note-typed")
        tap(button("حفظ"), "save the note")
        sleep(2)

        // in the reader's list, under «ملاحظات»
        showButtons()
        guard tap(button("القائمة"), "reader menu again") else { return }
        sleep(1)
        guard tap(buttonStarting("دفتر الرواية"), "the book's notebook again") else { return }
        sleep(1)
        tap(button("ملاحظات"), "the notes filter")
        sleep(1)
        shot("ui86-reader-notebook-notes")
        let inList = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", note)).firstMatch
        XCTAssertTrue(inList.waitForExistence(timeout: 4), "the note is not in the reader's list")
        tap(button("تم"), "close the list")
        sleep(1)
        showButtons()
        tap(button("إغلاق"), "close the reader")
        sleep(2)

        // and in the notebook, the same highlight with its note
        tab("دفتري")
        tap(chip("تظليلات"), "highlights")
        sleep(1)
        tap(chip("ملاحظات"), "notes")
        sleep(1)
        shot("ui87-notebook-notes")
        let inNotebook = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", note)).firstMatch
        XCTAssertTrue(inNotebook.waitForExistence(timeout: 4), "the note is not in دفتري")
    }

    /// A phone or iPad in English with Jalees in Arabic (the owner's iPad showed some sheets and menus mirrored):
    /// the reader's sheets, the line guide's menu, and the two pages sideways, kept as pictures to look at.
    func test20EnglishDevice() {
        app.terminate()
        func open(_ route: String) -> XCUIApplication {
            let a = XCUIApplication()
            a.launchArguments = ["-AppleLanguages", "(en)", "-AppleLocale", "en_US", "-JaleesRoute", route]
            a.launchEnvironment = app.launchEnvironment
            a.launch()
            sleep(9)
            return a
        }
        var a = open("reader-reading")
        shot("ui90-enphone-reading")
        a.terminate()
        // as on the owner's iPad: the device in English and no language given to the app (it runs in its own Arabic)
        let plain = XCUIApplication()
        plain.launchArguments = ["-JaleesRoute", "reader-reading"]
        plain.launchEnvironment = app.launchEnvironment
        plain.launch()
        sleep(9)
        shot("ui90b-plain-reading")
        plain.terminate()
        let plainGuide = XCUIApplication()
        plainGuide.launchArguments = ["-JaleesRoute", "reader-guide"]
        plainGuide.launchEnvironment = app.launchEnvironment
        plainGuide.launch()
        sleep(9)
        let pg = plainGuide.buttons["دليل السطر"].firstMatch
        if pg.waitForExistence(timeout: 4) {
            pg.tap(); sleep(1); shot("ui90c-plain-guide-menu")
            // QA 2.6: on the iPad the menu brought up the on-screen keyboard (the reader held the keys with none attached)
            XCTAssertFalse(plainGuide.keyboards.firstMatch.exists, "a keyboard came up with the line guide's menu")
        }
        plainGuide.terminate()
        a = open("reader-themes")
        shot("ui91-enphone-themes")
        // the page-turn style menu in the sheet (a system menu)
        let style = a.buttons.matching(NSPredicate(format: "label CONTAINS %@ OR label CONTAINS %@", "تمرير", "قلب")).firstMatch
        if style.waitForExistence(timeout: 3) { style.tap(); sleep(1); shot("ui92-enphone-style-menu") }
        a.terminate()
        a = open("reader-guide")
        let guide = a.buttons["دليل السطر"].firstMatch
        if guide.waitForExistence(timeout: 4) {
            guide.tap(); sleep(1); shot("ui93-enphone-guide-menu")
            XCTAssertFalse(a.keyboards.firstMatch.exists, "a keyboard came up with the line guide's menu")
        }
        a.terminate()
        // two pages: sideways, an English book and an Arabic one with the guide on
        XCUIDevice.shared.orientation = .landscapeLeft
        a = open("readeren-guide")
        shot("ui94-land-readeren-guide")
        a.terminate()
        a = open("reader-guide")
        shot("ui95-land-reader-guide")
        a.terminate()
        XCUIDevice.shared.orientation = .portrait
        sleep(1)
        app.launch()
    }

    /// Reader 2.4: the menu is his. «المزيد» → «خصّص القائمة»: the line guide moved from «المزيد» to the rows is a row
    /// of the menu when it opens again; «رجّع الافتراضي» puts it back.
    func test21ReaderMenuEditor() {
        _ = openReader()
        func showButtons() {
            for _ in 0..<4 where !button("القائمة").exists {
                app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.74)).tap()
                sleep(2)
            }
        }
        /// an item of a button's menu, or a dialog's (shown as buttons or menu items, depending on the system)
        func named(_ label: String) -> XCUIElement {
            app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", label)).firstMatch
        }
        /// the menu, open (closing the editor opens it again by itself)
        func menuOpen() -> Bool {
            if buttonStarting("المحتويات").waitForExistence(timeout: 3) { return true }
            showButtons()
            guard tap(button("القائمة"), "reader menu") else { return false }
            sleep(1)
            return true
        }
        func openEditor() -> Bool {
            guard tap(button("المزيد"), "«more»") else { return false }
            sleep(1)
            guard tap(named("خصّص القائمة"), "customize the menu") else { return false }
            sleep(2)
            return true
        }
        /// an editor row's move button, scrolled into view
        func moveButton(_ title: String) -> XCUIElement {
            let b = button("انقل «" + title + "»")
            var n = 0
            while n < 8 && !(b.exists && b.isHittable) { app.swipeUp(velocity: .slow); sleep(1); n += 1 }
            return b
        }

        showButtons()
        guard tap(button("القائمة"), "reader menu") else { return }
        sleep(1)
        shot("ui96-reader-menu")
        XCTAssertFalse(button("دليل السطر").exists, "the line guide starts in «المزيد»")
        guard openEditor() else { return }
        shot("ui97-menu-editor")
        guard tap(moveButton("دليل السطر"), "move the line guide") else { return }
        sleep(1)
        guard tap(named("إلى الصفوف"), "to the rows") else { return }
        sleep(1)
        shot("ui98-menu-editor-moved")
        tap(button("تم"), "close the editor")
        sleep(2)
        guard menuOpen() else { return }
        shot("ui99-menu-with-guide")
        let guide = button("دليل السطر")
        XCTAssertTrue(guide.waitForExistence(timeout: 3), "the line guide is not in the menu after moving it to the rows")
        if guide.exists { XCTAssertGreaterThan(guide.frame.width, 200, "the line guide is a row, not a round button") }

        // back to the default
        guard openEditor() else { return }
        let reset = button("رجّع الافتراضي")
        var n = 0
        while n < 10 && !(reset.exists && reset.isHittable) { app.swipeUp(velocity: .slow); n += 1 }
        guard tap(reset, "restore the default") else { return }
        sleep(1)
        // the dialog's own «رجّع الافتراضي» (the list's is under it)
        let sure = app.sheets.buttons["رجّع الافتراضي"].firstMatch
        if sure.waitForExistence(timeout: 2) { sure.tap() } else {
            let all = app.buttons.matching(NSPredicate(format: "label == %@", "رجّع الافتراضي")).allElementsBoundByIndex.filter { $0.isHittable }
            if let last = all.last { last.tap() } else { XCTFail("no confirmation for the default") }
        }
        sleep(1)
        tap(button("تم"), "close the editor")
        sleep(2)
        if menuOpen() {
            XCTAssertFalse(button("دليل السطر").exists, "the default puts the line guide back in «المزيد»")
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.3, dy: 0.2)).tap()
            sleep(1)
        }
        showButtons()
        tap(button("إغلاق"), "close the reader")
    }

    /// دفتري 2.4: the home (today's passages, the words' review, the shelf of books' notebooks, the newest kept), a book's
    /// notebook page (its passages by chapter, its characters' gallery and map, its timeline), a character's card from
    /// the map, and picking several quotes.
    func test22NotebookHome() {
        tab("دفتري")
        sleep(1)
        shot("ui100-notebook-home")
        // 2.5.1 (his note: the home was a mess): the kinds are tiles that open their lists, not chips with a «home» chip
        XCTAssertTrue(app.buttons["nb-kind-quote"].waitForExistence(timeout: 4), "the home's kinds as tiles")
        // the shelf: its row is dragged sideways until «لورد الغوامض» (its characters are related) is on screen
        let anyCard = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "nb-book-")).firstMatch
        guard anyCard.waitForExistence(timeout: 5) else { XCTFail("no shelf of notebooks on the home"); return }
        reveal(anyCard)
        // (a swipe can carry the shelf half under the clock, where a drag along it moves nothing)
        if anyCard.frame.minY < 110 {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.35)).press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.7)))
            sleep(1)
        }
        shot("ui101-notebook-shelf")
        let lotm = app.buttons.matching(NSPredicate(format: "identifier == %@", "nb-book-cc9bfeteov4")).firstMatch
        dragRow(until: lotm, y: anyCard.frame.midY / max(1, app.frame.height), tries: 10)
        guard tap(lotm, "a book's notebook from the shelf") else { return }
        sleep(2)
        shot("ui102-notebook-book")
        XCTAssertTrue(button("رجوع").exists, "the page's way back to دفتري")
        if tap(chip("الشخصيات"), "the characters") {
            sleep(1)
            shot("ui103-notebook-chars")
            // 2.6.2: the characters as a list, the novel's relations a page of its own (a row under the list)
            let mapRow = app.buttons["nb-relations-map"]
            reveal(mapRow)
            XCTAssertTrue(mapRow.waitForExistence(timeout: 3), "the row to the relations' map")
            if tap(mapRow, "the relations' map") {
                sleep(2)
                shot("ui104-notebook-map")
                let face = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "كلاين")).firstMatch
                if face.waitForExistence(timeout: 3), tap(face, "a face on the map") {
                    sleep(2)
                    shot("ui105-notebook-char-card")
                    if button("إغلاق").exists { button("إغلاق").tap() } else { app.swipeDown(velocity: .fast) }
                    sleep(1)
                } else if button("إغلاق").exists {
                    button("إغلاق").tap()
                    sleep(1)
                }
            }
        }
        app.swipeDown(velocity: .fast)
        sleep(1)
        if tap(chip("الخط الزمني"), "the timeline") {
            sleep(1)
            shot("ui106-notebook-timeline")
        }
        tap(button("رجوع"), "back to دفتري")
        sleep(1)
        // several thoughts picked at once (the demo's own: this walk may run before any quote is kept): copy, share, delete (the home kept its place, down at the shelf: up to its tiles)
        app.swipeDown(velocity: .fast)
        app.swipeDown(velocity: .fast)
        sleep(1)
        tap(buttonStarting("أفكار"), "thoughts")
        sleep(1)
        if tap(button("تحديد"), "pick several") {
            sleep(1)
            let q = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", "نظام التسلسلات")).firstMatch
            if q.waitForExistence(timeout: 3) { q.tap(); sleep(1) }
            shot("ui107-notebook-picking")
            tap(button("إلغاء"), "stop picking")
        }
    }

    /// How much each screen gives to who reads it aloud (and to these walks): a screen whose list grows without end would
    /// stand still for VoiceOver. The numbers are in the log («heavy:»).
    func test22aHowHeavy() throws {
        func count(_ e: XCUIElementSnapshot) -> Int { 1 + e.children.reduce(0) { $0 + count($1) } }
        for t in ["المكتبة", "دفتري", "المجتمع", "الإعدادات"] {
            tab(t)
            sleep(2)
            let began = Date()
            let n = count(try app.snapshot())
            print("heavy: \(t) \(n) elements in \(String(format: "%.1f", Date().timeIntervalSince(began))) s")
            XCTAssertLessThan(n, 2500, "too much on " + t)
        }
    }

    /// 2.8, the real notebook: asked for in the settings (till then nothing of it is in the notebook), opened from its
    /// cover, its page turned by hand, and shut; then turned off, and the notebook is as it was.
    func test22bRealNotebook() {
        func realSwitch() -> XCUIElement { app.switches.matching(NSPredicate(format: "label BEGINSWITH %@", "الدفتر الحقيقي")).firstMatch }
        func flip(_ what: String) {
            let s = realSwitch()
            XCTAssertTrue(s.waitForExistence(timeout: 6), "the switch of the real notebook: " + what)
            for _ in 0..<4 where !s.isHittable { app.swipeUp() }
            s.coordinate(withNormalizedOffset: CGVector(dx: 0.08, dy: 0.5)).tap()
            sleep(1)
        }
        tab("دفتري")
        sleep(1)
        XCTAssertTrue(app.buttons["nb-kind-quote"].waitForExistence(timeout: 6), "the notebook as it always was")
        XCTAssertFalse(app.buttons["nb-look"].exists, "nothing of the real notebook before he asks for it")
        tab("الإعدادات")
        guard tap(buttonStarting("القراءة والدفتر"), "reading page") else { return }
        sleep(1)
        flip("on")
        shot("ui109-nb-switch")
        guard tap(app.buttons["nb-shape"], "the notebook's look") else { return }
        sleep(1)
        shot("ui110-nb-look")
        guard tap(app.buttons["nb-style-cover"], "on its cover") else { return }
        sleep(1)
        tap(button("تم"), "done with the look")
        tab("دفتري")
        sleep(2)
        shot("ui111-nb-cover")
        guard tap(app.buttons["nb-cover-char"], "the characters, on its cover") else { return }
        usleep(350_000)
        shot("ui112-nb-opening")
        sleep(3)
        shot("ui113-nb-open")
        XCTAssertTrue(app.buttons["nb-shut"].waitForExistence(timeout: 4), "the open page has its way back to the cover")
        // the next page by hand, towards the spine at the right; the one before it back again
        let a = app.coordinate(withNormalizedOffset: CGVector(dx: 0.12, dy: 0.5)), z = app.coordinate(withNormalizedOffset: CGVector(dx: 0.92, dy: 0.5))
        a.press(forDuration: 0.05, thenDragTo: z)
        sleep(2)
        shot("ui114-nb-next")
        XCTAssertTrue(app.staticTexts["دفاتر كتبك"].waitForExistence(timeout: 4), "the page after the characters: the books' notebooks")
        z.press(forDuration: 0.05, thenDragTo: a)
        sleep(2)
        XCTAssertTrue(app.staticTexts["شخصيات"].waitForExistence(timeout: 4), "and back to the characters")
        // a list on the page still scrolls, and still opens a card
        app.swipeUp()
        sleep(1)
        shot("ui115-nb-scrolled")
        app.swipeDown(velocity: .fast)
        app.swipeDown(velocity: .fast)
        sleep(1)
        tap(app.buttons["nb-shut"], "shut it")
        sleep(2)
        shot("ui116-nb-shut")
        XCTAssertTrue(app.buttons["nb-cover-quote"].waitForExistence(timeout: 4), "its cover again")
        // on its index, and its dividers
        for (style, id) in [("index", "nb-index-quote"), ("tabs", "nb-tab-quote")] {
            guard tap(app.buttons["nb-look"], "the look again") else { return }
            sleep(1)
            tap(app.buttons["nb-style-" + style], style)
            sleep(1)
            tap(button("تم"), "done")
            sleep(3)
            tap(app.buttons[id], "the quotes")
            sleep(3)
            shot("ui117-nb-" + style)
            XCTAssertTrue(app.staticTexts["اقتباسات"].waitForExistence(timeout: 4), "the quotes' page from " + style)
            if style == "index" { tap(app.buttons["nb-shut"], "back to the index"); sleep(2) }
        }
        // no cover and no index here: the search of the whole notebook is at the head of the day's page
        tap(app.buttons["nb-tab-today"], "the day's page")
        sleep(3)
        tap(app.buttons["nb-search"], "search, from its dividers")
        sleep(3)
        shot("ui118-nb-tabs-search")
        // the iPad on its side: shut in the middle, then both its pages, its index beside the one he reads
        if UIDevice.current.userInterfaceIdiom == .pad {
            tap(app.buttons["nb-tab-today"], "the day's page, before it is turned")
            sleep(2)
            tap(app.buttons["nb-look"], "the look, for its cover")
            sleep(1)
            tap(app.buttons["nb-style-cover"], "on its cover again")
            sleep(1)
            tap(button("تم"), "done")
            XCUIDevice.shared.orientation = .landscapeLeft
            sleep(3)
            shot("ui119-nb-wide-cover")
            tap(app.buttons["nb-cover-char"], "the characters, on a wide cover")
            usleep(500_000)
            shot("ui120-nb-wide-opening")
            sleep(3)
            shot("ui121-nb-wide-open")
            tap(app.buttons["nb-index-word"], "the words, from the index beside")
            sleep(3)
            shot("ui122-nb-wide-words")
            tap(app.buttons["nb-shut"], "shut it")
            XCUIDevice.shared.orientation = .portrait
            sleep(3)
            XCTAssertTrue(app.buttons["nb-cover-quote"].waitForExistence(timeout: 6), "its cover, upright")
            guard tap(app.buttons["nb-look"], "the look, to put the lists back") else { return }
            sleep(1)
            tap(app.buttons["nb-style-list"], "lists")
            sleep(1)
            tap(button("تم"), "done")
            XCTAssertTrue(app.buttons["nb-kind-quote"].waitForExistence(timeout: 4), "the lists are back")
            XCTAssertFalse(app.buttons["nb-look"].exists, "and nothing of the real notebook")
            return
        }
        // and the lists again, as the other walks know them: one switch in the settings
        tab("الإعدادات")
        if !realSwitch().waitForExistence(timeout: 3) { tap(buttonStarting("القراءة والدفتر"), "reading page again"); sleep(1) }
        flip("off")
        tab("دفتري")
        XCTAssertTrue(app.buttons["nb-kind-quote"].waitForExistence(timeout: 6), "the lists are back")
        XCTAssertFalse(app.buttons["nb-look"].exists, "and nothing of the real notebook")
        shot("ui119-nb-off")
    }

    /// The owner: going back from «قواعد الاستبدال» throws him out of the app, every time. Every way back from the
    /// rules, with a rule being typed and with an empty one, and the app must still be there.
    func test23RulesBack() {
        func alive(_ step: String) {
            XCTAssertEqual(app.state, .runningForeground, "the app is gone after: " + step)
        }
        func back() {
            // the bar's own back button (the first button of the top bar)
            let b = app.navigationBars.buttons.element(boundBy: 0)
            if b.waitForExistence(timeout: 3) { b.tap() }
            sleep(2)
        }
        func showButtons() {
            for _ in 0..<4 where !button("القائمة").exists {
                app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.74)).tap()
                sleep(2)
            }
        }
        _ = openReader()
        // 1. reading settings → this novel's rules → a new rule half typed → back → back
        showButtons()
        guard tap(button("القائمة"), "reader menu") else { return }
        sleep(1)
        tap(buttonStarting("السمات والإعدادات"), "themes and settings")
        sleep(1)
        tap(buttonStarting("إعدادات القراءة"), "reading settings")
        sleep(1)
        let rules = buttonStarting("قواعد الاستبدال لهذه الرواية")
        var n = 0
        while n < 6 && !(rules.exists && rules.isHittable) { app.swipeUp(velocity: .slow); n += 1 }
        guard tap(rules, "this novel's rules") else { return }
        sleep(1)
        tap(buttonStarting("قاعدة جديدة"), "new rule")
        sleep(1)
        let word = app.textFields["الكلمة"].firstMatch
        if tap(word, "the word") { word.typeText("سالم") }
        // a family word too (rules with family words are what his phone has)
        if tap(buttonStarting("كلمة من نفس العائلة"), "a family word") {
            sleep(1)
            let fam = app.textFields["كلمة من عائلتها"].firstMatch
            if tap(fam, "the family word field") { fam.typeText("سالما") }
        }
        shot("ui110-rules-typing")
        back()
        shot("ui111-rules-back")
        alive("back from this novel's rules (a rule typed)")
        // all novels' rules → an empty new rule → back
        let all = buttonStarting("قواعد الاستبدال لكل الروايات")
        n = 0
        while n < 6 && !(all.exists && all.isHittable) { app.swipeUp(velocity: .slow); n += 1 }
        if tap(all, "all novels' rules") {
            sleep(1)
            // (the page may take a moment to come: build 119 looked before it was there)
            let add = buttonStarting("قاعدة جديدة")
            _ = add.waitForExistence(timeout: 8)
            tap(add, "new empty rule")
            sleep(1)
            back()
            alive("back from all novels' rules (an empty rule)")
        }
        back()
        alive("back from the reading settings")
        // the themes sheet under it closes with its ✕
        if button("إغلاق").exists { tap(button("إغلاق"), "close the themes sheet") } else { tap(button("تم"), "done") }
        sleep(2)
        alive("closed the sheets")
        // 2. the menu's rules row → «كل الروايات» → back → «تم»
        showButtons()
        if tap(button("القائمة"), "reader menu again") {
            sleep(1)
            if tap(buttonStarting("قواعد الاستبدال"), "the rules' row") {
                sleep(1)
                if tap(buttonStarting("كل الروايات"), "all novels from the rules sheet") {
                    sleep(1)
                    back()
                    alive("back from all novels (the rules sheet)")
                }
                // the rule typed in step 1 goes, so the next walks read the sample as it was
                if buttonStarting("حذف القاعدة").exists { tap(buttonStarting("حذف القاعدة"), "delete the rule"); sleep(1) }
                tap(button("تم"), "done")
                sleep(2)
                alive("done from the rules sheet")
            }
        }
        // 3. the same twice more (he says it throws him out every time)
        for i in 0..<2 {
            showButtons()
            guard tap(button("القائمة"), "reader menu, round \(i)") else { break }
            sleep(1)
            guard tap(buttonStarting("قواعد الاستبدال"), "the rules' row, round \(i)") else { break }
            sleep(1)
            if tap(buttonStarting("كل الروايات"), "all novels, round \(i)") { sleep(1); back() }
            alive("round \(i)")
            tap(button("تم"), "done")
            sleep(2)
        }
        shot("ui112-rules-after")
        alive("the end")
    }

    // MARK: novels in the library (2.5)

    /// The owner: downloaded novels looked like the others. The sample with chapters on the phone: «كل الكتب ⌄» →
    /// «المحمّلة» shows it, and a book with nothing downloaded is not there. The filter is put back after.
    func test30NovelDownloadedFilter() {
        app.terminate()
        app.launchArguments += ["-JaleesRoute", "downloaded"]
        app.launch()
        sleep(7)
        shot("ui120-downloaded-library")
        let menu = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "عرض:")).firstMatch
        guard tap(menu, "the library's «عرض» menu") else { return }
        sleep(1)
        guard tap(buttonStarting("المحمّلة"), "«المحمّلة»") else { return }
        sleep(2)
        shot("ui121-downloaded-filter")
        let sample = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "حارس المكتبة الأخيرة")).firstMatch
        XCTAssertTrue(sample.waitForExistence(timeout: 4), "the downloaded novel is in «المحمّلة»")
        // (the tabs underneath keep their own copies of the book's name, never tappable: only the library's counts)
        let paper = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "لكنود")).firstMatch
        XCTAssertFalse(paper.exists && paper.isHittable, "a paper book with nothing downloaded is not in «المحمّلة»")
        // back to every book, so the walks after this one find the library as it was
        if tap(app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "عرض:")).firstMatch, "the «عرض» menu again") {
            sleep(1)
            tap(buttonStarting("كل الكتب"), "«كل الكتب»")
            sleep(1)
        }
    }

    /// The owner: there was no delete for web novels. From the novel's page: «حذف من المكتبة» → its sheet, with the
    /// downloads kept (the switch is off unless he turns it on) → the book goes with an undo → its chapters are still
    /// on the phone under «التحميلات».
    func test31NovelRemoveKeepsDownloads() {
        app.terminate()
        app.launchArguments += ["-JaleesRoute", "page-dl"]
        app.launch()
        sleep(7)
        let remove = buttonStarting("حذف من المكتبة")
        reveal(remove)
        shot("ui122-novel-page-about")
        guard tap(remove, "«حذف من المكتبة»") else { shot("ui122b-no-remove"); return }
        sleep(2)
        shot("ui123-remove-sheet")
        let drop = app.switches.matching(NSPredicate(format: "label BEGINSWITH %@", "احذف الفصول المحمّلة")).firstMatch
        if drop.waitForExistence(timeout: 3) {
            XCTAssertEqual(drop.value as? String, "0", "the downloads are kept unless he asks")
        } else {
            XCTFail("the sheet asks about the downloaded chapters")
        }
        guard tap(app.buttons["remove-confirm"], "«احذف من المكتبة» in the sheet") else { return }
        sleep(2)
        shot("ui124-removed-undo")
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "تم حذف")).firstMatch.waitForExistence(timeout: 3), "the undo")
        // past the undo: the novel is no longer a library book, its downloads stay
        sleep(7)
        tab("التحميلات")
        sleep(2)
        shot("ui125-downloads-kept")
        let row = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "حارس المكتبة الأخيرة")).firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 5), "the novel's downloaded chapters are still on the phone")
        // (the row's line «مو في مكتبتك» is its own text, not always part of the row's label)
        let notIn = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "مو في مكتبتك")).firstMatch
        if row.exists { XCTAssertTrue(row.label.contains("مو في مكتبتك") || notIn.exists, "and it says it is no longer in the library") }
    }

    /// His note (2.6): a web novel deleted from its page left an empty place in the carousel, there even while swiping,
    /// until Jalees was opened again. The middle book's page from the carousel, «حذف» there, back on the carousel: a
    /// book in the middle with its words, after a swipe too; then the undo puts it back for the walks after this one.
    func test31bCarouselAfterRemoval() {
        tab("المكتبة")
        let car = app.otherElements.matching(NSPredicate(format: "label BEGINSWITH %@", "مكتبتك")).firstMatch
        guard car.waitForExistence(timeout: 6) else { XCTFail("no carousel"); return }
        let words = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@ OR label BEGINSWITH %@ OR label BEGINSWITH %@",
                                                     "تابع", "ابدأ", "العودة"))
        XCTAssertTrue(words.firstMatch.waitForExistence(timeout: 4), "the middle book's words, before")
        car.swipeUp()
        sleep(3)
        shot("ui127-page-before-removal")
        let novelRemove = buttonStarting("حذف من المكتبة"), bookRemove = buttonStarting("حذف الكتاب")
        if novelRemove.waitForExistence(timeout: 3) {
            reveal(novelRemove)
            guard tap(novelRemove, "«حذف من المكتبة»") else { return }
            sleep(2)
            guard tap(app.buttons["remove-confirm"], "«احذف من المكتبة» in the sheet") else { return }
        } else {
            reveal(bookRemove)
            guard tap(bookRemove, "«حذف الكتاب»") else { return }
            sleep(1)
            guard tap(app.buttons.matching(NSPredicate(format: "label == %@", "حذف")).firstMatch, "«حذف» in the question") else { return }
        }
        sleep(3)
        shot("ui128-carousel-after-removal")
        // the app's own look at itself: the carousel draws the library's list, nothing points at the book just gone
        audit("the carousel right after «حذف من المكتبة»")
        XCTAssertTrue(car.waitForExistence(timeout: 4), "back on the carousel")
        XCTAssertTrue(words.firstMatch.waitForExistence(timeout: 4), "a book in the middle with its words after the removal (an empty place had none)")
        car.swipeLeft()
        sleep(2)
        car.swipeRight()
        sleep(2)
        shot("ui129-carousel-swiped")
        XCTAssertTrue(words.firstMatch.waitForExistence(timeout: 4), "a book in the middle after swiping")
        // the book comes back for the walk after this one, if its undo is still there (only test99English follows)
        let undo = button("تراجع")
        if undo.waitForExistence(timeout: 2) { undo.tap(); sleep(2) }
    }

    /// The owner: the chapter number outside the book differed from the one inside. The reader moves one chapter and
    /// is closed at once; the library's «تابع · الفصل N» must be the number its pill said. (Before test31, which takes
    /// the sample novel out of the library.)
    func test30bChapterNumberOutsideIsTheReaders() {
        let web = openReader()
        guard readerChapter() != nil else { XCTFail("no chapter pill"); shot("ui126-no-pill"); return }
        web.swipeRight()
        sleep(3)
        guard let now = readerChapter() else { XCTFail("no chapter pill after the swipe"); return }
        // its buttons, then close at once
        for _ in 0..<4 where !button("إغلاق").exists {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.74)).tap()
            sleep(1)
        }
        guard tap(button("إغلاق"), "close the reader") else { return }
        sleep(3)
        tab("المكتبة")
        sleep(2)
        let cont = buttonStarting("تابع · ")
        // the carousel says it under the middle book (a walk before may have left the library as a grid or shelves)
        if !cont.waitForExistence(timeout: 3), tap(button("طريقة العرض"), "the library's view menu") {
            sleep(1)
            tap(buttonStarting("دائري"), "the carousel")
            sleep(2)
        }
        // (the book that was in the middle stays there: on a simulator just made the novel stands beside it)
        for _ in 0..<4 where !cont.waitForExistence(timeout: 3) {
            // (one book at a time: a swipe flew past it)
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.62, dy: 0.42))
                .press(forDuration: 0.1, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.32, dy: 0.42)), withVelocity: .slow, thenHoldForDuration: 0.3)
            sleep(2)
        }
        guard cont.waitForExistence(timeout: 6) else { XCTFail("no «تابع · …» in the library"); shot("ui126-no-continue"); return }
        shot("ui126-carousel-chapter")
        XCTAssertEqual(Int(cont.label.split(separator: " ").last ?? ""), now, "the library's «\(cont.label)» is the reader's chapter \(now)")
    }

    /// The iPad's own layout (design 2.5): the sidebar in place of the tab bar, a book's page in a column beside the
    /// library (the library still there), the sidebar folded to a rail and back, Settings in two columns. A phone has
    /// nothing of it to check.
    /// The iPad's own layout (2.5.1, his picks), upright and turned: the library's carousel giant with shelves under it, a
    /// book's page in two parts, a novel's page in two parts, and the reader's facing pages and side panel.
    func test24PadShell() throws {
        guard UIDevice.current.userInterfaceIdiom == .pad else { throw XCTSkip("the iPad's own layout") }
        defer { XCUIDevice.shared.orientation = .portrait }
        for (name, o) in [("portrait", UIDeviceOrientation.portrait), ("landscape", UIDeviceOrientation.landscapeLeft)] {
            XCUIDevice.shared.orientation = o
            sleep(2)
            tab("المكتبة")
            sleep(1)
            shot("ui100-pad-library-" + name)
            let shelves = app.descendants(matching: .any).matching(identifier: "pad-shelves").firstMatch
            XCTAssertTrue(shelves.waitForExistence(timeout: 4), "the shelves under the carousel (\(name))")
            // the middle book's page in two parts (up on the covers, as on the phone)
            let car = app.otherElements.matching(NSPredicate(format: "label BEGINSWITH %@", "مكتبتك")).firstMatch
            if car.waitForExistence(timeout: 4) { car.swipeUp() } else { app.swipeUp() }
            sleep(2)
            shot("ui101-pad-book-" + name)
            // (the middle book may be a novel: its page has the same two parts)
            let parts = app.descendants(matching: .any).matching(NSPredicate(format: "identifier IN %@", ["book-parts", "novel-parts"])).firstMatch
            XCTAssertTrue(parts.waitForExistence(timeout: 4), "the page's parts beside it (\(name))")
            XCTAssertTrue(buttonStarting("تعديل").exists, "the page's own side (\(name))")
            // back: the edge swipe
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.99, dy: 0.5))
                .press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.4, dy: 0.5)))
            sleep(2)
        }
        // still turned: a novel's page in two parts
        let base = ["-AppleLanguages", "(ar)", "-AppleLocale", "ar_SA"]
        app.terminate()
        app.launchArguments = base + ["-JaleesRoute", "page"]
        app.launch()
        sleep(7)
        shot("ui102-pad-novel-landscape")
        XCTAssertTrue(app.descendants(matching: .any).matching(identifier: "novel-parts").firstMatch.waitForExistence(timeout: 4),
                      "the novel's parts beside it")
        // the reader read by pages: two facing pages, then the side panel from its button
        app.terminate()
        app.launchArguments = base + ["-JaleesRoute", "readeren-paged", "-JaleesSilent"]
        app.launch()
        sleep(8)
        shot("ui103-pad-reader-spread")
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        sleep(1)
        if tap(button("الفهرس والدفتر بجانب الصفحة"), "the side panel") {
            sleep(2)
            shot("ui104-pad-reader-panel")
        }
        XCUIDevice.shared.orientation = .portrait
        sleep(2)
        shot("ui105-pad-reader-portrait")
    }

    /// Last (it leaves the app in English): the English interface reads left to right and its tabs say so.
    func test99English() {
        app.terminate()
        // (the app tells the system its language, so from the next launch on the process is English too)
        app.launchArguments = ["-AppleLanguages", "(en)", "-AppleLocale", "en_US", "-JaleesLang", "en"]
        app.launch()
        sleep(5)
        shot("ui90-en-library")
        XCTAssertTrue(app.buttons["Library"].waitForExistence(timeout: 6), "the English tab bar")
        for (t, n) in [("My notebook", "ui91-en-notebook"), ("My achievements", "ui92-en-progress"), ("Settings", "ui93-en-settings")] {
            if app.buttons[t].exists { app.buttons[t].tap(); sleep(2); shot(n) }
        }
    }
}
